package io.github.ahanafy41.waraqa.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PathSanitizerTest {
    @get:Rule
    val sandboxRule = TemporaryFolder()

    @Test
    fun sanitizeNameStripsTraversalAndForbiddenCharacters() {
        val sanitized = PathSanitizer.sanitizeName("../../etc\\passwd:*?\"<>|")

        assertFalse(sanitized.contains(".."))
        assertFalse(sanitized.contains('/'))
        assertFalse(sanitized.contains('\\'))
        assertEquals("etcpasswd", sanitized)
    }

    @Test
    fun sanitizeNameStripsNullBytesAndControlCharacters() {
        val sanitized = PathSanitizer.sanitizeName("book\u0000name\u0007\u001F\u007F")

        assertEquals("bookname", sanitized)
    }

    @Test
    fun sanitizeNamePreservesArabicAndCollapsesWhitespace() {
        val sanitized = PathSanitizer.sanitizeName("  صحيح   البخاري : الجزء 1  ")

        assertEquals("صحيح البخاري الجزء 1", sanitized)
    }

    @Test
    fun sanitizeNameClampsArabicUtf8BytesWithoutSplittingCharacters() {
        val repeatedArabic = "أ" + "ب".repeat(60)
        val sanitized = PathSanitizer.sanitizeName(repeatedArabic)
        val byteCount = sanitized.toByteArray(Charsets.UTF_8).size

        assertTrue(byteCount <= 100)
        assertEquals(50, sanitized.length)
        assertFalse(sanitized.contains('\uFFFD'))
    }

    @Test
    fun sanitizeNameClampsMixedAsciiAndArabicAtByteBoundary() {
        val mixedInput = "a" + "ب".repeat(50)
        val sanitized = PathSanitizer.sanitizeName(mixedInput)
        val byteCount = sanitized.toByteArray(Charsets.UTF_8).size

        assertEquals(99, byteCount)
        assertEquals("a" + "ب".repeat(49), sanitized)
    }

    @Test
    fun sanitizeNameFallsBackWhenResultIsBlank() {
        val sanitized = PathSanitizer.sanitizeName(
            rawName = "  ...///\\\u0000  ",
            fallbackPrefix = "book",
            nowMillis = 1700000000000L,
        )

        assertEquals("book_1700000000000", sanitized)
    }

    @Test
    fun requireInsideDirAllowsBaseAndNestedTarget() {
        val baseDir = sandboxRule.newFolder("books")
        val nestedTarget = File(baseDir, "book_1/meta.json")

        assertEquals(baseDir.canonicalFile, PathSanitizer.requireInsideDir(baseDir, baseDir))
        assertEquals(nestedTarget.canonicalFile, PathSanitizer.requireInsideDir(baseDir, nestedTarget))
    }

    @Test
    fun requireInsideDirBlocksTraversalAndSiblingPrefix() {
        val baseDir = sandboxRule.newFolder("books")
        val escapedTarget = File(baseDir, "../outside.txt")
        val siblingTarget = File(sandboxRule.root, "books_evil/meta.json")

        assertThrows(SecurityException::class.java) {
            PathSanitizer.requireInsideDir(baseDir, escapedTarget)
        }
        assertThrows(SecurityException::class.java) {
            PathSanitizer.requireInsideDir(baseDir, siblingTarget)
        }
    }
}
