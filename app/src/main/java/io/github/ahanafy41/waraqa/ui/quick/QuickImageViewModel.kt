package io.github.ahanafy41.waraqa.ui.quick

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.ahanafy41.waraqa.bridge.*
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.storage.SettingsStore
import io.github.ahanafy41.waraqa.ui.components.AudioCuePlayer
import io.github.ahanafy41.waraqa.ui.reader.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class QuickImageUiState(
    val isProcessing: Boolean = false, val statusMessage: String = "",
    val lines: List<ReaderLineRow> = emptyList(), val fullPage: Boolean = true,
    val autoCrop: Boolean = true, val splitLines: Boolean = true,
    val hasMandatoryModels: Boolean = false, val announceBlockRoles: Boolean = true,
    val resultGeneration: Int = 0,
)

class QuickImageViewModel(
    private val imageInputSource: ImageInputSource, private val pythonEngineClient: PythonEngineClient,
    private val settingsStore: SettingsStore, private val modelsDir: File, private val arabicFontPath: String,
    private val cacheDir: File, private val audioCuePlayer: AudioCuePlayer? = null,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(QuickImageUiState())
    val uiState: StateFlow<QuickImageUiState> = mutableUiState.asStateFlow()
    @Volatile
    private var initialConfigLoaded = false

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
                    current.copy(
                        fullPage = cfg.fullPage,
                        autoCrop = !cfg.noCrop,
                        splitLines = !cfg.noSplit,
                        hasMandatoryModels = ready,
                        announceBlockRoles = cfg.announceBlockRoles,
                    )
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

    fun readImage(sourceUri: Uri) {
        if (mutableUiState.value.isProcessing) return
        mutableUiState.update { it.copy(isProcessing = true, statusMessage = MSG_READING_AR) }
        viewModelScope.launch(Dispatchers.IO) {
            if (!ModelManifest.hasMandatoryModels(modelsDir)) {
                mutableUiState.update { it.copy(isProcessing = false, hasMandatoryModels = false, statusMessage = ERR_MODELS_MISSING_AR) }
                return@launch
            }
            mutableUiState.update { it.copy(hasMandatoryModels = true) }
            executeQuickRead(sourceUri)
        }
    }

    private suspend fun executeQuickRead(sourceUri: Uri) {
        val stageRoot = File(cacheDir, STAGE_DIR_NAME).apply { mkdirs() }
        val stagedFile = PathSanitizer.requireInsideDir(stageRoot, File(stageRoot, "quick_${System.nanoTime()}.jpg"))
        try {
            imageInputSource.prepareSingleImage(sourceUri, stagedFile)
            val state = mutableUiState.value
            val effectiveCfg = settingsStore.load().copy(fullPage = state.fullPage, noCrop = !state.autoCrop, noSplit = !state.splitLines)
            val configJson = SettingsStore.toEngineConfigJson(effectiveCfg, modelsDir, arabicFontPath)
            val uiPage = parsePageEnvelope(pythonEngineClient.readSingleImage(stagedFile.absolutePath, configJson))
            val rows = flattenUiPageLines(uiPage, effectiveCfg.hideRunningHeaders)
            val summary = if (rows.isEmpty()) MSG_EMPTY_AR else "تم استخراج ${rows.size} سطر بنجاح."
            mutableUiState.update { it.copy(isProcessing = false, lines = rows, statusMessage = summary, resultGeneration = it.resultGeneration + 1) }
            if (effectiveCfg.audioCuesEnabled) audioCuePlayer?.playSuccess()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            mutableUiState.update { it.copy(isProcessing = false, statusMessage = err.message?.takeIf { m -> m.isNotBlank() } ?: ERR_READ_FAILED_AR) }
            if (settingsStore.load().audioCuesEnabled) audioCuePlayer?.playError()
        } finally {
            runCatching { if (stagedFile.exists()) stagedFile.delete() }
        }
    }

    private fun parsePageEnvelope(rawEnvelope: String): UiPage =
        JSON_CODEC.decodeFromString(UiPage.serializer(), rawEnvelope).also { page ->
            if (!page.ok) throw IllegalStateException(page.message?.takeIf { it.isNotBlank() } ?: ERR_READ_FAILED_AR)
        }

    class Factory(
        private val imageInputSource: ImageInputSource, private val pythonEngineClient: PythonEngineClient,
        private val settingsStore: SettingsStore, private val modelsDir: File, private val arabicFontPath: String,
        private val cacheDir: File, private val audioCuePlayer: AudioCuePlayer? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            QuickImageViewModel(imageInputSource, pythonEngineClient, settingsStore, modelsDir, arabicFontPath, cacheDir, audioCuePlayer) as T
    }

    companion object {
        private const val STAGE_DIR_NAME = "quick_ocr"
        private const val MSG_READING_AR = "جارٍ استخراج النص من الصورة..."
        private const val MSG_EMPTY_AR = "لم يتم العثور على نص مقروء في هذه الصورة."
        private const val ERR_MODELS_MISSING_AR = "يلزم تحميل نماذج القراءة الأساسية مرة واحدة للعمل بدون إنترنت."
        private const val ERR_READ_FAILED_AR = "تعذّر استخراج النص من الصورة."
        private val JSON_CODEC = Json { ignoreUnknownKeys = true }
    }
}
