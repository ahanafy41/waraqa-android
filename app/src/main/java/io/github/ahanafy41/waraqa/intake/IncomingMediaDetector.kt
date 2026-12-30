package io.github.ahanafy41.waraqa.intake

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.Locale

object IncomingMediaDetector {
    private const val MAGIC_HEADER_BYTES = 12
    private const val MIME_PDF = "application/pdf"
    private const val MIME_IMAGE_PREFIX = "image/"
    private const val MIME_OCTET_STREAM = "application/octet-stream"
    private const val MIME_WILDCARD = "*/*"
    private const val SCHEME_FILE = "file"
    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif", "tif", "tiff",
    )

    fun detectFromMagicBytes(header: ByteArray, length: Int): IncomingMediaKind {
        if (length < 2 || header.size < length) return IncomingMediaKind.UNKNOWN
        if (isPdfMagic(header, length)) return IncomingMediaKind.PDF
        if (isImageMagic(header, length)) return IncomingMediaKind.IMAGE
        return IncomingMediaKind.UNKNOWN
    }

    fun detectFromExtension(fileName: String): IncomingMediaKind {
        val cleanName = fileName.substringAfterLast('/').substringAfterLast('\\')
        val ext = cleanName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext == "pdf") return IncomingMediaKind.PDF
        if (ext in IMAGE_EXTENSIONS) return IncomingMediaKind.IMAGE
        return IncomingMediaKind.UNKNOWN
    }

    fun detectFromMime(mimeType: String?): IncomingMediaKind {
        val normalized = mimeType?.trim()?.lowercase(Locale.US).orEmpty()
        if (normalized.isEmpty() || normalized == MIME_WILDCARD || normalized == MIME_OCTET_STREAM) {
            return IncomingMediaKind.UNKNOWN
        }
        if (normalized == MIME_PDF) return IncomingMediaKind.PDF
        if (normalized.startsWith(MIME_IMAGE_PREFIX)) return IncomingMediaKind.IMAGE
        return IncomingMediaKind.UNKNOWN
    }

    fun detectMediaKind(
        context: Context,
        uri: Uri,
        intentMime: String?,
        displayName: String,
    ): IncomingMediaKind {
        val byIntentMime = detectFromMime(intentMime)
        if (byIntentMime != IncomingMediaKind.UNKNOWN) return byIntentMime
        val resolverMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val byResolverMime = detectFromMime(resolverMime)
        if (byResolverMime != IncomingMediaKind.UNKNOWN) return byResolverMime
        val byExt = detectFromExtension(displayName)
        if (byExt != IncomingMediaKind.UNKNOWN) return byExt
        return detectFromStreamHeader(context, uri)
    }

    private fun detectFromStreamHeader(context: Context, uri: Uri): IncomingMediaKind {
        val header = ByteArray(MAGIC_HEADER_BYTES)
        val bytesRead = runCatching { openProbeStream(context, uri)?.use { it.read(header) } ?: 0 }.getOrDefault(0)
        return detectFromMagicBytes(header, bytesRead)
    }

    private fun openProbeStream(context: Context, uri: Uri) =
        if (uri.scheme == SCHEME_FILE) uri.path?.let { File(it).takeIf(File::isFile)?.inputStream() }
        else context.contentResolver.openInputStream(uri)

    private fun isPdfMagic(h: ByteArray, len: Int): Boolean =
        len >= 5 && h[0] == 0x25.toByte() && h[1] == 0x50.toByte() &&
            h[2] == 0x44.toByte() && h[3] == 0x46.toByte() && h[4] == 0x2D.toByte()

    private fun isImageMagic(h: ByteArray, len: Int): Boolean =
        isJpegOrPng(h, len) || isWebpOrGif(h, len) || isBmpOrTiff(h, len)

    private fun isJpegOrPng(h: ByteArray, len: Int): Boolean {
        val jpeg = len >= 3 && h[0] == 0xFF.toByte() && h[1] == 0xD8.toByte() && h[2] == 0xFF.toByte()
        val png = len >= 4 && h[0] == 0x89.toByte() && h[1] == 0x50.toByte() &&
            h[2] == 0x4E.toByte() && h[3] == 0x47.toByte()
        return jpeg || png
    }

    private fun isWebpOrGif(h: ByteArray, len: Int): Boolean {
        val webp = len >= 12 &&
            h[0] == 'R'.code.toByte() && h[1] == 'I'.code.toByte() && h[2] == 'F'.code.toByte() && h[3] == 'F'.code.toByte() &&
            h[8] == 'W'.code.toByte() && h[9] == 'E'.code.toByte() && h[10] == 'B'.code.toByte() && h[11] == 'P'.code.toByte()
        val gif = len >= 4 &&
            h[0] == 'G'.code.toByte() && h[1] == 'I'.code.toByte() && h[2] == 'F'.code.toByte() && h[3] == '8'.code.toByte()
        return webp || gif
    }

    private fun isBmpOrTiff(h: ByteArray, len: Int): Boolean {
        val bmp = len >= 2 && h[0] == 0x42.toByte() && h[1] == 0x4D.toByte()
        val tiffLe = len >= 4 && h[0] == 0x49.toByte() && h[1] == 0x49.toByte() &&
            h[2] == 0x2A.toByte() && h[3] == 0x00.toByte()
        val tiffBe = len >= 4 && h[0] == 0x4D.toByte() && h[1] == 0x4D.toByte() &&
            h[2] == 0x00.toByte() && h[3] == 0x2A.toByte()
        return bmp || tiffLe || tiffBe
    }
}
