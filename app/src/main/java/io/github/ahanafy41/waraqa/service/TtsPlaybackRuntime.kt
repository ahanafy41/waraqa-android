package io.github.ahanafy41.waraqa.service

import android.content.Context
import android.media.session.MediaSession
import android.media.session.PlaybackState
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.ui.reader.*
import kotlinx.coroutines.*

internal class TtsPlaybackRuntime(
    context: Context,
    private val depsProvider: () -> OcrServiceDependencies?,
    private val scope: CoroutineScope,
    private val onStateChanged: (TtsPlaybackState) -> Unit,
    private val onAcquireWakeLock: () -> Unit,
    private val onReleaseWakeLock: () -> Unit,
    private val onStopService: (String?) -> Unit,
) {
    private val ttsController = ReaderTtsController(context)
    private val audioFocusHelper = TtsAudioFocusHelper(context, { pause() }, { pause() }, { resume() })
    val mediaSession: MediaSession = MediaSession(context, MEDIA_SESSION_TAG).apply { setCallback(createSessionCallback()); isActive = true }
    private var sleepJob: Job? = null
    private var activeRows: List<ReaderLineRow> = emptyList()
    private var state: TtsPlaybackState = TtsPlaybackState()

    fun startBookPage(bookId: String, pageNumber: Int, rowIndex: Int) { scope.launch { startSpeakingBookPage(bookId, pageNumber, rowIndex) } }
    fun togglePlayPause() = if (state.isPlaying) pause() else resume()
    fun resume() { state.bookId?.let { startBookPage(it, state.pageNumber, state.rowIndex) } }

    fun skipBy(delta: Int) {
        val bookId = state.bookId ?: return
        if (activeRows.isEmpty()) return
        startBookPage(bookId, state.pageNumber, (state.rowIndex + delta).coerceIn(0, activeRows.lastIndex))
    }

    fun reloadLiveConfig() {
        scope.launch {
            val deps = depsProvider() ?: return@launch
            val (cfg, runtime) = TtsSessionNavigator.loadConfigPair(deps.settingsStore)
            emitState(state.copy(sleepMode = cfg.ttsSleepTimerMode))
            scheduleSleepTimer(cfg.ttsSleepTimerMode)
            ttsController.updateConfigLive(runtime)
        }
    }

    fun pause() {
        ttsController.stop(); sleepJob?.cancel(); onReleaseWakeLock()
        emitState(state.copy(isPlaying = false))
    }

    fun release() {
        sleepJob?.cancel(); ttsController.release(); audioFocusHelper.release(); onReleaseWakeLock()
        mediaSession.isActive = false; mediaSession.release()
    }

    private suspend fun startSpeakingBookPage(bookId: String, pageNumber: Int, rowIndex: Int) {
        val deps = depsProvider() ?: return onStopService(null)
        val meta = deps.bookStore.loadMeta(bookId) ?: return onStopService(null)
        val (cfg, runtime) = TtsSessionNavigator.loadConfigPair(deps.settingsStore)
        var targetPage = pageNumber.coerceIn(1, meta.totalPages.coerceAtLeast(1))
        var rows = TtsSessionNavigator.loadPageRows(deps.bookStore, bookId, targetPage, cfg)
        if (TtsTextSanitizer.chunkRowsForTts(rows, rowIndex).isEmpty()) {
            val next = TtsSessionNavigator.findNextNonEmptyPage(deps.bookStore, bookId, targetPage, meta.totalPages, cfg)
            if (next == null) { onStopService("لا يوجد نص جاهز للقراءة الصوتية."); return }
            targetPage = next.pageNumber; rows = next.rows
        }
        activeRows = rows
        val safeRow = rowIndex.coerceIn(0, rows.lastIndex)
        if (!audioFocusHelper.requestFocus()) { pause(); return }
        onAcquireWakeLock()
        emitState(TtsPlaybackState(bookId, meta.title, targetPage, meta.totalPages.coerceAtLeast(1), safeRow, true, cfg.ttsSleepTimerMode, null))
        deps.bookStore.updateReadingPosition(bookId, targetPage, safeRow)
        scheduleSleepTimer(cfg.ttsSleepTimerMode)
        speakCurrentPage(runtime, safeRow)
    }

    private fun speakCurrentPage(runtime: TtsRuntimeConfig, startRow: Int) {
        ttsController.speakLines(
            rows = activeRows, startIndex = startRow, config = runtime,
            onUtteranceStart = { rowIdx -> onRowStarted(rowIdx) },
            onPageFinished = { scope.launch { advanceToNextNonEmptyPage() } },
            onError = { msg -> onStopService(msg) },
        )
    }

    private fun onRowStarted(rowIdx: Int) {
        emitState(state.copy(rowIndex = rowIdx, isPlaying = true, errorMessage = null))
        val bookId = state.bookId ?: return
        val deps = depsProvider() ?: return
        scope.launch { deps.bookStore.updateReadingPosition(bookId, state.pageNumber, rowIdx) }
    }

    private suspend fun advanceToNextNonEmptyPage() {
        val bookId = state.bookId ?: return onStopService(null)
        if (state.sleepMode == TtsSleepTimerMode.END_OF_PAGE) { pause(); return }
        val deps = depsProvider() ?: return onStopService(null)
        val (cfg, runtime) = TtsSessionNavigator.loadConfigPair(deps.settingsStore)
        val next = TtsSessionNavigator.findNextNonEmptyPage(deps.bookStore, bookId, state.pageNumber, state.totalPages, cfg)
        if (next == null) { onStopService(null); return }
        activeRows = next.rows
        emitState(state.copy(pageNumber = next.pageNumber, rowIndex = 0, isPlaying = true, sleepMode = cfg.ttsSleepTimerMode))
        deps.bookStore.updateReadingPosition(bookId, next.pageNumber, 0)
        speakCurrentPage(runtime, 0)
    }

    private fun scheduleSleepTimer(mode: TtsSleepTimerMode) {
        sleepJob?.cancel()
        val delayMs = TtsSessionNavigator.sleepDelayMs(mode) ?: return
        sleepJob = scope.launch { delay(delayMs); pause() }
    }

    private fun emitState(next: TtsPlaybackState) {
        state = next
        updateMediaSessionState(next.isPlaying)
        onStateChanged(next)
    }

    private fun updateMediaSessionState(playing: Boolean) {
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
        val code = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        mediaSession.setPlaybackState(PlaybackState.Builder().setActions(actions).setState(code, 0L, 1f).build())
    }

    private fun createSessionCallback() = object : MediaSession.Callback() {
        override fun onPlay() = resume()
        override fun onPause() = pause()
        override fun onSkipToNext() = skipBy(1)
        override fun onSkipToPrevious() = skipBy(-1)
        override fun onStop() = onStopService(null)
    }

    companion object {
        private const val MEDIA_SESSION_TAG = "WaraqaTtsSession"
    }
}
