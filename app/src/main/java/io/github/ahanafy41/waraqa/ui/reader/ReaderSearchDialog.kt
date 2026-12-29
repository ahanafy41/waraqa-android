package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.storage.BookSearchHit
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

@Composable
fun ReaderSearchDialog(
    initialQuery: String,
    results: List<BookSearchHit>,
    isSearching: Boolean,
    hasSearched: Boolean,
    onSearch: (String) -> Unit,
    onSelectHit: (BookSearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(initialQuery) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { SectionHeading(text = "بحث في الكتاب") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("كلمة البحث") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AccessibleButton(label = "بحث", enabled = query.isNotBlank() && !isSearching, onClick = { onSearch(query) }, modifier = Modifier.fillMaxWidth())
                SearchResultsBody(results, isSearching, hasSearched, onSelectHit)
            }
        },
        confirmButton = {},
        dismissButton = { AccessibleButton(label = "إغلاق", onClick = onDismiss) },
    )
}

@Composable
private fun SearchResultsBody(
    results: List<BookSearchHit>,
    isSearching: Boolean,
    hasSearched: Boolean,
    onSelectHit: (BookSearchHit) -> Unit,
) {
    when {
        isSearching -> Text("جارٍ البحث في صفحات الكتاب...", style = MaterialTheme.typography.bodyMedium)
        hasSearched && results.isEmpty() -> Text("لم يتم العثور على نتائج مطابقة.", style = MaterialTheme.typography.bodyMedium)
        results.isNotEmpty() -> {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                items(results) { hit -> SearchHitRow(hit, onSelectHit) }
            }
        }
    }
}

@Composable
private fun SearchHitRow(hit: BookSearchHit, onSelectHit: (BookSearchHit) -> Unit) {
    Surface(
        tonalElevation = 2.dp,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable { onSelectHit(hit) }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "صفحة ${hit.pageNumber}: ${hit.snippet}"
            },
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(text = "صفحة ${hit.pageNumber}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(text = hit.snippet, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
