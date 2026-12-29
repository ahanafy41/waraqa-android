package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookStoreFeaturesTest {
    @get:Rule
    val sandboxRule = TemporaryFolder()

    @Test
    fun findDuplicateBookMatchesByFingerprintUriOrTitleAndTotalPages() {
        val store = BookStore(sandboxRule.root)
        val meta = BookMeta(
            bookId = "book-1",
            title = "الرحيق المختوم",
            sourceType = BookSourceType.PDF,
            persistableUri = "content://docs/raheeq.pdf",
            sourceFingerprint = "pdf:raheeq.pdf:1024",
            totalPages = 50,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
        )
        store.createBook(meta)

        assertEquals("book-1", store.findDuplicateBook(null, "اسم مختلف", 10, "pdf:raheeq.pdf:1024")?.bookId)
        assertEquals("book-1", store.findDuplicateBook("content://docs/raheeq.pdf", "اسم مختلف", 10, null)?.bookId)
        assertEquals("book-1", store.findDuplicateBook(null, "الرحيق المختوم", 50, null)?.bookId)
        assertNull(store.findDuplicateBook(null, "الرحيق المختوم", 51, null))
    }

    @Test
    fun addAndRemoveBookmarkPersistAtomicallyAndLegacyBooksStayValid() {
        val store = BookStore(sandboxRule.root)
        val legacyMeta = BookMeta(
            bookId = "legacy-1",
            title = "كتاب قديم",
            sourceType = BookSourceType.PDF,
            sourceFingerprint = null,
            totalPages = 12,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
        )
        store.createBook(legacyMeta)
        assertNull(store.findDuplicateBook("content://other.pdf", "كتاب آخر", 12, "pdf:other.pdf:99"))

        val afterAdd = store.addBookmark("legacy-1", BookBookmark(pageNumber = 5, lineIndex = 2, label = "فصل مهم", createdAtEpochMs = 2000L))
        assertNotNull(afterAdd)
        assertEquals(1, afterAdd!!.bookmarks.size)
        assertEquals(5, store.loadMeta("legacy-1")!!.bookmarks.first().pageNumber)

        val afterRemove = store.removeBookmark("legacy-1", pageNumber = 5, lineIndex = 2)
        assertNotNull(afterRemove)
        assertTrue(store.loadMeta("legacy-1")!!.bookmarks.isEmpty())

        store.addBookmark("legacy-1", BookBookmark(pageNumber = 7, lineIndex = 4, label = "سطر 4", createdAtEpochMs = 3000L))
        store.addBookmark("legacy-1", BookBookmark(pageNumber = 8, lineIndex = 0, label = "صفحة 8", createdAtEpochMs = 4000L))
        val afterPageRemove = store.removeBookmarksForPage("legacy-1", pageNumber = 7)
        assertNotNull(afterPageRemove)
        assertEquals(listOf(8), store.loadMeta("legacy-1")!!.bookmarks.map { it.pageNumber })
    }
}
