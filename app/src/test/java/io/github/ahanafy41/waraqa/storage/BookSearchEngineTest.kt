package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookSearchEngineTest {
    @get:Rule
    val sandboxRule = TemporaryFolder()

    @Test
    fun searchBookNormalizesArabicDiacriticsHamzaAndTaaMarbuta() = runBlocking {
        val store = BookStore(sandboxRule.root)
        store.createBook(BookMeta("b1", "تفسير", BookSourceType.PDF, totalPages = 3, createdAtEpochMs = 1L, updatedAtEpochMs = 1L))
        store.saveUiPage("b1", UiPage(pageNumber = 1, uiBlocks = listOf(UiBlock("BODY", lines = listOf("مقدمة الكتاب")))))
        store.saveUiPage(
            "b1",
            UiPage(
                pageNumber = 2,
                uiBlocks = listOf(
                    UiBlock("HEADING", "عنوان", lines = listOf("الإِيمَانُ وَالعَقِيدَةُ")),
                    UiBlock("BODY", "متن", lines = listOf("هذه مسألة مهمة في التوحيد")),
                ),
            ),
        )

        val engine = BookSearchEngine(store)
        val hits = engine.searchBook("b1", "الايمان والعقيده", hideRunningHeaders = true)
        assertEquals(1, hits.size)
        assertEquals(2, hits.first().pageNumber)
        assertEquals(0, hits.first().lineIndex)
    }

    @Test
    fun tocExtractorCollectsOnlyHeadingAndTitleBlocks() = runBlocking {
        val store = BookStore(sandboxRule.root)
        store.createBook(BookMeta("b2", "فقه", BookSourceType.PDF, totalPages = 2, createdAtEpochMs = 1L, updatedAtEpochMs = 1L))
        store.saveUiPage(
            "b2",
            UiPage(
                pageNumber = 1,
                uiBlocks = listOf(
                    UiBlock("TITLE", "عنوان", lines = listOf("كتاب الطهارة")),
                    UiBlock("BODY", "متن", lines = listOf("المياه على أقسام")),
                    UiBlock("HEADING", "عنوان", lines = listOf("باب الوضوء")),
                ),
            ),
        )

        val toc = BookTocExtractor(store).extractToc("b2")
        assertEquals(2, toc.size)
        assertEquals("كتاب الطهارة", toc[0].title)
        assertEquals(0, toc[0].lineIndex)
        assertEquals("باب الوضوء", toc[1].title)
        assertEquals(2, toc[1].lineIndex)
    }
}
