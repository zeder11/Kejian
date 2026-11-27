package com.zeder11.kejian.ui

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