package io.github.ahanafy41.waraqa.service

import io.github.ahanafy41.waraqa.domain.PathSanitizer
import java.io.File

class OcrTimingLogger(private val filesDir: File) {
    @Synchronized
    fun record(pageNumber: Int, renderMs: Long, analyzeMs: Long, totalMs: Long, detail: String = "") {
        runCatching {
            val logFile = resolveLogFile()
            logFile.parentFile?.mkdirs()
            val suffix = if (detail.isBlank()) "" else " $detail"
            val entry = "page=$pageNumber render_ms=$renderMs analyze_ms=$analyzeMs total_ms=$totalMs$suffix\n"
            logFile.appendText(entry, Charsets.UTF_8)
            if (logFile.length() > MAX_LOG_BYTES) {
                trimToTail(logFile)
            }
        }
    }

    @Synchronized
    fun readTailLines(maxLines: Int = DEFAULT_TAIL_LINES): List<String> {
        if (maxLines <= 0) return emptyList()
        return runCatching {
            val logFile = resolveLogFile()
            if (!logFile.isFile) return@runCatching emptyList()
            logFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.takeLast(maxLines)
        }.getOrElse { emptyList() }
    }

    private fun resolveLogFile(): File {
        val diagDir = File(File(filesDir, EXPORTS_DIR), DIAGNOSTICS_DIR)
        return PathSanitizer.requireInsideDir(diagDir, File(diagDir, TIMINGS_FILE))
    }

    private fun trimToTail(logFile: File) {
        val keptLines = logFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.takeLast(MAX_RETAINED_LINES)
        val trimmedContent = if (keptLines.isEmpty()) "" else keptLines.joinToString("\n") + "\n"
        logFile.writeText(trimmedContent, Charsets.UTF_8)
    }

    companion object {
        private const val EXPORTS_DIR = "exports"
        private const val DIAGNOSTICS_DIR = "diagnostics"
        private const val TIMINGS_FILE = "ocr-timings.log"
        private const val DEFAULT_TAIL_LINES = 60
        internal const val MAX_LOG_BYTES = 262_144L
        internal const val MAX_RETAINED_LINES = 200
    }
}
