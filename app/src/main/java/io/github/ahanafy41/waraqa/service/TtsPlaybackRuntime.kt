package io.github.ahanafy41.waraqa.service

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import io.github.ahanafy41.waraqa.domain.TtsPlaybackState
import io.github.ahanafy41.waraqa.domain.TtsSleepTimerMode
import io.github.ahanafy41.waraqa.ui.reader.ReaderLineRow
import io.github.ahanafy41.waraqa.ui.reader.ReaderTtsController
import io.github.ahanafy41.waraqa.ui.reader.TtsRuntimeConfig
import io.github.ahanafy41.waraqa.ui.reader.TtsTextSanitizer
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val mediaSession: MediaSession = MediaSession(context, MEDIA_SESSION_TAG).apply {
        setCallback(createSessionCallback())
        isActive = true
    }
    private val playbackGen = AtomicLong(0L)
    private var sleepJob: Job? = null
    private var pauseShutdownJob: Job? = null

    @Volatile
    private var isShuttingDown = false

    @Volatile
    private var activeRows: List<ReaderLineRow> = emptyList()

    @Volatile
    private var state: TtsPlaybackState = TtsPlaybackState()

    fun startBookPage(bookId: String, pageNumber: Int, rowIndex: Int) {
        isShuttingDown = false
        pauseShutdownJob?.cancel()
        val gen = playbackGen.incrementAndGet()
        scope.launch {
            startSpeakingBookPage(bookId, pageNumber, rowIndex, gen)
        }
    }

    fun togglePlayPause() {
        if (state.isPlaying) {
            pause()
        } else {
            resume()
        }
    }

    fun resume() {
        val current = state
        current.bookId?.let { startBookPage(it, current.pageNumber, current.rowIndex) }
    }

    fun skipBy(delta: Int) {
        val current = state
        val bookId = current.bookId ?: return
        val rows = activeRows
        if (rows.isEmpty()) {
            return
        }
        val nextRow = (current.rowIndex + delta).coerceIn(0, rows.lastIndex)
        startBookPage(bookId, current.pageNumber, nextRow)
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
        playbackGen.incrementAndGet()
        ttsController.stop()
        sleepJob?.cancel()
        onReleaseWakeLock()
        emitState(state.copy(isPlaying = false))
        schedulePausedAutoShutdown()
    }

    fun stopSession() {
        isShuttingDown = true
        playbackGen.incrementAndGet()
        sleepJob?.cancel()
        pauseShutdownJob?.cancel()
        ttsController.stop()
        audioFocusHelper.release()
        onReleaseWakeLock()
        setMediaSessionState(PlaybackState.STATE_STOPPED)
        mediaSession.isActive = false
    }

    fun release() {
        stopSession()
        ttsController.release()
        mediaSession.release()
    }

    private suspend fun startSpeakingBookPage(bookId: String, pageNumber: Int, rowIndex: Int, gen: Long) {
        val deps = depsProvider() ?: return onStopService(null)
        val meta = deps.bookStore.loadMeta(bookId) ?: return onStopService(null)
        val (cfg, runtime) = TtsSessionNavigator.loadConfigPair(deps.settingsStore)
        var targetPage = pageNumber.coerceIn(1, meta.totalPages.coerceAtLeast(1))
        var rows = TtsSessionNavigator.loadPageRows(deps.bookStore, bookId, targetPage, cfg)
        if (TtsTextSanitizer.chunkRowsForTts(rows, rowIndex).isEmpty()) {
            val next = TtsSessionNavigator.findNextNonEmptyPage(deps.bookStore, bookId, targetPage, meta.totalPages, cfg)
            if (next == null) {
                onStopService(MSG_NO_TEXT_AR)
                return
            }
            targetPage = next.pageNumber
            rows = next.rows
        }
        if (!isCurrentGeneration(gen)) {
            return
        }
        activeRows = rows
        val safeRow = rowIndex.coerceIn(0, rows.lastIndex)
        if (!audioFocusHelper.requestFocus()) {
            pause()
            return
        }
        mediaSession.isActive = true
        onAcquireWakeLock()
        val nextState = TtsPlaybackState(
            bookId,
            meta.title,
            targetPage,
            meta.totalPages.coerceAtLeast(1),
            safeRow,
            true,
            cfg.ttsSleepTimerMode,
            null,
        )
        emitState(nextState)
        deps.bookStore.updateReadingPosition(bookId, targetPage, safeRow)
        scheduleSleepTimer(cfg.ttsSleepTimerMode)
        speakCurrentPage(runtime, safeRow, gen)
    }

    private fun speakCurrentPage(runtime: TtsRuntimeConfig, startRow: Int, gen: Long) {
        if (!isCurrentGeneration(gen)) {
            return
        }
        ttsController.speakLines(
            rows = activeRows,
            startIndex = startRow,
            config = runtime,
            onUtteranceStart = { rowIdx -> onRowStarted(rowIdx, gen) },
            onPageFinished = { scope.launch { advanceToNextNonEmptyPage(gen) } },
            onError = { msg -> onStopService(msg) },
        )
    }

    private fun onRowStarted(rowIdx: Int, gen: Long) {
        if (!isCurrentGeneration(gen)) {
            return
        }
        onAcquireWakeLock()
        val updated = state.copy(rowIndex = rowIdx, isPlaying = true, errorMessage = null)
        emitState(updated)
        val bookId = updated.bookId ?: return
        val deps = depsProvider() ?: return
        scope.launch {
            deps.bookStore.updateReadingPosition(bookId, updated.pageNumber, rowIdx)
        }
    }

    private suspend fun advanceToNextNonEmptyPage(gen: Long) {
        if (!isCurrentGeneration(gen)) {
            return
        }
        val current = state
        val bookId = current.bookId ?: return onStopService(null)
        if (current.sleepMode == TtsSleepTimerMode.END_OF_PAGE) {
            pause()
            return
        }
        val deps = depsProvider() ?: return onStopService(null)
        val (cfg, runtime) = TtsSessionNavigator.loadConfigPair(deps.settingsStore)
        val next = TtsSessionNavigator.findNextNonEmptyPage(
            deps.bookStore,
            bookId,
            current.pageNumber,
            current.totalPages,
            cfg,
        )
        if (!isCurrentGeneration(gen)) {
            return
        }
        if (next == null) {
            onStopService(null)
            return
        }
        onAcquireWakeLock()
        activeRows = next.rows
        emitState(
            state.copy(
                pageNumber = next.pageNumber,
                rowIndex = 0,
                isPlaying = true,
                sleepMode = cfg.ttsSleepTimerMode,
            ),
        )
        deps.bookStore.updateReadingPosition(bookId, next.pageNumber, 0)
        speakCurrentPage(runtime, 0, gen)
    }

    private fun scheduleSleepTimer(mode: TtsSleepTimerMode) {
        sleepJob?.cancel()
        val delayMs = TtsSessionNavigator.sleepDelayMs(mode) ?: return
        sleepJob = scope.launch {
            delay(delayMs)
            pause()
        }
    }

    private fun schedulePausedAutoShutdown() {
        pauseShutdownJob?.cancel()
        pauseShutdownJob = scope.launch {
            delay(PAUSE_AUTO_SHUTDOWN_MS)
            if (!state.isPlaying && !isShuttingDown) {
                onStopService(null)
            }
        }
    }

    private fun isCurrentGeneration(gen: Long): Boolean =
        !isShuttingDown && playbackGen.get() == gen

    private fun emitState(next: TtsPlaybackState) {
        if (isShuttingDown) {
            return
        }
        state = next
        val code = if (next.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        setMediaSessionState(code)
        updateMediaMetadata(next)
        onStateChanged(next)
    }

    private fun setMediaSessionState(stateCode: Int) {
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_STOP
        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(stateCode, 0L, 1f)
            .build()
        mediaSession.setPlaybackState(playbackState)
    }

    private fun updateMediaMetadata(next: TtsPlaybackState) {
        val title = next.bookTitle.ifBlank { DEFAULT_TITLE_AR }
        val subtitle = "صفحة ${next.pageNumber} من ${next.totalPages.coerceAtLeast(1)}"
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
            .build()
        mediaSession.setMetadata(metadata)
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
        private const val DEFAULT_TITLE_AR = "القراءة الصوتية"
        private const val MSG_NO_TEXT_AR = "لا يوجد نص جاهز للقراءة الصوتية."
        private const val PAUSE_AUTO_SHUTDOWN_MS = 10L * 60L * 1000L
    }
}
