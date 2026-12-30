package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import io.github.ahanafy41.waraqa.domain.TtsSleepTimerMode
import io.github.ahanafy41.waraqa.ui.components.AccessibleOutlinedButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderAppearanceSheet(
    uiState: ReaderUiState,
    onFontScaleChange: (Float) -> Unit,
    onThemeModeChange: (ReaderThemeMode) -> Unit,
    onToggleReadingMode: () -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSleepTimerChange: (TtsSleepTimerMode) -> Unit,
    onOpenVoicePicker: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        AppearanceControlsColumn(
            uiState, onFontScaleChange, onThemeModeChange, onToggleReadingMode,
            onSpeechRateChange, onPitchChange, onSleepTimerChange, onOpenVoicePicker,
        )
    }
}

@Composable
private fun AppearanceControlsColumn(
    uiState: ReaderUiState, onFontScaleChange: (Float) -> Unit, onThemeModeChange: (ReaderThemeMode) -> Unit,
    onToggleReadingMode: () -> Unit, onSpeechRateChange: (Float) -> Unit, onPitchChange: (Float) -> Unit,
    onSleepTimerChange: (TtsSleepTimerMode) -> Unit, onOpenVoicePicker: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionHeading(text = "تخصيص القراءة والصوت")
        StepperControlRow("حجم الخط: ${(uiState.fontScale * 100).roundToInt()}%", "تصغير حجم الخط", "تكبير حجم الخط", { onFontScaleChange((uiState.fontScale - 0.1f).coerceIn(0.85f, 1.8f)) }, { onFontScaleChange((uiState.fontScale + 0.1f).coerceIn(0.85f, 1.8f)) })
        StepperControlRow("سرعة القراءة الصوتية: ${String.format(Locale.US, "%.1f", uiState.ttsSpeechRate)}x", "إبطاء سرعة القراءة الصوتية", "تسريع القراءة الصوتية", { onSpeechRateChange((uiState.ttsSpeechRate - 0.1f).coerceIn(0.6f, 2.0f)) }, { onSpeechRateChange((uiState.ttsSpeechRate + 0.1f).coerceIn(0.6f, 2.0f)) })
        StepperControlRow("حدة الصوت: ${String.format(Locale.US, "%.1f", uiState.ttsPitch)}", "خفض حدة الصوت", "رفع حدة الصوت", { onPitchChange((uiState.ttsPitch - 0.1f).coerceIn(0.5f, 1.5f)) }, { onPitchChange((uiState.ttsPitch + 0.1f).coerceIn(0.5f, 1.5f)) })
        AccessibleOutlinedButton(label = "اختيار محرك وصوت القراءة", onClick = onOpenVoicePicker, modifier = Modifier.fillMaxWidth())
        SleepTimerSelectorRow(uiState.ttsSleepTimerMode, onSleepTimerChange)
        val modeText = if (uiState.readingMode == ReaderReadingMode.PARAGRAPH) "وضع القراءة: فقرات متصلة" else "وضع القراءة: سطر بسطر"
        AccessibleOutlinedButton(label = modeText, onClick = onToggleReadingMode, modifier = Modifier.fillMaxWidth())
        ThemeSelectorRow(uiState.themeMode, onThemeModeChange)
        Spacer(modifier = Modifier.height(16.dp))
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
private fun SleepTimerSelectorRow(current: TtsSleepTimerMode, onSelect: (TtsSleepTimerMode) -> Unit) {
    val options = listOf(
        Triple(TtsSleepTimerMode.OFF, "إيقاف", "إيقاف مؤقت النوم"),
        Triple(TtsSleepTimerMode.MIN_15, "15 د", "مؤقت النوم 15 دقيقة"),
        Triple(TtsSleepTimerMode.MIN_30, "30 د", "مؤقت النوم 30 دقيقة"),
        Triple(TtsSleepTimerMode.MIN_60, "60 د", "مؤقت النوم 60 دقيقة"),
        Triple(TtsSleepTimerMode.END_OF_PAGE, "نهاية الصفحة", "مؤقت النوم عند نهاية الصفحة الحالية"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Text("مؤقت النوم", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            options.forEach { (mode, label, desc) ->
                FilterChip(
                    selected = current == mode,
                    onClick = { onSelect(mode) },
                    label = { Text(label) },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).semantics { contentDescription = desc },
                )
            }
        }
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
