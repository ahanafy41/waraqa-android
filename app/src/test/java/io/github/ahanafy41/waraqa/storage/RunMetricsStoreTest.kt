package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.RunMetrics
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RunMetricsStoreTest {
    @Test
    fun saveAndLoadRoundTripPersistsMetrics() {
        val tempRoot = createTempDirectory("waraqa_metrics_test").toFile()
        try {
            val store = RunMetricsStore(tempRoot)
            val expected = RunMetrics(
                mode = "book",
                bookId = "book-42",
                outcomeAr = "اكتمل بنجاح",
                elapsedMs = 4_200L,
                recognizerFile = "v1.onnx",
                threadsUsed = 4,
                itemsProcessed = 2,
            )
            store.save(expected)
            assertEquals(expected, store.load())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun loadReturnsNullWhenMissingOrCorrupt() {
        val tempRoot = createTempDirectory("waraqa_metrics_corrupt").toFile()
        try {
            val store = RunMetricsStore(tempRoot)
            assertNull(store.load())
            val diagDir = File(File(tempRoot, "exports"), "diagnostics").apply { mkdirs() }
            File(diagDir, "last-run-metrics.json").writeText("{bad json", Charsets.UTF_8)
            assertNull(store.load())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
