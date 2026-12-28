package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.AccessibleCheckboxRow
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

private const val MIN_RADIO_HEIGHT_DP = 48

@Composable
fun OcrEnginePrefsSection(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
    hasInt8Model: Boolean = false,
    onPresetNotice: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxWidth()) {
        SectionHeading(text = "إعدادات المحرك والدقة والذاكرة")
        PresetButtonsBlock(hasInt8Model, onUpdateConfig, onPresetNotice)
        RecognizerChoiceGroup(
            selectedFile = config.recognizerFile,
            onSelect = { file -> onUpdateConfig { it.copy(recognizerFile = file) } },
        )
        AuxiliaryModelsBlock(config = config, onUpdateConfig = onUpdateConfig)
        MemoryPolicyChoiceGroup(
            selectedPolicy = config.memoryPolicy,
            onSelect = { policy -> onUpdateConfig { it.copy(memoryPolicy = policy) } },
        )
        ExecutionProviderPrefsBlock(config = config, onUpdateConfig = onUpdateConfig)
        CpuThreadsPrefsBlock(config = config, onUpdateConfig = onUpdateConfig)
    }
}

@Composable
private fun PresetButtonsBlock(hasInt8Model: Boolean, onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit, onPresetNotice: (String) -> Unit) {
    AccessibleButton(label = "وضع القراءة السريعة (بدون تحليل التخطيط)", onClick = {
        onUpdateConfig { applyFastReadingPreset(it, hasInt8Model) }
        onPresetNotice(fastPresetNoticeAr(hasInt8Model))
    }, modifier = Modifier.fillMaxWidth())
    AccessibleButton(label = "الوضع المتوازن (تخطيط تراثي + v1-int8)", onClick = {
        onUpdateConfig { applyBalancedPreset(it, hasInt8Model) }
        onPresetNotice(balancedPresetNoticeAr(hasInt8Model))
    }, modifier = Modifier.fillMaxWidth())
    AccessibleButton(label = "الوضع التراثي الكامل (أعلى دقة)", onClick = {
        onUpdateConfig(::applyFullTurathPreset)
        onPresetNotice(FULL_PRESET_NOTICE_AR)
    }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun RecognizerChoiceGroup(selectedFile: String, onSelect: (String) -> Unit) {
    Text(text = "اختيار القارئ النشط", style = MaterialTheme.typography.titleMedium)
    Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        AccessibleRadioRow(
            label = "النموذج الكامل v1 (افتراضي)",
            selected = selectedFile == ModelManifest.FP16_FILE,
            onClick = { onSelect(ModelManifest.FP16_FILE) },
        )
        AccessibleRadioRow(
            label = "النموذج الأخف v1-int8",
            selected = selectedFile == ModelManifest.INT8_FILE,
            onClick = { onSelect(ModelManifest.INT8_FILE) },
        )
    }
}

@Composable
private fun AuxiliaryModelsBlock(config: OcrConfig, onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit) {
    Text(text = "النماذج المساعدة", style = MaterialTheme.typography.titleMedium)
    AccessibleCheckboxRow(
        label = "تحليل التخطيط التراثي والهوامش (layout)",
        checked = config.useLayout,
        onCheckedChange = { enabled -> onUpdateConfig { it.copy(useLayout = enabled) } },
    )
    AccessibleCheckboxRow(
        label = "تحليل الجداول (tables)",
        checked = config.useTables,
        onCheckedChange = { enabled -> onUpdateConfig { it.copy(useTables = enabled) } },
    )
    AccessibleCheckboxRow(
        label = "تنسيق أبيات الشعر (couplets)",
        checked = config.useCouplets,
        onCheckedChange = { enabled -> onUpdateConfig { it.copy(useCouplets = enabled) } },
    )
    AccessibleCheckboxRow(
        label = "قراءة الكلمات الإنجليزية داخل النص العربي (english)",
        checked = !config.noEnglish,
        onCheckedChange = { enabled -> onUpdateConfig { it.copy(noEnglish = !enabled) } },
    )
}

@Composable
private fun MemoryPolicyChoiceGroup(selectedPolicy: MemoryPolicy, onSelect: (MemoryPolicy) -> Unit) {
    Text(text = "وضع إدارة الذاكرة", style = MaterialTheme.typography.titleMedium)
    Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        AccessibleRadioRow(
            label = "تلقائي حسب ذاكرة الجهاز (افتراضي)",
            selected = selectedPolicy == MemoryPolicy.AUTO,
            onClick = { onSelect(MemoryPolicy.AUTO) },
        )
        AccessibleRadioRow(
            label = "توفير ذاكرة دائم (تفريغ التخطيط بعد كل صفحة)",
            selected = selectedPolicy == MemoryPolicy.ALWAYS_EVICT,
            onClick = { onSelect(MemoryPolicy.ALWAYS_EVICT) },
        )
        AccessibleRadioRow(
            label = "إبقاء النماذج في الرام لأسرع قراءة",
            selected = selectedPolicy == MemoryPolicy.KEEP_RESIDENT,
            onClick = { onSelect(MemoryPolicy.KEEP_RESIDENT) },
        )
    }
}

@Composable
internal fun AccessibleRadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MIN_RADIO_HEIGHT_DP.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}
