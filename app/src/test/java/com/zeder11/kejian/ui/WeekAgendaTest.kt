package com.zeder11.kejian.ui

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.logic.ScheduleLogic
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class WeekAgendaTest {
    private val exam = ExamEntity("shared", "合成考试", date = "2026-12-19", startTime = "10:00", endTime = "11:00")
    private val activity = CampusActivityEntity("shared", title = "合成活动", date = "2026-12-19",
        startTime = "09:00", endTime = "10:00")

    @Test fun ongoingThenNextThenFinishedEvenWhenIdsOverlap() {
        val old = exam.copy(id = "old", date = "2026-12-14")
        val next = activity.copy(id = "tomorrow", date = "2026-12-20")
        fun keys(time: String) = weekAgenda(listOf(old, exam), listOf(next, activity),
            LocalDateTime.parse("2026-12-19T$time")).map { it.key }
        assertEquals(listOf("activity:shared", "exam:shared", "activity:tomorrow", "exam:old"), keys("09:59"))
        assertEquals(listOf("exam:shared", "activity:tomorrow", "exam:old", "activity:shared"), keys("10:00"))
        assertEquals(listOf("activity:tomorrow", "exam:old", "activity:shared", "exam:shared"), keys("11:00"))
    }

    @Test fun otherWeeksAreChronologicalAndEmptyWeekStaysEmpty() {
        for (now in listOf("2026-12-04T11:00", "2027-01-05T11:00").map { LocalDateTime.parse(it) }) {
            assertEquals(listOf("activity:shared", "exam:shared"),
                weekAgenda(listOf(exam), listOf(activity), now).map { it.key })
            assertEquals(emptyList<WeekAgendaItem>(), weekAgenda(emptyList(), emptyList(), now))
        }
    }

    @Test fun dayOffSeparatesLessonsFromExamsAndActivitiesAtTheExactEndTime() {
        val date = java.time.LocalDate.parse("2026-12-19")
        val exams = listOf(exam, exam.copy(id = "later", date = "2026-12-20"))
        val activities = ScheduleLogic.scheduledActivitiesForDate(date, listOf(
            activity, activity.copy(id = "hidden", showInSchedule = false),
            activity.copy(id = "tomorrow", date = "2026-12-20")
        ))
        fun text(hour: Int): String {
            val now = date.atTime(hour, 0)
            return scheduleExtrasLabel(date, ScheduleLogic.partitionExams(exams, now).first, activities, now)
        }
        assertEquals("1 场考试 · 1 项校园活动", text(9))
        assertEquals("1 场考试", text(10))
        assertEquals("", text(11))
        assertEquals("1 场考试", scheduleExtrasLabel(date.plusDays(1), exams, emptyList()))
    }
}
