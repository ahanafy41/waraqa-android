package io.github.ahanafy41.waraqa.bridge

import android.content.Context
import android.os.Process
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

interface PageRenderCallback {
    fun renderPageToJpeg(pageNumber: Int): String
}

class PythonEngineClient(
    private val context: Context,
    private val ortBridge: OrtBridge,
) {
    private val ocrDispatcher: CoroutineDispatcher = Executors.newSingleThreadExecutor { task ->
        Thread(task, WORKER_THREAD_NAME).apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val ocrMutex: Mutex = Mutex()
    private val engineRouter: InferenceEngineRouter = InferenceEngineRouter(ortBridge, ortBridge.mnnBridge)
    private var initialized: Boolean = false
    private var activeLayoutPath: String? = null

    suspend fun initialize(layoutModelPath: String? = null) {
        ocrMutex.withLock {
            withContext(ocrDispatcher) {
                applyWorkerThreadPriority()
                ensurePythonInitialized(layoutModelPath)
            }
        }
    }

    suspend fun analyzePage(imagePath: String, pageNumber: Int, configJson: String): String =
        runSerialized(configJson) { py ->
            py.getModule(FACADE_MODULE).callAttr(FN_ANALYZE_PAGE, imagePath, pageNumber, configJson).toString()
        }

    suspend fun readSingleImage(imagePath: String, configJson: String): String =
        runSerialized(configJson) { py ->
            py.getModule(FACADE_MODULE).callAttr(FN_READ_SINGLE_IMAGE, imagePath, configJson).toString()
        }

    suspend fun exportBook(
        bookDir: String,
        outDir: String,
        title: String,
        formatsJson: String,
        configJson: String,
        renderCallback: PageRenderCallback?,
    ): String = runSerialized(configJson) { py ->
        py.getModule(FACADE_MODULE)
            .callAttr(FN_EXPORT_BOOK, bookDir, outDir, title, formatsJson, configJson, renderCallback)
            .toString()
    }

    suspend fun clearModelCache() {
        ocrMutex.withLock {
            withContext(ocrDispatcher) {
                applyWorkerThreadPriority()
                if (!initialized) return@withContext
                Python.getInstance().getModule(FACADE_MODULE).callAttr(FN_CLEAR_CACHE)
            }
        }
    }

    private suspend fun runSerialized(configJson: String, block: (Python) -> String): String {
        val layoutPath = resolveLayoutPath(configJson)
        return ocrMutex.withLock {
            withContext(ocrDispatcher) {
                applyWorkerThreadPriority()
                block(ensurePythonInitialized(layoutPath))
            }
        }
    }

    private fun applyWorkerThreadPriority() {
        runCatching { Process.setThreadPriority(OCR_THREAD_NICE) }
    }

    private fun ensurePythonInitialized(requestedLayoutPath: String?): Python {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
        val py = Python.getInstance()
        val resolvedLayout = requestedLayoutPath ?: activeLayoutPath
        if (!initialized || resolvedLayout != activeLayoutPath) {
            py.getModule(SHIM_LOADER_MODULE).callAttr(FN_SHIM_INIT, engineRouter, resolvedLayout)
            initialized = true
            activeLayoutPath = resolvedLayout
        }
        return py
    }

    private fun resolveLayoutPath(configJson: String): String? = runCatching {
        val obj = Json.parseToJsonElement(configJson).jsonObject
        val customLayout = obj["customLayoutPath"]?.jsonPrimitive?.contentOrNull
        if (!customLayout.isNullOrBlank()) {
            return@runCatching customLayout
        }
        val modelsDir = obj["modelsDir"]?.jsonPrimitive?.contentOrNull
        if (!modelsDir.isNullOrBlank()) File(modelsDir, DEFAULT_LAYOUT_FILE).absolutePath else null
    }.getOrNull()

    companion object {
        private const val SHIM_LOADER_MODULE: String = "bridge.shim_loader"
        private const val FACADE_MODULE: String = "bridge.waraqa_facade"
        private const val FN_SHIM_INIT: String = "init"
        private const val FN_ANALYZE_PAGE: String = "analyze_page_file"
        private const val FN_READ_SINGLE_IMAGE: String = "read_single_image"
        private const val FN_EXPORT_BOOK: String = "export_book"
        private const val FN_CLEAR_CACHE: String = "clear_model_cache"
        private const val DEFAULT_LAYOUT_FILE: String = "layout.onnx"
        private const val WORKER_THREAD_NAME: String = "waraqa-ocr-worker"
        private const val OCR_THREAD_NICE: Int = Process.THREAD_PRIORITY_DEFAULT + 2
    }
}
