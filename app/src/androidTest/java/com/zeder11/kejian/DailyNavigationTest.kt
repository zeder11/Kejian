package com.zeder11.kejian

import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.ui.paymentHostWindow
import com.zeder11.kejian.ui.paymentWindowFor
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.logic.ScheduleLogic
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class DailyNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val vertical = SemanticsMatcher("vertical") {
        it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
    }

    @Test
    fun paymentProtectionSurvivesNativeToWebHandoffAndRestoresOriginalWindow() {
        await("付款码")
        rule.runOnUiThread {
            val window = requireNotNull(rule.activity.paymentHostWindow())
            fun protected() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
            val original = protected() to window.attributes.screenBrightness
            val native = paymentWindowFor(window)
            val web = paymentWindowFor(window)
            try {
                native.protect()
                web.entering(SitPortalUrls.ECARD_QRCODE)
                native.restore()
                assertEquals(true to 0.92f, protected() to window.attributes.screenBrightness)
                web.entering(SitPortalUrls.ECARD_BILLS)
                assertEquals(true, protected())
                web.visible(SitPortalUrls.ECARD_BILLS)
                assertEquals(original, protected() to window.attributes.screenBrightness)
                web.entering(SitPortalUrls.ECARD_QRCODE)
                assertEquals(true, protected())
            } finally {
                native.restore()
                web.restore()
            }
            assertEquals(original, protected() to window.attributes.screenBrightness)
        }
    }

    private fun await(text: String) {
        rule.waitUntil(8_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun weekVerticalPositionSurvivesTabSwitchAndResetsOnExplicitReturn() {
        fun scrollOffset(): Float {
            val range = rule.onNodeWithTag("active_week_scroll")
                .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            return rule.runOnIdle { range.value() }
        }
        await("付款码")
        rule.onNodeWithText("课表").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("active_week_scroll").performSemanticsAction(SemanticsActions.ScrollBy) {
            it(0f, 4000f)
        }
        rule.waitForIdle()
        val offset = scrollOffset()
        org.junit.Assert.assertTrue(offset > 0f)
        rule.onNodeWithText("今日").performClick()
        await("付款码")
        rule.onNodeWithText("课表").performClick()
        rule.waitForIdle()
        assertEquals(offset, scrollOffset(), 1f)
        rule.onNodeWithText("课表").performClick()
        rule.waitForIdle()
        assertEquals(0f, scrollOffset(), 1f)
    }

    @Test
    fun explicitTodayWeekActionBeatsRestoredPagerButTabSwitchKeepsIt() {
        await("付款码")
        val repo = (rule.activity.application as KeJianApplication).repository
        val settings = runBlocking { repo.currentSettings() }
        val current = ScheduleLogic.teachingWeek(LocalDate.now(), LocalDate.parse(settings.firstWeekMonday))
            .coerceIn(1, settings.totalWeeks)
        val next = if (current == settings.totalWeeks) current - 1 else current + 1
        val course = CourseEntity(name = "合成周次课程")
        val session = SessionEntity(courseId = course.id, weekday = 3, startPeriod = 1, endPeriod = 2, weeks = listOf(current))
        try {
            runBlocking { repo.saveCourse(course, listOf(session)) }
            rule.onNodeWithText("课表").performClick()
            await("第 $current 周")
            rule.onNodeWithTag("active_week_pager").performTouchInput {
                if (next > current) swipeLeft() else swipeRight()
            }
            await("第 $next 周")
            rule.waitForIdle()
            rule.onNodeWithText("今日").performClick()
            await("付款码")
            rule.onNodeWithText("课表").performClick()
            await("第 $next 周")
            rule.onNodeWithText("今日").performClick()
            await("付款码")
            val action = hasText("看本周") or hasText("查看本周课表")
            rule.onAllNodes(vertical).onFirst().performScrollToNode(action)
            rule.onAllNodes(action).onFirst().performScrollTo().performClick()
            rule.waitForIdle()
            await("第 $current 周")
            rule.onNodeWithText("第 $next 周").assertDoesNotExist()
            rule.onNodeWithTag("active_week_pager").performTouchInput {
                if (next > current) swipeLeft() else swipeRight()
            }
            await("第 $next 周")
            rule.waitForIdle()
            val back = hasText("回本周", substring = true) or
                hasText("回第一周", substring = true) or hasText("回最后一周", substring = true)
            rule.onAllNodes(back).onFirst().performClick()
            await("第 $current 周")
        } finally {
            runBlocking { repo.deleteCourse(course.id) }
        }
    }

    @Test
    fun activeTabReturnsToTopButOrdinarySwitchKeepsMyScroll() {
        await("付款码")
        rule.onNodeWithText("我的").performClick()
        await("我的课间")
        rule.onAllNodes(vertical).onFirst().performScrollToNode(hasText("数据与备份"))
        rule.onNodeWithText("数据与备份").assertIsDisplayed()
        rule.onNodeWithText("今日").performClick()
        await("付款码")
        rule.onNodeWithText("我的").performClick()
        await("数据与备份")
        rule.onNodeWithText("数据与备份").assertIsDisplayed()
        rule.onNodeWithText("我的").performClick()
        await("我的课间")
        rule.onNodeWithText("我的课间").assertIsDisplayed()
    }

    @Test
    fun allExamsJumpsToExpandedManagementAndBackToToday() {
        await("付款码")
        val repo = (rule.activity.application as KeJianApplication).repository
        val exam = ExamEntity(title = "合成倒计时考试", date = LocalDate.now().plusDays(2).toString(),
            startTime = "10:00", endTime = "11:30")
        try {
            runBlocking { repo.saveExam(exam) }
            rule.waitUntil(8_000) {
                rule.onAllNodesWithText("查看全部考试", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("查看全部考试", substring = true).performScrollTo().performClick()
            await("考试倒计时")
            rule.onNodeWithText(exam.title).assertIsDisplayed()
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.waitUntil(8_000) {
                rule.onAllNodesWithText("查看全部考试", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("查看全部考试", substring = true).assertIsDisplayed()
        } finally {
            runBlocking { repo.deleteExam(exam.id) }
        }
    }

    @Test
    fun campusSwitchesRepeatedlyAndTappingScoreOnlyEdits() {
        await("付款码")
        val repo = (rule.activity.application as KeJianApplication).repository
        val grade = GradeEntity(name = "合成分数测试", credit = 2.0, scoreText = "89", gradePoint = 3.9)
        try {
            runBlocking { repo.saveGrade(grade) }
            rule.onNodeWithText("校园").performClick()
            repeat(3) {
                rule.onNodeWithText("成绩").performClick()
                await("总加权平均绩点 (GPA)")
                rule.onNodeWithText("第二课堂").performClick()
                await("2024级方案")
            }
            rule.onNodeWithText("成绩").performClick()
            rule.onAllNodes(vertical).onFirst().performScrollToNode(hasText(grade.name))
            rule.onNodeWithText("89 · ", substring = true, useUnmergedTree = true).performScrollTo().performClick()
            await("保存成绩")
            rule.onNodeWithContentDescription("关闭").performClick()
            rule.onNodeWithText("计入 GPA").assertIsOn().performClick()
            rule.waitUntil(8_000) {
                rule.onAllNodes(hasText("计入 GPA") and isOff()).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(grade.name, rule.onNodeWithText(grade.name, useUnmergedTree = true)
                .fetchSemanticsNode().config[SemanticsProperties.Text].first().text)
        } finally {
            runBlocking { repo.deleteGrade(grade.id) }
        }
    }
}
