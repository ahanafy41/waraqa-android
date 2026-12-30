package io.github.ahanafy41.waraqa.service

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.ExportFileResult
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.storage.BookStore
import io.github.ahanafy41.waraqa.ui.reader.ReaderTtsController
import io.github.ahanafy41.waraqa.ui.reader.TtsEngineCatalog
import io.github.ahanafy41.waraqa.ui.reader.TtsTextSanitizer
import io.github.ahanafy41.waraqa.ui.reader.flattenUiPageLines
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class BookAudioExporter(
    context: Context,
    private val bookStore: BookStore,
) {
    private val appContext = context.applicationContext

    suspend fun exportBookAudio(
        bookMeta: BookMeta,
        targetPages: List<Int>,
        config: OcrConfig,
        isCancelled: () -> Boolean,
        onProgress: (Int, Int) -> Unit,
    ): Result<ExportFileResult> = withContext(Dispatchers.IO) {
        if (targetPages.isEmpty()) return@withContext Result.failure(IllegalArgumentException("لم يتم تحديد صفحات للتصدير."))
        val tempDir = File(appContext.cacheDir, "tts_export_${System.currentTimeMillis()}").apply { mkdirs() }
        var tts: TextToSpeech? = null
        try {
            val pendingMap = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
            tts = initTtsForExport(config, pendingMap)
            val wavFiles = synthesizePages(tts, pendingMap, bookMeta.bookId, targetPages, config, tempDir, isCancelled, onProgress)
            if (isCancelled()) return@withContext Result.failure(IllegalStateException("تم إلغاء التصدير الصوتي."))
            if (wavFiles.isEmpty()) return@withContext Result.failure(IllegalStateException("لا توجد صفحات مكتملة تحتوي على نص لتصديرها."))
            val outFile = File(bookStore.exportsDir(bookMeta.bookId), "${sanitizeFilename(bookMeta.title)}_audio.wav")
            val totalBytes = WavConcatenator.concatenate(wavFiles, outFile)
            Result.success(ExportFileResult(format = "wav", path = outFile.absolutePath, sizeBytes = totalBytes))
        } catch (err: Exception) {
            Result.failure(err)
        } finally {
            runCatching { tts?.stop(); tts?.shutdown() }
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private suspend fun initTtsForExport(
        config: OcrConfig,
        pendingMap: ConcurrentHashMap<String, CompletableDeferred<Boolean>>,
    ): TextToSpeech {
        val ready = CompletableDeferred<Boolean>()
        var instance: TextToSpeech? = null
        val listener = TextToSpeech.OnInitListener { status -> ready.complete(status == TextToSpeech.SUCCESS) }
        instance = if (config.ttsEnginePackage.isNullOrBlank()) TextToSpeech(appContext, listener)
        else TextToSpeech(appContext, listener, config.ttsEnginePackage)
        val ok = withTimeout(INIT_TIMEOUT_MS) { ready.await() }
        if (!ok) {
            runCatching { instance.shutdown() }
            throw IllegalStateException("تعذّر تهيئة محرك النطق للتصدير الصوتي.")
        }
        val voice = TtsEngineCatalog.resolveVoice(instance, config.ttsVoiceName)
        if (voice != null) instance.voice = voice else instance.setLanguage(Locale("ar"))
        instance.setSpeechRate(config.ttsSpeechRate.coerceIn(ReaderTtsController.MIN_RATE, ReaderTtsController.MAX_RATE))
        instance.setPitch(config.ttsPitch.coerceIn(ReaderTtsController.MIN_PITCH, ReaderTtsController.MAX_PITCH))
        instance.setOnUtteranceProgressListener(createExportListener(pendingMap))
        return instance
    }

    private suspend fun synthesizePages(
        tts: TextToSpeech, pendingMap: ConcurrentHashMap<String, CompletableDeferred<Boolean>>,
        bookId: String, targetPages: List<Int>, config: OcrConfig, tempDir: File,
        isCancelled: () -> Boolean, onProgress: (Int, Int) -> Unit,
    ): List<File> {
        val wavFiles = mutableListOf<File>()
        var chunkSeq = 0
        for ((idx, pageNumber) in targetPages.withIndex()) {
            if (isCancelled()) break
            onProgress(idx + 1, targetPages.size)
            val page = bookStore.loadUiPage(bookId, pageNumber) ?: continue
            val rows = flattenUiPageLines(page, config.hideRunningHeaders, config.readerReadingMode)
            for (chunk in TtsTextSanitizer.chunkRowsForTts(rows, 0)) {
                if (isCancelled()) break
                synthesizeChunk(tts, pendingMap, chunk.text, tempDir, ++chunkSeq)?.let { wavFiles.add(it) }
            }
        }
        return wavFiles
    }

    private suspend fun synthesizeChunk(
        tts: TextToSpeech, pendingMap: ConcurrentHashMap<String, CompletableDeferred<Boolean>>,
        text: String, tempDir: File, seq: Int,
    ): File? {
        val wavFile = File(tempDir, "chunk_$seq.wav")
        val uttId = "exp_$seq"
        val deferred = CompletableDeferred<Boolean>()
        pendingMap[uttId] = deferred
        val rc = tts.synthesizeToFile(text, null, wavFile, uttId)
        if (rc != TextToSpeech.SUCCESS) { pendingMap.remove(uttId); return null }
        val done = runCatching { withTimeout(CHUNK_TIMEOUT_MS) { deferred.await() } }.getOrDefault(false)
        pendingMap.remove(uttId)
        return if (done && wavFile.isFile && wavFile.length() > MIN_WAV_BYTES) wavFile else null
    }

    private fun createExportListener(pendingMap: ConcurrentHashMap<String, CompletableDeferred<Boolean>>) =
        object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { utteranceId?.let { pendingMap[it]?.complete(true) } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { utteranceId?.let { pendingMap[it]?.complete(false) } }
            override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { pendingMap[it]?.complete(false) } }
        }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_')
        return cleaned.ifBlank { "waraqa_book" }.take(60)
    }

    companion object {
        private const val INIT_TIMEOUT_MS = 15_000L
        private const val CHUNK_TIMEOUT_MS = 60_000L
        private const val MIN_WAV_BYTES = 44L
    }
}
