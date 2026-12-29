package io.github.ahanafy41.waraqa.ui.reader

import io.github.ahanafy41.waraqa.domain.ReaderReadingMode
import io.github.ahanafy41.waraqa.domain.UiBlock
import io.github.ahanafy41.waraqa.domain.UiPage
import java.util.Locale

private val RUNNING_HEADER_ROLES = setOf("HEADER", "PAGE_NUMBER")

fun replaceLineTextInUiPage(
    page: UiPage, flatIndex: Int, newText: String, hideRunningHeaders: Boolean, readingMode: ReaderReadingMode,
): UiPage {
    val trimmed = newText.trim()
    if (trimmed.isEmpty()) return page
    var cursor = 0
    val updatedBlocks = page.uiBlocks.map { block ->
        val skip = hideRunningHeaders && (block.isRunningHeader || block.rawRole.uppercase(Locale.US) in RUNNING_HEADER_ROLES)
        if (skip) return@map block
        val (nextCursor, updated) = replaceInBlock(block, cursor, flatIndex, trimmed, readingMode)
        cursor = nextCursor
        updated
    }
    return page.copy(uiBlocks = updatedBlocks)
}

private fun replaceInBlock(
    block: UiBlock, startCursor: Int, targetIndex: Int, replacement: String, readingMode: ReaderReadingMode,
): Pair<Int, UiBlock> {
    if (readingMode == ReaderReadingMode.PARAGRAPH) {
        if (block.lines.none { it.trim().isNotEmpty() }) return startCursor to block
        return (startCursor + 1) to if (startCursor == targetIndex) block.copy(lines = listOf(replacement)) else block
    }
    var cursor = startCursor
    val newLines = block.lines.map { raw ->
        if (raw.trim().isEmpty()) return@map raw
        val match = cursor == targetIndex
        cursor++
        if (match) replacement else raw
    }
    return cursor to block.copy(lines = newLines)
}
