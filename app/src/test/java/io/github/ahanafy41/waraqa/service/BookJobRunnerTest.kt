package io.github.ahanafy41.waraqa.service

import io.github.ahanafy41.waraqa.bridge.MemoryGuard
import io.github.ahanafy41.waraqa.bridge.MemorySnapshot
import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.BookSourceType
import io.github.ahanafy41.waraqa.domain.BookStatus
import io.github.ahanafy41.waraqa.domain.ExportFileResult
import io.github.ahanafy41.waraqa.domain.ExportFormat
import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import io.github.ahanafy41.waraqa.domain.OcrConfig
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookJobRunnerTest {
    @get:Rule
    val sandboxFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun resumeSkipsAlreadyCompletedPages() = runTest {
        val repo = InMemoryBookRepository(sampleMeta(totalPages = 4), preCompleted = setOf(1, 2))
        val renderer = TrackingPageRenderer(sandboxFolder.root)
        val analyzed = mutableListOf<Int>()
        val runner = BookJobRunner(repo, renderer, okAnalyzer(analyzed))
        val request = BookRunRequest(BOOK_ID, OcrConfig(), ENGINE_JSON)
        val result = runner.runBook(request, isCancelled = { false }, onProgress = {})
        assertEquals(BookStatus.COMPLETED, result.status)
        assertEquals(listOf(3, 4), analyzed)
        assertEquals(setOf(1, 2, 3, 4), repo.loadCompletedPageNumbers(BOOK_ID))
        assertTrue(renderer.createdFiles.none { it.exists() })
    }

    @Test
    fun midBookCancellationPreservesPagesAndDeletesStagedFiles() = runTest {
        val repo = InMemoryBookRepository(sampleMeta(totalPages = 4))
        val renderer = TrackingPageRenderer(sandboxFolder.root)
        val cancelled = AtomicBoolean(false)
        val analyzer = PageAnalyzer { _, pageNumber, _ ->
            if (pageNumber == 2) {
                cancelled.set(true)
            }
            """{"ok":true,"pageNumber":$pageNumber}"""
        }
        val runner = BookJobRunner(repo, renderer, analyzer)
        val request = BookRunRequest(BOOK_ID, OcrConfig(), ENGINE_JSON)
        val result = runner.runBook(request, isCancelled = { cancelled.get() }, onProgress = {})
        assertEquals(BookStatus.PAUSED, result.status)
        assertEquals(setOf(1, 2), repo.loadCompletedPageNumbers(BOOK_ID))
        assertEquals(2, repo.loadMeta(BOOK_ID)?.completedPages)
        assertEquals(BookStatus.PAUSED, repo.loadMeta(BOOK_ID)?.status)
        assertTrue(renderer.createdFiles.none { it.exists() })
    }

    @Test
    fun coroutineCancellationPersistsPausedStatusAndRethrows() = runTest {
        val repo = InMemoryBookRepository(sampleMeta(totalPages = 4))
        val renderer = TrackingPageRenderer(sandboxFolder.root)
        val analyzer = PageAnalyzer { _, pageNumber, _ ->
            if (pageNumber == 2) {
                throw CancellationException("task removed")
            }
            """{"ok":true,"pageNumber":$pageNumber}"""
        }
        val runner = BookJobRunner(repo, renderer, analyzer)
        val request = BookRunRequest(BOOK_ID, OcrConfig(), ENGINE_JSON)
        try {
            runner.runBook(request, isCancelled = { false }, onProgress = {})
            fail("Expected CancellationException to be rethrown")
        } catch (_: CancellationException) {
            assertEquals(BookStatus.PAUSED, repo.loadMeta(BOOK_ID)?.status)
            assertEquals(1, repo.loadMeta(BOOK_ID)?.completedPages)
            assertTrue(renderer.createdFiles.none { it.exists() })
        }
    }

    @Test
    fun errorEnvelopeMarksErrorAndDeletesStagedFile() = runTest {
        val repo = InMemoryBookRepository(sampleMeta(totalPages = 2))
        val renderer = TrackingPageRenderer(sandboxFolder.root)
        val failingAnalyzer = PageAnalyzer { _, _, _ -> """{"ok":false,"errorCode":"CORRUPT_IMAGE","message":"bad"}""" }
        val runner = BookJobRunner(repo, renderer, failingAnalyzer)
        val request = BookRunRequest(BOOK_ID, OcrConfig(), ENGINE_JSON)
        val result = runner.runBook(request, isCancelled = { false }, onProgress = {})
        assertEquals(BookStatus.ERROR, result.status)
        assertEquals(BookStatus.ERROR, repo.loadMeta(BOOK_ID)?.status)
        assertTrue(result.messageAr.isNotBlank())
        assertTrue(renderer.createdFiles.none { it.exists() })
    }

    @Test
    fun autoExportRunsAfterAllPagesComplete() = runTest {
        val repo = InMemoryBookRepository(sampleMeta(totalPages = 2))
        val renderer = TrackingPageRenderer(sandboxFolder.root)
        var exportedFormats: List<ExportFormat> = emptyList()
        val exporter = object : BookExporter {
            override suspend fun exportBook(
                bookMeta: BookMeta,
                formats: List<ExportFormat>,
                config: OcrConfig,
            ): Result<List<ExportFileResult>> {
                exportedFormats = formats
                return Result.success(listOf(ExportFileResult("txt", "/tmp/book.txt", 12L)))
            }
        }
        val runner = BookJobRunner(repo, renderer, okAnalyzer(mutableListOf()), bookExporter = exporter)
        val formats = listOf(ExportFormat.DOCX, ExportFormat.TXT)
        val request = BookRunRequest(BOOK_ID, OcrConfig(), ENGINE_JSON, autoExportFormats = formats)
        val result = runner.runBook(request, isCancelled = { false }, onProgress = {})
        assertEquals(BookStatus.COMPLETED, result.status)
        assertEquals(formats, exportedFormats)
    }

    @Test
    fun lowRamMemoryGuardEvictsLayoutAfterEachPage() = runTest {
        val repo = InMemoryBookRepository(sampleMeta(totalPages = 2))
        val renderer = TrackingPageRenderer(sandboxFolder.root)
        val snapshot = MemorySnapshot(
            3_000_000_000L,
            150_000_000L,
            isLowMemory = false,
            isLowRamDevice = true,
            safeBudgetBytes = 536_870_912L,
        )
        val lowRamGuard = MemoryGuard(snapshotProvider = { snapshot }, rssBytesProvider = { 0L })
        var evictionCount = 0
        val runner = BookJobRunner(
            repo,
            renderer,
            okAnalyzer(mutableListOf()),
            onAfterPage = { policy ->
                if (lowRamGuard.shouldEvictLayoutAfterPage(policy)) {
                    evictionCount++
                }
            },
        )
        val request = BookRunRequest(BOOK_ID, OcrConfig(memoryPolicy = MemoryPolicy.AUTO), ENGINE_JSON)
        val result = runner.runBook(request, isCancelled = { false }, onProgress = {})
        assertEquals(BookStatus.COMPLETED, result.status)
        assertEquals(2, evictionCount)
        assertFalse(lowRamGuard.shouldEvictLayoutAfterPage(MemoryPolicy.KEEP_RESIDENT))
    }

    @Test
    fun priorityPageSeekJumpsImmediatelyContinuesForwardAndPreservesReadingPosition() = runTest {
        val repo = InMemoryBookRepository(sampleMeta(totalPages = 6))
        val renderer = TrackingPageRenderer(sandboxFolder.root)
        val analyzed = mutableListOf<Int>()
        var requestedPriority: Int? = null
        val analyzer = PageAnalyzer { _, pageNumber, _ ->
            analyzed.add(pageNumber)
            if (pageNumber == 1) {
                requestedPriority = 4
                repo.saveMeta(repo.loadMeta(BOOK_ID)!!.copy(lastReadPage = 4, lastReadLineIndex = 9))
            }
            """{"ok":true,"pageNumber":$pageNumber}"""
        }
        val runner = BookJobRunner(repo, renderer, analyzer, priorityPageProvider = { requestedPriority })
        val request = BookRunRequest(BOOK_ID, OcrConfig(), ENGINE_JSON)
        val result = runner.runBook(request, isCancelled = { false }, onProgress = {})
        assertEquals(BookStatus.COMPLETED, result.status)
        assertEquals(listOf(1, 4, 5, 6, 2, 3), analyzed)
        assertEquals(4, repo.loadMeta(BOOK_ID)?.lastReadPage)
        assertEquals(9, repo.loadMeta(BOOK_ID)?.lastReadLineIndex)
    }

    private fun sampleMeta(totalPages: Int): BookMeta = BookMeta(
        bookId = BOOK_ID,
        title = "كتاب تجريبي",
        sourceType = BookSourceType.PDF,
        totalPages = totalPages,
        createdAtEpochMs = 100L,
        updatedAtEpochMs = 100L,
    )

    private fun okAnalyzer(recorded: MutableList<Int>): PageAnalyzer = PageAnalyzer { _, pageNumber, _ ->
        recorded.add(pageNumber)
        """{"ok":true,"pageNumber":$pageNumber}"""
    }

    private class TrackingPageRenderer(private val rootDir: File) : PageImageRenderer {
        val createdFiles: MutableList<File> = mutableListOf()
        override fun renderPage(bookMeta: BookMeta, pageNumber: Int): File =
            File(rootDir, "staged_${bookMeta.bookId}_$pageNumber.png")
                .apply { writeText("img") }
                .also(createdFiles::add)
    }

    private class InMemoryBookRepository(initial: BookMeta, preCompleted: Set<Int> = emptySet()) : BookRepository {
        private var storedMeta: BookMeta = initial
        private val storedPages: MutableMap<Int, String> =
            preCompleted.associateWith { """{"ok":true,"pageNumber":$it}""" }.toMutableMap()

        override fun loadMeta(bookId: String): BookMeta? = storedMeta.takeIf { it.bookId == bookId }

        override fun saveMeta(meta: BookMeta) {
            storedMeta = meta
        }

        override fun loadCompletedPageNumbers(bookId: String): Set<Int> = storedPages.keys.toSortedSet()

        override fun savePageJson(bookId: String, pageNumber: Int, rawPageJson: String) {
            storedPages[pageNumber] = rawPageJson
        }
    }

    companion object {
        private const val BOOK_ID: String = "book_test_1"
        private const val ENGINE_JSON: String = """{"modelsDir":"/models"}"""
    }
}
