package io.github.ahanafy41.waraqa.bridge

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

object PdfUriOpener {
    private const val READ_MODE = "r"
    private const val SCHEME_FILE = "file"
    private const val COPY_BUFFER_BYTES = 262_144
    private const val ERR_PERMISSION_EXPIRED_AR = "انتهت صلاحية الوصول إلى الملف؛ يرجى فتحه مرة أخرى."
    private const val ERR_CORRUPT_AR = "تعذّر قراءة ملف PDF؛ قد يكون تالفاً أو غير مدعوم."

    fun openPdfDescriptor(context: Context, sourceUri: Uri?, fallbackFile: File?): ParcelFileDescriptor {
        if (sourceUri != null) {
            val fromUri = tryOpenSourceUri(context, sourceUri, hasFallback = fallbackFile?.isFile == true)
            if (fromUri != null) return fromUri
        }
        if (fallbackFile != null && fallbackFile.isFile) {
            return ParcelFileDescriptor.open(fallbackFile, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        throw IOException(ERR_CORRUPT_AR)
    }

    fun copyPdfUriToFile(context: Context, uri: Uri, targetFile: File) {
        targetFile.parentFile?.mkdirs()
        val input = openPdfInputStream(context, uri) ?: throw IOException(ERR_CORRUPT_AR)
        input.use { source ->
            FileOutputStream(targetFile).use { sink -> source.copyTo(sink, COPY_BUFFER_BYTES) }
        }
    }

    private fun tryOpenSourceUri(context: Context, sourceUri: Uri, hasFallback: Boolean): ParcelFileDescriptor? {
        if (sourceUri.scheme == SCHEME_FILE) {
            val local = sourceUri.path?.let(::File)?.takeIf(File::isFile) ?: return null
            return ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        return try {
            context.contentResolver.openFileDescriptor(sourceUri, READ_MODE)
        } catch (exc: SecurityException) {
            if (hasFallback) null else throw IllegalStateException(ERR_PERMISSION_EXPIRED_AR, exc)
        } catch (_: Throwable) {
            null
        }
    }

    private fun openPdfInputStream(context: Context, uri: Uri): InputStream? {
        if (uri.scheme == SCHEME_FILE) {
            return uri.path?.let(::File)?.takeIf(File::isFile)?.inputStream()
        }
        return try {
            context.contentResolver.openInputStream(uri)
        } catch (exc: SecurityException) {
            throw IllegalStateException(ERR_PERMISSION_EXPIRED_AR, exc)
        }
    }
}
