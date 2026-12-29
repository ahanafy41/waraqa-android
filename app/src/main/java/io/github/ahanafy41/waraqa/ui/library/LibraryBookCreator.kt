package io.github.ahanafy41.waraqa.ui.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.ahanafy41.waraqa.WaraqaApplication
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.service.OcrForegroundService
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PendingBookSubmission(
    val uris: List<Uri>,
    val isPdf: Boolean,
    val title: String,
    val rangeExpr: String,
    val formats: List<ExportFormat>,
    val duplicate: BookMeta,
)

class BookCreationGuard {
    private val creating = AtomicBoolean(false)

    fun tryAcquire(): Boolean = creating.compareAndSet(false, true)

    fun release() = creating.set(false)
}

suspend fun checkDuplicateSubmission(
    context: Context,
    app: WaraqaApplication,
    sourceUris: List<Uri>,
    isPdf: Boolean,
    title: String,
): BookMeta? = withContext(Dispatchers.IO) {
    val firstUri = sourceUris.firstOrNull()
    val fingerprint = buildSourceFingerprint(context, sourceUris, isPdf)
    val pageCount = if (isPdf && firstUri != null) {
        runCatching { app.pdfRenderBridge.getPageCount(firstUri, null) }.getOrDefault(0)
    } else {
        sourceUris.size
    }
    app.bookStore.findDuplicateBook(firstUri?.toString(), title, pageCount, fingerprint)
}

suspend fun createAndStartBook(
    context: Context,
    app: WaraqaApplication,
    sourceUris: List<Uri>,
    isPdf: Boolean,
    title: String,
    pageRangeExpr: String,
    autoExportFormats: List<ExportFormat>,
): Result<String> = withContext(Dispatchers.IO) {
    val bookId = "book_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    val bookDir = app.bookStore.bookDir(bookId).apply { mkdirs() }
    val fingerprint = buildSourceFingerprint(context, sourceUris, isPdf)
    runCatching {
        val (persistUri, localPath, totalPages) = prepareBookSource(app, bookDir, sourceUris, isPdf)
        val pages = parseRequestedPagesOrThrow(pageRangeExpr, totalPages)
        val meta = buildNewBookMeta(bookId, title, isPdf, persistUri, localPath, fingerprint, totalPages, pages)
        app.bookStore.createBook(meta)
        OcrForegroundService.startBookJob(context, bookId, autoExportFormats)
        bookId
    }.onFailure { bookDir.deleteRecursively() }
}

private fun parseRequestedPagesOrThrow(pageRangeExpr: String, totalPages: Int): List<Int> = when (val parsed = PageRangeParser.parse(pageRangeExpr, totalPages)) {
    is PageRangeResult.Valid -> parsed.pages
    is PageRangeResult.Invalid -> throw IllegalArgumentException(parsed.messageAr)
}

private fun buildNewBookMeta(
    bookId: String, title: String, isPdf: Boolean, persistUri: String?, localPath: String?,
    fingerprint: String?, totalPages: Int, pages: List<Int>,
): BookMeta {
    val now = System.currentTimeMillis()
    return BookMeta(
        bookId = bookId, title = title,
        sourceType = if (isPdf) BookSourceType.PDF else BookSourceType.IMAGES,
        persistableUri = persistUri, localSourcePath = localPath, sourceFingerprint = fingerprint,
        totalPages = totalPages, requestedPages = pages, createdAtEpochMs = now, updatedAtEpochMs = now,
    )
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

private fun buildSourceFingerprint(context: Context, uris: List<Uri>, isPdf: Boolean): String? {
    val first = uris.firstOrNull() ?: return null
    val meta = queryUriNameAndSize(context, first)
    if (meta.second <= 0L) return null
    return if (isPdf) "pdf:${meta.first}:${meta.second}" else "img:${uris.size}:${meta.first}:${meta.second}"
}

private fun queryUriNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment.orEmpty()
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (nameIdx >= 0) name = cursor.getString(nameIdx).orEmpty()
            if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
        }
    }
    return name to size
}
