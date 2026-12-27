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
    viewModel: ReaderViewModel,
    keepScreenOn: Boolean,
    defaultExportFormats: List<ExportFormat>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val listState = rememberLazyListState()
    var showJumpDialog by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var localBanner by remember { mutableStateOf("") }

    KeepScreenOnEffect(keepScreenOn = keepScreenOn)
    LaunchedEffect(uiState.currentPageNumber) {
        listState.scrollToItem(uiState.focusedLineIndex.coerceAtLeast(0))
    }
    ReaderScaffoldBody(uiState, listState, localBanner, viewModel, onBack, { localBanner = it }, { showJumpDialog = true }, { showExportSheet = true }, modifier)
    ReaderModals(
        uiState, defaultExportFormats, showJumpDialog, showExportSheet,
        onDismissJump = { showJumpDialog = false },
        onJump = { page -> showJumpDialog = false; localBanner = ""; viewModel.jumpToPage(page) },
        onStartExport = { formats -> viewModel.exportFormats(formats) },
        onDismissExport = { showExportSheet = false },
    )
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
    onBack: () -> Unit, onBanner: (String) -> Unit, onOpenJump: () -> Unit, onOpenExport: () -> Unit, modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows = remember(uiState.activePage, uiState.hideRunningHeaders) { flattenUiPageLines(uiState.activePage, uiState.hideRunningHeaders) }
    val isProcessing = uiState.bookMeta?.status == BookStatus.RUNNING || uiState.bookMeta?.status == BookStatus.QUEUED
    val totalPages = uiState.bookMeta?.totalPages ?: 1
    Scaffold(
        topBar = {
            ReaderTopBar(
                uiState.bookMeta?.title.orEmpty(), uiState.currentPageNumber, totalPages, isProcessing, onBack, onOpenJump,
                { onBanner(jumpToNextLandmark(viewModel, uiState.focusedLineIndex, scope, listState)) },
                { onBanner(copyTextToClipboard(context, viewModel.fullPageText(), "تم نسخ الصفحة كاملة")) }, onOpenExport,
            )
        },
        bottomBar = { ReaderBottomPaginationBar(uiState.currentPageNumber, totalPages, isProcessing, { onBanner(""); viewModel.previousPage() }, { onBanner(""); viewModel.nextPage() }) },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        ReaderPageContent(uiState, rows, listState, localBanner, viewModel, context, onBanner, Modifier.padding(innerPadding))
    }
}

@Composable
private fun ReaderPageContent(
    uiState: ReaderUiState, rows: List<ReaderLineRow>, listState: LazyListState, localBanner: String,
    viewModel: ReaderViewModel, context: Context, onBanner: (String) -> Unit, modifier: Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        ThrottledStatusBanner(message = localBanner.ifBlank { uiState.statusMessage })
        ReaderLineList(
            rows = rows, focusedLineIndex = uiState.focusedLineIndex, announceBlockRoles = uiState.announceBlockRoles,
            onLineFocused = { viewModel.onLineFocused(it) },
            onCopyLine = { line -> onBanner(copyTextToClipboard(context, line, "تم نسخ السطر")) },
            emptyMessage = if (uiState.activePage == null) "جارٍ استخراج نص هذه الصفحة..." else "لا يوجد نص في هذه الصفحة.",
            listState = listState, modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ReaderModals(
    uiState: ReaderUiState, defaultExportFormats: List<ExportFormat>, showJumpDialog: Boolean, showExportSheet: Boolean,
    onDismissJump: () -> Unit, onJump: (Int) -> Unit, onStartExport: (List<ExportFormat>) -> Unit, onDismissExport: () -> Unit,
) {
    if (showJumpDialog) {
        JumpToPageDialog(uiState.currentPageNumber, uiState.bookMeta?.totalPages ?: 1, onDismissJump, onJump)
    }
    if (showExportSheet) {
        ExportResultsSheet(defaultExportFormats, uiState.isExporting, uiState.exportResults, onStartExport, onDismissExport)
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
