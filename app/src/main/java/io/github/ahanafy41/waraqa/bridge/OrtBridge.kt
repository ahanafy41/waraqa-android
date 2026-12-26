package io.github.ahanafy41.waraqa.bridge

import ai.onnxruntime.*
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
    @Volatile var activePolicy: MemoryPolicy = MemoryPolicy.AUTO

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
        sessions.values.forEach { evictEntryLocked(it) }
        sessions.clear()
        codec.clearRun()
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
            val ortResult = runSession(activeSession, inputMap, outputNames)
            ortResult.use { result -> extractOutputs(result, outputNames) }
        } finally {
            inputMap.values.forEach { runCatching { it.close() } }
            if (entry.isLayoutRole && memoryGuard.shouldEvictLayoutAfterPage(activePolicy)) {
                evictEntryLocked(entry)
            }
        }
    }

    private fun runSession(session: OrtSession, inputMap: Map<String, OnnxTensor>, outputNames: Array<String>?): OrtSession.Result =
        if (outputNames.isNullOrEmpty()) session.run(inputMap) else session.run(inputMap, outputNames.toCollection(LinkedHashSet()))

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

    private fun createOrtSession(modelPath: String, optionsJson: String, isLayoutRole: Boolean): OrtSession {
        val parsed = runCatching { Json.parseToJsonElement(optionsJson).jsonObject }.getOrNull()
        val intraThreads = minOf(MAX_INTRA_THREADS, maxOf(MIN_INTRA_THREADS, Runtime.getRuntime().availableProcessors() / 2))
        val interThreads = parsed?.get("inter_op_num_threads")?.jsonPrimitive?.intOrNull?.takeIf { it > 0 } ?: 1
        val logLevel = (parsed?.get("log_severity_level")?.jsonPrimitive?.intOrNull ?: DEFAULT_LOG_LEVEL).coerceIn(0, MAX_LOG_LEVEL)
        val optCode = parsed?.get("graph_optimization_level")?.jsonPrimitive?.intOrNull ?: OPT_ALL_CODE
        return OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(intraThreads)
            opts.setInterOpNumThreads(interThreads)
            opts.setSessionLogLevel(OrtLoggingLevel.mapFromInt(logLevel))
            opts.setOptimizationLevel(mapOptLevel(optCode))
            if (memoryGuard.isLowRamTier()) {
                opts.setCPUArenaAllocator(false)
            } else {
                opts.setCPUArenaAllocator(true)
                opts.setMemoryPatternOptimization(isLayoutRole)
            }
            env.createSession(modelPath, opts)
        }
    }

    private fun mapOptLevel(optCode: Int): OrtSession.SessionOptions.OptLevel = when (optCode) {
        0 -> OrtSession.SessionOptions.OptLevel.NO_OPT
        1 -> OrtSession.SessionOptions.OptLevel.BASIC_OPT
        2 -> OrtSession.SessionOptions.OptLevel.EXTENDED_OPT
        else -> OrtSession.SessionOptions.OptLevel.ALL_OPT
    }

    private fun parseShapes(shapesJson: String): List<LongArray> =
        Json.parseToJsonElement(shapesJson).jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive.long }.toLongArray() }

    companion object {
        private const val MIN_INTRA_THREADS = 2
        private const val MAX_INTRA_THREADS = 4
        private const val DEFAULT_LOG_LEVEL = 3
        private const val MAX_LOG_LEVEL = 4
        private const val OPT_ALL_CODE = 99
    }
}
