package io.github.ahanafy41.waraqa.intake

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import io.github.ahanafy41.waraqa.WaraqaApplication

private const val MSG_MODELS_REQUIRED_AR = "يرجى تحميل النماذج الأساسية أولاً لفتح الملف تلقائياً."
private const val MSG_QUICK_IMAGE_AR = "جارٍ قراءة الصورة تلقائياً..."
private const val MSG_MULTI_IMAGES_AR = "تم استقبال عدة صور؛ اختر طريقة القراءة."

@Composable
fun MainIntakeEffect(
    coordinator: MainIntakeCoordinator, context: Context, app: WaraqaApplication,
    hasMandatoryModels: Boolean, autoStartExternalPdf: Boolean,
    onOpenReader: (String) -> Unit, onShowAddBookDialog: (LibraryPrefillSource) -> Unit,
    onOpenQuickImages: (List<Uri>) -> Unit, onRequireModels: () -> Unit,
) {
    val request = coordinator.pendingRequest
    LaunchedEffect(request, hasMandatoryModels) {
        if (request == null) return@LaunchedEffect
        if (request is IncomingFileRequest.Unsupported) {
            coordinator.intakeNotice = request.reasonAr
            coordinator.consumePendingRequest()
            return@LaunchedEffect
        }
        if (!hasMandatoryModels) {
            coordinator.intakeNotice = MSG_MODELS_REQUIRED_AR
            onRequireModels()
            return@LaunchedEffect
        }
        coordinator.consumePendingRequest()
        dispatchSupportedRequest(coordinator, context, app, request, autoStartExternalPdf, onOpenReader, onShowAddBookDialog, onOpenQuickImages)
    }
    MultiImageRouteOverlay(coordinator, onShowAddBookDialog, onOpenQuickImages)
}

@Composable
private fun MultiImageRouteOverlay(
    coordinator: MainIntakeCoordinator,
    onShowAddBookDialog: (LibraryPrefillSource) -> Unit,
    onOpenQuickImages: (List<Uri>) -> Unit,
) {
    val multiImages = coordinator.pendingMultiImages ?: return
    IncomingImageRouteDialog(
        imageCount = multiImages.size,
        onQuickRead = {
            coordinator.clearMultiImages()
            coordinator.intakeNotice = MSG_QUICK_IMAGE_AR
            onOpenQuickImages(multiImages.map { it.usableUri })
        },
        onAddAsBook = {
            coordinator.clearMultiImages()
            val title = MainIntakeCoordinator.cleanTitleFromFile(multiImages.first())
            val prefill = LibraryPrefillSource(multiImages.map { it.usableUri }, isPdf = false, suggestedTitle = title)
            onShowAddBookDialog(prefill)
        },
        onDismiss = { coordinator.clearMultiImages() },
    )
}

private suspend fun dispatchSupportedRequest(
    coordinator: MainIntakeCoordinator,
    context: Context,
    app: WaraqaApplication,
    request: IncomingFileRequest,
    autoStartExternalPdf: Boolean,
    onOpenReader: (String) -> Unit,
    onShowAddBookDialog: (LibraryPrefillSource) -> Unit,
    onOpenQuickImages: (List<Uri>) -> Unit,
) {
    when (request) {
        is IncomingFileRequest.PdfBook -> handlePdfBook(
            coordinator, context, app, request.file, autoStartExternalPdf, onOpenReader, onShowAddBookDialog,
        )
        is IncomingFileRequest.SingleImage -> {
            coordinator.intakeNotice = MSG_QUICK_IMAGE_AR
            onOpenQuickImages(listOf(request.file.usableUri))
        }
        is IncomingFileRequest.MultipleImages -> {
            coordinator.intakeNotice = MSG_MULTI_IMAGES_AR
            coordinator.pendingMultiImages = request.files
        }
        is IncomingFileRequest.Unsupported -> coordinator.intakeNotice = request.reasonAr
    }
}

private suspend fun handlePdfBook(
    coordinator: MainIntakeCoordinator,
    context: Context,
    app: WaraqaApplication,
    file: StagedIncomingFile,
    autoStartExternalPdf: Boolean,
    onOpenReader: (String) -> Unit,
    onShowAddBookDialog: (LibraryPrefillSource) -> Unit,
) {
    when (val res = coordinator.resolveExternalPdfAction(context, app, file, autoStartExternalPdf)) {
        is ExternalPdfResolution.OpenExisting -> {
            coordinator.intakeNotice = res.noticeAr
            onOpenReader(res.bookId)
        }
        is ExternalPdfResolution.CreatedAndOpen -> {
            coordinator.intakeNotice = res.noticeAr
            onOpenReader(res.bookId)
        }
        is ExternalPdfResolution.ShowAddDialog -> {
            coordinator.intakeNotice = res.noticeAr
            onShowAddBookDialog(res.prefill)
        }
        is ExternalPdfResolution.Failed -> coordinator.intakeNotice = res.errorAr
    }
}
