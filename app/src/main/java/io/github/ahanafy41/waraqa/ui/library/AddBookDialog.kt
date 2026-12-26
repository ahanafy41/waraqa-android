package io.github.ahanafy41.waraqa.ui.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.ui.components.*

private const val MAX_PDF_PAGES_BOUND = 100_000
private const val MIN_ROW_HEIGHT_DP = 48
private const val MIME_PDF = "application/pdf"
private const val MIME_IMAGE = "image/*"
private const val ERR_NO_SOURCE_AR = "يرجى اختيار ملف PDF أو صور صفحات أولاً."
private const val ERR_NO_TITLE_AR = "يرجى إدخال عنوان للكتاب."

private class AddBookFormState(prefilledPdfUri: Uri?, initialTitle: String, defaultFormats: List<ExportFormat>) {
    var sourceUris by mutableStateOf(listOfNotNull(prefilledPdfUri))
    var isPdf by mutableStateOf(prefilledPdfUri != null)
    var title by mutableStateOf(initialTitle)
    var pageRangeExpr by mutableStateOf("")
    var autoExport by mutableStateOf(false)
    var selectedFormats by mutableStateOf(defaultFormats.toSet())
    var errorMessage by mutableStateOf<String?>(null)

    fun applyPicked(context: Context, uris: List<Uri>, pdfSource: Boolean) {
        if (uris.isEmpty()) return
        uris.forEach { uri -> takeReadPermission(context, uri) }
        sourceUris = uris
        isPdf = pdfSource
        if (title.isBlank()) title = resolveDisplayTitle(context, uris.first())
        errorMessage = null
    }

    fun toggleFormat(format: ExportFormat, checked: Boolean) {
        selectedFormats = if (checked) selectedFormats + format else selectedFormats - format
    }

    fun validate(): String? {
        if (sourceUris.isEmpty()) return ERR_NO_SOURCE_AR
        if (title.isBlank()) return ERR_NO_TITLE_AR
        if (pageRangeExpr.isBlank()) return null
        val bound = if (isPdf) MAX_PDF_PAGES_BOUND else sourceUris.size
        return (PageRangeParser.parse(pageRangeExpr, bound) as? PageRangeResult.Invalid)?.messageAr
    }
}

@Composable
fun AddBookDialog(
    prefilledPdfUri: Uri? = null,
    defaultExportFormats: List<ExportFormat> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (List<Uri>, Boolean, String, String, List<ExportFormat>) -> Unit,
) {
    val context = LocalContext.current
    val form = remember(prefilledPdfUri) {
        AddBookFormState(prefilledPdfUri, prefilledPdfUri?.let { resolveDisplayTitle(context, it) }.orEmpty(), defaultExportFormats)
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) form.applyPicked(context, listOf(uri), pdfSource = true)
    }
    val imagesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        form.applyPicked(context, uris, pdfSource = false)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "إضافة كتاب جديد") },
        text = { AddBookFormFields(form, { pdfPicker.launch(arrayOf(MIME_PDF)) }, { imagesPicker.launch(arrayOf(MIME_IMAGE)) }) },
        confirmButton = { AccessibleButton(label = "بدء القراءة والتحويل", onClick = { submitAddBook(form, onConfirm) }) },
        dismissButton = { AccessibleButton(label = "إلغاء", onClick = onDismiss) },
    )
}

private fun submitAddBook(form: AddBookFormState, onConfirm: (List<Uri>, Boolean, String, String, List<ExportFormat>) -> Unit) {
    val issue = form.validate()
    if (issue != null) return run { form.errorMessage = issue }
    val formats = if (form.autoExport) form.selectedFormats.toList() else emptyList()
    onConfirm(form.sourceUris, form.isPdf, form.title.trim(), form.pageRangeExpr.trim(), formats)
}

@Composable
private fun AddBookFormFields(form: AddBookFormState, onPickPdf: () -> Unit, onPickImages: () -> Unit) {
    val summary = when {
        form.sourceUris.isEmpty() -> ""
        form.isPdf -> "تم اختيار ملف PDF جاهز للتحويل."
        else -> "تم اختيار ${form.sourceUris.size} صورة صفحات."
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        AccessibleButton(label = "اختيار ملف PDF", onClick = onPickPdf, modifier = Modifier.fillMaxWidth())
        AccessibleButton(label = "اختيار صور صفحات متعددة", onClick = onPickImages, modifier = Modifier.fillMaxWidth())
        if (summary.isNotBlank()) Text(text = summary, style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(value = form.title, onValueChange = { form.title = it; form.errorMessage = null }, label = { Text("عنوان الكتاب") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = form.pageRangeExpr, onValueChange = { form.pageRangeExpr = it; form.errorMessage = null }, label = { Text("نطاق الصفحات، مثال 1-20 أو 25، اتركه فارغاً للكتاب كاملاً") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        AutoExportToggleBlock(form)
        if (!form.errorMessage.isNullOrBlank()) Text(text = form.errorMessage.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AutoExportToggleBlock(form: AddBookFormState) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = MIN_ROW_HEIGHT_DP.dp).toggleable(form.autoExport, role = Role.Switch) { form.autoExport = it },
    ) {
        Text(text = "تصدير تلقائي بعد انتهاء التحويل", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = form.autoExport, onCheckedChange = null)
    }
    if (!form.autoExport) return
    ExportFormat.entries.forEach { fmt ->
        AccessibleCheckboxRow(label = fmt.labelAr, checked = fmt in form.selectedFormats, onCheckedChange = { form.toggleFormat(fmt, it) })
    }
}

private fun takeReadPermission(context: Context, uri: Uri) {
    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
}

private fun resolveDisplayTitle(context: Context, uri: Uri): String {
    val rawName = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull().orEmpty()
    return PathSanitizer.sanitizeName(rawName.substringBeforeLast('.', rawName), fallbackPrefix = "كتاب")
}
