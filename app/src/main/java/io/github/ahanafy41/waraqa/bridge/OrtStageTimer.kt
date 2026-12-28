package io.github.ahanafy41.waraqa.bridge

import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class OrtStageTimer {
    private val lock = ReentrantLock()
    private val modelMs = LinkedHashMap<String, Long>()
    private val modelRuns = LinkedHashMap<String, Int>()
    private var activeProviderLabel: String = LABEL_CPU
    private var totalOrtMs: Long = 0L

    fun beginPage() = lock.withLock {
        modelMs.clear()
        modelRuns.clear()
        totalOrtMs = 0L
    }

    fun setActiveProvider(label: String) = lock.withLock {
        activeProviderLabel = label.ifBlank { LABEL_CPU }
    }

    fun activeProvider(): String = lock.withLock { activeProviderLabel }

    fun recordRun(modelPath: String, durationMs: Long) = lock.withLock {
        val safeMs = durationMs.coerceAtLeast(0L)
        val key = extractModelStageKey(modelPath)
        modelMs[key] = (modelMs[key] ?: 0L) + safeMs
        modelRuns[key] = (modelRuns[key] ?: 0) + 1
        totalOrtMs += safeMs
    }

    fun snapshotAndReset(analyzeMs: Long): String = lock.withLock {
        val ortTotal = totalOrtMs
        val pyOverhead = (analyzeMs - ortTotal).coerceAtLeast(0L)
        val breakdown = modelMs.entries.joinToString(",") { (key, ms) ->
            "${key}:${ms}ms/${modelRuns[key] ?: 0}x"
        }
        val ep = activeProviderLabel
        modelMs.clear()
        modelRuns.clear()
        totalOrtMs = 0L
        if (breakdown.isEmpty()) "ep=$ep ort_ms=$ortTotal py_ms=$pyOverhead"
        else "ep=$ep ort_ms=$ortTotal py_ms=$pyOverhead [$breakdown]"
    }

    companion object {
        const val LABEL_CPU = "CPU"
        const val LABEL_NNAPI = "NNAPI"
        const val LABEL_XNNPACK = "XNNPACK"
        const val LABEL_CPU_FALLBACK = "CPU_FB"

        fun extractModelStageKey(modelPath: String): String {
            val fileName = File(modelPath).name.lowercase()
            if (fileName.isBlank()) return "unknown"
            return fileName.removeSuffix(".onnx").replace(Regex("[^a-z0-9_-]"), "_")
        }
    }
}
