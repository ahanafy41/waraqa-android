package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.ReaderReadingMode
import io.github.ahanafy41.waraqa.ui.reader.flattenUiPageLines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TocEntry(
    val title: String,
    val pageNumber: Int,
    val lineIndex: Int,
)

class BookTocExtractor(private val bookStore: BookStore) {
    suspend fun extractToc(
        bookId: String,
        hideRunningHeaders: Boolean = true,
        readingMode: ReaderReadingMode = ReaderReadingMode.PARAGRAPH,
    ): List<TocEntry> = withContext(Dispatchers.IO) {
        val entries = mutableListOf<TocEntry>()
        for (pageNumber in bookStore.loadCompletedPageNumbers(bookId)) {
            val page = bookStore.loadUiPage(bookId, pageNumber) ?: continue
            val rows = flattenUiPageLines(page, hideRunningHeaders, readingMode)
            for (row in rows) {
                if (!row.isHeading || !row.isBlockStart) continue
                entries.add(TocEntry(row.text.take(MAX_TOC_TITLE_LEN), pageNumber, row.flatIndex))
            }
        }
        entries
    }

    companion object {
        private const val MAX_TOC_TITLE_LEN = 100
    }
}
