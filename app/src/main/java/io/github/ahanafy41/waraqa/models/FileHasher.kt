package io.github.ahanafy41.waraqa.models

import android.os.StatFs
import java.io.File
import java.io.FileInputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale

object FileHasher {
    const val MIN_HEADROOM_BYTES: Long = 50_000_000L
    private const val HASH_ALGORITHM = "SHA-256"
    private const val STREAM_BUFFER_BYTES = 65_536
    private const val HEX_CHARS = "0123456789abcdef"
    private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun isValidSha256Hex(candidate: String): Boolean = SHA256_HEX_REGEX.matches(candidate.trim())

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance(HASH_ALGORITHM)
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        FileInputStream(file).use { stream ->
            var bytesRead = stream.read(buffer)
            while (bytesRead > 0) {
                digest.update(buffer, 0, bytesRead)
                bytesRead = stream.read(buffer)
            }
        }
        return toLowerHex(digest.digest())
    }

    fun sha256Hex(payload: ByteArray): String =
        toLowerHex(MessageDigest.getInstance(HASH_ALGORITHM).digest(payload))

    fun matchesSha256(file: File, expectedHex: String): Boolean {
        val normalized = expectedHex.trim().lowercase(Locale.US)
        if (!isValidSha256Hex(normalized) || !file.isFile) return false
        return MessageDigest.isEqual(sha256Hex(file).toByteArray(Charsets.US_ASCII), normalized.toByteArray(Charsets.US_ASCII))
    }

    fun commitVerifiedPart(partFile: File, targetFile: File, expectedSha256: String): Boolean {
        if (!matchesSha256(partFile, expectedSha256)) {
            partFile.delete()
            return false
        }
        targetFile.parentFile?.mkdirs()
        try {
            Files.move(partFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(partFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        return true
    }

    fun requiredDownloadBytes(modelBytes: Long): Long = maxOf(0L, modelBytes) * 2L + MIN_HEADROOM_BYTES

    fun hasEnoughSpace(targetDir: File, requiredBytes: Long): Boolean {
        var cursor: File? = targetDir.absoluteFile
        while (cursor != null && !cursor.exists()) cursor = cursor.parentFile
        return hasEnoughSpace(StatFs((cursor ?: File("/")).path).availableBytes, requiredBytes)
    }

    fun hasEnoughSpace(availableBytes: Long, requiredBytes: Long): Boolean =
        requiredBytes >= 0L && availableBytes >= requiredBytes

    private fun toLowerHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (byteVal in bytes) {
            val unsigned = byteVal.toInt() and 0xFF
            append(HEX_CHARS[unsigned ushr 4])
            append(HEX_CHARS[unsigned and 0x0F])
        }
    }
}
