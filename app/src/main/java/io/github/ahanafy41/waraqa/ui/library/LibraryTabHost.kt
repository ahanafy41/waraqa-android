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
import io.github.ahanafy41.waraqa.service.OcrForegroundService
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import io.github.ahanafy41.waraqa.ui.reader.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

@Composable
fun LibraryTabHost(
    app: WaraqaApplication, config: OcrConfig, hasMandatoryModels: Boolean,
    showAddBookDialog: Boolean, pendingSharedPdf: Uri?, activeReaderBookId: String?,
    onShowAddBook: (Boolean) -> Unit, onClearSharedPdf: () -> Unit,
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
    LibraryListAndDialogs(app, config, hasMandatoryModels, showAddBookDialog, pendingSharedPdf, onShowAddBook, onClearSharedPdf, onOpenReader, onRequireModels)
}

@Composable
private fun LibraryListAndDialogs(
    app: WaraqaApplication, config: OcrConfig, hasMandatoryModels: Boolean,
    showAddBookDialog: Boolean, pendingSharedPdf: Uri?,
    onShowAddBook: (Boolean) -> Unit, onClearSharedPdf: () -> Unit,
    onOpenReader: (String?) -> Unit, onRequireModels: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeJob by OcrForegroundService.progressFlow.collectAsState()
    var books by remember { mutableStateOf(emptyList<BookMeta>()) }
    var libraryNotice by remember { mutableStateOf("") }
    var exportTarget by remember { mutableStateOf<BookMeta?>(null) }
    var isExporting by remember { mutableStateOf(false) }
    var exportResults by remember { mutableStateOf(emptyList<ExportFileResult>()) }
    LaunchedEffect(activeJob.bookId, activeJob.status) { books = withContext(Dispatchers.IO) { app.bookStore.listBooks() } }
    LaunchedEffect(activeJob.bookId, activeJob.currentPage) {
        if (!activeJob.bookId.isNullOrBlank()) books = books.map { if (it.bookId == activeJob.bookId) it.copy(completedPages = activeJob.currentPage) else it }
    }
    LibraryMainContent(books, activeJob, libraryNotice, hasMandatoryModels, context, onShowAddBook, onOpenReader, onRequireModels, { t -> exportTarget = t; exportResults = emptyList() }) { id ->
        scope.launch(Dispatchers.IO) { app.bookStore.deleteBook(id); books = app.bookStore.listBooks() }
    }
    LibraryDialogsHost(showAddBookDialog, pendingSharedPdf, config, exportTarget, isExporting, exportResults, { onShowAddBook(false); onClearSharedPdf() }, { uris, isPdf, title, rangeExpr, formats ->
        onShowAddBook(false); onClearSharedPdf(); libraryNotice = "جارٍ تجهيز الكتاب وبدء القراءة..."
        launchBookCreation(scope, context, app, uris, isPdf, title, rangeExpr, formats, { books = it }, onOpenReader) { libraryNotice = it }
    }, { target, formats -> launchBookExport(scope, app, target, formats, config, { isExporting = it }, { exportResults = it }) { libraryNotice = it } }, { exportTarget = null })
}

@Composable
private fun LibraryDialogsHost(
    showAddBookDialog: Boolean, pendingSharedPdf: Uri?, config: OcrConfig,
    exportTarget: BookMeta?, isExporting: Boolean, exportResults: List<ExportFileResult>,
    onDismissAdd: () -> Unit, onConfirmAdd: (List<Uri>, Boolean, String, String, List<ExportFormat>) -> Unit,
    onStartExport: (BookMeta, List<ExportFormat>) -> Unit, onDismissExport: () -> Unit,
) {
    if (showAddBookDialog) AddBookDialog(pendingSharedPdf, config.defaultExportFormats, onDismissAdd, onConfirmAdd)
    if (exportTarget != null) ExportResultsSheet(config.defaultExportFormats, isExporting, exportResults, { onStartExport(exportTarget, it) }, onDismissExport)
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

private fun launchBookCreation(
    scope: CoroutineScope, context: Context, app: WaraqaApplication, uris: List<Uri>, isPdf: Boolean,
    title: String, rangeExpr: String, formats: List<ExportFormat>,
    onBooksUpdated: (List<BookMeta>) -> Unit, onOpenReader: (String?) -> Unit, onError: (String) -> Unit,
) {
    scope.launch {
        createAndStartBook(context, app, uris, isPdf, title, rangeExpr, formats)
            .onSuccess { id -> onBooksUpdated(withContext(Dispatchers.IO) { app.bookStore.listBooks() }); onOpenReader(id) }
            .onFailure { err -> onError(err.message ?: "تعذّر إضافة الكتاب.") }
    }
}

private suspend fun createAndStartBook(
    context: Context, app: WaraqaApplication, sourceUris: List<Uri>, isPdf: Boolean,
    title: String, pageRangeExpr: String, autoExportFormats: List<ExportFormat>,
): Result<String> = withContext(Dispatchers.IO) {
    val bookId = "book_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    val bookDir = app.bookStore.bookDir(bookId).apply { mkdirs() }
    runCatching {
        val (persistUri, localPath, totalPages) = prepareBookSource(app, bookDir, sourceUris, isPdf)
        val parsed = PageRangeParser.parse(pageRangeExpr, totalPages)
        val pages = when (parsed) {
            is PageRangeResult.Valid -> parsed.pages
            is PageRangeResult.Invalid -> throw IllegalArgumentException(parsed.messageAr)
        }
        val now = System.currentTimeMillis()
        val meta = BookMeta(bookId, title, if (isPdf) BookSourceType.PDF else BookSourceType.IMAGES, persistUri, localPath, totalPages, pages, createdAtEpochMs = now, updatedAtEpochMs = now)
        app.bookStore.createBook(meta)
        OcrForegroundService.startBookJob(context, bookId, autoExportFormats)
        bookId
    }.onFailure { bookDir.deleteRecursively() }
}

private fun prepareBookSource(app: WaraqaApplication, bookDir: File, sourceUris: List<Uri>, isPdf: Boolean): Triple<String?, String?, Int> {
    if (isPdf) {
        val (persistUri, localPath) = app.pdfRenderBridge.acquirePersistableOrCopy(sourceUris.first(), File(bookDir, "source.pdf"))
        val count = app.pdfRenderBridge.getPageCount(persistUri?.let(Uri::parse), localPath?.let(::File))
        return Triple(persistUri, localPath, count)
    }
    val imagesDir = File(bookDir, "source_images")
    app.imageInputSource.prepareImageBatch(sourceUris, imagesDir)
    return Triple(null, imagesDir.absolutePath, sourceUris.size)
}
