package io.github.ahanafy41.waraqa.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class MnnOutputOrderTest {
    @Test
    fun ordersLogprobsBeforeLengthsForWaraqaRecognizer() {
        val sortedByMap = arrayOf("lengths", "logprobs")
        assertArrayEquals(arrayOf("logprobs", "lengths"), MnnBridge.orderOutputNames(sortedByMap))
    }

    @Test
    fun preservesSingleOrOtherModelOutputs() {
        assertArrayEquals(arrayOf("fetch_name_0"), MnnBridge.orderOutputNames(arrayOf("fetch_name_0")))
        assertArrayEquals(arrayOf("boxes", "logits"), MnnBridge.orderOutputNames(arrayOf("boxes", "logits")))
    }
}
