package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

enum class SettingsDestination(val titleAr: String) {
    HUB("الإعدادات"),
    HELP_GUIDE("دليل الاستخدام والمساعدة"),
    MODELS("النماذج والملفات الأساسية"),
    OCR_ENGINE("محرك التعرف والسرعة"),
    READER("تفضيلات القارئ"),
    EXPORT_QUICK("التصدير وقراءة الصورة"),
    UPDATES("التحديثات وحول التطبيق"),
}

@Composable
fun SettingsHubList(
    uiState: SettingsUiState,
    onOpenDestination: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val installedCount = uiState.installedIds.size
    val totalCount = uiState.models.size
    val modelsSubtitle = if (uiState.hasMandatoryModels) {
        "مثبّت $installedCount من $totalCount نماذج — جاهز للعمل"
    } else {
        "يلزم تنزيل النماذج الأساسية للبدء"
    }
    val layoutLabel = if (uiState.config.useLayout) "مفعّل" else "معطّل"
    val engineSubtitle = "${uiState.config.recognizerFile} • التخطيط: $layoutLabel"
    val readerSubtitle = if (uiState.config.announceBlockRoles) "نطق أنواع الكتل مفعّل" else "قراءة السطور فقط"
    val exportSubtitle = "الصيغ الافتراضية: ${uiState.config.defaultExportFormats.size}"
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item {
            SettingsCategoryCard(
                title = SettingsDestination.HELP_GUIDE.titleAr,
                subtitle = "خطوات البدء، أفضل الإعدادات، وحقوق التطوير",
                icon = Icons.Filled.Info,
            ) { onOpenDestination(SettingsDestination.HELP_GUIDE) }
        }
        item {
            SettingsCategoryCard(
                title = SettingsDestination.MODELS.titleAr,
                subtitle = modelsSubtitle,
                icon = Icons.Filled.Add,
            ) { onOpenDestination(SettingsDestination.MODELS) }
        }
        item {
            SettingsCategoryCard(
                title = SettingsDestination.OCR_ENGINE.titleAr,
                subtitle = engineSubtitle,
                icon = Icons.Filled.Build,
            ) { onOpenDestination(SettingsDestination.OCR_ENGINE) }
        }
        item {
            SettingsCategoryCard(
                title = SettingsDestination.READER.titleAr,
                subtitle = readerSubtitle,
                icon = Icons.Filled.Info,
            ) { onOpenDestination(SettingsDestination.READER) }
        }
        item {
            SettingsCategoryCard(
                title = SettingsDestination.EXPORT_QUICK.titleAr,
                subtitle = exportSubtitle,
                icon = Icons.Filled.Share,
            ) { onOpenDestination(SettingsDestination.EXPORT_QUICK) }
        }
        item {
            SettingsCategoryCard(
                title = SettingsDestination.UPDATES.titleAr,
                subtitle = "فحص التحديثات، رابط المستودع، وسجل التشخيص",
                icon = Icons.Filled.Refresh,
            ) { onOpenDestination(SettingsDestination.UPDATES) }
        }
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
