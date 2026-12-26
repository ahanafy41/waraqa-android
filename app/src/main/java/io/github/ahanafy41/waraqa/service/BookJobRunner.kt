package io.github.ahanafy41.waraqa.service

import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.storage.BookStore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

interface PageImageRenderer {
    fun renderPage(bookMeta: BookMeta, pageNumber: Int): File
}

fun interface PageAnalyzer {
    suspend fun analyzePage(imagePath: String, pageNumber: Int, configJson: String): String
}

interface BookRepository {
    fun loadMeta(bookId: String): BookMeta?
    fun saveMeta(meta: BookMeta)
    fun loadCompletedPageNumbers(bookId: String): Set<Int>
    fun savePageJson(bookId: String, pageNumber: Int, rawPageJson: String)
}

internal class StoreBookRepository(private val bookStore: BookStore) : BookRepository {
    override fun loadMeta(bookId: String): BookMeta? = bookStore.loadMeta(bookId)
    override fun saveMeta(meta: BookMeta) = bookStore.saveMeta(meta)
    override fun loadCompletedPageNumbers(bookId: String): Set<Int> = bookStore.loadCompletedPageNumbers(bookId)
    override fun savePageJson(bookId: String, pageNumber: Int, rawPageJson: String) = bookStore.savePageJson(bookId, pageNumber, rawPageJson)
}

class BookJobRunner(
    private val bookRepository: BookRepository,
    private val pageRenderer: PageImageRenderer,
    private val pageAnalyzer: PageAnalyzer,
    private val bookExporter: BookExporter? = null,
    private val onAfterPage: (MemoryPolicy) -> Unit = {},
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    suspend fun runBook(
        bookId: String, config: OcrConfig, engineConfigJson: String, autoExportFormats: List<ExportFormat> = emptyList(),
        isCancelled: () -> Boolean, onProgress: (JobProgress) -> Unit,
    ): JobProgress {
        val initialMeta = bookRepository.loadMeta(bookId)
            ?: return JobProgress(bookId = bookId, status = BookStatus.ERROR, messageAr = ERR_NOT_FOUND_AR).also(onProgress)
        val targetPages = resolveTargetPages(initialMeta)
        if (targetPages.isEmpty()) return finishCompleted(initialMeta, 0, config, autoExportFormats, isCancelled, onProgress)
        return runPageLoop(initialMeta, targetPages, config, engineConfigJson, autoExportFormats, isCancelled, onProgress)
    }

    private suspend fun runPageLoop(
        initialMeta: BookMeta, targetPages: List<Int>, config: OcrConfig, engineConfigJson: String,
        autoExportFormats: List<ExportFormat>, isCancelled: () -> Boolean, onProgress: (JobProgress) -> Unit,
    ): JobProgress {
        val completedSet = bookRepository.loadCompletedPageNumbers(initialMeta.bookId).toMutableSet()
        var currentMeta = saveUpdatedMeta(initialMeta, completedSet.count { it in targetPages }, BookStatus.RUNNING)
        onProgress(buildProgress(currentMeta, targetPages.size, BookStatus.RUNNING, MSG_RUNNING_AR))
        for (pageNumber in targetPages) {
            if (pageNumber in completedSet) continue
            if (isCancelled()) return markTerminal(currentMeta, targetPages.size, BookStatus.PAUSED, MSG_PAUSED_AR, onProgress)
            val failureReason = executePageStep(currentMeta, pageNumber, engineConfigJson, config.memoryPolicy, isCancelled)
            if (failureReason == OUTCOME_CANCELLED) return markTerminal(currentMeta, targetPages.size, BookStatus.PAUSED, MSG_PAUSED_AR, onProgress)
            if (failureReason != null) return markTerminal(currentMeta, targetPages.size, BookStatus.ERROR, failureReason, onProgress)
            completedSet.add(pageNumber)
            currentMeta = saveUpdatedMeta(currentMeta, completedSet.count { it in targetPages }, BookStatus.RUNNING)
            onProgress(buildProgress(currentMeta, targetPages.size, BookStatus.RUNNING, MSG_RUNNING_AR))
        }
        return finishCompleted(currentMeta, targetPages.size, config, autoExportFormats, isCancelled, onProgress)
    }

    private suspend fun executePageStep(
        bookMeta: BookMeta, pageNumber: Int, engineConfigJson: String, memoryPolicy: MemoryPolicy, isCancelled: () -> Boolean,
    ): String? {
        var stagedImage: File? = null
        return try {
            stagedImage = pageRenderer.renderPage(bookMeta, pageNumber)
            val rawEnvelope = pageAnalyzer.analyzePage(stagedImage.absolutePath, pageNumber, engineConfigJson)
            parseEnvelopeError(rawEnvelope)?.let { return it }
            bookRepository.savePageJson(bookMeta.bookId, pageNumber, rawEnvelope)
            null
        } catch (exc: CancellationException) {
            if (isCancelled()) OUTCOME_CANCELLED else throw exc
        } catch (exc: Throwable) {
            exc.message?.takeIf { it.isNotBlank() } ?: ERR_PAGE_AR
        } finally {
            stagedImage?.let { file -> runCatching { if (file.exists()) file.delete() } }
            runCatching { onAfterPage(memoryPolicy) }
        }
    }

    private suspend fun finishCompleted(
        bookMeta: BookMeta, totalPages: Int, config: OcrConfig, autoExportFormats: List<ExportFormat>,
        isCancelled: () -> Boolean, onProgress: (JobProgress) -> Unit,
    ): JobProgress {
        val finalMeta = saveUpdatedMeta(bookMeta, totalPages, BookStatus.COMPLETED)
        if (autoExportFormats.isNotEmpty() && bookExporter != null && !isCancelled()) {
            onProgress(buildProgress(finalMeta, totalPages, BookStatus.RUNNING, MSG_EXPORTING_AR))
            bookExporter.exportBook(finalMeta, autoExportFormats, config).exceptionOrNull()?.let { exportErr ->
                return buildProgress(finalMeta, totalPages, BookStatus.ERROR, exportErr.message?.takeIf { it.isNotBlank() } ?: ERR_EXPORT_AR).also(onProgress)
            }
        }
        return buildProgress(finalMeta, totalPages, BookStatus.COMPLETED, MSG_DONE_AR).also(onProgress)
    }

    private fun markTerminal(meta: BookMeta, total: Int, status: BookStatus, msgAr: String, onProgress: (JobProgress) -> Unit): JobProgress =
        buildProgress(saveUpdatedMeta(meta, meta.completedPages, status), total, status, msgAr).also(onProgress)
    private fun saveUpdatedMeta(meta: BookMeta, completedCount: Int, status: BookStatus): BookMeta =
        meta.copy(completedPages = completedCount, status = status, updatedAtEpochMs = clockMillis()).also(bookRepository::saveMeta)
    private fun resolveTargetPages(meta: BookMeta): List<Int> =
        if (meta.requestedPages.isNotEmpty()) meta.requestedPages.filter { it >= 1 }.distinct().sorted()
        else if (meta.totalPages > 0) (1..meta.totalPages).toList() else emptyList()
    private fun buildProgress(meta: BookMeta, total: Int, status: BookStatus, msgAr: String): JobProgress =
        JobProgress(meta.bookId, meta.title, meta.completedPages, total, status, msgAr)

    private fun parseEnvelopeError(rawEnvelope: String): String? {
        val obj = runCatching { JSON_CODEC.parseToJsonElement(rawEnvelope).jsonObject }.getOrNull() ?: return ERR_BAD_JSON_AR
        if (obj["ok"]?.jsonPrimitive?.booleanOrNull == true) return null
        return when (obj["errorCode"]?.jsonPrimitive?.contentOrNull) {
            "MODEL_MISSING" -> ERR_MODEL_MISSING_AR
            "OOM" -> ERR_OOM_AR
            "CORRUPT_IMAGE" -> ERR_CORRUPT_IMAGE_AR
            else -> obj["message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: ERR_PAGE_AR
        }
    }

    companion object {
        private const val OUTCOME_CANCELLED = "__CANCELLED__"
        private const val MSG_RUNNING_AR = "جارٍ التحويل..."
        private const val MSG_EXPORTING_AR = "جارٍ تصدير الملفات..."
        private const val MSG_DONE_AR = "اكتمل التحويل بنجاح."
        private const val MSG_PAUSED_AR = "توقف مؤقت — اضغط استئناف"
        private const val ERR_NOT_FOUND_AR = "لم يتم العثور على بيانات الكتاب."
        private const val ERR_BAD_JSON_AR = "تعذّر قراءة نتيجة محرك التعرف."
        private const val ERR_MODEL_MISSING_AR = "النماذج الأساسية غير مثبتة؛ يرجى تنزيلها أولاً."
        private const val ERR_OOM_AR = "الذاكرة غير كافية لقراءة الصفحة؛ فعّل وضع الأجهزة الضعيفة."
        private const val ERR_CORRUPT_IMAGE_AR = "تعذّر قراءة صورة الصفحة لأنها تالفة."
        private const val ERR_EXPORT_AR = "اكتملت القراءة لكن تعذّر التصدير."
        private const val ERR_PAGE_AR = "حدث خطأ أثناء معالجة الصفحة."
        private val JSON_CODEC = Json { ignoreUnknownKeys = true }
    }
}
