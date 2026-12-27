package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

enum class SettingsDestination(val titleAr: String) {
    HUB("الإعدادات"),
    MODELS("النماذج والملفات الأساسية"),
    OCR_ENGINE("محرك التعرف والسرعة"),
    READER("تفضيلات القارئ"),
    EXPORT_QUICK("التصدير وقراءة الصورة"),
    UPDATES("التحديثات والتشخيص"),
}

@Composable
fun SettingsHubList(
    uiState: SettingsUiState,
    onOpenDestination: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val installedCount = uiState.installedIds.size
    val totalCount = uiState.models.size
    val modelsSubtitle = if (uiState.hasMandatoryModels) "مثبّت $installedCount من $totalCount نماذج — جاهز للعمل" else "يلزم تنزيل النماذج الأساسية للبدء"
    val engineSubtitle = "${uiState.config.recognizerFile} • التخطيط: ${if (uiState.config.useLayout) "مفعّل" else "معطّل"}"
    val readerSubtitle = if (uiState.config.announceBlockRoles) "نطق أنواع الكتل مفعّل" else "قراءة السطور فقط"
    val exportSubtitle = "الصيغ الافتراضية: ${uiState.config.defaultExportFormats.size}"
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item { SettingsCategoryCard(SettingsDestination.MODELS.titleAr, modelsSubtitle, Icons.Filled.CloudDownload) { onOpenDestination(SettingsDestination.MODELS) } }
        item { SettingsCategoryCard(SettingsDestination.OCR_ENGINE.titleAr, engineSubtitle, Icons.Filled.Speed) { onOpenDestination(SettingsDestination.OCR_ENGINE) } }
        item { SettingsCategoryCard(SettingsDestination.READER.titleAr, readerSubtitle, Icons.AutoMirrored.Filled.MenuBook) { onOpenDestination(SettingsDestination.READER) } }
        item { SettingsCategoryCard(SettingsDestination.EXPORT_QUICK.titleAr, exportSubtitle, Icons.Filled.Description) { onOpenDestination(SettingsDestination.EXPORT_QUICK) } }
        item { SettingsCategoryCard(SettingsDestination.UPDATES.titleAr, "فحص التحديثات وسجل الأداء والتشخيص", Icons.Filled.SystemUpdate) { onOpenDestination(SettingsDestination.UPDATES) } }
    }
}

@Composable
private fun SettingsCategoryCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    ElevatedCard(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 68.dp)
            .clickable(onClickLabel = "فتح $title", onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
