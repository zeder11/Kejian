package com.zeder11.kejian.data

import com.zeder11.kejian.logic.ScheduleLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class IcsScheduleExporterTest {

    private fun unfold(ics: String): List<String> =
        ics.replace("\r\n ", "").split("\r\n")

    @Test
    fun export_skipsOnlyInvertedEventsFromAnOldBellSchedule() {
        val settings = SemesterSettings(
            firstWeekMonday = "2026-09-14", totalWeeks = 1,
            periods = listOf(PeriodTime(1, "10:00", "10:45"), PeriodTime(2, "09:00", "09:45"))
        )
        val course = CourseEntity("c", "物理")
        val invalid = SessionEntity("bad", "c", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = listOf(1))
        val valid = invalid.copy(id = "good", weekday = 2, startPeriod = 2)
        val lines = unfold(IcsScheduleExporter.export(listOf(course), listOf(invalid, valid), settings))

        assertEquals(1, lines.count { it == "BEGIN:VEVENT" })
        assertTrue(lines.contains("DTSTART;TZID=Asia/Shanghai:20260915T090000"))
        assertTrue(lines.contains("DTEND;TZID=Asia/Shanghai:20260915T094500"))
    }

    @Test
    fun export_skipsZeroDurationAndInvertedMakeupEventsFromOldBellSchedule() {
        val settings = SemesterSettings(
            firstWeekMonday = "2026-09-14",
            totalWeeks = 1,
            periods = listOf(
                PeriodTime(1, "08:00", "08:45"),
                PeriodTime(2, "07:15", "08:00"),
                PeriodTime(3, "10:00", "10:45")
            )
        )
        val course = CourseEntity("c", "物理")
        val zeroDuration = SessionEntity("zero", "c", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = listOf(1))
        val valid = SessionEntity("good", "c", weekday = 1, startPeriod = 3, endPeriod = 3, weeks = listOf(1))
        val makeup = DayOverrideEntity(
            date = "2026-09-19",
            type = DayOverrideType.MAKEUP,
            targetWeek = 1,
            targetWeekday = 1,
            note = "补周一"
        )
        val lines = unfold(
            IcsScheduleExporter.export(
                courses = listOf(course),
                sessions = listOf(zeroDuration, valid),
                settings = settings,
                dayOverrides = listOf(makeup)
            )
        )

        assertEquals(2, lines.count { it == "BEGIN:VEVENT" })
        assertTrue(lines.contains("DTSTART;TZID=Asia/Shanghai:20260914T100000"))
        assertTrue(lines.contains("DTSTART;TZID=Asia/Shanghai:20260919T100000"))
        assertFalse(lines.any { it.contains("T080000") })
    }

    @Test
    fun export_generatesValidRfc5545WithOverridesExceptionsAndOutOfTermExams() {
        val monday = "2026-09-14" // Week 1 Monday
        val settings = SemesterSettings(
            firstWeekMonday = monday,
            totalWeeks = 18,
            periods = fengxianPeriodTimes()
        )
        val c1 = CourseEntity(
            id = "course-math",
            name = "高等数学, 上（精讲;测试）",
            teacher = "张教授",
            location = "一教 A201\\东",
            note = "带教材\n别迟到"
        )
        val s1 = SessionEntity(
            id = "sess-math-mon",
            courseId = c1.id,
            weekday = 1,
            startPeriod = 1,
            endPeriod = 2,
            weekType = WeekType.ALL,
            weeks = listOf(1, 2)
        )
        // Week 2 Monday (2026-09-21) skipped due to holiday
        val skipHoliday = DayOverrideEntity(
            date = "2026-09-21",
            type = DayOverrideType.SKIP,
            note = "中秋放假"
        )
        // Makeup class scheduled AFTER totalWeeks (in week 19 Saturday: 2027-01-23), pulling Week 2 Monday classes
        val outOfTermMakeup = DayOverrideEntity(
            date = "2027-01-23",
            type = DayOverrideType.MAKEUP,
            targetWeek = 2,
            targetWeekday = 1,
            targetDate = "2026-09-21",
            note = "寒假前补课"
        )
        // Week 1 Monday (2026-09-14) has room override
        val roomOverride = SessionExceptionEntity(
            date = "2026-09-14",
            sessionId = s1.id,
            cancelled = false,
            overrideLocation = "二教 B305"
        )
        // Exam scheduled in week 19 (outside 1..18 regular teaching weeks)
        val finalExam = ExamEntity(
            id = "exam-math-final",
            title = "高等数学期末考试",
            courseId = c1.id,
            date = "2027-01-20",
            startTime = "09:00",
            endTime = "11:00",
            location = "一教 B101",
            note = "闭卷考试"
        )

        val ics = IcsScheduleExporter.export(
            courses = listOf(c1),
            sessions = listOf(s1),
            settings = settings,
            dayOverrides = listOf(skipHoliday, outOfTermMakeup),
            sessionExceptions = listOf(roomOverride),
            exams = listOf(finalExam),
            calendarName = "课间测试课表",
            exportedAtUtc = Instant.parse("2026-11-23T04:00:00Z")
        )

        // CRLF line endings & 75-octet limit per physical line
        assertTrue(ics.contains("\r\n"))
        val rawLines = ics.split("\r\n").dropLast(1)
        assertTrue(rawLines.all { it.toByteArray(Charsets.UTF_8).size <= 75 })

        val lines = unfold(ics)
        assertTrue(lines.contains("BEGIN:VCALENDAR"))
        assertTrue(lines.contains("TZID:Asia/Shanghai"))
        assertTrue(lines.contains("DTSTAMP:20261123T040000Z"))

        // Week 1 class (2026-09-14) present with custom location and escaped summary
        assertTrue(lines.contains("UID:kejian-class-sess-math-mon-20260914@kejian.sit"))
        assertTrue(lines.contains("DTSTART;TZID=Asia/Shanghai:20260914T082000"))
        assertTrue(lines.contains("DTEND;TZID=Asia/Shanghai:20260914T095500"))
        assertTrue(lines.contains("LOCATION:二教 B305"))
        assertTrue(lines.contains("SUMMARY:高等数学\\, 上（精讲\\;测试）"))

        // Skipped holiday (2026-09-21) must NOT produce an event
        assertFalse(lines.any { it.contains("20260921") })

        // Out-of-term makeup class (2027-01-23) IS included with original teacher & location + makeup note
        assertTrue(lines.contains("UID:kejian-class-sess-math-mon-20270123@kejian.sit"))
        assertTrue(lines.contains("DTSTART;TZID=Asia/Shanghai:20270123T082000"))
        assertTrue(lines.any { it.startsWith("DESCRIPTION:") && it.contains("调休补课（寒假前补课）") && it.contains("别迟到") })
        assertTrue(lines.contains("LOCATION:一教 A201\\\\东"))

        // Out-of-term exam IS included
        assertTrue(lines.contains("UID:kejian-exam-exam-math-final@kejian.sit"))
        assertTrue(lines.contains("DTSTART;TZID=Asia/Shanghai:20270120T090000"))
        assertTrue(lines.contains("DTEND;TZID=Asia/Shanghai:20270120T110000"))
        assertTrue(lines.contains("SUMMARY:【考试】高等数学期末考试"))
        assertEquals(3, lines.count { it == "BEGIN:VEVENT" })
    }

    @Test
    fun foldIcsLine_handlesEmojiAndSupplementaryCharsWithoutCorruptionOrOverflow() {
        val boundaryLines = listOf(
            "DESCRIPTION:" + "a".repeat(61) + "📚尾端内容",
            "DESCRIPTION:" + "a".repeat(62) + "📚",
            "SUMMARY:" + "📚".repeat(35) + "𠮷".repeat(20),
            "DESCRIPTION:" + "高数👩‍🎓".repeat(18) + "\\n带资料📚"
        )
        for (original in boundaryLines) {
            val folded = IcsScheduleExporter.foldIcsLine(original)
            val physicalLines = folded.split("\r\n")
            assertTrue(
                "每条物理折行都不得超过 75 UTF-8 字节，实际=${physicalLines.map { it.toByteArray(Charsets.UTF_8).size }}",
                physicalLines.all { it.toByteArray(Charsets.UTF_8).size <= 75 }
            )
            assertFalse("折行不能生成孤立代理置换符", folded.contains('\uFFFD'))
            assertEquals(original, folded.replace("\r\n ", ""))
        }
    }
}
