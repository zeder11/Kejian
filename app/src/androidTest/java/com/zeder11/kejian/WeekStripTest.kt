package com.zeder11.kejian

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.zeder11.kejian.data.*
import com.zeder11.kejian.ui.UiState
import com.zeder11.kejian.ui.WeekScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WeekStripTest {
    @get:Rule val rule = createComposeRule()

    @Test fun alternatingWeeksKeepGridAndScrolledPeriodAligned() = verifyStrip(true)
    @Test fun emptyWeeksReserveTheSameSpaceWithoutOnlineCourses() = verifyStrip(false)

    private fun verifyStrip(online: Boolean) {
        val current = mutableIntStateOf(10)
        val exam = ExamEntity(id = "same", title = "模拟考试", date = "2026-11-16", startTime = "09:00", endTime = "10:00")
        val activity = CampusActivityEntity(id = "same", title = "模拟活动", date = "2026-11-30", startTime = "10:00", endTime = "11:00")
        val course = CourseEntity(id = "same", name = "模拟网课", kind = CourseKind.ONLINE)
        val state = UiState(
            loading = false, settings = SemesterSettings("2026-09-14"),
            courses = if (online) listOf(course) else listOf(CourseEntity(name = "线下课")),
            exams = listOf(exam), campusActivities = listOf(activity)
        )
        val edits = mutableListOf<String>()
        rule.setContent {
            WeekScreen(
                state.copy(selectedWeek = current.intValue), onWeek = { current.intValue = it },
                onCourseOccurrence = { _, _, _ -> }, onEmptySlot = { _, _ -> },
                onManageOverrides = {}, onEditExam = { edits.add(it!!.title) },
                onOpenPortal = {}, onEditCourse = { edits.add(it!!.name) },
                onAddOnlineCourse = {}, onEditActivity = { edits.add(it.title) }
            )
        }
        val strip = rule.onNodeWithTag("week_info_strip")
        val grid = rule.onNodeWithTag("active_week_scroll")
        fun verticalOffset(): Float {
            val range = grid.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            return rule.runOnIdle { range.value() }
        }
        grid.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 280f) }
        rule.waitForIdle()
        val offset = verticalOffset()
        val bounds = grid.fetchSemanticsNode().boundsInRoot
        val header = strip.fetchSemanticsNode().boundsInRoot
        for (week in 10..14) {
            if (week > 10) rule.onNodeWithTag("active_week_pager").performTouchInput { swipeLeft() }
            rule.waitForIdle()
            rule.onNodeWithText("第 $week 周").assertExists()
            assertEquals(header, strip.fetchSemanticsNode().boundsInRoot)
            assertEquals(bounds, grid.fetchSemanticsNode().boundsInRoot)
            assertEquals(offset, verticalOffset(), 1f)
            when (week) {
                10 -> rule.onNodeWithText(exam.title, substring = true).performClick()
                12 -> rule.onNodeWithText(activity.title, substring = true).performClick()
                else -> if (!online) rule.onNodeWithText("本周暂无考试或活动").assertExists()
            }
            if (online && week == 10) {
                strip.performScrollToIndex(1)
                rule.onNodeWithText(course.name, substring = true).performClick()
            }
        }
        rule.runOnIdle {
            assertEquals(if (online) listOf(exam.title, course.name, activity.title)
                         else listOf(exam.title, activity.title), edits)
        }
    }

    @Test fun delayedFirstSwipeResultDoesNotPullBackNextDrag() {
        val week = mutableIntStateOf(10)
        val request = mutableIntStateOf(0)
        val settled = mutableListOf<Int>()
        val state = UiState(loading = false, courses = listOf(CourseEntity(name = "测试课")))
        rule.setContent {
            WeekScreen(
                state.copy(selectedWeek = week.intValue, weekJumpToken = request.intValue.toLong()),
                onWeek = { error("Swipe must not request a jump") },
                onWeekSettled = { value, _ -> settled.add(value) },
                onCourseOccurrence = { _, _, _ -> }, onEmptySlot = { _, _ -> },
                onManageOverrides = {}, onEditExam = {}, onOpenPortal = {},
                onEditCourse = {}, onAddOnlineCourse = {}
            )
        }
        val pager = rule.onNodeWithTag("active_week_pager")
        pager.performTouchInput { swipeLeft() }
        rule.runOnIdle { assertEquals(listOf(11), settled) }
        // Deliver the previous swipe's state one frame after releasing the second drag.
        pager.performTouchInput {
            down(percentOffset(0.95f, 0.5f))
            moveTo(percentOffset(0.70f, 0.5f), 40)
            moveTo(percentOffset(0.25f, 0.5f), 50)
        }
        rule.onNodeWithText("第 12 周").assertExists()
        rule.mainClock.autoAdvance = false
        pager.performTouchInput { up() }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { week.intValue = 11 }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithText("第 12 周").assertExists()
        rule.runOnIdle { assertEquals(listOf(11, 12), settled) }
        pager.performTouchInput { swipeRight() }
        rule.runOnIdle { assertEquals(listOf(11, 12, 11), settled) }
        // An explicit selection still takes priority, even after a delayed swipe result.
        rule.runOnIdle {
            week.intValue = 7
            request.intValue++
        }
        rule.waitForIdle()
        rule.onNodeWithText("第 7 周").assertExists()
        rule.runOnIdle { assertEquals(listOf(11, 12, 11), settled) }
    }

}
