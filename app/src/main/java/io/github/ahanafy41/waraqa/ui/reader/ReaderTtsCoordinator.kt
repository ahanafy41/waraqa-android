package io.github.ahanafy41.waraqa.ui.reader

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.ahanafy41.waraqa.domain.TtsSleepTimerMode
import io.github.ahanafy41.waraqa.service.TtsPlaybackService

@Composable
fun ReaderTtsSyncEffects(
    uiState: ReaderUiState,
    listState: LazyListState,
    viewModel: ReaderViewModel,
) {
    val playback by TtsPlaybackService.playbackState.collectAsState()
    val currentBookId = uiState.bookMeta?.bookId

    LaunchedEffect(playback, currentBookId) {
        if (currentBookId == null) return@LaunchedEffect
        val isSameBook = playback.bookId == currentBookId
        viewModel.setTtsPlaying(isSameBook && playback.isPlaying)
        if (isSameBook && !playback.errorMessage.isNullOrBlank()) {
            viewModel.setNotice(playback.errorMessage.orEmpty())
        }
        if (!isSameBook || !playback.isPlaying) return@LaunchedEffect
        if (playback.pageNumber != uiState.currentPageNumber) {
            viewModel.loadPage(playback.pageNumber, playback.rowIndex)
        } else if (playback.rowIndex != uiState.focusedLineIndex) {
            viewModel.onLineFocused(playback.rowIndex)
        }
    }

    LaunchedEffect(uiState.currentPageNumber, uiState.focusedLineIndex, uiState.activePage, uiState.readingMode) {
        val rows = flattenUiPageLines(uiState.activePage, uiState.hideRunningHeaders, uiState.readingMode)
        if (rows.isNotEmpty()) {
            listState.scrollToItem(uiState.focusedLineIndex.coerceIn(0, rows.lastIndex))
        }
    }
}

object ReaderTtsCoordinator {
    fun togglePlayback(context: Context, uiState: ReaderUiState) {
        val bookId = uiState.bookMeta?.bookId ?: return
        val current = TtsPlaybackService.playbackState.value
        if (current.bookId == bookId && current.isPlaying) {
            TtsPlaybackService.stopPlayback(context)
        } else {
            TtsPlaybackService.startPlayback(context, bookId, uiState.currentPageNumber, uiState.focusedLineIndex)
        }
    }

    fun startFromLine(context: Context, uiState: ReaderUiState, flatIndex: Int) {
        val bookId = uiState.bookMeta?.bookId ?: return
        TtsPlaybackService.startPlayback(context, bookId, uiState.currentPageNumber, flatIndex.coerceAtLeast(0))
    }

    fun skipParagraph(context: Context, delta: Int) {
        TtsPlaybackService.skipParagraph(context, delta)
    }

    fun updateSpeechRate(context: Context, viewModel: ReaderViewModel, rate: Float) {
        viewModel.updateSpeechRate(rate)
        TtsPlaybackService.updateLiveConfig(context)
    }

    fun updateTtsSettings(
        context: Context,
        viewModel: ReaderViewModel,
        pitch: Float? = null,
        enginePackage: String? = null,
        voiceName: String? = null,
        updateVoiceSelection: Boolean = false,
        sleepMode: TtsSleepTimerMode? = null,
    ) {
        viewModel.applyTtsSettings(pitch, enginePackage, voiceName, updateVoiceSelection, sleepMode)
        TtsPlaybackService.updateLiveConfig(context)
    }
}
