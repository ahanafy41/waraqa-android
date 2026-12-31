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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

private data class AudioSynthesisSession(
    val tts: TextToSpeech,
    val pendingMap: ConcurrentHashMap<String, CompletableDeferred<Boolean>>,
    val bookId: String,
    val config: OcrConfig,
    val tempDir: File,
)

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
        if (targetPages.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException(ERR_NO_PAGES_AR))
        }
        val tempDir = File(appContext.cacheDir, "tts_export_${System.currentTimeMillis()}").apply { mkdirs() }
        var tts: TextToSpeech? = null
        try {
            val pendingMap = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
            tts = initTtsForExport(config, pendingMap)
            val session = AudioSynthesisSession(tts, pendingMap, bookMeta.bookId, config, tempDir)
            val wavFiles = synthesizePages(session, targetPages, isCancelled, onProgress)
            if (isCancelled()) {
                return@withContext Result.failure(IllegalStateException(ERR_CANCELLED_AR))
            }
            if (wavFiles.isEmpty()) {
                return@withContext Result.failure(IllegalStateException(ERR_NO_TEXT_AR))
            }
            val outFile = File(bookStore.exportsDir(bookMeta.bookId), "${sanitizeFilename(bookMeta.title)}_audio.wav")
            val totalBytes = WavConcatenator.concatenate(wavFiles, outFile)
            Result.success(ExportFileResult(format = FORMAT_WAV, path = outFile.absolutePath, sizeBytes = totalBytes))
        } catch (timeout: TimeoutCancellationException) {
            Result.failure(timeout)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            Result.failure(err)
        } finally {
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private suspend fun initTtsForExport(
        config: OcrConfig,
        pendingMap: ConcurrentHashMap<String, CompletableDeferred<Boolean>>,
    ): TextToSpeech {
        val ready = CompletableDeferred<Boolean>()
        val listener = TextToSpeech.OnInitListener { status -> ready.complete(status == TextToSpeech.SUCCESS) }
        val instance = if (config.ttsEnginePackage.isNullOrBlank()) {
            TextToSpeech(appContext, listener)
        } else {
            TextToSpeech(appContext, listener, config.ttsEnginePackage)
        }
        val ok = withTimeout(INIT_TIMEOUT_MS) { ready.await() }
        if (!ok) {
            runCatching { instance.shutdown() }
            throw IllegalStateException(ERR_TTS_INIT_AR)
        }
        val voice = TtsEngineCatalog.resolveVoice(instance, config.ttsVoiceName)
        if (voice != null) {
            instance.voice = voice
        } else {
            instance.setLanguage(Locale("ar"))
        }
        instance.setSpeechRate(config.ttsSpeechRate.coerceIn(ReaderTtsController.MIN_RATE, ReaderTtsController.MAX_RATE))
        instance.setPitch(config.ttsPitch.coerceIn(ReaderTtsController.MIN_PITCH, ReaderTtsController.MAX_PITCH))
        instance.setOnUtteranceProgressListener(createExportListener(pendingMap))
        return instance
    }

    private suspend fun synthesizePages(
        session: AudioSynthesisSession,
        targetPages: List<Int>,
        isCancelled: () -> Boolean,
        onProgress: (Int, Int) -> Unit,
    ): List<File> {
        val wavFiles = mutableListOf<File>()
        var chunkSeq = 0
        for ((idx, pageNumber) in targetPages.withIndex()) {
            if (isCancelled()) {
                break
            }
            onProgress(idx + 1, targetPages.size)
            val page = bookStore.loadUiPage(session.bookId, pageNumber) ?: continue
            val rows = flattenUiPageLines(page, session.config.hideRunningHeaders, session.config.readerReadingMode)
            for (chunk in TtsTextSanitizer.chunkRowsForTts(rows, 0)) {
                if (isCancelled()) {
                    break
                }
                synthesizeChunk(session, chunk.text, ++chunkSeq)?.let { wavFiles.add(it) }
            }
        }
        return wavFiles
    }

    private suspend fun synthesizeChunk(
        session: AudioSynthesisSession,
        text: String,
        seq: Int,
    ): File? {
        val wavFile = File(session.tempDir, "chunk_$seq.wav")
        val uttId = "exp_$seq"
        val deferred = CompletableDeferred<Boolean>()
        session.pendingMap[uttId] = deferred
        val rc = session.tts.synthesizeToFile(text, null, wavFile, uttId)
        if (rc != TextToSpeech.SUCCESS) {
            session.pendingMap.remove(uttId)
            return null
        }
        val done = withTimeoutOrNull(CHUNK_TIMEOUT_MS) { deferred.await() } ?: false
        session.pendingMap.remove(uttId)
        return if (done && wavFile.isFile && wavFile.length() > MIN_WAV_BYTES) wavFile else null
    }

    private fun createExportListener(pendingMap: ConcurrentHashMap<String, CompletableDeferred<Boolean>>) =
        object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                utteranceId?.let { pendingMap[it]?.complete(true) }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceId?.let { pendingMap[it]?.complete(false) }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                utteranceId?.let { pendingMap[it]?.complete(false) }
            }
        }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_')
        return cleaned.ifBlank { DEFAULT_FILENAME }.take(MAX_FILENAME_LEN)
    }

    companion object {
        private const val INIT_TIMEOUT_MS = 15_000L
        private const val CHUNK_TIMEOUT_MS = 60_000L
        private const val MIN_WAV_BYTES = 44L
        private const val MAX_FILENAME_LEN = 60
        private const val FORMAT_WAV = "wav"
        private const val DEFAULT_FILENAME = "waraqa_book"
        private const val ERR_NO_PAGES_AR = "لم يتم تحديد صفحات للتصدير."
        private const val ERR_CANCELLED_AR = "تم إلغاء التصدير الصوتي."
        private const val ERR_NO_TEXT_AR = "لا توجد صفحات مكتملة تحتوي على نص لتصديرها."
        private const val ERR_TTS_INIT_AR = "تعذّر تهيئة محرك النطق للتصدير الصوتي."
    }
}
