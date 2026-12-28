package io.github.ahanafy41.waraqa.ui.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.ahanafy41.waraqa.domain.ExportFileResult
import io.github.ahanafy41.waraqa.domain.ExportFormat
import io.github.ahanafy41.waraqa.domain.RunMetrics
import io.github.ahanafy41.waraqa.domain.formatPerformanceReportAr
import io.github.ahanafy41.waraqa.storage.RunMetricsStore
import io.github.ahanafy41.waraqa.ui.components.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportResultsSheet(
    defaultFormats: List<ExportFormat>, isExporting: Boolean, exportResults: List<ExportFileResult>,
    onStartExport: (List<ExportFormat>) -> Unit, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var selectedFormats by remember(defaultFormats) { mutableStateOf(defaultFormats.toSet()) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }
    var sheetNotice by remember { mutableStateOf("") }
    var lastMetrics by remember { mutableStateOf<RunMetrics?>(null) }
    LaunchedEffect(exportResults) { lastMetrics = loadBookMetricsWithExport(context, exportResults) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val src = pendingSaveFile
        pendingSaveFile = null
        if (uri != null && src != null) sheetNotice = copyFileToSafUri(context, src, uri)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ExportSheetContent(
            selectedFormats, isExporting, exportResults, sheetNotice, lastMetrics,
            onToggleFormat = { fmt, checked -> selectedFormats = if (checked) selectedFormats + fmt else selectedFormats - fmt },
            onStartExport = { onStartExport(selectedFormats.toList()) },
            onOpenFile = { item -> sheetNotice = openExportedFile(context, item) },
            onSaveFile = { file -> pendingSaveFile = file; saveLauncher.launch(file.name) },
            onShareFile = { item -> sheetNotice = shareExportedFile(context, item) },
            onDismiss = onDismiss,
        )
    }
}

private suspend fun loadBookMetricsWithExport(context: Context, exportResults: List<ExportFileResult>): RunMetrics? {
    val loaded = withContext(Dispatchers.IO) { RunMetricsStore(context.filesDir).load() }
    val bookMetrics = loaded?.takeIf { it.mode == "book" } ?: return null
    if (exportResults.isEmpty()) return bookMetrics
    return bookMetrics.copy(filesCount = exportResults.size, totalOutputBytes = exportResults.sumOf { it.sizeBytes })
}

@Composable
private fun ExportSheetContent(
    selectedFormats: Set<ExportFormat>, isExporting: Boolean, exportResults: List<ExportFileResult>,
    sheetNotice: String, lastMetrics: RunMetrics?,
    onToggleFormat: (ExportFormat, Boolean) -> Unit, onStartExport: () -> Unit,
    onOpenFile: (ExportFileResult) -> Unit, onSaveFile: (File) -> Unit,
    onShareFile: (ExportFileResult) -> Unit, onDismiss: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(16.dp).verticalScroll(rememberScrollState())) {
        SectionHeading(text = "تصدير الكتاب")
        ExportFormat.entries.forEach { fmt -> AccessibleCheckboxRow(fmt.labelAr, fmt in selectedFormats, { onToggleFormat(fmt, it) }) }
        AccessibleButton(if (isExporting) "جارٍ التصدير..." else "بدء التصدير الآن", onClick = onStartExport, enabled = !isExporting && selectedFormats.isNotEmpty(), modifier = Modifier.fillMaxWidth())
        ThrottledStatusBanner(message = sheetNotice)
        if (lastMetrics != null) OutlinedCard(modifier = Modifier.fillMaxWidth()) { Text(formatPerformanceReportAr(lastMetrics), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp)) }
        exportResults.forEach { item -> ExportResultCard(item, onOpenFile, onSaveFile, onShareFile) }
        AccessibleButton(label = "إغلاق", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ExportResultCard(
    item: ExportFileResult,
    onOpenFile: (ExportFileResult) -> Unit,
    onSaveFile: (File) -> Unit,
    onShareFile: (ExportFileResult) -> Unit,
) {
    val exportedFile = File(item.path)
    val summary = "${exportedFile.name}، الحجم ${formatArabicFileSize(item.sizeBytes)}"
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(12.dp)) {
            Text(text = summary, style = MaterialTheme.typography.bodyMedium)
            AccessibleButton("فتح الملف", "فتح ${exportedFile.name}", { onOpenFile(item) }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AccessibleButton("حفظ في الجهاز", "حفظ ${exportedFile.name} في الجهاز", { onSaveFile(exportedFile) }, modifier = Modifier.weight(1f))
                AccessibleButton("مشاركة الملف", "مشاركة ${exportedFile.name}", { onShareFile(item) }, modifier = Modifier.weight(1f))
            }
        }
    }
}

private fun copyFileToSafUri(context: Context, sourceFile: File, targetUri: Uri): String = runCatching {
    require(sourceFile.isFile) { "الملف المطلوب غير موجود." }
    context.contentResolver.openOutputStream(targetUri)?.use { out -> sourceFile.inputStream().use { inp -> inp.copyTo(out) } }
        ?: error("تعذّر فتح مسار الحفظ.")
    "تم حفظ ${sourceFile.name} في الجهاز بنجاح."
}.getOrElse { err -> err.message ?: "تعذّر حفظ الملف في الجهاز." }

private fun shareExportedFile(context: Context, item: ExportFileResult): String = runCatching {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(item.path))
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = resolveExportMime(item.format)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(shareIntent, "مشاركة الملف"))
    ""
}.getOrElse { "تعذّر فتح نافذة مشاركة الملف." }
