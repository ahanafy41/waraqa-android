package io.github.ahanafy41.waraqa.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.BookStatus
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

@Composable
fun DuplicateBookDialog(
    existing: BookMeta,
    onOpenExisting: () -> Unit,
    onResumeConversion: () -> Unit,
    onAddAsNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val canResume = existing.status != BookStatus.COMPLETED
    val statusText = "${existing.completedPages} من ${existing.totalPages} صفحة مكتملة."
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "الكتاب موجود مسبقاً") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Text(text = "يوجد كتاب مطابق بعنوان \"${existing.title}\" ($statusText)", style = MaterialTheme.typography.bodyMedium)
                AccessibleButton(label = "فتح الكتاب الموجود", onClick = onOpenExisting, modifier = Modifier.fillMaxWidth())
                if (canResume) {
                    AccessibleButton(label = "استئناف التحويل", onClick = onResumeConversion, modifier = Modifier.fillMaxWidth())
                }
                AccessibleButton(label = "إضافة كنسخة جديدة", onClick = onAddAsNew, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
        dismissButton = { AccessibleButton(label = "إلغاء", onClick = onDismiss) },
    )
}
