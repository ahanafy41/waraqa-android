package io.github.ahanafy41.waraqa.domain

import java.util.Locale
import kotlinx.serialization.Serializable

private const val MS_PER_SECOND = 1000.0
private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L
private const val MODE_BOOK = "book"

@Serializable
data class RunMetrics(
    val mode: String,
    val bookId: String? = null,
    val outcomeAr: String,
    val elapsedMs: Long,
    val recognizerFile: String,
    val threadsUsed: Int,
    val itemsProcessed: Int,
    val filesCount: Int = 0,
    val totalOutputBytes: Long = 0L,
    val recordedAtEpochMs: Long = 0L,
)

fun formatPerformanceReportAr(metrics: RunMetrics): String {
    val isBook = metrics.mode == MODE_BOOK
    val elapsedSec = metrics.elapsedMs.coerceAtLeast(0L) / MS_PER_SECOND
    val lines = mutableListOf(
        "نوع العملية: ${if (isBook) "تحويل كتاب" else "قراءة صور سريعة"}",
        "النتيجة: ${metrics.outcomeAr}",
        "الزمن الكلي: ${formatSecAr(elapsedSec)}",
        "النموذج: ${metrics.recognizerFile}",
        "خيوط المعالج: ${metrics.threadsUsed.coerceAtLeast(1)}",
    )
    appendItemStats(lines, isBook, metrics.itemsProcessed, elapsedSec)
    if (isBook && metrics.filesCount > 0) {
        lines.add("الملفات الناتجة: ${metrics.filesCount} (${formatBytesAr(metrics.totalOutputBytes)})")
    }
    return lines.joinToString("\n")
}

private fun appendItemStats(
    lines: MutableList<String>,
    isBook: Boolean,
    itemsProcessed: Int,
    elapsedSec: Double,
) {
    if (itemsProcessed <= 0) return
    val avgSec = elapsedSec / itemsProcessed
    if (isBook) {
        lines.add("الصفحات المعالجة: $itemsProcessed")
        lines.add("المتوسط لكل صفحة: ${formatSecAr(avgSec)}")
        return
    }
    lines.add("عدد الصور: $itemsProcessed")
    lines.add("المتوسط لكل صورة: ${formatSecAr(avgSec)}")
}

private fun formatSecAr(seconds: Double): String =
    String.format(Locale.US, "%.2f ثانية", seconds)

private fun formatBytesAr(sizeBytes: Long): String = when {
    sizeBytes >= BYTES_PER_MB -> String.format(Locale.US, "%.2f ميجابايت", sizeBytes.toDouble() / BYTES_PER_MB)
    sizeBytes >= BYTES_PER_KB -> String.format(Locale.US, "%.1f كيلوبايت", sizeBytes.toDouble() / BYTES_PER_KB)
    else -> "$sizeBytes بايت"
}
