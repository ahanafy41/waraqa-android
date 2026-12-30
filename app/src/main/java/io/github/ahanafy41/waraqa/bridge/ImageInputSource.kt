package io.github.ahanafy41.waraqa.bridge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale

class ImageInputSource(private val context: Context) {

    fun prepareSingleImage(sourceUri: Uri, targetFile: File): File {
        val (srcWidth, srcHeight) = readImageBounds(sourceUri)
        val sampleSize = computeSampleSize(srcWidth, srcHeight, MAX_IMAGE_DIM)
        val decoded = decodeSampledBitmap(sourceUri, sampleSize)
        var finalBitmap: Bitmap = decoded
        try {
            finalBitmap = applyExifOrientation(decoded, readExifOrientation(sourceUri))
            writeNormalizedJpeg(finalBitmap, targetFile)
        } finally {
            if (finalBitmap !== decoded && !decoded.isRecycled) {
                decoded.recycle()
            }
            if (!finalBitmap.isRecycled) {
                finalBitmap.recycle()
            }
        }
        return targetFile
    }

    fun prepareImageBatch(sourceUris: List<Uri>, targetDir: File): List<File> {
        require(sourceUris.isNotEmpty()) { ERR_EMPTY_BATCH_AR }
        targetDir.mkdirs()
        return sourceUris.mapIndexed { idx, uri ->
            val fileName = String.format(Locale.US, PAGE_FILE_PATTERN, idx + 1)
            prepareSingleImage(uri, File(targetDir, fileName))
        }
    }

    private fun readImageBounds(sourceUri: Uri): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openImageStream(sourceUri).use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw IllegalArgumentException(ERR_DECODE_AR)
        }
        return Pair(options.outWidth, options.outHeight)
    }

    private fun decodeSampledBitmap(sourceUri: Uri, sampleSize: Int): Bitmap {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return openImageStream(sourceUri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalArgumentException(ERR_DECODE_AR)
    }

    private fun readExifOrientation(sourceUri: Uri): Int {
        return runCatching {
            openImageStream(sourceUri).use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    }

    private fun openImageStream(uri: Uri): InputStream {
        if (uri.scheme == SCHEME_FILE) {
            val file = uri.path?.let(::File)?.takeIf(File::isFile) ?: throw IOException(ERR_DECODE_AR)
            return file.inputStream()
        }
        return context.contentResolver.openInputStream(uri) ?: throw IOException(ERR_DECODE_AR)
    }

    private fun applyExifOrientation(source: Bitmap, orientation: Int): Bitmap {
        val transform = buildOrientationMatrix(orientation) ?: return source
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, transform, true)
    }

    private fun buildOrientationMatrix(orientation: Int): Matrix? {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return null
        }
        return matrix
    }

    private fun writeNormalizedJpeg(bitmap: Bitmap, targetFile: File) {
        targetFile.parentFile?.mkdirs()
        FileOutputStream(targetFile).use { stream ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
                throw IOException(ERR_DECODE_AR)
            }
        }
    }

    companion object {
        const val MAX_IMAGE_DIM: Int = 1800
        private const val SCHEME_FILE: String = "file"
        private const val JPEG_QUALITY: Int = 90
        private const val PAGE_FILE_PATTERN: String = "page_%04d.jpg"
        private const val ERR_DECODE_AR: String = "تعذّر قراءة الصورة؛ تأكد من أنها صورة صالحة."
        private const val ERR_EMPTY_BATCH_AR: String = "يرجى اختيار صورة واحدة على الأقل."

        internal fun computeSampleSize(width: Int, height: Int, maxDim: Int = MAX_IMAGE_DIM): Int {
            var sample = 1
            val longestSide = maxOf(width, height)
            while (longestSide / sample > maxDim) {
                sample *= 2
            }
            return sample
        }
    }
}
