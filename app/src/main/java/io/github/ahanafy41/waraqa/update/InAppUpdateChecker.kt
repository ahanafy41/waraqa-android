package io.github.ahanafy41.waraqa.update

import io.github.ahanafy41.waraqa.models.FileHasher
import io.github.ahanafy41.waraqa.models.HttpRangeTransfer
import io.github.ahanafy41.waraqa.models.UrlConnectionOpener
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale

sealed class UpdateCheckResult {
    data object UpToDate : UpdateCheckResult()

    data class Available(
        val versionName: String,
        val versionCode: Int,
        val apkUrl: String,
        val expectedSha256: String,
        val releaseNotes: String,
        val sizeBytes: Long = 0L,
    ) : UpdateCheckResult()

    data class Error(val messageAr: String) : UpdateCheckResult()
}

class InAppUpdateChecker(
    connectionOpener: UrlConnectionOpener = HttpRangeTransfer.DEFAULT_OPENER,
) {
    private val transfer: HttpRangeTransfer = HttpRangeTransfer(connectionOpener)

    fun checkForUpdate(currentVersionCode: Int): UpdateCheckResult {
        return try {
            val releaseText = transfer.fetchUtf8Text(RELEASES_LATEST_URL, acceptHeader = GITHUB_ACCEPT)
            val release = JSON_CODEC.decodeFromString(GithubReleaseDto.serializer(), releaseText)
            evaluateRelease(release, currentVersionCode)
        } catch (_: SecurityException) {
            UpdateCheckResult.Error(ERR_INSECURE_URL_AR)
        } catch (_: Exception) {
            UpdateCheckResult.Error(ERR_NETWORK_AR)
        }
    }

    private fun evaluateRelease(release: GithubReleaseDto, currentVersionCode: Int): UpdateCheckResult {
        val remoteCode = parseSemverVersionCode(release.tagName)
            ?: return UpdateCheckResult.Error(ERR_INVALID_RELEASE_AR)
        if (remoteCode <= currentVersionCode) {
            return UpdateCheckResult.UpToDate
        }
        val apkAsset = release.assets.firstOrNull { entry -> entry.name == APK_ASSET_NAME }
            ?: return UpdateCheckResult.Error(ERR_MISSING_ASSETS_AR)
        val sumsAsset = release.assets.firstOrNull { entry -> entry.name == CHECKSUMS_ASSET_NAME }
            ?: return UpdateCheckResult.Error(ERR_MISSING_CHECKSUM_AR)
        val apkUrl = HttpRangeTransfer.requireHttpsUrl(apkAsset.downloadUrl)
        val sumsUrl = HttpRangeTransfer.requireHttpsUrl(sumsAsset.downloadUrl)
        val sumsText = transfer.fetchUtf8Text(sumsUrl)
        val expectedSha256 = parseSha256Sums(sumsText, APK_ASSET_NAME)
            ?: return UpdateCheckResult.Error(ERR_INVALID_CHECKSUM_AR)
        return UpdateCheckResult.Available(
            versionName = release.tagName.trim().removePrefix("v").removePrefix("V"),
            versionCode = remoteCode,
            apkUrl = apkUrl,
            expectedSha256 = expectedSha256,
            releaseNotes = release.body.orEmpty().trim(),
            sizeBytes = apkAsset.size,
        )
    }

    @Serializable
    private data class GithubReleaseDto(
        @SerialName("tag_name")
        val tagName: String,
        val body: String? = null,
        val assets: List<GithubAssetDto> = emptyList(),
    )

    @Serializable
    private data class GithubAssetDto(
        val name: String,
        @SerialName("browser_download_url")
        val downloadUrl: String,
        val size: Long = 0L,
    )

    companion object {
        const val RELEASES_LATEST_URL = "https://api.github.com/repos/ahanafy41/waraqa-android/releases/latest"
        const val APK_ASSET_NAME = "waraqa-android-arm64-v8a.apk"
        const val CHECKSUMS_ASSET_NAME = "SHA256SUMS.txt"

        private const val GITHUB_ACCEPT = "application/vnd.github+json"
        private const val MAJOR_MULTIPLIER = 10_000
        private const val MINOR_MULTIPLIER = 100
        private const val ERR_NETWORK_AR = "تعذر التحقق من التحديثات. تحقق من الاتصال وحاول مجدداً."
        private const val ERR_INSECURE_URL_AR = "تم رفض رابط تحديث غير آمن."
        private const val ERR_INVALID_RELEASE_AR = "تعذر قراءة رقم إصدار التحديث."
        private const val ERR_MISSING_ASSETS_AR = "لا يتوفر ملف تثبيت متوافق مع هذا الجهاز في الإصدار الأخير."
        private const val ERR_MISSING_CHECKSUM_AR = "ملف التحقق SHA256SUMS.txt غير موجود في الإصدار الأخير."
        private const val ERR_INVALID_CHECKSUM_AR = "تعذر التحقق من بصمة ملف التحديث داخل SHA256SUMS.txt."
        private val SEMVER_REGEX = Regex("^[vV]?(\\d+)\\.(\\d+)\\.(\\d+)(?:[-+].*)?$")
        private val SUM_LINE_REGEX = Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$")
        private val JSON_CODEC = Json { ignoreUnknownKeys = true }

        fun parseSemverVersionCode(tagName: String): Int? {
            val match = SEMVER_REGEX.matchEntire(tagName.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            return major * MAJOR_MULTIPLIER + minor * MINOR_MULTIPLIER + patch
        }

        fun parseSha256Sums(rawSums: String, targetAssetName: String = APK_ASSET_NAME): String? {
            for (line in rawSums.lineSequence()) {
                val match = SUM_LINE_REGEX.matchEntire(line.trim()) ?: continue
                val digest = match.groupValues[1].lowercase(Locale.US)
                val fileName = match.groupValues[2].trim().removePrefix("./")
                if (fileName == targetAssetName && FileHasher.isValidSha256Hex(digest)) {
                    return digest
                }
            }
            return null
        }
    }
}
