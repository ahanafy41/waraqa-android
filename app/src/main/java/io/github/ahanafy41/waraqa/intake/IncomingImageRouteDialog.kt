package io.github.ahanafy41.waraqa.intake

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.AccessibleTonalButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

@Composable
fun IncomingImageRouteDialog(
    imageCount: Int, onQuickRead: () -> Unit, onAddAsBook: () -> Unit, onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "استقبال $imageCount صور") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text(text = "اختر كيف تريد التعامل مع الصور الواردة:", style = MaterialTheme.typography.bodyMedium)
                AccessibleButton(label = "قراءة سريعة الآن", onClick = onQuickRead, modifier = Modifier.fillMaxWidth())
                AccessibleTonalButton(label = "إضافة ككتاب جديد في المكتبة", onClick = onAddAsBook, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
        dismissButton = { AccessibleButton(label = "إلغاء", onClick = onDismiss) },
    )
}
