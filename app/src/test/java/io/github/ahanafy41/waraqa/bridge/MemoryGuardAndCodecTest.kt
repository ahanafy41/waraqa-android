package io.github.ahanafy41.waraqa.bridge

import android.content.ComponentCallbacks2
import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    fun lowRamTierUsesFiveGbWhileAutoKeepsCalmFourGbResident() {
        val calmFourGb = buildGuard(totalMem = 4_000_000_000L, availMem = 1_500_000_000L, rssBytes = 300_000_000L)
        val atCutoff = buildGuard(totalMem = 5_000_000_000L, availMem = 1_500_000_000L, rssBytes = 300_000_000L)
        assertTrue(calmFourGb.isLowRamTier())
        assertFalse(calmFourGb.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        assertFalse(atCutoff.isLowRamTier())
        assertFalse(atCutoff.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
    }

    @Test
    fun autoEvictsOnCriticalAvailLowMemoryOrHighRss() {
        val criticalAvail = buildGuard(totalMem = 4_000_000_000L, availMem = 200_000_000L, rssBytes = 300_000_000L)
        assertTrue(criticalAvail.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        val lowMemFlag = buildGuard(totalMem = 8_000_000_000L, availMem = 1_500_000_000L, lowMemory = true)
        assertTrue(lowMemFlag.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        val highRss = buildGuard(totalMem = 8_000_000_000L, budget = 1_000_000_000L, rssBytes = 810_000_000L)
        assertTrue(highRss.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        val withinRss = buildGuard(totalMem = 8_000_000_000L, budget = 1_000_000_000L, rssBytes = 800_000_000L)
        assertFalse(withinRss.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
    }

    @Test
    fun trimMemoryIgnoresUiHiddenAndBackgroundAndAutoRecovers() {
        var availBytes = 350_000_000L
        val guard = MemoryGuard(
            snapshotProvider = { MemorySnapshot(6_000_000_000L, availBytes, false, false, 1_000_000_000L) },
            rssBytesProvider = { 200_000_000L },
        )
        guard.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        guard.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertFalse(guard.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        guard.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        assertTrue(guard.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        availBytes = MemoryGuard.RECOVERY_AVAIL_BYTES
        assertFalse(guard.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
        availBytes = 350_000_000L
        guard.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertTrue(guard.shouldEvictLayoutAfterPage(MemoryPolicy.AUTO))
    }

    @Test
    fun memoryPolicyOverridesAutoDecisions() {
        val highRam = buildGuard(totalMem = 8_000_000_000L, rssBytes = 100_000_000L)
        assertTrue(highRam.shouldEvictLayoutAfterPage(MemoryPolicy.ALWAYS_EVICT))
        val stressed = buildGuard(totalMem = 3_000_000_000L, availMem = 200_000_000L, rssBytes = 900_000_000L, lowRam = true)
        stressed.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertFalse(stressed.shouldEvictLayoutAfterPage(MemoryPolicy.KEEP_RESIDENT))
    }

    @Test
    fun codecRoundtripsFourMbChunksAndReusesPoolAcrossClearRun() {
        assertEquals(4_194_304, OrtTensorCodec.MAX_CHUNK_BYTES)
        val codec = OrtTensorCodec()
        val largeBytes = ByteArray(OrtTensorCodec.MAX_CHUNK_BYTES + 1024) { idx -> (idx % 251).toByte() }
        streamInput(codec, 0, largeBytes)
        val meta = codec.storeOutputBytes(0, "uint8", longArrayOf(largeBytes.size.toLong()), largeBytes)
        assertArrayEquals(largeBytes, codec.copyInputBytes(0))
        assertArrayEquals(largeBytes, readChunkedOutput(codec, 0, meta.byteLength))
        val inputRef = codec.pooledInputRef(0)
        val outputRef = codec.pooledOutputRef(0)
        assertNotNull(inputRef)
        assertNotNull(outputRef)
        codec.clearRun()
        assertTrue(runCatching { codec.readOutputChunk(0, 0, 1) }.exceptionOrNull() is IllegalStateException)
        streamInput(codec, 0, ByteArray(32) { idx -> (idx + 3).toByte() })
        codec.storeOutputBytes(0, "uint8", longArrayOf(16L), ByteArray(16) { idx -> (idx + 9).toByte() })
        assertSame(inputRef, codec.pooledInputRef(0))
        assertSame(outputRef, codec.pooledOutputRef(0))
        codec.releaseAllBuffers()
        assertNull(codec.pooledInputRef(0))
        assertNull(codec.pooledOutputRef(0))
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
        totalMem: Long, availMem: Long = totalMem / 2L, budget: Long = 1_000_000_000L, rssBytes: Long = 100_000_000L, lowMemory: Boolean = false, lowRam: Boolean = false,
    ): MemoryGuard = MemoryGuard({ MemorySnapshot(totalMem, availMem, lowMemory, lowRam, budget) }, { rssBytes })
}
