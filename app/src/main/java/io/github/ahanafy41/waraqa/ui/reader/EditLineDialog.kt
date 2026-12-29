package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

@Composable
fun EditLineDialog(
    initialText: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var editedText by remember(initialText) { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "تعديل النص") },
        text = {
            OutlinedTextField(
                value = editedText,
                onValueChange = { editedText = it },
                label = { Text("النص المصحح") },
                minLines = 2,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            AccessibleButton(label = "حفظ التعديل", enabled = editedText.isNotBlank(), onClick = { onSave(editedText.trim()) })
        },
        dismissButton = { AccessibleButton(label = "إلغاء", onClick = onDismiss) },
    )
}
