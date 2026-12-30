package io.github.ahanafy41.waraqa.ui.reader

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahanafy41.waraqa.domain.*
import java.util.Locale

private const val MIN_LINE_HEIGHT_DP = 48
private const val ACTION_COPY_LINE_AR = "نسخ النص"
private const val ACTION_EDIT_LINE_AR = "تعديل النص"
private const val ACTION_READ_FROM_HERE_AR = "ابدأ القراءة الصوتية من هنا"
private val RUNNING_HEADER_ROLES = setOf("HEADER", "PAGE_NUMBER")
private val HEADING_ROLES = setOf("HEADING", "TITLE")

data class ReaderLineRow(
    val flatIndex: Int,
    val text: String,
    val blockPrefixAr: String?,
    val isBlockStart: Boolean,
    val isHeading: Boolean = false,
)

fun flattenUiPageLines(
    page: UiPage?, hideRunningHeaders: Boolean, readingMode: ReaderReadingMode = ReaderReadingMode.PARAGRAPH,
): List<ReaderLineRow> {
    if (page == null) return emptyList()
    val rows = mutableListOf<ReaderLineRow>()
    for (block in page.uiBlocks) {
        if (hideRunningHeaders && isRunningHeaderBlock(block)) continue
        if (readingMode == ReaderReadingMode.PARAGRAPH) appendParagraphBlock(block, rows) else appendBlockLines(block, rows)
    }
    return rows
}

private fun isRunningHeaderBlock(block: UiBlock): Boolean =
    block.isRunningHeader || block.rawRole.uppercase(Locale.US) in RUNNING_HEADER_ROLES

private fun isHeadingBlock(block: UiBlock): Boolean =
    block.rawRole.uppercase(Locale.US) in HEADING_ROLES

private fun appendParagraphBlock(block: UiBlock, rows: MutableList<ReaderLineRow>) {
    val joined = block.lines.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    if (joined.isEmpty()) return
    rows.add(ReaderLineRow(rows.size, joined, block.roleAr?.takeIf { it.isNotBlank() }, isBlockStart = true, isHeading = isHeadingBlock(block)))
}

private fun appendBlockLines(block: UiBlock, rows: MutableList<ReaderLineRow>) {
    val prefix = block.roleAr?.takeIf { it.isNotBlank() }
    val headingFlag = isHeadingBlock(block)
    var isFirstVisible = true
    for (rawLine in block.lines) {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) continue
        rows.add(ReaderLineRow(rows.size, trimmed, prefix, isFirstVisible, headingFlag))
        isFirstVisible = false
    }
}

@Composable
fun ReaderLineList(
    rows: List<ReaderLineRow>, focusedLineIndex: Int, announceBlockRoles: Boolean,
    onLineFocused: (Int) -> Unit, onCopyLine: (String) -> Unit, onEditLine: (ReaderLineRow) -> Unit = {},
    onReadFromLine: (Int) -> Unit = {},
    emptyMessage: String, fontScale: Float = 1.0f, lineSpacingMultiplier: Float = 1.35f,
    themeMode: ReaderThemeMode = ReaderThemeMode.SYSTEM, listState: LazyListState = rememberLazyListState(), modifier: Modifier = Modifier,
) {
    if (rows.isEmpty()) {
        Text(text = emptyMessage, style = MaterialTheme.typography.bodyLarge, modifier = modifier.fillMaxWidth().padding(16.dp).focusable())
        return
    }
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier.fillMaxWidth()) {
        items(rows, key = { row -> row.flatIndex }) { row ->
            ReaderLineItem(row, row.flatIndex == focusedLineIndex, announceBlockRoles, fontScale, lineSpacingMultiplier, themeMode, onLineFocused, onCopyLine, onEditLine, onReadFromLine)
        }
    }
}

@Composable
private fun ReaderLineItem(
    row: ReaderLineRow, isSelected: Boolean, announceBlockRoles: Boolean, fontScale: Float, lineSpacingMultiplier: Float,
    themeMode: ReaderThemeMode, onLineFocused: (Int) -> Unit, onCopyLine: (String) -> Unit, onEditLine: (ReaderLineRow) -> Unit, onReadFromLine: (Int) -> Unit,
) {
    val spokenText = if (announceBlockRoles && row.isBlockStart && row.blockPrefixAr != null) "${row.blockPrefixAr}: ${row.text}" else row.text
    val (bg, fg) = resolveReaderColors(themeMode, isSelected)
    val baseSize = MaterialTheme.typography.bodyLarge.fontSize.value * fontScale
    Surface(color = bg, shape = MaterialTheme.shapes.small, modifier = buildLineSemanticsModifier(row, spokenText, onLineFocused, onCopyLine, onEditLine, onReadFromLine)) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            if (row.isBlockStart && row.blockPrefixAr != null) {
                Text(text = row.blockPrefixAr, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Text(text = row.text, fontSize = baseSize.sp, lineHeight = (baseSize * lineSpacingMultiplier).sp, color = fg)
        }
    }
}

@Composable
private fun resolveReaderColors(themeMode: ReaderThemeMode, isSelected: Boolean): Pair<Color, Color> = when (themeMode) {
    ReaderThemeMode.DARK -> (if (isSelected) Color(0xFF2B3A4A) else Color(0xFF121212)) to Color(0xFFEEEEEE)
    ReaderThemeMode.SEPIA -> (if (isSelected) Color(0xFFE6D7B9) else Color(0xFFF4ECD8)) to Color(0xFF3B2F23)
    ReaderThemeMode.HIGH_CONTRAST -> (if (isSelected) Color(0xFF003B5C) else Color.Black) to Color.Yellow
    ReaderThemeMode.SYSTEM -> (if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) to MaterialTheme.colorScheme.onSurface
}

private fun buildLineSemanticsModifier(
    row: ReaderLineRow, spokenText: String, onLineFocused: (Int) -> Unit, onCopyLine: (String) -> Unit,
    onEditLine: (ReaderLineRow) -> Unit, onReadFromLine: (Int) -> Unit,
): Modifier = Modifier
    .fillMaxWidth()
    .defaultMinSize(minHeight = MIN_LINE_HEIGHT_DP.dp)
    .onFocusChanged { focusState -> if (focusState.isFocused) onLineFocused(row.flatIndex) }
    .focusable()
    .clearAndSetSemantics {
        if (row.isHeading) heading()
        contentDescription = spokenText
        customActions = listOf(
            CustomAccessibilityAction(ACTION_READ_FROM_HERE_AR) { onReadFromLine(row.flatIndex); true },
            CustomAccessibilityAction(ACTION_COPY_LINE_AR) { onCopyLine(row.text); true },
            CustomAccessibilityAction(ACTION_EDIT_LINE_AR) { onEditLine(row); true },
        )
    }
