package com.zeder11.kejian.widget

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.fengxianPeriodTimes
import com.zeder11.kejian.logic.DaySchedulePlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class WeekGridWidgetRendererTest {
    @Test
    fun computeBitmapSize_alwaysStaysWithinBinderIpcByteBudget() {
        val sizes = listOf(
            180 to 160,
            260 to 260,
            320 to 340,
            420 to 520,
            600 to 640
        )
        for ((wDp, hDp) in sizes) {
            val (wPx, hPx) = WeekGridWidgetRenderer.computeBitmapSize(wDp, hDp)
            assertTrue("Expected min pixel size for $wDp x $hDp", wPx >= 280 && hPx >= 240)
            val byteCount = wPx.toLong() * hPx.toLong() * 4L
            assertTrue("Expected Binder-safe buffer <= 780KB, got $byteCount", byteCount <= 780_000L)
        }
    }

    @Test
    fun computeGridLayoutMetrics_expandsWeekendAndVisiblePeriodsForCampusActivities() {
        val monday = LocalDate.of(2026, 11, 16)
        val wednesday = monday.plusDays(2) // weekday -> would not expand weekend without weekend items
        val saturday = monday.plusDays(5)
        val settings = SemesterSettings(firstWeekMonday = "2026-09-14", totalWeeks = 20, periods = fengxianPeriodTimes())
        val plansByDay = (1..7).associateWith { day ->
            DaySchedulePlan(
                date = monday.plusDays((day - 1).toLong()),
                dayOverride = null,
                effectiveWeek = 10,
                effectiveWeekday = day,
                occurrences = emptyList()
            )
        }

        // Empty week on Wednesday -> 5 days, default 8 periods
        val baseline = WeekGridWidgetRenderer.computeGridLayoutMetrics(
            today = wednesday,
            plansByDay = plansByDay,
            placedByDay = emptyMap(),
            examsByDate = emptyMap(),
            activitiesByDate = emptyMap(),
            settings = settings
        )
        assertFalse(baseline.includeWeekend)
        assertEquals((1..5).toList(), baseline.days)
        assertEquals(8, baseline.visiblePeriods)

        // Cancelled / hidden weekend activity must NOT expand weekend columns
        val cancelledSat = CampusActivityEntity(
            id = "c-1",
            title = "已取消活动",
            date = saturday.toString(),
            startTime = "19:00",
            endTime = "20:30",
            showInSchedule = false,
            schoolStatus = CampusActivityStatus.CANCELLED
        )
        val ignoredWeekend = WeekGridWidgetRenderer.computeGridLayoutMetrics(
            today = wednesday,
            plansByDay = plansByDay,
            placedByDay = emptyMap(),
            examsByDate = emptyMap(),
            activitiesByDate = mapOf(saturday.toString() to listOf(cancelledSat)),
            settings = settings
        )
        assertFalse(ignoredWeekend.includeWeekend)
        assertEquals(8, ignoredWeekend.visiblePeriods)

        // Active evening Saturday campus activity -> expands to 7 days and covers evening periods (>= 10)
        val activeSatEvening = CampusActivityEntity(
            id = "a-sat",
            title = "周末晚间讲座",
            date = saturday.toString(),
            startTime = "18:30",
            endTime = "20:00",
            showInSchedule = true,
            schoolStatus = CampusActivityStatus.REGISTERED
        )
        val expanded = WeekGridWidgetRenderer.computeGridLayoutMetrics(
            today = wednesday,
            plansByDay = plansByDay,
            placedByDay = emptyMap(),
            examsByDate = emptyMap(),
            activitiesByDate = mapOf(saturday.toString() to listOf(activeSatEvening)),
            settings = settings
        )
        assertTrue(expanded.includeWeekend)
        assertEquals((1..7).toList(), expanded.days)
        assertTrue(expanded.visiblePeriods >= 10)
    }

    @Test
    fun activityVerticalSpan_mapsTimesWithMinimumReadableHeight() {
        val periods = fengxianPeriodTimes()
        val span = WeekGridWidgetRenderer.activityVerticalSpan(
            startTime = LocalTime.of(8, 20),
            endTime = LocalTime.of(9, 55),
            periods = periods,
            visiblePeriods = 8
        )
        assertNotNull(span)
        assertEquals(0f, span!!.first, 0.01f)
        assertEquals(2f, span.second, 0.01f)

        val shortSpan = WeekGridWidgetRenderer.activityVerticalSpan(
            startTime = LocalTime.of(14, 0),
            endTime = LocalTime.of(14, 15),
            periods = periods,
            visiblePeriods = 8
        )
        assertNotNull(shortSpan)
        assertTrue(shortSpan!!.second - shortSpan.first >= 0.84f)

        assertNull(
            WeekGridWidgetRenderer.activityVerticalSpan(
                startTime = LocalTime.of(15, 0),
                endTime = LocalTime.of(15, 0),
                periods = periods,
                visiblePeriods = 8
            )
        )
    }
}
