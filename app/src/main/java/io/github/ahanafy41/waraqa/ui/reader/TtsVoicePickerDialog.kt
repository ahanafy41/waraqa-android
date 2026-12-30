package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.TtsEngineInfo
import io.github.ahanafy41.waraqa.domain.TtsVoiceInfo
import io.github.ahanafy41.waraqa.ui.components.AccessibleOutlinedButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

private const val SAMPLE_ARABIC_TEXT = "بسم الله الرحمن الرحيم، هذه تجربة لصوت القراءة في تطبيق ورقة."

private class VoicePickerState(initialEngine: String?, initialVoice: String?) {
    var selectedEngine by mutableStateOf(initialEngine)
    var selectedVoice by mutableStateOf(initialVoice)
    var engines by mutableStateOf<List<TtsEngineInfo>>(emptyList())
    var voices by mutableStateOf<List<TtsVoiceInfo>>(emptyList())
    var isLoading by mutableStateOf(true)
}

@Composable
fun TtsVoicePickerDialog(
    initialEnginePackage: String?, initialVoiceName: String?, speechRate: Float, pitch: Float,
    onSave: (enginePackage: String?, voiceName: String?) -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val previewController = remember(context) { ReaderTtsController(context) }
    val state = remember { VoicePickerState(initialEnginePackage, initialVoiceName) }
    DisposableEffect(previewController) { onDispose { previewController.release() } }
    LaunchedEffect(state.selectedEngine) {
        state.isLoading = true
        previewController.ensureReady(state.selectedEngine) {
            state.engines = previewController.getAvailableEngines()
            state.voices = previewController.getAvailableArabicVoices()
            if (state.selectedVoice != null && state.voices.none { it.name == state.selectedVoice }) state.selectedVoice = null
            state.isLoading = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("اختيار محرك وصوت القراءة") },
        text = { TtsVoicePickerContent(state) { previewController.previewVoice(SAMPLE_ARABIC_TEXT, TtsRuntimeConfig(state.selectedEngine, state.selectedVoice, speechRate, pitch)) } },
        confirmButton = { TextButton(onClick = { onSave(state.selectedEngine, state.selectedVoice) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun TtsVoicePickerContent(state: VoicePickerState, onPreview: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
        SectionHeading(text = "محرك النطق (TTS Engine)")
        VoiceRadioRow("المحرك الافتراضي للنظام", state.selectedEngine == null) { state.selectedEngine = null; state.selectedVoice = null }
        state.engines.forEach { engine ->
            VoiceRadioRow(engine.label, state.selectedEngine == engine.packageName) { state.selectedEngine = engine.packageName; state.selectedVoice = null }
        }
        Spacer(modifier = Modifier.height(6.dp))
        ArabicVoiceSection(state)
        Spacer(modifier = Modifier.height(6.dp))
        AccessibleOutlinedButton(label = "تجربة الصوت", onClick = onPreview, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ArabicVoiceSection(state: VoicePickerState) {
    SectionHeading(text = "الصوت العربي")
    if (state.isLoading) { Text("جارٍ تحميل الأصوات العربية...", style = MaterialTheme.typography.bodyMedium); return }
    if (state.voices.isEmpty()) { Text("لم يتم العثور على أصوات عربية إضافية في هذا المحرك.", style = MaterialTheme.typography.bodyMedium); return }
    VoiceRadioRow("أفضل صوت عربي متاح تلقائياً", state.selectedVoice == null) { state.selectedVoice = null }
    state.voices.forEach { voice ->
        VoiceRadioRow(voice.displayLabel, state.selectedVoice == voice.name) { state.selectedVoice = voice.name }
    }
}

@Composable
private fun VoiceRadioRow(label: String, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton; selected = isSelected
                contentDescription = if (isSelected) "$label، محدد" else label
            }.padding(vertical = 4.dp),
    ) {
        RadioButton(selected = isSelected, onClick = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}
