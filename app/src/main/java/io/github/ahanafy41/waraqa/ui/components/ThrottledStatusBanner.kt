package io.github.ahanafy41.waraqa.ui.components

import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val BANNER_THROTTLE_MS = 1200L

@Composable
fun ThrottledStatusBanner(
    message: String,
    modifier: Modifier = Modifier,
) {
    val displayedMessage = rememberThrottledMessage(message)
    if (displayedMessage.isBlank()) return
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = displayedMessage,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun rememberThrottledMessage(message: String): String {
    var displayedMessage by remember { mutableStateOf(message) }
    var lastAnnouncementMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(message) {
        if (message.isBlank()) {
            displayedMessage = ""
            return@LaunchedEffect
        }
        val elapsedMs = SystemClock.uptimeMillis() - lastAnnouncementMs
        if (lastAnnouncementMs > 0L && elapsedMs in 0L until BANNER_THROTTLE_MS) {
            delay(BANNER_THROTTLE_MS - elapsedMs)
        }
        displayedMessage = message
        lastAnnouncementMs = SystemClock.uptimeMillis()
    }
    return displayedMessage
}
