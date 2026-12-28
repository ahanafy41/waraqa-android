package io.github.ahanafy41.waraqa.bridge

import io.github.ahanafy41.waraqa.domain.ExecutionProviderMode
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

private data class MnnEntry(val modelPath: String, val isLayoutRole: Boolean, var handle: Long)

class MnnBridge(private val stageTimer: OrtStageTimer = OrtStageTimer()) {
    private val lock = ReentrantReadWriteLock()
    private val entries = LinkedHashMap<Int, MnnEntry>()
    private val codec = OrtTensorCodec()
    private var nextId = 1
    private var configuredThreads = 4
    private var activeMode = ExecutionProviderMode.MNN_CPU_FP16

    fun isAvailable(): Boolean = MnnNativeLib.isLoaded

    fun applyConfig(threads: Int, mode: ExecutionProviderMode) = lock.write {
        val safeThreads = if (threads <= 0) 4 else threads.coerceIn(1, 8)
        if (safeThreads == configuredThreads && mode == activeMode) return@write
        configuredThreads = safeThreads
        activeMode = mode
        entries.values.forEach(::evictLocked)
    }

    fun openSession(modelPath: String, isLayoutRole: Boolean): Int {
        require(MnnNativeLib.isLoaded) { "MNN native library is not loaded." }
        require(modelPath.isNotBlank() && !modelPath.contains('\u0000') && !modelPath.contains("..")) { "Invalid MNN model path." }
        return lock.write {
            val handle = openNative(modelPath)
            val id = nextId++
            entries[id] = MnnEntry(modelPath, isLayoutRole, handle)
            id
        }
    }

    fun getMetadataJson(sessionId: Int): String = lock.read {
        val entry = entries[sessionId] ?: error("Unknown MNN session: $sessionId")
        val sidecar = File(entry.modelPath.removeSuffix(".mnn") + ".meta.json")
        if (sidecar.isFile) runCatching { sidecar.readText(Charsets.UTF_8) }.getOrDefault("{}") else "{}"
    }

    fun getInputsJson(sessionId: Int): String = lock.write {
        MnnNativeLib.nativeGetInputsJson(ensureHandleLocked(entries[sessionId] ?: error("Unknown MNN session: $sessionId")))
    }

    fun beginRunInput(slotIndex: Int, byteLength: Int) = lock.write { codec.beginInput(slotIndex, byteLength) }
    fun writeRunInputChunk(slotIndex: Int, offset: Int, chunk: ByteArray) = lock.write { codec.writeInputChunk(slotIndex, offset, chunk) }
    fun readRunOutputChunk(slotIndex: Int, offset: Int, length: Int): ByteArray = lock.read { codec.readOutputChunk(slotIndex, offset, length) }
    fun finishRun() = lock.write { codec.clearRun() }
    fun closeSession(sessionId: Int) = lock.write { entries.remove(sessionId)?.let(::evictLocked) }
    fun closeAll() = lock.write { entries.values.forEach(::evictLocked); entries.clear(); codec.releaseAllBuffers() }

    fun executeRun(
        sessionId: Int, outputNames: Array<String>?, inputNames: Array<String>, inputDtypes: Array<String>, inputShapesJson: String,
    ): Array<OrtOutputMeta> = lock.write {
        val entry = entries[sessionId] ?: error("Unknown MNN session: $sessionId")
        val handle = ensureHandleLocked(entry)
        val shapes = Json.parseToJsonElement(inputShapesJson).jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.long.toInt() }.toIntArray() }
        for (i in inputNames.indices) MnnNativeLib.nativePrepareInput(handle, inputNames[i], shapes[i])
        MnnNativeLib.nativeResizeSession(handle)
        for (i in inputNames.indices) copyInputToMnn(handle, i, inputNames[i], inputDtypes[i], shapes[i])
        val startNs = System.nanoTime()
        val rc = MnnNativeLib.nativeRun(handle)
        stageTimer.recordRun(entry.modelPath, (System.nanoTime() - startNs) / 1_000_000L)
        check(rc == 0) { "MNN runSession failed with code $rc" }
        val resolvedOutputs = outputNames ?: resolveOrderedOutputNames(handle, entry.modelPath)
        collectOutputs(handle, resolvedOutputs)
    }

    private fun resolveOrderedOutputNames(handle: Long, modelPath: String): Array<String> {
        val raw = MnnNativeLib.nativeGetOutputNames(handle)
        return orderOutputNames(raw)
    }

    private fun copyInputToMnn(handle: Long, slot: Int, name: String, dtype: String, shape: IntArray) {
        val raw = codec.copyInputBytes(slot)
        if (dtype == "int64") {
            val int64Buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
            val outBuf = ByteBuffer.allocateDirect(int64Buf.remaining() * 4).order(ByteOrder.LITTLE_ENDIAN)
            while (int64Buf.hasRemaining()) outBuf.putInt(int64Buf.get().toInt())
            check(MnnNativeLib.nativeCopyInput(handle, name, shape, 1, outBuf, outBuf.capacity()) == 0) { "MNN int32 input copy failed." }
            return
        }
        val code = if (dtype == "int32") 1 else if (dtype == "uint8") 2 else 0
        val buf = ByteBuffer.allocateDirect(raw.size).order(ByteOrder.LITTLE_ENDIAN).apply { put(raw); rewind() }
        check(MnnNativeLib.nativeCopyInput(handle, name, shape, code, buf, raw.size) == 0) { "MNN input copy failed." }
    }

    private fun collectOutputs(handle: Long, names: Array<String>): Array<OrtOutputMeta> =
        Array(names.size) { idx ->
            val meta = MnnNativeLib.nativeGetOutputMeta(handle, names[idx]) ?: error("Missing MNN output: ${names[idx]}")
            val dtypeCode = meta[0]
            val shape = LongArray(meta[1]) { d -> meta[d + 2].toLong() }
            val count = shape.fold(1) { acc, v -> acc * v.toInt() }
            val outBytes = count * if (dtypeCode == 2) 1 else 4
            val direct = ByteBuffer.allocateDirect(outBytes).order(ByteOrder.LITTLE_ENDIAN)
            check(MnnNativeLib.nativeCopyOutput(handle, names[idx], direct, outBytes) == 0) { "MNN output copy failed." }
            direct.rewind()
            val targetArr = ByteArray(outBytes).also { direct.get(it) }
            val dtypeName = if (dtypeCode == 1) "int32" else if (dtypeCode == 2) "uint8" else "float32"
            codec.storeOutputBytes(idx, dtypeName, shape, targetArr)
        }

    private fun openNative(modelPath: String): Long {
        val fwd = when (activeMode) {
            ExecutionProviderMode.MNN_OPENCL_GPU -> MnnNativeLib.FORWARD_OPENCL
            ExecutionProviderMode.MNN_VULKAN_GPU -> MnnNativeLib.FORWARD_VULKAN
            else -> MnnNativeLib.FORWARD_CPU
        }
        val handle = MnnNativeLib.nativeOpen(modelPath, fwd, configuredThreads, true)
        check(handle != 0L) { "Failed to open MNN model: $modelPath" }
        val actual = MnnNativeLib.nativeActualBackend(handle)
        val label = if (actual == MnnNativeLib.FORWARD_OPENCL) "MNN_CL" else if (actual == MnnNativeLib.FORWARD_VULKAN) "MNN_VK" else "MNN_CPU"
        stageTimer.setActiveProvider(label)
        return handle
    }

    private fun ensureHandleLocked(entry: MnnEntry): Long =
        if (entry.handle != 0L) entry.handle else openNative(entry.modelPath).also { entry.handle = it }

    private fun evictLocked(entry: MnnEntry) {
        if (entry.handle != 0L) MnnNativeLib.nativeClose(entry.handle)
        entry.handle = 0L
    }

    companion object {
        internal fun orderOutputNames(rawNames: Array<String>): Array<String> {
            val byName = rawNames.toSet()
            if ("logprobs" in byName && "lengths" in byName && rawNames.size == 2) {
                return arrayOf("logprobs", "lengths")
            }
            return rawNames
        }
    }
}
