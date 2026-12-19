package com.zeder11.kejian.ui

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

class WeekScheduleImageExporterTest {
    @Test
    fun computeWeekGridData_usesSnapshotSettingsOverridesExamsAndDetectsWeekendActivity() {
        val archiveMonday = LocalDate.of(2026, 3, 2)
        val archiveSettings = SemesterSettings(
            firstWeekMonday = archiveMonday.toString(),
            totalWeeks = 18,
            periods = listOf(
                PeriodTime(1, "08:00", "08:45"),
                PeriodTime(2, "08:55", "09:40"),
                PeriodTime(3, "10:00", "10:45"),
                PeriodTime(4, "10:55", "11:40")
            )
        )
        val c1 = CourseEntity(id = "c1", name = "高等数学", location = "一教101")
        val c2 = CourseEntity(id = "c2", name = "大学物理实验", location = "实验楼B202")
        val onlineInWeek = CourseEntity(
            id = "c-online-2",
            name = "中国近代史网课",
            kind = CourseKind.ONLINE,
            platform = "学习通",
            startWeek = 1,
            endWeek = 4
        )
        val onlineLater = CourseEntity(
            id = "c-online-9",
            name = "后期通识课",
            kind = CourseKind.ONLINE,
            platform = "智慧树",
            startWeek = 9,
            endWeek = 16
        )
        val mondaySession = SessionEntity(
            id = "s-mon",
            courseId = c1.id,
            weekday = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = listOf(1, 2)
        )
        val wedSession = SessionEntity(
            id = "s-wed",
            courseId = c2.id,
            weekday = 3,
            startPeriod = 3,
            endPeriod = 4,
            weeks = listOf(2)
        )
        val saturdayDate = archiveMonday.plusWeeks(1).plusDays(5).toString() // week 2 Saturday (2026-03-14)
        val wednesdayDate = archiveMonday.plusWeeks(1).plusDays(2).toString() // week 2 Wednesday (2026-03-11)
        val mondayDate = archiveMonday.plusWeeks(1).toString() // week 2 Monday (2026-03-09)

        val snapshot = WeekShareSnapshot(
            title = "2025-2026-2 春 · 第 2 周课表",
            week = 2,
            totalWeeks = 18,
            monday = archiveMonday.plusWeeks(1),
            settings = archiveSettings,
            courses = listOf(c1, c2, onlineInWeek, onlineLater),
            sessions = listOf(mondaySession, wedSession),
            dayOverrides = listOf(
                DayOverrideEntity(date = wednesdayDate, type = DayOverrideType.SKIP, note = "春季运动会"),
                DayOverrideEntity(date = saturdayDate, type = DayOverrideType.MAKEUP, targetWeek = 2, targetWeekday = 1, note = "补周一")
            ),
            sessionExceptions = listOf(
                SessionExceptionEntity(date = mondayDate, sessionId = mondaySession.id, overrideLocation = "二教G401")
            ),
            exams = listOf(
                ExamEntity(id = "e1", title = "高等数学期中", date = saturdayDate, startTime = "14:00", endTime = "16:00", location = "B101")
            )
        )

        val grid5 = WeekScheduleImageExporter.computeWeekGridData(snapshot, includeWeekend = false)
        assertEquals(listOf(1, 2, 3, 4, 5), grid5.days)
        assertTrue(grid5.hasWeekendActivity)
        assertTrue(grid5.hasAnyTags)
        // Wednesday is SKIP so no placed classes on day 3.
        assertTrue(grid5.placedByDay.getValue(3).isEmpty())
        // Monday keeps its override location.
        assertEquals("二教G401", grid5.placedByDay.getValue(1).single().occurrence.effectiveLocation)
        // Makeup class on Saturday and exam on Saturday are still computed inside placedByDay/weekExams.
        assertEquals(1, grid5.placedByDay.getValue(6).size)
        assertEquals(listOf("高等数学期中"), grid5.weekExams.map { it.title })
        assertEquals(listOf("中国近代史网课"), grid5.activeOnlineCourses.map { it.name })

        // Without weekend activity, hasWeekendActivity stays false when weekend is clear.
        val quietWeekend = WeekScheduleImageExporter.computeWeekGridData(
            snapshot.copy(
                dayOverrides = snapshot.dayOverrides.filterNot { it.date == saturdayDate },
                exams = emptyList()
            ),
            includeWeekend = false
        )
        assertFalse(quietWeekend.hasWeekendActivity)
    }

    @Test
    fun fiveDayImageExcludesWeekendEventsButRetainsFullWeekForWarning() {
        val monday = LocalDate.of(2026, 12, 28)
        fun exam(day: Long, title: String) = ExamEntity(
            id = title, title = title, date = monday.plusDays(day).toString(),
            startTime = "08:00", endTime = "10:00", location = "考场$day"
        )
        fun activity(day: Long, title: String) = CampusActivityEntity(
            id = title, title = title, date = " ${monday.plusDays(day)} ",
            startTime = "14:00", endTime = "15:00", location = "会场$day"
        )
        val snapshot = WeekShareSnapshot(
            title = "跨年课表", week = 1, totalWeeks = 20, monday = monday,
            settings = SemesterSettings(monday.toString()),
            courses = listOf(CourseEntity(name = "在线自习", kind = CourseKind.ONLINE)),
            sessions = emptyList(), dayOverrides = emptyList(), sessionExceptions = emptyList(),
            exams = listOf(exam(4, "周五测验"), exam(5, "周六测验"), exam(7, "下周测验")),
            campusActivities = listOf(
                activity(0, "周一活动"), activity(6, "周日活动"), activity(7, "下周活动"),
                activity(5, "已取消").copy(schoolStatus = CampusActivityStatus.CANCELLED),
                activity(2, "不在课表").copy(showInSchedule = false)
            )
        )
        val grid5 = WeekScheduleImageExporter.computeWeekGridData(snapshot, includeWeekend = false)
        val grid7 = WeekScheduleImageExporter.computeWeekGridData(snapshot, includeWeekend = true)
        assertTrue(grid5.hasWeekendActivity)
        assertEquals(grid7.weekExams, grid5.weekExams)
        assertEquals(grid7.weekActivities, grid5.weekActivities)
        assertEquals(listOf("周日活动"), grid5.activitiesByDate.getValue("2027-01-03").map { it.title })
        val expectedWeekdays = listOf(
            "考试 · 1/1 08:00–10:00  周五测验  @ 考场4",
            "活动 · 12/28 14:00–15:00  周一活动  @ 会场0",
            "本周线上课：在线自习",
            "课程补充"
        )
        assertEquals(expectedWeekdays, WeekScheduleImageExporter.buildFooterLines(grid5, listOf("课程补充")))
        val expectedWeek = expectedWeekdays.toMutableList().apply {
            add(1, "考试 · 1/2 08:00–10:00  周六测验  @ 考场5")
            add(3, "活动 · 1/3 14:00–15:00  周日活动  @ 会场6")
        }
        assertEquals(expectedWeek, WeekScheduleImageExporter.buildFooterLines(grid7, listOf("课程补充")))
        val onlyWeekend = snapshot.copy(
            courses = emptyList(), exams = listOf(exam(5, "周六测验")), campusActivities = listOf(activity(6, "周日活动"))
        )
        val hidden = WeekScheduleImageExporter.computeWeekGridData(onlyWeekend, includeWeekend = false)
        assertTrue(hidden.hasWeekendActivity)
        assertFalse(hidden.hasAnyTags)
        assertTrue(WeekScheduleImageExporter.buildFooterLines(hidden, emptyList()).isEmpty())
    }

    @Test
    fun pruneExpiredShareCache_keepsRecentFilesUpToLimitAndDeletesExpiredFiles() {
        val dir = Files.createTempDirectory("week-share-cache-test").toFile()
        try {
            val nowMs = 1_795_500_000_000L
            val dayMs = 24L * 60L * 60L * 1000L
            val expired = File(dir, "expired.png").apply { writeText("old"); setLastModified(nowMs - dayMs - 1_000L) }
            val olderValid = File(dir, "older_valid.png").apply { writeText("v1"); setLastModified(nowMs - 3_600_000L) }
            val recent1 = File(dir, "recent_1.png").apply { writeText("r1"); setLastModified(nowMs - 120_000L) }
            val recent2 = File(dir, "recent_2.png").apply { writeText("r2"); setLastModified(nowMs - 60_000L) }
            val recent3 = File(dir, "recent_3.png").apply { writeText("r3"); setLastModified(nowMs - 10_000L) }
            val nonPng = File(dir, "keep.txt").apply { writeText("ignore"); setLastModified(nowMs - dayMs * 10L) }

            WeekScheduleImageExporter.pruneExpiredShareCache(
                dir = dir,
                nowMs = nowMs,
                maxAgeMs = dayMs,
                maxFilesToKeep = 3
            )

            assertFalse(expired.exists())
            assertFalse(olderValid.exists()) // trimmed by maxFilesToKeep = 3
            assertTrue(recent1.exists())
            assertTrue(recent2.exists())
            assertTrue(recent3.exists())
            assertTrue(nonPng.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
