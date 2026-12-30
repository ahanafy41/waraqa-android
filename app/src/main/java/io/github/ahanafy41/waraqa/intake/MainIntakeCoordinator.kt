package io.github.ahanafy41.waraqa.intake

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ahanafy41.waraqa.WaraqaApplication
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import io.github.ahanafy41.waraqa.ui.library.createAndStartBook
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class ExternalPdfResolution {
    data class OpenExisting(val bookId: String, val noticeAr: String) : ExternalPdfResolution()
    data class CreatedAndOpen(val bookId: String, val noticeAr: String) : ExternalPdfResolution()
    data class ShowAddDialog(val prefill: LibraryPrefillSource, val noticeAr: String) : ExternalPdfResolution()
    data class Failed(val errorAr: String) : ExternalPdfResolution()
}

class MainIntakeCoordinator {
    var pendingRequest by mutableStateOf<IncomingFileRequest?>(null)
    var pendingMultiImages by mutableStateOf<List<StagedIncomingFile>?>(null)
    var intakeNotice by mutableStateOf("")

    fun acceptIncomingIntent(scope: CoroutineScope, context: Context, intent: Intent?) {
        val raw = IncomingFileIntentParser.parseRawIntent(intent) ?: return
        if (intent != null) IncomingFileIntentParser.clearConsumedIntent(intent)
        intakeNotice = MSG_STAGING_AR
        scope.launch {
            val staged = IncomingFileStager.stageIncoming(context, raw)
            pendingRequest = staged
        }
    }

    fun consumePendingRequest() {
        pendingRequest = null
    }

    fun clearMultiImages() {
        pendingMultiImages = null
    }

    suspend fun resolveExternalPdfAction(
        context: Context,
        app: WaraqaApplication,
        file: StagedIncomingFile,
        autoStart: Boolean,
    ): ExternalPdfResolution {
        val cleanTitle = cleanTitleFromFile(file)
        val existing = findExistingPdfBook(app, file, cleanTitle)
        if (existing != null) {
            return ExternalPdfResolution.OpenExisting(existing, MSG_OPENED_EXISTING_AR)
        }
        if (!autoStart) {
            val prefill = LibraryPrefillSource(listOf(file.usableUri), isPdf = true, suggestedTitle = cleanTitle)
            return ExternalPdfResolution.ShowAddDialog(prefill, MSG_READY_FOR_REVIEW_AR)
        }
        val created = createAndStartBook(context, app, listOf(file.usableUri), true, cleanTitle, "", emptyList())
        return created.fold(
            onSuccess = { bookId -> ExternalPdfResolution.CreatedAndOpen(bookId, MSG_STARTED_DIRECT_AR) },
            onFailure = { err -> ExternalPdfResolution.Failed(err.message ?: ERR_OPEN_PDF_AR) },
        )
    }

    private suspend fun findExistingPdfBook(
        app: WaraqaApplication,
        file: StagedIncomingFile,
        cleanTitle: String,
    ): String? = withContext(Dispatchers.IO) {
        val pageCount = runCatching {
            app.pdfRenderBridge.getPageCount(file.usableUri, file.localCopyPath?.let(::File))
        }.getOrDefault(0)
        val fingerprint = if (file.sizeBytes > 0L) "pdf:${file.displayName}:${file.sizeBytes}" else null
        app.bookStore.findDuplicateBook(file.originalUri.toString(), cleanTitle, pageCount, fingerprint)?.bookId
    }

    companion object {
        private const val DEFAULT_BOOK_PREFIX = "كتاب"
        private const val MSG_STAGING_AR = "جارٍ تجهيز الملف الوارد..."
        private const val MSG_OPENED_EXISTING_AR = "تم فتح الكتاب الموجود في مكتبتك."
        private const val MSG_STARTED_DIRECT_AR = "بدأ تحويل الكتاب وفتحه في القارئ."
        private const val MSG_READY_FOR_REVIEW_AR = "تم تجهيز ملف PDF؛ يمكنك تعديل الإعدادات ثم بدء التحويل."
        private const val ERR_OPEN_PDF_AR = "تعذّر فتح ملف PDF."

        fun cleanTitleFromFile(file: StagedIncomingFile): String {
            val rawBase = file.displayName.substringBeforeLast('.', file.displayName)
            return PathSanitizer.sanitizeName(rawBase, fallbackPrefix = DEFAULT_BOOK_PREFIX)
        }
    }
}
