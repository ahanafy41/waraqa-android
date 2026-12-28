package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.ExecutionProviderMode
import io.github.ahanafy41.waraqa.domain.OcrConfig

@Composable
fun ExecutionProviderPrefsBlock(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = modifier.fillMaxWidth()) {
        Text(text = "مسرّع تنفيذ النموذج", style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
            AccessibleRadioRow(
                label = "المعالج (CPU MLAS — افتراضي وآمن)",
                selected = config.executionProvider == ExecutionProviderMode.CPU_MLAS,
                onClick = { onUpdateConfig { it.copy(executionProvider = ExecutionProviderMode.CPU_MLAS) } },
            )
            AccessibleRadioRow(
                label = "مسرّع العتاد (NNAPI — GPU/NPU مع رجوع تلقائي)",
                selected = config.executionProvider == ExecutionProviderMode.NNAPI,
                onClick = { onUpdateConfig { it.copy(executionProvider = ExecutionProviderMode.NNAPI) } },
            )
            AccessibleRadioRow(
                label = "XNNPACK للنماذج الخفيفة (يستثني التخطيط لحماية الرام)",
                selected = config.executionProvider == ExecutionProviderMode.XNNPACK_LIGHT,
                onClick = { onUpdateConfig { it.copy(executionProvider = ExecutionProviderMode.XNNPACK_LIGHT) } },
            )
        }
    }
}
