package io.github.ahanafy41.waraqa.ui.reader

import io.github.ahanafy41.waraqa.domain.ReaderReadingMode
import io.github.ahanafy41.waraqa.domain.UiBlock
import io.github.ahanafy41.waraqa.domain.UiPage
import org.junit.Assert.*
import org.junit.Test

class ReaderLineListTest {
    @Test
    fun flattenUiPageLinesMergesParagraphsAndPreservesLineModeAndHeadings() {
        val page = UiPage(
            pageNumber = 1,
            uiBlocks = listOf(
                UiBlock("HEADER", "ترويسة", isRunningHeader = true, lines = listOf("ص 1")),
                UiBlock("HEADING", "عنوان", lines = listOf("الفصل", "الأول")),
                UiBlock("BODY", "متن", lines = listOf("السطر الأول", "السطر الثاني")),
            ),
        )

        val paragraphRows = flattenUiPageLines(page, hideRunningHeaders = true, readingMode = ReaderReadingMode.PARAGRAPH)
        assertEquals(2, paragraphRows.size)
        assertTrue(paragraphRows[0].isHeading)
        assertEquals("الفصل الأول", paragraphRows[0].text)
        assertFalse(paragraphRows[1].isHeading)
        assertEquals("السطر الأول السطر الثاني", paragraphRows[1].text)

        val lineRows = flattenUiPageLines(page, hideRunningHeaders = true, readingMode = ReaderReadingMode.LINE)
        assertEquals(4, lineRows.size)
        assertEquals("السطر الأول", lineRows[2].text)
        assertEquals("السطر الثاني", lineRows[3].text)
    }

    @Test
    fun replaceLineTextInUiPageUpdatesTargetParagraphOrLine() {
        val page = UiPage(
            pageNumber = 1,
            uiBlocks = listOf(
                UiBlock("BODY", "متن", lines = listOf("نص خطأ", "سطر ثاني")),
            ),
        )

        val updatedLine = replaceLineTextInUiPage(page, flatIndex = 0, newText = "نص مصحح", hideRunningHeaders = true, readingMode = ReaderReadingMode.LINE)
        assertEquals(listOf("نص مصحح", "سطر ثاني"), updatedLine.uiBlocks.first().lines)

        val updatedPara = replaceLineTextInUiPage(page, flatIndex = 0, newText = "فقرة مصححة", hideRunningHeaders = true, readingMode = ReaderReadingMode.PARAGRAPH)
        assertEquals(listOf("فقرة مصححة"), updatedPara.uiBlocks.first().lines)
    }
}
