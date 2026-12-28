package io.github.ahanafy41.waraqa.ui.quick

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ahanafy41.waraqa.bridge.*
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.storage.SettingsStore
import io.github.ahanafy41.waraqa.ui.components.AudioCuePlayer
import io.github.ahanafy41.waraqa.ui.reader.ReaderLineRow
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class QuickImageUiState(
    val isProcessing: Boolean = false,
    val statusMessage: String = "",
    val lines: List<ReaderLineRow> = emptyList(),
    val fullPage: Boolean = true,
    val autoCrop: Boolean = true,
    val splitLines: Boolean = true,
    val hasMandatoryModels: Boolean = false,
    val announceBlockRoles: Boolean = true,
    val resultGeneration: Int = 0,
)

class QuickImageViewModel(
    imageInputSource: ImageInputSource,
    pythonEngineClient: PythonEngineClient,
    private val ortBridge: OrtBridge,
    private val settingsStore: SettingsStore,
    private val modelsDir: File,
    arabicFontPath: String,
    cacheDir: File,
    private val audioCuePlayer: AudioCuePlayer? = null,
) : ViewModel() {

    private val batchRunner = QuickImageBatchRunner(imageInputSource, pythonEngineClient, modelsDir, arabicFontPath, cacheDir)
    private val mutableUiState = MutableStateFlow(QuickImageUiState())
    val uiState: StateFlow<QuickImageUiState> = mutableUiState.asStateFlow()
    private var activeJob: Job? = null
    @Volatile private var initialConfigLoaded = false

    init {
        refreshModelReadiness()
    }

    fun refreshModelReadiness() {
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = settingsStore.load()
            val ready = ModelManifest.hasMandatoryModels(modelsDir)
            val applyDefaults = !initialConfigLoaded
            initialConfigLoaded = true
            mutableUiState.update { current ->
                if (applyDefaults) {
                    current.copy(fullPage = cfg.fullPage, autoCrop = !cfg.noCrop, splitLines = !cfg.noSplit, hasMandatoryModels = ready, announceBlockRoles = cfg.announceBlockRoles)
                } else {
                    current.copy(hasMandatoryModels = ready, announceBlockRoles = cfg.announceBlockRoles)
                }
            }
        }
    }

    fun setFullPage(enabled: Boolean) = mutableUiState.update { it.copy(fullPage = enabled) }
    fun setAutoCrop(enabled: Boolean) = mutableUiState.update { it.copy(autoCrop = enabled) }
    fun setSplitLines(enabled: Boolean) = mutableUiState.update { it.copy(splitLines = enabled) }
    fun fullExtractedText(): String = mutableUiState.value.lines.joinToString("\n") { it.text }
    fun readImage(sourceUri: Uri) = readImages(listOf(sourceUri))

    fun readImages(sourceUris: List<Uri>) {
        if (sourceUris.isEmpty()) return
        activeJob?.cancel()
        mutableUiState.update { it.copy(isProcessing = true, statusMessage = MSG_READING_AR) }
        activeJob = viewModelScope.launch(Dispatchers.IO) {
            if (!ModelManifest.hasMandatoryModels(modelsDir)) {
                mutableUiState.update { it.copy(isProcessing = false, hasMandatoryModels = false, statusMessage = ERR_MODELS_MISSING_AR) }
                return@launch
            }
            mutableUiState.update { it.copy(hasMandatoryModels = true) }
            executeBatch(sourceUris)
        }
    }

    private suspend fun executeBatch(sourceUris: List<Uri>) {
        try {
            val state = mutableUiState.value
            val effectiveCfg = settingsStore.load().copy(fullPage = state.fullPage, noCrop = !state.autoCrop, noSplit = !state.splitLines)
            ortBridge.applyEngineConfig(effectiveCfg.intraOpThreads, effectiveCfg.executionProvider)
            val outcome = batchRunner.runBatch(sourceUris, effectiveCfg) { msg ->
                mutableUiState.update { it.copy(statusMessage = msg) }
            }
            val engineTag = ortBridge.stageTimer.activeProvider()
            mutableUiState.update { it.copy(isProcessing = false, lines = outcome.rows, statusMessage = "${outcome.summaryAr} [$engineTag]", resultGeneration = it.resultGeneration + 1) }
            if (effectiveCfg.audioCuesEnabled) {
                if (outcome.hadFailures) audioCuePlayer?.playError() else audioCuePlayer?.playSuccess()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            mutableUiState.update { it.copy(isProcessing = false, statusMessage = err.message?.takeIf { m -> m.isNotBlank() } ?: ERR_READ_FAILED_AR) }
            if (settingsStore.load().audioCuesEnabled) audioCuePlayer?.playError()
        }
    }

    class Factory(
        private val imageInputSource: ImageInputSource,
        private val pythonEngineClient: PythonEngineClient,
        private val ortBridge: OrtBridge,
        private val settingsStore: SettingsStore,
        private val modelsDir: File,
        private val arabicFontPath: String,
        private val cacheDir: File,
        private val audioCuePlayer: AudioCuePlayer? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            QuickImageViewModel(imageInputSource, pythonEngineClient, ortBridge, settingsStore, modelsDir, arabicFontPath, cacheDir, audioCuePlayer) as T
    }

    companion object {
        private const val MSG_READING_AR = "جارٍ استخراج النص من الصور..."
        private const val ERR_MODELS_MISSING_AR = "يلزم تحميل نماذج القراءة الأساسية مرة واحدة للعمل بدون إنترنت."
        private const val ERR_READ_FAILED_AR = "تعذّر استخراج النص من الصور."
    }
}
