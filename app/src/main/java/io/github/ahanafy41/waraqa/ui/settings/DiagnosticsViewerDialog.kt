package io.github.ahanafy41.waraqa.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.formatPerformanceReportAr
import io.github.ahanafy41.waraqa.service.OcrTimingLogger
import io.github.ahanafy41.waraqa.storage.RunMetricsStore
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_TIMING_TAIL_LINES = 30
private const val EMPTY_METRICS_AR = "لا يوجد تقرير أداء مسجل لآخر عملية بعد."
private const val EMPTY_LOG_AR = "سجل التوقيت والتشخيص فارغ حالياً."

@Composable
fun DiagnosticsViewerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var reportText by remember { mutableStateOf("جارٍ تحميل السجل...") }
    var logTailText by remember { mutableStateOf("") }
    var copyNotice by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { loadDiagnosticsBundle(context) }
        reportText = loaded.first
        logTailText = loaded.second
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "تقرير الأداء وسجل التشغيل") },
        text = { DiagnosticsDialogBody(reportText, logTailText, copyNotice) },
        confirmButton = {
            AccessibleButton(
                label = "نسخ التقرير والسجل",
                onClick = { copyNotice = copyDiagnosticsToClipboard(context, "$reportText\n\n$logTailText") },
            )
        },
        dismissButton = { AccessibleButton(label = "إغلاق", onClick = onDismiss) },
    )
}

@Composable
private fun DiagnosticsDialogBody(reportText: String, logTailText: String, copyNotice: String) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
    ) {
        ThrottledStatusBanner(message = copyNotice)
        Text(text = "ملخص آخر عملية", style = MaterialTheme.typography.titleMedium)
        Text(text = reportText, style = MaterialTheme.typography.bodyMedium)
        Text(text = "آخر قياسات الصفحات", style = MaterialTheme.typography.titleMedium)
        Text(text = logTailText.ifBlank { EMPTY_LOG_AR }, style = MaterialTheme.typography.bodySmall)
    }
}

private fun loadDiagnosticsBundle(context: Context): Pair<String, String> {
    val metrics = RunMetricsStore(context.filesDir).load()
    val report = if (metrics != null) formatPerformanceReportAr(metrics) else EMPTY_METRICS_AR
    val tailLines = OcrTimingLogger(context.filesDir).readTailLines(MAX_TIMING_TAIL_LINES)
    return report to tailLines.joinToString("\n")
}

private fun copyDiagnosticsToClipboard(context: Context, text: String): String {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return "تعذّر الوصول إلى الحافظة."
    clipboard.setPrimaryClip(ClipData.newPlainText("waraqa_diagnostics", text))
    return "تم نسخ التقرير وسجل التشغيل بنجاح."
}
