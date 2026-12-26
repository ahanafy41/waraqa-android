package io.github.ahanafy41.waraqa.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.service.BookExporter
import io.github.ahanafy41.waraqa.service.OcrForegroundService
import io.github.ahanafy41.waraqa.storage.BookStore
import io.github.ahanafy41.waraqa.storage.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class ReaderUiState(
    val bookMeta: BookMeta? = null,
    val activePage: UiPage? = null,
    val currentPageNumber: Int = 1,
    val focusedLineIndex: Int = 0,
    val hideRunningHeaders: Boolean = true,
    val announceBlockRoles: Boolean = true,
    val isExporting: Boolean = false,
    val exportResults: List<ExportFileResult> = emptyList(),
    val statusMessage: String = "",
)

class ReaderViewModel(
    private val bookId: String, private val bookStore: BookStore, private val settingsStore: SettingsStore,
    private val bookExporter: BookExporter, private val progressFlow: StateFlow<JobProgress> = OcrForegroundService.progressFlow,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = mutableUiState.asStateFlow()

    init {
        val config = settingsStore.load()
        val meta = bookStore.loadMeta(bookId)
        val startPage = meta?.lastReadPage?.coerceAtLeast(1) ?: 1
        mutableUiState.value = ReaderUiState(
            bookMeta = meta, currentPageNumber = startPage, focusedLineIndex = meta?.lastReadLineIndex?.coerceAtLeast(0) ?: 0,
            hideRunningHeaders = config.hideRunningHeaders, announceBlockRoles = config.announceBlockRoles,
        )
        loadPage(startPage)
        viewModelScope.launch(Dispatchers.IO) {
            progressFlow.collect { progress -> if (progress.bookId == bookId) refreshFromProgress(progress) }
        }
    }

    fun loadPage(pageNumber: Int) {
        val safePage = pageNumber.coerceAtLeast(1)
        viewModelScope.launch(Dispatchers.IO) {
            val meta = bookStore.loadMeta(bookId)
            val page = bookStore.loadUiPage(bookId, safePage)
            val lineIdx = if (meta?.lastReadPage == safePage) meta.lastReadLineIndex.coerceAtLeast(0) else 0
            val notice = if (page == null) "الصفحة $safePage قيد المعالجة" else ""
            mutableUiState.update { it.copy(bookMeta = meta, activePage = page, currentPageNumber = safePage, focusedLineIndex = lineIdx, statusMessage = notice) }
        }
    }

    fun previousPage() {
        val current = mutableUiState.value.currentPageNumber
        if (current <= 1) mutableUiState.update { it.copy(statusMessage = "أنت بالفعل في الصفحة الأولى") } else loadPage(current - 1)
    }

    fun nextPage() {
        val state = mutableUiState.value
        val target = state.currentPageNumber + 1
        if (target > (state.bookMeta?.totalPages ?: state.currentPageNumber)) return setNotice("أنت بالفعل في الصفحة الأخيرة")
        viewModelScope.launch(Dispatchers.IO) {
            val nextUiPage = bookStore.loadUiPage(bookId, target) ?: return@launch setNotice("الصفحة التالية قيد المعالجة")
            val meta = bookStore.loadMeta(bookId)
            mutableUiState.update { it.copy(bookMeta = meta, activePage = nextUiPage, currentPageNumber = target, focusedLineIndex = 0, statusMessage = "") }
        }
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
        val page = mutableUiState.value.currentPageNumber
        mutableUiState.update { it.copy(focusedLineIndex = safeLine) }
        viewModelScope.launch(Dispatchers.IO) { bookStore.updateReadingPosition(bookId, page, safeLine) }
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
        val meta = bookStore.loadMeta(bookId)
        val refreshed = if (state.activePage == null) bookStore.loadUiPage(bookId, state.currentPageNumber) else state.activePage
        val notice = when {
            state.activePage == null && refreshed != null -> "اكتملت الصفحة ${state.currentPageNumber} وهي جاهزة للقراءة"
            progress.status == BookStatus.COMPLETED -> "اكتملت معالجة الكتاب بالكامل"
            else -> state.statusMessage
        }
        mutableUiState.update { it.copy(bookMeta = meta, activePage = refreshed, statusMessage = notice) }
    }

    class Factory(
        private val bookId: String, private val bookStore: BookStore, private val settingsStore: SettingsStore, private val bookExporter: BookExporter,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ReaderViewModel(bookId, bookStore, settingsStore, bookExporter) as T
    }
}
