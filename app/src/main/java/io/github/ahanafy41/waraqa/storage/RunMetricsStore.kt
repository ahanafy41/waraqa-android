package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.BookStatus
import io.github.ahanafy41.waraqa.domain.JobProgress
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import io.github.ahanafy41.waraqa.domain.RunMetrics
import java.io.File
import kotlinx.serialization.json.Json

class RunMetricsStore(private val filesDir: File) {
    @Synchronized
    fun save(metrics: RunMetrics) {
        runCatching {
            val target = resolveFile()
            target.parentFile?.mkdirs()
            val tempFile = PathSanitizer.requireInsideDir(target.parentFile!!, File(target.parentFile, "$METRICS_FILE.tmp"))
            tempFile.writeText(JSON_CODEC.encodeToString(RunMetrics.serializer(), metrics), Charsets.UTF_8)
            if (!tempFile.renameTo(target)) {
                target.writeText(tempFile.readText(Charsets.UTF_8), Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }

    @Synchronized
    fun load(): RunMetrics? = runCatching {
        val target = resolveFile()
        if (!target.isFile) return@runCatching null
        JSON_CODEC.decodeFromString(RunMetrics.serializer(), target.readText(Charsets.UTF_8))
    }.getOrNull()

    fun recordBookRun(outcome: JobProgress, config: OcrConfig, elapsedMs: Long, threadsUsed: Int) {
        val outcomeLabel = when (outcome.status) {
            BookStatus.COMPLETED -> OUTCOME_DONE_AR
            BookStatus.PAUSED -> OUTCOME_PAUSED_AR
            else -> outcome.messageAr.ifBlank { OUTCOME_ERROR_AR }
        }
        save(
            RunMetrics(
                mode = MODE_BOOK,
                bookId = outcome.bookId,
                outcomeAr = outcomeLabel,
                elapsedMs = elapsedMs.coerceAtLeast(0L),
                recognizerFile = config.recognizerFile,
                threadsUsed = threadsUsed.coerceAtLeast(1),
                itemsProcessed = outcome.currentPage.coerceAtLeast(0),
                recordedAtEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun resolveFile(): File {
        val diagDir = File(File(filesDir, EXPORTS_DIR), DIAGNOSTICS_DIR)
        return PathSanitizer.requireInsideDir(diagDir, File(diagDir, METRICS_FILE))
    }

    companion object {
        private const val EXPORTS_DIR = "exports"
        private const val DIAGNOSTICS_DIR = "diagnostics"
        private const val METRICS_FILE = "last-run-metrics.json"
        private const val MODE_BOOK = "book"
        private const val OUTCOME_DONE_AR = "اكتمل بنجاح"
        private const val OUTCOME_PAUSED_AR = "متوقف مؤقتاً"
        private const val OUTCOME_ERROR_AR = "فشل التحويل"
        private val JSON_CODEC = Json { ignoreUnknownKeys = true }
    }
}
