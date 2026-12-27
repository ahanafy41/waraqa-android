package io.github.ahanafy41.waraqa.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.BookStatus

@Composable
fun BookItemCard(
    book: BookMeta, onOpenReader: (String) -> Unit, onResumeBook: (String) -> Unit,
    onExportBook: (BookMeta) -> Unit, onRequestDelete: (BookMeta) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val progress = (book.completedPages.toFloat() / book.totalPages.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val canResume = book.status != BookStatus.COMPLETED && book.completedPages < book.totalPages
    ElevatedCard(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "فتح القارئ لكتاب ${book.title}") { onOpenReader(book.bookId) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(14.dp)) {
            BookCardHeader(
                book, canResume, menuExpanded, { menuExpanded = true }, { menuExpanded = false },
                { menuExpanded = false; onOpenReader(book.bookId) }, { menuExpanded = false; onResumeBook(book.bookId) },
                { menuExpanded = false; onExportBook(book) }, { menuExpanded = false; onRequestDelete(book) },
            )
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Text(
                text = "مكتمل ${book.completedPages} من ${book.totalPages} صفحة • آخر موضع ص ${book.lastReadPage}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BookCardHeader(
    book: BookMeta, canResume: Boolean, menuExpanded: Boolean, onExpandMenu: () -> Unit, onDismissMenu: () -> Unit,
    onOpenReader: () -> Unit, onResumeBook: () -> Unit, onExportBook: () -> Unit, onRequestDelete: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(text = book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(text = bookStatusLabelAr(book), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Box {
            IconButton(onClick = onExpandMenu, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.MoreVert, contentDescription = "خيارات كتاب ${book.title}")
            }
            BookActionsMenu(menuExpanded, canResume, onDismissMenu, onOpenReader, onResumeBook, onExportBook, onRequestDelete)
        }
    }
}

@Composable
private fun BookActionsMenu(
    expanded: Boolean, canResume: Boolean, onDismiss: () -> Unit,
    onOpenReader: () -> Unit, onResumeBook: () -> Unit, onExportBook: () -> Unit, onRequestDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("فتح القارئ") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null) }, onClick = onOpenReader)
        if (canResume) {
            DropdownMenuItem(text = { Text("استئناف التحويل") }, leadingIcon = { Icon(Icons.Filled.PlayArrow, null) }, onClick = onResumeBook)
        }
        DropdownMenuItem(text = { Text("تصدير ومشاركة") }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = onExportBook)
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("حذف الكتاب", color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
            onClick = onRequestDelete,
        )
    }
}

private fun bookStatusLabelAr(book: BookMeta): String = when (book.status) {
    BookStatus.COMPLETED -> "مكتمل وجاهز للقراءة"
    BookStatus.RUNNING -> "جارٍ التحويل الآن"
    BookStatus.PAUSED -> "متوقف مؤقتاً"
    BookStatus.ERROR -> "توقف بسبب خطأ"
    BookStatus.QUEUED -> "في انتظار البدء"
}
