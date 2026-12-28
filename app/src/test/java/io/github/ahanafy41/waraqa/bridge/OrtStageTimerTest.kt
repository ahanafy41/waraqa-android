package io.github.ahanafy41.waraqa.bridge

import io.github.ahanafy41.waraqa.domain.ExecutionProviderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrtStageTimerTest {
    @Test
    fun extractModelStageKeyStripsPathAndExtension() {
        assertEquals("v1-int8", OrtStageTimer.extractModelStageKey("/data/models/v1-int8.onnx"))
        assertEquals("layout", OrtStageTimer.extractModelStageKey("layout.onnx"))
        assertEquals("unknown", OrtStageTimer.extractModelStageKey(""))
    }

    @Test
    fun snapshotAggregatesPerModelAndComputesPyOverhead() {
        val timer = OrtStageTimer()
        timer.beginPage()
        timer.setActiveProvider(OrtStageTimer.LABEL_NNAPI)
        timer.recordRun("/m/lines.onnx", 1200L)
        timer.recordRun("/m/v1-int8.onnx", 1000L)
        timer.recordRun("/m/v1-int8.onnx", 1500L)
        val summary = timer.snapshotAndReset(analyzeMs = 4500L)
        assertEquals("ep=NNAPI ort_ms=3700 py_ms=800 [lines:1200ms/1x,v1-int8:2500ms/2x]", summary)
        assertEquals("ep=NNAPI ort_ms=0 py_ms=500", timer.snapshotAndReset(analyzeMs = 500L))
    }

    @Test
    fun providerConfiguratorSkipsLayoutForXnnpackLight() {
        assertFalse(OrtProviderConfigurator.shouldUseNonCpuProvider(ExecutionProviderMode.CPU_MLAS, isLayoutRole = false))
        assertTrue(OrtProviderConfigurator.shouldUseNonCpuProvider(ExecutionProviderMode.NNAPI, isLayoutRole = true))
        assertTrue(OrtProviderConfigurator.shouldUseNonCpuProvider(ExecutionProviderMode.XNNPACK_LIGHT, isLayoutRole = false))
        assertFalse(OrtProviderConfigurator.shouldUseNonCpuProvider(ExecutionProviderMode.XNNPACK_LIGHT, isLayoutRole = true))
        assertEquals(OrtStageTimer.LABEL_CPU, OrtProviderConfigurator.labelForMode(ExecutionProviderMode.XNNPACK_LIGHT, isLayoutRole = true))
        assertEquals(OrtStageTimer.LABEL_XNNPACK, OrtProviderConfigurator.labelForMode(ExecutionProviderMode.XNNPACK_LIGHT, isLayoutRole = false))
    }
}
