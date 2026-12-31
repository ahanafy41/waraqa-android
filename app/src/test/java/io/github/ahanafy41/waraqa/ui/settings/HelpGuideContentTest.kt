package io.github.ahanafy41.waraqa.ui.settings

import io.github.ahanafy41.waraqa.domain.MemoryPolicy
import io.github.ahanafy41.waraqa.domain.OcrConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpGuideContentTest {
    @Test
    fun guideContainsCreditsRepoLinkAndPlainParagraphs() {
        assertTrue(HelpGuideContent.sections.size >= 4)
        assertTrue(HelpGuideContent.CREDITS_SUMMARY_AR.contains(HelpGuideContent.DEVELOPER_NAME_AR))
        assertTrue(HelpGuideContent.REPOSITORY_URL.startsWith("https://github.com/"))
        HelpGuideContent.sections.forEach { section ->
            assertTrue(section.titleAr.isNotBlank())
            assertTrue(section.bulletsAr.isNotEmpty())
            section.bulletsAr.forEach { paragraph ->
                assertFalse(paragraph.startsWith("•"))
            }
        }
    }

    @Test
    fun recommendedConfigSetsBalancedAccessibilityDefaults() {
        val updated = applyRecommendedOcrConfig(
            OcrConfig(
                memoryPolicy = MemoryPolicy.ALWAYS_EVICT,
                useLayout = false,
                announceBlockRoles = false,
                enableRenderPipelining = false,
            ),
        )
        assertEquals(MemoryPolicy.AUTO, updated.memoryPolicy)
        assertTrue(updated.useLayout)
        assertTrue(updated.announceBlockRoles)
        assertTrue(updated.enableRenderPipelining)
    }
}
