package io.github.ahanafy41.waraqa.ui.quick

import android.net.Uri
import io.github.ahanafy41.waraqa.bridge.ImageInputSource
import io.github.ahanafy41.waraqa.bridge.OrtSessionFactory
import io.github.ahanafy41.waraqa.bridge.PythonEngineClient
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import io.github.ahanafy41.waraqa.domain.RunMetrics
import io.github.ahanafy41.waraqa.domain.UiPage
import io.github.ahanafy41.waraqa.storage.SettingsStore
import io.github.ahanafy41.waraqa.ui.reader.ReaderLineRow
import io.github.ahanafy41.waraqa.ui.reader.flattenUiPageLines
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

data class QuickBatchOutcome(
    val rows: List<ReaderLineRow>,
    val summaryAr: String,
    val hadFailures: Boolean,
    val metrics: RunMetrics,
)

class QuickImageBatchRunner(
    private val imageInputSource: ImageInputSource,
    private val pythonEngineClient: PythonEngineClient,
    private val modelsDir: File,
    private val arabicFontPath: String,
    private val cacheDir: File,
) {
    suspend fun runBatch(
        uris: List<Uri>,
        config: OcrConfig,
        onProgress: (String) -> Unit,
    ): QuickBatchOutcome {
        val startMs = System.currentTimeMillis()
        val configJson = SettingsStore.toEngineConfigJson(config, modelsDir, arabicFontPath)
        val merged = mutableListOf<ReaderLineRow>()
        var failures = 0
        uris.forEachIndexed { idx, uri ->
            onProgress(progressLabel(idx, uris.size))
            if (uris.size > 1) merged.add(separatorRow(merged.size, idx + 1))
            val ok = appendSingleImage(uri, idx + 1, configJson, config.hideRunningHeaders, merged)
            if (!ok) failures++
        }
        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        val threads = OrtSessionFactory.computeIntraOpThreads(configuredThreads = config.intraOpThreads)
        val summary = buildSummary(uris.size, merged.size, failures, elapsedMs)
        val metrics = RunMetrics("quick", null, summary, elapsedMs, config.recognizerFile, threads, uris.size, recordedAtEpochMs = System.currentTimeMillis())
        return QuickBatchOutcome(merged, summary, failures > 0, metrics)
    }

    private suspend fun appendSingleImage(
        uri: Uri,
        imageNumber: Int,
        configJson: String,
        hideRunningHeaders: Boolean,
        target: MutableList<ReaderLineRow>,
    ): Boolean {
        val stageRoot = File(cacheDir, STAGE_DIR_NAME).apply { mkdirs() }
        val staged = PathSanitizer.requireInsideDir(stageRoot, File(stageRoot, "quick_${System.nanoTime()}.jpg"))
        return try {
            imageInputSource.prepareSingleImage(uri, staged)
            val uiPage = parseEnvelope(pythonEngineClient.readSingleImage(staged.absolutePath, configJson))
            flattenUiPageLines(uiPage, hideRunningHeaders).forEach { row ->
                target.add(row.copy(flatIndex = target.size))
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            val detail = err.message?.takeIf { it.isNotBlank() } ?: ERR_IMAGE_AR
            target.add(ReaderLineRow(target.size, "تعذّرت قراءة صورة $imageNumber: $detail", false, null))
            false
        } finally {
            runCatching { if (staged.exists()) staged.delete() }
        }
    }

    private fun parseEnvelope(rawEnvelope: String): UiPage =
        JSON_CODEC.decodeFromString(UiPage.serializer(), rawEnvelope).also { page ->
            if (!page.ok) throw IllegalStateException(page.message?.takeIf { it.isNotBlank() } ?: ERR_IMAGE_AR)
        }

    private fun progressLabel(index: Int, total: Int): String =
        if (total <= 1) MSG_READING_ONE_AR else "جارٍ قراءة صورة ${index + 1} من $total..."

    private fun separatorRow(flatIndex: Int, imageNumber: Int): ReaderLineRow =
        ReaderLineRow(flatIndex, "--- صورة $imageNumber ---", false, null)

    private fun buildSummary(imageCount: Int, rowCount: Int, failures: Int, elapsedMs: Long): String {
        if (rowCount == 0) return MSG_EMPTY_AR
        val totalSec = String.format(Locale.US, "%.2f", elapsedMs / MS_PER_SECOND)
        val avgSec = String.format(Locale.US, "%.2f", (elapsedMs / MS_PER_SECOND) / imageCount.coerceAtLeast(1))
        val failNote = if (failures > 0) " (تعذّرت $failures)" else ""
        return "تمت قراءة $imageCount صورة ($rowCount سطر) في $totalSec ثانية، المتوسط $avgSec ثانية/صورة$failNote."
    }

    companion object {
        private const val STAGE_DIR_NAME = "quick_ocr"
        private const val MS_PER_SECOND = 1000.0
        private const val MSG_READING_ONE_AR = "جارٍ استخراج النص من الصورة..."
        private const val MSG_EMPTY_AR = "لم يتم العثور على نص مقروء في الصور المختارة."
        private const val ERR_IMAGE_AR = "تعذّر استخراج النص من الصورة."
        private val JSON_CODEC = Json { ignoreUnknownKeys = true }
    }
}
