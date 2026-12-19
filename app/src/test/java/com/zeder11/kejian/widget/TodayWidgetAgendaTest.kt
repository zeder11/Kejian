package com.zeder11.kejian.widget

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.logic.ClassOccurrence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class TodayWidgetAgendaTest {
    private val now = LocalDateTime.parse("2026-12-19T10:00")
    private val day = now.toLocalDate().toString()
    private fun course(id: String, from: String, to: String) = ClassOccurrence(
        CourseEntity(id = id, name = id),
        SessionEntity(id, id, 6, 1, 2, weeks = listOf(1)),
        LocalTime.parse(from), LocalTime.parse(to)
    )
    private val current = course("长课", "08:00", "11:00")
    private val ended = course("短课", "09:00", "10:00")
    private val next = course("下午课", "13:00", "15:00")
    private val activity = CampusActivityEntity(
        id = "activity", title = "示例活动", date = day, startTime = "11:00", endTime = "12:00"
    )
    private val exam = ExamEntity(id = "exam", title = "示例考试", date = day, startTime = "11:00", endTime = "11:40")

    @Test fun neverSuggestsAnEndedOverlapOrCountsItAsRemaining() {
        val classes = listOf(current, ended, next)
        assertEquals("之后 13:00 下午课（今天还剩 1 节）",
            widgetFollowUp(now, classes, emptyList(), emptyList(), featuredSessionId = "长课"))
        assertEquals("同时进行 08:00 长课",
            widgetFollowUp(now, classes, emptyList(), listOf(exam), featuredExamId = "exam"))
    }

    @Test fun comparesActualStartTimesAcrossTypesAndHonorsHiddenOrCancelledActivities() {
        assertEquals("之后 11:00 考试·示例考试",
            widgetFollowUp(now, listOf(next), listOf(activity), listOf(exam)))
        assertEquals("之后 11:00 活动·示例活动",
            widgetFollowUp(now, listOf(next), listOf(activity), listOf(exam.copy(startTime = "11:30"))))
        val ignored = listOf(activity.copy(showInSchedule = false), activity.copy(schoolStatus = CampusActivityStatus.CANCELLED))
        assertNull(widgetFollowUp(now, listOf(ended), ignored,
            listOf(exam.copy(date = "2026-12-20"), exam.copy(startTime = "无时间"))))
        assertNull(widgetFollowUp(now, emptyList(), listOf(activity), emptyList(), featuredActivityId = "activity"))
    }

    @Test fun dayOffCancelsClassesButNeverHidesAnExamOrActivity() {
        assertEquals("1 场考试 · 2 活动", todayWidgetBadge(0, 1, 2, true))
        assertEquals("1 场考试", todayWidgetBadge(0, 1, 0, true))
        assertEquals("放假停课", todayWidgetBadge(0, 0, 0, true))
        assertEquals("今日无课", todayWidgetBadge(0, 0, 0, false))
    }
}
