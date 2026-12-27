package io.github.ahanafy41.waraqa.bridge

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object OrtSessionFactory {
    private const val MIN_INTRA_THREADS = 2
    private const val MAX_INTRA_THREADS = 6
    private const val RESERVED_UI_CORES = 2
    private const val DEFAULT_INTER_THREADS = 1
    private const val MIN_LOG_LEVEL = 0
    private const val DEFAULT_LOG_LEVEL = 3
    private const val MAX_LOG_LEVEL = 4
    private const val OPT_NO_CODE = 0
    private const val OPT_BASIC_CODE = 1
    private const val OPT_EXTENDED_CODE = 2
    private const val OPT_DEFAULT_CODE = 99
    private const val KEY_LOG_SEVERITY = "log_severity_level"
    private const val KEY_GRAPH_OPT = "graph_optimization_level"
    private const val CFG_ALLOW_SPINNING = "session.intra_op.allow_spinning"
    private const val CFG_DENORMAL_ZERO = "session.set_denormal_as_zero"
    private const val CFG_ARENA_SHRINKAGE = "memory.enable_memory_arena_shrinkage"
    private const val VALUE_DISABLED = "0"
    private const val VALUE_ENABLED = "1"
    private const val ARENA_SHRINK_CPU = "cpu:0"

    fun computeIntraOpThreads(availableCores: Int = Runtime.getRuntime().availableProcessors()): Int =
        minOf(MAX_INTRA_THREADS, maxOf(MIN_INTRA_THREADS, availableCores - RESERVED_UI_CORES))

    fun mapOptLevel(optCode: Int): OrtSession.SessionOptions.OptLevel = when (optCode) {
        OPT_NO_CODE -> OrtSession.SessionOptions.OptLevel.NO_OPT
        OPT_BASIC_CODE -> OrtSession.SessionOptions.OptLevel.BASIC_OPT
        OPT_EXTENDED_CODE -> OrtSession.SessionOptions.OptLevel.EXTENDED_OPT
        else -> OrtSession.SessionOptions.OptLevel.ALL_OPT
    }

    fun createSession(env: OrtEnvironment, modelPath: String, optionsJson: String): OrtSession {
        val parsed = runCatching { Json.parseToJsonElement(optionsJson).jsonObject }.getOrNull()
        val rawLogLevel = parsed?.get(KEY_LOG_SEVERITY)?.jsonPrimitive?.intOrNull ?: DEFAULT_LOG_LEVEL
        val logLevel = rawLogLevel.coerceIn(MIN_LOG_LEVEL, MAX_LOG_LEVEL)
        val optCode = parsed?.get(KEY_GRAPH_OPT)?.jsonPrimitive?.intOrNull ?: OPT_DEFAULT_CODE
        return OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(computeIntraOpThreads())
            opts.setInterOpNumThreads(DEFAULT_INTER_THREADS)
            opts.setSessionLogLevel(OrtLoggingLevel.mapFromInt(logLevel))
            opts.setOptimizationLevel(mapOptLevel(optCode))
            opts.setCPUArenaAllocator(true)
            opts.setMemoryPatternOptimization(false)
            opts.addConfigEntry(CFG_ALLOW_SPINNING, VALUE_DISABLED)
            opts.addConfigEntry(CFG_DENORMAL_ZERO, VALUE_ENABLED)
            env.createSession(modelPath, opts)
        }
    }

    fun runSession(
        session: OrtSession,
        inputMap: Map<String, OnnxTensor>,
        outputNames: Array<String>?,
        shrinkArena: Boolean,
    ): OrtSession.Result {
        if (!shrinkArena) {
            return if (outputNames.isNullOrEmpty()) {
                session.run(inputMap)
            } else {
                session.run(inputMap, outputNames.toCollection(LinkedHashSet()))
            }
        }
        return OrtSession.RunOptions().use { runOpts ->
            runOpts.addRunConfigEntry(CFG_ARENA_SHRINKAGE, ARENA_SHRINK_CPU)
            if (outputNames.isNullOrEmpty()) {
                session.run(inputMap, runOpts)
            } else {
                session.run(inputMap, outputNames.toCollection(LinkedHashSet()), runOpts)
            }
        }
    }
}
