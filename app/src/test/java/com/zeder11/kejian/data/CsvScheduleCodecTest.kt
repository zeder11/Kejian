package com.zeder11.kejian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvScheduleCodecTest {
    @Test
    fun templateCsv_parsesAndBuildsValidSchedule() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)
        val template = CsvScheduleCodec.generateTemplateCsv()
        val preview = CsvScheduleCodec.parseCsv(
            rawText = template,
            existingCourses = emptyList(),
            existingSessions = emptyList(),
            settings = settings,
            replaceAll = true
        )
        assertEquals(2, preview.rows.size)
        assertEquals(2, preview.validCount)
        assertEquals(0, preview.errorCount)

        val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, emptyList(), emptyList())
        assertEquals(2, courses.size)
        assertEquals(2, sessions.size)
        assertEquals("高等数学", courses[0].name)
        assertEquals(WeekType.ODD, sessions[1].weekType)
    }

    @Test
    fun parseCsv_detectsInvalidRowsAndConflictsAndRevalidatesOnDelete() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)
        val existingCourse = CourseEntity("c0", "已有物理")
        val existingSession = SessionEntity("s0", "c0", weekday = 2, startPeriod = 1, endPeriod = 2, weeks = (1..16).toList())
        val csv = """
            课程名,星期,开始节,结束节,周次,单双周,教室,教师,备注
            线代,周二,1,2,1-16,全部,A101,,
            线代,周三,3,4,"1-4,7-10",双周,A102,王老师,
            空名课程,8,1,2,1-16,全部,,,
            ,周四,1,2,1-16,全部,,,
        """.trimIndent()

        val previewAppend = CsvScheduleCodec.parseCsv(csv, listOf(existingCourse), listOf(existingSession), settings, replaceAll = false)
        assertEquals(4, previewAppend.rows.size)
        assertEquals(1, previewAppend.validCount)
        assertEquals(3, previewAppend.errorCount)
        assertTrue(previewAppend.rows[0].conflictError?.contains("已有物理") == true)

        // Switching to replaceAll resolves the conflict with existingCourse, leaving only the 2 parse errors
        val previewReplace = CsvScheduleCodec.revalidate(previewAppend.rows, listOf(existingCourse), listOf(existingSession), replaceAll = true)
        assertEquals(2, previewReplace.validCount)
        assertEquals(2, previewReplace.errorCount)

        // Removing error rows leaves clean importable preview
        val cleaned = CsvScheduleCodec.revalidate(previewReplace.rows.filter { it.isValid }, listOf(existingCourse), listOf(existingSession), replaceAll = true)
        assertEquals(2, cleaned.validCount)
        assertEquals(0, cleaned.errorCount)
        val (courses, sessions) = CsvScheduleCodec.buildImportData(cleaned, listOf(existingCourse), listOf(existingSession))
        assertEquals(1, courses.size)
        assertEquals(2, sessions.size)
    }

    @Test
    fun appendMode_mergesSessionsIntoSameNamedExistingCourse() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)
        val existingCourse = CourseEntity("c1", "大学物理", teacher = "张老师")
        val existingSession = SessionEntity("s1", "c1", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = (1..16).toList())
        val csv = "大学物理,星期四,3,4,1-16,全部,B202,,"

        val preview = CsvScheduleCodec.parseCsv(csv, listOf(existingCourse), listOf(existingSession), settings, replaceAll = false)
        assertEquals(0, preview.errorCount)
        val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, listOf(existingCourse), listOf(existingSession))
        assertEquals(1, courses.size)
        assertEquals("c1", courses.first().id)
        assertEquals(2, sessions.size)
    }

    @Test
    fun allowConflict_permitsOverlappingExistingAndIntraCsvCourses() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)
        val existingCourse = CourseEntity("c1", "大学物理")
        val existingSession = SessionEntity("s1", "c1", weekday = 2, startPeriod = 3, endPeriod = 4, weeks = (1..16).toList())
        val csv = """
            课程名,星期,开始节,结束节,周次,单双周,教室,教师,备注
            大学物理实验,周二,3,4,2-16,双周,实验楼301,陈老师,双周实验
            数值计算,周二,3,4,1-16,全部,A105,周老师,重修并行
        """.trimIndent()

        val blocked = CsvScheduleCodec.parseCsv(
            rawText = csv,
            existingCourses = listOf(existingCourse),
            existingSessions = listOf(existingSession),
            settings = settings,
            replaceAll = false,
            allowConflict = false
        )
        assertEquals(2, blocked.errorCount)
        assertEquals(0, blocked.validCount)

        val allowed = CsvScheduleCodec.revalidate(
            rows = blocked.rows,
            existingCourses = listOf(existingCourse),
            existingSessions = listOf(existingSession),
            replaceAll = false,
            allowConflict = true
        )
        assertEquals(0, allowed.errorCount)
        assertEquals(2, allowed.validCount)

        val (courses, sessions) = CsvScheduleCodec.buildImportData(allowed, listOf(existingCourse), listOf(existingSession))
        assertEquals(3, courses.size)
        assertEquals(3, sessions.size)
    }
}
