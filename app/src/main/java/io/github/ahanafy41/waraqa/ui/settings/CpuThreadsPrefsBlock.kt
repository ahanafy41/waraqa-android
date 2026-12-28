package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.bridge.OrtSessionFactory
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.ui.components.AccessibleCheckboxRow

private val THREAD_CHOICES = listOf(0, 1, 2, 4, 6, 8)

@Composable
fun CpuThreadsPrefsBlock(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxCores = remember { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }
    val autoThreads = remember(maxCores) { OrtSessionFactory.computeIntraOpThreads(maxCores, 0) }
    val options = remember(maxCores) { THREAD_CHOICES.filter { it == 0 || it <= maxCores } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = modifier.fillMaxWidth()) {
        Text(text = "عدد خيوط المعالج (بديل workers الآمن لأندرويد)", style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
            options.forEach { count ->
                val label = if (count == 0) "تلقائي ($autoThreads خيوط لجهازك)" else "$count خيوط"
                AccessibleRadioRow(
                    label = label,
                    selected = config.intraOpThreads == count,
                    onClick = { onUpdateConfig { it.copy(intraOpThreads = count) } },
                )
            }
        }
        AccessibleCheckboxRow(
            label = "تجهيز الصفحة التالية مسبقاً أثناء القراءة (يتوقف تلقائياً في وضع توفير الذاكرة)",
            checked = config.enableRenderPipelining,
            onCheckedChange = { enabled -> onUpdateConfig { it.copy(enableRenderPipelining = enabled) } },
        )
    }
}
