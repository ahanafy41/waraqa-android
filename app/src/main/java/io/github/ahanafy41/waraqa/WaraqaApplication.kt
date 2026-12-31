package io.github.ahanafy41.waraqa

import android.app.Application
import android.content.ComponentCallbacks2
import io.github.ahanafy41.waraqa.bridge.ImageInputSource
import io.github.ahanafy41.waraqa.bridge.MemoryGuard
import io.github.ahanafy41.waraqa.bridge.OrtBridge
import io.github.ahanafy41.waraqa.bridge.PdfRenderBridge
import io.github.ahanafy41.waraqa.bridge.PythonEngineClient
import io.github.ahanafy41.waraqa.domain.BookStatus
import io.github.ahanafy41.waraqa.models.ManifestData
import io.github.ahanafy41.waraqa.models.MnnModelPack
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.service.BookExportCoordinator
import io.github.ahanafy41.waraqa.service.OcrForegroundService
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class WaraqaApplication : Application(), OcrServiceDependencies {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutableBooksReconciled = MutableStateFlow(false)
    val booksReconciled: StateFlow<Boolean> = mutableBooksReconciled.asStateFlow()

    private val ortBridgeLazy = lazy { OrtBridge(memoryGuard) }
    private val pdfRenderBridgeLazy = lazy { PdfRenderBridge(this) }
    private val pythonEngineClientLazy = lazy { PythonEngineClient(this, ortBridge) }
    private val audioCuePlayerLazy = lazy { AudioCuePlayer(this) }

    override val bookStore: BookStore by lazy { BookStore(filesDir) }
    override val settingsStore: SettingsStore by lazy { SettingsStore(this) }
    override val memoryGuard: MemoryGuard by lazy { MemoryGuard(this) }
    override val ortBridge: OrtBridge by ortBridgeLazy
    override val pdfRenderBridge: PdfRenderBridge by pdfRenderBridgeLazy
    override val imageInputSource: ImageInputSource by lazy { ImageInputSource(this) }
    override val pythonEngineClient: PythonEngineClient by pythonEngineClientLazy
    override val modelsDir: File by lazy { ModelManifest.resolveModelsDir(filesDir).apply { mkdirs() } }
    override val arabicFontPath: String by lazy { ensureBundledArabicFont().absolutePath }
    override val audioCuePlayer: AudioCuePlayer by audioCuePlayerLazy

    val bookExportCoordinator: BookExportCoordinator by lazy {
        BookExportCoordinator(
            bookStore,
            pythonEngineClient,
            pdfRenderBridge,
            imageInputSource,
            cacheDir,
            modelsDir,
            arabicFontPath,
        )
    }
    val manifestData: ManifestData by lazy { ModelManifest.load(this) }
    val updateChecker: InAppUpdateChecker by lazy { InAppUpdateChecker() }
    val updateInstaller: InAppUpdateInstaller by lazy { InAppUpdateInstaller(filesDir) }

    override fun onCreate() {
        super.onCreate()
        appScope.launch(Dispatchers.IO) {
            runCatching { ensureBundledArabicFont() }
            runCatching { cleanOrphanCacheFiles() }
            runCatching { MnnModelPack.migrateLegacyIfNeeded(filesDir, modelsDir) }
            runCatching { reconcileOrphanRunningBooks() }
            mutableBooksReconciled.value = true
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        memoryGuard.onTrimMemory(level)
        val shouldEvictLayout = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
        if (shouldEvictLayout && ortBridgeLazy.isInitialized()) {
            appScope.launch(Dispatchers.IO) { runCatching { ortBridge.releaseLayoutSession() } }
        }
        val shouldClearCache = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
        if (shouldClearCache && !OcrForegroundService.isJobActive() && pythonEngineClientLazy.isInitialized()) {
            appScope.launch { runCatching { pythonEngineClient.clearModelCacheIfIdle() } }
        }
    }

    override fun releaseResourcesOnTaskRemoved() {
        if (pdfRenderBridgeLazy.isInitialized()) {
            runCatching { pdfRenderBridge.closeCachedRenderer() }
        }
        if (audioCuePlayerLazy.isInitialized()) {
            runCatching { audioCuePlayer.release() }
        }
        if (pythonEngineClientLazy.isInitialized()) {
            appScope.launch { runCatching { pythonEngineClient.clearModelCache() } }
        } else if (ortBridgeLazy.isInitialized()) {
            appScope.launch(Dispatchers.IO) { runCatching { ortBridge.closeAll() } }
        }
    }

    private fun reconcileOrphanRunningBooks() {
        if (OcrForegroundService.isJobActive()) {
            return
        }
        val now = System.currentTimeMillis()
        for (book in bookStore.listBooks()) {
            if (book.status == BookStatus.RUNNING && !OcrForegroundService.isJobActive()) {
                val updated = book.copy(status = BookStatus.PAUSED, updatedAtEpochMs = now)
                runCatching { bookStore.saveMeta(updated) }
            }
        }
    }

    private fun ensureBundledArabicFont(): File {
        val fontsDir = File(filesDir, FONTS_DIR).apply { mkdirs() }
        val targetFile = File(fontsDir, ARABIC_FONT_FILE)
        if (targetFile.isFile && targetFile.length() > 0L) {
            return targetFile
        }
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
