package io.github.ahanafy41.waraqa.domain

import kotlinx.serialization.Serializable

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
