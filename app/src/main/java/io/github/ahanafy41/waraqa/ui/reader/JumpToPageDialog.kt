package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

private const val ARABIC_ZERO = '\u0660'
private const val ARABIC_NINE = '\u0669'
private const val ERR_INVALID_NUMBER_AR = "يرجى إدخال رقم صفحة صحيح."

@Composable
fun JumpToPageDialog(
    currentPage: Int,
    totalPages: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    var inputText by remember { mutableStateOf(currentPage.toString()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "الانتقال إلى صفحة") },
        text = { JumpPageInputBody(inputText, safeTotal, errorText) { inputText = it; errorText = null } },
        confirmButton = {
            AccessibleButton(label = "انتقال", onClick = {
                val (parsed, issue) = validateJumpTarget(inputText, safeTotal)
                if (parsed != null) onJump(parsed) else errorText = issue
            })
        },
        dismissButton = { AccessibleButton(label = "إلغاء", onClick = onDismiss) },
    )
}

@Composable
private fun JumpPageInputBody(
    inputText: String,
    safeTotal: Int,
    errorText: String?,
    onValueChange: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = inputText,
            onValueChange = onValueChange,
            label = { Text("رقم الصفحة (من 1 إلى $safeTotal)") },
            singleLine = true,
            isError = errorText != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        if (!errorText.isNullOrBlank()) {
            Text(text = errorText, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun validateJumpTarget(rawInput: String, safeTotal: Int): Pair<Int?, String?> {
    val parsed = parsePageInput(rawInput) ?: return null to ERR_INVALID_NUMBER_AR
    if (parsed !in 1..safeTotal) return null to "أدخل رقم صفحة بين 1 و $safeTotal."
    return parsed to null
}

private fun parsePageInput(rawInput: String): Int? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null
    val normalized = buildString(trimmed.length) {
        for (ch in trimmed) {
            append(if (ch in ARABIC_ZERO..ARABIC_NINE) ('0' + (ch - ARABIC_ZERO)) else ch)
        }
    }
    return normalized.toIntOrNull()
}
