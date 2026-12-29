package io.github.ahanafy41.waraqa.storage

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun validateBookIdOrThrow(bookId: String) {
    val invalid = bookId.isBlank() || bookId.contains('/') || bookId.contains('\\') || bookId.contains("..") || bookId.contains('\u0000')
    if (invalid) throw SecurityException("Invalid bookId: $bookId")
}

internal fun writeTextAtomically(targetFile: File, content: String) {
    val parentDir = targetFile.parentFile ?: throw IllegalStateException("Missing parent directory")
    parentDir.mkdirs()
    val stagingFile = File(parentDir, "${targetFile.name}.${System.nanoTime()}.tmp")
    try {
        stagingFile.writeText(content, Charsets.UTF_8)
        try {
            Files.move(stagingFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(stagingFile.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        if (stagingFile.exists()) stagingFile.delete()
    }
}
