package io.github.ahanafy41.waraqa.ui.reader

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.ahanafy41.waraqa.domain.ExportFileResult
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import java.io.File
import java.util.Locale

private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L
private const val EXPORTS_DIR = "exports"

fun openExportedFile(context: Context, item: ExportFileResult): String {
    val file = File(item.path)
    val allowedRoot = File(context.filesDir, EXPORTS_DIR)
    val safeFile = runCatching { PathSanitizer.requireInsideDir(allowedRoot, file) }.getOrNull()
        ?: return "مسار الملف خارج مجلد التصدير المسموح."
    if (!safeFile.isFile) return "الملف المطلوب غير موجود."
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", safeFile)
    }.getOrNull() ?: return "تعذّر تجهيز رابط فتح الملف."
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, resolveExportMime(item.format))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(Intent.createChooser(viewIntent, "فتح الملف"))
        ""
    } catch (_: ActivityNotFoundException) {
        "لا يوجد تطبيق مثبّت على جهازك لفتح هذا النوع من الملفات."
    } catch (_: SecurityException) {
        "تعذّر منح صلاحية فتح الملف للتطبيق المختار."
    } catch (_: Exception) {
        "تعذّر فتح الملف."
    }
}

fun resolveExportMime(formatKey: String): String = when (formatKey) {
    "txt" -> "text/plain"
    "md" -> "text/markdown"
    "html" -> "text/html"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "epub" -> "application/epub+zip"
    "jsonl" -> "application/x-ndjson"
    "searchable_pdf" -> "application/pdf"
    "wav" -> "audio/wav"
    else -> "application/octet-stream"
}

fun formatArabicFileSize(sizeBytes: Long): String = when {
    sizeBytes >= BYTES_PER_MB -> String.format(Locale.US, "%.1f ميجابايت", sizeBytes.toDouble() / BYTES_PER_MB)
    sizeBytes >= BYTES_PER_KB -> "${(sizeBytes + BYTES_PER_KB - 1) / BYTES_PER_KB} كيلوبايت"
    else -> "$sizeBytes بايت"
}
