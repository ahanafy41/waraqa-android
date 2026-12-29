package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.BookBookmark
import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import io.github.ahanafy41.waraqa.domain.UiPage
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

class BookStore(private val filesDir: File) {
    private val booksRoot: File = File(filesDir, BOOKS_DIR)
    private val exportsRoot: File = File(filesDir, EXPORTS_DIR)
    private val metaLock = Any()
    private val cacheLock = Any()
    private val pageCache = object : LinkedHashMap<String, UiPage>(CACHE_INITIAL_CAPACITY, CACHE_LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, UiPage>?): Boolean = size > MAX_CACHED_PAGES
    }

    fun bookDir(bookId: String): File {
        validateBookIdOrThrow(bookId)
        return PathSanitizer.requireInsideDir(booksRoot, File(booksRoot, bookId))
    }

    fun exportsDir(bookId: String): File {
        validateBookIdOrThrow(bookId)
        return PathSanitizer.requireInsideDir(exportsRoot, File(exportsRoot, bookId))
    }

    fun createBook(meta: BookMeta): BookMeta {
        val sanitizedTitle = PathSanitizer.sanitizeName(meta.title, nowMillis = meta.createdAtEpochMs)
        val normalized = meta.copy(title = sanitizedTitle)
        File(bookDir(normalized.bookId), PAGES_DIR).mkdirs()
        saveMeta(normalized)
        return normalized
    }

    fun saveMeta(meta: BookMeta) = synchronized(metaLock) {
        val target = PathSanitizer.requireInsideDir(booksRoot, File(bookDir(meta.bookId), META_FILE))
        writeTextAtomically(target, JSON_CODEC.encodeToString(BookMeta.serializer(), meta))
    }

    fun loadMeta(bookId: String): BookMeta? {
        val target = PathSanitizer.requireInsideDir(booksRoot, File(bookDir(bookId), META_FILE))
        if (!target.isFile) return null
        return runCatching { JSON_CODEC.decodeFromString(BookMeta.serializer(), target.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun savePageJson(bookId: String, pageNumber: Int, rawPageJson: String) {
        require(pageNumber >= 1) { "pageNumber must be >= 1" }
        writeTextAtomically(resolvePageFile(bookId, pageNumber), rawPageJson)
        synchronized(cacheLock) { pageCache.remove(pageCacheKey(bookId, pageNumber)) }
    }

    fun saveUiPage(bookId: String, page: UiPage) {
        savePageJson(bookId, page.pageNumber, JSON_CODEC.encodeToString(UiPage.serializer(), page))
        synchronized(cacheLock) { pageCache[pageCacheKey(bookId, page.pageNumber)] = page }
    }

    fun loadUiPage(bookId: String, pageNumber: Int): UiPage? {
        if (pageNumber < 1) return null
        val key = pageCacheKey(bookId, pageNumber)
        val cached = synchronized(cacheLock) { pageCache[key] }
        if (cached != null) return cached
        val pageFile = resolvePageFile(bookId, pageNumber)
        if (!pageFile.isFile) return null
        val decoded = runCatching { JSON_CODEC.decodeFromString(UiPage.serializer(), pageFile.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        synchronized(cacheLock) { pageCache[key] = decoded }
        return decoded
    }

    fun loadCompletedPageNumbers(bookId: String): Set<Int> {
        val pagesDir = PathSanitizer.requireInsideDir(booksRoot, File(bookDir(bookId), PAGES_DIR))
        val entries = pagesDir.listFiles() ?: return emptySet()
        return entries.mapNotNull { candidate -> PAGE_FILE_REGEX.matchEntire(candidate.name)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it >= 1 } }.toSortedSet()
    }

    fun updateReadingPosition(bookId: String, pageNumber: Int, lineIndex: Int, nowEpochMs: Long = System.currentTimeMillis()): BookMeta? = synchronized(metaLock) {
        val existing = loadMeta(bookId) ?: return@synchronized null
        val updated = existing.copy(lastReadPage = maxOf(1, pageNumber), lastReadLineIndex = maxOf(0, lineIndex), updatedAtEpochMs = nowEpochMs)
        saveMeta(updated)
        updated
    }

    fun addBookmark(bookId: String, bookmark: BookBookmark): BookMeta? = synchronized(metaLock) {
        val existing = loadMeta(bookId) ?: return@synchronized null
        val filtered = existing.bookmarks.filterNot { it.pageNumber == bookmark.pageNumber && it.lineIndex == bookmark.lineIndex }
        val updated = existing.copy(bookmarks = (filtered + bookmark).sortedBy { it.pageNumber }, updatedAtEpochMs = System.currentTimeMillis())
        saveMeta(updated)
        updated
    }

    fun removeBookmark(bookId: String, pageNumber: Int, lineIndex: Int): BookMeta? = synchronized(metaLock) {
        val existing = loadMeta(bookId) ?: return@synchronized null
        val filtered = existing.bookmarks.filterNot { it.pageNumber == pageNumber && it.lineIndex == lineIndex }
        val updated = existing.copy(bookmarks = filtered, updatedAtEpochMs = System.currentTimeMillis())
        saveMeta(updated)
        updated
    }

    fun removeBookmarksForPage(bookId: String, pageNumber: Int): BookMeta? = synchronized(metaLock) {
        val existing = loadMeta(bookId) ?: return@synchronized null
        val filtered = existing.bookmarks.filterNot { it.pageNumber == pageNumber }
        val updated = existing.copy(bookmarks = filtered, updatedAtEpochMs = System.currentTimeMillis())
        saveMeta(updated)
        updated
    }

    fun listBooks(): List<BookMeta> {
        val entries = booksRoot.listFiles() ?: return emptyList()
        return entries.filter { dir -> dir.isDirectory }.mapNotNull { dir -> runCatching { loadMeta(dir.name) }.getOrNull() }.sortedByDescending { it.updatedAtEpochMs }
    }

    fun findDuplicateBook(persistableUri: String?, title: String, totalPages: Int, fingerprint: String? = null): BookMeta? {
        val books = listBooks()
        val fp = fingerprint?.takeIf { it.isNotBlank() }
        val uri = persistableUri?.takeIf { it.isNotBlank() }
        val sanitizedTitle = PathSanitizer.sanitizeName(title.trim())
        return fp?.let { f -> books.firstOrNull { it.sourceFingerprint == f } }
            ?: uri?.let { u -> books.firstOrNull { it.persistableUri == u } }
            ?: books.firstOrNull { it.title.equals(sanitizedTitle, ignoreCase = true) && it.totalPages == totalPages }
    }

    fun deleteBook(bookId: String): Boolean {
        val targetBookDir = bookDir(bookId)
        val targetExportDir = exportsDir(bookId)
        synchronized(cacheLock) { pageCache.keys.removeAll { it.startsWith("$bookId:") } }
        if (targetExportDir.exists()) targetExportDir.deleteRecursively()
        return if (targetBookDir.exists()) targetBookDir.deleteRecursively() else false
    }

    private fun pageCacheKey(bookId: String, pageNumber: Int): String = "$bookId:$pageNumber"
    private fun resolvePageFile(bookId: String, pageNumber: Int): File =
        PathSanitizer.requireInsideDir(booksRoot, File(File(bookDir(bookId), PAGES_DIR), String.format(Locale.US, PAGE_FILE_FORMAT, pageNumber)))

    companion object {
        private const val BOOKS_DIR = "books"
        private const val EXPORTS_DIR = "exports"
        private const val PAGES_DIR = "pages"
        private const val META_FILE = "meta.json"
        private const val PAGE_FILE_FORMAT = "page_%04d.json"
        private const val MAX_CACHED_PAGES = 16
        private const val CACHE_INITIAL_CAPACITY = 24
        private const val CACHE_LOAD_FACTOR = 0.75f
        private val PAGE_FILE_REGEX = Regex("^page_(\\d+)\\.json$")
        private val JSON_CODEC = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
