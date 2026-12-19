package com.zeder11.kejian.reminder

import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.ReminderSettings
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.logic.CampusActivityReminderStage
import com.zeder11.kejian.logic.ExamReminderStage
import com.zeder11.kejian.logic.ScheduleLogic
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderDeliveryRegressionTest {
    private val zone = ZoneOffset.ofHours(8)
    private fun millis(time: String) = LocalDateTime.parse(time).toInstant(zone).toEpochMilli()
    private val starts = millis("2026-11-23T09:00")
    private val ends = millis("2026-11-23T11:00")

    @Test fun failedReplacementNeverLeavesAnOldFullWindowAfterCancellation() {
        var lastFull = starts
        var atCancellation = -1L
        assertThrows(IllegalStateException::class.java) {
            ReminderScheduler.replaceAlarmWindow(true, { lastFull = it }) {
                atCancellation = lastFull
                error("synthetic alarm registration failure")
            }
        }
        assertEquals(0L, atCancellation)
        assertTrue(ReminderScheduler.needsWindowRefresh(starts + 10, lastFull, null, true))
    }

    @Test fun denialAndInterruptedCleanupInvalidateTheWindowEvenAcrossProcessRestart() {
        for (interrupt in listOf(false, true)) {
            var lastFull = starts
            val result = runCatching {
                ReminderScheduler.replaceAlarmWindow(false, { lastFull = it }) {
                    if (interrupt) error("synthetic cleanup failure")
                }
            }
            assertEquals(interrupt, result.isFailure)
            assertEquals(0L, lastFull)
            assertTrue(ReminderScheduler.needsWindowRefresh(starts + 10, lastFull, null, true))
            assertFalse(ReminderScheduler.needsWindowRefresh(starts + 10, lastFull, starts + 1, false))
        }
    }

    @Test fun fullSuccessIsStampedOnlyAfterAllAlarmsAreRegistered() {
        val marks = mutableListOf<Long>()
        val count = ReminderScheduler.replaceAlarmWindow(true, { marks += it }) {
            assertEquals(listOf(0L), marks)
            3
        }
        assertEquals(3, count)
        assertEquals(2, marks.size)
        assertTrue(marks.last() > 0L)
        assertFalse(ReminderScheduler.needsWindowRefresh(marks.last() + 1, marks.last(), null, true))
    }

    private fun nextWidgetAt(beforeDraw: String, afterDraw: String): LocalDateTime? {
        var now = LocalDateTime.parse(beforeDraw)
        var next: LocalDateTime? = null
        ReminderScheduler.refreshWidgetsAndRearm(
            clock = { now },
            refresh = { now = LocalDateTime.parse(afterDraw) },
            rearm = { anchor ->
                next = ScheduleLogic.nextWidgetRefreshAt(
                    anchor, emptyList(), emptyList(), SemesterSettings("2026-11-16"),
                    exams = listOf(ExamEntity(title = "测试", date = "2026-11-23", startTime = "09:00", endTime = "11:00"))
                )
            }
        )
        return next
    }

    @Test fun widgetRefreshJustBeforeMidnightDoesNotSkipMonday() {
        val midnight = LocalDateTime.parse("2026-11-23T00:00")
        assertEquals(midnight, nextWidgetAt("2026-11-22T23:59:59", "2026-11-22T23:59:59"))
        assertEquals(midnight, nextWidgetAt("2026-11-22T23:59:59", "2026-11-23T00:00:02"))
    }

    @Test fun exactDigestIsNotRepeatedAndARefreshCannotSkipTheNextExamAlarm() {
        val digest = LocalDateTime.parse("2026-11-22T20:00")
        assertEquals(LocalDateTime.parse("2026-11-25T20:00"), ReminderScheduler.nextOnlineDigestTrigger(digest))
        val due = digest.plusMinutes(5)
        val exams = listOf(ExamEntity(title = "示例", date = "2026-11-22", startTime = "20:35", endTime = "21:35"))
        var actual = due.minusSeconds(1)
        var scheduled: LocalDateTime? = null
        ReminderScheduler.refreshWidgetsAndRearm(
            clock = { actual },
            refresh = { actual = due.plusSeconds(1) },
            rearm = { anchor ->
                scheduled = ScheduleLogic.nextExamReminderEvent(
                    anchor, exams, ReminderSettings(examDayBeforeEnabled = false, examMinutesBefore = 30)
                )?.triggerAt
            }
        )
        assertEquals(due, scheduled)
    }

    @Test fun renderingAcrossAnExamBoundaryRearmsItOnceThenMovesToTheEnd() {
        assertEquals(LocalDateTime.parse("2026-11-23T09:00"),
            nextWidgetAt("2026-11-23T08:59:59", "2026-11-23T09:00:01"))
        assertEquals(LocalDateTime.parse("2026-11-23T11:00"),
            nextWidgetAt("2026-11-23T09:00", "2026-11-23T09:00:01"))
    }

    @Test fun failedWidgetRenderStillRearmsOnceFromTheOriginalTime() {
        val before = LocalDateTime.parse("2026-11-22T23:59:59")
        val anchors = mutableListOf<LocalDateTime>()
        assertThrows(IllegalStateException::class.java) {
            ReminderScheduler.refreshWidgetsAndRearm(
                clock = { before },
                refresh = { error("synthetic widget failure") },
                rearm = { anchors += it }
            )
        }
        assertEquals(listOf(before), anchors)
    }

    private fun title(
        at: String, kind: String = ReminderScheduler.KIND_EXAM, stage: String? = null,
        start: Long? = starts, end: Long? = ends, minutes: Int = 60
    ) = deliveredReminderTitle(kind, stage, "示例", minutes, start, end, millis(at), zone)

    @Test fun minuteCountdownUsesDeliveryTimeForEveryAdvanceReminder() {
        assertEquals("60 分钟后考试 · 示例", title("2026-11-23T08:00:00.250"))
        assertEquals("5 分钟后考试 · 示例", title("2026-11-23T08:55"))
        assertEquals("5 分钟后上课 · 示例", title("2026-11-23T08:55", ReminderScheduler.KIND_CLASS))
        assertEquals("5 分钟后活动 · 示例", title("2026-11-23T08:55", ReminderScheduler.KIND_ACTIVITY))
        assertEquals("即将考试 · 示例", title("2026-11-23T08:59:45"))
    }

    @Test fun delayedDayBeforeReminderRespectsLocalMidnight() {
        val stage = ExamReminderStage.DAY_BEFORE.name
        assertEquals("明天有考试 · 示例", title("2026-11-22T23:59:59", stage = stage))
        assertEquals("今天有考试 · 示例", title("2026-11-23T00:00", stage = stage))
        assertEquals("考试已开始 · 示例", title("2026-11-23T09:15", stage = stage))
        assertNull(title("2026-11-23T11:01", stage = stage))
    }

    @Test fun startIsInclusiveEndIsExclusiveAndEvaluationSurvivesTheEnd() {
        assertEquals("课程已开始 · 示例", title("2026-11-23T09:00", ReminderScheduler.KIND_CLASS))
        assertEquals("考试已开始 · 示例", title("2026-11-23T10:59:59"))
        assertEquals("活动已开始 · 示例", title("2026-11-23T09:10", ReminderScheduler.KIND_ACTIVITY))
        for (kind in listOf(ReminderScheduler.KIND_EXAM, ReminderScheduler.KIND_CLASS, ReminderScheduler.KIND_ACTIVITY)) {
            assertNull(title("2026-11-23T11:00", kind))
            assertNull(title("2026-11-23T11:30", kind))
        }
        assertEquals("二课活动评价提醒 · 示例", title(
            "2026-11-23T11:05", ReminderScheduler.KIND_ACTIVITY, CampusActivityReminderStage.POST_EVALUATE.name
        ))
    }

    @Test fun legacyAlarmsWithoutTimestampsStillUseTheirConfiguredLead() {
        assertEquals("15 分钟后上课 · 示例", title(
            "2026-11-23T08:45", ReminderScheduler.KIND_CLASS, start = null, end = null, minutes = 15
        ))
        assertEquals("明天有考试 · 示例", title(
            "2026-11-22T19:00", stage = ExamReminderStage.DAY_BEFORE.name, start = null, end = null
        ))
        assertNull(title("2026-11-23T11:00", start = null))
        assertEquals("5 分钟后考试 · 示例", title("2026-11-23T08:55", end = null))
    }

    @Test fun refreshSpanningAnAlreadyDeliveredAlarmDoesNotQueueItTwice() {
        val due = LocalDateTime.parse("2026-11-23T08:00")
        var current = due.minusSeconds(1)
        val settings = ReminderSettings(examDayBeforeEnabled = false, examMinutesBefore = 30)
        val exams = listOf(ExamEntity(title = "合成考试", date = "2026-11-23", startTime = "08:30", endTime = "09:30"))
        fun next(now: LocalDateTime) = ScheduleLogic.nextExamReminderEvent(now, exams, settings)?.triggerAt
        ReminderScheduler.refreshWidgetsAndRearm(
            clock = { current },
            refresh = { current = due },
            rearm = { startedAt ->
                val clock = ReminderScheduler.WindowClock(startedAt) { current }
                // The old widget timestamp would select a trigger that already fired.
                assertEquals(due, next(clock.widgetAt))
                assertNull(next(clock.reminderNow()))
                current = due.plusSeconds(1)
                assertEquals(current, clock.reminderNow())
                assertNull(next(clock.reminderNow()))
            }
        )
    }
}
