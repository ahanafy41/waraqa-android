package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.domain.ReaderReadingMode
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
        AccessibleCheckboxRow(
            "القراءة بالفقرة المتصلة (بدلاً من سطر بسطر)",
            config.readerReadingMode == ReaderReadingMode.PARAGRAPH,
            onCheckedChange = { p -> onUpdateConfig { it.copy(readerReadingMode = if (p) ReaderReadingMode.PARAGRAPH else ReaderReadingMode.LINE) } },
        )
        AccessibleCheckboxRow("إخفاء الترويسة وأرقام الصفحات أثناء القراءة", config.hideRunningHeaders, onCheckedChange = { v -> onUpdateConfig { it.copy(hideRunningHeaders = v) } })
        AccessibleCheckboxRow("إعلان نوع الكتلة (عنوان، متن، شرح، هامش) عند بدايتها", config.announceBlockRoles, onCheckedChange = { v -> onUpdateConfig { it.copy(announceBlockRoles = v) } })
        AccessibleCheckboxRow("التنبيه الصوتي عند اكتمال القراءة أو حدوث خطأ", config.audioCuesEnabled, onCheckedChange = { v -> onUpdateConfig { it.copy(audioCuesEnabled = v) } })
        AccessibleCheckboxRow("الاهتزاز الخفيف عند انتهاء التحويل", config.hapticsEnabled, onCheckedChange = { v -> onUpdateConfig { it.copy(hapticsEnabled = v) } })
        AccessibleCheckboxRow("إبقاء الشاشة مضاءة أثناء القراءة", config.keepScreenOn, onCheckedChange = { v -> onUpdateConfig { it.copy(keepScreenOn = v) } })
    }
}
