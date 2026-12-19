package com.zeder11.kejian.logic

import com.zeder11.kejian.data.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class ReminderWindowTest {
    private val courses = listOf(CourseEntity("a", "示例"))
    private val settings = SemesterSettings("2026-09-07", 2, listOf(PeriodTime(1, "00:10", "00:55")))

    @Test fun includeTriggerOnLastEveningForClassAfterMidnight() {
        val sessions = listOf(
            SessionEntity(courseId = "a", weekday = 2, startPeriod = 2, endPeriod = 2, weeks = listOf(1)),
            SessionEntity(courseId = "a", weekday = 3, startPeriod = 1, endPeriod = 1, weeks = listOf(1))
        )
        val mixed = settings.copy(periods = settings.periods + PeriodTime(2, "12:00", "12:45"))
        fun triggers(clock: String) = ScheduleLogic.upcomingReminderEvents(
            LocalDateTime.parse("2026-09-07T$clock"), courses, sessions, mixed, 30, horizonDays = 1
        ).map { it.triggerAt.toString() }
        assertEquals(listOf("2026-09-08T11:30"), triggers("23:30"))
        assertEquals(listOf("2026-09-08T11:30", "2026-09-08T23:40"), triggers("23:40"))
    }

    @Test fun remoteMakeupStillHonorsCancelledAndOutOfTermDays() {
        val sessions = listOf(SessionEntity("s", "a", 1, 1, 1, weeks = listOf(1)))
        val overrides = listOf("2031-01-01", "2032-01-01").map { DayOverrideEntity(it, DayOverrideType.MAKEUP) }
        val result = ScheduleLogic.upcomingReminderEvents(
            LocalDateTime.parse("2026-12-01T12:30"), courses, sessions, settings, 15, overrides,
            listOf(SessionExceptionEntity(date = "2031-01-01", sessionId = "s", cancelled = true))
        )
        assertEquals("2032-01-01", result.single().startAt.toLocalDate().toString())
    }
}
