package io.github.ahanafy41.waraqa.service

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WavConcatenatorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun concatenateHandlesExtraJunkChunkAndWritesValidHeader() {
        val pcm1 = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val pcm2 = byteArrayOf(9, 10, 11, 12)
        val wav1 = writeTestWav(File(tempFolder.root, "one.wav"), pcm1, includeJunkChunk = true)
        val wav2 = writeTestWav(File(tempFolder.root, "two.wav"), pcm2, includeJunkChunk = false)
        val output = File(tempFolder.root, "merged.wav")

        val totalSize = WavConcatenator.concatenate(listOf(wav1, wav2), output)
        assertEquals(44L + pcm1.size + pcm2.size, totalSize)

        val parsed = WavConcatenator.parseWavHeader(output)
        assertEquals(22050, parsed.format.sampleRate)
        assertEquals(1, parsed.format.channels)
        assertEquals(16, parsed.format.bitsPerSample)
        assertEquals(pcm1.size + pcm2.size, parsed.dataSize)

        val rawBytes = output.readBytes()
        assertEquals("RIFF", String(rawBytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(rawBytes, 8, 4, Charsets.US_ASCII))
        val actualPcm = rawBytes.copyOfRange(parsed.dataOffset.toInt(), rawBytes.size)
        assertArrayEquals(pcm1 + pcm2, actualPcm)
    }

    private fun writeTestWav(target: File, pcm: ByteArray, includeJunkChunk: Boolean): File {
        val junkBytes = if (includeJunkChunk) ByteArray(10) { 0x55 } else ByteArray(0)
        val junkTotal = if (includeJunkChunk) 8 + junkBytes.size else 0
        val riffSize = 4 + (8 + 16) + junkTotal + (8 + pcm.size)
        val buf = ByteBuffer.allocate(8 + riffSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(riffSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(1)
        buf.putInt(22050)
        buf.putInt(44100)
        buf.putShort(2)
        buf.putShort(16)
        if (includeJunkChunk) {
            buf.put("JUNK".toByteArray(Charsets.US_ASCII))
            buf.putInt(junkBytes.size)
            buf.put(junkBytes)
        }
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(pcm.size)
        buf.put(pcm)
        FileOutputStream(target).use { it.write(buf.array()) }
        return target
    }
}
