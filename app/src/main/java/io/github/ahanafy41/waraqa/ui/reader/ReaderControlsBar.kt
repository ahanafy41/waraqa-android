package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.AccessibleTonalButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderTopBar(
    bookTitle: String, currentPage: Int, totalPages: Int, isProcessing: Boolean, onBack: () -> Unit,
    onOpenJumpDialog: () -> Unit, onJumpNextLandmark: () -> Unit, onCopyPage: () -> Unit, onOpenExportSheet: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val safeTotal = totalPages.coerceAtLeast(1)
    val pageLabel = if (isProcessing) "صفحة $currentPage من $safeTotal (جارٍ التحويل)" else "صفحة $currentPage من $safeTotal"
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "العودة للمكتبة")
            }
        },
        title = { ReaderTopBarTitle(pageLabel, bookTitle) },
        actions = {
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "أدوات الصفحة")
                }
                ReaderToolsMenu(
                    menuOpen, { menuOpen = false }, { menuOpen = false; onOpenJumpDialog() },
                    { menuOpen = false; onJumpNextLandmark() }, { menuOpen = false; onCopyPage() },
                    { menuOpen = false; onOpenExportSheet() },
                )
            }
        },
    )
}

@Composable
private fun ReaderTopBarTitle(pageLabel: String, bookTitle: String) {
    Column {
        Text(text = pageLabel, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (bookTitle.isNotBlank()) {
            Text(text = bookTitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReaderToolsMenu(
    expanded: Boolean, onDismiss: () -> Unit, onOpenJumpDialog: () -> Unit,
    onJumpNextLandmark: () -> Unit, onCopyPage: () -> Unit, onOpenExportSheet: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("الانتقال إلى صفحة") }, leadingIcon = { Icon(Icons.Filled.FindInPage, null) }, onClick = onOpenJumpDialog)
        DropdownMenuItem(text = { Text("القفز للعنوان أو الهامش التالي") }, leadingIcon = { Icon(Icons.Filled.BookmarkBorder, null) }, onClick = onJumpNextLandmark)
        DropdownMenuItem(text = { Text("نسخ الصفحة كاملة") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) }, onClick = onCopyPage)
        DropdownMenuItem(text = { Text("تصدير الكتاب") }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = onOpenExportSheet)
    }
}

@Composable
fun ReaderBottomPaginationBar(
    currentPage: Int, totalPages: Int, isProcessing: Boolean, onPreviousPage: () -> Unit, onNextPage: () -> Unit,
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    val prevEnabled = currentPage > 1
    val prevDesc = if (prevEnabled) "الصفحة السابقة" else "الصفحة السابقة غير متاحة، أنت في الصفحة الأولى"
    val nextEnabled = currentPage < safeTotal || isProcessing
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            AccessibleTonalButton("السابقة", prevDesc, onPreviousPage, prevEnabled, Modifier.weight(1f))
            AccessibleButton("التالية", "الصفحة التالية", onNextPage, nextEnabled, Modifier.weight(1f))
        }
    }
}
