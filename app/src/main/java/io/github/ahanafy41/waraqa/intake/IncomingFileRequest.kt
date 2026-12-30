package io.github.ahanafy41.waraqa.intake

import android.net.Uri

enum class IncomingMediaKind {
    PDF,
    IMAGE,
    UNKNOWN,
}

enum class IncomingTriggerSource {
    VIEW_FILE_MANAGER,
    SHARE_SINGLE,
    SHARE_MULTIPLE,
}

data class StagedIncomingFile(
    val originalUri: Uri,
    val usableUri: Uri,
    val localCopyPath: String?,
    val displayName: String,
    val sizeBytes: Long,
    val kind: IncomingMediaKind,
)

data class LibraryPrefillSource(
    val uris: List<Uri>,
    val isPdf: Boolean,
    val suggestedTitle: String? = null,
)

sealed class IncomingFileRequest {
    data class PdfBook(
        val file: StagedIncomingFile,
        val source: IncomingTriggerSource,
    ) : IncomingFileRequest()

    data class SingleImage(
        val file: StagedIncomingFile,
        val source: IncomingTriggerSource,
    ) : IncomingFileRequest()

    data class MultipleImages(
        val files: List<StagedIncomingFile>,
        val source: IncomingTriggerSource,
    ) : IncomingFileRequest()

    data class Unsupported(
        val reasonAr: String,
    ) : IncomingFileRequest()
}
