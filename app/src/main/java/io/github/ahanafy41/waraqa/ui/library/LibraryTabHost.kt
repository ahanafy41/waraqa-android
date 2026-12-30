package io.github.ahanafy41.waraqa.ui.library

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ahanafy41.waraqa.WaraqaApplication
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.intake.LibraryPrefillSource
import io.github.ahanafy41.waraqa.service.OcrForegroundService
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import io.github.ahanafy41.waraqa.ui.reader.*
import kotlinx.coroutines.*

@Composable
fun LibraryTabHost(
    app: WaraqaApplication, config: OcrConfig, hasMandatoryModels: Boolean,
    showAddBookDialog: Boolean, pendingPrefill: LibraryPrefillSource?, activeReaderBookId: String?,
    onShowAddBook: (Boolean) -> Unit, onClearPrefill: () -> Unit,
    onOpenReader: (String?) -> Unit, onRequireModels: () -> Unit,
) {
    if (activeReaderBookId != null) {
        val readerVm: ReaderViewModel = viewModel(
            key = "reader_$activeReaderBookId",
            factory = ReaderViewModel.Factory(activeReaderBookId, app.bookStore, app.settingsStore, app.bookExportCoordinator),
        )
        ReaderScreen(readerVm, config.keepScreenOn, config.defaultExportFormats, onBack = { onOpenReader(null) })
        return
    }
    LibraryListAndDialogs(app, config, hasMandatoryModels, showAddBookDialog, pendingPrefill, onShowAddBook, onClearPrefill, onOpenReader, onRequireModels)
}

private class LibraryHostState {
    var books by mutableStateOf(emptyList<BookMeta>())
    var notice by mutableStateOf("")
    var exportTarget by mutableStateOf<BookMeta?>(null)
    var isExporting by mutableStateOf(false)
    var exportResults by mutableStateOf(emptyList<ExportFileResult>())
    var pendingDuplicate by mutableStateOf<PendingBookSubmission?>(null)
}

@Composable
private fun LibraryListAndDialogs(
    app: WaraqaApplication, config: OcrConfig, hasMandatoryModels: Boolean,
    showAddBookDialog: Boolean, pendingPrefill: LibraryPrefillSource?,
    onShowAddBook: (Boolean) -> Unit, onClearPrefill: () -> Unit,
    onOpenReader: (String?) -> Unit, onRequireModels: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val guard = remember { BookCreationGuard() }
    val activeJob by OcrForegroundService.progressFlow.collectAsState()
    val state = remember { LibraryHostState() }
    LaunchedEffect(activeJob.bookId, activeJob.status) { state.books = withContext(Dispatchers.IO) { app.bookStore.listBooks() } }
    LaunchedEffect(activeJob.bookId, activeJob.currentPage) {
        if (!activeJob.bookId.isNullOrBlank()) state.books = state.books.map { if (it.bookId == activeJob.bookId) it.copy(completedPages = activeJob.currentPage) else it }
    }
    LibraryMainContent(state.books, activeJob, state.notice, hasMandatoryModels, context, onShowAddBook, onOpenReader, onRequireModels, { t -> state.exportTarget = t; state.exportResults = emptyList() }) { id ->
        scope.launch(Dispatchers.IO) { app.bookStore.deleteBook(id); state.books = app.bookStore.listBooks() }
    }
    LibraryDialogsHost(
        showAddBookDialog, pendingPrefill, config, state.exportTarget, state.isExporting, state.exportResults, state.pendingDuplicate,
        { onShowAddBook(false); onClearPrefill() },
        { u, p, t, r, f -> onShowAddBook(false); onClearPrefill(); state.notice = "جارٍ تجهيز الكتاب وبدء القراءة..."; launchBookCreationGuarded(scope, guard, context, app, u, p, t, r, f, { state.pendingDuplicate = it; state.notice = "" }, { state.books = it }, onOpenReader) { state.notice = it } },
        { target, formats -> launchBookExport(scope, app, target, formats, config, { state.isExporting = it }, { state.exportResults = it }) { state.notice = it } },
        { state.exportTarget = null }, { id -> state.pendingDuplicate = null; onOpenReader(id) },
        { id -> state.pendingDuplicate = null; OcrForegroundService.startBookJob(context, id); onOpenReader(id) },
        { sub -> state.pendingDuplicate = null; state.notice = "جارٍ تجهيز الكتاب وبدء القراءة..."; launchForceBookCreation(scope, guard, context, app, sub, { state.books = it }, onOpenReader) { state.notice = it } },
        { state.pendingDuplicate = null },
    )
}

@Composable
private fun LibraryDialogsHost(
    showAddBookDialog: Boolean, pendingPrefill: LibraryPrefillSource?, config: OcrConfig,
    exportTarget: BookMeta?, isExporting: Boolean, exportResults: List<ExportFileResult>, pendingDuplicate: PendingBookSubmission?,
    onDismissAdd: () -> Unit, onConfirmAdd: (List<Uri>, Boolean, String, String, List<ExportFormat>) -> Unit,
    onStartExport: (BookMeta, List<ExportFormat>) -> Unit, onDismissExport: () -> Unit,
    onOpenExisting: (String) -> Unit, onResumeDuplicate: (String) -> Unit, onAddDuplicateAsNew: (PendingBookSubmission) -> Unit, onDismissDuplicate: () -> Unit,
) {
    if (showAddBookDialog) AddBookDialog(pendingPrefill, config.defaultExportFormats, onDismissAdd, onConfirmAdd)
    if (exportTarget != null) ExportResultsSheet(config.defaultExportFormats, isExporting, exportResults, { onStartExport(exportTarget, it) }, onDismissExport)
    if (pendingDuplicate != null) DuplicateBookDialog(pendingDuplicate.duplicate, { onOpenExisting(pendingDuplicate.duplicate.bookId) }, { onResumeDuplicate(pendingDuplicate.duplicate.bookId) }, { onAddDuplicateAsNew(pendingDuplicate) }, onDismissDuplicate)
}

@Composable
private fun LibraryMainContent(
    books: List<BookMeta>, activeJob: JobProgress, libraryNotice: String, hasMandatoryModels: Boolean, context: Context,
    onShowAddBook: (Boolean) -> Unit, onOpenReader: (String?) -> Unit, onRequireModels: () -> Unit,
    onExportBook: (BookMeta) -> Unit, onDeleteBook: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (libraryNotice.isNotBlank()) ThrottledStatusBanner(message = libraryNotice, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        LibraryScreen(
            books = books, activeJob = activeJob,
            onAddBookClick = { if (hasMandatoryModels) onShowAddBook(true) else onRequireModels() },
            onStopJob = { OcrForegroundService.stopCurrentJob(context) }, onOpenReader = onOpenReader,
            onResumeBook = { id -> if (hasMandatoryModels) { OcrForegroundService.startBookJob(context, id); onOpenReader(id) } else onRequireModels() },
            onExportBook = onExportBook, onDeleteBook = onDeleteBook, modifier = Modifier.weight(1f),
        )
    }
}

private fun launchBookExport(
    scope: CoroutineScope, app: WaraqaApplication, target: BookMeta, formats: List<ExportFormat>, config: OcrConfig,
    onExporting: (Boolean) -> Unit, onResults: (List<ExportFileResult>) -> Unit, onError: (String) -> Unit,
) {
    onExporting(true)
    scope.launch(Dispatchers.IO) {
        app.bookExportCoordinator.exportBook(target, formats, config).onSuccess(onResults).onFailure { onError(it.message ?: "تعذّر تصدير الكتاب.") }
        onExporting(false)
    }
}

private fun launchBookCreationGuarded(
    scope: CoroutineScope, guard: BookCreationGuard, context: Context, app: WaraqaApplication, uris: List<Uri>, isPdf: Boolean,
    title: String, rangeExpr: String, formats: List<ExportFormat>, onDuplicate: (PendingBookSubmission) -> Unit,
    onBooksUpdated: (List<BookMeta>) -> Unit, onOpenReader: (String?) -> Unit, onError: (String) -> Unit,
) {
    if (!guard.tryAcquire()) return
    scope.launch {
        try {
            val dup = checkDuplicateSubmission(context, app, uris, isPdf, title)
            if (dup != null) return@launch onDuplicate(PendingBookSubmission(uris, isPdf, title, rangeExpr, formats, dup))
            createAndStartBook(context, app, uris, isPdf, title, rangeExpr, formats)
                .onSuccess { id -> onBooksUpdated(withContext(Dispatchers.IO) { app.bookStore.listBooks() }); onOpenReader(id) }
                .onFailure { err -> onError(err.message ?: "تعذّر إضافة الكتاب.") }
        } finally { guard.release() }
    }
}

private fun launchForceBookCreation(
    scope: CoroutineScope, guard: BookCreationGuard, context: Context, app: WaraqaApplication, sub: PendingBookSubmission,
    onBooksUpdated: (List<BookMeta>) -> Unit, onOpenReader: (String?) -> Unit, onError: (String) -> Unit,
) {
    if (!guard.tryAcquire()) return
    scope.launch {
        try {
            createAndStartBook(context, app, sub.uris, sub.isPdf, sub.title, sub.rangeExpr, sub.formats)
                .onSuccess { id -> onBooksUpdated(withContext(Dispatchers.IO) { app.bookStore.listBooks() }); onOpenReader(id) }
                .onFailure { err -> onError(err.message ?: "تعذّر إضافة الكتاب.") }
        } finally { guard.release() }
    }
}
