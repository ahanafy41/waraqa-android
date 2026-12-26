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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.ui.components.AudioCuePlayer
import io.github.ahanafy41.waraqa.ui.library.LibraryTabHost
import io.github.ahanafy41.waraqa.ui.quick.QuickImageScreen
import io.github.ahanafy41.waraqa.ui.quick.QuickImageViewModel
import io.github.ahanafy41.waraqa.ui.settings.SettingsScreen
import io.github.ahanafy41.waraqa.ui.settings.SettingsViewModel
import io.github.ahanafy41.waraqa.ui.theme.WaraqaTheme

private enum class AppTab(val labelAr: String, val icon: ImageVector) {
    LIBRARY("المكتبة", Icons.AutoMirrored.Filled.MenuBook),
    QUICK_IMAGE("قراءة صورة", Icons.Filled.Image),
    SETTINGS("الإعدادات", Icons.Filled.Settings),
}

class MainActivity : ComponentActivity() {
    private lateinit var audioCuePlayer: AudioCuePlayer
    private val selectedTab = mutableStateOf(AppTab.LIBRARY)
    private val pendingSharedImage = mutableStateOf<Uri?>(null)
    private val pendingSharedPdf = mutableStateOf<Uri?>(null)
    private val showAddBookDialog = mutableStateOf(false)
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioCuePlayer = AudioCuePlayer(this)
        requestNotificationsIfNeeded()
        val app = application as WaraqaApplication
        if (!ModelManifest.hasMandatoryModels(app.modelsDir)) selectedTab.value = AppTab.SETTINGS
        handleIncomingIntent(intent, app)
        setContent { WaraqaTheme { WaraqaAppHost(app) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent, application as WaraqaApplication)
    }

    override fun onDestroy() {
        if (::audioCuePlayer.isInitialized) audioCuePlayer.release()
        super.onDestroy()
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun handleIncomingIntent(incoming: Intent?, app: WaraqaApplication) {
        if (incoming?.action != Intent.ACTION_SEND) return
        val streamUri = IntentCompat.getParcelableExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java) ?: return
        val ready = ModelManifest.hasMandatoryModels(app.modelsDir)
        val mime = incoming.type.orEmpty()
        when {
            mime.startsWith("image/") -> { pendingSharedImage.value = streamUri; selectedTab.value = if (ready) AppTab.QUICK_IMAGE else AppTab.SETTINGS }
            mime == "application/pdf" -> { pendingSharedPdf.value = streamUri; showAddBookDialog.value = ready; selectedTab.value = if (ready) AppTab.LIBRARY else AppTab.SETTINGS }
        }
    }

    @Composable
    private fun WaraqaAppHost(app: WaraqaApplication) {
        val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(app, app.settingsStore, app.manifestData, app.modelsDir, app.filesDir, app.memoryGuard, app.updateChecker, app.updateInstaller))
        val quickVm: QuickImageViewModel = viewModel(factory = QuickImageViewModel.Factory(app.imageInputSource, app.pythonEngineClient, app.settingsStore, app.modelsDir, app.arabicFontPath, app.cacheDir, audioCuePlayer))
        val settingsState by settingsVm.uiState.collectAsState()
        var activeReaderBookId by remember { mutableStateOf<String?>(null) }
        BackHandler(enabled = activeReaderBookId != null) { activeReaderBookId = null }
        Scaffold(bottomBar = { if (activeReaderBookId == null) WaraqaBottomBar(selectedTab.value) { selectedTab.value = it } }) { pad ->
            Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                when (selectedTab.value) {
                    AppTab.LIBRARY -> LibraryTabHost(
                        app, settingsState.config, settingsState.hasMandatoryModels, showAddBookDialog.value, pendingSharedPdf.value, activeReaderBookId,
                        { showAddBookDialog.value = it }, { pendingSharedPdf.value = null }, { activeReaderBookId = it }, { selectedTab.value = AppTab.SETTINGS },
                    )
                    AppTab.QUICK_IMAGE -> QuickImageScreen(quickVm, pendingSharedImage.value, { pendingSharedImage.value = null }, { selectedTab.value = AppTab.SETTINGS })
                    AppTab.SETTINGS -> SettingsScreen(settingsVm)
                }
            }
        }
    }
}

@Composable
private fun WaraqaBottomBar(currentTab: AppTab, onSelectTab: (AppTab) -> Unit) {
    NavigationBar {
        AppTab.entries.forEach { tab ->
            NavigationBarItem(selected = currentTab == tab, onClick = { onSelectTab(tab) }, icon = { Icon(tab.icon, contentDescription = tab.labelAr) }, label = { Text(tab.labelAr) })
        }
    }
}
