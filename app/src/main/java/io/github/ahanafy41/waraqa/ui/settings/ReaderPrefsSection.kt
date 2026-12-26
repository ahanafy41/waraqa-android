package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.ui.components.AccessibleCheckboxRow
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

@Composable
fun ReaderPrefsSection(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxWidth()) {
        SectionHeading(text = "إعدادات القراءة والوصول الشامل")
        AccessibleCheckboxRow("إخفاء الترويسة وأرقام الصفحات أثناء القراءة", config.hideRunningHeaders) { v -> onUpdateConfig { it.copy(hideRunningHeaders = v) } }
        AccessibleCheckboxRow("إعلان نوع الكتلة (عنوان، متن، شرح، هامش) عند بدايتها", config.announceBlockRoles) { v -> onUpdateConfig { it.copy(announceBlockRoles = v) } }
        AccessibleCheckboxRow("التنبيه الصوتي عند اكتمال القراءة أو حدوث خطأ", config.audioCuesEnabled) { v -> onUpdateConfig { it.copy(audioCuesEnabled = v) } }
        AccessibleCheckboxRow("الاهتزاز الخفيف عند انتهاء التحويل", config.hapticsEnabled) { v -> onUpdateConfig { it.copy(hapticsEnabled = v) } }
        AccessibleCheckboxRow("إبقاء الشاشة مضاءة أثناء القراءة", config.keepScreenOn) { v -> onUpdateConfig { it.copy(keepScreenOn = v) } }
    }
}
