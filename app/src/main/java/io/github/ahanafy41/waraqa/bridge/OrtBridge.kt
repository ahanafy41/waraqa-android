package io.github.ahanafy41.waraqa.bridge

import ai.onnxruntime.*
import io.github.ahanafy41.waraqa.domain.ExecutionProviderMode
import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlinx.serialization.json.*

private data class SessionEntry(val modelPath: String, val optionsJson: String, val isLayoutRole: Boolean, var session: OrtSession?)

class OrtBridge(private val memoryGuard: MemoryGuard, private val codec: OrtTensorCodec = OrtTensorCodec()) {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val registryLock = ReentrantReadWriteLock()
    private val sessions: MutableMap<Int, SessionEntry> = LinkedHashMap()
    private var nextSessionId: Int = 1
    private var configuredIntraOpThreads: Int = 0
    private var activeProviderMode: ExecutionProviderMode = ExecutionProviderMode.CPU_MLAS
    val stageTimer: OrtStageTimer = OrtStageTimer()
    val mnnBridge: MnnBridge = MnnBridge(stageTimer, codec, registryLock)
    @Volatile var activePolicy: MemoryPolicy = MemoryPolicy.AUTO

    fun applyThreadConfig(threads: Int) = applyEngineConfig(threads, activeProviderMode)

    fun applyEngineConfig(threads: Int, providerMode: ExecutionProviderMode) = registryLock.write {
        val normalized = threads.coerceAtLeast(0)
        mnnBridge.applyConfig(normalized, providerMode)
        if (normalized == configuredIntraOpThreads && providerMode == activeProviderMode) return@write
        configuredIntraOpThreads = normalized
        activeProviderMode = providerMode
        sessions.values.forEach { evictEntryLocked(it) }
    }

    fun openSession(modelPath: String, optionsJson: String, isLayoutRole: Boolean): Int {
        require(modelPath.isNotBlank() && !modelPath.contains('\u0000') && !modelPath.contains("..")) { "Invalid ONNX model path." }
        return registryLock.write {
            val session = createOrtSession(modelPath, optionsJson, isLayoutRole)
            val sessionId = nextSessionId++
            sessions[sessionId] = SessionEntry(modelPath, optionsJson, isLayoutRole, session)
            sessionId
        }
    }

    fun getMetadataJson(sessionId: Int): String = registryLock.write {
        val customMeta = ensureSessionLocked(sessionId).metadata.customMetadata
        buildJsonObject { customMeta.forEach { (key, value) -> put(key, value) } }.toString()
    }

    fun getInputsJson(sessionId: Int): String = registryLock.write {
        val activeSession = ensureSessionLocked(sessionId)
        buildJsonArray {
            activeSession.inputInfo.forEach { (name, nodeInfo) ->
                val tensorInfo = nodeInfo.info as? TensorInfo
                addJsonObject {
                    put("name", name)
                    putJsonArray("shape") { tensorInfo?.shape?.forEach { add(it) } }
                    val dtypeLabel = tensorInfo?.type?.let { type ->
                        if (type == OnnxJavaType.FLOAT) "float" else (codec.toDtypeNameOrNull(type) ?: type.name.lowercase())
                    }
                    put("type", if (dtypeLabel != null) "tensor($dtypeLabel)" else "")
                }
            }
        }.toString()
    }

    fun beginRunInput(slotIndex: Int, byteLength: Int) = registryLock.write { codec.beginInput(slotIndex, byteLength) }
    fun writeRunInputChunk(slotIndex: Int, offset: Int, chunk: ByteArray) = registryLock.write { codec.writeInputChunk(slotIndex, offset, chunk) }
    fun readRunOutputChunk(slotIndex: Int, offset: Int, length: Int): ByteArray = registryLock.read { codec.readOutputChunk(slotIndex, offset, length) }
    fun finishRun() = registryLock.write { codec.clearRun() }
    fun releaseLayoutSession() = registryLock.write { sessions.values.filter { it.isLayoutRole }.forEach { evictEntryLocked(it) } }
    fun closeSession(sessionId: Int) = registryLock.write { sessions.remove(sessionId)?.let { evictEntryLocked(it) } }

    fun closeAll() = registryLock.write {
        mnnBridge.closeAll()
        sessions.values.forEach { evictEntryLocked(it) }
        sessions.clear()
        codec.releaseAllBuffers()
    }

    fun executeRun(
        sessionId: Int, outputNames: Array<String>?, inputNames: Array<String>, inputDtypes: Array<String>, inputShapesJson: String,
    ): Array<OrtOutputMeta> = registryLock.write {
        val entry = sessions[sessionId] ?: error("Unknown ONNX session: $sessionId")
        val shapes = parseShapes(inputShapesJson)
        require(inputNames.size == inputDtypes.size && inputNames.size == shapes.size) { "Input metadata mismatch." }
        val activeSession = ensureEntrySessionLocked(entry)
        val inputMap = LinkedHashMap<String, OnnxTensor>(inputNames.size)
        try {
            for (idx in inputNames.indices) {
                inputMap[inputNames[idx]] = codec.buildInputTensor(env, idx, inputDtypes[idx], shapes[idx])
            }
            val runStartNs = System.nanoTime()
            val ortResult = OrtSessionFactory.runSession(activeSession, inputMap, outputNames, shrinkArena = entry.isLayoutRole)
            stageTimer.recordRun(entry.modelPath, (System.nanoTime() - runStartNs) / 1_000_000L)
            ortResult.use { result -> extractOutputs(result, outputNames) }
        } finally {
            inputMap.values.forEach { runCatching { it.close() } }
            if (entry.isLayoutRole && memoryGuard.shouldEvictLayoutAfterPage(activePolicy)) {
                evictEntryLocked(entry)
            }
        }
    }

    private fun extractOutputs(result: OrtSession.Result, outputNames: Array<String>?): Array<OrtOutputMeta> {
        if (outputNames.isNullOrEmpty()) {
            return Array(result.size()) { idx -> codec.storeOutputTensor(idx, result.get(idx) as OnnxTensor) }
        }
        return Array(outputNames.size) { idx ->
            val tensor = result.get(outputNames[idx]).orElseThrow { IllegalStateException("Missing output: ${outputNames[idx]}") } as OnnxTensor
            codec.storeOutputTensor(idx, tensor)
        }
    }

    private fun ensureSessionLocked(sessionId: Int): OrtSession =
        ensureEntrySessionLocked(sessions[sessionId] ?: error("Unknown ONNX session: $sessionId"))

    private fun ensureEntrySessionLocked(entry: SessionEntry): OrtSession =
        entry.session ?: createOrtSession(entry.modelPath, entry.optionsJson, entry.isLayoutRole).also { entry.session = it }

    private fun evictEntryLocked(entry: SessionEntry) {
        entry.session?.let { runCatching { it.close() } }
        entry.session = null
    }

    private fun createOrtSession(modelPath: String, optionsJson: String, isLayoutRole: Boolean): OrtSession =
        OrtSessionFactory.createSession(env, modelPath, optionsJson, configuredIntraOpThreads, activeProviderMode, isLayoutRole, stageTimer::setActiveProvider)

    private fun parseShapes(shapesJson: String): List<LongArray> =
        Json.parseToJsonElement(shapesJson).jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.long }.toLongArray() }
}
