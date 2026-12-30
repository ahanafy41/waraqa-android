package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.github.ahanafy41.waraqa.domain.ExportFormat

class ReaderDialogsState {
    var showJump by mutableStateOf(false)
    var showExport by mutableStateOf(false)
    var showAudioExport by mutableStateOf(false)
    var showSearch by mutableStateOf(false)
    var showToc by mutableStateOf(false)
    var showAppearance by mutableStateOf(false)
    var showVoicePicker by mutableStateOf(false)
    var editingRow by mutableStateOf<ReaderLineRow?>(null)
}

@Composable
internal fun ReaderModalsHost(
    uiState: ReaderUiState,
    defaultExportFormats: List<ExportFormat>,
    dialogs: ReaderDialogsState,
    viewModel: ReaderViewModel,
    onClearBanner: () -> Unit,
) {
    if (dialogs.showJump) {
        JumpToPageDialog(uiState.currentPageNumber, uiState.bookMeta?.totalPages ?: 1, { dialogs.showJump = false }) { page ->
            dialogs.showJump = false; onClearBanner(); viewModel.jumpToPage(page)
        }
    }
    if (dialogs.showExport) ExportResultsSheet(defaultExportFormats, uiState.isExporting, uiState.exportResults, { viewModel.exportFormats(it) }, { dialogs.showExport = false })
    if (dialogs.showSearch) {
        ReaderSearchDialog(uiState.searchQuery, uiState.searchResults, uiState.isSearching, uiState.hasSearched, { viewModel.searchInBook(it) }, { hit ->
            dialogs.showSearch = false; viewModel.jumpToPageAndLine(hit.pageNumber, hit.lineIndex)
        }, { dialogs.showSearch = false })
    }
    if (dialogs.showToc) {
        ReaderTocSheet(uiState.tocEntries, uiState.bookMeta?.bookmarks.orEmpty(), { p, l -> dialogs.showToc = false; viewModel.jumpToPageAndLine(p, l) }, { viewModel.deleteBookmark(it) }, { dialogs.showToc = false })
    }
    ReaderTtsModalsHost(uiState, dialogs, viewModel)
    dialogs.editingRow?.let { row ->
        EditLineDialog(row.text, { updated -> viewModel.updateLineText(row.flatIndex, updated); dialogs.editingRow = null }, { dialogs.editingRow = null })
    }
}

@Composable
private fun ReaderTtsModalsHost(uiState: ReaderUiState, dialogs: ReaderDialogsState, viewModel: ReaderViewModel) {
    val context = LocalContext.current
    if (dialogs.showAudioExport && uiState.bookMeta != null) {
        AudioExportDialog(uiState.bookMeta) { dialogs.showAudioExport = false }
    }
    if (dialogs.showAppearance) {
        ReaderAppearanceSheet(
            uiState = uiState, onFontScaleChange = { viewModel.updateFontScale(it) },
            onThemeModeChange = { viewModel.updateThemeMode(it) }, onToggleReadingMode = { viewModel.toggleReadingMode() },
            onSpeechRateChange = { r -> ReaderTtsCoordinator.updateSpeechRate(context, viewModel, r) },
            onPitchChange = { p -> ReaderTtsCoordinator.updateTtsSettings(context, viewModel, pitch = p) },
            onSleepTimerChange = { mode -> ReaderTtsCoordinator.updateTtsSettings(context, viewModel, sleepMode = mode) },
            onOpenVoicePicker = { dialogs.showAppearance = false; dialogs.showVoicePicker = true },
            onDismiss = { dialogs.showAppearance = false },
        )
    }
    if (dialogs.showVoicePicker) {
        TtsVoicePickerDialog(
            uiState.ttsEnginePackage, uiState.ttsVoiceName, uiState.ttsSpeechRate, uiState.ttsPitch,
            onSave = { eng, voice ->
                ReaderTtsCoordinator.updateTtsSettings(context, viewModel, enginePackage = eng, voiceName = voice, updateVoiceSelection = true)
                dialogs.showVoicePicker = false
            },
            onDismiss = { dialogs.showVoicePicker = false },
        )
    }
}
