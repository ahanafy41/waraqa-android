package io.github.ahanafy41.waraqa.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class BookSourceType {
    @SerialName("pdf")
    PDF,

    @SerialName("images")
    IMAGES,
}

@Serializable
enum class BookStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    ERROR,
}

@Serializable
enum class MemoryPolicy {
    AUTO,
    ALWAYS_EVICT,
    KEEP_RESIDENT,
}

@Serializable
enum class ExecutionProviderMode {
    CPU_MLAS,
    NNAPI,
    XNNPACK_LIGHT,
    MNN_CPU_FP16,
    MNN_OPENCL_GPU,
    MNN_VULKAN_GPU,
}

@Serializable
enum class ExportFormat(
    val wireKey: String,
    val labelAr: String,
    val extension: String,
) {
    TXT("txt", "نص عادي (TXT)", "txt"),
    MARKDOWN("md", "ماركداون (Markdown)", "md"),
    HTML("html", "صفحة ويب (HTML)", "html"),
    DOCX("docx", "مستند وورد (DOCX)", "docx"),
    EPUB("epub", "كتاب إلكتروني (EPUB)", "epub"),
    JSONL("jsonl", "بيانات منظمة (JSONL)", "jsonl"),
    SEARCHABLE_PDF("searchable_pdf", "ملف PDF قابل للبحث", "pdf"),
}

@Serializable
data class BookMeta(
    val bookId: String,
    val title: String,
    val sourceType: BookSourceType,
    val persistableUri: String? = null,
    val localSourcePath: String? = null,
    val totalPages: Int,
    val requestedPages: List<Int> = emptyList(),
    val completedPages: Int = 0,
    val status: BookStatus = BookStatus.QUEUED,
    val lastReadPage: Int = 1,
    val lastReadLineIndex: Int = 0,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
)

@Serializable
data class UiBlock(
    val rawRole: String,
    val roleAr: String? = null,
    val isRunningHeader: Boolean = false,
    val lines: List<String> = emptyList(),
    val boxes: List<List<Float>> = emptyList(),
)

@Serializable
data class UiPage(
    val ok: Boolean = true,
    val pageNumber: Int = 1,
    val width: Int = 0,
    val height: Int = 0,
    val uiBlocks: List<UiBlock> = emptyList(),
    val errorCode: String? = null,
    val message: String? = null,
)

@Serializable
data class OcrConfig(
    val recognizerFile: String = "v1.onnx",
    val useLayout: Boolean = true,
    val useTables: Boolean = true,
    val useCouplets: Boolean = true,
    val noEnglish: Boolean = true,
    val memoryPolicy: MemoryPolicy = MemoryPolicy.AUTO,
    val executionProvider: ExecutionProviderMode = ExecutionProviderMode.CPU_MLAS,
    val intraOpThreads: Int = 0,
    val enableRenderPipelining: Boolean = true,
    val pageBreaks: Boolean = true,
    val pageSeparator: String = "--- ص {page} ---",
    val defaultExportFormats: List<ExportFormat> = listOf(ExportFormat.DOCX, ExportFormat.TXT),
    val fullPage: Boolean = true,
    val noCrop: Boolean = false,
    val noSplit: Boolean = false,
    val customModelPath: String? = null,
    val customLayoutPath: String? = null,
    val hideRunningHeaders: Boolean = true,
    val announceBlockRoles: Boolean = true,
    val audioCuesEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val keepScreenOn: Boolean = false,
    val autoUpdateCheckEnabled: Boolean = true,
)

@Serializable
data class ModelDescriptor(
    val id: String,
    val roleLabelAr: String,
    val hfRelativePath: String,
    val localFileName: String,
    val sizeBytes: Long,
    val mandatory: Boolean,
    val sha256: String,
)

@Serializable
data class JobProgress(
    val bookId: String? = null,
    val bookTitle: String = "",
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val status: BookStatus = BookStatus.QUEUED,
    val messageAr: String = "",
)

@Serializable
data class ExportFileResult(
    val format: String,
    val path: String,
    val sizeBytes: Long = 0L,
)
