package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.BookBookmark
import io.github.ahanafy41.waraqa.storage.TocEntry
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderTocSheet(
    tocEntries: List<TocEntry>,
    bookmarks: List<BookBookmark>,
    onJumpToPosition: (Int, Int) -> Unit,
    onDeleteBookmark: (BookBookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            SectionHeading(text = "الفهرس والإشارات المرجعية")
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("فهرس العناوين (${tocEntries.size})") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("الإشارات المرجعية (${bookmarks.size})") })
            }
            if (selectedTab == 0) TocListBody(tocEntries, onJumpToPosition) else BookmarksListBody(bookmarks, onJumpToPosition, onDeleteBookmark)
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TocListBody(entries: List<TocEntry>, onJumpToPosition: (Int, Int) -> Unit) {
    if (entries.isEmpty()) {
        Text("لا توجد عناوين مكتشفة في الصفحات المحولة حتى الآن.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp))
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        items(entries) { entry ->
            Surface(
                tonalElevation = 2.dp,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    .clickable { onJumpToPosition(entry.pageNumber, entry.lineIndex) }
                    .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = "${entry.title}، صفحة ${entry.pageNumber}" },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                    Text(text = entry.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(text = "ص ${entry.pageNumber}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun BookmarksListBody(
    bookmarks: List<BookBookmark>,
    onJumpToPosition: (Int, Int) -> Unit,
    onDeleteBookmark: (BookBookmark) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        Text("لا توجد إشارات مرجعية محفوظة بعد.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 12.dp))
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        items(bookmarks) { bm ->
            val label = bm.label.ifBlank { "إشارة مرجعية — صفحة ${bm.pageNumber}" }
            Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
                    Text(
                        text = "$label (ص ${bm.pageNumber})",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f).clickable { onJumpToPosition(bm.pageNumber, bm.lineIndex) },
                    )
                    IconButton(onClick = { onDeleteBookmark(bm) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "حذف الإشارة المرجعية")
                    }
                }
            }
        }
    }
}
