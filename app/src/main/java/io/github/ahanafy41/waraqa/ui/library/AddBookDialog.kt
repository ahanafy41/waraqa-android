package io.github.ahanafy41.waraqa.ui.library

import android.content.Context
import android.net.Uri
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
import io.github.ahanafy41.waraqa.intake.LibraryPrefillSource
import io.github.ahanafy41.waraqa.ui.components.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val MAX_PDF_PAGES_BOUND = 100_000
private const val MIN_ROW_HEIGHT_DP = 48
private const val MIME_PDF = "application/pdf"
private const val MIME_IMAGE = "image/*"
private const val ERR_NO_SOURCE_AR = "يرجى اختيار ملف PDF أو صور صفحات أولاً."
private const val ERR_NO_TITLE_AR = "يرجى إدخال عنوان للكتاب."

private class AddBookFormState(prefilled: LibraryPrefillSource?, defaultFormats: List<ExportFormat>) {
    var sourceUris by mutableStateOf(prefilled?.uris.orEmpty())
    var isPdf by mutableStateOf(prefilled?.isPdf ?: false)
    var title by mutableStateOf(prefilled?.suggestedTitle.orEmpty())
    var pageRangeExpr by mutableStateOf("")
    var autoExport by mutableStateOf(false)
    var selectedFormats by mutableStateOf(defaultFormats.toSet())
    var errorMessage by mutableStateOf<String?>(null)
    var isResolvingSource by mutableStateOf(false)
    var isSubmitting by mutableStateOf(false)

    fun beginSourceSelection(uris: List<Uri>, pdfSource: Boolean) {
        sourceUris = uris
        isPdf = pdfSource
        errorMessage = null
        isResolvingSource = true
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
    prefilledSource: LibraryPrefillSource? = null, defaultExportFormats: List<ExportFormat> = emptyList(),
    onDismiss: () -> Unit, onConfirm: (List<Uri>, Boolean, String, String, List<ExportFormat>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val form = remember(prefilledSource) { AddBookFormState(prefilledSource, defaultExportFormats) }
    LaunchedEffect(prefilledSource) {
        val uris = prefilledSource?.uris.orEmpty()
        if (uris.isEmpty() || form.title.isNotBlank()) return@LaunchedEffect
        form.isResolvingSource = true
        resolveAndApplyTitle(context, form, uris)
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) applyPickedSelection(scope, context, form, listOf(uri), pdfSource = true)
    }
    val imagesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        applyPickedSelection(scope, context, form, uris, pdfSource = false)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "إضافة كتاب جديد") },
        text = { AddBookFormFields(form, { pdfPicker.launch(arrayOf(MIME_PDF)) }, { imagesPicker.launch(arrayOf(MIME_IMAGE)) }) },
        confirmButton = { AccessibleButton(label = "بدء القراءة والتحويل", enabled = !form.isResolvingSource && !form.isSubmitting, onClick = { submitAddBook(form, onConfirm) }) },
        dismissButton = { AccessibleButton(label = "إلغاء", onClick = onDismiss) },
    )
}

private fun applyPickedSelection(scope: CoroutineScope, context: Context, form: AddBookFormState, uris: List<Uri>, pdfSource: Boolean) {
    if (uris.isEmpty()) return
    form.beginSourceSelection(uris, pdfSource)
    scope.launch { resolveAndApplyTitle(context, form, uris) }
}
private suspend fun resolveAndApplyTitle(context: Context, form: AddBookFormState, uris: List<Uri>) {
    try {
        val resolved = resolvePickedSourceTitle(context, uris)
        if (form.sourceUris == uris && form.title.isBlank()) form.title = resolved
    } finally {
        if (form.sourceUris == uris) form.isResolvingSource = false
    }
}
private fun submitAddBook(form: AddBookFormState, onConfirm: (List<Uri>, Boolean, String, String, List<ExportFormat>) -> Unit) {
    if (form.isSubmitting) return
    val issue = form.validate()
    if (issue != null) return run { form.errorMessage = issue }
    form.isSubmitting = true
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
    val toggleModifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = MIN_ROW_HEIGHT_DP.dp)
        .toggleable(form.autoExport, role = Role.Switch) { form.autoExport = it }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = toggleModifier) {
        Text(text = "تصدير تلقائي بعد انتهاء التحويل", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = form.autoExport, onCheckedChange = null)
    }
    if (!form.autoExport) return
    ExportFormat.entries.forEach { fmt ->
        AccessibleCheckboxRow(label = fmt.labelAr, checked = fmt in form.selectedFormats, onCheckedChange = { form.toggleFormat(fmt, it) })
    }
}
