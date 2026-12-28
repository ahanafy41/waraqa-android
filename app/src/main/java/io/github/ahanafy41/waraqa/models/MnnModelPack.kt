package io.github.ahanafy41.waraqa.models

import io.github.ahanafy41.waraqa.domain.PathSanitizer
import java.io.File

object MnnModelPack {
    private const val RELEASE_BASE_URL = "https://github.com/ahanafy41/waraqa-android/releases/download/v1.2.0"
    const val SUBDIR_NAME = "mnn"
    const val LINES_MNN = "lines_fp16.mnn"
    const val READER_MNN = "v1_fp16.mnn"
    const val READER_META = "v1_fp16.meta.json"

    val files = listOf(LINES_MNN, READER_MNN, READER_META)

    fun mnnDir(modelsDir: File): File = PathSanitizer.requireInsideDir(modelsDir, File(modelsDir, SUBDIR_NAME))

    fun migrateLegacyIfNeeded(filesDir: File, modelsDir: File): Boolean {
        if (isInstalled(modelsDir)) return true
        val legacyDir = PathSanitizer.requireInsideDir(filesDir, File(filesDir, "models/$SUBDIR_NAME"))
        if (!isInstalledIn(legacyDir)) return false
        val targetDir = mnnDir(modelsDir).apply { mkdirs() }
        files.forEach { name ->
            val src = File(legacyDir, name)
            val dst = File(targetDir, name)
            if (!src.renameTo(dst)) {
                src.copyTo(dst, overwrite = true)
                src.delete()
            }
        }
        return isInstalled(modelsDir)
    }

    fun isInstalled(modelsDir: File): Boolean = isInstalledIn(mnnDir(modelsDir))

    private fun isInstalledIn(dir: File): Boolean =
        files.all { name -> File(dir, name).let { it.isFile && it.length() > 0L } }

    fun downloadPack(
        modelsDir: File,
        transfer: HttpRangeTransfer = HttpRangeTransfer(),
        isCancelled: () -> Boolean = { false },
        onProgress: (String) -> Unit = {},
    ): Boolean {
        val dir = mnnDir(modelsDir).apply { mkdirs() }
        files.forEachIndexed { idx, name ->
            val target = PathSanitizer.requireInsideDir(dir, File(dir, name))
            val part = PathSanitizer.requireInsideDir(dir, File(dir, "$name.part"))
            val url = "$RELEASE_BASE_URL/$name"
            onProgress("جارٍ تحميل ملف ${idx + 1} من ${files.size}: $name")
            transfer.downloadToPartFile(url, part, expectedTotalBytes = -1L, isCancelled = isCancelled) { done, total ->
                val pct = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
                onProgress("تحميل $name ($pct%)...")
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
        }
        return isInstalled(modelsDir)
    }
}
