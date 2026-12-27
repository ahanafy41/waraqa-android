package io.github.ahanafy41.waraqa

import android.app.Application
import android.content.ComponentCallbacks2
import io.github.ahanafy41.waraqa.bridge.ImageInputSource
import io.github.ahanafy41.waraqa.bridge.MemoryGuard
import io.github.ahanafy41.waraqa.bridge.OrtBridge
import io.github.ahanafy41.waraqa.bridge.PdfRenderBridge
import io.github.ahanafy41.waraqa.bridge.PythonEngineClient
import io.github.ahanafy41.waraqa.models.ManifestData
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.service.BookExportCoordinator
import io.github.ahanafy41.waraqa.service.OcrServiceDependencies
import io.github.ahanafy41.waraqa.storage.BookStore
import io.github.ahanafy41.waraqa.storage.SettingsStore
import io.github.ahanafy41.waraqa.ui.components.AudioCuePlayer
import io.github.ahanafy41.waraqa.update.InAppUpdateChecker
import io.github.ahanafy41.waraqa.update.InAppUpdateInstaller
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WaraqaApplication : Application(), OcrServiceDependencies {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override val bookStore: BookStore by lazy { BookStore(filesDir) }
    override val settingsStore: SettingsStore by lazy { SettingsStore(this) }
    override val memoryGuard: MemoryGuard by lazy { MemoryGuard(this) }
    override val ortBridge: OrtBridge by lazy { OrtBridge(memoryGuard) }
    override val pdfRenderBridge: PdfRenderBridge by lazy { PdfRenderBridge(this) }
    override val imageInputSource: ImageInputSource by lazy { ImageInputSource(this) }
    override val pythonEngineClient: PythonEngineClient by lazy { PythonEngineClient(this, ortBridge) }
    override val modelsDir: File by lazy { ModelManifest.resolveModelsDir(filesDir).apply { mkdirs() } }
    override val arabicFontPath: String by lazy { ensureBundledArabicFont().absolutePath }

    val bookExportCoordinator: BookExportCoordinator by lazy {
        BookExportCoordinator(
            bookStore = bookStore,
            pythonClient = pythonEngineClient,
            pdfRenderBridge = pdfRenderBridge,
            imageInputSource = imageInputSource,
            cacheDir = cacheDir,
            modelsDir = modelsDir,
            arabicFontPath = arabicFontPath,
        )
    }
    val manifestData: ManifestData by lazy { ModelManifest.load(this) }
    val updateChecker: InAppUpdateChecker by lazy { InAppUpdateChecker() }
    val updateInstaller: InAppUpdateInstaller by lazy { InAppUpdateInstaller(filesDir) }
    val audioCuePlayer: AudioCuePlayer by lazy { AudioCuePlayer(this) }

    override fun onCreate() {
        super.onCreate()
        runCatching { ensureBundledArabicFont() }
        runCatching { cleanOrphanCacheFiles() }
        appScope.launch { runCatching { pythonEngineClient.initialize() } }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        memoryGuard.onTrimMemory(level)
        val shouldEvictLayout = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
        if (shouldEvictLayout) {
            ortBridge.releaseLayoutSession()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            appScope.launch { runCatching { pythonEngineClient.clearModelCache() } }
        }
    }

    private fun ensureBundledArabicFont(): File {
        val fontsDir = File(filesDir, FONTS_DIR).apply { mkdirs() }
        val targetFile = File(fontsDir, ARABIC_FONT_FILE)
        if (targetFile.isFile && targetFile.length() > 0L) return targetFile
        val stagingFile = File(fontsDir, "$ARABIC_FONT_FILE.tmp")
        assets.open("$FONTS_DIR/$ARABIC_FONT_FILE").use { source ->
            FileOutputStream(stagingFile).use { sink -> source.copyTo(sink) }
        }
        if (!stagingFile.renameTo(targetFile)) {
            stagingFile.copyTo(targetFile, overwrite = true)
            stagingFile.delete()
        }
        return targetFile
    }

    private fun cleanOrphanCacheFiles() {
        ORPHAN_CACHE_DIRS.forEach { subdir -> File(cacheDir, subdir).deleteRecursively() }
        cacheDir.listFiles().orEmpty().forEach { entry ->
            if (entry.isFile && (entry.name.endsWith(".tmp") || entry.name.endsWith(".part"))) {
                entry.delete()
            }
        }
    }

    companion object {
        private const val FONTS_DIR = "fonts"
        private const val ARABIC_FONT_FILE = "NotoNaskhArabic-Regular.ttf"
        private val ORPHAN_CACHE_DIRS = listOf("ocr_stage", "quick_ocr")
    }
}
