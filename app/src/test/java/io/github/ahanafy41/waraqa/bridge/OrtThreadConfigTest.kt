package io.github.ahanafy41.waraqa.bridge

import org.junit.Assert.assertEquals
import org.junit.Test

class OrtThreadConfigTest {
    @Test
    fun autoModeUsesHalfCoresClampedBetweenTwoAndFour() {
        assertEquals(2, OrtSessionFactory.computeIntraOpThreads(availableCores = 2, configuredThreads = 0))
        assertEquals(4, OrtSessionFactory.computeIntraOpThreads(availableCores = 8, configuredThreads = 0))
        assertEquals(4, OrtSessionFactory.computeIntraOpThreads(availableCores = 12, configuredThreads = 0))
    }

    @Test
    fun explicitModeClampsToAvailableCores() {
        assertEquals(6, OrtSessionFactory.computeIntraOpThreads(availableCores = 8, configuredThreads = 6))
        assertEquals(4, OrtSessionFactory.computeIntraOpThreads(availableCores = 4, configuredThreads = 8))
        assertEquals(1, OrtSessionFactory.computeIntraOpThreads(availableCores = 8, configuredThreads = 1))
    }
}
