package io.github.ahanafy41.waraqa.domain

import kotlinx.serialization.Serializable

@Serializable
enum class ReaderReadingMode {
    PARAGRAPH,
    LINE,
}

@Serializable
enum class ReaderThemeMode {
    SYSTEM,
    DARK,
    SEPIA,
    HIGH_CONTRAST,
}

@Serializable
data class BookBookmark(
    val pageNumber: Int,
    val lineIndex: Int = 0,
    val label: String = "",
    val createdAtEpochMs: Long = 0L,
)
