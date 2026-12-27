package io.github.ahanafy41.waraqa.bridge

import ai.onnxruntime.OrtSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrtSessionFactoryTest {

    @Test
    fun computeIntraOpThreadsCapsAtFourToProtectScreenReaderResponsiveness() {
        assertEquals(2, OrtSessionFactory.computeIntraOpThreads(1))
        assertEquals(2, OrtSessionFactory.computeIntraOpThreads(2))
        assertEquals(2, OrtSessionFactory.computeIntraOpThreads(4))
        assertEquals(3, OrtSessionFactory.computeIntraOpThreads(6))
        assertEquals(4, OrtSessionFactory.computeIntraOpThreads(8))
        assertEquals(4, OrtSessionFactory.computeIntraOpThreads(12))
    }

    @Test
    fun mapOptLevelRestoresAllOptForDefaultAndUnknownCodes() {
        assertEquals(OrtSession.SessionOptions.OptLevel.NO_OPT, OrtSessionFactory.mapOptLevel(0))
        assertEquals(OrtSession.SessionOptions.OptLevel.BASIC_OPT, OrtSessionFactory.mapOptLevel(1))
        assertEquals(OrtSession.SessionOptions.OptLevel.EXTENDED_OPT, OrtSessionFactory.mapOptLevel(2))
        assertEquals(OrtSession.SessionOptions.OptLevel.ALL_OPT, OrtSessionFactory.mapOptLevel(99))
        assertEquals(OrtSession.SessionOptions.OptLevel.ALL_OPT, OrtSessionFactory.mapOptLevel(-1))
    }

    @Test
    fun resolveOptimizedCacheFileRejectsUnsafePathsAndBuildsSiblingCache() {
        assertNull(OrtSessionFactory.resolveOptimizedCacheFile(""))
        assertNull(OrtSessionFactory.resolveOptimizedCacheFile("/models/../etc/passwd"))
        assertNull(OrtSessionFactory.resolveOptimizedCacheFile("/models/bad\u0000.onnx"))
        val resolved = OrtSessionFactory.resolveOptimizedCacheFile("/data/models/layout.onnx")
        assertNotNull(resolved)
        assertTrue(resolved!!.path.endsWith("/.ort_opt_cache/layout.onnx.ort120.opt.onnx"))
    }
}
