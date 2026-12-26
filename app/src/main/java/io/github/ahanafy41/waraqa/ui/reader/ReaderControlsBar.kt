package io.github.ahanafy41.waraqa.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

@Composable
fun ReaderControlsBar(
    currentPage: Int,
    totalPages: Int,
    isProcessing: Boolean,
    onBack: () -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onOpenJumpDialog: () -> Unit,
    onJumpNextLandmark: () -> Unit,
    onCopyPage: () -> Unit,
    onOpenExportSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    val pageHeading = if (isProcessing) {
        "صفحة $currentPage من $safeTotal — جارٍ تجهيز باقي الصفحات"
    } else {
        "صفحة $currentPage من $safeTotal"
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxWidth()) {
        AccessibleButton(label = "العودة للمكتبة", onClick = onBack, modifier = Modifier.fillMaxWidth())
        SectionHeading(text = pageHeading)
        PageStepRow(currentPage, safeTotal, isProcessing, onPreviousPage, onNextPage)
        NavigationActionsRow(onOpenJumpDialog, onJumpNextLandmark)
        PageToolsRow(onCopyPage, onOpenExportSheet)
    }
}

@Composable
private fun PageStepRow(
    currentPage: Int,
    totalPages: Int,
    isProcessing: Boolean,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
) {
    val prevEnabled = currentPage > 1
    val prevDesc = if (prevEnabled) "الصفحة السابقة" else "الصفحة السابقة غير متاحة، أنت في الصفحة الأولى"
    val nextEnabled = currentPage < totalPages || isProcessing
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        AccessibleButton(
            label = "الصفحة السابقة",
            contentDesc = prevDesc,
            onClick = onPreviousPage,
            enabled = prevEnabled,
            modifier = Modifier.weight(1f),
        )
        AccessibleButton(
            label = "الصفحة التالية",
            contentDesc = "الصفحة التالية",
            onClick = onNextPage,
            enabled = nextEnabled,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun NavigationActionsRow(
    onOpenJumpDialog: () -> Unit,
    onJumpNextLandmark: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        AccessibleButton(
            label = "الانتقال إلى صفحة",
            onClick = onOpenJumpDialog,
            modifier = Modifier.weight(1f),
        )
        AccessibleButton(
            label = "القفز للعنوان أو الهامش التالي",
            onClick = onJumpNextLandmark,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PageToolsRow(
    onCopyPage: () -> Unit,
    onOpenExportSheet: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        AccessibleButton(
            label = "نسخ الصفحة كاملة",
            onClick = onCopyPage,
            modifier = Modifier.weight(1f),
        )
        AccessibleButton(
            label = "تصدير الكتاب",
            onClick = onOpenExportSheet,
            modifier = Modifier.weight(1f),
        )
    }
}
