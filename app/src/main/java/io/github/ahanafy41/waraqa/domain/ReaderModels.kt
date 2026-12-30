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

@Serializable
enum class TtsSleepTimerMode {
    OFF,
    MIN_15,
    MIN_30,
    MIN_60,
    END_OF_PAGE,
}

data class TtsEngineInfo(
    val packageName: String,
    val label: String,
)

data class TtsVoiceInfo(
    val name: String,
    val localeTag: String,
    val displayLabel: String,
    val isNetwork: Boolean,
)

data class TtsPlaybackState(
    val bookId: String? = null,
    val bookTitle: String = "",
    val pageNumber: Int = 1,
    val totalPages: Int = 1,
    val rowIndex: Int = 0,
    val isPlaying: Boolean = false,
    val sleepMode: TtsSleepTimerMode = TtsSleepTimerMode.OFF,
    val errorMessage: String? = null,
)
