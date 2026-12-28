package io.github.ahanafy41.waraqa.ui.settings

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    var activeScreen by remember { mutableStateOf(SettingsDestination.HUB) }
    var localNotice by remember { mutableStateOf("") }
    BackHandler(enabled = activeScreen != SettingsDestination.HUB) { activeScreen = SettingsDestination.HUB }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(activeScreen.titleAr, style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    if (activeScreen != SettingsDestination.HUB) {
                        IconButton(onClick = { activeScreen = SettingsDestination.HUB }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "العودة إلى الإعدادات")
                        }
                    }
                },
            )
        },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        SettingsScreenContent(activeScreen, uiState, localNotice, viewModel, context, { activeScreen = it }, { localNotice = it }, Modifier.padding(innerPadding))
    }
}

@Composable
private fun SettingsScreenContent(
    activeScreen: SettingsDestination,
    uiState: SettingsUiState,
    localNotice: String,
    viewModel: SettingsViewModel,
    context: Context,
    onNavigate: (SettingsDestination) -> Unit,
    onNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (activeScreen == SettingsDestination.HUB) {
        Column(modifier = modifier.fillMaxSize()) {
            ThrottledStatusBanner(message = localNotice.ifBlank { uiState.statusMessage }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            SettingsHubList(uiState = uiState, onOpenDestination = onNavigate, modifier = Modifier.weight(1f))
        }
        return
    }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item { ThrottledStatusBanner(message = localNotice.ifBlank { uiState.statusMessage }) }
        item { SettingsSubScreenBody(activeScreen, uiState, viewModel, context, onNotice) }
    }
}

@Composable
private fun SettingsSubScreenBody(
    destination: SettingsDestination, uiState: SettingsUiState, viewModel: SettingsViewModel,
    context: Context, onNotice: (String) -> Unit,
) {
    when (destination) {
        SettingsDestination.MODELS -> ModelsSubScreen(uiState, viewModel)
        SettingsDestination.OCR_ENGINE -> OcrEnginePrefsSection(uiState.config, viewModel::updateConfig, hasInstalledInt8Model(uiState.models, uiState.installedIds), onNotice)
        SettingsDestination.READER -> ReaderPrefsSection(config = uiState.config, onUpdateConfig = viewModel::updateConfig)
        SettingsDestination.EXPORT_QUICK -> ExportAndQuickPrefsSection(config = uiState.config, onUpdateConfig = viewModel::updateConfig)
        SettingsDestination.UPDATES -> UpdatesSubScreen(uiState, viewModel, context, onNotice)
        SettingsDestination.HUB -> Unit
    }
}

@Composable
private fun ModelsSubScreen(uiState: SettingsUiState, viewModel: SettingsViewModel) {
    ModelManagerSection(
        uiState, viewModel::downloadAllModels, viewModel::downloadSingleModel, viewModel::cancelDownloads, viewModel::deleteModel,
        { uri -> viewModel.importCustomOnnx(uri, isLayout = false) }, { uri -> viewModel.importCustomOnnx(uri, isLayout = true) },
        { viewModel.clearCustomOnnx(isLayout = false) }, { viewModel.clearCustomOnnx(isLayout = true) },
    )
}

@Composable
private fun UpdatesSubScreen(uiState: SettingsUiState, viewModel: SettingsViewModel, context: Context, onNotice: (String) -> Unit) {
    AppUpdateSection(
        uiState.config, uiState.updateStatus, uiState.isCheckingUpdate, uiState.isDownloadingUpdate, viewModel::updateConfig,
        viewModel::checkForUpdates,
        { update -> viewModel.downloadAndInstallUpdate(update) { apk -> onNotice(launchApkInstallerSafely(context, viewModel.updateInstaller, apk)) } },
        { onNotice(shareDiagnosticsFile(context, viewModel.buildDiagnosticsFile())) }, viewModel::clearDiagnostics,
    )
    uiState.updateDownload?.let { dlState ->
        UpdateDownloadDialog(
            state = dlState,
            onCancelDownload = viewModel::cancelUpdateDownload,
            onInstallNow = { apk -> onNotice(launchApkInstallerSafely(context, viewModel.updateInstaller, apk)) },
            onOpenPermissionSettings = { onNotice(openUnknownAppsSettings(context)) },
            onDismiss = viewModel::dismissUpdateDialog,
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
