package io.github.ahanafy41.waraqa.intake

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainIntakeCoordinatorTest {

    @Test
    fun consumePendingRequestClearsRequestWithoutClearingNotice() {
        val coordinator = MainIntakeCoordinator()
        coordinator.intakeNotice = "تم تجهيز الملف."
        coordinator.pendingRequest = IncomingFileRequest.Unsupported("صيغة غير مدعومة")

        coordinator.consumePendingRequest()

        assertNull(coordinator.pendingRequest)
        assertEquals("تم تجهيز الملف.", coordinator.intakeNotice)
    }

    @Test
    fun launchStagingFailureUpdatesNoticeInsteadOfStayingStuck() = runBlocking {
        val coordinator = MainIntakeCoordinator()
        val job = coordinator.launchStaging(this) {
            throw SecurityException("Permission revoked")
        }
        job.join()

        assertNull(coordinator.pendingRequest)
        assertNotEquals(MainIntakeCoordinator.MSG_STAGING_AR, coordinator.intakeNotice)
        assertEquals(MainIntakeCoordinator.ERR_STAGING_FAILED_AR, coordinator.intakeNotice)
    }

    @Test
    fun cleanTitleFromDisplayNameSanitizesArabicAndLatinNames() {
        assertEquals("مقدمة ابن خلدون", MainIntakeCoordinator.cleanTitleFromDisplayName("مقدمة ابن خلدون.pdf"))
        assertEquals("Clean Architecture 2026", MainIntakeCoordinator.cleanTitleFromDisplayName("Clean Architecture 2026.PDF"))
        assertEquals("scan_page_01", MainIntakeCoordinator.cleanTitleFromDisplayName("../../scan_page_01.jpg"))
    }
}
