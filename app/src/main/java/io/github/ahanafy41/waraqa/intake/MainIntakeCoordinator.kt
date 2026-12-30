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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    private var stagingJob: Job? = null

    fun acceptIncomingIntent(scope: CoroutineScope, context: Context, intent: Intent?) {
        val raw = IncomingFileIntentParser.parseRawIntent(intent) ?: return
        if (intent != null) IncomingFileIntentParser.clearConsumedIntent(intent)
        launchStaging(scope) { IncomingFileStager.stageIncoming(context, raw) }
    }

    internal fun launchStaging(scope: CoroutineScope, stageAction: suspend () -> IncomingFileRequest): Job {
        stagingJob?.cancel()
        intakeNotice = MSG_STAGING_AR
        val job = scope.launch {
            try {
                pendingRequest = stageAction()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                intakeNotice = ERR_STAGING_FAILED_AR
            }
        }
        stagingJob = job
        return job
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
    ): ExternalPdfResolution = try {
        val cleanTitle = cleanTitleFromFile(file)
        val existing = findExistingPdfBook(app, file, cleanTitle)
        when {
            existing != null -> ExternalPdfResolution.OpenExisting(existing, MSG_OPENED_EXISTING_AR)
            !autoStart -> {
                val prefill = LibraryPrefillSource(listOf(file.usableUri), isPdf = true, suggestedTitle = cleanTitle)
                ExternalPdfResolution.ShowAddDialog(prefill, MSG_READY_FOR_REVIEW_AR)
            }
            else -> createBookDirectly(context, app, file, cleanTitle)
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (err: Throwable) {
        ExternalPdfResolution.Failed(err.message ?: ERR_OPEN_PDF_AR)
    }

    private suspend fun createBookDirectly(
        context: Context, app: WaraqaApplication, file: StagedIncomingFile, cleanTitle: String,
    ): ExternalPdfResolution {
        val created = createAndStartBook(context, app, listOf(file.usableUri), true, cleanTitle, "", emptyList())
        return created.fold(
            onSuccess = { bookId -> ExternalPdfResolution.CreatedAndOpen(bookId, MSG_STARTED_DIRECT_AR) },
            onFailure = { err -> ExternalPdfResolution.Failed(err.message ?: ERR_OPEN_PDF_AR) },
        )
    }

    private suspend fun findExistingPdfBook(
        app: WaraqaApplication, file: StagedIncomingFile, cleanTitle: String,
    ): String? = withContext(Dispatchers.IO) {
        val pageCount = runCatching {
            app.pdfRenderBridge.getPageCount(file.usableUri, file.localCopyPath?.let(::File))
        }.getOrDefault(0)
        val fingerprint = if (file.sizeBytes > 0L) "pdf:${file.displayName}:${file.sizeBytes}" else null
        app.bookStore.findDuplicateBook(file.originalUri.toString(), cleanTitle, pageCount, fingerprint)?.bookId
    }

    companion object {
        private const val DEFAULT_BOOK_PREFIX = "كتاب"
        internal const val MSG_STAGING_AR = "جارٍ تجهيز الملف الوارد..."
        internal const val ERR_STAGING_FAILED_AR = "تعذّر تجهيز الملف الوارد. تأكد من صلاحية الوصول للملف."
        private const val MSG_OPENED_EXISTING_AR = "تم فتح الكتاب الموجود في مكتبتك."
        private const val MSG_STARTED_DIRECT_AR = "بدأ تحويل الكتاب وفتحه في القارئ."
        private const val MSG_READY_FOR_REVIEW_AR = "تم تجهيز ملف PDF؛ يمكنك تعديل الإعدادات ثم بدء التحويل."
        private const val ERR_OPEN_PDF_AR = "تعذّر فتح ملف PDF."

        fun cleanTitleFromFile(file: StagedIncomingFile): String = cleanTitleFromDisplayName(file.displayName)

        fun cleanTitleFromDisplayName(displayName: String): String {
            val rawBase = displayName.substringBeforeLast('.', displayName)
            return PathSanitizer.sanitizeName(rawBase, fallbackPrefix = DEFAULT_BOOK_PREFIX)
        }
    }
}
