package io.github.ahanafy41.waraqa.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OcrTimingLoggerTest {
    @get:Rule
    val sandboxRule = TemporaryFolder()

    @Test
    fun readTailLinesReturnsEmptyWhenLogDoesNotExist() {
        val logger = OcrTimingLogger(sandboxRule.root)

        assertTrue(logger.readTailLines().isEmpty())
    }

    @Test
    fun recordAppendsNumericLinesAndReadsTail() {
        val logger = OcrTimingLogger(sandboxRule.root)
        logger.record(pageNumber = 1, renderMs = 40L, analyzeMs = 310L, totalMs = 350L)
        logger.record(pageNumber = 2, renderMs = 35L, analyzeMs = 280L, totalMs = 315L)

        val tail = logger.readTailLines(maxLines = 1)

        assertEquals(listOf("page=2 render_ms=35 analyze_ms=280 total_ms=315"), tail)
        assertEquals(2, logger.readTailLines(maxLines = 10).size)
    }

    @Test
    fun recordTrimsLogWhenSizeExceedsCap() {
        val logger = OcrTimingLogger(sandboxRule.root)
        val logFile = File(File(File(sandboxRule.root, "exports"), "diagnostics"), "ocr-timings.log")
        logFile.parentFile?.mkdirs()
        val seedLines = (1..6000).map { idx -> "page=$idx render_ms=100 analyze_ms=2000 total_ms=2100" }
        logFile.writeText(seedLines.joinToString("\n") + "\n", Charsets.UTF_8)
        assertTrue(logFile.length() > OcrTimingLogger.MAX_LOG_BYTES)

        logger.record(pageNumber = 6001, renderMs = 50L, analyzeMs = 950L, totalMs = 1000L)

        val remaining = logFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        assertTrue(logFile.length() <= OcrTimingLogger.MAX_LOG_BYTES)
        assertEquals(OcrTimingLogger.MAX_RETAINED_LINES, remaining.size)
        assertEquals("page=6001 render_ms=50 analyze_ms=950 total_ms=1000", remaining.last())
    }
}
