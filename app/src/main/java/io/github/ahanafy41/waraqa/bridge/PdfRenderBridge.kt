package io.github.ahanafy41.waraqa.bridge

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.roundToInt

class PdfRenderBridge(private val context: Context) {
    private val rendererLock = Any()
    private var cachedSourceKey: String? = null
    private var cachedDescriptor: ParcelFileDescriptor? = null
    private var cachedRenderer: PdfRenderer? = null

    fun acquirePersistableOrCopy(uri: Uri, targetFallbackFile: File): Pair<String?, String?> {
        val persisted = uri.scheme != SCHEME_FILE && runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        }.getOrDefault(false)
        if (persisted) return Pair(uri.toString(), null)
        PdfUriOpener.copyPdfUriToFile(context, uri, targetFallbackFile)
        return Pair(null, targetFallbackFile.absolutePath)
    }

    fun getPageCount(sourceUri: Uri?, fallbackFile: File?): Int = runGuardedPdf {
        getOrOpenRendererLocked(sourceUri, fallbackFile).pageCount
    }

    fun renderPageToTempFile(
        sourceUri: Uri?, fallbackFile: File?, pageNumber1Based: Int, outputFile: File, asJpeg: Boolean = false,
    ): File = runGuardedPdf {
        val renderer = getOrOpenRendererLocked(sourceUri, fallbackFile)
        renderSinglePage(renderer, pageNumber1Based, outputFile, asJpeg)
    }

    fun closeCachedRenderer() = synchronized(rendererLock) { closeCachedRendererLocked() }

    private fun getOrOpenRendererLocked(sourceUri: Uri?, fallbackFile: File?): PdfRenderer {
        val sourceKey = "${sourceUri?.toString().orEmpty()}|${fallbackFile?.absolutePath.orEmpty()}"
        val existing = cachedRenderer
        if (existing != null && cachedSourceKey == sourceKey) return existing
        closeCachedRendererLocked()
        val descriptor = PdfUriOpener.openPdfDescriptor(context, sourceUri, fallbackFile)
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (exc: SecurityException) {
            runCatching { descriptor.close() }
            throw IllegalStateException(ERR_PASSWORD_AR, exc)
        } catch (exc: Throwable) {
            runCatching { descriptor.close() }
            throw exc
        }
        cachedSourceKey = sourceKey
        cachedDescriptor = descriptor
        cachedRenderer = renderer
        return renderer
    }

    private fun closeCachedRendererLocked() {
        runCatching { cachedRenderer?.close() }
        runCatching { cachedDescriptor?.close() }
        cachedRenderer = null
        cachedDescriptor = null
        cachedSourceKey = null
    }

    private fun renderSinglePage(renderer: PdfRenderer, pageNumber1Based: Int, outputFile: File, asJpeg: Boolean): File {
        if (pageNumber1Based < 1 || pageNumber1Based > renderer.pageCount) {
            throw IllegalArgumentException(ERR_INVALID_PAGE_AR)
        }
        renderer.openPage(pageNumber1Based - 1).use { page ->
            val maxDim = maxOf(1, maxOf(page.width, page.height)).toFloat()
            val scale = minOf(TARGET_DPI_SCALE, MAX_RENDER_DIM / maxDim)
            val width = maxOf(1, (page.width * scale).roundToInt())
            val height = maxOf(1, (page.height * scale).roundToInt())
            val renderedBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                renderedBitmap.eraseColor(Color.WHITE)
                page.render(renderedBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                writeBitmapToFile(renderedBitmap, outputFile, asJpeg)
            } finally {
                if (!renderedBitmap.isRecycled) renderedBitmap.recycle()
            }
        }
        return outputFile
    }

    private fun writeBitmapToFile(bitmap: Bitmap, outputFile: File, asJpeg: Boolean) {
        outputFile.parentFile?.mkdirs()
        val format = if (asJpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
        val quality = if (asJpeg) JPEG_QUALITY else PNG_QUALITY
        FileOutputStream(outputFile).use { stream ->
            if (!bitmap.compress(format, quality, stream)) {
                throw IOException(ERR_CORRUPT_AR)
            }
        }
    }

    private inline fun <T> runGuardedPdf(action: () -> T): T = synchronized(rendererLock) {
        try {
            action()
        } catch (exc: IOException) {
            closeCachedRendererLocked()
            throw IllegalStateException(ERR_CORRUPT_AR, exc)
        } catch (exc: Throwable) {
            closeCachedRendererLocked()
            throw exc
        }
    }

    companion object {
        private const val SCHEME_FILE: String = "file"
        private const val TARGET_DPI_SCALE: Float = 165f / 72f
        private const val MAX_RENDER_DIM: Float = 1800f
        private const val JPEG_QUALITY: Int = 90
        private const val PNG_QUALITY: Int = 100
        private const val ERR_PASSWORD_AR: String = "هذا الملف محمي بكلمة مرور ولا يمكن فتحه حالياً."
        private const val ERR_CORRUPT_AR: String = "تعذّر قراءة ملف PDF؛ قد يكون تالفاً أو غير مدعوم."
        private const val ERR_INVALID_PAGE_AR: String = "رقم الصفحة المطلوب خارج نطاق صفحات الملف."
    }
}
