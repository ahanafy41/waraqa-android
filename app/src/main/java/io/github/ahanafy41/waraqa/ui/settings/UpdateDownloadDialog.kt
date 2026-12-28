package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading
import java.io.File

@Composable
fun UpdateDownloadDialog(
    state: UpdateDownloadState,
    onCancelDownload: () -> Unit,
    onInstallNow: (File) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val canInstall = canInstallUnknownApps(context)
    AlertDialog(
        onDismissRequest = { if (!state.isDownloading) onDismiss() },
        title = { SectionHeading(text = "تحديث التطبيق ${state.versionName}") },
        text = { UpdateDialogBody(state, canInstall) },
        confirmButton = {
            UpdateDialogConfirmButton(state, canInstall, onInstallNow, onOpenPermissionSettings, onDismiss)
        },
        dismissButton = {
            if (state.isDownloading) {
                AccessibleButton(label = "إلغاء التحميل", onClick = onCancelDownload)
            } else {
                AccessibleButton(label = "إغلاق", onClick = onDismiss)
            }
        },
    )
}

@Composable
private fun UpdateDialogBody(state: UpdateDownloadState, canInstall: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (state.isDownloading) {
            if (state.totalBytes > 0L) {
                LinearProgressIndicator(progress = { (state.percent / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(text = state.progressSummaryAr(), style = MaterialTheme.typography.bodyLarge)
            return
        }
        if (!state.errorMessageAr.isNullOrBlank()) {
            Text(text = state.errorMessageAr, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            return
        }
        if (state.verifiedApk != null) {
            val readyMsg = if (canInstall) {
                "اكتمل تحميل التحديث والتحقق من بصمته (100%). اضغط تثبيت الآن."
            } else {
                "اكتمل التحميل (100%)، لكن يلزم تفعيل صلاحية (السماح بتثبيت التطبيقات من هذا المصدر) أولاً."
            }
            Text(text = readyMsg, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun UpdateDialogConfirmButton(
    state: UpdateDownloadState,
    canInstall: Boolean,
    onInstallNow: (File) -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val apk = state.verifiedApk
    if (state.isDownloading) return
    if (apk == null) {
        AccessibleButton(label = "حسناً", onClick = onDismiss)
        return
    }
    if (!canInstall) {
        AccessibleButton(label = "فتح إعدادات السماح بالتثبيت", onClick = onOpenPermissionSettings)
        return
    }
    AccessibleButton(label = "تثبيت التحديث الآن", onClick = { onInstallNow(apk) })
}
