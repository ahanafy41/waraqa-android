package io.github.ahanafy41.waraqa.service

import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.BookSourceType
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRenderPrefetcherTest {
    private val sampleMeta = BookMeta(
        bookId = "b1",
        title = "كتاب اختبار",
        sourceType = BookSourceType.PDF,
        totalPages = 3,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
    )

    @Test
    fun prefetchHitAvoidsDuplicateRender() = runBlocking {
        val dir = createTempDirectory("prefetch_hit").toFile()
        try {
            val renderCalls = AtomicInteger(0)
            val renderer = object : PageImageRenderer {
                override fun renderPage(bookMeta: BookMeta, pageNumber: Int): File {
                    renderCalls.incrementAndGet()
                    return File(dir, "p$pageNumber.jpg").apply { writeText("img$pageNumber") }
                }
            }
            val prefetcher = PageRenderPrefetcher(renderer, enabled = true)
            prefetcher.prefetchIfIdle(sampleMeta, 2)
            val result = prefetcher.takeOrRender(sampleMeta, 2)
            assertEquals("p2.jpg", result.file.name)
            assertEquals(1, renderCalls.get())
            prefetcher.closeAndCleanup()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun priorityJumpDeletesUnusedPrefetchedFile() = runBlocking {
        val dir = createTempDirectory("prefetch_jump").toFile()
        try {
            val renderer = object : PageImageRenderer {
                override fun renderPage(bookMeta: BookMeta, pageNumber: Int): File =
                    File(dir, "p$pageNumber.jpg").apply { writeText("img$pageNumber") }
            }
            val prefetcher = PageRenderPrefetcher(renderer, enabled = true)
            prefetcher.prefetchIfIdle(sampleMeta, 2)
            val jumped = prefetcher.takeOrRender(sampleMeta, 3)
            assertEquals("p3.jpg", jumped.file.name)
            assertTrue(jumped.file.exists())
            prefetcher.closeAndCleanup()
            assertFalse(File(dir, "p2.jpg").exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
