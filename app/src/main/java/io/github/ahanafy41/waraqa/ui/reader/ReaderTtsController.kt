package io.github.ahanafy41.waraqa.ui.reader

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.ahanafy41.waraqa.domain.TtsEngineInfo
import io.github.ahanafy41.waraqa.domain.TtsVoiceInfo
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class ReaderTtsController(context: Context) {
    private val appContext = context.applicationContext
    private val sessionGen = AtomicLong(0L)
    private var tts: TextToSpeech? = null
    private var activeEnginePackage: String? = null
    private var currentConfig = TtsRuntimeConfig()
    private var isReady = false
    private var isDisposed = false
    private var isSpeaking = false
    private var activeRows: List<ReaderLineRow> = emptyList()
    private var lastSpokenRowIndex: Int = 0
    private var lastEnqueuedId: String? = null
    private var onStartCb: ((Int) -> Unit)? = null
    private var onFinishedCb: (() -> Unit)? = null
    private var onErrorCb: ((String) -> Unit)? = null
    private var pendingAction: (() -> Unit)? = null

    fun ensureReady(enginePackage: String? = currentConfig.enginePackage, onReady: () -> Unit = {}) {
        if (isDisposed) return
        if (isReady && tts != null && activeEnginePackage == enginePackage) { onReady(); return }
        currentConfig = currentConfig.copy(enginePackage = enginePackage)
        pendingAction = onReady
        recreateEngine(enginePackage)
    }

    fun speakLines(
        rows: List<ReaderLineRow>, startIndex: Int, config: TtsRuntimeConfig,
        onUtteranceStart: (Int) -> Unit, onPageFinished: () -> Unit, onError: (String) -> Unit,
    ) {
        if (isDisposed || rows.isEmpty()) return
        activeRows = rows
        lastSpokenRowIndex = startIndex.coerceIn(0, rows.lastIndex)
        onStartCb = onUtteranceStart; onFinishedCb = onPageFinished; onErrorCb = onError
        val needReinit = !isReady || tts == null || activeEnginePackage != config.enginePackage
        currentConfig = config
        if (needReinit) { pendingAction = { enqueueFrom(lastSpokenRowIndex) }; recreateEngine(config.enginePackage); return }
        applyVoiceAndParams(tts)
        enqueueFrom(lastSpokenRowIndex)
    }

    fun updateParamsLive(newRate: Float, newPitch: Float) {
        currentConfig = currentConfig.copy(speechRate = newRate.coerceIn(MIN_RATE, MAX_RATE), pitch = newPitch.coerceIn(MIN_PITCH, MAX_PITCH))
        val engine = tts ?: return
        if (!isReady) return
        applyVoiceAndParams(engine)
        if (isSpeaking && activeRows.isNotEmpty()) enqueueFrom(lastSpokenRowIndex)
    }

    fun updateConfigLive(newConfig: TtsRuntimeConfig) {
        val engineChanged = activeEnginePackage != newConfig.enginePackage
        currentConfig = newConfig
        if (!isSpeaking || activeRows.isEmpty()) return
        if (engineChanged || !isReady || tts == null) { pendingAction = { enqueueFrom(lastSpokenRowIndex) }; recreateEngine(newConfig.enginePackage); return }
        applyVoiceAndParams(tts)
        enqueueFrom(lastSpokenRowIndex)
    }

    fun previewVoice(sampleText: String, config: TtsRuntimeConfig) {
        if (isDisposed || sampleText.isBlank()) return
        val needReinit = !isReady || tts == null || activeEnginePackage != config.enginePackage
        currentConfig = config
        val runPreview = { tts?.let { applyVoiceAndParams(it); it.speak(sampleText, TextToSpeech.QUEUE_FLUSH, null, "${sessionGen.incrementAndGet()}_preview_0") }; Unit }
        if (needReinit) { pendingAction = runPreview; recreateEngine(config.enginePackage) } else runPreview()
    }

    fun getAvailableEngines(): List<TtsEngineInfo> = TtsEngineCatalog.listInstalledEngines(tts)
    fun getAvailableArabicVoices(): List<TtsVoiceInfo> = TtsEngineCatalog.listArabicVoices(tts)
    fun stop() { sessionGen.incrementAndGet(); isSpeaking = false; pendingAction = null; lastEnqueuedId = null; runCatching { tts?.stop() } }
    fun release() { isDisposed = true; stop(); runCatching { tts?.shutdown() }; tts = null; isReady = false }

    private fun recreateEngine(enginePackage: String?) {
        sessionGen.incrementAndGet(); isReady = false
        runCatching { tts?.stop(); tts?.shutdown() }
        activeEnginePackage = enginePackage
        val listener = TextToSpeech.OnInitListener { status -> handleInitResult(status) }
        tts = if (enginePackage.isNullOrBlank()) TextToSpeech(appContext, listener) else TextToSpeech(appContext, listener, enginePackage)
    }

    private fun handleInitResult(status: Int) {
        val engine = tts
        if (isDisposed || status != TextToSpeech.SUCCESS || engine == null) { onErrorCb?.invoke("تعذّر تهيئة محرك القراءة الصوتية."); return }
        applyVoiceAndParams(engine)
        engine.setOnUtteranceProgressListener(createProgressListener())
        isReady = true
        val next = pendingAction; pendingAction = null
        next?.invoke()
    }

    private fun applyVoiceAndParams(engine: TextToSpeech?) {
        if (engine == null) return
        val resolved = TtsEngineCatalog.resolveVoice(engine, currentConfig.voiceName)
        if (resolved != null) engine.voice = resolved else engine.setLanguage(Locale("ar"))
        engine.setSpeechRate(currentConfig.speechRate.coerceIn(MIN_RATE, MAX_RATE))
        engine.setPitch(currentConfig.pitch.coerceIn(MIN_PITCH, MAX_PITCH))
    }

    private fun enqueueFrom(startRowIndex: Int) {
        val engine = tts ?: return
        val chunks = TtsTextSanitizer.chunkRowsForTts(activeRows, startRowIndex)
        if (chunks.isEmpty()) { onFinishedCb?.invoke(); return }
        val gen = sessionGen.incrementAndGet()
        engine.stop(); isSpeaking = true
        chunks.forEachIndexed { idx, chunk ->
            val id = "${gen}_${chunk.rowFlatIndex}_${chunk.chunkIndex}"
            if (idx == chunks.lastIndex) lastEnqueuedId = id
            engine.speak(chunk.text, if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    private fun createProgressListener(): UtteranceProgressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val parts = utteranceId?.split('_') ?: return
            if (parts.size < 3 || parts[0].toLongOrNull() != sessionGen.get()) return
            val rowIdx = parts[1].toIntOrNull() ?: return
            lastSpokenRowIndex = rowIdx; onStartCb?.invoke(rowIdx)
        }
        override fun onDone(utteranceId: String?) {
            if (utteranceId == null || utteranceId != lastEnqueuedId) return
            if (utteranceId.substringBefore('_').toLongOrNull() != sessionGen.get()) return
            isSpeaking = false; onFinishedCb?.invoke()
        }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            if (utteranceId?.substringBefore('_')?.toLongOrNull() != sessionGen.get()) return
            isSpeaking = false; onErrorCb?.invoke("حدث خطأ أثناء القراءة الصوتية.")
        }
    }

    companion object {
        const val MIN_RATE = 0.6f
        const val MAX_RATE = 2.0f
        const val MIN_PITCH = 0.5f
        const val MAX_PITCH = 1.5f
    }
}
