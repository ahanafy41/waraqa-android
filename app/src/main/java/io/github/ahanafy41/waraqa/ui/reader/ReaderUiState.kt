package io.github.ahanafy41.waraqa.ui.reader

import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.storage.BookSearchHit
import io.github.ahanafy41.waraqa.storage.TocEntry

data class ReaderUiState(
    val bookMeta: BookMeta? = null,
    val activePage: UiPage? = null,
    val currentPageNumber: Int = 1,
    val focusedLineIndex: Int = 0,
    val hideRunningHeaders: Boolean = true,
    val announceBlockRoles: Boolean = true,
    val readingMode: ReaderReadingMode = ReaderReadingMode.PARAGRAPH,
    val fontScale: Float = 1.0f,
    val lineSpacingMultiplier: Float = 1.35f,
    val themeMode: ReaderThemeMode = ReaderThemeMode.SYSTEM,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsEnginePackage: String? = null,
    val ttsVoiceName: String? = null,
    val ttsSleepTimerMode: TtsSleepTimerMode = TtsSleepTimerMode.OFF,
    val isCurrentPageBookmarked: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<BookSearchHit> = emptyList(),
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val tocEntries: List<TocEntry> = emptyList(),
    val isTtsPlaying: Boolean = false,
    val isExporting: Boolean = false,
    val exportResults: List<ExportFileResult> = emptyList(),
    val statusMessage: String = "",
)
