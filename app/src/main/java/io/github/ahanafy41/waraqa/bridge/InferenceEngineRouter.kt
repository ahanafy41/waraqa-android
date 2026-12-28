package io.github.ahanafy41.waraqa.bridge

import java.util.concurrent.ConcurrentHashMap

class InferenceEngineRouter(
    private val ortBridge: OrtBridge,
    val mnnBridge: MnnBridge = MnnBridge(ortBridge.stageTimer),
) {
    private val mnnSessions = ConcurrentHashMap.newKeySet<Int>()
    @Volatile private var lastSlotIsMnn: Boolean = false

    fun openSession(modelPath: String, optionsJson: String, isLayoutRole: Boolean): Int {
        if (modelPath.endsWith(".mnn", ignoreCase = true) && mnnBridge.isAvailable()) {
            val rawId = mnnBridge.openSession(modelPath, isLayoutRole)
            val taggedId = MNN_ID_OFFSET + rawId
            mnnSessions.add(taggedId)
            return taggedId
        }
        return ortBridge.openSession(modelPath, optionsJson, isLayoutRole)
    }

    fun getMetadataJson(sessionId: Int): String =
        if (sessionId in mnnSessions) mnnBridge.getMetadataJson(sessionId - MNN_ID_OFFSET)
        else ortBridge.getMetadataJson(sessionId)

    fun getInputsJson(sessionId: Int): String =
        if (sessionId in mnnSessions) mnnBridge.getInputsJson(sessionId - MNN_ID_OFFSET)
        else ortBridge.getInputsJson(sessionId)

    fun beginRunInput(slotIndex: Int, byteLength: Int) {
        ortBridge.beginRunInput(slotIndex, byteLength)
        if (mnnBridge.isAvailable()) mnnBridge.beginRunInput(slotIndex, byteLength)
    }

    fun writeRunInputChunk(slotIndex: Int, offset: Int, chunk: ByteArray) {
        ortBridge.writeRunInputChunk(slotIndex, offset, chunk)
        if (mnnBridge.isAvailable()) mnnBridge.writeRunInputChunk(slotIndex, offset, chunk)
    }

    fun readRunOutputChunk(slotIndex: Int, offset: Int, length: Int): ByteArray =
        if (lastSlotIsMnn) mnnBridge.readRunOutputChunk(slotIndex, offset, length)
        else ortBridge.readRunOutputChunk(slotIndex, offset, length)

    fun executeRun(
        sessionId: Int, outputNames: Array<String>?, inputNames: Array<String>, inputDtypes: Array<String>, inputShapesJson: String,
    ): Array<OrtOutputMeta> {
        val isMnn = sessionId in mnnSessions
        lastSlotIsMnn = isMnn
        return if (isMnn) mnnBridge.executeRun(sessionId - MNN_ID_OFFSET, outputNames, inputNames, inputDtypes, inputShapesJson)
        else ortBridge.executeRun(sessionId, outputNames, inputNames, inputDtypes, inputShapesJson)
    }

    fun finishRun() {
        ortBridge.finishRun()
        if (mnnBridge.isAvailable()) mnnBridge.finishRun()
    }

    fun closeSession(sessionId: Int) {
        if (mnnSessions.remove(sessionId)) mnnBridge.closeSession(sessionId - MNN_ID_OFFSET)
        else ortBridge.closeSession(sessionId)
    }

    companion object {
        private const val MNN_ID_OFFSET = 100_000
    }
}
