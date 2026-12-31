package io.github.ahanafy41.waraqa.service

import android.net.Uri
import io.github.ahanafy41.waraqa.bridge.*
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.storage.*
import io.github.ahanafy41.waraqa.ui.components.AudioCuePlayer
import java.io.File
import java.util.Locale
import kotlinx.serialization.json.*

interface OcrServiceDependencies {
    val bookStore: BookStore
    val settingsStore: SettingsStore
    val pdfRenderBridge: PdfRenderBridge
    val imageInputSource: ImageInputSource
    val pythonEngineClient: PythonEngineClient
    val ortBridge: OrtBridge
    val memoryGuard: MemoryGuard
    val audioCuePlayer: AudioCuePlayer
    val modelsDir: File
    val arabicFontPath: String
    fun releaseResourcesOnTaskRemoved() {}
}

interface BookExporter {
    suspend fun exportBook(bookMeta: BookMeta, formats: List<ExportFormat>, config: OcrConfig): Result<List<ExportFileResult>>
}

class BookExportCoordinator(
    private val bookStore: BookStore,
    private val pythonClient: PythonEngineClient,
    private val pdfRenderBridge: PdfRenderBridge,
    private val imageInputSource: ImageInputSource,
    private val cacheDir: File,
    private val modelsDir: File,
    private val arabicFontPath: String,
) : BookExporter, PageImageRenderer {

    override fun renderPage(bookMeta: BookMeta, pageNumber: Int): File {
        val stagedFile = allocateStageFile(bookMeta.bookId, pageNumber, STAGE_OCR_PREFIX, EXT_JPG)
        return renderBookPage(bookMeta, pageNumber, stagedFile, asJpeg = true)
    }

    override suspend fun exportBook(bookMeta: BookMeta, formats: List<ExportFormat>, config: OcrConfig): Result<List<ExportFileResult>> = runCatching {
        require(formats.isNotEmpty()) { ERR_NO_FORMATS_AR }
        val bookDir = bookStore.bookDir(bookMeta.bookId)
        val outDir = bookStore.exportsDir(bookMeta.bookId).apply { mkdirs() }
        val formatsJson = buildJsonArray { formats.forEach { fmt -> add(fmt.wireKey) } }.toString()
        val configJson = SettingsStore.toEngineConfigJson(config, modelsDir, arabicFontPath)
        try {
            val exportRequest = BookExportRequest(
                bookDir = bookDir.absolutePath,
                outDir = outDir.absolutePath,
                title = bookMeta.title,
                formatsJson = formatsJson,
                configJson = configJson,
                renderCallback = buildRenderCallback(bookMeta, formats),
            )
            val rawEnvelope = pythonClient.exportBook(exportRequest)
            parseExportEnvelope(rawEnvelope)
        } finally {
            if (ExportFormat.SEARCHABLE_PDF in formats) pdfRenderBridge.closeCachedRenderer()
        }
    }

    private fun buildRenderCallback(bookMeta: BookMeta, formats: List<ExportFormat>): PageRenderCallback? {
        if (ExportFormat.SEARCHABLE_PDF !in formats) return null
        val completedOrder = bookStore.loadCompletedPageNumbers(bookMeta.bookId).toList()
        return object : PageRenderCallback {
            override fun renderPageToJpeg(pageNumber: Int): String {
                val sourcePage = completedOrder.getOrNull(pageNumber - 1) ?: pageNumber
                val stagedJpeg = allocateStageFile(bookMeta.bookId, sourcePage, STAGE_PDF_PREFIX, EXT_JPG)
                return renderBookPage(bookMeta, sourcePage, stagedJpeg, asJpeg = true).absolutePath
            }
        }
    }

    private fun renderBookPage(bookMeta: BookMeta, pageNumber: Int, targetFile: File, asJpeg: Boolean): File {
        if (bookMeta.sourceType == BookSourceType.PDF) {
            val sourceUri = bookMeta.persistableUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
            val fallbackFile = bookMeta.localSourcePath?.takeIf { it.isNotBlank() }?.let(::File)
            return pdfRenderBridge.renderPageToTempFile(sourceUri, fallbackFile, pageNumber, targetFile, asJpeg)
        }
        return prepareImagePageCopy(bookMeta, pageNumber, targetFile)
    }

    private fun prepareImagePageCopy(bookMeta: BookMeta, pageNumber: Int, targetFile: File): File {
        val localPath = bookMeta.localSourcePath?.takeIf { it.isNotBlank() }
        if (localPath != null) {
            val sourceNode = File(localPath)
            val pageSource = if (sourceNode.isDirectory) {
                PathSanitizer.requireInsideDir(sourceNode, File(sourceNode, String.format(Locale.US, IMAGE_PAGE_PATTERN, pageNumber)))
            } else {
                sourceNode
            }
            require(pageSource.isFile) { ERR_MISSING_SOURCE_AR }
            targetFile.parentFile?.mkdirs()
            pageSource.copyTo(targetFile, overwrite = true)
            return targetFile
        }
        val uriText = bookMeta.persistableUri?.takeIf { it.isNotBlank() } ?: throw IllegalStateException(ERR_MISSING_SOURCE_AR)
        return imageInputSource.prepareSingleImage(Uri.parse(uriText), targetFile)
    }

    private fun allocateStageFile(bookId: String, pageNumber: Int, prefix: String, ext: String): File {
        val stageRoot = File(cacheDir, STAGE_DIR_NAME).apply { mkdirs() }
        return PathSanitizer.requireInsideDir(stageRoot, File(stageRoot, "${prefix}_${bookId}_p${pageNumber}_${System.nanoTime()}.$ext"))
    }

    private fun parseExportEnvelope(rawEnvelope: String): List<ExportFileResult> {
        val payload = JSON_CODEC.parseToJsonElement(rawEnvelope).jsonObject
        if (payload["ok"]?.jsonPrimitive?.booleanOrNull != true) {
            throw IllegalStateException(payload["message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: ERR_EXPORT_AR)
        }
        return payload["files"]?.jsonArray?.mapNotNull { item ->
            val obj = item.jsonObject
            val formatKey = obj["format"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val outPath = obj["path"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            ExportFileResult(formatKey, outPath, File(outPath).takeIf { it.isFile }?.length() ?: 0L)
        }.orEmpty()
    }

    companion object {
        private const val STAGE_DIR_NAME = "ocr_stage"
        private const val STAGE_OCR_PREFIX = "ocr"
        private const val STAGE_PDF_PREFIX = "pdf"
        private const val EXT_JPG = "jpg"
        private const val IMAGE_PAGE_PATTERN = "page_%04d.jpg"
        private const val ERR_NO_FORMATS_AR = "يرجى اختيار صيغة تصدير واحدة على الأقل."
        private const val ERR_MISSING_SOURCE_AR = "تعذّر العثور على مصدر صفحات الكتاب."
        private const val ERR_EXPORT_AR = "تعذّر تصدير ملفات الكتاب."
        private val JSON_CODEC = Json { ignoreUnknownKeys = true }
    }
}
