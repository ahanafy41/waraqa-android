package io.github.ahanafy41.waraqa

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.intake.LibraryPrefillSource
import io.github.ahanafy41.waraqa.intake.MainIntakeCoordinator
import io.github.ahanafy41.waraqa.intake.MainIntakeEffect
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import io.github.ahanafy41.waraqa.ui.library.LibraryTabHost
import io.github.ahanafy41.waraqa.ui.quick.QuickImageScreen
import io.github.ahanafy41.waraqa.ui.quick.QuickImageViewModel
import io.github.ahanafy41.waraqa.ui.settings.FirstRunOnboardingScreen
import io.github.ahanafy41.waraqa.ui.settings.HelpGuideActions
import io.github.ahanafy41.waraqa.ui.settings.SettingsDestination
import io.github.ahanafy41.waraqa.ui.settings.SettingsScreen
import io.github.ahanafy41.waraqa.ui.settings.SettingsViewModel
import io.github.ahanafy41.waraqa.ui.settings.applyRecommendedOcrConfig
import io.github.ahanafy41.waraqa.ui.theme.WaraqaTheme

private enum class AppTab(val labelAr: String, val icon: ImageVector) {
    LIBRARY("المكتبة", Icons.Filled.Home),
    QUICK_IMAGE("قراءة صورة", Icons.Filled.Search),
    SETTINGS("الإعدادات", Icons.Filled.Settings),
}

private data class MainScaffoldParams(
    val app: WaraqaApplication,
    val settingsVm: SettingsViewModel,
    val quickVm: QuickImageViewModel,
    val config: OcrConfig,
    val hasMandatoryModels: Boolean,
    val activeReaderBookId: String?,
    val onOpenReader: (String?) -> Unit,
)

class MainActivity : ComponentActivity() {
    private val selectedTab = mutableStateOf(AppTab.LIBRARY)
    private val pendingSettingsDestination = mutableStateOf<SettingsDestination?>(null)
    private val showFirstRunGuide = mutableStateOf(false)
    private val pendingQuickImages = mutableStateOf<List<Uri>>(emptyList())
    private val pendingLibraryPrefill = mutableStateOf<LibraryPrefillSource?>(null)
    private val showAddBookDialog = mutableStateOf(false)
    private val intakeCoordinator = MainIntakeCoordinator()
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationsIfNeeded()
        val app = application as WaraqaApplication
        val isExternalIntent = intent?.action in setOf(
            Intent.ACTION_VIEW,
            Intent.ACTION_SEND,
            Intent.ACTION_SEND_MULTIPLE,
        )
        if (!app.settingsStore.isOnboardingCompleted() && !isExternalIntent) {
            showFirstRunGuide.value = true
        } else if (!ModelManifest.hasMandatoryModels(app.modelsDir)) {
            selectedTab.value = AppTab.SETTINGS
        }
        intakeCoordinator.acceptIncomingIntent(lifecycleScope, this, intent)
        setContent { WaraqaTheme { WaraqaAppHost(app) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showFirstRunGuide.value = false
        intakeCoordinator.acceptIncomingIntent(lifecycleScope, this, intent)
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @Composable
    private fun WaraqaAppHost(app: WaraqaApplication) {
        val settingsVm: SettingsViewModel = viewModel(
            factory = SettingsViewModel.Factory(
                app,
                app.settingsStore,
                app.manifestData,
                app.modelsDir,
                app.filesDir,
                app.memoryGuard,
                app.updateChecker,
                app.updateInstaller,
            ),
        )
        val quickVm: QuickImageViewModel = viewModel(
            factory = QuickImageViewModel.Factory(
                app.imageInputSource,
                app.pythonEngineClient,
                app.ortBridge,
                app.settingsStore,
                app.modelsDir,
                app.arabicFontPath,
                app.cacheDir,
                app.audioCuePlayer,
            ),
        )
        val settingsState by settingsVm.uiState.collectAsState()
        if (showFirstRunGuide.value) {
            RenderFirstRunOnboarding(app, settingsVm, settingsState.hasMandatoryModels)
            return
        }
        var activeReaderBookId by remember { mutableStateOf<String?>(null) }
        BackHandler(enabled = activeReaderBookId != null) { activeReaderBookId = null }
        MainIntakeEffect(
            coordinator = intakeCoordinator,
            context = this,
            app = app,
            hasMandatoryModels = settingsState.hasMandatoryModels,
            autoStartExternalPdf = settingsState.config.autoStartExternalPdf,
            onOpenReader = { id ->
                selectedTab.value = AppTab.LIBRARY
                activeReaderBookId = id
            },
            onShowAddBookDialog = { src ->
                pendingLibraryPrefill.value = src
                showAddBookDialog.value = true
                selectedTab.value = AppTab.LIBRARY
            },
            onOpenQuickImages = { uris ->
                pendingQuickImages.value = uris
                activeReaderBookId = null
                selectedTab.value = AppTab.QUICK_IMAGE
            },
            onRequireModels = {
                pendingSettingsDestination.value = SettingsDestination.MODELS
                selectedTab.value = AppTab.SETTINGS
            },
        )
        val scaffoldParams = MainScaffoldParams(
            app = app,
            settingsVm = settingsVm,
            quickVm = quickVm,
            config = settingsState.config,
            hasMandatoryModels = settingsState.hasMandatoryModels,
            activeReaderBookId = activeReaderBookId,
            onOpenReader = { activeReaderBookId = it },
        )
        WaraqaScaffoldBody(scaffoldParams)
    }

    @Composable
    private fun RenderFirstRunOnboarding(
        app: WaraqaApplication,
        settingsVm: SettingsViewModel,
        hasMandatoryModels: Boolean,
    ) {
        FirstRunOnboardingScreen(
            hasMandatoryModels = hasMandatoryModels,
            actions = HelpGuideActions(
                onOpenModels = {
                    app.settingsStore.markOnboardingCompleted()
                    showFirstRunGuide.value = false
                    pendingSettingsDestination.value = SettingsDestination.MODELS
                    selectedTab.value = AppTab.SETTINGS
                },
                onApplyRecommended = {
                    settingsVm.updateConfig(::applyRecommendedOcrConfig)
                },
                onStartApp = {
                    app.settingsStore.markOnboardingCompleted()
                    showFirstRunGuide.value = false
                    selectedTab.value = if (hasMandatoryModels) AppTab.LIBRARY else AppTab.SETTINGS
                },
            ),
        )
    }

    @Composable
    private fun WaraqaScaffoldBody(params: MainScaffoldParams) {
        Scaffold(
            bottomBar = {
                if (params.activeReaderBookId == null) {
                    WaraqaBottomBar(selectedTab.value) { selectedTab.value = it }
                }
            },
        ) { pad ->
            Column(modifier = Modifier.fillMaxSize().padding(pad)) {
                if (params.activeReaderBookId == null && intakeCoordinator.intakeNotice.isNotBlank()) {
                    ThrottledStatusBanner(
                        message = intakeCoordinator.intakeNotice,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab.value) {
                        AppTab.LIBRARY -> LibraryTabHost(
                            params.app,
                            params.config,
                            params.hasMandatoryModels,
                            showAddBookDialog.value,
                            pendingLibraryPrefill.value,
                            params.activeReaderBookId,
                            { showAddBookDialog.value = it },
                            { pendingLibraryPrefill.value = null },
                            params.onOpenReader,
                            {
                                pendingSettingsDestination.value = SettingsDestination.MODELS
                                selectedTab.value = AppTab.SETTINGS
                            },
                        )
                        AppTab.QUICK_IMAGE -> QuickImageScreen(
                            params.quickVm,
                            pendingQuickImages.value,
                            { pendingQuickImages.value = emptyList() },
                            {
                                pendingSettingsDestination.value = SettingsDestination.MODELS
                                selectedTab.value = AppTab.SETTINGS
                            },
                        )
                        AppTab.SETTINGS -> SettingsScreen(
                            viewModel = params.settingsVm,
                            initialDestination = pendingSettingsDestination.value,
                            onConsumeInitialDestination = { pendingSettingsDestination.value = null },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WaraqaBottomBar(currentTab: AppTab, onSelectTab: (AppTab) -> Unit) {
    NavigationBar {
        AppTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = currentTab == tab,
                onClick = { onSelectTab(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.labelAr) },
            )
        }
    }
}
