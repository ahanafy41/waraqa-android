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
import androidx.compose.material3.*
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
    viewModel: QuickImageViewModel, sharedImageUris: List<Uri> = emptyList(), onSharedImageConsumed: () -> Unit = {},
    onOpenModelSetup: () -> Unit, modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    var localNotice by remember { mutableStateOf("") }
    val firstLineFocus = remember { FocusRequester() }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) { localNotice = ""; viewModel.readImages(uris) }
    }
    val saveTxtPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME_PLAIN_TEXT)) { uri ->
        if (uri != null) localNotice = saveTextToSafUri(context, viewModel.fullExtractedText(), uri)
    }
    LaunchedEffect(Unit) { viewModel.refreshModelReadiness() }
    LaunchedEffect(sharedImageUris) { if (sharedImageUris.isNotEmpty()) { localNotice = ""; viewModel.readImages(sharedImageUris); onSharedImageConsumed() } }
    LaunchedEffect(uiState.resultGeneration) { if (uiState.resultGeneration > 0 && uiState.lines.isNotEmpty()) runCatching { firstLineFocus.requestFocus() } }
    QuickImageScaffold(
        uiState, localNotice.ifBlank { uiState.statusMessage }, firstLineFocus, onOpenModelSetup, { imagePicker.launch(arrayOf(MIME_IMAGE)) },
        viewModel::setFullPage, viewModel::setAutoCrop, viewModel::setSplitLines,
        { text -> localNotice = copyToClipboard(context, text, "تم نسخ السطر") },
        { localNotice = copyToClipboard(context, viewModel.fullExtractedText(), "تم نسخ النص كله") },
        { saveTxtPicker.launch(DEFAULT_EXPORT_FILENAME) }, modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickImageScaffold(
    uiState: QuickImageUiState, bannerText: String, firstLineFocus: FocusRequester,
    onOpenModelSetup: () -> Unit, onPickImage: () -> Unit, onFullPageChange: (Boolean) -> Unit,
    onAutoCropChange: (Boolean) -> Unit, onSplitLinesChange: (Boolean) -> Unit,
    onCopyLine: (String) -> Unit, onCopyAll: () -> Unit, onSaveTxt: () -> Unit, modifier: Modifier,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("قراءة صورة سريعة", style = MaterialTheme.typography.headlineSmall) }) },
        bottomBar = { if (uiState.lines.isNotEmpty()) QuickExportBar(onCopyAll, onSaveTxt) },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp, vertical = 8.dp)) {
            QuickActionHeader(uiState, onOpenModelSetup, onPickImage)
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    AccessibleCheckboxRow("معاملة الصورة كصفحة كاملة", uiState.fullPage, onFullPageChange)
                    AccessibleCheckboxRow("قص الهوامش تلقائياً", uiState.autoCrop, onAutoCropChange)
                    AccessibleCheckboxRow("تقسيم السطور المتعددة", uiState.splitLines, onSplitLinesChange)
                }
            }
            ThrottledStatusBanner(message = bannerText)
            QuickResultsList(uiState.lines, uiState.announceBlockRoles, firstLineFocus, onCopyLine, Modifier.weight(1f))
        }
    }
}

@Composable
private fun QuickExportBar(onCopyAll: () -> Unit, onSaveTxt: () -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            AccessibleTonalButton("نسخ النص كله", onClick = onCopyAll, modifier = Modifier.weight(1f))
            AccessibleButton("حفظ كملف نصي", onClick = onSaveTxt, modifier = Modifier.weight(1f))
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
        label = if (uiState.isProcessing) "جارٍ القراءة..." else "اختيار صورة أو أكثر من الجهاز",
        onClick = onPickImage, enabled = !uiState.isProcessing, modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun QuickResultsList(
    rows: List<ReaderLineRow>, announceBlockRoles: Boolean, firstLineFocus: FocusRequester,
    onCopyLine: (String) -> Unit, modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) {
        Text(text = "اختر صورة لاستخراج نصها سطراً بسطر.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(top = 8.dp))
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier.fillMaxWidth()) {
        items(rows, key = { row -> row.flatIndex }) { row ->
            val spoken = if (announceBlockRoles && row.isBlockStart && row.blockPrefixAr != null) "${row.blockPrefixAr}: ${row.text}" else row.text
            val lineModifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = MIN_LINE_HEIGHT_DP.dp)
                .then(if (row.flatIndex == 0) Modifier.focusRequester(firstLineFocus) else Modifier)
                .focusable().clickable(onClickLabel = ACTION_COPY_LINE_AR) { onCopyLine(row.text) }
                .clearAndSetSemantics {
                    contentDescription = spoken
                    customActions = listOf(CustomAccessibilityAction(ACTION_COPY_LINE_AR) { onCopyLine(row.text); true })
                }
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, shape = MaterialTheme.shapes.small, modifier = lineModifier) {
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
