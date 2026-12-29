package io.github.ahanafy41.waraqa.ui.reader

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class ReaderTtsController(context: Context) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var isDisposed = false
    private var activeRows: List<ReaderLineRow> = emptyList()
    private var onStartCb: ((Int) -> Unit)? = null
    private var onFinishedCb: (() -> Unit)? = null
    private var onErrorCb: ((String) -> Unit)? = null
    private var pendingStart: (() -> Unit)? = null

    fun speakLines(
        rows: List<ReaderLineRow>,
        startIndex: Int,
        speechRate: Float,
        onUtteranceStart: (Int) -> Unit,
        onPageFinished: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (isDisposed || rows.isEmpty()) return
        activeRows = rows
        onStartCb = onUtteranceStart
        onFinishedCb = onPageFinished
        onErrorCb = onError
        if (!isReady) {
            pendingStart = { enqueueFrom(startIndex, speechRate) }
            ensureInitialized()
            return
        }
        enqueueFrom(startIndex, speechRate)
    }

    fun setSpeechRate(rate: Float) {
        tts?.setSpeechRate(rate.coerceIn(MIN_RATE, MAX_RATE))
    }

    fun pause() = stop()

    fun stop() {
        pendingStart = null
        runCatching { tts?.stop() }
    }

    fun release() {
        isDisposed = true
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        isReady = false
    }

    private fun ensureInitialized() {
        if (tts != null) return
        tts = TextToSpeech(appContext) { status -> handleInitResult(status) }
    }

    private fun handleInitResult(status: Int) {
        val engine = tts
        if (isDisposed || status != TextToSpeech.SUCCESS || engine == null) {
            onErrorCb?.invoke("تعذّر تهيئة محرك القراءة الصوتية.")
            return
        }
        val langResult = engine.setLanguage(Locale("ar"))
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            onErrorCb?.invoke("اللغة العربية غير مدعومة أو بياناتها غير مثبتة في محرك القراءة الصوتية.")
            return
        }
        engine.setOnUtteranceProgressListener(createProgressListener())
        isReady = true
        pendingStart?.invoke()
        pendingStart = null
    }

    private fun enqueueFrom(startIndex: Int, speechRate: Float) {
        val engine = tts ?: return
        engine.setSpeechRate(speechRate.coerceIn(MIN_RATE, MAX_RATE))
        engine.stop()
        val safeStart = startIndex.coerceIn(0, activeRows.lastIndex)
        for (idx in safeStart until activeRows.size) {
            val mode = if (idx == safeStart) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            engine.speak(activeRows[idx].text, mode, null, "$UTTERANCE_PREFIX$idx")
        }
    }

    private fun createProgressListener(): UtteranceProgressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val idx = utteranceId?.removePrefix(UTTERANCE_PREFIX)?.toIntOrNull() ?: return
            val row = activeRows.getOrNull(idx) ?: return
            onStartCb?.invoke(row.flatIndex)
        }

        override fun onDone(utteranceId: String?) {
            val idx = utteranceId?.removePrefix(UTTERANCE_PREFIX)?.toIntOrNull() ?: return
            if (idx == activeRows.lastIndex) onFinishedCb?.invoke()
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            onErrorCb?.invoke("حدث خطأ أثناء القراءة الصوتية.")
        }
    }

    companion object {
        private const val UTTERANCE_PREFIX = "waraqa_tts_"
        private const val MIN_RATE = 0.6f
        private const val MAX_RATE = 2.0f
    }
}
