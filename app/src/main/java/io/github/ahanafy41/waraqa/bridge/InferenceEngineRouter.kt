package io.github.ahanafy41.waraqa.bridge

import java.util.concurrent.ConcurrentHashMap

class InferenceEngineRouter(
    private val ortBridge: OrtBridge,
    val mnnBridge: MnnBridge = ortBridge.mnnBridge,
) {
    private val mnnSessions = ConcurrentHashMap.newKeySet<Int>()

    @Volatile
    private var lastSlotIsMnn: Boolean = false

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
        if (isMnnSession(sessionId)) {
            mnnBridge.getMetadataJson(sessionId - MNN_ID_OFFSET)
        } else {
            ortBridge.getMetadataJson(sessionId)
        }

    fun getInputsJson(sessionId: Int): String =
        if (isMnnSession(sessionId)) {
            mnnBridge.getInputsJson(sessionId - MNN_ID_OFFSET)
        } else {
            ortBridge.getInputsJson(sessionId)
        }

    fun beginRunInput(slotIndex: Int, byteLength: Int) {
        ortBridge.beginRunInput(slotIndex, byteLength)
    }

    fun writeRunInputChunk(slotIndex: Int, offset: Int, chunk: ByteArray) {
        ortBridge.writeRunInputChunk(slotIndex, offset, chunk)
    }

    fun readRunOutputChunk(slotIndex: Int, offset: Int, length: Int): ByteArray =
        if (lastSlotIsMnn) {
            mnnBridge.readRunOutputChunk(slotIndex, offset, length)
        } else {
            ortBridge.readRunOutputChunk(slotIndex, offset, length)
        }

    fun executeRun(
        sessionId: Int,
        outputNames: Array<String>?,
        inputNames: Array<String>,
        inputDtypes: Array<String>,
        inputShapesJson: String,
    ): Array<OrtOutputMeta> {
        val isMnn = isMnnSession(sessionId)
        lastSlotIsMnn = isMnn
        return if (isMnn) {
            mnnBridge.executeRun(sessionId - MNN_ID_OFFSET, outputNames, inputNames, inputDtypes, inputShapesJson)
        } else {
            ortBridge.executeRun(sessionId, outputNames, inputNames, inputDtypes, inputShapesJson)
        }
    }

    fun finishRun() {
        ortBridge.finishRun()
    }

    fun closeSession(sessionId: Int) {
        if (mnnSessions.remove(sessionId) || sessionId >= MNN_ID_OFFSET) {
            mnnBridge.closeSession(sessionId - MNN_ID_OFFSET)
        } else {
            ortBridge.closeSession(sessionId)
        }
    }

    private fun isMnnSession(sessionId: Int): Boolean =
        sessionId in mnnSessions || sessionId >= MNN_ID_OFFSET

    companion object {
        const val MNN_ID_OFFSET = 100_000
    }
}
