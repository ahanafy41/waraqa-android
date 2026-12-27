package io.github.ahanafy41.waraqa.ui.settings

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import io.github.ahanafy41.waraqa.BuildConfig
import io.github.ahanafy41.waraqa.bridge.MemoryGuard
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import io.github.ahanafy41.waraqa.service.OcrTimingLogger
import io.github.ahanafy41.waraqa.update.InAppUpdateInstaller
import java.io.File
import java.io.FileOutputStream

internal class SettingsFileOps(
    private val appContext: Context,
    private val filesDir: File,
    private val memoryGuard: MemoryGuard,
    private val updateInstaller: InAppUpdateInstaller,
) {
    fun copyCustomModelFile(sourceUri: Uri, isLayout: Boolean): File {
        val customDir = File(filesDir, CUSTOM_MODELS_DIR).apply { mkdirs() }
        val rawName = queryDisplayName(sourceUri) ?: if (isLayout) "custom_layout.onnx" else "custom_reader.onnx"
        val safeStem = PathSanitizer.sanitizeName(rawName.removeSuffix(".onnx"), fallbackPrefix = "model")
        val targetFile = PathSanitizer.requireInsideDir(customDir, File(customDir, "$safeStem.onnx"))
        val input = appContext.contentResolver.openInputStream(sourceUri) ?: error("تعذّر فتح ملف النموذج.")
        input.use { src -> FileOutputStream(targetFile).use { sink -> src.copyTo(sink) } }
        require(targetFile.length() > 0L) {
            targetFile.delete()
            "ملف النموذج المحدد فارغ."
        }
        return targetFile
    }

    fun buildDiagnosticsFile(installedIds: Set<String>): File {
        val diagDir = File(File(filesDir, EXPORTS_DIR), DIAGNOSTICS_DIR).apply { mkdirs() }
        val diagFile = PathSanitizer.requireInsideDir(diagDir, File(diagDir, DIAGNOSTICS_FILE))
        val baseLines = listOf(
            "app=io.github.ahanafy41.waraqa",
            "versionName=${BuildConfig.VERSION_NAME}",
            "versionCode=${BuildConfig.VERSION_CODE}",
            "sdkInt=${Build.VERSION.SDK_INT}",
            "device=${Build.MANUFACTURER} ${Build.MODEL}",
            "lowRamTier=${memoryGuard.isLowRamTier()}",
            "installedModels=${installedIds.sorted().joinToString(",")}",
        )
        val timingLines = OcrTimingLogger(filesDir).readTailLines()
        val reportLines = if (timingLines.isEmpty()) baseLines else baseLines + TIMINGS_SECTION_HEADER + timingLines
        diagFile.writeText(reportLines.joinToString("\n"), Charsets.UTF_8)
        return diagFile
    }

    fun clearDiagnostics() {
        runCatching { File(File(filesDir, EXPORTS_DIR), DIAGNOSTICS_DIR).deleteRecursively() }
        runCatching { updateInstaller.clearCachedUpdates() }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    companion object {
        private const val CUSTOM_MODELS_DIR = "models/custom"
        private const val EXPORTS_DIR = "exports"
        private const val DIAGNOSTICS_DIR = "diagnostics"
        private const val DIAGNOSTICS_FILE = "waraqa-diagnostics.txt"
        private const val TIMINGS_SECTION_HEADER = "--- ocr-timings ---"
    }
}
