package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.ExportFormat
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.ui.components.AccessibleCheckboxRow
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

@Composable
fun ExportAndQuickPrefsSection(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxWidth()) {
        SectionHeading(text = "إعدادات التصدير وقراءة الصور")
        AccessibleCheckboxRow(
            label = "إبقاء فواصل الصفحات الصارمة (--page-breaks)",
            checked = config.pageBreaks,
            onCheckedChange = { enabled -> onUpdateConfig { it.copy(pageBreaks = enabled) } },
        )
        OutlinedTextField(
            value = config.pageSeparator,
            onValueChange = { separator -> onUpdateConfig { it.copy(pageSeparator = separator) } },
            label = { Text("نص فاصل الصفحات في الملفات النصية") },
            supportingText = { Text("افتراضي: --- ص {page} --- (إفراغه يعطّله)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        DefaultFormatsBlock(config = config, onUpdateConfig = onUpdateConfig)
        ExternalOpenDefaultsBlock(config = config, onUpdateConfig = onUpdateConfig)
        QuickImageDefaultsBlock(config = config, onUpdateConfig = onUpdateConfig)
    }
}

@Composable
private fun DefaultFormatsBlock(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
) {
    Text(text = "الصيغ الافتراضية المحددة مسبقاً عند التصدير", style = MaterialTheme.typography.titleMedium)
    ExportFormat.entries.forEach { fmt ->
        AccessibleCheckboxRow(
            label = fmt.labelAr,
            checked = fmt in config.defaultExportFormats,
            onCheckedChange = { checked ->
                onUpdateConfig { current ->
                    val updatedSet = if (checked) current.defaultExportFormats + fmt else current.defaultExportFormats - fmt
                    current.copy(defaultExportFormats = ExportFormat.entries.filter { it in updatedSet })
                }
            },
        )
    }
}

@Composable
private fun ExternalOpenDefaultsBlock(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
) {
    Text(text = "الفتح المباشر من مدير الملفات", style = MaterialTheme.typography.titleMedium)
    AccessibleCheckboxRow(
        label = "بدء تحويل PDF تلقائياً عند فتحه من مدير الملفات",
        checked = config.autoStartExternalPdf,
        onCheckedChange = { enabled -> onUpdateConfig { it.copy(autoStartExternalPdf = enabled) } },
    )
}

@Composable
private fun QuickImageDefaultsBlock(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
) {
    Text(text = "القيم الافتراضية لقراءة الصور السريعة", style = MaterialTheme.typography.titleMedium)
    AccessibleCheckboxRow(
        label = "معاملة الصورة كصفحة كاملة",
        checked = config.fullPage,
        onCheckedChange = { enabled -> onUpdateConfig { it.copy(fullPage = enabled) } },
    )
    AccessibleCheckboxRow(
        label = "قص الهوامش تلقائياً",
        checked = !config.noCrop,
        onCheckedChange = { enabled -> onUpdateConfig { it.copy(noCrop = !enabled) } },
    )
    AccessibleCheckboxRow(
        label = "تقسيم السطور المتعددة",
        checked = !config.noSplit,
        onCheckedChange = { enabled -> onUpdateConfig { it.copy(noSplit = !enabled) } },
    )
}
