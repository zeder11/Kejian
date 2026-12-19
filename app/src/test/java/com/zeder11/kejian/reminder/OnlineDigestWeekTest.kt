package com.zeder11.kejian.reminder

import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.SemesterSettings
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineDigestWeekTest {
    private val semester = SemesterSettings("2026-11-16", totalWeeks = 5)
    private val online = CourseEntity(
        id = "online", name = "示例通识课", kind = CourseKind.ONLINE, startWeek = 2, endWeek = 2
    )

    private fun next(now: String, courses: List<CourseEntity> = listOf(online)) =
        ReminderScheduler.nextOnlineDigestTrigger(LocalDateTime.parse(now), semester, courses)

    @Test
    fun courseStartingNextWeekStillSchedulesWhenNothingActiveToday() {
        val firstWednesday = LocalDateTime.parse("2026-11-25T20:00")
        assertEquals(firstWednesday, next("2026-11-22T21:00"))
        assertEquals(firstWednesday, next("2026-11-19T12:00"))
        assertEquals(firstWednesday, next("2026-11-25T19:59:59"))
    }

    @Test
    fun exactBoundaryDoesNotRepeatOrScheduleAfterTheActiveWeek() {
        assertEquals(LocalDateTime.parse("2026-11-29T20:00"), next("2026-11-25T20:00"))
        assertNull(next("2026-11-29T20:00"))
        assertNull(next("2026-11-30T00:00"))
    }

    @Test
    fun handlesPreTermSchedulingAndGapsWithoutSendingAnEmptyDigest() {
        val firstWeek = online.copy(id = "first", startWeek = 1, endWeek = 1)
        val thirdWeek = online.copy(id = "third", startWeek = 3, endWeek = 3)
        assertEquals(
            LocalDateTime.parse("2026-11-18T20:00"),
            next("2026-11-15T19:00", listOf(firstWeek))
        )
        assertEquals(
            LocalDateTime.parse("2026-12-02T20:00"),
            next("2026-11-22T20:01", listOf(firstWeek, thirdWeek))
        )
    }

    @Test
    fun ignoresNonOnlineCoursesAndLeavesDistantWeeksToTheRollingWindow() {
        val now = "2026-11-22T21:00"
        assertNull(next(now, emptyList()))
        assertNull(next(now, listOf(online.copy(kind = CourseKind.SCHEDULED))))
        assertNull(next(now, listOf(online.copy(kind = CourseKind.ACTIVITY))))
        assertNull(next(now, listOf(online.copy(startWeek = 5, endWeek = 5))))
    }
}
