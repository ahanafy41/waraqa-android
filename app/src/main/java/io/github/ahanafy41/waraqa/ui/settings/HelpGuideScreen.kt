package io.github.ahanafy41.waraqa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ahanafy41.waraqa.BuildConfig
import io.github.ahanafy41.waraqa.ui.components.AccessibleButton
import io.github.ahanafy41.waraqa.ui.components.AccessibleTonalButton
import io.github.ahanafy41.waraqa.ui.components.SectionHeading

data class HelpGuideActions(
    val onOpenModels: () -> Unit,
    val onApplyRecommended: () -> Unit,
    val onStartApp: (() -> Unit)? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstRunOnboardingScreen(
    hasMandatoryModels: Boolean,
    actions: HelpGuideActions,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "مرحباً بك في ورقة",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                },
            )
        },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(16.dp),
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            item {
                HelpGuideQuickActionsCard(
                    hasMandatoryModels = hasMandatoryModels,
                    isFirstRun = true,
                    actions = actions,
                )
            }
            items(HelpGuideContent.sections) { section ->
                HelpGuideSectionCard(section = section)
            }
            item {
                HelpGuideCreditsCard(
                    isFirstRun = true,
                    onStartApp = actions.onStartApp,
                )
            }
        }
    }
}

@Composable
fun HelpGuideSubScreen(
    hasMandatoryModels: Boolean,
    actions: HelpGuideActions,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = modifier.fillMaxWidth()) {
        HelpGuideQuickActionsCard(
            hasMandatoryModels = hasMandatoryModels,
            isFirstRun = false,
            actions = actions,
        )
        HelpGuideContent.sections.forEach { section ->
            HelpGuideSectionCard(section = section)
        }
        HelpGuideCreditsCard(isFirstRun = false, onStartApp = null)
    }
}

@Composable
private fun HelpGuideQuickActionsCard(
    hasMandatoryModels: Boolean,
    isFirstRun: Boolean,
    actions: HelpGuideActions,
) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
            Text(text = HelpGuideContent.WELCOME_SUBTITLE_AR, style = MaterialTheme.typography.bodyLarge)
            AccessibleButton(
                label = if (hasMandatoryModels) "إدارة النماذج المثبّتة" else "تنزيل النماذج الآن",
                onClick = actions.onOpenModels,
                modifier = Modifier.fillMaxWidth(),
            )
            AccessibleTonalButton(
                label = "تطبيق أفضل الإعدادات الموصى بها",
                onClick = actions.onApplyRecommended,
                modifier = Modifier.fillMaxWidth(),
            )
            if (isFirstRun && actions.onStartApp != null) {
                AccessibleTonalButton(
                    label = "ابدأ الآن",
                    onClick = actions.onStartApp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun HelpGuideSectionCard(section: HelpGuideSection) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
            SectionHeading(text = section.titleAr)
            section.bulletsAr.forEach { paragraph ->
                Text(
                    text = paragraph,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun HelpGuideCreditsCard(
    isFirstRun: Boolean,
    onStartApp: (() -> Unit)?,
) {
    val context = LocalContext.current
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
            SectionHeading(text = "5. عن التطبيق وحقوق التطوير")
            Text(text = HelpGuideContent.CREDITS_SUMMARY_AR, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "الإصدار الحالي: ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
            )
            AccessibleTonalButton(
                label = "فتح مستودع التطبيق على GitHub",
                onClick = { openExternalUrl(context, HelpGuideContent.REPOSITORY_URL) },
                modifier = Modifier.fillMaxWidth(),
            )
            if (isFirstRun && onStartApp != null) {
                AccessibleButton(
                    label = "ابدأ الآن",
                    onClick = onStartApp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
