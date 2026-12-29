package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.ReaderReadingMode
import io.github.ahanafy41.waraqa.domain.ReaderThemeMode
import io.github.ahanafy41.waraqa.ui.components.AccessibleOutlinedButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderAppearanceSheet(
    uiState: ReaderUiState,
    onFontScaleChange: (Float) -> Unit,
    onThemeModeChange: (ReaderThemeMode) -> Unit,
    onToggleReadingMode: () -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            SectionHeading(text = "تخصيص القراءة والصوت")
            StepperControlRow(
                "حجم الخط: ${(uiState.fontScale * 100).roundToInt()}%", "تصغير حجم الخط", "تكبير حجم الخط",
                { onFontScaleChange((uiState.fontScale - 0.1f).coerceIn(0.85f, 1.8f)) },
                { onFontScaleChange((uiState.fontScale + 0.1f).coerceIn(0.85f, 1.8f)) },
            )
            StepperControlRow(
                "سرعة القراءة الصوتية: ${String.format("%.1f", uiState.ttsSpeechRate)}x", "إبطاء سرعة القراءة الصوتية", "تسريع القراءة الصوتية",
                { onSpeechRateChange((uiState.ttsSpeechRate - 0.1f).coerceIn(0.6f, 2.0f)) },
                { onSpeechRateChange((uiState.ttsSpeechRate + 0.1f).coerceIn(0.6f, 2.0f)) },
            )
            val modeText = if (uiState.readingMode == ReaderReadingMode.PARAGRAPH) "وضع القراءة: فقرات متصلة" else "وضع القراءة: سطر بسطر"
            AccessibleOutlinedButton(label = modeText, onClick = onToggleReadingMode, modifier = Modifier.fillMaxWidth())
            ThemeSelectorRow(uiState.themeMode, onThemeModeChange)
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StepperControlRow(
    label: String, decDesc: String, incDesc: String, onDecrease: () -> Unit, onIncrease: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onDecrease, modifier = Modifier.defaultMinSize(48.dp, 48.dp).semantics { role = Role.Button; contentDescription = decDesc }) { Text("-") }
        OutlinedButton(onClick = onIncrease, modifier = Modifier.defaultMinSize(48.dp, 48.dp).semantics { role = Role.Button; contentDescription = incDesc }) { Text("+") }
    }
}

@Composable
private fun ThemeSelectorRow(current: ReaderThemeMode, onSelect: (ReaderThemeMode) -> Unit) {
    val options = listOf(
        ReaderThemeMode.SYSTEM to "النظام",
        ReaderThemeMode.DARK to "داكن",
        ReaderThemeMode.SEPIA to "سيبيا",
        ReaderThemeMode.HIGH_CONTRAST to "تباين عالي",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Text("مظهر القراءة", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            options.forEach { (mode, label) ->
                FilterChip(selected = current == mode, onClick = { onSelect(mode) }, label = { Text(label) }, modifier = Modifier.defaultMinSize(minHeight = 48.dp))
            }
        }
    }
}
