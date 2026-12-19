package com.zeder11.kejian.reminder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPermissionWindowTest {
    private val mark = 1_800_000_000_000L
    private val window = 3L * 24 * 60 * 60 * 1000

    @Test fun denialCleansUpOncePerProcessEvenAfterARecentFullSchedule() {
        assertTrue(ReminderScheduler.needsWindowRefresh(mark + 1, mark, null, allowed = false))
        assertFalse(ReminderScheduler.needsWindowRefresh(mark + 2, mark, mark + 1, allowed = false))
        assertFalse(ReminderScheduler.needsWindowRefresh(mark + 3, 0, mark + 1, allowed = false))
        assertTrue(ReminderScheduler.needsWindowRefresh(mark + 4, mark, mark + 1, allowed = true))
    }

    @Test fun grantedAndDeniedWindowsHonorClockRollbacksAndExactBoundary() {
        for (granted in listOf(true, false)) {
            val deniedAt = if (granted) null else mark
            assertTrue(ReminderScheduler.needsWindowRefresh(mark - 1, mark, deniedAt, granted))
            assertFalse(ReminderScheduler.needsWindowRefresh(mark + window - 1, mark, deniedAt, granted))
            assertTrue(ReminderScheduler.needsWindowRefresh(mark + window, mark, deniedAt, granted))
        }
        assertTrue(ReminderScheduler.needsWindowRefresh(mark, 0L, null, allowed = true))
    }
}
