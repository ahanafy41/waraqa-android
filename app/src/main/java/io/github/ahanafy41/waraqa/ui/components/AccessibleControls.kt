package io.github.ahanafy41.waraqa.ui.components

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val MIN_TOUCH_TARGET_DP = 48
private const val CUE_VOLUME_PERCENT = 80
private const val CUE_DURATION_MS = 150

@Composable
fun AccessibleButton(
    label: String,
    contentDesc: String = label,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val customDesc = contentDesc != label
    val buttonModifier = if (customDesc) {
        modifier
            .defaultMinSize(minWidth = MIN_TOUCH_TARGET_DP.dp, minHeight = MIN_TOUCH_TARGET_DP.dp)
            .semantics { contentDescription = contentDesc }
    } else {
        modifier.defaultMinSize(minWidth = MIN_TOUCH_TARGET_DP.dp, minHeight = MIN_TOUCH_TARGET_DP.dp)
    }
    Button(onClick = onClick, enabled = enabled, modifier = buttonModifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = if (customDesc) Modifier.clearAndSetSemantics {} else Modifier,
        )
    }
}

@Composable
fun SectionHeading(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier
            .padding(vertical = 4.dp)
            .semantics { heading() },
    )
}

@Composable
fun ThrottledStatusBanner(
    message: String,
    modifier: Modifier = Modifier,
) {
    if (message.isBlank()) return
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
fun AccessibleCheckboxRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MIN_TOUCH_TARGET_DP.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}

class AudioCuePlayer(context: Context) {
    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(AudioManager::class.java)
    private var toneGenerator: ToneGenerator? = null

    fun playSuccess() = playTone(ToneGenerator.TONE_PROP_ACK)

    fun playError() = playTone(ToneGenerator.TONE_PROP_NACK)

    @Synchronized
    fun release() {
        runCatching { toneGenerator?.release() }
        toneGenerator = null
    }

    @Synchronized
    private fun playTone(toneType: Int) {
        if (audioManager?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val activeGenerator = toneGenerator ?: runCatching {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, CUE_VOLUME_PERCENT)
        }.getOrNull()?.also { toneGenerator = it } ?: return
        runCatching { activeGenerator.startTone(toneType, CUE_DURATION_MS) }
    }
}
