package io.github.ahanafy41.waraqa.intake

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object IncomingFileStager {
    private const val STAGING_DIR_NAME = "incoming_intake"
    private const val DEFAULT_STALE_AGE_MS = 24L * 60L * 60L * 1000L
    private const val COPY_BUFFER_BYTES = 131_072
    private const val SHORT_UUID_LEN = 8
    private const val MAX_FILE_NAME_LEN = 80
    private const val SCHEME_FILE = "file"
    private const val ERR_UNSUPPORTED_AR =
        "صيغة الملف غير مدعومة أو تعذّر الوصول إليه. يدعم تطبيق ورقة ملفات PDF والصور."

    fun cleanupStaleStaging(cacheDir: File, maxAgeMs: Long = DEFAULT_STALE_AGE_MS) {
        val stagingDir = File(cacheDir, STAGING_DIR_NAME)
        if (!stagingDir.isDirectory) return
        val cutoff = System.currentTimeMillis() - maxAgeMs
        stagingDir.listFiles()?.forEach { candidate ->
            if (candidate.isFile && candidate.lastModified() < cutoff) {
                runCatching { candidate.delete() }
            }
        }
    }

    suspend fun stageIncoming(context: Context, raw: RawIncomingIntent): IncomingFileRequest = withContext(Dispatchers.IO) {
        cleanupStaleStaging(context.cacheDir)
        val stagedFiles = raw.uris.mapNotNull { uri -> stageSingleUri(context, uri, raw.mimeType) }
        val firstPdf = stagedFiles.firstOrNull { it.kind == IncomingMediaKind.PDF }
        if (firstPdf != null) return@withContext IncomingFileRequest.PdfBook(firstPdf, raw.source)
        val images = stagedFiles.filter { it.kind == IncomingMediaKind.IMAGE }
        when {
            images.size == 1 -> IncomingFileRequest.SingleImage(images.first(), raw.source)
            images.size > 1 -> IncomingFileRequest.MultipleImages(images, raw.source)
            else -> IncomingFileRequest.Unsupported(ERR_UNSUPPORTED_AR)
        }
    }

    internal fun sanitizeStagedFileName(rawName: String, kind: IncomingMediaKind): String {
        val base = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace("\u0000", "")
            .replace("..", "")
            .replace(Regex("[^\\p{L}\\p{N}._ -]"), "_")
            .trim()
            .take(MAX_FILE_NAME_LEN)
        if (base.isNotBlank() && base != ".") return base
        return if (kind == IncomingMediaKind.PDF) "document.pdf" else "image.jpg"
    }

    private fun stageSingleUri(context: Context, uri: Uri, intentMime: String?): StagedIncomingFile? {
        val (displayName, sizeBytes) = resolveDisplayNameAndSize(context, uri)
        val kind = IncomingMediaDetector.detectMediaKind(context, uri, intentMime, displayName)
        if (kind == IncomingMediaKind.UNKNOWN) return null
        val persisted = tryPersistReadPermission(context, uri)
        if (persisted && uri.scheme != SCHEME_FILE) {
            return StagedIncomingFile(uri, uri, null, displayName, sizeBytes, kind)
        }
        val copied = copyToStagingDir(context, uri, displayName, kind) ?: return null
        val finalSize = if (sizeBytes > 0L) sizeBytes else copied.length()
        return StagedIncomingFile(uri, Uri.fromFile(copied), copied.absolutePath, displayName, finalSize, kind)
    }

    private fun tryPersistReadPermission(context: Context, uri: Uri): Boolean {
        if (uri.scheme == SCHEME_FILE) return false
        return runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        }.getOrDefault(false)
    }

    private fun copyToStagingDir(context: Context, uri: Uri, displayName: String, kind: IncomingMediaKind): File? {
        val stagingDir = File(context.cacheDir, STAGING_DIR_NAME).apply { mkdirs() }
        val shortUuid = UUID.randomUUID().toString().replace("-", "").take(SHORT_UUID_LEN)
        val safeName = sanitizeStagedFileName(displayName, kind)
        val target = File(stagingDir, "${shortUuid}_${safeName}")
        if (!target.canonicalPath.startsWith(stagingDir.canonicalPath + File.separator)) return null
        return runCatching {
            openSourceStream(context, uri)?.use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output, COPY_BUFFER_BYTES) }
            } ?: error("stream_unavailable")
            target
        }.onFailure { runCatching { target.delete() } }.getOrNull()
    }

    private fun openSourceStream(context: Context, uri: Uri) =
        if (uri.scheme == SCHEME_FILE) uri.path?.let { File(it).takeIf(File::isFile)?.inputStream() }
        else context.contentResolver.openInputStream(uri)

    private fun resolveDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        if (uri.scheme == SCHEME_FILE) {
            val file = uri.path?.let(::File)
            return Pair(file?.name.orEmpty(), file?.takeIf(File::isFile)?.length() ?: -1L)
        }
        var name = uri.lastPathSegment.orEmpty()
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx).orEmpty()
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return Pair(name, size)
    }
}
