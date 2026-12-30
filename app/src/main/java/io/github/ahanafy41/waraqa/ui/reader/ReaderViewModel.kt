package io.github.ahanafy41.waraqa.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.service.BookExporter
import io.github.ahanafy41.waraqa.service.OcrForegroundService
import io.github.ahanafy41.waraqa.storage.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class ReaderViewModel(
    private val bookId: String, private val bookStore: BookStore, private val settingsStore: SettingsStore,
    private val bookExporter: BookExporter, private val progressFlow: StateFlow<JobProgress> = OcrForegroundService.progressFlow,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = mutableUiState.asStateFlow()
    private val searchEngine = BookSearchEngine(bookStore)
    private val tocExtractor = BookTocExtractor(bookStore)
    private var positionSaveJob: Job? = null
    private var pageLoadJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = settingsStore.load()
            val meta = bookStore.loadMeta(bookId)
            val startPage = meta?.lastReadPage?.coerceAtLeast(1) ?: 1
            val startLine = meta?.lastReadLineIndex?.coerceAtLeast(0) ?: 0
            mutableUiState.value = ReaderUiState(
                bookMeta = meta, currentPageNumber = startPage, focusedLineIndex = startLine,
                hideRunningHeaders = cfg.hideRunningHeaders, announceBlockRoles = cfg.announceBlockRoles,
                readingMode = cfg.readerReadingMode, fontScale = cfg.readerFontScale,
                lineSpacingMultiplier = cfg.readerLineSpacingMultiplier, themeMode = cfg.readerThemeMode,
                ttsSpeechRate = cfg.ttsSpeechRate, ttsPitch = cfg.ttsPitch, ttsEnginePackage = cfg.ttsEnginePackage,
                ttsVoiceName = cfg.ttsVoiceName, ttsSleepTimerMode = cfg.ttsSleepTimerMode,
                isCurrentPageBookmarked = meta?.bookmarks?.any { it.pageNumber == startPage } == true,
            )
            applyBookPageOpen(bookId, startPage, meta, null, bookStore, mutableUiState)
            progressFlow.collect { progress -> if (progress.bookId == bookId) applyProgressRefresh(bookId, progress, bookStore, mutableUiState) }
        }
    }

    fun loadPage(pageNumber: Int, targetLineIndex: Int? = null) {
        val safePage = pageNumber.coerceAtLeast(1)
        pageLoadJob?.cancel()
        positionSaveJob?.cancel()
        pageLoadJob = viewModelScope.launch(Dispatchers.IO) {
            applyBookPageOpen(bookId, safePage, mutableUiState.value.bookMeta, targetLineIndex, bookStore, mutableUiState)
        }
    }

    fun jumpToPageAndLine(pageNumber: Int, lineIndex: Int) = loadPage(pageNumber, lineIndex.coerceAtLeast(0))
    fun previousPage() = if (mutableUiState.value.currentPageNumber <= 1) setNotice("أنت بالفعل في الصفحة الأولى") else loadPage(mutableUiState.value.currentPageNumber - 1)
    fun nextPage() {
        val st = mutableUiState.value
        val target = st.currentPageNumber + 1
        if (target > (st.bookMeta?.totalPages ?: st.currentPageNumber)) setNotice("أنت بالفعل في الصفحة الأخيرة") else loadPage(target)
    }
    fun setNotice(message: String) = mutableUiState.update { it.copy(statusMessage = message) }
    fun setTtsPlaying(playing: Boolean) = mutableUiState.update { it.copy(isTtsPlaying = playing) }
    fun jumpToPage(target: Int) {
        val total = mutableUiState.value.bookMeta?.totalPages ?: 1
        if (target !in 1..total) setNotice("أدخل رقم صفحة بين 1 و $total") else loadPage(target)
    }

    fun nextSemanticLandmarkIndex(currentFlatLineIndex: Int): Int? =
        currentLinesSnapshot().firstOrNull { it.flatIndex > currentFlatLineIndex && it.isBlockStart && it.blockPrefixAr != null }?.flatIndex

    fun toggleReadingMode() {
        val next = if (mutableUiState.value.readingMode == ReaderReadingMode.PARAGRAPH) ReaderReadingMode.LINE else ReaderReadingMode.PARAGRAPH
        mutableUiState.update { it.copy(readingMode = next, focusedLineIndex = 0, statusMessage = if (next == ReaderReadingMode.PARAGRAPH) "تم تفعيل وضع الفقرات المتصلة" else "تم تفعيل وضع السطور") }
        viewModelScope.launch(Dispatchers.IO) { settingsStore.update { it.copy(readerReadingMode = next) } }
    }
    fun updateFontScale(scale: Float) {
        val clamped = scale.coerceIn(0.85f, 1.8f); mutableUiState.update { it.copy(fontScale = clamped) }
        viewModelScope.launch(Dispatchers.IO) { settingsStore.update { it.copy(readerFontScale = clamped) } }
    }
    fun updateThemeMode(mode: ReaderThemeMode) {
        mutableUiState.update { it.copy(themeMode = mode) }
        viewModelScope.launch(Dispatchers.IO) { settingsStore.update { it.copy(readerThemeMode = mode) } }
    }
    fun updateSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.6f, 2.0f); mutableUiState.update { it.copy(ttsSpeechRate = clamped) }
        viewModelScope.launch(Dispatchers.IO) { settingsStore.update { it.copy(ttsSpeechRate = clamped) } }
    }
    fun applyTtsSettings(pitch: Float? = null, enginePackage: String? = null, voiceName: String? = null, updateVoiceSelection: Boolean = false, sleepMode: TtsSleepTimerMode? = null) =
        viewModelScope.launch(Dispatchers.IO) { applyTtsSettingsUpdate(settingsStore, mutableUiState, pitch, enginePackage, voiceName, updateVoiceSelection, sleepMode) }

    fun searchInBook(query: String) {
        val st = mutableUiState.value
        mutableUiState.update { it.copy(searchQuery = query, isSearching = true, hasSearched = true) }
        viewModelScope.launch {
            val hits = searchEngine.searchBook(bookId, query, st.hideRunningHeaders, st.readingMode)
            mutableUiState.update { it.copy(searchResults = hits, isSearching = false) }
        }
    }
    fun loadToc() {
        val st = mutableUiState.value
        viewModelScope.launch { mutableUiState.update { it.copy(tocEntries = tocExtractor.extractToc(bookId, st.hideRunningHeaders, st.readingMode)) } }
    }
    fun toggleBookmarkForCurrentPosition() {
        val st = mutableUiState.value
        viewModelScope.launch(Dispatchers.IO) {
            val removed = st.isCurrentPageBookmarked
            val updated = if (removed) bookStore.removeBookmarksForPage(bookId, st.currentPageNumber)
            else bookStore.addBookmark(bookId, BookBookmark(st.currentPageNumber, st.focusedLineIndex, currentLinesSnapshot().getOrNull(st.focusedLineIndex)?.text.orEmpty().take(40), System.currentTimeMillis()))
            val msg = if (removed) "تمت إزالة العلامة المرجعية" else "تم حفظ العلامة المرجعية في صفحة ${st.currentPageNumber}"
            mutableUiState.update { it.copy(bookMeta = updated ?: it.bookMeta, isCurrentPageBookmarked = !removed, statusMessage = msg) }
        }
    }
    fun deleteBookmark(bookmark: BookBookmark) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = bookStore.removeBookmark(bookId, bookmark.pageNumber, bookmark.lineIndex)
            mutableUiState.update { it.copy(bookMeta = updated ?: it.bookMeta, isCurrentPageBookmarked = updated?.bookmarks?.any { b -> b.pageNumber == it.currentPageNumber } == true) }
        }
    }
    fun updateLineText(flatIndex: Int, newText: String) {
        val st = mutableUiState.value
        val page = st.activePage ?: return
        val updatedPage = replaceLineTextInUiPage(page, flatIndex, newText, st.hideRunningHeaders, st.readingMode)
        mutableUiState.update { it.copy(activePage = updatedPage, statusMessage = "تم حفظ تعديل النص") }
        viewModelScope.launch(Dispatchers.IO) { bookStore.saveUiPage(bookId, updatedPage) }
    }
    fun onLineFocused(lineIndex: Int) {
        val safeLine = lineIndex.coerceAtLeast(0)
        val st = mutableUiState.value
        if (st.focusedLineIndex == safeLine) return
        val page = st.currentPageNumber
        mutableUiState.update { it.copy(focusedLineIndex = safeLine) }
        positionSaveJob?.cancel()
        positionSaveJob = viewModelScope.launch(Dispatchers.IO) { delay(400L); bookStore.updateReadingPosition(bookId, page, safeLine) }
    }
    fun currentLinesSnapshot(): List<ReaderLineRow> = flattenUiPageLines(mutableUiState.value.activePage, mutableUiState.value.hideRunningHeaders, mutableUiState.value.readingMode)
    fun fullPageText(): String = currentLinesSnapshot().joinToString("\n") { it.text }
    fun exportFormats(formats: List<ExportFormat>) {
        val meta = mutableUiState.value.bookMeta ?: return
        if (formats.isEmpty()) return
        mutableUiState.update { it.copy(isExporting = true, statusMessage = "جارٍ تصدير الكتاب...") }
        viewModelScope.launch(Dispatchers.IO) {
            bookExporter.exportBook(meta, formats, settingsStore.load())
                .onSuccess { files -> mutableUiState.update { it.copy(isExporting = false, exportResults = files, statusMessage = "تم تصدير ${files.size} ملفات بنجاح") } }
                .onFailure { err -> mutableUiState.update { it.copy(isExporting = false, statusMessage = err.message ?: "تعذّر تصدير الكتاب") } }
        }
    }
    class Factory(private val bookId: String, private val bookStore: BookStore, private val settingsStore: SettingsStore, private val bookExporter: BookExporter) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ReaderViewModel(bookId, bookStore, settingsStore, bookExporter) as T
    }
}
