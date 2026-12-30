package io.github.ahanafy41.waraqa.ui.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DEFAULT_BOOK_TITLE_PREFIX = "كتاب"
private const val SCHEME_FILE = "file"
private val STAGING_PREFIX_REGEX = Regex("^[a-f0-9]{8}_")

internal suspend fun resolvePickedSourceTitle(
    context: Context,
    uris: List<Uri>,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): String = withContext(ioDispatcher) {
    if (uris.isEmpty()) return@withContext PathSanitizer.sanitizeName("", fallbackPrefix = DEFAULT_BOOK_TITLE_PREFIX)
    uris.forEach { uri -> takePersistableReadPermission(context, uri) }
    val rawName = queryDisplayName(context, uris.first())
    PathSanitizer.sanitizeName(rawName.substringBeforeLast('.', rawName), fallbackPrefix = DEFAULT_BOOK_TITLE_PREFIX)
}

private fun takePersistableReadPermission(context: Context, uri: Uri) {
    if (uri.scheme == SCHEME_FILE) return
    runCatching {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull().orEmpty()
    if (queried.isNotBlank()) return queried
    if (uri.scheme == SCHEME_FILE) {
        return File(uri.path.orEmpty()).name.replace(STAGING_PREFIX_REGEX, "")
    }
    return uri.lastPathSegment.orEmpty()
}
