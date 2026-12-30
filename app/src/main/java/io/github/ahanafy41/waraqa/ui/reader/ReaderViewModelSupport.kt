package io.github.ahanafy41.waraqa.ui.reader

import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.service.OcrForegroundService
import io.github.ahanafy41.waraqa.storage.BookStore
import io.github.ahanafy41.waraqa.storage.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal suspend fun applyTtsSettingsUpdate(
    settingsStore: SettingsStore,
    mutableUiState: MutableStateFlow<ReaderUiState>,
    pitch: Float?,
    enginePackage: String?,
    voiceName: String?,
    updateVoiceSelection: Boolean,
    sleepMode: TtsSleepTimerMode?,
) {
    val clampedPitch = pitch?.coerceIn(ReaderTtsController.MIN_PITCH, ReaderTtsController.MAX_PITCH)
    mutableUiState.update { current ->
        current.copy(
            ttsPitch = clampedPitch ?: current.ttsPitch,
            ttsEnginePackage = if (updateVoiceSelection) enginePackage else current.ttsEnginePackage,
            ttsVoiceName = if (updateVoiceSelection) voiceName else current.ttsVoiceName,
            ttsSleepTimerMode = sleepMode ?: current.ttsSleepTimerMode,
        )
    }
    settingsStore.update { cfg ->
        cfg.copy(
            ttsPitch = clampedPitch ?: cfg.ttsPitch,
            ttsEnginePackage = if (updateVoiceSelection) enginePackage else cfg.ttsEnginePackage,
            ttsVoiceName = if (updateVoiceSelection) voiceName else cfg.ttsVoiceName,
            ttsSleepTimerMode = sleepMode ?: cfg.ttsSleepTimerMode,
        )
    }
}

internal fun applyBookPageOpen(
    bookId: String, safePage: Int, knownMeta: BookMeta?, explicitLine: Int?,
    bookStore: BookStore, mutableUiState: MutableStateFlow<ReaderUiState>,
) {
    val uiPage = bookStore.loadUiPage(bookId, safePage)
    val meta = knownMeta ?: bookStore.loadMeta(bookId)
    val lineIdx = explicitLine ?: if (meta?.lastReadPage == safePage) meta.lastReadLineIndex.coerceAtLeast(0) else 0
    val notice = if (uiPage == null) "جارٍ استخراج الصفحة $safePage الآن..." else ""
    mutableUiState.update {
        it.copy(
            bookMeta = it.bookMeta ?: meta, activePage = uiPage, currentPageNumber = safePage,
            focusedLineIndex = lineIdx, statusMessage = notice,
            isCurrentPageBookmarked = (it.bookMeta ?: meta)?.bookmarks?.any { b -> b.pageNumber == safePage } == true,
        )
    }
    val total = meta?.totalPages ?: safePage
    if (uiPage == null) {
        OcrForegroundService.requestPagePriority(bookId, safePage)
    } else if (safePage + 1 <= total && bookStore.loadUiPage(bookId, safePage + 1) == null) {
        OcrForegroundService.requestPagePriority(bookId, safePage + 1)
    }
    bookStore.updateReadingPosition(bookId, safePage, lineIdx)
}

internal fun applyProgressRefresh(
    bookId: String, progress: JobProgress, bookStore: BookStore, mutableUiState: MutableStateFlow<ReaderUiState>,
) {
    val state = mutableUiState.value
    val targetPage = state.currentPageNumber
    val updatedMeta = state.bookMeta?.copy(completedPages = progress.currentPage, status = progress.status)
    val refreshed = if (state.activePage == null) bookStore.loadUiPage(bookId, targetPage) else state.activePage
    val pageJustReady = state.activePage == null && refreshed != null
    val notice = when {
        pageJustReady -> "جهزت الصفحة $targetPage"
        progress.status == BookStatus.COMPLETED -> "اكتملت معالجة الكتاب بالكامل"
        else -> state.statusMessage
    }
    mutableUiState.update { current ->
        val samePage = current.currentPageNumber == targetPage
        current.copy(bookMeta = updatedMeta ?: current.bookMeta, activePage = if (samePage) refreshed else current.activePage, statusMessage = if (samePage) notice else current.statusMessage)
    }
    if (pageJustReady && targetPage + 1 <= (updatedMeta?.totalPages ?: targetPage) && bookStore.loadUiPage(bookId, targetPage + 1) == null) {
        OcrForegroundService.requestPagePriority(bookId, targetPage + 1)
    }
}
