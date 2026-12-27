package io.github.ahanafy41.waraqa.ui.components

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

private const val MIN_TOUCH_TARGET_DP = 48
private const val CUE_VOLUME_PERCENT = 80
private const val CUE_DURATION_MS = 150

private fun buildButtonModifier(modifier: Modifier, label: String, contentDesc: String): Modifier {
    val sized = modifier.defaultMinSize(minWidth = MIN_TOUCH_TARGET_DP.dp, minHeight = MIN_TOUCH_TARGET_DP.dp)
    return if (contentDesc != label) sized.semantics { contentDescription = contentDesc } else sized
}

@Composable
fun AccessibleButton(
    label: String,
    contentDesc: String = label,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val customDesc = contentDesc != label
    Button(onClick = onClick, enabled = enabled, modifier = buildButtonModifier(modifier, label, contentDesc)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, modifier = if (customDesc) Modifier.clearAndSetSemantics {} else Modifier)
    }
}

@Composable
fun AccessibleTonalButton(
    label: String,
    contentDesc: String = label,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val customDesc = contentDesc != label
    FilledTonalButton(onClick = onClick, enabled = enabled, modifier = buildButtonModifier(modifier, label, contentDesc)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, modifier = if (customDesc) Modifier.clearAndSetSemantics {} else Modifier)
    }
}

@Composable
fun AccessibleOutlinedButton(
    label: String,
    contentDesc: String = label,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val customDesc = contentDesc != label
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = buildButtonModifier(modifier, label, contentDesc)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, modifier = if (customDesc) Modifier.clearAndSetSemantics {} else Modifier)
    }
}

@Composable
fun AccessibleDangerButton(
    label: String,
    contentDesc: String = label,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val customDesc = contentDesc != label
    val colors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
    )
    Button(onClick = onClick, enabled = enabled, colors = colors, modifier = buildButtonModifier(modifier, label, contentDesc)) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, modifier = if (customDesc) Modifier.clearAndSetSemantics {} else Modifier)
    }
}

@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(vertical = 4.dp).semantics { heading() },
    )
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
    private val audioManager: AudioManager? = context.applicationContext.getSystemService(AudioManager::class.java)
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
