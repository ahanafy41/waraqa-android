package io.github.ahanafy41.waraqa.models

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

fun interface UrlConnectionOpener {
    fun open(url: String): HttpURLConnection
}

class HttpRangeTransfer(
    private val connectionOpener: UrlConnectionOpener = DEFAULT_OPENER,
    private val progressIntervalMs: Long = DEFAULT_PROGRESS_INTERVAL_MS,
) {
    fun downloadToPartFile(
        url: String, partFile: File, expectedTotalBytes: Long = -1L,
        isCancelled: () -> Boolean = { false }, onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): Long {
        partFile.parentFile?.mkdirs()
        val resumeOffset = if (partFile.isFile) partFile.length() else 0L
        val conn = openFollowingHttpsRedirects(url, resumeOffset, null)
        try {
            return when (val status = conn.responseCode) {
                HttpURLConnection.HTTP_PARTIAL -> streamBody(conn, partFile, resumeOffset, resumeOffset > 0L, expectedTotalBytes, isCancelled, onProgress)
                HttpURLConnection.HTTP_OK -> streamBody(conn, partFile, 0L, false, expectedTotalBytes, isCancelled, onProgress)
                HTTP_RANGE_NOT_SATISFIABLE -> handleRange416(url, partFile, resumeOffset, expectedTotalBytes, isCancelled, onProgress)
                else -> throw IOException("Unexpected HTTP status $status")
            }
        } finally { conn.disconnect() }
    }

    fun fetchUtf8Text(url: String, acceptHeader: String? = null, maxBytes: Int = MAX_TEXT_BYTES): String {
        val conn = openFollowingHttpsRedirects(url, 0L, acceptHeader)
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_BYTES)
            conn.inputStream.use { stream ->
                var count = stream.read(buffer)
                while (count > 0) {
                    if (output.size() + count > maxBytes) throw IOException("Response exceeded $maxBytes bytes")
                    output.write(buffer, 0, count)
                    count = stream.read(buffer)
                }
            }
            return output.toByteArray().toString(Charsets.UTF_8)
        } finally { conn.disconnect() }
    }

    private fun handleRange416(
        url: String, partFile: File, resumeOffset: Long, expectedTotal: Long,
        isCancelled: () -> Boolean, onProgress: (Long, Long) -> Unit,
    ): Long {
        if (resumeOffset <= 0L) throw IOException("Unexpected HTTP 416 without Range header")
        if (expectedTotal > 0L && resumeOffset == expectedTotal) {
            onProgress(resumeOffset, expectedTotal)
            return resumeOffset
        }
        partFile.delete()
        return downloadToPartFile(url, partFile, expectedTotal, isCancelled, onProgress)
    }

    private fun openFollowingHttpsRedirects(startUrl: String, resumeOffset: Long, acceptHeader: String?): HttpURLConnection {
        var currentUrl = requireHttpsUrl(startUrl)
        for (hop in 0..MAX_REDIRECTS) {
            val conn = connectionOpener.open(currentUrl)
            conn.instanceFollowRedirects = false
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (resumeOffset > 0L) conn.setRequestProperty("Range", "bytes=$resumeOffset-")
            if (!acceptHeader.isNullOrBlank()) conn.setRequestProperty("Accept", acceptHeader)
            if (conn.responseCode !in REDIRECT_CODES) return conn
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (hop == MAX_REDIRECTS || location.isNullOrBlank()) throw IOException("Too many redirects")
            currentUrl = requireHttpsUrl(URI(currentUrl).resolve(location).toString())
        }
        throw IOException("Redirect limit exceeded")
    }

    private fun streamBody(
        conn: HttpURLConnection, partFile: File, resumeOffset: Long, append: Boolean,
        expectedTotal: Long, isCancelled: () -> Boolean, onProgress: (Long, Long) -> Unit,
    ): Long {
        val rangeTotal = conn.getHeaderField("Content-Range")?.substringAfterLast('/', "")?.toLongOrNull()
        val length = conn.contentLengthLong
        val total = rangeTotal?.takeIf { it > 0L } ?: if (length > 0L) (if (append) resumeOffset + length else length) else expectedTotal
        var written = if (append) resumeOffset else 0L
        var lastEmitMs = 0L
        val buffer = ByteArray(BUFFER_BYTES)
        conn.inputStream.use { input ->
            FileOutputStream(partFile, append).use { output ->
                var count = input.read(buffer)
                while (count > 0) {
                    if (isCancelled()) throw IOException("Download cancelled")
                    output.write(buffer, 0, count)
                    written += count
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastEmitMs >= progressIntervalMs) {
                        lastEmitMs = nowMs
                        onProgress(written, total)
                    }
                    count = input.read(buffer)
                }
            }
        }
        onProgress(written, total)
        return written
    }

    companion object {
        private const val MAX_REDIRECTS = 5
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_BYTES = 32_768
        private const val DEFAULT_PROGRESS_INTERVAL_MS = 250L
        private const val MAX_TEXT_BYTES = 1_048_576
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val USER_AGENT = "WaraqaAndroid/1.0"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val DEFAULT_OPENER = UrlConnectionOpener { targetUrl -> URL(targetUrl).openConnection() as HttpURLConnection }

        fun requireHttpsUrl(rawUrl: String): String {
            val scheme = runCatching { URI(rawUrl).scheme?.lowercase(Locale.US) }.getOrNull()
            if (scheme != "https") throw SecurityException("Non-HTTPS URL blocked: $rawUrl")
            return rawUrl
        }
    }
}
