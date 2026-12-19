package com.zeder11.kejian.logic

import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.ReminderSettings
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderPreviewTest {
    private val semester = SemesterSettings("2026-11-16", 3, listOf(PeriodTime(1, "00:10", "00:55")))
    private val courses = listOf(CourseEntity(id = "class", name = "周一课程"))
    private val sessions = listOf(SessionEntity("s", "class", 1, 1, 1, weeks = listOf(2, 3)))
    private val exams = listOf(
        ExamEntity(id = "exam", title = "示例考试", date = "2026-11-23", startTime = "09:00", endTime = "11:00")
    )
    private val settings = ReminderSettings(enabled = true, minutesBefore = 15, examMinutesBefore = 30)

    private fun nextClass(now: LocalDateTime) = ScheduleLogic.nextReminderEvent(
        now, courses, sessions, semester, settings.minutesBefore
    )?.triggerAt

    private fun nextExam(now: LocalDateTime) = ScheduleLogic.nextExamReminderEvent(now, exams, settings)?.triggerAt

    @Test
    fun previewFollowsTheEarliestTriggerThroughMidnightAndTheNextTeachingWeek() {
        val initial = LocalDateTime.parse("2026-11-22T18:59")
        val firstClass = LocalDateTime.parse("2026-11-22T23:55")
        val evening = LocalDateTime.parse("2026-11-22T19:00")
        val morning = LocalDateTime.parse("2026-11-23T08:30")
        assertEquals(firstClass, nextClass(initial))
        assertEquals(evening, nextExam(initial))
        assertEquals(60_000L, ScheduleLogic.reminderPreviewDelayMillis(initial, nextClass(initial), nextExam(initial)))
        assertEquals(0L, ScheduleLogic.reminderPreviewDelayMillis(evening, firstClass, nextExam(initial)))
        assertEquals(morning, nextExam(evening))
        assertEquals(295 * 60_000L, ScheduleLogic.reminderPreviewDelayMillis(evening, firstClass, morning))
        assertEquals(0L, ScheduleLogic.reminderPreviewDelayMillis(firstClass, firstClass, morning))
        assertEquals(LocalDateTime.parse("2026-11-29T23:55"), nextClass(firstClass))
        assertEquals(515 * 60_000L, ScheduleLogic.reminderPreviewDelayMillis(firstClass, nextClass(firstClass), morning))
        assertNull(nextExam(morning))
    }

    @Test
    fun resumeAfterBothTimesHavePassedRefreshesImmediatelyAndEmptyPreviewsDoNotPoll() {
        val before = LocalDateTime.parse("2026-11-22T18:59")
        val resumed = LocalDateTime.parse("2026-11-23T10:00")
        assertEquals(0L, ScheduleLogic.reminderPreviewDelayMillis(resumed, nextClass(before), nextExam(before)))
        val lastClass = nextClass(resumed)!!
        assertNull(nextExam(resumed))
        assertEquals(1L, ScheduleLogic.reminderPreviewDelayMillis(lastClass.minusNanos(1), lastClass, null))
        assertNull(ScheduleLogic.reminderPreviewDelayMillis(lastClass, nextClass(lastClass), nextExam(lastClass)))
    }

    @Test
    fun examOnlyAndSimultaneousTriggersUseOneBoundary() {
        val now = LocalDateTime.parse("2026-11-23T08:29:59")
        val trigger = nextExam(now)!!
        assertEquals(1_000L, ScheduleLogic.reminderPreviewDelayMillis(now, null, trigger))
        assertEquals(1_000L, ScheduleLogic.reminderPreviewDelayMillis(now, trigger, trigger))
        assertEquals(0L, ScheduleLogic.reminderPreviewDelayMillis(trigger, trigger, trigger))
    }
}
