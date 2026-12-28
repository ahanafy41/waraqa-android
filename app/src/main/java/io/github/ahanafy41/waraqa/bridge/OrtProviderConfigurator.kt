package io.github.ahanafy41.waraqa.bridge

import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.os.Build
import io.github.ahanafy41.waraqa.domain.ExecutionProviderMode
import java.util.EnumSet

internal object OrtProviderConfigurator {
    private const val KEY_XNNPACK_THREADS = "intra_op_num_threads"

    fun shouldUseNonCpuProvider(
        mode: ExecutionProviderMode,
        isLayoutRole: Boolean,
    ): Boolean = when (mode) {
        ExecutionProviderMode.CPU_MLAS -> false
        ExecutionProviderMode.NNAPI -> true
        ExecutionProviderMode.XNNPACK_LIGHT -> !isLayoutRole
    }

    fun labelForMode(mode: ExecutionProviderMode, isLayoutRole: Boolean): String = when {
        mode == ExecutionProviderMode.NNAPI -> OrtStageTimer.LABEL_NNAPI
        mode == ExecutionProviderMode.XNNPACK_LIGHT && !isLayoutRole -> OrtStageTimer.LABEL_XNNPACK
        else -> OrtStageTimer.LABEL_CPU
    }

    fun applyProvider(
        opts: OrtSession.SessionOptions,
        mode: ExecutionProviderMode,
        isLayoutRole: Boolean,
        intraThreads: Int,
    ): Boolean = when (mode) {
        ExecutionProviderMode.CPU_MLAS -> false
        ExecutionProviderMode.NNAPI -> applyNnapi(opts)
        ExecutionProviderMode.XNNPACK_LIGHT -> {
            if (isLayoutRole) false else applyXnnpack(opts, intraThreads)
        }
    }

    private fun applyNnapi(opts: OrtSession.SessionOptions): Boolean {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            EnumSet.of(NNAPIFlags.USE_FP16, NNAPIFlags.CPU_DISABLED)
        } else {
            EnumSet.of(NNAPIFlags.USE_FP16)
        }
        opts.addNnapi(flags)
        return true
    }

    private fun applyXnnpack(opts: OrtSession.SessionOptions, intraThreads: Int): Boolean {
        opts.addXnnpack(mapOf(KEY_XNNPACK_THREADS to intraThreads.coerceAtLeast(1).toString()))
        return true
    }
}
