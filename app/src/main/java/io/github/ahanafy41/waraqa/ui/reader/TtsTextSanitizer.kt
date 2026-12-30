package io.github.ahanafy41.waraqa.ui.reader

data class TtsSpeechChunk(
    val rowFlatIndex: Int,
    val chunkIndex: Int,
    val text: String,
)

object TtsTextSanitizer {
    private val DECORATIVE_DIVIDER = Regex("[-_*=]{3,}")
    private val RAW_MARKDOWN = Regex("[#*`]+")
    private val MULTI_WHITESPACE = Regex("[ \\t\\r\\n]+")
    private val SENTENCE_ENDS = charArrayOf('.', '؟', '!', '؛', '\n')
    private val CLAUSE_ENDS = charArrayOf('،', ',', ' ')

    fun sanitizeForSpeech(raw: String): String {
        val noDividers = DECORATIVE_DIVIDER.replace(raw, " ")
        val noMarkdown = RAW_MARKDOWN.replace(noDividers, " ")
        return MULTI_WHITESPACE.replace(noMarkdown, " ").trim()
    }

    fun chunkRowsForTts(
        rows: List<ReaderLineRow>,
        startRowIndex: Int = 0,
        maxChunkChars: Int = DEFAULT_MAX_CHUNK_CHARS,
    ): List<TtsSpeechChunk> {
        if (rows.isEmpty()) return emptyList()
        val limit = maxChunkChars.coerceAtLeast(MIN_CHUNK_CHARS)
        val safeStart = startRowIndex.coerceIn(0, rows.lastIndex)
        val result = mutableListOf<TtsSpeechChunk>()
        for (index in safeStart until rows.size) {
            val row = rows[index]
            val cleaned = sanitizeForSpeech(row.text)
            if (cleaned.isEmpty()) continue
            val pieces = splitIntoChunks(cleaned, limit)
            pieces.forEachIndexed { chunkIdx, piece ->
                result.add(TtsSpeechChunk(row.flatIndex, chunkIdx, piece))
            }
        }
        return result
    }

    private fun splitIntoChunks(text: String, maxChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val chunks = mutableListOf<String>()
        var cursor = 0
        while (cursor < text.length) {
            val remaining = text.length - cursor
            if (remaining <= maxChars) {
                val tail = text.substring(cursor).trim()
                if (tail.isNotEmpty()) chunks.add(tail)
                break
            }
            val splitAt = findBestSplitPoint(text, cursor, cursor + maxChars)
            val piece = text.substring(cursor, splitAt).trim()
            if (piece.isNotEmpty()) chunks.add(piece)
            cursor = skipLeadingSpaces(text, splitAt)
        }
        return chunks
    }

    private fun findBestSplitPoint(text: String, start: Int, endExclusive: Int): Int {
        val minBoundary = start + ((endExclusive - start) / 3)
        val sentenceIdx = lastIndexOfAny(text, SENTENCE_ENDS, endExclusive - 1, minBoundary)
        if (sentenceIdx >= minBoundary) return sentenceIdx + 1
        val clauseIdx = lastIndexOfAny(text, CLAUSE_ENDS, endExclusive - 1, minBoundary)
        if (clauseIdx >= minBoundary) return clauseIdx + 1
        val anySpace = text.lastIndexOf(' ', endExclusive - 1)
        if (anySpace > start) return anySpace + 1
        return endExclusive
    }

    private fun lastIndexOfAny(text: String, targets: CharArray, fromIndex: Int, minIndex: Int): Int {
        for (pos in fromIndex downTo minIndex) {
            if (text[pos] in targets) return pos
        }
        return -1
    }

    private fun skipLeadingSpaces(text: String, index: Int): Int {
        var pos = index
        while (pos < text.length && text[pos] == ' ') pos++
        return pos
    }

    const val DEFAULT_MAX_CHUNK_CHARS = 600
    private const val MIN_CHUNK_CHARS = 40
}
