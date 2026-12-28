package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.ExecutionProviderMode
import io.github.ahanafy41.waraqa.domain.OcrConfig
import io.github.ahanafy41.waraqa.models.MnnModelPack
import io.github.ahanafy41.waraqa.models.ModelManifest
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ExecutionProviderPrefsBlock(
    config: OcrConfig,
    onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modelsDir = remember(context) { ModelManifest.resolveModelsDir(context.filesDir) }
    var mnnReady by remember { mutableStateOf(MnnModelPack.migrateLegacyIfNeeded(context.filesDir, modelsDir)) }
    var isDownloadingMnn by remember { mutableStateOf(false) }
    var mnnNotice by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = modifier.fillMaxWidth()) {
        Text(text = "محرك ومسرّع تنفيذ النموذج", style = MaterialTheme.typography.titleMedium)
        ProviderRadioList(config, onUpdateConfig)
        MnnPackActionBlock(mnnReady, isDownloadingMnn, mnnNotice) {
            isDownloadingMnn = true
            scope.launch {
                val ok = runCatching { withContext(Dispatchers.IO) { MnnModelPack.downloadPack(modelsDir) { msg -> mnnNotice = msg } } }.getOrDefault(false)
                mnnReady = ok || MnnModelPack.isInstalled(modelsDir)
                isDownloadingMnn = false
                mnnNotice = if (mnnReady) "تم تحميل نماذج MNN السريعة بنجاح! اختر وضع MNN أعلاه." else "تعذّر تحميل نماذج MNN؛ تحقق من الإنترنت."
            }
        }
    }
}

@Composable
private fun ProviderRadioList(config: OcrConfig, onUpdateConfig: ((OcrConfig) -> OcrConfig) -> Unit) {
    val choices = listOf(
        ExecutionProviderMode.CPU_MLAS to "ONNX — المعالج (CPU MLAS، افتراضي)",
        ExecutionProviderMode.NNAPI to "ONNX — مسرّع العتاد (NNAPI GPU/NPU)",
        ExecutionProviderMode.XNNPACK_LIGHT to "ONNX — XNNPACK للنماذج الخفيفة",
        ExecutionProviderMode.MNN_CPU_FP16 to "MNN FP16 — المعالج (أسرع 4x على Cortex-A55)",
        ExecutionProviderMode.MNN_OPENCL_GPU to "MNN FP16 — كارت الشاشة (OpenCL GPU)",
        ExecutionProviderMode.MNN_VULKAN_GPU to "MNN FP16 — كارت الشاشة (Vulkan GPU)",
    )
    Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        choices.forEach { (mode, label) ->
            AccessibleRadioRow(label, config.executionProvider == mode) { onUpdateConfig { it.copy(executionProvider = mode) } }
        }
    }
}

@Composable
private fun MnnPackActionBlock(mnnReady: Boolean, isDownloading: Boolean, notice: String, onDownload: () -> Unit) {
    val label = when {
        isDownloading -> "جارٍ تحميل نماذج MNN..."
        mnnReady -> "نماذج MNN السريعة جاهزة ومفعلة (إعادة التحميل)"
        else -> "تحميل نماذج MNN السريعة (~25 ميجا)"
    }
    AccessibleButton(label = label, onClick = onDownload, enabled = !isDownloading, modifier = Modifier.fillMaxWidth())
    ThrottledStatusBanner(message = notice)
}
