package io.github.ahanafy41.waraqa.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRangeParserTest {
    @Test
    fun blankAndNullExpressionsReturnAllPages() {
        val nullResult = PageRangeParser.parse(null, totalPages = 4)
        val blankResult = PageRangeParser.parse("   ", totalPages = 4)

        assertEquals(PageRangeResult.Valid(listOf(1, 2, 3, 4)), nullResult)
        assertEquals(PageRangeResult.Valid(listOf(1, 2, 3, 4)), blankResult)
    }

    @Test
    fun parsesMixedOverlappingAndArabicCommaRangesSortedAndUnique() {
        val result = PageRangeParser.parse("7، 1-3, 2-4، 2, 7", totalPages = 10)

        assertEquals(PageRangeResult.Valid(listOf(1, 2, 3, 4, 7)), result)
    }

    @Test
    fun parsesArabicIndicDigitsAndWhitespaceAroundHyphen() {
        val result = PageRangeParser.parse("١ - ٣، ٥", totalPages = 6)

        assertEquals(PageRangeResult.Valid(listOf(1, 2, 3, 5)), result)
    }

    @Test
    fun rejectsReversedRangeWithArabicMessage() {
        val result = PageRangeParser.parse("10-5", totalPages = 12)

        assertTrue(result is PageRangeResult.Invalid)
        assertTrue((result as PageRangeResult.Invalid).messageAr.isNotBlank())
    }

    @Test
    fun rejectsOutOfBoundsPages() {
        val zeroResult = PageRangeParser.parse("0", totalPages = 10)
        val beyondResult = PageRangeParser.parse("1-11", totalPages = 10)
        val zeroRangeResult = PageRangeParser.parse("0-3", totalPages = 10)

        assertTrue(zeroResult is PageRangeResult.Invalid)
        assertTrue(beyondResult is PageRangeResult.Invalid)
        assertTrue(zeroRangeResult is PageRangeResult.Invalid)
    }

    @Test
    fun rejectsNonNumericAndMalformedTokens() {
        val alphabetic = PageRangeParser.parse("abc", totalPages = 10)
        val badRange = PageRangeParser.parse("1-abc", totalPages = 10)
        val tripleHyphen = PageRangeParser.parse("1-2-3", totalPages = 10)
        val emptySegment = PageRangeParser.parse("1,,3", totalPages = 10)
        val negativeToken = PageRangeParser.parse("-2", totalPages = 10)

        assertTrue(alphabetic is PageRangeResult.Invalid)
        assertTrue(badRange is PageRangeResult.Invalid)
        assertTrue(tripleHyphen is PageRangeResult.Invalid)
        assertTrue(emptySegment is PageRangeResult.Invalid)
        assertTrue(negativeToken is PageRangeResult.Invalid)
    }

    @Test
    fun rejectsNonPositiveTotalPages() {
        val zeroTotal = PageRangeParser.parse(null, totalPages = 0)
        val negativeTotal = PageRangeParser.parse("1", totalPages = -3)

        assertTrue(zeroTotal is PageRangeResult.Invalid)
        assertTrue(negativeTotal is PageRangeResult.Invalid)
    }
}
