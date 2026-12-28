package io.github.ahanafy41.waraqa.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunMetricsTest {
    @Test
    fun formatBookReportIncludesElapsedAverageAndOutputSize() {
        val metrics = RunMetrics(
            mode = "book",
            bookId = "b1",
            outcomeAr = "اكتمل بنجاح",
            elapsedMs = 12_500L,
            recognizerFile = "v1-int8.onnx",
            threadsUsed = 4,
            itemsProcessed = 5,
            filesCount = 3,
            totalOutputBytes = 2_097_152L,
        )
        val report = formatPerformanceReportAr(metrics)
        assertTrue(report.contains("تحويل كتاب"))
        assertTrue(report.contains("12.50 ثانية"))
        assertTrue(report.contains("الصفحات المعالجة: 5"))
        assertTrue(report.contains("2.50 ثانية"))
        assertTrue(report.contains("3 (2.00 ميجابايت)"))
    }

    @Test
    fun formatQuickReportHandlesZeroItemsWithoutDivideByZero() {
        val metrics = RunMetrics(
            mode = "quick",
            outcomeAr = "لم يتم العثور على نص",
            elapsedMs = 800L,
            recognizerFile = "v1.onnx",
            threadsUsed = 2,
            itemsProcessed = 0,
        )
        val report = formatPerformanceReportAr(metrics)
        assertTrue(report.contains("قراءة صور سريعة"))
        assertTrue(report.contains("0.80 ثانية"))
        assertFalse(report.contains("المتوسط"))
    }
}
