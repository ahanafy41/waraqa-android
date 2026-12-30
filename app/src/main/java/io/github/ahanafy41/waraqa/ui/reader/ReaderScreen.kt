package io.github.ahanafy41.waraqa.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.BookStatus
import io.github.ahanafy41.waraqa.domain.ExportFormat
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel, keepScreenOn: Boolean, defaultExportFormats: List<ExportFormat>,
    onBack: () -> Unit, modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val listState = rememberLazyListState()
    val dialogs = remember { ReaderDialogsState() }
    var localBanner by remember { mutableStateOf("") }

    KeepScreenOnEffect(keepScreenOn = keepScreenOn)
    ReaderTtsSyncEffects(uiState, listState, viewModel)
    ReaderScaffoldBody(uiState, listState, localBanner, viewModel, dialogs, onBack, { localBanner = it }, modifier)
    ReaderModalsHost(uiState, defaultExportFormats, dialogs, viewModel) { localBanner = "" }
}

@Composable
private fun KeepScreenOnEffect(keepScreenOn: Boolean) {
    val hostView = LocalView.current
    DisposableEffect(keepScreenOn, hostView) {
        val previousState = hostView.keepScreenOn
        hostView.keepScreenOn = keepScreenOn
        onDispose { hostView.keepScreenOn = previousState }
    }
}

@Composable
private fun ReaderScaffoldBody(
    uiState: ReaderUiState, listState: LazyListState, localBanner: String, viewModel: ReaderViewModel,
    dialogs: ReaderDialogsState, onBack: () -> Unit, onBanner: (String) -> Unit, modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows = remember(uiState.activePage, uiState.hideRunningHeaders, uiState.readingMode) {
        flattenUiPageLines(uiState.activePage, uiState.hideRunningHeaders, uiState.readingMode)
    }
    val isProcessing = uiState.bookMeta?.status == BookStatus.RUNNING || uiState.bookMeta?.status == BookStatus.QUEUED
    val totalPages = uiState.bookMeta?.totalPages ?: 1
    val barActions = buildBarActions(context, scope, uiState, listState, viewModel, dialogs, onBack, onBanner)
    Scaffold(
        topBar = { ReaderTopBar(uiState.bookMeta?.title.orEmpty(), uiState.currentPageNumber, totalPages, isProcessing, uiState.readingMode, uiState.isCurrentPageBookmarked, barActions) },
        bottomBar = {
            ReaderBottomPaginationBar(
                uiState.currentPageNumber, totalPages, isProcessing, uiState.isTtsPlaying,
                { onBanner(""); viewModel.previousPage() }, { ReaderTtsCoordinator.togglePlayback(context, uiState) },
                { onBanner(""); viewModel.nextPage() }, { ReaderTtsCoordinator.skipParagraph(context, -1) }, { ReaderTtsCoordinator.skipParagraph(context, 1) },
            )
        },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        ReaderPageColumn(uiState, rows, listState, localBanner, viewModel, context, onBanner, { dialogs.editingRow = it }, Modifier.padding(innerPadding))
    }
}

private fun buildBarActions(
    context: Context, scope: CoroutineScope, uiState: ReaderUiState, listState: LazyListState,
    viewModel: ReaderViewModel, dialogs: ReaderDialogsState, onBack: () -> Unit, onBanner: (String) -> Unit,
): ReaderBarActions = ReaderBarActions(
    onBack, { dialogs.showJump = true }, { dialogs.showSearch = true },
    { viewModel.loadToc(); dialogs.showToc = true }, { viewModel.toggleBookmarkForCurrentPosition() },
    { dialogs.showAppearance = true }, { viewModel.toggleReadingMode() },
    { onBanner(jumpToNextLandmark(viewModel, uiState.focusedLineIndex, scope, listState)) },
    { onBanner(copyTextToClipboard(context, viewModel.fullPageText(), "تم نسخ الصفحة كاملة")) },
    { dialogs.showExport = true }, { dialogs.showAudioExport = true },
)

@Composable
private fun ReaderPageColumn(
    uiState: ReaderUiState, rows: List<ReaderLineRow>, listState: LazyListState, localBanner: String,
    viewModel: ReaderViewModel, context: Context, onBanner: (String) -> Unit, onEditRow: (ReaderLineRow) -> Unit, modifier: Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        ThrottledStatusBanner(message = localBanner.ifBlank { uiState.statusMessage })
        ReaderLineList(
            rows = rows, focusedLineIndex = uiState.focusedLineIndex, announceBlockRoles = uiState.announceBlockRoles,
            onLineFocused = { viewModel.onLineFocused(it) }, onCopyLine = { line -> onBanner(copyTextToClipboard(context, line, "تم نسخ السطر")) },
            onEditLine = onEditRow, onReadFromLine = { idx -> ReaderTtsCoordinator.startFromLine(context, uiState, idx) },
            emptyMessage = if (uiState.activePage == null) "جارٍ استخراج نص هذه الصفحة..." else "لا يوجد نص في هذه الصفحة.",
            fontScale = uiState.fontScale, lineSpacingMultiplier = uiState.lineSpacingMultiplier, themeMode = uiState.themeMode,
            listState = listState, modifier = Modifier.weight(1f),
        )
    }
}

private fun jumpToNextLandmark(viewModel: ReaderViewModel, currentIdx: Int, scope: CoroutineScope, listState: LazyListState): String {
    val target = viewModel.nextSemanticLandmarkIndex(currentIdx) ?: return "لا توجد عناوين أو هوامش تالية في هذه الصفحة"
    viewModel.onLineFocused(target)
    scope.launch { listState.animateScrollToItem(target) }
    return "تم الانتقال إلى الكتلة الدلالية التالية"
}

private fun copyTextToClipboard(context: Context, text: String, successMsg: String): String {
    if (text.isBlank()) return "لا يوجد نص للنسخ"
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return "تعذّر الوصول إلى الحافظة"
    clipboard.setPrimaryClip(ClipData.newPlainText("waraqa", text))
    return successMsg
}
