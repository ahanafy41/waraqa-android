package io.github.ahanafy41.waraqa.ui.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.ahanafy41.waraqa.ui.components.SectionHeading
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import java.io.File

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    var localNotice by remember { mutableStateOf("") }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        addCoreSettingsSections(uiState, localNotice, viewModel) { localNotice = it }
        addSecondarySettingsSections(uiState, viewModel, context) { localNotice = it }
    }
}

private fun LazyListScope.addCoreSettingsSections(
    uiState: SettingsUiState,
    localNotice: String,
    viewModel: SettingsViewModel,
    onNotice: (String) -> Unit,
) {
    item { SectionHeading(text = "الإعدادات") }
    item { ThrottledStatusBanner(message = localNotice.ifBlank { uiState.statusMessage }) }
    item {
        ModelManagerSection(
            uiState = uiState,
            onDownloadAll = viewModel::downloadAllModels,
            onDownloadModel = viewModel::downloadSingleModel,
            onCancelDownload = viewModel::cancelDownloads,
            onDeleteModel = viewModel::deleteModel,
            onImportCustomReader = { uri -> viewModel.importCustomOnnx(uri, isLayout = false) },
            onImportCustomLayout = { uri -> viewModel.importCustomOnnx(uri, isLayout = true) },
            onClearCustomReader = { viewModel.clearCustomOnnx(isLayout = false) },
            onClearCustomLayout = { viewModel.clearCustomOnnx(isLayout = true) },
        )
    }
    item { HorizontalDivider() }
    item {
        OcrEnginePrefsSection(
            config = uiState.config, onUpdateConfig = viewModel::updateConfig,
            hasInt8Model = hasInstalledInt8Model(uiState.models, uiState.installedIds), onPresetNotice = onNotice,
        )
    }
}

private fun LazyListScope.addSecondarySettingsSections(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    context: Context,
    onNotice: (String) -> Unit,
) {
    item { HorizontalDivider() }
    item { ReaderPrefsSection(config = uiState.config, onUpdateConfig = viewModel::updateConfig) }
    item { HorizontalDivider() }
    item { ExportAndQuickPrefsSection(config = uiState.config, onUpdateConfig = viewModel::updateConfig) }
    item { HorizontalDivider() }
    item {
        AppUpdateSection(
            config = uiState.config,
            updateStatus = uiState.updateStatus,
            isCheckingUpdate = uiState.isCheckingUpdate,
            isDownloadingUpdate = uiState.isDownloadingUpdate,
            onUpdateConfig = viewModel::updateConfig,
            onCheckUpdates = viewModel::checkForUpdates,
            onDownloadAndInstall = { update ->
                viewModel.downloadAndInstallUpdate(update) { intent -> onNotice(launchActivitySafely(context, intent, "تعذّر فتح مثبّت التحديث.")) }
            },
            onShareDiagnostics = { onNotice(shareDiagnosticsFile(context, viewModel.buildDiagnosticsFile())) },
            onClearDiagnostics = viewModel::clearDiagnostics,
        )
    }
}

private fun shareDiagnosticsFile(context: Context, diagFile: File): String = runCatching {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", diagFile)
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(shareIntent, "مشاركة سجل التشخيص"))
    ""
}.getOrElse { "تعذّر مشاركة سجل التشخيص." }

private fun launchActivitySafely(context: Context, intent: Intent, fallbackErrorAr: String): String =
    runCatching { context.startActivity(intent); "" }.getOrElse { fallbackErrorAr }
