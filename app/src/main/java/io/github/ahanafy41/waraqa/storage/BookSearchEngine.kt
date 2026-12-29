package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.ReaderReadingMode
import io.github.ahanafy41.waraqa.ui.reader.flattenUiPageLines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class BookSearchHit(
    val pageNumber: Int,
    val lineIndex: Int,
    val snippet: String,
)

class BookSearchEngine(private val bookStore: BookStore) {
    suspend fun searchBook(
        bookId: String,
        query: String,
        hideRunningHeaders: Boolean,
        readingMode: ReaderReadingMode = ReaderReadingMode.PARAGRAPH,
        maxResults: Int = 100,
    ): List<BookSearchHit> = withContext(Dispatchers.IO) {
        val normalizedQuery = normalizeArabicForSearch(query)
        if (normalizedQuery.isEmpty() || maxResults <= 0) return@withContext emptyList()
        val hits = mutableListOf<BookSearchHit>()
        for (pageNumber in bookStore.loadCompletedPageNumbers(bookId)) {
            if (hits.size >= maxResults) break
            val page = bookStore.loadUiPage(bookId, pageNumber) ?: continue
            val rows = flattenUiPageLines(page, hideRunningHeaders, readingMode)
            for (row in rows) {
                if (!normalizeArabicForSearch(row.text).contains(normalizedQuery)) continue
                hits.add(BookSearchHit(pageNumber, row.flatIndex, buildSnippet(row.text)))
                if (hits.size >= maxResults) break
            }
        }
        hits
    }

    private fun buildSnippet(text: String): String =
        if (text.length <= MAX_SNIPPET_LEN) text else text.take(MAX_SNIPPET_LEN).trimEnd() + "..."

    companion object {
        private const val MAX_SNIPPET_LEN = 120
        private val DIACRITICS_REGEX = Regex("[\u064B-\u065F\u0670\u0640]")

        fun normalizeArabicForSearch(input: String): String {
            val stripped = DIACRITICS_REGEX.replace(input.trim(), "")
            val sb = StringBuilder(stripped.length)
            for (ch in stripped) {
                val mapped = when (ch) {
                    'أ', 'إ', 'آ' -> 'ا'
                    'ة' -> 'ه'
                    'ى' -> 'ي'
                    else -> ch.lowercaseChar()
                }
                sb.append(mapped)
            }
            return sb.toString().replace(Regex("\\s+"), " ").trim()
        }
    }
}
