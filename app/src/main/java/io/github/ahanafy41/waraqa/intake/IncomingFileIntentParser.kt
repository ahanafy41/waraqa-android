package io.github.ahanafy41.waraqa.intake

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

data class RawIncomingIntent(
    val uris: List<Uri>,
    val mimeType: String?,
    val source: IncomingTriggerSource,
)

object IncomingFileIntentParser {

    fun parseRawIntent(intent: Intent?): RawIncomingIntent? {
        if (intent == null) return null
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> buildRaw(extractViewUris(intent), intent.type, IncomingTriggerSource.VIEW_FILE_MANAGER)
            Intent.ACTION_SEND -> buildRaw(extractSendSingleUris(intent), intent.type, IncomingTriggerSource.SHARE_SINGLE)
            Intent.ACTION_SEND_MULTIPLE -> buildRaw(extractSendMultipleUris(intent), intent.type, IncomingTriggerSource.SHARE_MULTIPLE)
            else -> null
        }
    }

    fun clearConsumedIntent(intent: Intent) {
        intent.action = null
        intent.data = null
        intent.clipData = null
        intent.removeExtra(Intent.EXTRA_STREAM)
    }

    private fun buildRaw(uris: List<Uri>, mimeType: String?, source: IncomingTriggerSource): RawIncomingIntent? {
        val uniqueUris = uris.distinct()
        if (uniqueUris.isEmpty()) return null
        return RawIncomingIntent(uris = uniqueUris, mimeType = mimeType, source = source)
    }

    private fun extractViewUris(intent: Intent): List<Uri> {
        val primary = intent.data
        if (primary != null) return listOf(primary)
        return extractClipDataUris(intent.clipData)
    }

    private fun extractSendSingleUris(intent: Intent): List<Uri> {
        val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (streamUri != null) return listOf(streamUri)
        return extractClipDataUris(intent.clipData)
    }

    private fun extractSendMultipleUris(intent: Intent): List<Uri> {
        val streamList = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (!streamList.isNullOrEmpty()) return streamList
        return extractClipDataUris(intent.clipData)
    }

    private fun extractClipDataUris(clipData: ClipData?): List<Uri> {
        if (clipData == null) return emptyList()
        val collected = ArrayList<Uri>(clipData.itemCount)
        for (index in 0 until clipData.itemCount) {
            val uri = clipData.getItemAt(index)?.uri ?: continue
            collected.add(uri)
        }
        return collected
    }
}
