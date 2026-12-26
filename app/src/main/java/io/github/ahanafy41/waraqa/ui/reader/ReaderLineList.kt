package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.UiBlock
import io.github.ahanafy41.waraqa.domain.UiPage
import java.util.Locale

private const val MIN_LINE_HEIGHT_DP = 48
private const val ACTION_COPY_LINE_AR = "نسخ هذا السطر"
private val RUNNING_HEADER_ROLES = setOf("HEADER", "PAGE_NUMBER")

data class ReaderLineRow(
    val flatIndex: Int,
    val text: String,
    val blockPrefixAr: String?,
    val isBlockStart: Boolean,
)

fun flattenUiPageLines(page: UiPage?, hideRunningHeaders: Boolean): List<ReaderLineRow> {
    if (page == null) return emptyList()
    val rows = mutableListOf<ReaderLineRow>()
    for (block in page.uiBlocks) {
        if (hideRunningHeaders && isRunningHeaderBlock(block)) continue
        appendBlockLines(block, rows)
    }
    return rows
}

private fun isRunningHeaderBlock(block: UiBlock): Boolean =
    block.isRunningHeader || block.rawRole.uppercase(Locale.US) in RUNNING_HEADER_ROLES

private fun appendBlockLines(block: UiBlock, rows: MutableList<ReaderLineRow>) {
    val prefix = block.roleAr?.takeIf { it.isNotBlank() }
    var isFirstVisible = true
    for (rawLine in block.lines) {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) continue
        rows.add(ReaderLineRow(rows.size, trimmed, prefix, isFirstVisible))
        isFirstVisible = false
    }
}

@Composable
fun ReaderLineList(
    rows: List<ReaderLineRow>,
    focusedLineIndex: Int,
    announceBlockRoles: Boolean,
    onLineFocused: (Int) -> Unit,
    onCopyLine: (String) -> Unit,
    emptyMessage: String,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) {
        Text(text = emptyMessage, style = MaterialTheme.typography.bodyLarge, modifier = modifier.fillMaxWidth().padding(16.dp).focusable())
        return
    }
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier.fillMaxWidth()) {
        items(rows, key = { row -> row.flatIndex }) { row ->
            ReaderLineItem(row, row.flatIndex == focusedLineIndex, announceBlockRoles, onLineFocused, onCopyLine)
        }
    }
}

@Composable
private fun ReaderLineItem(
    row: ReaderLineRow,
    isSelected: Boolean,
    announceBlockRoles: Boolean,
    onLineFocused: (Int) -> Unit,
    onCopyLine: (String) -> Unit,
) {
    val spokenText = formatSpokenLine(row, announceBlockRoles)
    val surfaceColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
    Surface(
        color = surfaceColor,
        shape = MaterialTheme.shapes.small,
        modifier = buildLineSemanticsModifier(row, spokenText, onLineFocused, onCopyLine),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            if (row.isBlockStart && row.blockPrefixAr != null) {
                Text(text = row.blockPrefixAr, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Text(text = row.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

private fun formatSpokenLine(row: ReaderLineRow, announceBlockRoles: Boolean): String =
    if (announceBlockRoles && row.isBlockStart && row.blockPrefixAr != null) "${row.blockPrefixAr}: ${row.text}" else row.text

private fun buildLineSemanticsModifier(
    row: ReaderLineRow,
    spokenText: String,
    onLineFocused: (Int) -> Unit,
    onCopyLine: (String) -> Unit,
): Modifier = Modifier
    .fillMaxWidth()
    .defaultMinSize(minHeight = MIN_LINE_HEIGHT_DP.dp)
    .onFocusChanged { focusState -> if (focusState.isFocused) onLineFocused(row.flatIndex) }
    .focusable()
    .clickable(onClickLabel = ACTION_COPY_LINE_AR) { onLineFocused(row.flatIndex); onCopyLine(row.text) }
    .semantics(mergeDescendants = true) {
        contentDescription = spokenText
        customActions = listOf(CustomAccessibilityAction(ACTION_COPY_LINE_AR) { onCopyLine(row.text); true })
    }
