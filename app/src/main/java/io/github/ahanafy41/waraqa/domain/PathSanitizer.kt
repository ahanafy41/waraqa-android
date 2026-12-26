package io.github.ahanafy41.waraqa.domain

import java.io.File

object PathSanitizer {
    private const val DEFAULT_FALLBACK_PREFIX = "book"
    private const val MAX_NAME_UTF8_BYTES = 100
    private const val MIN_PRINTABLE_ASCII = 0x20
    private const val DEL_ASCII = 0x7F
    private const val MAX_ONE_BYTE_CP = 0x7F
    private const val MAX_TWO_BYTE_CP = 0x7FF
    private const val MAX_THREE_BYTE_CP = 0xFFFF
    private val FORBIDDEN_CHARS = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
    private val MULTI_DOT_REGEX = Regex("\\.{2,}")
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun sanitizeName(
        rawName: String,
        fallbackPrefix: String = DEFAULT_FALLBACK_PREFIX,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val stripped = stripUnsafeChars(rawName)
        val withoutTraversal = MULTI_DOT_REGEX.replace(stripped, "")
        val collapsed = WHITESPACE_REGEX.replace(withoutTraversal, " ")
        val trimmed = collapsed.trim { ch -> ch == '.' || ch.isWhitespace() }
        val clamped = clampUtf8Bytes(trimmed, MAX_NAME_UTF8_BYTES)
            .trim { ch -> ch == '.' || ch.isWhitespace() }
        if (clamped.isEmpty()) {
            return "${fallbackPrefix}_${nowMillis}"
        }
        return clamped
    }

    fun requireInsideDir(baseDir: File, targetFile: File): File {
        val canonicalBase = baseDir.canonicalFile
        val canonicalTarget = targetFile.canonicalFile
        val basePath = canonicalBase.path
        val targetPath = canonicalTarget.path
        val basePrefix = if (basePath.endsWith(File.separator)) {
            basePath
        } else {
            basePath + File.separator
        }
        if (targetPath != basePath && !targetPath.startsWith(basePrefix)) {
            throw SecurityException("Target path escapes allowed base directory")
        }
        return canonicalTarget
    }

    private fun stripUnsafeChars(rawName: String): String {
        val builder = StringBuilder(rawName.length)
        for (ch in rawName) {
            val code = ch.code
            val isControl = code < MIN_PRINTABLE_ASCII || code == DEL_ASCII
            if (!isControl && ch !in FORBIDDEN_CHARS) {
                builder.append(ch)
            }
        }
        return builder.toString()
    }

    private fun clampUtf8Bytes(input: String, maxBytes: Int): String {
        if (input.toByteArray(Charsets.UTF_8).size <= maxBytes) {
            return input
        }
        val builder = StringBuilder()
        var usedBytes = 0
        var index = 0
        while (index < input.length) {
            val codePoint = Character.codePointAt(input, index)
            val charBytes = utf8ByteLength(codePoint)
            if (usedBytes + charBytes > maxBytes) {
                break
            }
            builder.appendCodePoint(codePoint)
            usedBytes += charBytes
            index += Character.charCount(codePoint)
        }
        return builder.toString()
    }

    private fun utf8ByteLength(codePoint: Int): Int {
        return when {
            codePoint <= MAX_ONE_BYTE_CP -> 1
            codePoint <= MAX_TWO_BYTE_CP -> 2
            codePoint <= MAX_THREE_BYTE_CP -> 3
            else -> 4
        }
    }
}
