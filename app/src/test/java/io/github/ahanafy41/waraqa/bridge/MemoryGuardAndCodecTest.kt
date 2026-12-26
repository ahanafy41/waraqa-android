package io.github.ahanafy41.waraqa.bridge

import android.content.ComponentCallbacks2
import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryGuardAndCodecTest {

    @Test
    fun parseVmRssBytesExtractsKilobytesToBytes() {
        val sampleStatus = "Name:\twaraqa\nVmPeak:\t900000 kB\nVmRSS:\t262144 kB\nThreads:\t12\n"
        assertEquals(268_435_456L, MemoryGuard.parseVmRssBytes(sampleStatus))
        assertEquals(0L, MemoryGuard.parseVmRssBytes("Name: waraqa\nThreads: 4\n"))
        assertEquals(0L, MemoryGuard.parseVmRssBytes("VmRSS: invalid kB"))
    }

    @Test
    fun lowRamThresholdUsesFiveBillionBytesCutoff() {
        val belowCutoff = buildGuard(totalMem = 4_999_999_999L, rssBytes = 100_000_000L)
        val atCutoff = buildGuard(totalMem = 5_000_000_000L, rssBytes = 100_000_000L)
        assertTrue(belowCutoff.isLowRamTier())
        assertTrue(belowCutoff.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        assertFalse(atCutoff.isLowRamTier())
        assertFalse(atCutoff.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
    }

    @Test
    fun autoEvictsOnRssBudgetOrTrimMemory() {
        val highRss = buildGuard(totalMem = 8_000_000_000L, budget = 1_000_000_000L, rssBytes = 660_000_000L)
        assertTrue(highRss.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))

        val calm = buildGuard(totalMem = 8_000_000_000L, budget = 1_000_000_000L, rssBytes = 650_000_000L)
        assertFalse(calm.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        calm.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertTrue(calm.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
    }

    @Test
    fun memoryPolicyOverridesAutoDecisions() {
        val highRam = buildGuard(totalMem = 8_000_000_000L, rssBytes = 100_000_000L)
        assertTrue(highRam.shouldEvictLayoutAfterPage(MemoryPolicy.ALWAYS_EVICT))

        val stressed = buildGuard(totalMem = 3_000_000_000L, rssBytes = 900_000_000L, lowRam = true)
        stressed.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertFalse(stressed.shouldEvictLayoutAfterPage(MemoryPolicy.KEEP_RESIDENT))
    }

    @Test
    fun codecRoundtripsMultiSlotChunkedBuffers() {
        val codec = OrtTensorCodec()
        val largeBytes = ByteArray(OrtTensorCodec.MAX_CHUNK_BYTES + 1024) { idx -> (idx % 251).toByte() }
        val smallBytes = ByteArray(16) { idx -> (idx + 7).toByte() }
        streamInput(codec, 0, largeBytes)
        streamInput(codec, 1, smallBytes)
        assertArrayEquals(largeBytes, codec.copyInputBytes(0))
        assertArrayEquals(smallBytes, codec.copyInputBytes(1))

        val meta = codec.storeOutputBytes(0, "uint8", longArrayOf(largeBytes.size.toLong()), largeBytes)
        assertEquals(largeBytes.size, meta.byteLength)
        assertArrayEquals(largeBytes, readChunkedOutput(codec, 0, meta.byteLength))
    }

    @Test
    fun codecRejectsOversizedChunkAndHandlesZeroElementShapes() {
        val codec = OrtTensorCodec()
        codec.beginInput(0, 0)
        assertEquals(0, codec.copyInputBytes(0).size)

        val emptyMeta = codec.storeOutputBytes(2, "float32", longArrayOf(0L, 4L), ByteArray(0))
        assertEquals(0, emptyMeta.byteLength)
        assertEquals(0, codec.readOutputChunk(2, 0, 64).size)

        codec.beginInput(3, OrtTensorCodec.MAX_CHUNK_BYTES + 16)
        val rejected = runCatching {
            codec.writeInputChunk(3, 0, ByteArray(OrtTensorCodec.MAX_CHUNK_BYTES + 1))
        }.exceptionOrNull() is IllegalArgumentException
        assertTrue(rejected)

        codec.clearRun()
        val cleared = runCatching { codec.readOutputChunk(2, 0, 1) }.exceptionOrNull() is IllegalStateException
        assertTrue(cleared)
    }

    private fun streamInput(codec: OrtTensorCodec, slot: Int, payload: ByteArray) {
        codec.beginInput(slot, payload.size)
        var offset = 0
        while (offset < payload.size) {
            val end = minOf(offset + OrtTensorCodec.MAX_CHUNK_BYTES, payload.size)
            codec.writeInputChunk(slot, offset, payload.copyOfRange(offset, end))
            offset = end
        }
    }

    private fun readChunkedOutput(codec: OrtTensorCodec, slot: Int, totalLen: Int): ByteArray {
        val rebuilt = ByteArray(totalLen)
        var offset = 0
        while (offset < totalLen) {
            val len = minOf(OrtTensorCodec.MAX_CHUNK_BYTES, totalLen - offset)
            val piece = codec.readOutputChunk(slot, offset, len)
            piece.copyInto(rebuilt, destinationOffset = offset)
            offset += piece.size
        }
        return rebuilt
    }

    private fun buildGuard(
        totalMem: Long,
        budget: Long = 1_000_000_000L,
        rssBytes: Long = 100_000_000L,
        lowMemory: Boolean = false,
        lowRam: Boolean = false,
    ): MemoryGuard {
        val snapshot = MemorySnapshot(totalMem, totalMem / 2L, lowMemory, lowRam, budget)
        return MemoryGuard(snapshotProvider = { snapshot }, rssBytesProvider = { rssBytes })
    }
}
