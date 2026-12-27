package io.github.ahanafy41.waraqa.ui.settings

import io.github.ahanafy41.waraqa.domain.ModelDescriptor
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.models.ModelManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrEnginePresetsTest {
    private val sampleModels = listOf(
        ModelDescriptor("fp16", "القارئ", "v1.onnx", ModelManifest.FP16_FILE, 100L, true, "0".repeat(64)),
        ModelDescriptor("int8", "القارئ الأخف", "v1-int8.onnx", ModelManifest.INT8_FILE, 50L, false, "1".repeat(64)),
    )

    @Test
    fun hasInstalledInt8ModelMatchesOnlyWhenInt8IdIsInstalled() {
        assertTrue(hasInstalledInt8Model(sampleModels, setOf("fp16", "int8")))
        assertFalse(hasInstalledInt8Model(sampleModels, setOf("fp16")))
        assertFalse(hasInstalledInt8Model(emptyList(), setOf("int8")))
    }

    @Test
    fun applyFastReadingPresetUsesInt8WhenInstalled() {
        val updated = applyFastReadingPreset(OcrConfig(), hasInt8Model = true)

        assertEquals(ModelManifest.INT8_FILE, updated.recognizerFile)
        assertFalse(updated.useLayout)
        assertFalse(updated.useTables)
        assertFalse(updated.useCouplets)
        assertTrue(fastPresetNoticeAr(hasInt8Model = true).contains("v1-int8"))
    }

    @Test
    fun applyFastReadingPresetFallsBackToFp16WhenInt8Missing() {
        val updated = applyFastReadingPreset(OcrConfig(recognizerFile = ModelManifest.INT8_FILE), hasInt8Model = false)

        assertEquals(ModelManifest.FP16_FILE, updated.recognizerFile)
        assertFalse(updated.useLayout)
        assertFalse(updated.useTables)
        assertFalse(updated.useCouplets)
        assertFalse(fastPresetNoticeAr(hasInt8Model = false).contains("v1-int8"))
    }

    @Test
    fun applyBalancedPresetKeepsLayoutWithInt8WhenInstalled() {
        val balanced = applyBalancedPreset(OcrConfig(useLayout = false), hasInt8Model = true)

        assertEquals(ModelManifest.INT8_FILE, balanced.recognizerFile)
        assertTrue(balanced.useLayout)
        assertTrue(balanced.useTables)
        assertTrue(balanced.useCouplets)
        assertTrue(balancedPresetNoticeAr(hasInt8Model = true).contains("v1-int8"))
    }

    @Test
    fun applyFullTurathPresetRestoresFp16AndAuxiliaryModels() {
        val fastConfig = applyFastReadingPreset(OcrConfig(), hasInt8Model = true)
        val restored = applyFullTurathPreset(fastConfig)

        assertEquals(ModelManifest.FP16_FILE, restored.recognizerFile)
        assertTrue(restored.useLayout)
        assertTrue(restored.useTables)
        assertTrue(restored.useCouplets)
    }
}
