package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import io.github.ahanafy41.waraqa.domain.UiPage
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

class BookStore(private val filesDir: File) {
    private val booksRoot: File = File(filesDir, BOOKS_DIR)
    private val exportsRoot: File = File(filesDir, EXPORTS_DIR)

    fun bookDir(bookId: String): File {
        validateBookId(bookId)
        return PathSanitizer.requireInsideDir(booksRoot, File(booksRoot, bookId))
    }

    fun exportsDir(bookId: String): File {
        validateBookId(bookId)
        return PathSanitizer.requireInsideDir(exportsRoot, File(exportsRoot, bookId))
    }

    fun createBook(meta: BookMeta): BookMeta {
        val sanitizedTitle = PathSanitizer.sanitizeName(meta.title, nowMillis = meta.createdAtEpochMs)
        val normalized = meta.copy(title = sanitizedTitle)
        File(bookDir(normalized.bookId), PAGES_DIR).mkdirs()
        saveMeta(normalized)
        return normalized
    }

    fun saveMeta(meta: BookMeta) {
        val target = PathSanitizer.requireInsideDir(booksRoot, File(bookDir(meta.bookId), META_FILE))
        writeAtomically(target, JSON_CODEC.encodeToString(BookMeta.serializer(), meta))
    }

    fun loadMeta(bookId: String): BookMeta? {
        val target = PathSanitizer.requireInsideDir(booksRoot, File(bookDir(bookId), META_FILE))
        if (!target.isFile) return null
        return runCatching { JSON_CODEC.decodeFromString(BookMeta.serializer(), target.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun savePageJson(bookId: String, pageNumber: Int, rawPageJson: String) {
        require(pageNumber >= 1) { "pageNumber must be >= 1" }
        writeAtomically(resolvePageFile(bookId, pageNumber), rawPageJson)
    }

    fun loadUiPage(bookId: String, pageNumber: Int): UiPage? {
        if (pageNumber < 1) return null
        val pageFile = resolvePageFile(bookId, pageNumber)
        if (!pageFile.isFile) return null
        return runCatching { JSON_CODEC.decodeFromString(UiPage.serializer(), pageFile.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun loadCompletedPageNumbers(bookId: String): Set<Int> {
        val pagesDir = PathSanitizer.requireInsideDir(booksRoot, File(bookDir(bookId), PAGES_DIR))
        val entries = pagesDir.listFiles() ?: return emptySet()
        return entries.mapNotNull { candidate ->
            PAGE_FILE_REGEX.matchEntire(candidate.name)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it >= 1 }
        }.toSortedSet()
    }

    fun updateReadingPosition(
        bookId: String,
        pageNumber: Int,
        lineIndex: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): BookMeta? {
        val existing = loadMeta(bookId) ?: return null
        val updated = existing.copy(
            lastReadPage = maxOf(1, pageNumber),
            lastReadLineIndex = maxOf(0, lineIndex),
            updatedAtEpochMs = nowEpochMs,
        )
        saveMeta(updated)
        return updated
    }

    fun listBooks(): List<BookMeta> {
        val entries = booksRoot.listFiles() ?: return emptyList()
        return entries
            .filter { dir -> dir.isDirectory }
            .mapNotNull { dir -> runCatching { loadMeta(dir.name) }.getOrNull() }
            .sortedByDescending { meta -> meta.updatedAtEpochMs }
    }

    fun deleteBook(bookId: String): Boolean {
        val targetBookDir = bookDir(bookId)
        val targetExportDir = exportsDir(bookId)
        if (targetExportDir.exists()) targetExportDir.deleteRecursively()
        return if (targetBookDir.exists()) targetBookDir.deleteRecursively() else false
    }

    private fun resolvePageFile(bookId: String, pageNumber: Int): File {
        val pagesDir = File(bookDir(bookId), PAGES_DIR)
        val fileName = String.format(Locale.US, PAGE_FILE_FORMAT, pageNumber)
        return PathSanitizer.requireInsideDir(booksRoot, File(pagesDir, fileName))
    }

    private fun validateBookId(bookId: String) {
        val invalid = bookId.isBlank() ||
            bookId.contains('/') ||
            bookId.contains('\\') ||
            bookId.contains("..") ||
            bookId.contains('\u0000')
        if (invalid) throw SecurityException("Invalid bookId: $bookId")
    }

    private fun writeAtomically(targetFile: File, content: String) {
        val parentDir = targetFile.parentFile ?: throw IllegalStateException("Missing parent directory")
        parentDir.mkdirs()
        val stagingFile = File(parentDir, "${targetFile.name}.${System.nanoTime()}.tmp")
        try {
            stagingFile.writeText(content, Charsets.UTF_8)
            try {
                Files.move(stagingFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(stagingFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (stagingFile.exists()) stagingFile.delete()
        }
    }

    companion object {
        private const val BOOKS_DIR = "books"
        private const val EXPORTS_DIR = "exports"
        private const val PAGES_DIR = "pages"
        private const val META_FILE = "meta.json"
        private const val PAGE_FILE_FORMAT = "page_%04d.json"
        private val PAGE_FILE_REGEX = Regex("^page_(\\d+)\\.json$")
        private val JSON_CODEC = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
