package io.github.ahanafy41.waraqa.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.BuildConfig
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.AccessibleCheckboxRow
import io.github.ahanafy41.waraqa.ui.components.AccessibleTonalButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading
import io.github.ahanafy41.waraqa.update.UpdateCheckResult

private const val DEVELOPER_CREDIT_AR = "تطوير: أحمد حنفي — رخصة Apache-2.0 مفتوحة المصدر (مبني فوق محرك Waraqa)"
private const val REPO_URL = "https://github.com/ahanafy41/waraqa-android"

data class AppUpdateSectionState(
    val config: OcrConfig,
    val updateStatus: UpdateCheckResult?,
    val isCheckingUpdate: Boolean,
    val isDownloadingUpdate: Boolean,
)

data class AppUpdateSectionActions(
    val onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
    val onCheckUpdates: () -> Unit,
    val onDownloadAndInstall: (UpdateCheckResult.Available) -> Unit,
    val onShareDiagnostics: () -> Unit,
    val onClearDiagnostics: () -> Unit,
)

@Composable
fun AppUpdateSection(
    state: AppUpdateSectionState,
    actions: AppUpdateSectionActions,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = modifier.fillMaxWidth()) {
        SectionHeading(text = "التحديثات وحول التطبيق")
        AccessibleCheckboxRow(
            label = "فحص التحديثات تلقائياً كل أسبوع (على الواي فاي)",
            checked = state.config.autoUpdateCheckEnabled,
            onCheckedChange = { enabled ->
                actions.onUpdateConfig { it.copy(autoUpdateCheckEnabled = enabled) }
            },
        )
        AccessibleButton(
            label = if (state.isCheckingUpdate) "جارٍ التحقق من التحديثات..." else "التحقق من التحديثات الآن",
            onClick = actions.onCheckUpdates,
            enabled = !state.isCheckingUpdate && !state.isDownloadingUpdate,
            modifier = Modifier.fillMaxWidth(),
        )
        UpdateStatusBlock(state.updateStatus, state.isDownloadingUpdate, actions.onDownloadAndInstall)
        AppInfoAndDiagnosticsBlock(actions.onShareDiagnostics, actions.onClearDiagnostics)
    }
}

@Composable
private fun AppInfoAndDiagnosticsBlock(
    onShareDiagnostics: () -> Unit,
    onClearDiagnostics: () -> Unit,
) {
    val context = LocalContext.current
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    Text(
        text = "الإصدار الحالي: ${BuildConfig.VERSION_NAME} (رقم البناء ${BuildConfig.VERSION_CODE})",
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(text = DEVELOPER_CREDIT_AR, style = MaterialTheme.typography.bodyMedium)
    AccessibleTonalButton(
        label = "فتح مستودع التطبيق على GitHub",
        onClick = { openExternalUrl(context, REPO_URL) },
        modifier = Modifier.fillMaxWidth(),
    )
    AccessibleButton(
        label = "عرض تقرير الأداء وسجل التشغيل",
        onClick = { showDiagnosticsDialog = true },
        modifier = Modifier.fillMaxWidth(),
    )
    AccessibleButton(
        label = "مشاركة سجل التشخيص (بدون نصوص الكتب)",
        onClick = onShareDiagnostics,
        modifier = Modifier.fillMaxWidth(),
    )
    AccessibleButton(
        label = "مسح سجل التشخيص",
        onClick = onClearDiagnostics,
        modifier = Modifier.fillMaxWidth(),
    )
    if (showDiagnosticsDialog) {
        DiagnosticsViewerDialog(onDismiss = { showDiagnosticsDialog = false })
    }
}

@Composable
private fun UpdateStatusBlock(
    updateStatus: UpdateCheckResult?,
    isDownloadingUpdate: Boolean,
    onDownloadAndInstall: (UpdateCheckResult.Available) -> Unit,
) {
    when (updateStatus) {
        null -> Unit
        UpdateCheckResult.UpToDate ->
            Text(text = "أنت تستخدم أحدث إصدار من التطبيق.", style = MaterialTheme.typography.bodyMedium)
        is UpdateCheckResult.Error ->
            Text(
                text = updateStatus.messageAr,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        is UpdateCheckResult.Available -> {
            Text(
                text = "يتوفر إصدار جديد: ${updateStatus.versionName}",
                style = MaterialTheme.typography.titleMedium,
            )
            if (updateStatus.releaseNotes.isNotBlank()) {
                Text(text = updateStatus.releaseNotes, style = MaterialTheme.typography.bodyMedium)
            }
            AccessibleButton(
                label = if (isDownloadingUpdate) "جارٍ تحميل والتحقق من التحديث..." else "تحميل وتثبيت التحديث",
                onClick = { onDownloadAndInstall(updateStatus) },
                enabled = !isDownloadingUpdate,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

internal fun openExternalUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}
