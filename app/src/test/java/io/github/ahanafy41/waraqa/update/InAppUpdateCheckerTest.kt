package io.github.ahanafy41.waraqa.update

import io.github.ahanafy41.waraqa.models.FileHasher
import io.github.ahanafy41.waraqa.models.HttpRangeTransfer
import io.github.ahanafy41.waraqa.models.UrlConnectionOpener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class InAppUpdateCheckerTest {
    @get:Rule
    val sandboxRule = TemporaryFolder()

    @Test
    fun parsesSemverTagsAndSha256SumsStrictly() {
        assertEquals(10203, InAppUpdateChecker.parseSemverVersionCode("v1.2.3"))
        assertEquals(20001, InAppUpdateChecker.parseSemverVersionCode("2.0.1-rc1"))
        assertNull(InAppUpdateChecker.parseSemverVersionCode("release-alpha"))

        val validDigest = FileHasher.sha256Hex("apk-payload".toByteArray())
        val sumsText = "$validDigest  waraqa-android-arm64-v8a.apk\n"
        assertEquals(validDigest, InAppUpdateChecker.parseSha256Sums(sumsText))
        assertNull(InAppUpdateChecker.parseSha256Sums("not-a-hash  waraqa-android-arm64-v8a.apk"))
        assertNull(InAppUpdateChecker.parseSha256Sums("$validDigest  other-file.apk"))
    }

    @Test
    fun detectsNewerReleaseVerifiesApkDownloadAndReturnsUpToDate() {
        val apkBytes = "verified-apk-binary".toByteArray()
        val apkHash = FileHasher.sha256Hex(apkBytes)
        val opener = fakeOpener(buildReleaseJson("v1.2.0", includeSums = true), "$apkHash  waraqa-android-arm64-v8a.apk\n", apkBytes)
        val checker = InAppUpdateChecker(opener)

        val available = checker.checkForUpdate(currentVersionCode = 10100) as UpdateCheckResult.Available
        assertEquals("1.2.0", available.versionName)
        assertEquals(10200, available.versionCode)
        assertEquals(apkHash, available.expectedSha256)
        assertEquals(UpdateCheckResult.UpToDate, checker.checkForUpdate(currentVersionCode = 10200))

        val installer = InAppUpdateInstaller(sandboxRule.root, HttpRangeTransfer(opener), spaceChecker = { _, _ -> true })
        val downloadedApk = installer.downloadVerifiedApk(available)
        assertTrue(downloadedApk.isFile)
        assertEquals(apkHash, FileHasher.sha256Hex(downloadedApk))
    }

    @Test
    fun rejectsMissingChecksumAssetOrMismatchedApkHash() {
        val missingSumsChecker = InAppUpdateChecker(fakeOpener(buildReleaseJson("v1.3.0", includeSums = false), "", ByteArray(0)))
        assertTrue(missingSumsChecker.checkForUpdate(currentVersionCode = 10000) is UpdateCheckResult.Error)

        val apkBytes = "corrupted-apk".toByteArray()
        val installer = InAppUpdateInstaller(
            filesDir = sandboxRule.root,
            transfer = HttpRangeTransfer(fakeOpener("{}", "", apkBytes)),
            spaceChecker = { _, _ -> true },
        )
        val forgedUpdate = UpdateCheckResult.Available(
            versionName = "1.3.0",
            versionCode = 10300,
            apkUrl = "https://github.com/ahanafy41/waraqa-android/releases/download/v1.3.0/waraqa-android-arm64-v8a.apk",
            expectedSha256 = "0".repeat(64),
            releaseNotes = "notes",
        )

        assertThrows(SecurityException::class.java) { installer.downloadVerifiedApk(forgedUpdate) }
        val updatesDir = File(sandboxRule.root, "exports/updates")
        assertFalse(updatesDir.listFiles().orEmpty().any { it.name.endsWith(".part") || it.name.endsWith(".apk") })
    }

    private fun buildReleaseJson(tag: String, includeSums: Boolean): String {
        val apkAsset = """{"name":"waraqa-android-arm64-v8a.apk","browser_download_url":"https://github.com/ahanafy41/waraqa-android/releases/download/$tag/waraqa-android-arm64-v8a.apk"}"""
        val sumsAsset = """{"name":"SHA256SUMS.txt","browser_download_url":"https://github.com/ahanafy41/waraqa-android/releases/download/$tag/SHA256SUMS.txt"}"""
        val assets = if (includeSums) "$apkAsset,$sumsAsset" else apkAsset
        return """{"tag_name":"$tag","body":"تحسينات جديدة","assets":[$assets]}"""
    }

    private fun fakeOpener(releaseJson: String, sumsBody: String, apkBytes: ByteArray): UrlConnectionOpener =
        UrlConnectionOpener { targetUrl ->
            val payload = when {
                targetUrl.endsWith("/releases/latest") -> releaseJson.toByteArray()
                targetUrl.endsWith("SHA256SUMS.txt") -> sumsBody.toByteArray()
                else -> apkBytes
            }
            FakeUrlConnection(targetUrl, payload)
        }

    private class FakeUrlConnection(
        targetUrl: String,
        private val body: ByteArray,
    ) : HttpURLConnection(URL(targetUrl)) {
        override fun getResponseCode(): Int = 200
        override fun getContentLengthLong(): Long = body.size.toLong()
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
    }
}
