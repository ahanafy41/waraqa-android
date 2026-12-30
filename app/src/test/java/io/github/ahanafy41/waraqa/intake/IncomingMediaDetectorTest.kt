package io.github.ahanafy41.waraqa.intake

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IncomingMediaDetectorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectFromMagicBytesRecognizesPdfAndAllImageFormats() {
        val pdf = "%PDF-1.7".toByteArray()
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)
        val webp = "RIFF1234WEBP".toByteArray()
        val bmp = byteArrayOf(0x42, 0x4D, 0x00, 0x00)
        val gif = "GIF89a".toByteArray()
        val tiffLe = byteArrayOf(0x49, 0x49, 0x2A, 0x00)
        val tiffBe = byteArrayOf(0x4D, 0x4D, 0x00, 0x2A)
        val unknown = "HELLO WORLD".toByteArray()

        assertEquals(IncomingMediaKind.PDF, IncomingMediaDetector.detectFromMagicBytes(pdf, pdf.size))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromMagicBytes(jpeg, jpeg.size))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromMagicBytes(png, png.size))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromMagicBytes(webp, webp.size))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromMagicBytes(bmp, bmp.size))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromMagicBytes(gif, gif.size))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromMagicBytes(tiffLe, tiffLe.size))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromMagicBytes(tiffBe, tiffBe.size))
        assertEquals(IncomingMediaKind.UNKNOWN, IncomingMediaDetector.detectFromMagicBytes(unknown, unknown.size))
        assertEquals(IncomingMediaKind.UNKNOWN, IncomingMediaDetector.detectFromMagicBytes(byteArrayOf(0x25), 1))
    }

    @Test
    fun detectFromExtensionHandlesCaseAndPaths() {
        assertEquals(IncomingMediaKind.PDF, IncomingMediaDetector.detectFromExtension("/sdcard/Download/Book.PDF"))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromExtension("photo.heic"))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromExtension("scan.WEBP"))
        assertEquals(IncomingMediaKind.UNKNOWN, IncomingMediaDetector.detectFromExtension("archive.zip"))
    }

    @Test
    fun detectFromMimeIgnoresWildcardsAndOctetStream() {
        assertEquals(IncomingMediaKind.PDF, IncomingMediaDetector.detectFromMime("application/pdf"))
        assertEquals(IncomingMediaKind.IMAGE, IncomingMediaDetector.detectFromMime("image/jpeg"))
        assertEquals(IncomingMediaKind.UNKNOWN, IncomingMediaDetector.detectFromMime("*/*"))
        assertEquals(IncomingMediaKind.UNKNOWN, IncomingMediaDetector.detectFromMime("application/octet-stream"))
        assertEquals(IncomingMediaKind.UNKNOWN, IncomingMediaDetector.detectFromMime(null))
    }

    @Test
    fun sanitizeStagedFileNameBlocksTraversalAndNullBytes() {
        val cleaned = IncomingFileStager.sanitizeStagedFileName("../../evil\u0000name.pdf", IncomingMediaKind.PDF)
        assertFalse(cleaned.contains(".."))
        assertFalse(cleaned.contains('/'))
        assertFalse(cleaned.contains('\u0000'))
        assertTrue(cleaned.endsWith(".pdf"))

        val fallbackPdf = IncomingFileStager.sanitizeStagedFileName("...", IncomingMediaKind.PDF)
        val fallbackImg = IncomingFileStager.sanitizeStagedFileName("", IncomingMediaKind.IMAGE)
        assertEquals("document.pdf", fallbackPdf)
        assertEquals("image.jpg", fallbackImg)
    }

    @Test
    fun cleanupStaleStagingDeletesOldAndKeepsFreshFiles() {
        val cacheDir = tempFolder.newFolder("cache")
        val stagingDir = File(cacheDir, "incoming_intake").apply { mkdirs() }
        val oldFile = File(stagingDir, "old.pdf").apply { writeText("old") }
        val freshFile = File(stagingDir, "fresh.pdf").apply { writeText("fresh") }
        oldFile.setLastModified(System.currentTimeMillis() - 48L * 60L * 60L * 1000L)

        IncomingFileStager.cleanupStaleStaging(cacheDir, maxAgeMs = 24L * 60L * 60L * 1000L)

        assertFalse(oldFile.exists())
        assertTrue(freshFile.exists())
    }
}
