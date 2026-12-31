package io.github.ahanafy41.waraqa.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MnnBridgeCheckedBytesTest {
    @Test
    fun checkedByteLengthComputesExpectedSizes() {
        assertEquals(48, MnnBridge.checkedByteLength(intArrayOf(1, 3, 4), 0))
        assertEquals(12, MnnBridge.checkedByteLength(intArrayOf(1, 3, 4), 2))
        assertEquals(0, MnnBridge.checkedByteLength(intArrayOf(1, 0, 4), 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun checkedByteLengthRejectsNegativeDimensions() {
        MnnBridge.checkedByteLength(intArrayOf(1, -2, 4), 0)
    }

    @Test(expected = ArithmeticException::class)
    fun checkedByteLengthRejectsOverflow() {
        MnnBridge.checkedByteLength(intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE), 0)
    }

    @Test
    fun orderOutputNamesPrioritizesLogprobsBeforeLengths() {
        val ordered = MnnBridge.orderOutputNames(arrayOf("lengths", "logprobs"))
        assertArrayEquals(arrayOf("logprobs", "lengths"), ordered)
    }
}
