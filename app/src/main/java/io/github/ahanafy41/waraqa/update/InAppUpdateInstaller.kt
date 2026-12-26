package io.github.ahanafy41.waraqa.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import io.github.ahanafy41.waraqa.models.FileHasher
import io.github.ahanafy41.waraqa.models.HttpRangeTransfer
import java.io.File
import java.io.IOException

class InAppUpdateInstaller(
    private val filesDir: File,
    private val transfer: HttpRangeTransfer = HttpRangeTransfer(),
    private val spaceChecker: (File, Long) -> Boolean = FileHasher::hasEnoughSpace,
) {
    private val updatesDir: File = File(File(filesDir, EXPORTS_DIR), UPDATES_SUBDIR)

    fun downloadVerifiedApk(
        update: UpdateCheckResult.Available,
        expectedSizeBytes: Long = 0L,
        isCancelled: () -> Boolean = { false },
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File {
        if (!FileHasher.isValidSha256Hex(update.expectedSha256)) {
            throw SecurityException(ERR_CHECKSUM_MISMATCH_AR)
        }
        HttpRangeTransfer.requireHttpsUrl(update.apkUrl)
        updatesDir.mkdirs()
        val requiredBytes = FileHasher.requiredDownloadBytes(expectedSizeBytes)
        if (!spaceChecker(updatesDir, requiredBytes)) {
            throw IOException(ERR_STORAGE_FULL_AR)
        }
        val safeStem = PathSanitizer.sanitizeName("waraqa-${update.versionName}", fallbackPrefix = "update")
        val partFile = PathSanitizer.requireInsideDir(updatesDir, File(updatesDir, "$safeStem.apk.part"))
        val finalApk = PathSanitizer.requireInsideDir(updatesDir, File(updatesDir, "$safeStem.apk"))
        transfer.downloadToPartFile(
            url = update.apkUrl,
            partFile = partFile,
            expectedTotalBytes = if (expectedSizeBytes > 0L) expectedSizeBytes else -1L,
            isCancelled = isCancelled,
            onProgress = onProgress,
        )
        if (!FileHasher.commitVerifiedPart(partFile, finalApk, update.expectedSha256)) {
            throw SecurityException(ERR_CHECKSUM_MISMATCH_AR)
        }
        return finalApk
    }

    fun buildInstallIntent(context: Context, verifiedApkFile: File): Intent {
        val safeApk = PathSanitizer.requireInsideDir(updatesDir, verifiedApkFile)
        if (!safeApk.isFile) {
            throw IOException(ERR_MISSING_APK_AR)
        }
        val authority = "${context.packageName}$FILE_PROVIDER_SUFFIX"
        val apkUri = FileProvider.getUriForFile(context, authority, safeApk)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun clearCachedUpdates() {
        val safeDir = PathSanitizer.requireInsideDir(File(filesDir, EXPORTS_DIR), updatesDir)
        if (safeDir.exists()) {
            safeDir.deleteRecursively()
        }
    }

    companion object {
        private const val EXPORTS_DIR = "exports"
        private const val UPDATES_SUBDIR = "updates"
        private const val FILE_PROVIDER_SUFFIX = ".fileprovider"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val ERR_CHECKSUM_MISMATCH_AR = "فشل التحقق من بصمة الملف SHA-256 وتم حذف الملف التالف."
        private const val ERR_STORAGE_FULL_AR = "المساحة التخزينية غير كافية لتحميل التحديث."
        private const val ERR_MISSING_APK_AR = "ملف التحديث غير موجود."
    }
}
