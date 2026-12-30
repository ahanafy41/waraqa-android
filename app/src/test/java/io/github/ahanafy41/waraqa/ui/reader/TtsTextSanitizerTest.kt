package io.github.ahanafy41.waraqa.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsTextSanitizerTest {
    @Test
    fun sanitizeRemovesDecorationsAndPreservesArabicPunctuation() {
        val raw = "### عنوان الكتاب ---\nهذا نص تجريبي، فهل يعمل؟ نعم! *** === ___"
        val cleaned = TtsTextSanitizer.sanitizeForSpeech(raw)
        assertFalse(cleaned.contains("---"))
        assertFalse(cleaned.contains("***"))
        assertFalse(cleaned.contains("###"))
        assertTrue(cleaned.contains("عنوان الكتاب"))
        assertTrue(cleaned.contains("تجريبي،"))
        assertTrue(cleaned.contains("يعمل؟"))
        assertTrue(cleaned.contains("نعم!"))
    }

    @Test
    fun chunkRowsSplitsLongParagraphUnderMaxLimitAndPreservesFlatIndex() {
        val sentence = "الحمد لله رب العالمين والصلاة والسلام على رسول الله الكريم. "
        val longParagraph = sentence.repeat(90)
        assertTrue(longParagraph.length > 5000)
        val rows = listOf(
            ReaderLineRow(flatIndex = 0, text = "--- *** ===", blockPrefixAr = null, isBlockStart = true),
            ReaderLineRow(flatIndex = 1, text = longParagraph, blockPrefixAr = null, isBlockStart = true),
        )
        val chunks = TtsTextSanitizer.chunkRowsForTts(rows, startRowIndex = 0, maxChunkChars = 600)
        assertTrue(chunks.size >= 9)
        assertTrue(chunks.all { it.rowFlatIndex == 1 })
        assertTrue(chunks.all { it.text.length <= 600 })
        assertTrue(chunks.all { it.text.endsWith(".") })
        assertEquals((0 until chunks.size).toList(), chunks.map { it.chunkIndex })
    }

    @Test
    fun chunkRowsRespectsStartRowIndex() {
        val rows = listOf(
            ReaderLineRow(flatIndex = 0, text = "الفقرة الأولى.", blockPrefixAr = null, isBlockStart = true),
            ReaderLineRow(flatIndex = 1, text = "الفقرة الثانية.", blockPrefixAr = null, isBlockStart = true),
        )
        val chunks = TtsTextSanitizer.chunkRowsForTts(rows, startRowIndex = 1)
        assertEquals(1, chunks.size)
        assertEquals(1, chunks.first().rowFlatIndex)
        assertEquals("الفقرة الثانية.", chunks.first().text)
    }
}
