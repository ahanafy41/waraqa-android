package io.github.ahanafy41.waraqa.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.*
import io.github.ahanafy41.waraqa.ui.components.*

private const val ADD_BOOK_LABEL_AR = "إضافة كتاب جديد"
private const val EMPTY_LIBRARY_AR =
    "مكتبتك فارغة حالياً. اضغط «إضافة كتاب جديد» لاختيار ملف PDF أو صور صفحات."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    books: List<BookMeta>, activeJob: JobProgress, onAddBookClick: () -> Unit, onStopJob: () -> Unit,
    onOpenReader: (String) -> Unit, onResumeBook: (String) -> Unit, onExportBook: (BookMeta) -> Unit,
    onDeleteBook: (String) -> Unit, modifier: Modifier = Modifier,
) {
    var pendingDelete by remember { mutableStateOf<BookMeta?>(null) }
    Scaffold(
        topBar = { LibraryTopBar(onAddBookClick) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddBookClick,
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("إضافة كتاب", modifier = Modifier.clearAndSetSemantics {}) },
                modifier = Modifier.padding(bottom = 8.dp).semantics(mergeDescendants = true) { role = Role.Button; contentDescription = ADD_BOOK_LABEL_AR },
            )
        },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp)) {
            ActiveJobBanner(activeJob = activeJob, onStopJob = onStopJob)
            BookListContent(books, onAddBookClick, onOpenReader, onResumeBook, onExportBook, { pendingDelete = it }, Modifier.weight(1f))
        }
    }
    pendingDelete?.let { target ->
        DeleteBookConfirmDialog(target, { onDeleteBook(target.bookId); pendingDelete = null }, { pendingDelete = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTopBar(onAddBookClick: () -> Unit) {
    TopAppBar(
        title = { Text("المكتبة", style = MaterialTheme.typography.headlineSmall) },
        actions = {
            IconButton(
                onClick = onAddBookClick,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = ADD_BOOK_LABEL_AR },
            ) { Icon(Icons.Filled.Add, contentDescription = null) }
        },
    )
}

@Composable
private fun ActiveJobBanner(activeJob: JobProgress, onStopJob: () -> Unit) {
    val isActive = !activeJob.bookId.isNullOrBlank() &&
        (activeJob.status == BookStatus.RUNNING || activeJob.status == BookStatus.QUEUED)
    if (!isActive) return
    val bannerText = "جارٍ تحويل ${activeJob.bookTitle} — صفحة ${activeJob.currentPage} من ${activeJob.totalPages}"
    val ratio = if (activeJob.totalPages > 0) (activeJob.currentPage.toFloat() / activeJob.totalPages).coerceIn(0f, 1f) else 0f
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(12.dp)) {
            ThrottledStatusBanner(message = bannerText)
            LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
            AccessibleOutlinedButton(label = "إيقاف المعالجة", onClick = onStopJob, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun BookListContent(
    books: List<BookMeta>,
    onAddBookClick: () -> Unit,
    onOpenReader: (String) -> Unit,
    onResumeBook: (String) -> Unit,
    onExportBook: (BookMeta) -> Unit,
    onRequestDelete: (BookMeta) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (books.isEmpty()) {
        EmptyLibraryCard(onAddBookClick = onAddBookClick, modifier = modifier)
        return
    }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(books, key = { book -> book.bookId }) { book ->
            BookItemCard(book, onOpenReader, onResumeBook, onExportBook, onRequestDelete)
        }
    }
}

@Composable
private fun EmptyLibraryCard(onAddBookClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(contentAlignment = Alignment.Center, modifier = modifier.fillMaxWidth().padding(24.dp)) {
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(24.dp)) {
                Icon(Icons.Filled.Home, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                Text(text = EMPTY_LIBRARY_AR, style = MaterialTheme.typography.bodyLarge)
                AccessibleButton(label = ADD_BOOK_LABEL_AR, onClick = onAddBookClick, modifier = Modifier.fillMaxWidth())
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
        confirmButton = { AccessibleDangerButton(label = "حذف الكتاب", onClick = onConfirm) },
        dismissButton = { AccessibleOutlinedButton(label = "إلغاء", onClick = onDismiss) },
    )
}
