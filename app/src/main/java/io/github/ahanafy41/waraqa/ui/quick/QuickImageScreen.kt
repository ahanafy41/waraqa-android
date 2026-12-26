package io.github.ahanafy41.waraqa.ui.quick

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.ui.components.*
import io.github.ahanafy41.waraqa.ui.reader.ReaderLineRow

private const val MIN_LINE_HEIGHT_DP = 48
private const val ACTION_COPY_LINE_AR = "نسخ هذا السطر"
private const val MIME_IMAGE = "image/*"
private const val MIME_PLAIN_TEXT = "text/plain"
private const val DEFAULT_EXPORT_FILENAME = "waraqa_quick_image.txt"

@Composable
fun QuickImageScreen(
    viewModel: QuickImageViewModel,
    sharedImageUri: Uri? = null,
    onSharedImageConsumed: () -> Unit = {},
    onOpenModelSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    var localNotice by remember { mutableStateOf("") }
    val firstLineFocus = remember { FocusRequester() }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { localNotice = ""; viewModel.readImage(uri) }
    }
    val saveTxtPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME_PLAIN_TEXT)) { uri ->
        if (uri != null) localNotice = saveTextToSafUri(context, viewModel.fullExtractedText(), uri)
    }
    LaunchedEffect(Unit) { viewModel.refreshModelReadiness() }
    LaunchedEffect(sharedImageUri) {
        if (sharedImageUri != null) { localNotice = ""; viewModel.readImage(sharedImageUri); onSharedImageConsumed() }
    }
    LaunchedEffect(uiState.resultGeneration) {
        if (uiState.resultGeneration > 0 && uiState.lines.isNotEmpty()) runCatching { firstLineFocus.requestFocus() }
    }
    QuickImageBody(
        uiState = uiState, bannerText = localNotice.ifBlank { uiState.statusMessage }, firstLineFocus = firstLineFocus,
        onOpenModelSetup = onOpenModelSetup, onPickImage = { imagePicker.launch(arrayOf(MIME_IMAGE)) },
        onFullPageChange = viewModel::setFullPage, onAutoCropChange = viewModel::setAutoCrop, onSplitLinesChange = viewModel::setSplitLines,
        onCopyLine = { text -> localNotice = copyToClipboard(context, text, "تم نسخ السطر") },
        onCopyAll = { localNotice = copyToClipboard(context, viewModel.fullExtractedText(), "تم نسخ النص كله") },
        onSaveTxt = { saveTxtPicker.launch(DEFAULT_EXPORT_FILENAME) }, modifier = modifier,
    )
}

@Composable
private fun QuickImageBody(
    uiState: QuickImageUiState, bannerText: String, firstLineFocus: FocusRequester,
    onOpenModelSetup: () -> Unit, onPickImage: () -> Unit, onFullPageChange: (Boolean) -> Unit,
    onAutoCropChange: (Boolean) -> Unit, onSplitLinesChange: (Boolean) -> Unit,
    onCopyLine: (String) -> Unit, onCopyAll: () -> Unit, onSaveTxt: () -> Unit, modifier: Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = modifier.fillMaxSize().padding(16.dp)) {
        SectionHeading(text = "قراءة صورة سريعة")
        QuickActionHeader(uiState, onOpenModelSetup, onPickImage)
        AccessibleCheckboxRow("معاملة الصورة كصفحة كاملة", uiState.fullPage, onFullPageChange)
        AccessibleCheckboxRow("قص الهوامش تلقائياً", uiState.autoCrop, onAutoCropChange)
        AccessibleCheckboxRow("تقسيم السطور المتعددة", uiState.splitLines, onSplitLinesChange)
        ThrottledStatusBanner(message = bannerText)
        QuickResultsList(uiState.lines, uiState.announceBlockRoles, firstLineFocus, onCopyLine, Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            AccessibleButton("نسخ النص كله", onClick = onCopyAll, enabled = uiState.lines.isNotEmpty(), modifier = Modifier.weight(1f))
            AccessibleButton("حفظ كملف نصي", onClick = onSaveTxt, enabled = uiState.lines.isNotEmpty(), modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun QuickActionHeader(uiState: QuickImageUiState, onOpenModelSetup: () -> Unit, onPickImage: () -> Unit) {
    if (!uiState.hasMandatoryModels) {
        Text(text = "يلزم تحميل نماذج القراءة الأساسية مرة واحدة للعمل بدون إنترنت.", style = MaterialTheme.typography.bodyMedium)
        AccessibleButton(label = "الانتقال لإعداد وتحميل النماذج", onClick = onOpenModelSetup, modifier = Modifier.fillMaxWidth())
        return
    }
    AccessibleButton(
        label = if (uiState.isProcessing) "جارٍ القراءة..." else "اختيار صورة من الجهاز",
        onClick = onPickImage, enabled = !uiState.isProcessing, modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun QuickResultsList(
    rows: List<ReaderLineRow>, announceBlockRoles: Boolean, firstLineFocus: FocusRequester,
    onCopyLine: (String) -> Unit, modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) {
        Text(text = "اختر صورة لاستخراج نصها سطراً بسطر.", style = MaterialTheme.typography.bodyMedium, modifier = modifier.padding(top = 8.dp))
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier.fillMaxWidth()) {
        items(rows, key = { row -> row.flatIndex }) { row ->
            val spoken = if (announceBlockRoles && row.isBlockStart && row.blockPrefixAr != null) "${row.blockPrefixAr}: ${row.text}" else row.text
            val lineModifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = MIN_LINE_HEIGHT_DP.dp)
                .then(if (row.flatIndex == 0) Modifier.focusRequester(firstLineFocus) else Modifier)
                .focusable().clickable(onClickLabel = ACTION_COPY_LINE_AR) { onCopyLine(row.text) }
                .semantics(mergeDescendants = true) {
                    contentDescription = spoken
                    customActions = listOf(CustomAccessibilityAction(ACTION_COPY_LINE_AR) { onCopyLine(row.text); true })
                }
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small, modifier = lineModifier) {
                Text(text = spoken, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(12.dp))
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String, successMsg: String): String {
    if (text.isBlank()) return "لا يوجد نص للنسخ"
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return "تعذّر الوصول إلى الحافظة"
    clipboard.setPrimaryClip(ClipData.newPlainText("waraqa_quick", text))
    return successMsg
}

private fun saveTextToSafUri(context: Context, content: String, targetUri: Uri): String = runCatching {
    require(content.isNotBlank()) { "لا يوجد نص لحفظه." }
    context.contentResolver.openOutputStream(targetUri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(content) } ?: error("تعذّر فتح مسار الحفظ.")
    "تم حفظ الملف النصي بنجاح."
}.getOrElse { err -> err.message ?: "تعذّر حفظ الملف النصي." }
