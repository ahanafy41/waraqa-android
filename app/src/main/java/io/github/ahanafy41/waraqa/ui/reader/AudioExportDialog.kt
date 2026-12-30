package io.github.ahanafy41.waraqa.ui.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.service.BookAudioExporter
import io.github.ahanafy41.waraqa.service.OcrServiceDependencies
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private class AudioExportUiState {
    var rangeInput by mutableStateOf("")
    var isExporting by mutableStateOf(false)
    var currentStep by mutableStateOf(0)
    var totalSteps by mutableStateOf(0)
    var errorMessage by mutableStateOf("")
    var resultFile by mutableStateOf<ExportFileResult?>(null)
}

@Composable
fun AudioExportDialog(bookMeta: BookMeta, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cancelFlag = remember { AtomicBoolean(false) }
    val state = remember { AudioExportUiState() }

    AlertDialog(
        onDismissRequest = { if (!state.isExporting) onDismiss() },
        title = { Text("تصدير كملف صوتي (WAV)") },
        text = { AudioExportBody(bookMeta.totalPages.coerceAtLeast(1), state, context) },
        confirmButton = {
            if (!state.isExporting && state.resultFile == null) {
                TextButton(onClick = { launchAudioExport(context, scope, bookMeta, state, cancelFlag) }) { Text("بدء التصدير") }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (state.isExporting) cancelFlag.set(true) else onDismiss() }) {
                Text(if (state.isExporting) "إلغاء" else "إغلاق")
            }
        },
    )
}

private fun launchAudioExport(
    context: Context, scope: CoroutineScope, bookMeta: BookMeta,
    state: AudioExportUiState, cancelFlag: AtomicBoolean,
) {
    val parsed = PageRangeParser.parse(state.rangeInput, bookMeta.totalPages.coerceAtLeast(1))
    if (parsed is PageRangeResult.Invalid) { state.errorMessage = parsed.messageAr; return }
    val pages = (parsed as PageRangeResult.Valid).pages
    val deps = context.applicationContext as? OcrServiceDependencies
    if (deps == null) { state.errorMessage = "تعذّر الوصول إلى خدمة التصدير."; return }
    cancelFlag.set(false); state.isExporting = true; state.errorMessage = ""; state.resultFile = null
    scope.launch {
        val cfg = deps.settingsStore.load()
        BookAudioExporter(context, deps.bookStore).exportBookAudio(bookMeta, pages, cfg, { cancelFlag.get() }) { cur, tot ->
            state.currentStep = cur; state.totalSteps = tot
        }.onSuccess { state.isExporting = false; state.resultFile = it }
            .onFailure { state.isExporting = false; state.errorMessage = it.message ?: "تعذّر التصدير الصوتي." }
    }
}

@Composable
private fun AudioExportBody(totalPages: Int, state: AudioExportUiState, context: Context) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (!state.isExporting && state.resultFile == null) {
            OutlinedTextField(
                value = state.rangeInput, onValueChange = { state.rangeInput = it },
                label = { Text("نطاق الصفحات (اتركه فارغاً لكل الصفحات: 1-$totalPages)") },
                placeholder = { Text("مثال: 1-10، 15") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.isExporting) AudioExportProgressSection(state.currentStep, state.totalSteps)
        if (state.errorMessage.isNotBlank()) {
            Text(state.errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        state.resultFile?.let { file ->
            AudioExportResultSection(file) {
                val err = openExportedFile(context, file)
                if (err.isNotBlank()) state.errorMessage = err
            }
        }
    }
}

@Composable
private fun AudioExportProgressSection(currentStep: Int, totalSteps: Int) {
    Text("جارٍ تحويل صفحة $currentStep من ${totalSteps.coerceAtLeast(1)} إلى صوت...", style = MaterialTheme.typography.bodyMedium)
    val progress = if (totalSteps > 0) (currentStep.toFloat() / totalSteps).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun AudioExportResultSection(file: ExportFileResult, onOpen: () -> Unit) {
    Text("تم إنشاء الملف الصوتي بنجاح (${formatArabicFileSize(file.sizeBytes)}).", style = MaterialTheme.typography.bodyMedium)
    AccessibleButton("فتح أو مشاركة الملف الصوتي", "فتح أو مشاركة الملف الصوتي", onOpen, modifier = Modifier.fillMaxWidth())
}
