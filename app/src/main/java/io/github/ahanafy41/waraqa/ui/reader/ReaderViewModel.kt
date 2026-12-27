package io.github.ahanafy41.waraqa.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.service.BookExporter
import io.github.ahanafy41.waraqa.service.OcrForegroundService
import io.github.ahanafy41.waraqa.storage.BookStore
import io.github.ahanafy41.waraqa.storage.SettingsStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class ReaderUiState(
    val bookMeta: BookMeta? = null, val activePage: UiPage? = null, val currentPageNumber: Int = 1,
    val focusedLineIndex: Int = 0, val hideRunningHeaders: Boolean = true, val announceBlockRoles: Boolean = true,
    val isExporting: Boolean = false, val exportResults: List<ExportFileResult> = emptyList(), val statusMessage: String = "",
)

class ReaderViewModel(
    private val bookId: String, private val bookStore: BookStore, private val settingsStore: SettingsStore,
    private val bookExporter: BookExporter, private val progressFlow: StateFlow<JobProgress> = OcrForegroundService.progressFlow,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = mutableUiState.asStateFlow()
    private var positionSaveJob: Job? = null
    private var pageLoadJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val config = settingsStore.load()
            val meta = bookStore.loadMeta(bookId)
            val startPage = meta?.lastReadPage?.coerceAtLeast(1) ?: 1
            val startLine = meta?.lastReadLineIndex?.coerceAtLeast(0) ?: 0
            mutableUiState.value = ReaderUiState(meta, currentPageNumber = startPage, focusedLineIndex = startLine, hideRunningHeaders = config.hideRunningHeaders, announceBlockRoles = config.announceBlockRoles)
            openPageInternal(startPage, meta)
            progressFlow.collect { progress -> if (progress.bookId == bookId) refreshFromProgress(progress) }
        }
    }

    fun loadPage(pageNumber: Int) {
        val safePage = pageNumber.coerceAtLeast(1)
        pageLoadJob?.cancel()
        pageLoadJob = viewModelScope.launch(Dispatchers.IO) { openPageInternal(safePage, mutableUiState.value.bookMeta) }
    }

    private fun openPageInternal(safePage: Int, knownMeta: BookMeta?) {
        positionSaveJob?.cancel()
        val uiPage = bookStore.loadUiPage(bookId, safePage)
        val meta = knownMeta ?: bookStore.loadMeta(bookId)
        val lineIdx = if (meta?.lastReadPage == safePage) meta.lastReadLineIndex.coerceAtLeast(0) else 0
        val notice = if (uiPage == null) "جارٍ استخراج الصفحة $safePage الآن..." else ""
        mutableUiState.update { it.copy(bookMeta = it.bookMeta ?: meta, activePage = uiPage, currentPageNumber = safePage, focusedLineIndex = lineIdx, statusMessage = notice) }
        prioritizeOrPrefetch(safePage, uiPage, meta?.totalPages ?: safePage)
        bookStore.updateReadingPosition(bookId, safePage, lineIdx)
    }

    private fun prioritizeOrPrefetch(safePage: Int, uiPage: UiPage?, totalPages: Int) {
        if (uiPage == null) return OcrForegroundService.requestPagePriority(bookId, safePage)
        prefetchNextPage(safePage, totalPages)
    }

    private fun prefetchNextPage(currentPage: Int, totalPages: Int) {
        if (currentPage + 1 <= totalPages && bookStore.loadUiPage(bookId, currentPage + 1) == null) {
            OcrForegroundService.requestPagePriority(bookId, currentPage + 1)
        }
    }

    fun previousPage() {
        val current = mutableUiState.value.currentPageNumber
        if (current <= 1) return setNotice("أنت بالفعل في الصفحة الأولى")
        loadPage(current - 1)
    }

    fun nextPage() {
        val state = mutableUiState.value
        val target = state.currentPageNumber + 1
        if (target > (state.bookMeta?.totalPages ?: state.currentPageNumber)) return setNotice("أنت بالفعل في الصفحة الأخيرة")
        loadPage(target)
    }

    private fun setNotice(message: String) = mutableUiState.update { it.copy(statusMessage = message) }

    fun jumpToPage(target: Int) {
        val total = mutableUiState.value.bookMeta?.totalPages ?: 1
        if (target !in 1..total) mutableUiState.update { it.copy(statusMessage = "أدخل رقم صفحة بين 1 و $total") } else loadPage(target)
    }

    fun nextSemanticLandmarkIndex(currentFlatLineIndex: Int): Int? {
        val state = mutableUiState.value
        return flattenUiPageLines(state.activePage, state.hideRunningHeaders)
            .firstOrNull { it.flatIndex > currentFlatLineIndex && it.isBlockStart && it.blockPrefixAr != null }?.flatIndex
    }

    fun onLineFocused(lineIndex: Int) {
        val safeLine = lineIndex.coerceAtLeast(0)
        val state = mutableUiState.value
        if (state.focusedLineIndex == safeLine) return
        val page = state.currentPageNumber
        mutableUiState.update { it.copy(focusedLineIndex = safeLine) }
        positionSaveJob?.cancel()
        positionSaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(POSITION_SAVE_DEBOUNCE_MS)
            bookStore.updateReadingPosition(bookId, page, safeLine)
        }
    }

    fun fullPageText(): String =
        flattenUiPageLines(mutableUiState.value.activePage, mutableUiState.value.hideRunningHeaders).joinToString("\n") { it.text }

    fun exportFormats(formats: List<ExportFormat>) {
        val meta = mutableUiState.value.bookMeta ?: return
        if (formats.isEmpty()) return
        mutableUiState.update { it.copy(isExporting = true, statusMessage = "جارٍ تصدير الكتاب...") }
        viewModelScope.launch(Dispatchers.IO) {
            bookExporter.exportBook(meta, formats, settingsStore.load()).onSuccess { files ->
                mutableUiState.update { it.copy(isExporting = false, exportResults = files, statusMessage = "تم تصدير ${files.size} ملفات بنجاح") }
            }.onFailure { err ->
                mutableUiState.update { it.copy(isExporting = false, statusMessage = err.message ?: "تعذّر تصدير الكتاب") }
            }
        }
    }

    private fun refreshFromProgress(progress: JobProgress) {
        val state = mutableUiState.value
        val targetPage = state.currentPageNumber
        val updatedMeta = state.bookMeta?.copy(completedPages = progress.currentPage, status = progress.status)
        val refreshed = if (state.activePage == null) bookStore.loadUiPage(bookId, targetPage) else state.activePage
        val pageJustReady = state.activePage == null && refreshed != null
        val notice = if (pageJustReady) "جهزت الصفحة $targetPage" else if (progress.status == BookStatus.COMPLETED) "اكتملت معالجة الكتاب بالكامل" else state.statusMessage
        mutableUiState.update { current ->
            val samePage = current.currentPageNumber == targetPage
            current.copy(bookMeta = updatedMeta ?: current.bookMeta, activePage = if (samePage) refreshed else current.activePage, statusMessage = if (samePage) notice else current.statusMessage)
        }
        if (pageJustReady) prefetchNextPage(targetPage, updatedMeta?.totalPages ?: targetPage)
    }

    class Factory(
        private val bookId: String, private val bookStore: BookStore, private val settingsStore: SettingsStore, private val bookExporter: BookExporter,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ReaderViewModel(bookId, bookStore, settingsStore, bookExporter) as T
    }

    companion object { private const val POSITION_SAVE_DEBOUNCE_MS = 400L }
}
