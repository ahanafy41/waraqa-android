package io.github.ahanafy41.waraqa.bridge

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import io.github.ahanafy41.waraqa.domain.ExecutionProviderMode
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object OrtSessionFactory {
    private const val MIN_INTRA_THREADS = 2
    private const val MAX_INTRA_THREADS = 4
    private const val CORE_DIVISOR = 2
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
    private const val OPT_CACHE_DIR = ".ort_opt_cache"
    private const val OPT_CACHE_SUFFIX = ".ort123.opt.onnx"

    fun computeIntraOpThreads(
        availableCores: Int = Runtime.getRuntime().availableProcessors(),
        configuredThreads: Int = 0,
    ): Int {
        val safeCores = availableCores.coerceAtLeast(1)
        if (configuredThreads > 0) return configuredThreads.coerceIn(1, safeCores)
        return minOf(MAX_INTRA_THREADS, maxOf(MIN_INTRA_THREADS, safeCores / CORE_DIVISOR))
    }

    fun mapOptLevel(optCode: Int): OrtSession.SessionOptions.OptLevel = when (optCode) {
        OPT_NO_CODE -> OrtSession.SessionOptions.OptLevel.NO_OPT
        OPT_BASIC_CODE -> OrtSession.SessionOptions.OptLevel.BASIC_OPT
        OPT_EXTENDED_CODE -> OrtSession.SessionOptions.OptLevel.EXTENDED_OPT
        else -> OrtSession.SessionOptions.OptLevel.ALL_OPT
    }

    internal fun resolveOptimizedCacheFile(modelPath: String): File? {
        if (modelPath.isBlank() || modelPath.contains('\u0000') || modelPath.contains("..")) return null
        val sourceFile = File(modelPath)
        val parentDir = sourceFile.parentFile ?: return null
        val cacheDir = File(parentDir, OPT_CACHE_DIR)
        val candidate = File(cacheDir, "${sourceFile.name}$OPT_CACHE_SUFFIX")
        return runCatching { PathSanitizer.requireInsideDir(cacheDir, candidate) }.getOrNull()
    }

    fun createSession(
        env: OrtEnvironment,
        modelPath: String,
        optionsJson: String,
        configuredThreads: Int = 0,
        providerMode: ExecutionProviderMode = ExecutionProviderMode.CPU_MLAS,
        isLayoutRole: Boolean = false,
        onProviderSelected: (String) -> Unit = {},
    ): OrtSession {
        val parsed = runCatching { Json.parseToJsonElement(optionsJson).jsonObject }.getOrNull()
        val logLevel = (parsed?.get(KEY_LOG_SEVERITY)?.jsonPrimitive?.intOrNull ?: DEFAULT_LOG_LEVEL).coerceIn(MIN_LOG_LEVEL, MAX_LOG_LEVEL)
        val optLevel = mapOptLevel(parsed?.get(KEY_GRAPH_OPT)?.jsonPrimitive?.intOrNull ?: OPT_DEFAULT_CODE)
        if (OrtProviderConfigurator.shouldUseNonCpuProvider(providerMode, isLayoutRole)) {
            runCatching {
                return openConfiguredSession(env, modelPath, logLevel, optLevel, null, configuredThreads, providerMode, isLayoutRole)
                    .also { onProviderSelected(OrtProviderConfigurator.labelForMode(providerMode, isLayoutRole)) }
            }
            onProviderSelected(OrtStageTimer.LABEL_CPU_FALLBACK)
        } else if (!providerMode.name.startsWith("MNN_")) {
            onProviderSelected(OrtStageTimer.LABEL_CPU)
        }
        return openCpuSessionWithCache(env, modelPath, logLevel, optLevel, configuredThreads)
    }

    private fun openCpuSessionWithCache(
        env: OrtEnvironment, modelPath: String, logLevel: Int, optLevel: OrtSession.SessionOptions.OptLevel, configuredThreads: Int,
    ): OrtSession {
        val cacheFile = if (optLevel != OrtSession.SessionOptions.OptLevel.NO_OPT) resolveOptimizedCacheFile(modelPath) else null
        if (cacheFile != null && isValidCache(cacheFile, File(modelPath))) {
            runCatching { return openConfiguredSession(env, cacheFile.absolutePath, logLevel, OrtSession.SessionOptions.OptLevel.NO_OPT, null, configuredThreads) }
            runCatching { cacheFile.delete() }
        }
        val writableCache = prepareWritableCachePath(cacheFile)
        return openConfiguredSession(env, modelPath, logLevel, optLevel, writableCache, configuredThreads)
    }

    private fun openConfiguredSession(
        env: OrtEnvironment, modelPath: String, logLevel: Int, optLevel: OrtSession.SessionOptions.OptLevel,
        optimizedOutPath: String?, configuredThreads: Int = 0,
        providerMode: ExecutionProviderMode = ExecutionProviderMode.CPU_MLAS, isLayoutRole: Boolean = false,
    ): OrtSession = OrtSession.SessionOptions().use { opts ->
        val threads = computeIntraOpThreads(configuredThreads = configuredThreads)
        opts.setIntraOpNumThreads(threads)
        opts.setInterOpNumThreads(DEFAULT_INTER_THREADS)
        opts.setSessionLogLevel(OrtLoggingLevel.mapFromInt(logLevel))
        opts.setOptimizationLevel(optLevel)
        opts.setCPUArenaAllocator(true)
        opts.setMemoryPatternOptimization(false)
        opts.addConfigEntry(CFG_ALLOW_SPINNING, VALUE_DISABLED)
        opts.addConfigEntry(CFG_DENORMAL_ZERO, VALUE_ENABLED)
        OrtProviderConfigurator.applyProvider(opts, providerMode, isLayoutRole, threads)
        if (optimizedOutPath != null) opts.setOptimizedModelFilePath(optimizedOutPath)
        env.createSession(modelPath, opts)
    }

    private fun isValidCache(cacheFile: File, sourceFile: File): Boolean =
        cacheFile.isFile && cacheFile.length() > 0L && cacheFile.lastModified() >= sourceFile.lastModified()

    private fun prepareWritableCachePath(cacheFile: File?): String? {
        if (cacheFile == null) return null
        val parent = cacheFile.parentFile ?: return null
        return if (parent.isDirectory || parent.mkdirs()) cacheFile.absolutePath else null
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
