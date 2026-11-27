package com.zeder11.kejian.reminder

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineDigestScheduleTest {
    @Test
    fun nextReminderUsesSundayBeforeFollowingWednesday() {
        val thursday = LocalDateTime.parse("2026-11-19T12:00")
        assertEquals(LocalDateTime.parse("2026-11-22T20:00"), ReminderScheduler.nextOnlineDigestTrigger(thursday))
        assertEquals(
            LocalDateTime.parse("2026-11-25T20:00"),
            ReminderScheduler.nextOnlineDigestTrigger(LocalDateTime.parse("2026-11-22T20:01"))
        )
    }
}
