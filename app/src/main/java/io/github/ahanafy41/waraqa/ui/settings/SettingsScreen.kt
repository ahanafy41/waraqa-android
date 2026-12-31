package io.github.ahanafy41.waraqa.ui.settings

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import java.io.File

private data class SettingsScreenContext(
    val activeScreen: SettingsDestination,
    val uiState: SettingsUiState,
    val localNotice: String,
    val viewModel: SettingsViewModel,
    val context: Context,
    val onNavigate: (SettingsDestination) -> Unit,
    val onNotice: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    initialDestination: SettingsDestination? = null,
    onConsumeInitialDestination: () -> Unit = {},
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    var activeScreen by remember { mutableStateOf(SettingsDestination.HUB) }
    var localNotice by remember { mutableStateOf("") }
    LaunchedEffect(initialDestination) {
        if (initialDestination != null) {
            activeScreen = initialDestination
            onConsumeInitialDestination()
        }
    }
    BackHandler(enabled = activeScreen != SettingsDestination.HUB) {
        activeScreen = SettingsDestination.HUB
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(activeScreen.titleAr, style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = {
                    if (activeScreen != SettingsDestination.HUB) {
                        IconButton(
                            onClick = { activeScreen = SettingsDestination.HUB },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "العودة إلى الإعدادات")
                        }
                    }
                },
            )
        },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        val navCtx = SettingsScreenContext(
            activeScreen = activeScreen,
            uiState = uiState,
            localNotice = localNotice,
            viewModel = viewModel,
            context = context,
            onNavigate = { activeScreen = it },
            onNotice = { localNotice = it },
        )
        SettingsScreenContent(navCtx, Modifier.padding(innerPadding))
    }
}

@Composable
private fun SettingsScreenContent(navCtx: SettingsScreenContext, modifier: Modifier = Modifier) {
    val bannerMessage = navCtx.localNotice.ifBlank { navCtx.uiState.statusMessage }
    if (navCtx.activeScreen == SettingsDestination.HUB) {
        Column(modifier = modifier.fillMaxSize()) {
            ThrottledStatusBanner(
                message = bannerMessage,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            SettingsHubList(
                uiState = navCtx.uiState,
                onOpenDestination = navCtx.onNavigate,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item { ThrottledStatusBanner(message = bannerMessage) }
        item { SettingsSubScreenBody(navCtx) }
    }
}

@Composable
private fun SettingsSubScreenBody(navCtx: SettingsScreenContext) {
    val uiState = navCtx.uiState
    val viewModel = navCtx.viewModel
    when (navCtx.activeScreen) {
        SettingsDestination.HELP_GUIDE -> HelpGuideSubScreen(
            hasMandatoryModels = uiState.hasMandatoryModels,
            actions = HelpGuideActions(
                onOpenModels = { navCtx.onNavigate(SettingsDestination.MODELS) },
                onApplyRecommended = {
                    viewModel.updateConfig(::applyRecommendedOcrConfig)
                    navCtx.onNotice(HelpGuideContent.RECOMMENDED_APPLIED_AR)
                },
            ),
        )
        SettingsDestination.MODELS -> ModelsSubScreen(uiState, viewModel)
        SettingsDestination.OCR_ENGINE -> OcrEnginePrefsSection(
            uiState.config,
            viewModel::updateConfig,
            hasInstalledInt8Model(uiState.models, uiState.installedIds),
            navCtx.onNotice,
        )
        SettingsDestination.READER -> ReaderPrefsSection(
            config = uiState.config,
            onUpdateConfig = viewModel::updateConfig,
        )
        SettingsDestination.EXPORT_QUICK -> ExportAndQuickPrefsSection(
            config = uiState.config,
            onUpdateConfig = viewModel::updateConfig,
        )
        SettingsDestination.UPDATES -> UpdatesSubScreen(uiState, viewModel, navCtx.context, navCtx.onNotice)
        SettingsDestination.HUB -> Unit
    }
}

internal fun applyRecommendedOcrConfig(current: OcrConfig): OcrConfig = current.copy(
    memoryPolicy = MemoryPolicy.AUTO,
    useLayout = true,
    announceBlockRoles = true,
    enableRenderPipelining = true,
)

@Composable
private fun ModelsSubScreen(uiState: SettingsUiState, viewModel: SettingsViewModel) {
    ModelManagerSection(
        uiState,
        viewModel::downloadAllModels,
        viewModel::downloadSingleModel,
        viewModel::cancelDownloads,
        viewModel::deleteModel,
        { uri -> viewModel.importCustomOnnx(uri, isLayout = false) },
        { uri -> viewModel.importCustomOnnx(uri, isLayout = true) },
        { viewModel.clearCustomOnnx(isLayout = false) },
        { viewModel.clearCustomOnnx(isLayout = true) },
    )
}

@Composable
private fun UpdatesSubScreen(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    context: Context,
    onNotice: (String) -> Unit,
) {
    val sectionState = AppUpdateSectionState(
        config = uiState.config,
        updateStatus = uiState.updateStatus,
        isCheckingUpdate = uiState.isCheckingUpdate,
        isDownloadingUpdate = uiState.isDownloadingUpdate,
    )
    val sectionActions = AppUpdateSectionActions(
        onUpdateConfig = viewModel::updateConfig,
        onCheckUpdates = viewModel::checkForUpdates,
        onDownloadAndInstall = { update ->
            viewModel.downloadAndInstallUpdate(update) { apk ->
                onNotice(launchApkInstallerSafely(context, viewModel.updateInstaller, apk))
            }
        },
        onShareDiagnostics = { onNotice(shareDiagnosticsFile(context, viewModel.buildDiagnosticsFile())) },
        onClearDiagnostics = viewModel::clearDiagnostics,
    )
    AppUpdateSection(state = sectionState, actions = sectionActions)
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
