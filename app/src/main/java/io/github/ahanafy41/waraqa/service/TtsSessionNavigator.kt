package io.github.ahanafy41.waraqa.service

import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.domain.TtsSleepTimerMode
import io.github.ahanafy41.waraqa.storage.BookStore
import io.github.ahanafy41.waraqa.storage.SettingsStore
import io.github.ahanafy41.waraqa.ui.reader.ReaderLineRow
import io.github.ahanafy41.waraqa.ui.reader.TtsRuntimeConfig
import io.github.ahanafy41.waraqa.ui.reader.TtsTextSanitizer
import io.github.ahanafy41.waraqa.ui.reader.flattenUiPageLines

internal data class LoadedPageSpeech(
    val pageNumber: Int,
    val rows: List<ReaderLineRow>,
)

internal object TtsSessionNavigator {
    suspend fun loadConfigPair(settingsStore: SettingsStore): Pair<OcrConfig, TtsRuntimeConfig> {
        val cfg = settingsStore.load()
        val runtime = TtsRuntimeConfig(
            enginePackage = cfg.ttsEnginePackage,
            voiceName = cfg.ttsVoiceName,
            speechRate = cfg.ttsSpeechRate,
            pitch = cfg.ttsPitch,
        )
        return cfg to runtime
    }

    fun loadPageRows(bookStore: BookStore, bookId: String, pageNumber: Int, config: OcrConfig): List<ReaderLineRow> {
        val page = bookStore.loadUiPage(bookId, pageNumber) ?: return emptyList()
        return flattenUiPageLines(page, config.hideRunningHeaders, config.readerReadingMode)
    }

    fun findNextNonEmptyPage(
        bookStore: BookStore,
        bookId: String,
        currentPage: Int,
        totalPages: Int,
        config: OcrConfig,
    ): LoadedPageSpeech? {
        for (candidate in (currentPage + 1)..totalPages) {
            val rows = loadPageRows(bookStore, bookId, candidate, config)
            if (TtsTextSanitizer.chunkRowsForTts(rows, 0).isNotEmpty()) {
                return LoadedPageSpeech(candidate, rows)
            }
        }
        return null
    }

    fun sleepDelayMs(mode: TtsSleepTimerMode): Long? = when (mode) {
        TtsSleepTimerMode.MIN_15 -> 15L * 60_000L
        TtsSleepTimerMode.MIN_30 -> 30L * 60_000L
        TtsSleepTimerMode.MIN_60 -> 60L * 60_000L
        TtsSleepTimerMode.OFF, TtsSleepTimerMode.END_OF_PAGE -> null
    }
}
