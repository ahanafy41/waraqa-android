package io.github.ahanafy41.waraqa.bridge

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import java.io.File

data class MemorySnapshot(
    val totalMemBytes: Long,
    val availMemBytes: Long,
    val isLowMemory: Boolean,
    val isLowRamDevice: Boolean,
    val safeBudgetBytes: Long,
)

class MemoryGuard internal constructor(
    private val snapshotProvider: () -> MemorySnapshot,
    private val rssBytesProvider: () -> Long,
) {
    constructor(context: Context) : this(
        snapshotProvider = { queryAndroidMemory(context.applicationContext) },
        rssBytesProvider = { readProcVmRssBytes() },
    )

    @Volatile
    private var trimPressureActive: Boolean = false

    fun isLowRamTier(): Boolean {
        val snapshot = snapshotProvider()
        return snapshot.isLowRamDevice || snapshot.totalMemBytes < LOW_RAM_THRESHOLD_BYTES
    }

    fun onTrimMemory(level: Int) {
        val runningPressure = level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW..ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        if (runningPressure || level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            trimPressureActive = true
        }
    }

    fun resetTrimPressure() {
        trimPressureActive = false
    }

    fun shouldEvictLayoutAfterPage(policy: MemoryPolicy): Boolean {
        if (policy == MemoryPolicy.ALWAYS_EVICT) {
            return true
        }
        if (policy == MemoryPolicy.KEEP_RESIDENT) {
            return false
        }
        val snapshot = snapshotProvider()
        if (snapshot.availMemBytes >= RECOVERY_AVAIL_BYTES) {
            trimPressureActive = false
        }
        if (snapshot.isLowMemory || trimPressureActive) {
            return true
        }
        if (snapshot.availMemBytes in 1L until CRITICAL_AVAIL_BYTES) {
            return true
        }
        return isRssAboveBudget(rssBytesProvider(), snapshot.safeBudgetBytes)
    }

    companion object {
        const val LOW_RAM_THRESHOLD_BYTES: Long = 5_000_000_000L
        const val CRITICAL_AVAIL_BYTES: Long = 280L * 1024L * 1024L
        const val RECOVERY_AVAIL_BYTES: Long = 450L * 1024L * 1024L
        private const val RSS_EVICT_PERCENT: Long = 80L
        private const val PERCENT_SCALE: Long = 100L
        private const val BYTES_PER_KIB: Long = 1024L
        private const val MIN_BUDGET_BYTES: Long = 1_200L * 1024L * 1024L
        private const val MAX_BUDGET_BYTES: Long = 2_048L * 1024L * 1024L
        private const val BUDGET_DIVISOR: Long = 3L
        private const val PROC_STATUS_PATH: String = "/proc/self/status"
        private val VM_RSS_REGEX = Regex("""^VmRSS:\s+(\d+)\s+kB\s*$""", RegexOption.MULTILINE)

        fun parseVmRssBytes(procStatusText: String): Long {
            val match = VM_RSS_REGEX.find(procStatusText) ?: return 0L
            val kiloBytes = match.groupValues[1].toLongOrNull() ?: return 0L
            return kiloBytes * BYTES_PER_KIB
        }

        private fun isRssAboveBudget(rssBytes: Long, safeBudgetBytes: Long): Boolean {
            if (safeBudgetBytes <= 0L || rssBytes <= 0L) {
                return false
            }
            return rssBytes * PERCENT_SCALE > safeBudgetBytes * RSS_EVICT_PERCENT
        }

        private fun readProcVmRssBytes(): Long {
            return runCatching {
                parseVmRssBytes(File(PROC_STATUS_PATH).readText())
            }.getOrDefault(0L)
        }

        private fun queryAndroidMemory(appContext: Context): MemorySnapshot {
            val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (manager == null) {
                return MemorySnapshot(0L, 0L, isLowMemory = true, isLowRamDevice = true, safeBudgetBytes = MIN_BUDGET_BYTES)
            }
            val memInfo = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(memInfo)
            val safeBudget = (memInfo.totalMem / BUDGET_DIVISOR).coerceIn(MIN_BUDGET_BYTES, MAX_BUDGET_BYTES)
            return MemorySnapshot(
                totalMemBytes = memInfo.totalMem,
                availMemBytes = memInfo.availMem,
                isLowMemory = memInfo.lowMemory,
                isLowRamDevice = manager.isLowRamDevice,
                safeBudgetBytes = safeBudget,
            )
        }
    }
}
