package io.github.ahanafy41.waraqa.ui.settings

import android.content.*
import android.net.Uri
import androidx.lifecycle.*
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.ahanafy41.waraqa.BuildConfig
import io.github.ahanafy41.waraqa.bridge.MemoryGuard
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.models.*
import io.github.ahanafy41.waraqa.storage.SettingsStore
import io.github.ahanafy41.waraqa.update.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class SettingsUiState(
    val config: OcrConfig = OcrConfig(), val models: List<ModelDescriptor> = emptyList(),
    val installedIds: Set<String> = emptySet(), val hasMandatoryModels: Boolean = false,
    val isDownloading: Boolean = false, val activeDownloadModelId: String? = null, val activeDownloadText: String = "",
    val updateStatus: UpdateCheckResult? = null, val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false, val updateDownload: UpdateDownloadState? = null, val statusMessage: String = "",
)

class SettingsViewModel(
    private val appContext: Context, private val settingsStore: SettingsStore, private val manifest: ManifestData,
    private val modelsDir: File, filesDir: File, memoryGuard: MemoryGuard,
    private val updateChecker: InAppUpdateChecker, internal val updateInstaller: InAppUpdateInstaller,
) : ViewModel() {

    private val fileOps = SettingsFileOps(appContext, filesDir, memoryGuard, updateInstaller)
    private val mutableUiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<SettingsUiState> = mutableUiState.asStateFlow()
    private val updateCancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    private var lastReportedBucket: Int = -1
    init {
        viewModelScope.launch {
            WorkManager.getInstance(appContext).getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_WORK_NAME)
                .collect { infos -> handleDownloadWorkInfos(infos) }
        }
    }
    fun updateConfig(transform: (OcrConfig) -> OcrConfig) = mutableUiState.update { it.copy(config = settingsStore.update(transform)) }
    fun downloadAllModels() = enqueueModelIds(manifest.models.map { it.id }, "بدأ تحميل جميع نماذج القراءة...")
    fun downloadSingleModel(descriptor: ModelDescriptor) = enqueueModelIds(listOf(descriptor.id), "بدأ تحميل ${descriptor.roleLabelAr}...")
    fun buildDiagnosticsFile(): File = fileOps.buildDiagnosticsFile(scanInstalledIds())
    fun cancelDownloads() {
        WorkManager.getInstance(appContext).cancelUniqueWork(ModelDownloadWorker.UNIQUE_WORK_NAME)
        mutableUiState.update { it.copy(isDownloading = false, activeDownloadModelId = null, activeDownloadText = "", statusMessage = "تم إلغاء التحميل.") }
    }
    fun deleteModel(descriptor: ModelDescriptor) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            ModelManifest.resolveModelFile(modelsDir, descriptor).delete()
            PathSanitizer.requireInsideDir(modelsDir, File(modelsDir, "${descriptor.localFileName}.part")).delete()
        }
        refreshInstalledModels("تم حذف ${descriptor.roleLabelAr}.")
    }
    fun importCustomOnnx(sourceUri: Uri, isLayout: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        runCatching { fileOps.copyCustomModelFile(sourceUri, isLayout) }.onSuccess { targetFile ->
            val updated = settingsStore.update { cfg -> if (isLayout) cfg.copy(customLayoutPath = targetFile.absolutePath) else cfg.copy(customModelPath = targetFile.absolutePath) }
            mutableUiState.update { it.copy(config = updated, statusMessage = "تم استيراد النموذج المحلي ${targetFile.name} بنجاح.") }
        }.onFailure { err -> mutableUiState.update { it.copy(statusMessage = err.message ?: "تعذّر استيراد ملف النموذج المحلي.") } }
    }
    fun clearCustomOnnx(isLayout: Boolean) {
        updateConfig { cfg -> if (isLayout) cfg.copy(customLayoutPath = null) else cfg.copy(customModelPath = null) }
        mutableUiState.update { it.copy(statusMessage = "تمت إزالة مسار النموذج المحلي المخصص.") }
    }
    fun checkForUpdates() {
        mutableUiState.update { it.copy(isCheckingUpdate = true, statusMessage = "جارٍ التحقق من التحديثات...") }
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = updateChecker.checkForUpdate(BuildConfig.VERSION_CODE)
            val notice = when (outcome) {
                UpdateCheckResult.UpToDate -> "أنت تستخدم أحدث إصدار."
                is UpdateCheckResult.Available -> "يتوفر الإصدار الجديد ${outcome.versionName}."
                is UpdateCheckResult.Error -> outcome.messageAr
            }
            mutableUiState.update { it.copy(isCheckingUpdate = false, updateStatus = outcome, statusMessage = notice) }
        }
    }
    fun cancelUpdateDownload() = updateCancelFlag.set(true)
    fun dismissUpdateDialog() = mutableUiState.update { it.copy(updateDownload = null) }
    fun downloadAndInstallUpdate(update: UpdateCheckResult.Available, onReadyToInstall: (File) -> Unit) {
        updateCancelFlag.set(false)
        mutableUiState.update { it.copy(isDownloadingUpdate = true, updateDownload = UpdateDownloadState(update.versionName, totalBytes = update.sizeBytes), statusMessage = "بدأ تحميل التحديث ${update.versionName}...") }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { downloadUpdateWithProgress(updateInstaller, update, { updateCancelFlag.get() }) { st -> mutableUiState.update { it.copy(updateDownload = st) } } }
                .onSuccess { apk ->
                    mutableUiState.update { it.copy(isDownloadingUpdate = false, updateDownload = UpdateDownloadState(update.versionName, update.sizeBytes, update.sizeBytes, 100, false, apk), statusMessage = "اكتمل التحقق من التحديث (100%).") }
                    withContext(Dispatchers.Main) { onReadyToInstall(apk) }
                }.onFailure { err ->
                    val msg = if (updateCancelFlag.get()) "تم إلغاء تحميل التحديث." else (err.message ?: "تعذّر تحميل التحديث.")
                    mutableUiState.update { it.copy(isDownloadingUpdate = false, updateDownload = UpdateDownloadState(update.versionName, isDownloading = false, errorMessageAr = msg), statusMessage = msg) }
                }
        }
    }
    fun clearDiagnostics() {
        viewModelScope.launch(Dispatchers.IO) { fileOps.clearDiagnostics(); mutableUiState.update { it.copy(statusMessage = "تم مسح سجل التشخيص والملفات المؤقتة.") } }
    }
    private fun enqueueModelIds(ids: List<String>, notice: String) {
        ModelDownloadWorker.enqueueModels(appContext, ids)
        mutableUiState.update { it.copy(isDownloading = true, statusMessage = notice) }
    }
    private fun handleDownloadWorkInfos(infos: List<WorkInfo>) {
        val active = infos.firstOrNull() ?: return
        when (active.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> applyProgress(active)
            WorkInfo.State.SUCCEEDED -> { lastReportedBucket = -1; refreshInstalledModels("اكتمل تحميل النماذج والتحقق من سلامتها.") }
            WorkInfo.State.FAILED -> { lastReportedBucket = -1; refreshInstalledModels(active.outputData.getString(ModelDownloadWorker.OUTPUT_ERROR_AR) ?: "تعذّر إكمال تحميل النماذج.") }
            WorkInfo.State.CANCELLED -> { lastReportedBucket = -1; refreshInstalledModels("تم إلغاء تحميل النماذج.") }
            else -> Unit
        }
    }

    private fun applyProgress(info: WorkInfo) {
        val modelId = info.progress.getString(ModelDownloadWorker.PROGRESS_MODEL_ID)
        val total = info.progress.getLong(ModelDownloadWorker.PROGRESS_TOTAL_BYTES, 0L)
        val percent = if (total > 0L) ((info.progress.getLong(ModelDownloadWorker.PROGRESS_BYTES, 0L) * 100L) / total).toInt().coerceIn(0, 100) else 0
        val bucket = (percent / 10) * 10
        val label = manifest.models.firstOrNull { it.id == modelId }?.roleLabelAr ?: "النماذج"
        val banner = if (bucket != lastReportedBucket) { lastReportedBucket = bucket; "جارٍ تحميل $label ($bucket%)" } else mutableUiState.value.statusMessage
        mutableUiState.update { it.copy(isDownloading = true, activeDownloadModelId = modelId, activeDownloadText = "جارٍ تحميل $label ($percent%)", statusMessage = banner) }
    }

    private fun refreshInstalledModels(notice: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val installed = scanInstalledIds()
            mutableUiState.update { it.copy(installedIds = installed, hasMandatoryModels = hasMandatoryFromIds(installed), isDownloading = false, activeDownloadModelId = null, activeDownloadText = "", statusMessage = notice) }
        }
    }
    private fun hasMandatoryFromIds(installed: Set<String>): Boolean {
        val files = manifest.models.filter { it.id in installed }.map { it.localFileName }.toSet()
        return ModelManifest.LINES_FILE in files && (ModelManifest.FP16_FILE in files || ModelManifest.INT8_FILE in files)
    }
    private fun scanInstalledIds(): Set<String> = manifest.models.filter { ModelManifest.isModelInstalled(modelsDir, it) }.map { it.id }.toSet()
    private fun buildInitialState(): SettingsUiState = scanInstalledIds().let { installed ->
        SettingsUiState(settingsStore.load(), manifest.models, installed, hasMandatoryFromIds(installed))
    }

    class Factory(
        private val appContext: Context, private val settingsStore: SettingsStore, private val manifest: ManifestData,
        private val modelsDir: File, private val filesDir: File, private val memoryGuard: MemoryGuard,
        private val updateChecker: InAppUpdateChecker, private val updateInstaller: InAppUpdateInstaller,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(appContext, settingsStore, manifest, modelsDir, filesDir, memoryGuard, updateChecker, updateInstaller) as T
    }
}
