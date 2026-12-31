package io.github.ahanafy41.waraqa.service

import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.BookStatus
import io.github.ahanafy41.waraqa.domain.ExportFormat
import io.github.ahanafy41.waraqa.domain.JobProgress
import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import io.github.ahanafy41.waraqa.domain.OcrConfig
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class BookRunRequest(
    val bookId: String,
    val config: OcrConfig,
    val engineConfigJson: String,
    val autoExportFormats: List<ExportFormat> = emptyList(),
)

private data class PageStepParams(
    val bookMeta: BookMeta,
    val pageNumber: Int,
    val upcomingPage: Int?,
    val prefetcher: PageRenderPrefetcher,
    val request: BookRunRequest,
)

private data class TerminalReport(
    val meta: BookMeta,
    val completedCount: Int,
    val total: Int,
    val status: BookStatus,
    val msgAr: String,
)

class BookJobRunner(
    private val bookRepository: BookRepository,
    private val pageRenderer: PageImageRenderer,
    private val pageAnalyzer: PageAnalyzer,
    private val bookExporter: BookExporter? = null,
    private val onAfterPage: (MemoryPolicy) -> Unit = {},
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val priorityPageProvider: () -> Int? = { null },
    private val onPageTiming: (Int, Long, Long, Long) -> Unit = { _, _, _, _ -> },
) {
    suspend fun runBook(
        request: BookRunRequest,
        isCancelled: () -> Boolean,
        onProgress: (JobProgress) -> Unit,
    ): JobProgress {
        val initialMeta = bookRepository.loadMeta(request.bookId)
            ?: return JobProgress(
                bookId = request.bookId,
                status = BookStatus.ERROR,
                messageAr = ERR_NOT_FOUND_AR,
            ).also(onProgress)
        val targetPages = resolveTargetPages(initialMeta)
        if (targetPages.isEmpty()) {
            return finishCompleted(initialMeta, 0, request, isCancelled, onProgress)
        }
        return runPageLoop(initialMeta, targetPages, request, isCancelled, onProgress)
    }

    private suspend fun runPageLoop(
        initialMeta: BookMeta,
        targetPages: List<Int>,
        request: BookRunRequest,
        isCancelled: () -> Boolean,
        onProgress: (JobProgress) -> Unit,
    ): JobProgress {
        val targetSet = targetPages.toSet()
        val completedSet = bookRepository.loadCompletedPageNumbers(initialMeta.bookId).toMutableSet()
        val allowPrefetch = request.config.enableRenderPipelining &&
            request.config.memoryPolicy != MemoryPolicy.ALWAYS_EVICT
        val prefetcher = PageRenderPrefetcher(pageRenderer, allowPrefetch, clockMillis)
        var cursorPage = targetPages.firstOrNull() ?: 1
        var currentMeta = saveUpdatedMeta(initialMeta, completedSet.count { it in targetSet }, BookStatus.RUNNING)
        onProgress(buildProgress(currentMeta, targetPages.size, BookStatus.RUNNING, MSG_RUNNING_AR))
        try {
            while (completedSet.count { it in targetSet } < targetSet.size) {
                val doneCount = completedSet.count { it in targetSet }
                if (isCancelled()) {
                    return markTerminal(
                        TerminalReport(currentMeta, doneCount, targetPages.size, BookStatus.PAUSED, MSG_PAUSED_AR),
                        onProgress,
                    )
                }
                val nextPage = pickNextPage(targetPages, targetSet, completedSet, cursorPage) ?: break
                cursorPage = nextPage + 1
                val upcoming = pickNextPage(targetPages, targetSet, completedSet + nextPage, cursorPage)
                val step = PageStepParams(currentMeta, nextPage, upcoming, prefetcher, request)
                val failureReason = executePageStep(step, isCancelled)
                if (failureReason != null) {
                    return handleStepFailure(failureReason, currentMeta, doneCount, targetPages.size, onProgress)
                }
                completedSet.add(nextPage)
                currentMeta = saveUpdatedMeta(currentMeta, completedSet.count { it in targetSet }, BookStatus.RUNNING)
                onProgress(buildProgress(currentMeta, targetPages.size, BookStatus.RUNNING, MSG_RUNNING_AR))
            }
        } catch (cancelled: CancellationException) {
            val doneCount = completedSet.count { it in targetSet }
            withContext(NonCancellable) {
                markTerminal(
                    TerminalReport(currentMeta, doneCount, targetPages.size, BookStatus.PAUSED, MSG_PAUSED_AR),
                    onProgress,
                )
            }
            throw cancelled
        } finally {
            withContext(NonCancellable) {
                prefetcher.closeAndCleanup()
            }
        }
        return finishCompleted(currentMeta, targetPages.size, request, isCancelled, onProgress)
    }

    private fun handleStepFailure(
        reason: String,
        meta: BookMeta,
        completedCount: Int,
        total: Int,
        onProgress: (JobProgress) -> Unit,
    ): JobProgress {
        val status = if (reason == OUTCOME_CANCELLED) BookStatus.PAUSED else BookStatus.ERROR
        val message = if (reason == OUTCOME_CANCELLED) MSG_PAUSED_AR else reason
        return markTerminal(TerminalReport(meta, completedCount, total, status, message), onProgress)
    }

    private fun pickNextPage(
        targetPages: List<Int>,
        targetSet: Set<Int>,
        completedSet: Set<Int>,
        cursorPage: Int,
    ): Int? {
        val requestedPage = priorityPageProvider()
        if (requestedPage != null && requestedPage in targetSet && requestedPage !in completedSet) {
            return requestedPage
        }
        return targetPages.firstOrNull { it >= cursorPage && it !in completedSet }
            ?: targetPages.firstOrNull { it !in completedSet }
    }

    private suspend fun executePageStep(
        step: PageStepParams,
        isCancelled: () -> Boolean,
    ): String? {
        var stagedImage: File? = null
        return try {
            val fetched = step.prefetcher.takeOrRender(step.bookMeta, step.pageNumber)
            stagedImage = fetched.file
            step.prefetcher.prefetchIfIdle(step.bookMeta, step.upcomingPage)
            val analyzeStartMs = clockMillis()
            val rawEnvelope = pageAnalyzer.analyzePage(
                stagedImage.absolutePath,
                step.pageNumber,
                step.request.engineConfigJson,
            )
            val analyzeMs = (clockMillis() - analyzeStartMs).coerceAtLeast(0L)
            parseEnvelopeError(rawEnvelope)?.let { return it }
            bookRepository.savePageJson(step.bookMeta.bookId, step.pageNumber, rawEnvelope)
            runCatching { onPageTiming(step.pageNumber, fetched.renderMs, analyzeMs, fetched.renderMs + analyzeMs) }
            null
        } catch (exc: CancellationException) {
            if (isCancelled()) OUTCOME_CANCELLED else throw exc
        } catch (exc: Throwable) {
            exc.message?.takeIf { it.isNotBlank() } ?: ERR_PAGE_AR
        } finally {
            stagedImage?.let { file -> runCatching { if (file.exists()) file.delete() } }
            runCatching { onAfterPage(step.request.config.memoryPolicy) }
        }
    }

    private suspend fun finishCompleted(
        bookMeta: BookMeta,
        totalPages: Int,
        request: BookRunRequest,
        isCancelled: () -> Boolean,
        onProgress: (JobProgress) -> Unit,
    ): JobProgress {
        val finalMeta = saveUpdatedMeta(bookMeta, totalPages, BookStatus.COMPLETED)
        if (request.autoExportFormats.isNotEmpty() && bookExporter != null && !isCancelled()) {
            onProgress(buildProgress(finalMeta, totalPages, BookStatus.RUNNING, MSG_EXPORTING_AR))
            bookExporter.exportBook(finalMeta, request.autoExportFormats, request.config).exceptionOrNull()?.let { err ->
                val message = err.message?.takeIf { it.isNotBlank() } ?: ERR_EXPORT_AR
                return buildProgress(finalMeta, totalPages, BookStatus.ERROR, message).also(onProgress)
            }
        }
        return buildProgress(finalMeta, totalPages, BookStatus.COMPLETED, MSG_DONE_AR).also(onProgress)
    }

    private fun markTerminal(report: TerminalReport, onProgress: (JobProgress) -> Unit): JobProgress {
        val updated = saveUpdatedMeta(report.meta, report.completedCount, report.status)
        return buildProgress(updated, report.total, report.status, report.msgAr).also(onProgress)
    }

    private fun saveUpdatedMeta(meta: BookMeta, completedCount: Int, status: BookStatus): BookMeta {
        val fresh = bookRepository.loadMeta(meta.bookId) ?: meta
        val updated = fresh.copy(
            completedPages = completedCount,
            status = status,
            updatedAtEpochMs = clockMillis(),
        )
        bookRepository.saveMeta(updated)
        return updated
    }

    private fun resolveTargetPages(meta: BookMeta): List<Int> =
        if (meta.requestedPages.isNotEmpty()) {
            meta.requestedPages.filter { it >= 1 }.distinct().sorted()
        } else if (meta.totalPages > 0) {
            (1..meta.totalPages).toList()
        } else {
            emptyList()
        }

    private fun buildProgress(meta: BookMeta, total: Int, status: BookStatus, msgAr: String): JobProgress =
        JobProgress(meta.bookId, meta.title, meta.completedPages, total, status, msgAr)

    private fun parseEnvelopeError(rawEnvelope: String): String? {
        val obj = runCatching { JSON_CODEC.parseToJsonElement(rawEnvelope).jsonObject }.getOrNull()
            ?: return ERR_BAD_JSON_AR
        if (obj["ok"]?.jsonPrimitive?.booleanOrNull == true) {
            return null
        }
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
