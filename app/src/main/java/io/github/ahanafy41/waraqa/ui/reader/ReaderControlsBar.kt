package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.domain.ReaderReadingMode
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.AccessibleTonalButton

data class ReaderBarActions(
    val onBack: () -> Unit,
    val onOpenJumpDialog: () -> Unit,
    val onOpenSearch: () -> Unit,
    val onOpenToc: () -> Unit,
    val onToggleBookmark: () -> Unit,
    val onOpenAppearance: () -> Unit,
    val onToggleReadingMode: () -> Unit,
    val onJumpNextLandmark: () -> Unit,
    val onCopyPage: () -> Unit,
    val onOpenExportSheet: () -> Unit,
    val onOpenAudioExport: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderTopBar(
    bookTitle: String, currentPage: Int, totalPages: Int, isProcessing: Boolean,
    readingMode: ReaderReadingMode, isBookmarked: Boolean, actions: ReaderBarActions,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val safeTotal = totalPages.coerceAtLeast(1)
    val pageLabel = if (isProcessing) "صفحة $currentPage من $safeTotal (جارٍ التحويل)" else "صفحة $currentPage من $safeTotal"
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = actions.onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "العودة للمكتبة")
            }
        },
        title = { ReaderTopBarTitle(pageLabel, bookTitle, actions.onOpenJumpDialog) },
        actions = {
            IconButton(onClick = actions.onOpenSearch, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Search, contentDescription = "بحث في الكتاب")
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "أدوات الصفحة")
                }
                ReaderToolsMenu(menuOpen, readingMode, isBookmarked, { menuOpen = false }, actions)
            }
        },
    )
}

@Composable
private fun ReaderTopBarTitle(pageLabel: String, bookTitle: String, onOpenJumpDialog: () -> Unit) {
    Column(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onOpenJumpDialog)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "$pageLabel، اضغط للانتقال إلى صفحة أخرى"
            },
    ) {
        Text(text = pageLabel, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (bookTitle.isNotBlank()) {
            Text(text = bookTitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReaderToolsMenu(
    expanded: Boolean, readingMode: ReaderReadingMode, isBookmarked: Boolean,
    onDismiss: () -> Unit, actions: ReaderBarActions,
) {
    val modeLabel = if (readingMode == ReaderReadingMode.PARAGRAPH) "التبديل إلى وضع السطور" else "التبديل إلى وضع الفقرات"
    val bookmarkLabel = if (isBookmarked) "إزالة العلامة المرجعية" else "حفظ علامة مرجعية"
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("الفهرس والإشارات المرجعية") }, leadingIcon = { Icon(Icons.Filled.List, null) }, onClick = { onDismiss(); actions.onOpenToc() })
        DropdownMenuItem(text = { Text(bookmarkLabel) }, leadingIcon = { Icon(Icons.Filled.Star, null) }, onClick = { onDismiss(); actions.onToggleBookmark() })
        DropdownMenuItem(text = { Text("تخصيص القراءة والصوت") }, leadingIcon = { Icon(Icons.Filled.Settings, null) }, onClick = { onDismiss(); actions.onOpenAppearance() })
        DropdownMenuItem(text = { Text("الانتقال إلى صفحة") }, leadingIcon = { Icon(Icons.Filled.Search, null) }, onClick = { onDismiss(); actions.onOpenJumpDialog() })
        DropdownMenuItem(text = { Text(modeLabel) }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { onDismiss(); actions.onToggleReadingMode() })
        DropdownMenuItem(text = { Text("القفز للعنوان أو الهامش التالي") }, leadingIcon = { Icon(Icons.Filled.Star, null) }, onClick = { onDismiss(); actions.onJumpNextLandmark() })
        DropdownMenuItem(text = { Text("نسخ الصفحة كاملة") }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { onDismiss(); actions.onCopyPage() })
        DropdownMenuItem(text = { Text("تصدير الكتاب") }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = { onDismiss(); actions.onOpenExportSheet() })
        DropdownMenuItem(text = { Text("تصدير كملف صوتي (WAV)") }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = { onDismiss(); actions.onOpenAudioExport() })
    }
}

@Composable
fun ReaderBottomPaginationBar(
    currentPage: Int, totalPages: Int, isProcessing: Boolean, isTtsPlaying: Boolean,
    onPreviousPage: () -> Unit, onToggleTts: () -> Unit, onNextPage: () -> Unit,
    onPreviousParagraph: () -> Unit = {}, onNextParagraph: () -> Unit = {},
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    val prevEnabled = currentPage > 1
    val prevDesc = if (prevEnabled) "الصفحة السابقة" else "الصفحة السابقة غير متاحة، أنت في الصفحة الأولى"
    val nextEnabled = currentPage < safeTotal || isProcessing
    val ttsLabel = if (isTtsPlaying) "إيقاف القراءة" else "قراءة صوتية"
    val ttsDesc = if (isTtsPlaying) "إيقاف القراءة الصوتية" else "تشغيل القراءة الصوتية"
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (isTtsPlaying) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AccessibleTonalButton("الفقرة السابقة", "الانتقال للفقرة السابقة", onPreviousParagraph, true, Modifier.weight(1f))
                    AccessibleTonalButton("الفقرة التالية", "الانتقال للفقرة التالية", onNextParagraph, true, Modifier.weight(1f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AccessibleTonalButton("السابقة", prevDesc, onPreviousPage, prevEnabled, Modifier.weight(1f))
                AccessibleTonalButton(ttsLabel, ttsDesc, onToggleTts, true, Modifier.weight(1f))
                AccessibleButton("التالية", "الصفحة التالية", onNextPage, nextEnabled, Modifier.weight(1f))
            }
        }
    }
}
