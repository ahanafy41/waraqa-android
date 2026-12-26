package io.github.ahanafy41.waraqa.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.ModelDescriptor
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading
import java.io.File
import java.util.Locale

private const val BYTES_PER_MB = 1_000_000.0
private const val MIME_ANY = "*/*"
private const val FIRST_RUN_GUARD_AR = "يلزم تحميل نماذج القراءة الأساسية مرة واحدة للعمل بدون إنترنت."

@Composable
fun ModelManagerSection(
    uiState: SettingsUiState,
    onDownloadAll: () -> Unit,
    onDownloadModel: (ModelDescriptor) -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: (ModelDescriptor) -> Unit,
    onImportCustomReader: (Uri) -> Unit,
    onImportCustomLayout: (Uri) -> Unit,
    onClearCustomReader: () -> Unit,
    onClearCustomLayout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val readerPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onImportCustomReader(uri) }
    val layoutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onImportCustomLayout(uri) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = modifier.fillMaxWidth()) {
        ModelManagerHeader(uiState, onDownloadAll, onCancelDownload)
        ModelListCards(uiState, onDownloadModel, onCancelDownload, onDeleteModel)
        CustomOnnxImportBlock(
            uiState.config.customModelPath, uiState.config.customLayoutPath,
            { readerPicker.launch(arrayOf(MIME_ANY)) }, { layoutPicker.launch(arrayOf(MIME_ANY)) },
            onClearCustomReader, onClearCustomLayout,
        )
    }
}

@Composable
private fun ModelManagerHeader(uiState: SettingsUiState, onDownloadAll: () -> Unit, onCancelDownload: () -> Unit) {
    SectionHeading(text = "إدارة نماذج القراءة")
    if (!uiState.hasMandatoryModels) {
        Text(text = FIRST_RUN_GUARD_AR, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
    AccessibleButton(
        label = "تحميل جميع النماذج (238 ميجابايت)",
        onClick = onDownloadAll, enabled = !uiState.isDownloading, modifier = Modifier.fillMaxWidth(),
    )
    if (uiState.activeDownloadText.isNotBlank()) {
        Text(text = uiState.activeDownloadText, style = MaterialTheme.typography.bodyMedium)
        AccessibleButton(label = "إلغاء التحميل", onClick = onCancelDownload, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ModelListCards(
    uiState: SettingsUiState,
    onDownloadModel: (ModelDescriptor) -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: (ModelDescriptor) -> Unit,
) {
    uiState.models.forEach { descriptor ->
        ModelDescriptorCard(
            descriptor = descriptor,
            isInstalled = descriptor.id in uiState.installedIds,
            isActiveDownload = uiState.isDownloading && uiState.activeDownloadModelId == descriptor.id,
            disableDownload = uiState.isDownloading,
            onDownload = { onDownloadModel(descriptor) },
            onCancel = onCancelDownload,
            onDelete = { onDeleteModel(descriptor) },
        )
    }
}

@Composable
private fun ModelDescriptorCard(
    descriptor: ModelDescriptor, isInstalled: Boolean, isActiveDownload: Boolean, disableDownload: Boolean,
    onDownload: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit,
) {
    val sizeMb = String.format(Locale.US, "%.1f ميجا", descriptor.sizeBytes / BYTES_PER_MB)
    val mandatorySuffix = if (descriptor.mandatory) " — إلزامي" else ""
    val statusText = if (isInstalled) "مثبّت ومتحقق" else "غير محمّل"
    val summary = "${descriptor.roleLabelAr} (${descriptor.localFileName} — $sizeMb$mandatorySuffix)، الحالة: $statusText"
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(12.dp)) {
            Text(text = summary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { contentDescription = summary })
            ModelCardActionRow(descriptor.roleLabelAr, isInstalled, isActiveDownload, disableDownload, onDownload, onCancel, onDelete)
        }
    }
}

@Composable
private fun ModelCardActionRow(
    roleLabelAr: String, isInstalled: Boolean, isActiveDownload: Boolean, disableDownload: Boolean,
    onDownload: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        when {
            isActiveDownload -> AccessibleButton("إلغاء", "إلغاء تحميل $roleLabelAr", onCancel, modifier = Modifier.weight(1f))
            isInstalled -> AccessibleButton("حذف", "حذف $roleLabelAr", onDelete, modifier = Modifier.weight(1f))
            else -> AccessibleButton("تحميل", "تحميل $roleLabelAr", onDownload, enabled = !disableDownload, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CustomOnnxImportBlock(
    customModelPath: String?, customLayoutPath: String?,
    onPickReader: () -> Unit, onPickLayout: () -> Unit, onClearReader: () -> Unit, onClearLayout: () -> Unit,
) {
    AccessibleButton(label = "استيراد نموذج قارئ محلي (.onnx)", onClick = onPickReader, modifier = Modifier.fillMaxWidth())
    if (!customModelPath.isNullOrBlank()) {
        Text(text = "القارئ المحلي النشط: ${File(customModelPath).name}", style = MaterialTheme.typography.bodyMedium)
        AccessibleButton(label = "إزالة القارئ المحلي المخصص", onClick = onClearReader, modifier = Modifier.fillMaxWidth())
    }
    AccessibleButton(label = "استيراد نموذج تخطيط محلي (.onnx)", onClick = onPickLayout, modifier = Modifier.fillMaxWidth())
    if (!customLayoutPath.isNullOrBlank()) {
        Text(text = "نموذج التخطيط المحلي النشط: ${File(customLayoutPath).name}", style = MaterialTheme.typography.bodyMedium)
        AccessibleButton(label = "إزالة نموذج التخطيط المخصص", onClick = onClearLayout, modifier = Modifier.fillMaxWidth())
    }
}
