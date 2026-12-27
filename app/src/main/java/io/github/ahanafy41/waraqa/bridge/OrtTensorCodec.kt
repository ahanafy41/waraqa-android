package io.github.ahanafy41.waraqa.bridge

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class OrtOutputMeta(val slotIndex: Int, val dtype: String, val shape: LongArray, val byteLength: Int)

class OrtTensorCodec {
    private val pooledInputs: MutableMap<Int, ByteBuffer> = HashMap()
    private val pooledOutputs: MutableMap<Int, ByteBuffer> = HashMap()
    private val activeInputSizes: MutableMap<Int, Int> = HashMap()
    private val activeOutputSizes: MutableMap<Int, Int> = HashMap()

    fun beginInput(slotIndex: Int, byteLength: Int) {
        require(slotIndex >= 0 && byteLength >= 0) { "Invalid slot $slotIndex or length $byteLength." }
        acquireBuffer(pooledInputs, slotIndex, byteLength)
        activeInputSizes[slotIndex] = byteLength
    }

    fun writeInputChunk(slotIndex: Int, offset: Int, chunk: ByteArray) {
        val activeSize = activeInputSizes[slotIndex] ?: error("Input slot $slotIndex was not initialized.")
        val target = pooledInputs[slotIndex] ?: error("Input slot $slotIndex buffer is missing.")
        require(chunk.size <= MAX_CHUNK_BYTES) { "Chunk size ${chunk.size} exceeds $MAX_CHUNK_BYTES." }
        require(offset in 0..activeSize && chunk.size <= activeSize - offset) { "Input chunk out of bounds." }
        val view = target.duplicate()
        view.position(offset)
        view.put(chunk)
    }

    fun buildInputTensor(env: OrtEnvironment, slotIndex: Int, dtype: String, shape: LongArray): OnnxTensor {
        val javaType = toJavaType(dtype)
        val expectedBytes = computeByteLength(shape, dtype)
        val activeSize = activeInputSizes[slotIndex] ?: if (expectedBytes == 0) 0 else error("Missing input buffer for slot $slotIndex.")
        require(activeSize == expectedBytes) { "Input slot $slotIndex length $activeSize != expected $expectedBytes." }
        val backing = if (expectedBytes == 0) ByteBuffer.allocateDirect(0) else pooledInputs[slotIndex] ?: error("Missing input buffer for slot $slotIndex.")
        val view = backing.duplicate()
        view.position(0)
        view.limit(expectedBytes)
        return OnnxTensor.createTensor(env, view.slice().order(ByteOrder.LITTLE_ENDIAN), shape, javaType)
    }

    fun storeOutputTensor(slotIndex: Int, tensor: OnnxTensor): OrtOutputMeta {
        val tensorInfo = tensor.info
        val dtype = toDtypeNameOrNull(tensorInfo.type) ?: throw IllegalArgumentException("Unsupported ONNX output type: ${tensorInfo.type}")
        val shape = tensorInfo.shape ?: LongArray(0)
        val expectedBytes = computeByteLength(shape, dtype)
        val target = acquireBuffer(pooledOutputs, slotIndex, expectedBytes)
        if (expectedBytes > 0) {
            val sourceView = tensor.byteBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            sourceView.rewind()
            sourceView.limit(expectedBytes)
            target.duplicate().apply { clear() }.put(sourceView)
        }
        activeOutputSizes[slotIndex] = expectedBytes
        return OrtOutputMeta(slotIndex, dtype, shape, expectedBytes)
    }

    fun readOutputChunk(slotIndex: Int, offset: Int, length: Int): ByteArray {
        val activeSize = activeOutputSizes[slotIndex] ?: error("Output slot $slotIndex is not available.")
        val source = pooledOutputs[slotIndex] ?: error("Output slot $slotIndex buffer is missing.")
        require(offset >= 0 && length >= 0 && length <= MAX_CHUNK_BYTES) { "Invalid output chunk request." }
        if (length == 0 || offset >= activeSize) return ByteArray(0)
        val chunk = ByteArray(minOf(length, activeSize - offset))
        val view = source.duplicate()
        view.position(offset)
        view.get(chunk)
        return chunk
    }

    fun clearRun() {
        activeInputSizes.clear()
        activeOutputSizes.clear()
        trimPool(pooledInputs)
        trimPool(pooledOutputs)
    }

    fun releaseAllBuffers() {
        activeInputSizes.clear()
        activeOutputSizes.clear()
        pooledInputs.clear()
        pooledOutputs.clear()
    }

    internal fun pooledInputRef(slotIndex: Int): ByteBuffer? = pooledInputs[slotIndex]
    internal fun pooledOutputRef(slotIndex: Int): ByteBuffer? = pooledOutputs[slotIndex]

    internal fun copyInputBytes(slotIndex: Int): ByteArray {
        val activeSize = activeInputSizes[slotIndex] ?: error("Input slot $slotIndex is not initialized.")
        val source = pooledInputs[slotIndex] ?: error("Input slot $slotIndex buffer is missing.")
        val bytes = ByteArray(activeSize)
        val view = source.duplicate()
        view.position(0)
        view.get(bytes)
        return bytes
    }

    internal fun storeOutputBytes(slotIndex: Int, dtype: String, shape: LongArray, rawBytes: ByteArray): OrtOutputMeta {
        val expectedBytes = computeByteLength(shape, dtype)
        require(rawBytes.size == expectedBytes) { "Output byte length mismatch." }
        val target = acquireBuffer(pooledOutputs, slotIndex, expectedBytes)
        if (expectedBytes > 0) target.duplicate().apply { clear() }.put(rawBytes)
        activeOutputSizes[slotIndex] = expectedBytes
        return OrtOutputMeta(slotIndex, dtype, shape, expectedBytes)
    }

    fun toDtypeNameOrNull(javaType: OnnxJavaType): String? =
        DTYPE_SPECS.entries.firstOrNull { it.value.first == javaType }?.key

    private fun toJavaType(dtype: String): OnnxJavaType =
        DTYPE_SPECS[dtype]?.first ?: throw IllegalArgumentException("Unsupported ONNX input dtype: $dtype")

    private fun computeByteLength(shape: LongArray, dtype: String): Int {
        val itemSize = DTYPE_SPECS[dtype]?.second ?: throw IllegalArgumentException("Unsupported dtype: $dtype")
        var totalElements = 1L
        for (dim in shape) {
            require(dim >= 0L) { "Negative tensor dimension: $dim" }
            totalElements = Math.multiplyExact(totalElements, dim)
        }
        return Math.toIntExact(Math.multiplyExact(totalElements, itemSize.toLong()))
    }

    private fun acquireBuffer(pool: MutableMap<Int, ByteBuffer>, slotIndex: Int, requiredBytes: Int): ByteBuffer =
        pool[slotIndex]?.takeIf { it.capacity() >= requiredBytes }
            ?: ByteBuffer.allocateDirect(requiredBytes).order(ByteOrder.LITTLE_ENDIAN).also { pool[slotIndex] = it }

    private fun trimPool(pool: MutableMap<Int, ByteBuffer>) =
        pool.entries.removeAll { (slot, buf) -> slot >= MAX_POOLED_SLOTS || buf.capacity() > MAX_POOLED_BYTES }

    companion object {
        const val MAX_CHUNK_BYTES: Int = 4_194_304
        private const val MAX_POOLED_BYTES: Int = 8 * 1024 * 1024
        private const val MAX_POOLED_SLOTS: Int = 4
        private val DTYPE_SPECS: Map<String, Pair<OnnxJavaType, Int>> = mapOf(
            "float32" to (OnnxJavaType.FLOAT to 4),
            "int64" to (OnnxJavaType.INT64 to 8),
            "int32" to (OnnxJavaType.INT32 to 4),
            "uint8" to (OnnxJavaType.UINT8 to 1),
            "bool" to (OnnxJavaType.BOOL to 1),
            "float16" to (OnnxJavaType.FLOAT16 to 2),
        )
    }
}
