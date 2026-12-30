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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ahanafy41.waraqa.intake.LibraryPrefillSource
import io.github.ahanafy41.waraqa.intake.MainIntakeCoordinator
import io.github.ahanafy41.waraqa.intake.MainIntakeEffect
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import io.github.ahanafy41.waraqa.ui.library.LibraryTabHost
import io.github.ahanafy41.waraqa.ui.quick.QuickImageScreen
import io.github.ahanafy41.waraqa.ui.quick.QuickImageViewModel
import io.github.ahanafy41.waraqa.ui.settings.SettingsScreen
import io.github.ahanafy41.waraqa.ui.settings.SettingsViewModel
import io.github.ahanafy41.waraqa.ui.theme.WaraqaTheme

private enum class AppTab(val labelAr: String, val icon: ImageVector) {
    LIBRARY("المكتبة", Icons.Filled.Home),
    QUICK_IMAGE("قراءة صورة", Icons.Filled.Search),
    SETTINGS("الإعدادات", Icons.Filled.Settings),
}

class MainActivity : ComponentActivity() {
    private val selectedTab = mutableStateOf(AppTab.LIBRARY)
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
        if (!ModelManifest.hasMandatoryModels(app.modelsDir)) selectedTab.value = AppTab.SETTINGS
        intakeCoordinator.acceptIncomingIntent(lifecycleScope, applicationContext, intent)
        setContent { WaraqaTheme { WaraqaAppHost(app) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intakeCoordinator.acceptIncomingIntent(lifecycleScope, applicationContext, intent)
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Composable
    private fun WaraqaAppHost(app: WaraqaApplication) {
        val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(app, app.settingsStore, app.manifestData, app.modelsDir, app.filesDir, app.memoryGuard, app.updateChecker, app.updateInstaller))
        val quickVm: QuickImageViewModel = viewModel(factory = QuickImageViewModel.Factory(app.imageInputSource, app.pythonEngineClient, app.ortBridge, app.settingsStore, app.modelsDir, app.arabicFontPath, app.cacheDir, app.audioCuePlayer))
        val settingsState by settingsVm.uiState.collectAsState()
        var activeReaderBookId by remember { mutableStateOf<String?>(null) }
        BackHandler(enabled = activeReaderBookId != null) { activeReaderBookId = null }
        MainIntakeEffect(
            coordinator = intakeCoordinator, context = this, app = app,
            hasMandatoryModels = settingsState.hasMandatoryModels,
            autoStartExternalPdf = settingsState.config.autoStartExternalPdf,
            onOpenReader = { id -> selectedTab.value = AppTab.LIBRARY; activeReaderBookId = id },
            onShowAddBookDialog = { src -> pendingLibraryPrefill.value = src; showAddBookDialog.value = true; selectedTab.value = AppTab.LIBRARY },
            onOpenQuickImages = { uris -> pendingQuickImages.value = uris; activeReaderBookId = null; selectedTab.value = AppTab.QUICK_IMAGE },
            onRequireModels = { selectedTab.value = AppTab.SETTINGS },
        )
        WaraqaScaffoldBody(app, settingsVm, quickVm, settingsState.config, settingsState.hasMandatoryModels, activeReaderBookId) { activeReaderBookId = it }
    }

    @Composable
    private fun WaraqaScaffoldBody(
        app: WaraqaApplication, settingsVm: SettingsViewModel, quickVm: QuickImageViewModel,
        config: io.github.ahanafy41.waraqa.domain.OcrConfig, hasMandatoryModels: Boolean,
        activeReaderBookId: String?, onOpenReader: (String?) -> Unit,
    ) {
        Scaffold(bottomBar = { if (activeReaderBookId == null) WaraqaBottomBar(selectedTab.value) { selectedTab.value = it } }) { pad ->
            Column(modifier = Modifier.fillMaxSize().padding(pad)) {
                if (activeReaderBookId == null && intakeCoordinator.intakeNotice.isNotBlank()) {
                    ThrottledStatusBanner(message = intakeCoordinator.intakeNotice, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab.value) {
                        AppTab.LIBRARY -> LibraryTabHost(
                            app, config, hasMandatoryModels, showAddBookDialog.value, pendingLibraryPrefill.value, activeReaderBookId,
                            { showAddBookDialog.value = it }, { pendingLibraryPrefill.value = null }, onOpenReader, { selectedTab.value = AppTab.SETTINGS },
                        )
                        AppTab.QUICK_IMAGE -> QuickImageScreen(quickVm, pendingQuickImages.value, { pendingQuickImages.value = emptyList() }, { selectedTab.value = AppTab.SETTINGS })
                        AppTab.SETTINGS -> SettingsScreen(settingsVm)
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
            NavigationBarItem(selected = currentTab == tab, onClick = { onSelectTab(tab) }, icon = { Icon(tab.icon, contentDescription = null) }, label = { Text(tab.labelAr) })
        }
    }
}
