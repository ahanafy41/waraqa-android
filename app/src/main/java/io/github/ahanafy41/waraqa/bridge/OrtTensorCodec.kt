package io.github.ahanafy41.waraqa.bridge

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class OrtOutputMeta(
    val slotIndex: Int,
    val dtype: String,
    val shape: LongArray,
    val byteLength: Int,
)

class OrtTensorCodec {
    private val inputBuffers: MutableMap<Int, ByteBuffer> = HashMap()
    private val outputBuffers: MutableMap<Int, ByteBuffer> = HashMap()

    fun beginInput(slotIndex: Int, byteLength: Int) {
        require(slotIndex >= 0 && byteLength >= 0) { "Invalid slot $slotIndex or length $byteLength." }
        inputBuffers[slotIndex] = allocateLeBuffer(byteLength)
    }

    fun writeInputChunk(slotIndex: Int, offset: Int, chunk: ByteArray) {
        val target = inputBuffers[slotIndex] ?: error("Input slot $slotIndex was not initialized.")
        require(chunk.size <= MAX_CHUNK_BYTES) { "Chunk size ${chunk.size} exceeds $MAX_CHUNK_BYTES." }
        require(offset >= 0 && offset + chunk.size <= target.capacity()) { "Input chunk out of bounds." }
        val view = target.duplicate()
        view.position(offset)
        view.put(chunk)
    }

    fun buildInputTensor(env: OrtEnvironment, slotIndex: Int, dtype: String, shape: LongArray): OnnxTensor {
        val javaType = toJavaType(dtype)
        val expectedBytes = computeByteLength(shape, dtype)
        val buffer = inputBuffers[slotIndex]
            ?: if (expectedBytes == 0) allocateLeBuffer(0) else error("Missing input buffer for slot $slotIndex.")
        require(buffer.capacity() == expectedBytes) {
            "Input slot $slotIndex length ${buffer.capacity()} != expected $expectedBytes."
        }
        val view = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        view.rewind()
        return OnnxTensor.createTensor(env, view, shape, javaType)
    }

    fun storeOutputTensor(slotIndex: Int, tensor: OnnxTensor): OrtOutputMeta {
        val tensorInfo = tensor.info
        val dtype = toDtypeNameOrNull(tensorInfo.type)
            ?: throw IllegalArgumentException("Unsupported ONNX output type: ${tensorInfo.type}")
        val shape = tensorInfo.shape ?: LongArray(0)
        val expectedBytes = computeByteLength(shape, dtype)
        if (expectedBytes == 0) {
            outputBuffers[slotIndex] = allocateLeBuffer(0)
            return OrtOutputMeta(slotIndex, dtype, shape, 0)
        }
        val sourceView = tensor.byteBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        sourceView.rewind()
        sourceView.limit(expectedBytes)
        val copied = allocateLeBuffer(expectedBytes)
        copied.put(sourceView)
        copied.rewind()
        outputBuffers[slotIndex] = copied
        return OrtOutputMeta(slotIndex, dtype, shape, expectedBytes)
    }

    fun readOutputChunk(slotIndex: Int, offset: Int, length: Int): ByteArray {
        val source = outputBuffers[slotIndex] ?: error("Output slot $slotIndex is not available.")
        require(offset >= 0 && length >= 0 && length <= MAX_CHUNK_BYTES) { "Invalid output chunk request." }
        if (length == 0 || offset >= source.capacity()) {
            return ByteArray(0)
        }
        val chunk = ByteArray(minOf(length, source.capacity() - offset))
        val view = source.duplicate()
        view.position(offset)
        view.get(chunk)
        return chunk
    }

    fun clearRun() {
        inputBuffers.clear()
        outputBuffers.clear()
    }

    internal fun copyInputBytes(slotIndex: Int): ByteArray {
        val source = inputBuffers[slotIndex] ?: error("Input slot $slotIndex is not initialized.")
        val bytes = ByteArray(source.capacity())
        val view = source.duplicate()
        view.rewind()
        view.get(bytes)
        return bytes
    }

    internal fun storeOutputBytes(slotIndex: Int, dtype: String, shape: LongArray, rawBytes: ByteArray): OrtOutputMeta {
        val expectedBytes = computeByteLength(shape, dtype)
        require(rawBytes.size == expectedBytes) { "Output byte length mismatch." }
        val buffer = allocateLeBuffer(expectedBytes)
        if (expectedBytes > 0) {
            buffer.put(rawBytes)
            buffer.rewind()
        }
        outputBuffers[slotIndex] = buffer
        return OrtOutputMeta(slotIndex, dtype, shape, expectedBytes)
    }

    fun toDtypeNameOrNull(javaType: OnnxJavaType): String? = when (javaType) {
        OnnxJavaType.FLOAT -> "float32"
        OnnxJavaType.INT64 -> "int64"
        OnnxJavaType.INT32 -> "int32"
        OnnxJavaType.UINT8 -> "uint8"
        OnnxJavaType.BOOL -> "bool"
        OnnxJavaType.FLOAT16 -> "float16"
        else -> null
    }

    private fun toJavaType(dtype: String): OnnxJavaType = when (dtype) {
        "float32" -> OnnxJavaType.FLOAT
        "int64" -> OnnxJavaType.INT64
        "int32" -> OnnxJavaType.INT32
        "uint8" -> OnnxJavaType.UINT8
        "bool" -> OnnxJavaType.BOOL
        "float16" -> OnnxJavaType.FLOAT16
        else -> throw IllegalArgumentException("Unsupported ONNX input dtype: $dtype")
    }

    private fun computeByteLength(shape: LongArray, dtype: String): Int {
        val itemSize = DTYPE_SIZES[dtype] ?: throw IllegalArgumentException("Unsupported dtype: $dtype")
        var totalElements = 1L
        for (dim in shape) {
            require(dim >= 0L) { "Negative tensor dimension: $dim" }
            totalElements = Math.multiplyExact(totalElements, dim)
        }
        return Math.toIntExact(Math.multiplyExact(totalElements, itemSize.toLong()))
    }

    private fun allocateLeBuffer(size: Int): ByteBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.LITTLE_ENDIAN)

    companion object {
        const val MAX_CHUNK_BYTES: Int = 524_288
        private val DTYPE_SIZES: Map<String, Int> = mapOf(
            "float32" to 4, "int64" to 8, "int32" to 4, "uint8" to 1, "bool" to 1, "float16" to 2,
        )
    }
}
