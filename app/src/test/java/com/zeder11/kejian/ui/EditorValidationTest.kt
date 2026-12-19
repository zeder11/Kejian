package com.zeder11.kejian.ui

import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.logic.DaySchedulePlan
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorValidationTest {
    private val session = SessionInput("s", 3, 1, 2, WeekType.ALL, "1-16")
    private val course = CourseInput("c", "合成课程", "", "", 0, "", listOf(session))

    @Test
    fun cleanAndRestoredDraftsExitWithoutConfirmation() = runTest {
        var draft = course
        var exits = 0
        val editor = EditorActions(this, { exits++ }, { draft })
        editor.submit(valid = false) { error("invalid save") }
        assertTrue(editor.attempted)
        assertFalse(editor.saving)
        editor.requestDismiss()
        assertEquals(1, exits)
        assertFalse(editor.confirmDiscard)

        val restored = EditorActions(this, { exits++ }, { draft })
        draft = course.copy(sessions = listOf(session.copy(weekday = 4)))
        restored.requestDismiss()
        assertTrue(restored.confirmDiscard)
        assertEquals(1, exits)
        restored.keepEditing()
        draft = course
        restored.requestDismiss()
        assertFalse(restored.confirmDiscard)
        assertEquals(2, exits)
    }

    @Test
    fun discardAndFinishRunOnlyOnce() = runTest {
        var draft = ""
        var exits = 0
        val editor = EditorActions(this, { exits++ }, { draft })
        draft = "合成修改"
        editor.requestDismiss()
        editor.submit(true) { error("save during confirmation") }
        editor.discard()
        editor.discard()
        editor.finish { exits++ }
        assertEquals(1, exits)
    }

    @Test
    fun consecutiveClicksAreLockedBeforeDispatchAndFailureAllowsRetry() = runTest {
        var draft = "合成编辑"
        var saves = 0
        var exits = 0
        val editor = EditorActions(this, { exits++ }, { draft })
        val gate = CompletableDeferred<Unit>()
        repeat(2) {
            editor.submit(true) {
                saves++
                gate.await()
                Result.failure(IllegalArgumentException("合成冲突"))
            }
        }
        assertTrue(editor.saving)
        yield()
        editor.requestDismiss()
        editor.finish { exits++ }
        assertEquals(0, exits)
        assertEquals(1, saves)
        gate.complete(Unit)
        yield()
        assertFalse(editor.saving)
        assertEquals("合成冲突", editor.failure)
        draft = "重新编辑"
        assertNull(editor.failure)
        editor.submit(true) { saves++; Result.success(Unit) }
        yield()
        editor.submit(true) { saves++; Result.success(Unit) }
        yield()
        assertEquals(2, saves)
    }

    @Test
    fun exceptionUnlocksFormAndKeepsInputForRetry() = runTest {
        val editor = EditorActions(this, {}, { "合成内容" })
        editor.submit(true) { throw IllegalStateException("storage detail") }
        yield()
        assertFalse(editor.saving)
        assertEquals("保存失败，修改已保留，请重试", editor.failure)
    }

    @Test
    fun courseValidatesEachSessionAndValidWeekParity() {
        assertNull(course.editorError(12, 16))
        fun issue(item: SessionInput) = course.copy(sessions = listOf(session, item)).editorError(12, 16)
        assertEquals(EditorField.START_PERIOD, issue(session.copy(startPeriod = 0))?.field)
        assertEquals(1, issue(session.copy(endPeriod = 13))?.session)
        assertEquals(EditorField.END_PERIOD, issue(session.copy(startPeriod = 3))?.field)
        assertEquals(EditorField.WEEKS, issue(session.copy(weekText = ""))?.field)
        assertEquals(EditorField.WEEKS, issue(session.copy(weekText = "2,4", weekType = WeekType.ODD))?.field)
        assertNull(issue(session.copy(weekText = "2,4", weekType = WeekType.EVEN)))
        assertNull(issue(session.copy(startPeriod = 12, endPeriod = 12)))
        val online = course.copy(kind = CourseKind.ONLINE, sessions = emptyList())
        assertNull(online.editorError(12, 16))
        assertEquals(EditorField.START_WEEK, online.copy(startWeek = -1).editorError(12, 16)?.field)
        assertEquals(EditorField.END_WEEK, online.copy(endWeek = 17).editorError(12, 16)?.field)
        assertEquals(EditorField.DATE, online.copy(deadlineDate = "2027-02-29").editorError(12, 16)?.field)
    }

    @Test
    fun sundayMakeupPrefillsTheActualTeachingWeekdayAndAvoidsItsNextPeriod() {
        val date = LocalDate.of(2026, 12, 20)
        val makeup = DayOverrideEntity(date.toString(), DayOverrideType.MAKEUP, targetWeek = 4, targetWeekday = 2)
        val plan = DaySchedulePlan(date, makeup, 4, 2, emptyList())
        val next = SessionEntity(courseId = "scheduled", weekday = 2, startPeriod = 2, endPeriod = 2, weeks = listOf(4))
        val slot = requireNotNull(plan.emptySlot(1, listOf(next), 11, 20))
        assertEquals(2, slot.weekday)
        assertEquals(1, slot.endPeriod)
        assertEquals("1-20", slot.weekText)
        assertEquals(WeekType.ALL, slot.weekType)
        assertTrue(plan.makeupHint()!!.contains("12/20 补第 4 周周二"))
        assertEquals(2, plan.emptySlot(1, listOf(next.copy(weeks = listOf(5))), 11, 20)?.endPeriod)
    }

    @Test
    fun regularAndSkippedDaysRespectTermAndLastPeriodBoundaries() {
        val date = LocalDate.of(2026, 12, 20)
        val plan = DaySchedulePlan(date, null, 9, 7, emptyList())
        assertNull(plan.makeupHint())
        val last = requireNotNull(plan.emptySlot(11, emptyList(), 11, 20))
        assertEquals(7, last.weekday)
        assertEquals(11, last.endPeriod)
        assertNull(plan.emptySlot(12, emptyList(), 11, 20))
        assertNull(plan.copy(effectiveWeek = null).emptySlot(1, emptyList(), 11, 20))
        val skip = DayOverrideEntity(date.toString(), DayOverrideType.SKIP)
        assertNull(plan.copy(dayOverride = skip).emptySlot(1, emptyList(), 11, 20))
    }

    @Test
    fun existingSessionIdentityControlsDestructiveWarningAndPrefillUsesSemester() {
        val old = CourseEntity(id = "c", name = "示例")
        assertNull(course.replacementWarning(old, setOf("s")))
        assertNull(course.replacementWarning(null, emptySet()))
        assertNotNull(course.replacementWarning(old, setOf("s", "t")))
        assertNotNull(course.copy(kind = CourseKind.ONLINE, sessions = emptyList()).replacementWarning(old, setOf("s")))
        assertNotNull(course.replacementWarning(old.copy(kind = CourseKind.ONLINE), emptySet()))
        assertEquals("初始预填 · 周三第 1–2 节 · 1–20 周", session.copy(weekText = "").prefillCaption(20))
        assertEquals("初始预填 · 周三第 1 节 · 1–16 周 · 单周", session.copy(endPeriod = 1, weekType = WeekType.ODD).prefillCaption(20))
    }

    @Test
    fun optionalActivityRequiresAllOrNoneAndRejectsBadTimes() {
        assertNull(scheduleEditorError(" ", "", "", optional = true))
        assertEquals(EditorField.DATE, scheduleEditorError("", "", "", optional = false)?.field)
        assertEquals(EditorField.START, scheduleEditorError("2028-02-29", "", "12:00", true)?.field)
        assertEquals(EditorField.END, scheduleEditorError("2028-02-29", "11:00", "", true)?.field)
        assertEquals(EditorField.DATE, scheduleEditorError("2027-02-29", "11:00", "12:00", false)?.field)
        assertEquals(EditorField.START, scheduleEditorError("2028-02-29", "109:00", "11:00", false)?.field)
        assertEquals(EditorField.END, scheduleEditorError("2028-02-29", "09:00", "11:000", false)?.field)
        assertEquals(EditorField.END, scheduleEditorError("2028-02-29", "10:00", "10:00", false)?.field)
        assertNull(scheduleEditorError("2028-02-29", "00:00", "23:59", false))
    }

    @Test
    fun decimalAndGradeFieldsKeepZeroDistinctFromMissing() {
        val grade = GradeInput(name = "示例", creditText = "3", scoreText = "良")
        assertNull(grade.editorError())
        assertNull(grade.copy(creditText = "30", customPointText = "0").editorError())
        assertNull(grade.copy(scoreText = "通过", customPointText = "6").editorError())
        listOf("", "0", "-1", "30.1", "NaN", "Infinity").forEach {
            assertEquals(EditorField.CREDITS, grade.copy(creditText = it).editorError()?.field)
        }
        assertEquals(EditorField.SCORE, grade.copy(scoreText = "  ").editorError()?.field)
        assertEquals(EditorField.POINT, grade.copy(customPointText = "6.1").editorError()?.field)
        assertEquals(EditorField.POINT, grade.copy(customPointText = "NaN").editorError()?.field)
        assertNotNull(secondClassCreditsError("", false))
        assertNull(secondClassCreditsError("", true))
        assertNull(secondClassCreditsError("0", false))
        assertNull(secondClassCreditsError("0.15", false))
        assertNotNull(secondClassCreditsError("-0.1", true))
        assertNotNull(secondClassCreditsError("1000.01", true))
        assertEquals("09:05", normalizeEditorNumber("０９：０５"))
        assertEquals("3.25", normalizeEditorNumber("３．２５"))
        assertEquals("-1", normalizeEditorNumber("－１"))
        assertEquals("1x2", normalizeEditorNumber("1x2"))
    }

    @Test
    fun editableDatesAndTimesAcceptShorthandWithoutChangingThePersistedFormat() {
        for (day in listOf("2028-02-29", "２０２８０２２９", " 2028-2-29 ", "2028/2/29", "2028年2月29日")) {
            assertEquals("2028-02-29", editorDate(day))
            assertNull(scheduleEditorError(day, "９０５", "10:30", optional = false))
        }
        for (time in listOf("905", "0905", "9:05", "０９：０５")) assertEquals("09:05", editorTime(time))
        assertEquals("00:00", editorTime("000"))
        assertEquals("09:00:30", editorTime("09:00:30"))
        for (date in listOf("20270229", "2028-02/29", "2028-13-01", "202802290", "2028/2/30")) {
            assertEquals(EditorField.DATE, scheduleEditorError(date, "905", "1030", false)?.field)
        }
        for (time in listOf("9:5", "99:00", "24:00", "9060", "109:00", "11:000", "09400")) {
            assertEquals(EditorField.START, scheduleEditorError("20280229", time, "22:00", false)?.field)
        }
        assertEquals(EditorField.END, scheduleEditorError("20280229", "1000", "950", false)?.field)
    }

    @Test fun examRangeMustSurviveMinuteStorageBeforeItCanBeSaved() {
        fun error(end: String) = scheduleEditorError("2026-12-21", "09:00:01", end, optional = false)
        assertEquals(EditorField.END, error("09:00:45")?.field)
        assertNull(error("09:01:00"))
        assertNull(scheduleEditorError("2026-12-21", "９００", "９０１", optional = false))
    }

    @Test fun acceptedExamTimeCanRoundTripInTheExistingBackupFormat() {
        val exam = com.zeder11.kejian.data.ExamEntity(
            title = "合成考试", date = "2026-12-21",
            startTime = examMinute("09:00:45").toString(), endTime = examMinute("09:01:01").toString()
        )
        assertEquals("09:00", exam.startTime)
        assertEquals("09:01", exam.endTime)
        val data = com.zeder11.kejian.data.BackupData(
            exportedAt = "2026-12-19T16:00:00Z", settings = com.zeder11.kejian.data.SemesterSettings("2026-09-14"),
            courses = emptyList(), sessions = emptyList(), exams = listOf(exam)
        )
        val codec = com.zeder11.kejian.data.BackupCodec
        assertEquals(listOf(exam), codec.decodeAndValidate(codec.encode(data)).exams)
    }
}
