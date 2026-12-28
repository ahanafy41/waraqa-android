package io.github.ahanafy41.waraqa.bridge

import java.nio.ByteBuffer

object MnnNativeLib {
    const val FORWARD_CPU = 0
    const val FORWARD_OPENCL = 3
    const val FORWARD_VULKAN = 7

    val isLoaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("MNN")
            runCatching { System.loadLibrary("MNN_CL") }
            runCatching { System.loadLibrary("MNN_Vulkan") }
            System.loadLibrary("waraqa_mnn")
            true
        }.getOrDefault(false)
    }

    @JvmStatic external fun nativeOpen(modelPath: String, forwardType: Int, numThreads: Int, lowPrec: Boolean): Long
    @JvmStatic external fun nativeActualBackend(handle: Long): Int
    @JvmStatic external fun nativeGetInputsJson(handle: Long): String
    @JvmStatic external fun nativePrepareInput(handle: Long, name: String, shape: IntArray)
    @JvmStatic external fun nativeResizeSession(handle: Long)
    @JvmStatic external fun nativeCopyInput(handle: Long, name: String, shape: IntArray, dtypeCode: Int, buffer: ByteBuffer, byteLen: Int): Int
    @JvmStatic external fun nativeRun(handle: Long): Int
    @JvmStatic external fun nativeGetOutputNames(handle: Long): Array<String>
    @JvmStatic external fun nativeGetOutputMeta(handle: Long, name: String): IntArray?
    @JvmStatic external fun nativeCopyOutput(handle: Long, name: String, buffer: ByteBuffer, byteLen: Int): Int
    @JvmStatic external fun nativeClose(handle: Long)
}
