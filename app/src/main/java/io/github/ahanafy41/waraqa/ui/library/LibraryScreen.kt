package io.github.ahanafy41.waraqa.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.BookStatus
import io.github.ahanafy41.waraqa.domain.JobProgress
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading
import io.github.ahanafy41.waraqa.ui.components.ThrottledStatusBanner

private const val EMPTY_LIBRARY_AR =
    "لا توجد كتب بعد. اضغط إضافة كتاب جديد لاختيار ملف PDF أو صور صفحات."

@Composable
fun LibraryScreen(
    books: List<BookMeta>,
    activeJob: JobProgress,
    onAddBookClick: () -> Unit,
    onStopJob: () -> Unit,
    onOpenReader: (String) -> Unit,
    onResumeBook: (String) -> Unit,
    onExportBook: (BookMeta) -> Unit,
    onDeleteBook: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDelete by remember { mutableStateOf<BookMeta?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier.fillMaxSize().padding(16.dp)) {
        SectionHeading(text = "المكتبة")
        AccessibleButton(label = "إضافة كتاب جديد", onClick = onAddBookClick, modifier = Modifier.fillMaxWidth())
        ActiveJobBanner(activeJob = activeJob, onStopJob = onStopJob)
        BookListContent(books, onOpenReader, onResumeBook, onExportBook, { pendingDelete = it }, Modifier.weight(1f))
    }
    pendingDelete?.let { target ->
        DeleteBookConfirmDialog(target, { onDeleteBook(target.bookId); pendingDelete = null }, { pendingDelete = null })
    }
}

@Composable
private fun ActiveJobBanner(activeJob: JobProgress, onStopJob: () -> Unit) {
    val isActive = !activeJob.bookId.isNullOrBlank() &&
        (activeJob.status == BookStatus.RUNNING || activeJob.status == BookStatus.QUEUED)
    if (!isActive) return
    val bannerText = "جارٍ معالجة كتاب ${activeJob.bookTitle}، صفحة ${activeJob.currentPage} من ${activeJob.totalPages}"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        ThrottledStatusBanner(message = bannerText)
        AccessibleButton(label = "إيقاف المعالجة", onClick = onStopJob, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun BookListContent(
    books: List<BookMeta>,
    onOpenReader: (String) -> Unit,
    onResumeBook: (String) -> Unit,
    onExportBook: (BookMeta) -> Unit,
    onRequestDelete: (BookMeta) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (books.isEmpty()) {
        Text(text = EMPTY_LIBRARY_AR, style = MaterialTheme.typography.bodyLarge, modifier = modifier.padding(top = 12.dp))
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier.fillMaxWidth()) {
        items(books, key = { book -> book.bookId }) { book ->
            BookItemCard(book, onOpenReader, onResumeBook, onExportBook, onRequestDelete)
        }
    }
}

@Composable
private fun BookItemCard(
    book: BookMeta,
    onOpenReader: (String) -> Unit,
    onResumeBook: (String) -> Unit,
    onExportBook: (BookMeta) -> Unit,
    onRequestDelete: (BookMeta) -> Unit,
) {
    val summary = "${book.title}، مكتمل ${book.completedPages} من ${book.totalPages} صفحة، آخر موضع صفحة ${book.lastReadPage} سطر ${book.lastReadLineIndex + 1}"
    val canResume = book.status != BookStatus.COMPLETED && book.completedPages < book.totalPages
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(12.dp)) {
            Text(text = summary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { contentDescription = summary })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AccessibleButton("فتح القارئ", "فتح القارئ لكتاب ${book.title}", { onOpenReader(book.bookId) }, modifier = Modifier.weight(1f))
                if (canResume) {
                    AccessibleButton("استئناف التحويل", "استئناف التحويل لكتاب ${book.title}", { onResumeBook(book.bookId) }, modifier = Modifier.weight(1f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AccessibleButton("تصدير ومشاركة", "تصدير ومشاركة كتاب ${book.title}", { onExportBook(book) }, modifier = Modifier.weight(1f))
                AccessibleButton("حذف الكتاب", "حذف كتاب ${book.title}", { onRequestDelete(book) }, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DeleteBookConfirmDialog(book: BookMeta, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "حذف الكتاب") },
        text = { Text(text = "هل تريد حذف كتاب ${book.title} نهائياً؟", style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { AccessibleButton(label = "حذف الكتاب", onClick = onConfirm) },
        dismissButton = { AccessibleButton(label = "إلغاء", onClick = onDismiss) },
    )
}
