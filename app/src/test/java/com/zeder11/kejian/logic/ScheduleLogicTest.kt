package com.zeder11.kejian.logic

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.ReminderSettings
import com.zeder11.kejian.data.SampleData
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.data.fengxianPeriodTimes
import com.zeder11.kejian.data.xuhuiPeriodTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class ScheduleLogicTest {
    @Test
    fun todayActivityPreviewPrioritizesOngoingAndUpcomingWithoutDroppingExpandedRows() {
        val day = "2026-09-01"
        val rows = (8..13).map { hour ->
            CampusActivityEntity(id = hour.toString(), title = "合成活动", date = day,
                startTime = "%02d:00".format(java.util.Locale.ROOT, hour),
                endTime = "%02d:00".format(java.util.Locale.ROOT, hour + 1))
        }
        fun visible(time: String) = ScheduleLogic.todayActivityPreview(
            rows, LocalDateTime.parse("${day}T$time")
        ).map { it.id }
        assertEquals(listOf("8", "9", "10"), visible("07:50"))
        assertEquals(listOf("11", "12", "13"), visible("11:00"))
        assertEquals(listOf("13"), visible("13:25"))
        assertEquals(listOf("11", "12", "13"), visible("14:00"))
        assertEquals(6, rows.size)
    }

    @Test
    fun examReminderFallbackKeepsTiedDayBeforeTriggersAndClampsLeadTime() {
        val now = LocalDateTime.parse("2026-11-18T12:00")
        val first = ExamEntity("e1", "测试考试一", date = "2026-12-20", startTime = "09:00", endTime = "11:00")
        val second = first.copy(id = "e2", title = "测试考试二", startTime = "13:00", endTime = "15:00")
        val later = first.copy(id = "e3", date = "2026-12-21")
        val settings = ReminderSettings(examReminderEnabled = true, examDayBeforeEnabled = true, examMinutesBefore = 999)
        val exams = listOf(later, second, first)

        val fallback = ScheduleLogic.upcomingExamReminderEvents(now, exams, settings)
        assertEquals(listOf("e1", "e2"), fallback.map { it.exam.id })
        assertTrue(fallback.all { it.stage == ExamReminderStage.DAY_BEFORE && it.triggerAt == LocalDateTime.parse("2026-12-19T19:00") })
        assertEquals(listOf("e1"), ScheduleLogic.upcomingExamReminderEvents(now, exams, settings, maxCount = 1).map { it.exam.id })

        val lead = ScheduleLogic.nextExamReminderEvent(LocalDateTime.parse("2026-12-19T20:00"), exams, settings)!!
        assertEquals(ExamReminderStage.MINUTES_BEFORE, lead.stage)
        assertEquals(240, lead.minutesBefore)
        assertEquals(LocalDateTime.parse("2026-12-20T05:00"), lead.triggerAt)
    }

    @Test
    fun campusActivityReminderFallbackKeepsAllTiedEarliestTriggersUpToLimit() {
        val now = LocalDateTime.parse("2026-11-18T12:00")
        val activity = CampusActivityEntity(
            id = "a1",
            title = "测试讲座",
            date = "2026-12-20",
            startTime = "15:00",
            endTime = "16:00",
            reminderEnabled = true,
            remindEvaluate = true
        )
        val activities = listOf(activity.copy(id = "a3", date = "2026-12-21"), activity.copy(id = "a2"), activity)
        val fallback = ScheduleLogic.upcomingCampusActivityReminderEvents(now, activities)
        assertEquals(listOf("a1", "a2"), fallback.map { it.activity.id })
        assertTrue(fallback.all { it.stage == CampusActivityReminderStage.BEFORE_START && it.triggerAt == LocalDateTime.parse("2026-12-20T14:30") })
        assertEquals(listOf("a1"), ScheduleLogic.upcomingCampusActivityReminderEvents(now, activities, maxCount = 1).map { it.activity.id })
    }

    private fun session(
        id: String = "s",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = (1..16).toList(),
        type: WeekType = WeekType.ALL,
        courseId: String = "c"
    ) = SessionEntity(id, courseId, day, start, end, type, weeks)

    @Test
    fun teachingWeek_usesSevenDaysFromFirstMonday() {
        val monday = LocalDate.of(2026, 9, 7)
        assertEquals(1, ScheduleLogic.teachingWeek(monday, monday))
        assertEquals(1, ScheduleLogic.teachingWeek(monday.plusDays(6), monday))
        assertEquals(2, ScheduleLogic.teachingWeek(monday.plusDays(7), monday))
        assertEquals(0, ScheduleLogic.teachingWeek(monday.minusDays(1), monday))
        assertEquals(0, ScheduleLogic.teachingWeek(monday.minusDays(7), monday))
        assertEquals(-1, ScheduleLogic.teachingWeek(monday.minusDays(8), monday))
    }

    @Test
    fun formatWeekRanges_collapsesRunsAndHandlesEmpty() {
        assertEquals("", ScheduleLogic.formatWeekRanges(emptyList()))
        assertEquals("1-16", ScheduleLogic.formatWeekRanges((1..16).toList()))
        assertEquals("1-4,7-10,13", ScheduleLogic.formatWeekRanges(listOf(10, 1, 2, 3, 4, 7, 8, 9, 13, 2)))
    }

    @Test
    fun weekRange_acceptsContinuousAndMultipleRanges() {
        assertEquals(listOf(1, 2, 3, 4, 7, 8, 9, 10), ScheduleLogic.parseWeeks("1-4,7–10", 20).getOrThrow())
        assertEquals(listOf(1, 3, 5), ScheduleLogic.parseWeeks("1，3、5", 20).getOrThrow())
    }

    @Test
    fun weekRange_rejectsReversedAndOutOfBounds() {
        assertTrue(ScheduleLogic.parseWeeks("8-3", 20).isFailure)
        assertTrue(ScheduleLogic.parseWeeks("1-21", 20).isFailure)
        assertTrue(ScheduleLogic.parseWeeks("", 20).isFailure)
    }

    @Test
    fun weekRange_returnsValidationFailuresForOversizedNumbersAndMissingWeeks() {
        for (input in listOf("2147483648", "1-2147483648", "2147483648-2147483649")) {
            assertTrue(input, ScheduleLogic.parseWeeks(input, 20).isFailure)
        }
        val separatorOnly = ScheduleLogic.parseWeeks("， 、；", 20)
        assertTrue(separatorOnly.exceptionOrNull()?.message.orEmpty().contains("请填写上课周次"))
    }

    @Test
    fun bellSchedule_rejectsOutOfOrderAndOverlappingPeriodsButAllowsTouchingTimes() {
        val first = PeriodTime(1, "10:00", "10:45")
        for (secondStart in listOf("09:00", "10:40")) {
            val failure = assertThrows(IllegalArgumentException::class.java) {
                ScheduleLogic.validatePeriodTimes(listOf(first, PeriodTime(2, secondStart, "11:00")))
            }
            assertTrue(failure.message.orEmpty().contains("第 2 节"))
        }
        ScheduleLogic.validatePeriodTimes(listOf(first, PeriodTime(2, "10:45", "11:30")))
    }

    @Test
    fun weekRange_handlesBoundaryNumbersDuplicatesFullWidthDashesAndZeroTotalWeeks() {
        assertEquals(
            listOf(1, 2, 3, 4, 6),
            ScheduleLogic.parseWeeks(" 1 至 3 , 2 ～ 4 \r\n 6—6 ", 20).getOrThrow()
        )
        for (invalid in listOf("0", "0-5", "1--3", "-1", "99999999999999999999")) {
            assertTrue(invalid, ScheduleLogic.parseWeeks(invalid, 20).isFailure)
        }
        assertTrue(ScheduleLogic.parseWeeks("1", 0).isFailure)
    }

    @Test
    fun bellSchedule_rejectsEmptyOverflowEqualStartEndAndInvalidFormat() {
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleLogic.validatePeriodTimes(emptyList())
        }
        val periods21 = (0 until 21).map { idx ->
            val start = LocalTime.MIDNIGHT.plusMinutes(idx * 30L)
            val end = start.plusMinutes(30)
            PeriodTime(idx + 1, start.toString().take(5), end.toString().take(5))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleLogic.validatePeriodTimes(periods21)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleLogic.validatePeriodTimes(listOf(PeriodTime(1, "08:00", "08:00")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleLogic.validatePeriodTimes(listOf(PeriodTime(1, "09:00", "08:00")))
        }
        val badStart = assertThrows(IllegalArgumentException::class.java) {
            ScheduleLogic.validatePeriodTimes(listOf(PeriodTime(1, "8:00", "08:45")))
        }
        assertTrue(badStart.message.orEmpty().contains("第 1 节开始时间"))

        val badEnd = assertThrows(IllegalArgumentException::class.java) {
            ScheduleLogic.validatePeriodTimes(listOf(PeriodTime(1, "08:00", "25:00")))
        }
        assertTrue(badEnd.message.orEmpty().contains("第 1 节结束时间"))

        ScheduleLogic.validatePeriodTimes(listOf(PeriodTime(1, " 08:00 ", " 08:45 ")))
        ScheduleLogic.validatePeriodTimes(listOf(PeriodTime(1, "00:00", "00:45")))
        ScheduleLogic.validatePeriodTimes(periods21.take(20))
    }

    @Test
    fun suggestNextPeriodTime_staysMonotonicNearMidnightAndReturnsNullAtEndOfDay() {
        assertEquals(
            PeriodTime(2, "20:35", "21:20"),
            ScheduleLogic.suggestNextPeriodTime(listOf(PeriodTime(1, "19:40", "20:25")))
        )
        for (endTime in listOf("23:05", "23:45", "23:50", "23:57:30", "23:58")) {
            val prev = PeriodTime(1, "22:20", endTime)
            val suggested = ScheduleLogic.suggestNextPeriodTime(listOf(prev))
            assertTrue("endTime=$endTime 应生成有效下一节", suggested != null)
            ScheduleLogic.validatePeriodTimes(listOf(prev, suggested!!))
        }
        assertNull(ScheduleLogic.suggestNextPeriodTime(listOf(PeriodTime(1, "23:10", "23:58:30"))))
        assertNull(ScheduleLogic.suggestNextPeriodTime(listOf(PeriodTime(1, "23:10", "23:59"))))
        val periods20 = (0 until 20).map { idx ->
            val start = LocalTime.MIDNIGHT.plusMinutes(idx * 30L)
            val end = start.plusMinutes(30)
            PeriodTime(idx + 1, start.toString().take(5), end.toString().take(5))
        }
        assertNull(ScheduleLogic.suggestNextPeriodTime(periods20))
    }

    @Test
    fun planForDate_skipsZeroDurationSessionFromLegacyBellScheduleAcrossRemindersAndWidget() {
        val periods = listOf(
            PeriodTime(1, "08:00", "08:45"),
            PeriodTime(2, "07:15", "08:00"),
            PeriodTime(3, "10:00", "10:45")
        )
        val course = CourseEntity("c1", "高等数学")
        val zeroDur = session("s-zero", day = 1, start = 1, end = 2, weeks = listOf(1), courseId = "c1")
        val valid = session("s-valid", day = 1, start = 3, end = 3, weeks = listOf(1), courseId = "c1")
        val settings = SemesterSettings("2026-09-14", totalWeeks = 1, periods = periods)
        val day = LocalDate.of(2026, 9, 14)

        assertEquals(
            listOf("s-valid"),
            ScheduleLogic.planForDate(day, listOf(course), listOf(zeroDur, valid), settings).occurrences.map { it.session.id }
        )
        assertEquals(
            listOf("s-valid"),
            ScheduleLogic.upcomingReminderEvents(
                LocalDateTime.of(day, LocalTime.of(7, 30)),
                listOf(course),
                listOf(zeroDur, valid),
                settings,
                minutesBefore = 15
            ).map { it.session.id }
        )
        assertEquals(
            LocalDateTime.of(day, LocalTime.of(10, 0)),
            ScheduleLogic.nextWidgetRefreshAt(
                LocalDateTime.of(day, LocalTime.of(7, 30)),
                listOf(course),
                listOf(zeroDur, valid),
                settings
            )
        )
    }

    @Test
    fun oddAndEven_filterTheSpecifiedRanges() {
        val odd = session(weeks = (1..4).toList(), type = WeekType.ODD)
        assertTrue(ScheduleLogic.occursInWeek(odd, 1))
        assertFalse(ScheduleLogic.occursInWeek(odd, 2))
        assertTrue(ScheduleLogic.occursInWeek(odd, 3))
        assertFalse(ScheduleLogic.occursInWeek(odd, 5))
    }

    @Test
    fun conflict_disjointWeeksAreAllowed() {
        val early = session(id = "a", weeks = (1..8).toList())
        val late = session(id = "b", weeks = (9..16).toList(), courseId = "other")
        assertFalse(ScheduleLogic.hasConflict(early, late))
    }

    @Test
    fun conflict_sharedWeekAndPeriodIsRejected() {
        val a = session(id = "a", weeks = (1..8).toList())
        val b = session(id = "b", start = 2, end = 3, weeks = (8..16).toList(), courseId = "other")
        assertTrue(ScheduleLogic.hasConflict(a, b))
    }

    @Test
    fun conflict_oddAndEvenDoNotCollide() {
        val odd = session(id = "a", type = WeekType.ODD)
        val even = session(id = "b", type = WeekType.EVEN, courseId = "other")
        assertFalse(ScheduleLogic.hasConflict(odd, even))
    }

    @Test
    fun conflict_differentDayOrPeriodIsAllowed() {
        assertFalse(ScheduleLogic.hasConflict(session(id = "a"), session(id = "b", day = 2)))
        assertFalse(ScheduleLogic.hasConflict(session(id = "a"), session(id = "b", start = 3, end = 4)))
    }

    @Test
    fun occurrences_filterOutsideSemesterAndMergePeriodTimes() {
        val course = CourseEntity("c", "大学物理", location = "A203")
        val settings = SemesterSettings("2026-09-14", 20)
        val mondayWeek1 = LocalDate.of(2026, 9, 14)
        val morning = ScheduleLogic.occurrencesForDate(mondayWeek1, listOf(course), listOf(session()), settings)
        assertEquals(1, morning.size)
        assertEquals(LocalTime.of(8, 20), morning[0].start)
        assertEquals(LocalTime.of(9, 55), morning[0].end)

        // Official SIT period 7-8 ends cleanly at 16:30 (physical chemistry finishes at 16:30)
        val physChem = CourseEntity("chem", "物理化学", location = "一教102")
        val p78 = session(id = "s78", day = 3, start = 7, end = 8, weeks = (1..16).toList(), courseId = "chem")
        val wed = ScheduleLogic.occurrencesForDate(LocalDate.of(2026, 11, 18), listOf(physChem), listOf(p78), settings)
        assertEquals(1, wed.size)
        assertEquals(LocalTime.of(14, 55), wed[0].start)
        assertEquals(LocalTime.of(16, 30), wed[0].end)
        assertNull(ScheduleLogic.focusOccurrence(wed, LocalDateTime.of(2026, 11, 18, 16, 30)))

        // Xuhui campus starts 08:00
        val xuhuiSettings = settings.copy(periods = xuhuiPeriodTimes())
        val xuhuiMorning = ScheduleLogic.occurrencesForDate(mondayWeek1, listOf(course), listOf(session()), xuhuiSettings)
        assertEquals(LocalTime.of(8, 0), xuhuiMorning[0].start)
        assertEquals(LocalTime.of(9, 35), xuhuiMorning[0].end)

        assertTrue(ScheduleLogic.occurrencesForDate(LocalDate.of(2027, 2, 1), listOf(course), listOf(session()), settings).isEmpty())
    }

    @Test
    fun focus_prefersOngoingThenUpcoming() {
        val course = CourseEntity("c", "大学物理")
        val first = ClassOccurrence(course, session(id = "a"), LocalTime.of(8, 0), LocalTime.of(9, 40))
        val second = ClassOccurrence(course, session(id = "b", start = 3, end = 4), LocalTime.of(10, 0), LocalTime.of(11, 40))
        assertEquals(first, ScheduleLogic.focusOccurrence(listOf(first, second), LocalDateTime.of(2026, 9, 7, 9, 0)))
        assertEquals(second, ScheduleLogic.focusOccurrence(listOf(first, second), LocalDateTime.of(2026, 9, 7, 9, 41)))
        assertNull(ScheduleLogic.focusOccurrence(listOf(first, second), LocalDateTime.of(2026, 9, 7, 12, 0)))
    }

    @Test
    fun suggestPeriodRange_avoidsOccupiedNextPeriod() {
        val occupied = session(day = 1, start = 2, end = 3, weeks = listOf(1))
        assertEquals(1 to 1, ScheduleLogic.suggestPeriodRange(1, weekday = 1, week = 1, sessions = listOf(occupied), periodCount = 12))
        assertEquals(1 to 2, ScheduleLogic.suggestPeriodRange(1, weekday = 1, week = 2, sessions = listOf(occupied), periodCount = 12))
        assertEquals(12 to 12, ScheduleLogic.suggestPeriodRange(12, weekday = 1, week = 1, sessions = emptyList(), periodCount = 12))
    }

    @Test
    fun nextReminderEvent_skipsPassedTriggerAndHonorsOddEvenWeeks() {
        val course = CourseEntity("c", "大学物理", location = "A203")
        val settings = SemesterSettings("2026-09-14", totalWeeks = 4, periods = fengxianPeriodTimes())
        val oddMonday = session(id = "odd", day = 1, start = 1, end = 2, weeks = (1..4).toList(), type = WeekType.ODD)
        // Before 08:05 trigger on week 1 Monday -> picks week 1 Monday 08:05
        val early = ScheduleLogic.nextReminderEvent(
            now = LocalDateTime.of(2026, 9, 14, 7, 50),
            courses = listOf(course),
            sessions = listOf(oddMonday),
            settings = settings,
            minutesBefore = 15
        )
        assertEquals(LocalDateTime.of(2026, 9, 14, 8, 5), early?.triggerAt)

        // At 08:10 on week 1 Monday -> trigger 08:05 already passed, week 2 is even, so next is week 3 Monday (2026-09-28)
        val afterTrigger = ScheduleLogic.nextReminderEvent(
            now = LocalDateTime.of(2026, 9, 14, 8, 10),
            courses = listOf(course),
            sessions = listOf(oddMonday),
            settings = settings,
            minutesBefore = 15
        )
        assertEquals(LocalDateTime.of(2026, 9, 28, 8, 5), afterTrigger?.triggerAt)

        // After semester ends -> null
        assertNull(
            ScheduleLogic.nextReminderEvent(
                now = LocalDateTime.of(2026, 10, 17, 8, 0),
                courses = listOf(course),
                sessions = listOf(oddMonday),
                settings = settings,
                minutesBefore = 15
            )
        )
    }

    @Test
    fun dayOverride_skipClearsDayAndMakeupAppliesTargetWeekWithoutSelfCancellation() {
        val monday = LocalDate.of(2026, 9, 7) // Week 1 Mon
        val settings = SemesterSettings(monday.toString(), totalWeeks = 10)
        val physics = CourseEntity("c-phy", "大学物理", location = "A203")
        val art = CourseEntity("c-art", "艺术导论", location = "音乐厅")
        // Thu odd-week class (occurs week 1, 3, ...) + regular Sat class (week 4)
        val thuOdd = session(id = "s-thu", day = 4, start = 1, end = 2, weeks = (1..10).toList(), type = WeekType.ODD, courseId = "c-phy")
        val satAll = session(id = "s-sat", day = 6, start = 3, end = 4, weeks = (1..10).toList(), type = WeekType.ALL, courseId = "c-art")

        val thuWeek3 = LocalDate.of(2026, 9, 24) // Week 3 Thu
        val satWeek4 = LocalDate.of(2026, 10, 3) // Week 4 Sat
        val overrides = listOf(
            DayOverrideEntity(date = thuWeek3.toString(), type = DayOverrideType.SKIP, note = "提前放假"),
            DayOverrideEntity(
                date = satWeek4.toString(),
                type = DayOverrideType.MAKEUP,
                targetWeek = 3,
                targetWeekday = 4,
                targetDate = thuWeek3.toString(),
                note = "周六补周四"
            )
        )

        // Skipped Thursday has 0 classes
        assertTrue(ScheduleLogic.occurrencesForDate(thuWeek3, listOf(physics, art), listOf(thuOdd, satAll), settings, overrides).isEmpty())

        // Makeup Saturday replaces art class with Week 3 Thu physics class (even though thuWeek3 itself is SKIP!)
        val satOccs = ScheduleLogic.occurrencesForDate(satWeek4, listOf(physics, art), listOf(thuOdd, satAll), settings, overrides)
        assertEquals(1, satOccs.size)
        assertEquals("大学物理", satOccs[0].course.name)
    }

    @Test
    fun sessionException_cancelsSingleDayOrOverridesLocationOnlyOnTargetDate() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 10)
        val physics = CourseEntity("c1", "大学物理", location = "A203")
        val mon = session(id = "s1", day = 1, start = 1, end = 2, weeks = (1..10).toList(), courseId = "c1")
        val week1Mon = LocalDate.of(2026, 9, 7)
        val week2Mon = LocalDate.of(2026, 9, 14)

        val moveRoom = SessionExceptionEntity(date = week1Mon.toString(), sessionId = "s1", cancelled = false, overrideLocation = "阶梯101")
        val occsMoved = ScheduleLogic.occurrencesForDate(week1Mon, listOf(physics), listOf(mon), settings, sessionExceptions = listOf(moveRoom))
        assertEquals(1, occsMoved.size)
        assertEquals("阶梯101", occsMoved[0].effectiveLocation)
        assertTrue(occsMoved[0].hasLocationOverride)

        // Week 2 Monday retains default location
        val occsWeek2 = ScheduleLogic.occurrencesForDate(week2Mon, listOf(physics), listOf(mon), settings, sessionExceptions = listOf(moveRoom))
        assertEquals("A203", occsWeek2[0].effectiveLocation)
        assertFalse(occsWeek2[0].hasLocationOverride)

        // Cancelling week 1 Monday removes only week 1
        val cancelled = SessionExceptionEntity(date = week1Mon.toString(), sessionId = "s1", cancelled = true)
        assertTrue(ScheduleLogic.occurrencesForDate(week1Mon, listOf(physics), listOf(mon), settings, sessionExceptions = listOf(cancelled)).isEmpty())
        assertEquals(1, ScheduleLogic.occurrencesForDate(week2Mon, listOf(physics), listOf(mon), settings, sessionExceptions = listOf(cancelled)).size)
    }

    @Test
    fun nextReminderEvent_skipsHolidayAndHonorsMakeupAndCustomLocation() {
        val settings = SemesterSettings("2026-09-14", totalWeeks = 4)
        val course = CourseEntity("c1", "概率论", location = "C302")
        val monSession = session(id = "s1", day = 1, start = 1, end = 2, weeks = (1..4).toList(), courseId = "c1")
        val overrides = listOf(
            DayOverrideEntity(date = "2026-09-14", type = DayOverrideType.SKIP),
            DayOverrideEntity(date = "2026-09-19", type = DayOverrideType.MAKEUP, targetWeek = 1, targetWeekday = 1)
        )
        val exceptions = listOf(
            SessionExceptionEntity(date = "2026-09-19", sessionId = "s1", overrideLocation = "临时 D108")
        )
        val event = ScheduleLogic.nextReminderEvent(
            now = LocalDateTime.of(2026, 9, 14, 7, 0),
            courses = listOf(course),
            sessions = listOf(monSession),
            settings = settings,
            minutesBefore = 15,
            dayOverrides = overrides,
            sessionExceptions = exceptions
        )
        // 2026-09-14 skipped, jumps to Saturday 2026-09-19 makeup at 08:05 with overridden room
        assertEquals(LocalDateTime.of(2026, 9, 19, 8, 5), event?.triggerAt)
        assertEquals("临时 D108", event?.effectiveLocation)
    }

    @Test
    fun partitionExamsAndNextExamReminder_fireDayBeforeAndMinutesBeforeCleanly() {
        val past = ExamEntity("e0", "期中测验", date = "2026-11-10", startTime = "09:00", endTime = "11:00", location = "B101")
        val upcoming = ExamEntity("e1", "大学物理期末", date = "2026-11-20", startTime = "09:00", endTime = "11:00", location = "A301 · 18座")
        val later = ExamEntity("e2", "概率论期末", date = "2026-11-22", startTime = "14:00", endTime = "16:00")
        val now = LocalDateTime.of(2026, 11, 18, 12, 0)

        val (upList, doneList) = ScheduleLogic.partitionExams(listOf(later, past, upcoming), now)
        assertEquals(listOf("大学物理期末", "概率论期末"), upList.map { it.title })
        assertEquals(listOf("期中测验"), doneList.map { it.title })

        val reminderSettings = ReminderSettings(
            examReminderEnabled = true,
            examDayBeforeEnabled = true,
            examMinutesBefore = 60
        )
        // Before 19:00 previous day (2026-11-19 19:00)
        val dayBeforeEvent = ScheduleLogic.nextExamReminderEvent(now, listOf(past, later, upcoming), reminderSettings)
        assertEquals(ExamReminderStage.DAY_BEFORE, dayBeforeEvent?.stage)
        assertEquals(LocalDateTime.of(2026, 11, 19, 19, 0), dayBeforeEvent?.triggerAt)

        // After 19:00 previous day -> picks 60 minutes before exam (2026-11-20 08:00)
        val sameMorningEvent = ScheduleLogic.nextExamReminderEvent(
            now = LocalDateTime.of(2026, 11, 19, 19, 1),
            exams = listOf(past, later, upcoming),
            settings = reminderSettings
        )
        assertEquals(ExamReminderStage.MINUTES_BEFORE, sameMorningEvent?.stage)
        assertEquals(LocalDateTime.of(2026, 11, 20, 8, 0), sameMorningEvent?.triggerAt)

        // Disabling day-before immediately selects 60 minutes before trigger even on Nov 18
        val noDayBefore = ScheduleLogic.nextExamReminderEvent(
            now = now,
            exams = listOf(upcoming),
            settings = reminderSettings.copy(examDayBeforeEnabled = false)
        )
        assertEquals(LocalDateTime.of(2026, 11, 20, 8, 0), noDayBefore?.triggerAt)

        // Disabling examReminderEnabled yields null
        assertNull(ScheduleLogic.nextExamReminderEvent(now, listOf(upcoming), reminderSettings.copy(examReminderEnabled = false)))
    }

    @Test
    fun assignOverlapColumns_laysOutConcurrentSessionsSideBySideAndReusesColumns() {
        val c1 = CourseEntity("c1", "大学物理")
        val c2 = CourseEntity("c2", "大学物理实验")
        val c3 = CourseEntity("c3", "工程实践")
        val c4 = CourseEntity("c4", "英语")
        val occs = listOf(
            ClassOccurrence(c1, session(id = "s1", day = 3, start = 1, end = 4, weeks = listOf(2), courseId = "c1"), LocalTime.of(8, 0), LocalTime.of(11, 40)),
            ClassOccurrence(c2, session(id = "s2", day = 3, start = 1, end = 2, weeks = listOf(2), courseId = "c2"), LocalTime.of(8, 0), LocalTime.of(9, 40)),
            ClassOccurrence(c3, session(id = "s3", day = 3, start = 3, end = 4, weeks = listOf(2), courseId = "c3"), LocalTime.of(10, 0), LocalTime.of(11, 40)),
            ClassOccurrence(c4, session(id = "s4", day = 3, start = 7, end = 8, weeks = listOf(2), courseId = "c4"), LocalTime.of(15, 30), LocalTime.of(17, 10))
        )
        val placed = ScheduleLogic.assignOverlapColumns(occs).associateBy { it.occurrence.session.id }
        assertEquals(0, placed["s1"]!!.columnIndex)
        assertEquals(2, placed["s1"]!!.columnCount)
        assertEquals(1, placed["s2"]!!.columnIndex)
        assertEquals(2, placed["s2"]!!.columnCount)
        assertEquals(1, placed["s3"]!!.columnIndex)
        assertEquals(2, placed["s3"]!!.columnCount)
        assertEquals(0, placed["s4"]!!.columnIndex)
        assertEquals(1, placed["s4"]!!.columnCount)
    }

    @Test
    fun assignOverlapColumns_countsSharedEndPeriodAndReusesColumnAfterIt() {
        fun occurrence(id: String, start: Int, end: Int) = ClassOccurrence(
            course = CourseEntity(id, id),
            session = session(id = id, start = start, end = end, courseId = id),
            start = LocalTime.of(7 + start, 0),
            end = LocalTime.of(7 + end, 45)
        )

        val classes = listOf(
            occurrence("A", 1, 3),
            occurrence("B", 2, 4),
            occurrence("C", 3, 5),
            occurrence("D", 4, 6)
        )

        val placed = ScheduleLogic.assignOverlapColumns(classes)
        assertEquals(placed, ScheduleLogic.assignOverlapColumns(classes.reversed()))
        assertEquals(listOf(0, 1, 2, 0), placed.map { it.columnIndex })
        assertEquals(listOf(3, 3, 3, 3), placed.map { it.columnCount })
    }

    @Test
    fun sit2026FallCalendar_mapsSep14AsWeek1AndOctMakeupCorrectly() {
        val settings = SemesterSettings("2026-09-14", totalWeeks = 19)
        assertEquals(1, ScheduleLogic.teachingWeek(LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 14)))
        assertEquals(10, ScheduleLogic.teachingWeek(LocalDate.of(2026, 11, 18), LocalDate.of(2026, 9, 14)))

        val wedCourse = CourseEntity("c-wed", "物理化学")
        val wedSession = session(id = "sw", day = 3, start = 7, end = 8, weeks = (1..16).toList(), courseId = "c-wed")
        val overrides = SampleData.sit2026FallOverrides()
        // Sep 20 (Sunday) makes up Oct 7 (Wednesday, week 4); Oct 5 (Monday) skipped
        val sep20 = ScheduleLogic.planForDate(LocalDate.of(2026, 9, 20), listOf(wedCourse), listOf(wedSession), settings, overrides)
        assertEquals(DayOverrideType.MAKEUP, sep20.dayOverride?.type)
        assertEquals(1, sep20.occurrences.size)
        val oct5 = ScheduleLogic.planForDate(LocalDate.of(2026, 10, 5), listOf(wedCourse), listOf(wedSession), settings, overrides)
        assertEquals(DayOverrideType.SKIP, oct5.dayOverride?.type)
        assertTrue(oct5.occurrences.isEmpty())
    }

    @Test
    fun onlineCourses_filterActiveAndSortUncheckedWithNearestDeadlineFirst() {
        val checked = CourseEntity(
            id = "o1",
            name = "已学完礼仪",
            kind = CourseKind.ONLINE,
            platform = "超星学习通",
            startWeek = 1,
            endWeek = 16,
            deadlineDate = "2026-11-22",
            lastCheckedWeek = 10
        )
        val urgent = CourseEntity(
            id = "o2",
            name = "急迫通识课",
            kind = CourseKind.ONLINE,
            platform = "智慧树",
            startWeek = 1,
            endWeek = 8,
            deadlineDate = "2026-11-20",
            lastCheckedWeek = 0
        )
        val regular = CourseEntity(
            id = "o3",
            name = "普通线上课",
            kind = CourseKind.ONLINE,
            platform = "中国大学MOOC",
            startWeek = 2,
            endWeek = 16,
            deadlineDate = "2026-12-25",
            lastCheckedWeek = 0
        )
        val result = ScheduleLogic.focusOnlineCoursesForToday(
            courses = listOf(checked, regular, urgent),
            currentWeek = 10,
            today = LocalDate.of(2026, 11, 18)
        )
        // Unchecked urgent deadline (2 days) sorts before unchecked distant deadline, and checked moves last
        assertEquals(listOf("o2", "o3", "o1"), result.map { it.course.id })
        assertFalse(result[0].checkedThisWeek)
        assertFalse(result[1].checkedThisWeek)
        assertTrue(result[2].checkedThisWeek)
        assertEquals(2L, result[0].daysUntilDeadline)

        val upcoming = CourseEntity(
            id = "o4",
            name = "中华传统思想",
            kind = CourseKind.ONLINE,
            platform = "超星尔雅",
            startWeek = 5,
            endWeek = 14
        )
        val week3Preview = ScheduleLogic.focusOnlineCoursesForToday(
            courses = listOf(upcoming),
            currentWeek = 3,
            today = LocalDate.of(2026, 9, 30)
        )
        assertEquals(1, week3Preview.size)
        assertFalse(week3Preview[0].isActiveInWeek)
    }

    @Test
    fun activeCourseTodosForToday_filtersCompletedAndSortsByDueDate() {
        val c1 = CourseEntity("c1", "大学物理")
        val c2 = CourseEntity("c2", "高等数学")
        val today = LocalDate.of(2026, 11, 19)
        val completed = CourseTodoEntity("t-done", "c1", "已完成作业", dueDate = "2026-11-19", completed = true)
        val later = CourseTodoEntity("t-later", "c2", "一周后习题", dueDate = "2026-11-24")
        val overdue = CourseTodoEntity("t-old", "c1", "补交实验", dueDate = "2026-11-18")
        val tomorrow = CourseTodoEntity("t-tom", "c1", "实验报告", dueDate = "2026-11-20")
        val undated = CourseTodoEntity("t-none", "c2", "复习绪论", dueDate = "")

        val sorted = ScheduleLogic.activeCourseTodosForToday(
            todos = listOf(completed, later, undated, tomorrow, overdue),
            courses = listOf(c1, c2),
            today = today
        )
        assertEquals(listOf("t-old", "t-tom", "t-later", "t-none"), sorted.map { it.todo.id })
        assertEquals(-1L, sorted[0].daysUntilDue)
        assertEquals(1L, sorted[1].daysUntilDue)
        assertEquals(5L, sorted[2].daysUntilDue)
        assertNull(sorted[3].daysUntilDue)
        assertEquals("大学物理", sorted[0].course?.name)
    }

    @Test
    fun nextReminderEvent_respectsIncludeActivitiesFlag() {
        val settings = SemesterSettings("2026-09-14", totalWeeks = 10)
        val club = CourseEntity("c-club", "吉他社排练", location = "学生活动中心", kind = CourseKind.ACTIVITY)
        val monClub = session(id = "s-club", day = 1, start = 9, end = 11, weeks = (1..10).toList(), courseId = "c-club")
        val now = LocalDateTime.of(2026, 9, 14, 15, 0)

        assertNull(
            ScheduleLogic.nextReminderEvent(
                now = now,
                courses = listOf(club),
                sessions = listOf(monClub),
                settings = settings,
                minutesBefore = 15,
                includeActivities = false
            )
        )
        val included = ScheduleLogic.nextReminderEvent(
            now = now,
            courses = listOf(club),
            sessions = listOf(monClub),
            settings = settings,
            minutesBefore = 15,
            includeActivities = true
        )
        assertEquals("c-club", included?.course?.id)
    }

    @Test
    fun upcomingReminderEvents_preschedulesSevenDaysAndFallsBackBeyondHorizon() {
        val settings = SemesterSettings("2026-09-14", totalWeeks = 10)
        val monCourse = CourseEntity("c1", "高等数学", location = "一教 A101")
        val wedCourse = CourseEntity("c2", "大学化学", location = "二教 B202")
        val club = CourseEntity("c3", "摄影社", kind = CourseKind.ACTIVITY)
        val sessions = listOf(
            session(id = "s1", day = 1, start = 1, end = 2, weeks = (1..10).toList(), courseId = "c1"),
            session(id = "s2", day = 3, start = 3, end = 4, weeks = listOf(1, 2), courseId = "c2"),
            session(id = "s3", day = 5, start = 9, end = 10, weeks = listOf(1, 2), courseId = "c3")
        )
        val overrides = listOf(
            DayOverrideEntity(date = "2026-09-16", type = DayOverrideType.SKIP, note = "停课"),
            DayOverrideEntity(date = "2026-09-19", type = DayOverrideType.MAKEUP, targetWeek = 1, targetWeekday = 3)
        )
        val exceptions = listOf(
            SessionExceptionEntity(date = "2026-09-19", sessionId = "s2", overrideLocation = "补课阶梯")
        )

        val weekEvents = ScheduleLogic.upcomingReminderEvents(
            now = LocalDateTime.of(2026, 9, 14, 7, 0),
            courses = listOf(monCourse, wedCourse, club),
            sessions = sessions,
            settings = settings,
            minutesBefore = 15,
            dayOverrides = overrides,
            sessionExceptions = exceptions,
            includeActivities = false,
            horizonDays = 7L,
            maxCount = 32
        )
        // Expected triggers: Mon 9/14 08:05 (s1), Sat 9/19 10:00 (s2 makeup w/ room override), Mon 9/21 08:05 (s1, if <= 7d from 07:00 -> 9/21 08:05 > 9/21 07:00 so only 2 in window)
        assertEquals(listOf("高等数学", "大学化学"), weekEvents.map { it.course.name })
        assertEquals("补课阶梯", weekEvents[1].effectiveLocation)
        assertEquals(LocalDateTime.of(2026, 9, 14, 8, 5), weekEvents[0].triggerAt)

        // When next course is > 7 days away (week 5 only), fallback returns the single earliest future event
        val week5Course = CourseEntity("c5", "形势与政策", location = "大礼堂")
        val week5Session = session(id = "s5", day = 1, start = 1, end = 2, weeks = listOf(5), courseId = "c5")
        val beyondHorizon = ScheduleLogic.upcomingReminderEvents(
            now = LocalDateTime.of(2026, 9, 14, 7, 0),
            courses = listOf(week5Course),
            sessions = listOf(week5Session),
            settings = settings,
            minutesBefore = 15,
            horizonDays = 7L,
            maxCount = 32
        )
        assertEquals(1, beyondHorizon.size)
        assertEquals("形势与政策", beyondHorizon[0].course.name)
    }

    @Test
    fun upcomingExamReminderEvents_preschedulesMultiExamAndFallsBackBeyondHorizon() {
        val now = LocalDateTime.of(2026, 11, 18, 12, 0)
        val e1 = ExamEntity("e1", "大学物理", date = "2026-11-20", startTime = "09:00", endTime = "11:00")
        val e2 = ExamEntity("e2", "概率论", date = "2026-11-23", startTime = "14:00", endTime = "16:00")
        val e3Far = ExamEntity("e3", "有机化学", date = "2026-12-20", startTime = "09:00", endTime = "11:00")
        val reminderSettings = ReminderSettings(
            examReminderEnabled = true,
            examDayBeforeEnabled = true,
            examMinutesBefore = 60
        )

        val within7Days = ScheduleLogic.upcomingExamReminderEvents(
            now = now,
            exams = listOf(e1, e2, e3Far),
            settings = reminderSettings,
            horizonDays = 7L,
            maxCount = 16
        )
        // e1: 11/19 19:00 & 11/20 08:00; e2: 11/22 19:00 & 11/23 13:00 (all <= 11/25 12:00); e3Far excluded
        assertEquals(4, within7Days.size)
        assertEquals(listOf("大学物理", "大学物理", "概率论", "概率论"), within7Days.map { it.exam.title })

        val fallbackFar = ScheduleLogic.upcomingExamReminderEvents(
            now = now,
            exams = listOf(e3Far),
            settings = reminderSettings,
            horizonDays = 7L,
            maxCount = 16
        )
        assertEquals(1, fallbackFar.size)
        assertEquals("有机化学", fallbackFar[0].exam.title)
        assertEquals(ExamReminderStage.DAY_BEFORE, fallbackFar[0].stage)
    }

    @Test
    fun semesterProgress_andCurrentPeriodTimelineFraction_computeAccurateBoundaries() {
        val pre = ScheduleLogic.semesterProgress(0, 20)
        assertEquals(0f, pre.fraction, 0.001f)
        assertEquals("尚未开学", pre.statusLabel)

        val mid = ScheduleLogic.semesterProgress(10, 20)
        assertEquals(0.5f, mid.fraction, 0.001f)
        assertEquals("第 10 / 20 周", mid.statusLabel)
        assertEquals("距学期末还剩 10 周", mid.detailLabel)

        val end = ScheduleLogic.semesterProgress(20, 20)
        assertEquals(1f, end.fraction, 0.001f)
        assertEquals("最后 1 周 · 注意考试", end.detailLabel)

        val after = ScheduleLogic.semesterProgress(21, 20)
        assertEquals(1f, after.fraction, 0.001f)
        assertEquals("学期已结束", after.statusLabel)

        val periods = fengxianPeriodTimes()
        assertNull(ScheduleLogic.currentPeriodTimelineFraction(LocalTime.of(7, 30), periods))
        // Fengxian period 1 is 08:20-09:05 -> 08:42:30 is ~0.5
        val inFirst = ScheduleLogic.currentPeriodTimelineFraction(LocalTime.of(8, 42, 30), periods)!!
        assertEquals(0.5f, inFirst, 0.02f)
        // Gap between period 1 (ends 09:05) and period 2 (starts 09:10) -> boundary 1.0f
        assertEquals(1.0f, ScheduleLogic.currentPeriodTimelineFraction(LocalTime.of(9, 7), periods)!!, 0.001f)
        assertNull(ScheduleLogic.currentPeriodTimelineFraction(LocalTime.of(21, 30), periods))
    }

    @Test
    fun nonCurrentWeekSessionsForDay_skipsOverlappingActiveClassesAndSkipsHolidays() {
        val settings = SemesterSettings("2026-09-14", totalWeeks = 16)
        val cActive = CourseEntity("c1", "高等数学")
        val cOtherEmpty = CourseEntity("c2", "单周实验")
        val cOtherConflict = CourseEntity("c3", "冲突课程")
        val sActive = session("s1", day = 1, start = 1, end = 2, weeks = listOf(1, 2, 3), courseId = "c1")
        val sOtherEmpty = session("s2", day = 1, start = 5, end = 6, weeks = listOf(1, 3), courseId = "c2")
        val sOtherConflict = session("s3", day = 1, start = 2, end = 3, weeks = listOf(1, 3), courseId = "c3")

        val week2Monday = LocalDate.of(2026, 9, 21) // week 2
        val activePlan = ScheduleLogic.planForDate(week2Monday, listOf(cActive, cOtherEmpty, cOtherConflict), listOf(sActive, sOtherEmpty, sOtherConflict), settings)
        val nonCurrent = ScheduleLogic.nonCurrentWeekSessionsForDay(
            date = week2Monday,
            courses = listOf(cActive, cOtherEmpty, cOtherConflict),
            sessions = listOf(sActive, sOtherEmpty, sOtherConflict),
            settings = settings,
            activeOccurrences = activePlan.occurrences
        )
        // s2 (periods 5-6) is shown dimly; s3 overlaps active s1 (periods 1-2) so suppressed cleanly.
        assertEquals(listOf("单周实验"), nonCurrent.map { it.course.name })

        // Holiday SKIP hides non-current sessions too.
        val skipOverride = listOf(DayOverrideEntity(date = week2Monday.toString(), type = DayOverrideType.SKIP))
        assertTrue(
            ScheduleLogic.nonCurrentWeekSessionsForDay(
                date = week2Monday,
                courses = listOf(cActive, cOtherEmpty),
                sessions = listOf(sActive, sOtherEmpty),
                settings = settings,
                dayOverrides = skipOverride,
                activeOccurrences = emptyList()
            ).isEmpty()
        )
    }

    @Test
    fun nextWidgetRefreshAt_picksEarliestClassOrExamBoundaryOrMidnight() {
        val settings = SemesterSettings("2026-09-14", totalWeeks = 16, periods = fengxianPeriodTimes())
        val course = CourseEntity("c1", "高等数学")
        // Period 1-2 on Monday in Fengxian: 08:20 - 09:55
        val s1 = session("s1", day = 1, start = 1, end = 2, weeks = listOf(1), courseId = "c1")
        val day = LocalDate.of(2026, 9, 14)
        val exam = ExamEntity("e1", "高等数学期中", date = "2026-09-14", startTime = "14:00", endTime = "16:00")

        assertEquals(
            LocalDateTime.of(day, LocalTime.of(8, 20)),
            ScheduleLogic.nextWidgetRefreshAt(
                now = LocalDateTime.of(day, LocalTime.of(8, 0)),
                courses = listOf(course),
                sessions = listOf(s1),
                settings = settings,
                exams = listOf(exam)
            )
        )
        assertEquals(
            LocalDateTime.of(day, LocalTime.of(9, 55)),
            ScheduleLogic.nextWidgetRefreshAt(
                now = LocalDateTime.of(day, LocalTime.of(9, 15)),
                courses = listOf(course),
                sessions = listOf(s1),
                settings = settings,
                exams = listOf(exam)
            )
        )
        assertEquals(
            LocalDateTime.of(day, LocalTime.of(14, 0)),
            ScheduleLogic.nextWidgetRefreshAt(
                now = LocalDateTime.of(day, LocalTime.of(12, 0)),
                courses = listOf(course),
                sessions = listOf(s1),
                settings = settings,
                exams = listOf(exam)
            )
        )
        assertEquals(
            LocalDateTime.of(day, LocalTime.of(16, 0)),
            ScheduleLogic.nextWidgetRefreshAt(
                now = LocalDateTime.of(day, LocalTime.of(15, 0)),
                courses = listOf(course),
                sessions = listOf(s1),
                settings = settings,
                exams = listOf(exam)
            )
        )
        assertEquals(
            LocalDateTime.of(day.plusDays(1), LocalTime.MIDNIGHT),
            ScheduleLogic.nextWidgetRefreshAt(
                now = LocalDateTime.of(day, LocalTime.of(18, 0)),
                courses = listOf(course),
                sessions = listOf(s1),
                settings = settings,
                exams = listOf(exam)
            )
        )
        val holiday = listOf(DayOverrideEntity(date = day.toString(), type = DayOverrideType.SKIP))
        assertEquals(
            LocalDateTime.of(day, LocalTime.of(14, 0)),
            ScheduleLogic.nextWidgetRefreshAt(
                now = LocalDateTime.of(day, LocalTime.of(8, 0)),
                courses = listOf(course),
                sessions = listOf(s1),
                settings = settings,
                dayOverrides = holiday,
                exams = listOf(exam)
            )
        )
        assertEquals(
            LocalDateTime.of(day.plusDays(1), LocalTime.MIDNIGHT),
            ScheduleLogic.nextWidgetRefreshAt(
                now = LocalDateTime.of(day, LocalTime.of(8, 0)),
                courses = listOf(course),
                sessions = listOf(s1),
                settings = settings,
                dayOverrides = holiday,
                exams = emptyList()
            )
        )
    }

    @Test
    fun focusCampusActivity_andPreferenceOverClass() {
        val day = LocalDate.of(2026, 11, 21) // Saturday
        val actMorning = CampusActivityEntity(
            id = "a1",
            title = "志愿讲解",
            date = day.toString(),
            startTime = "09:00",
            endTime = "10:30",
            showInSchedule = true,
            schoolStatus = CampusActivityStatus.REGISTERED
        )
        val actAfternoon = CampusActivityEntity(
            id = "a2",
            title = "科技沙龙",
            date = day.toString(),
            startTime = "14:00",
            endTime = "15:30",
            showInSchedule = true,
            schoolStatus = CampusActivityStatus.REGISTERED
        )
        val hiddenAct = CampusActivityEntity(
            id = "a3",
            title = "未排期",
            date = day.toString(),
            startTime = "08:00",
            endTime = "09:00",
            showInSchedule = false
        )
        val sortedDayActs = ScheduleLogic.scheduledActivitiesForDate(day, listOf(actAfternoon, hiddenAct, actMorning))
        assertEquals(listOf("a1", "a2"), sortedDayActs.map { it.id })

        assertEquals(actMorning, ScheduleLogic.focusCampusActivity(sortedDayActs, day, LocalDateTime.of(day, LocalTime.of(9, 30))))
        assertEquals(actAfternoon, ScheduleLogic.focusCampusActivity(sortedDayActs, day, LocalDateTime.of(day, LocalTime.of(10, 30))))
        assertNull(ScheduleLogic.focusCampusActivity(sortedDayActs, day, LocalDateTime.of(day, LocalTime.of(15, 30))))

        val lateClass = ClassOccurrence(
            CourseEntity("c1", "概率论"),
            session(id = "s1", start = 5, end = 6),
            LocalTime.of(13, 0),
            LocalTime.of(14, 35)
        )
        // No class focus -> prefers activity
        assertTrue(
            ScheduleLogic.shouldPreferCampusActivityOverClass(
                classFocus = null,
                activityFocus = actMorning,
                today = day,
                now = LocalDateTime.of(day, LocalTime.of(8, 30))
            )
        )
        // Activity starts at 09:00 < class at 13:00 -> prefers activity
        assertTrue(
            ScheduleLogic.shouldPreferCampusActivityOverClass(
                classFocus = lateClass,
                activityFocus = actMorning,
                today = day,
                now = LocalDateTime.of(day, LocalTime.of(8, 30))
            )
        )
        // Class ongoing at 13:30 while afternoon activity starts at 14:00 -> keeps ongoing class
        assertFalse(
            ScheduleLogic.shouldPreferCampusActivityOverClass(
                classFocus = lateClass,
                activityFocus = actAfternoon,
                today = day,
                now = LocalDateTime.of(day, LocalTime.of(13, 30))
            )
        )
        // Afternoon activity starts at 14:00 > class start 13:00 (when before 13:00) -> keeps earlier class
        assertFalse(
            ScheduleLogic.shouldPreferCampusActivityOverClass(
                classFocus = lateClass,
                activityFocus = actAfternoon,
                today = day,
                now = LocalDateTime.of(day, LocalTime.of(12, 30))
            )
        )
    }
}
