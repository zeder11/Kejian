package com.zeder11.kejian.ui

import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.logic.DayOverrideChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DayOverrideEditTest {
    private val settings = SemesterSettings("2026-09-14")
    private val first = DayOverrideEntity("2026-09-14", DayOverrideType.SKIP, note = "原安排")
    private val second = DayOverrideEntity("2026-09-15", DayOverrideType.MAKEUP, 1, 5)
    private val holiday = DayOverrideInput(startDateText = "2026/9/14", type = DayOverrideType.SKIP)

    @Test fun rangeIsInclusiveAndNeverWrapsOrTruncates() {
        assertEquals(1, holiday.rowsFor(settings, null).size)
        val full = holiday.copy(endDateText = "２０２６１０１４").rowsFor(settings, null)
        assertEquals(31, full.size)
        assertEquals("2026-10-14", full.last().date)
        for (end in listOf("20260913", "20261015", "2026-02-29", "+999999999-12-31")) {
            assertTrue(runCatching { holiday.copy(endDateText = end).rowsFor(settings, null) }.isFailure)
        }
    }

    @Test fun changingDateProtectsTheOldDayAndTheDestinationButIgnoresUnrelatedChanges() {
        val change = DayOverrideChange(listOf(first.copy(date = second.date)), first, settings, listOf(first, second))
        assertEquals(first.date, change.movedFrom)
        assertEquals(listOf(second.date), change.replacements.map { it.date })
        change.checkCurrent(settings, listOf(second, first, first.copy(date = "2026-09-22")))
        for (rows in listOf(listOf(second), listOf(first), listOf(first, second.copy(note = "刚被修改")))) {
            assertTrue(runCatching { change.checkCurrent(settings, rows) }.isFailure)
        }
        assertTrue(runCatching { change.checkCurrent(settings.copy(totalWeeks = 16), listOf(first, second)) }.isFailure)
    }

    @Test fun reimportOnlyWarnsAboutDifferencesAndUnexpectedNewRowsBlockSaving() {
        val rows = holiday.copy(endDateText = "20260916", note = first.note).rowsFor(settings, null)
        val change = DayOverrideChange(rows, null, settings, listOf(first, second))
        assertEquals(listOf(second.date), change.replacements.map { it.date })
        assertEquals(null, change.movedFrom)
        assertTrue(runCatching { change.checkCurrent(settings, listOf(first, second, rows.last())) }.isFailure)
    }

    @Test fun mappingRequiresAValidDateOrAnExplicitManualWeekAndPreservesLegacyNotes() {
        val makeup = holiday.copy(type = DayOverrideType.MAKEUP, targetWeek = 2, targetWeekday = 2)
        assertEquals("2026-09-22", makeup.copy(targetDateText = "20260922").rowsFor(settings, null).single().targetDate)
        for (date in listOf("20260923", "2026-09-13", "2027/9/22", "12345")) {
            assertTrue(runCatching { makeup.copy(targetDateText = date).rowsFor(settings, null) }.isFailure)
        }
        assertEquals("", makeup.rowsFor(settings, null).single().targetDate)
        val legacy = first.copy(type = DayOverrideType.MAKEUP, targetWeek = 2, targetWeekday = 2, targetDate = "2026-09-13")
        val updated = makeup.copy(editingOriginalDate = first.date, targetDateText = legacy.targetDate, note = "新备注")
        assertEquals(legacy.copy(note = "新备注"), updated.rowsFor(settings, legacy).single())
    }

    @Test fun repeatingTheTargetDayOrWeekDoesNotForgetTheSelectedDate() {
        val date = java.time.LocalDate.parse("2026-09-15")
        val draft = OverrideDraft(date, second, settings)
        draft.changeTargetDate("20261214")
        assertEquals("14", draft.targetWeek)
        draft.chooseTargetDay(1)
        assertEquals("2026-12-14", draft.currentInput().targetDateText)
        draft.targetWeek = ""
        draft.targetWeek = "1"
        assertEquals("", draft.currentInput().targetDateText)
        draft.targetWeek = "14"
        assertEquals("2026-12-14", draft.currentInput().targetDateText)
        draft.chooseTargetDay(2)
        assertEquals("", draft.currentInput().targetDateText)
        val existing = OverrideDraft(date, second.copy(targetDate = "2026-09-18"), settings)
        existing.chooseTargetDay(5)
        assertEquals(existing.progress.original, existing.currentInput())
    }
}
