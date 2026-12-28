package io.github.ahanafy41.waraqa.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.github.ahanafy41.waraqa.update.InAppUpdateInstaller
import io.github.ahanafy41.waraqa.update.UpdateCheckResult
import java.io.File
import java.util.Locale

private const val BYTES_PER_MB = 1024.0 * 1024.0

data class UpdateDownloadState(
    val versionName: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val percent: Int = 0,
    val isDownloading: Boolean = true,
    val verifiedApk: File? = null,
    val errorMessageAr: String? = null,
) {
    fun progressSummaryAr(): String {
        val doneMb = String.format(Locale.US, "%.1f", downloadedBytes / BYTES_PER_MB)
        if (totalBytes > 0L) {
            val totalMb = String.format(Locale.US, "%.1f", totalBytes / BYTES_PER_MB)
            return "تم تحميل $percent% ($doneMb من $totalMb ميجابايت)"
        }
        return "جارٍ التحميل... ($doneMb ميجابايت)"
    }
}

fun canInstallUnknownApps(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

fun openUnknownAppsSettings(context: Context): String = runCatching {
    val intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    "فعّل خيار السماح من هذا المصدر ثم ارجع واضغط تثبيت التحديث الآن."
}.getOrElse { "تعذّر فتح إعدادات السماح بتثبيت التطبيقات." }

fun launchApkInstallerSafely(
    context: Context,
    installer: InAppUpdateInstaller,
    verifiedApk: File,
): String {
    if (!canInstallUnknownApps(context)) {
        return openUnknownAppsSettings(context)
    }
    return runCatching {
        context.startActivity(installer.buildInstallIntent(context, verifiedApk))
        ""
    }.getOrElse { err ->
        err.message?.takeIf { it.isNotBlank() } ?: "تعذّر فتح مثبّت أندرويد للتحديث."
    }
}

fun downloadUpdateWithProgress(
    installer: InAppUpdateInstaller,
    update: UpdateCheckResult.Available,
    isCancelled: () -> Boolean,
    onState: (UpdateDownloadState) -> Unit,
): File = installer.downloadVerifiedApk(update, update.sizeBytes, isCancelled) { done, total ->
    val pct = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
    onState(UpdateDownloadState(update.versionName, done, total, pct, isDownloading = true))
}
