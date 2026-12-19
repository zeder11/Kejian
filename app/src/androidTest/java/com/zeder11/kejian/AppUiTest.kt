package com.zeder11.kejian

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.SampleData
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.sit.EcardPaymentCodeClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class AppUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun longCourseTitleUsesTheMiddleOfItsWeekCell() {
        val app = rule.activity.application as KeJianApplication
        val course = CourseEntity(id = "centred-course-fixture", name = "化工单元操作与工程项目设计实验", location = "二教 G406")
        val session = SessionEntity(courseId = course.id, weekday = 6, startPeriod = 1, endPeriod = 4, weeks = (1..30).toList())
        try {
            runBlocking { app.repository.saveCourse(course, listOf(session)) }
            rule.onNodeWithText("课表").performClick()
            waitForText(course.name)
            val card = rule.onNode(hasClickAction() and hasText(course.name)).fetchSemanticsNode().boundsInRoot
            val title = rule.onAllNodesWithText(course.name, useUnmergedTree = true).fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .single { it.center.x in card.left..card.right && it.center.y in card.top..card.bottom }
            check(title.center.y > card.top + card.height * 0.27f) { "标题仍挤在课程块顶端" }
            check(title.center.y < card.top + card.height * 0.70f) { "标题超出课程块中部" }
            val registry = InstrumentationRegistry.getInstrumentation()
            if (InstrumentationRegistry.getArguments().getString("captureWeekLayout") == "true") {
                registry.uiAutomation.takeScreenshot()?.let { screenshot ->
                    File(app.cacheDir, "week-layout-check.png").outputStream().use {
                        screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    screenshot.recycle()
                }
            }
        } finally {
            runBlocking { app.repository.deleteCourse(course.id) }
        }
    }

    private val verticalScrollable = SemanticsMatcher("verticalScroll") {
        it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
    }

    private val dialogVerticalList = verticalScrollable and hasAnyAncestor(isDialog())

    private fun waitForText(text: String) {
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTextGone(text: String) {
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun scrollMainListTo(text: String) {
        rule.onAllNodes(verticalScrollable).onFirst().performScrollToNode(hasText(text))
    }

    private fun scrollDialogListTo(text: String) {
        rule.onNode(dialogVerticalList).performScrollToNode(hasText(text))
    }

    private fun expandMyCard(title: String) {
        scrollMainListTo(title)
        rule.waitForIdle()
        if (rule.onAllNodesWithContentDescription("收起$title").fetchSemanticsNodes().isNotEmpty()) {
            return
        }
        val expandNodes = rule.onAllNodesWithContentDescription("展开$title")
        if (expandNodes.fetchSemanticsNodes().isNotEmpty()) {
            rule.onAllNodes(verticalScrollable).onFirst().performScrollToNode(hasContentDescription("展开$title"))
            rule.waitForIdle()
            expandNodes.onFirst().performClick()
            rule.waitForIdle()
        }
        if (rule.onAllNodesWithContentDescription("收起$title").fetchSemanticsNodes().isEmpty()) {
            scrollMainListTo(title)
            rule.waitForIdle()
            rule.onAllNodesWithText(title).onFirst().performClick()
            rule.waitForIdle()
        }
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithContentDescription("收起$title").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
    }

    @Test
    fun tabsWeekControlsAndCourseEditorBoundariesWork() {
        // 1. Wait until initial TodayScreen finishes loading (not just NavigationBar "今日") and check Tomorrow preview
        waitForText("付款码")
        rule.onNodeWithText("校园生活 · 点击进入").assertDoesNotExist()
        rule.onNodeWithText("付款码").assertExists()
        rule.onAllNodes(verticalScrollable).onFirst().performScrollToNode(hasText("TOMORROW", substring = true))
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("TOMORROW", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("我的").performClick()
        waitForText("我的课间")
        rule.onNodeWithText("大学物理").assertDoesNotExist()
        expandMyCard("上课与考试提醒")
        waitForText("启用课前本地通知")
        waitForText("启用考试提醒")
        waitForText("30 分钟")
        rule.onNodeWithText("发送测试提醒").assertDoesNotExist()
        rule.onNodeWithText("测试考试提醒").assertDoesNotExist()
        rule.onNodeWithText("测试实况胶囊 / 超级岛通知").assertDoesNotExist()
        rule.onNodeWithText("实验性：旧版小米 miui.focus.param 注入").assertDoesNotExist()
        expandMyCard("数据与备份")
        scrollMainListTo("恢复示例课程")
        rule.onNodeWithText("恢复示例课程").performClick()
        rule.onNodeWithText("替换为示例").performClick()
        scrollMainListTo("5 门课 · 7 个上课时间")
        waitForText("5 门课 · 7 个上课时间")
        waitForTextGone("已恢复示例课程")

        // 2. Test Exam countdown CRUD and verify TodayScreen + MyScreen display
        expandMyCard("考试倒计时")
        scrollMainListTo("添加考试")
        rule.onNodeWithText("添加考试").performClick()
        waitForText("保存考试")
        scrollDialogListTo("考试名称 *")
        rule.onNodeWithText("考试名称 *").performTextInput("算法设计期末")
        val examDate = LocalDate.now().plusDays(5).toString()
        scrollDialogListTo("考试日期 *")
        rule.onNodeWithText("考试日期 *").performTextReplacement(examDate)
        scrollDialogListTo("考场 / 座位")
        rule.onNodeWithText("考场 / 座位").performTextInput("B305 · 12座")
        rule.onNodeWithText("保存考试").performClick()
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("考试已添加", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        rule.onNodeWithText("今日").performClick()
        waitForText("考试倒计时")
        waitForText("算法设计期末")

        rule.onNodeWithText("我的").performClick()
        expandMyCard("考试倒计时")
        scrollMainListTo("算法设计期末")
        rule.onNodeWithText("算法设计期末").performClick()
        scrollDialogListTo("删除这场考试")
        rule.onNodeWithText("删除这场考试").performClick()
        rule.onNodeWithText("确认删除").performClick()
        waitForText("考试已删除")
        waitForTextGone("考试已删除")

        // 3. Test Schedule DayOverride (放假停课) & single-day classroom override
        expandMyCard("调休与放假")
        scrollMainListTo("管理调休与单次调整")
        rule.onNodeWithText("管理调休与单次调整").performClick()
        waitForText("调休与单次调整")
        rule.onNodeWithText("添加调休").performClick()
        val holidayDate = LocalDate.now().toString()
        rule.onNodeWithText("开始日期 *").performScrollTo().performTextReplacement(holidayDate)
        rule.onNodeWithText("备注（选填）").performScrollTo().performTextInput("校运会")
        rule.onNodeWithText("保存").performClick()
        waitForText("整天放假与调休（1）")
        rule.onNodeWithContentDescription("关闭").performClick()

        // Verify today's holiday appears in TodayScreen and WeekScreen ("放假停课"), then remove it cleanly
        rule.onNodeWithText("今日").performClick()
        waitForText("今天放假休息")
        rule.onNodeWithText("课表").performClick()
        waitForText("放假停课")
        rule.onNodeWithText("调休 (1)").performClick()
        waitForText("整天放假与调休（1）")
        rule.onNodeWithContentDescription("删除 $holidayDate 调休").performClick()
        waitForText("确认删除")
        rule.onNodeWithText("确认删除").performClick()
        waitForText("整天放假与调休（0）")
        rule.onNodeWithContentDescription("关闭").performClick()

        // 4. Check WeekScreen swipe navigation, WeekPickerSheet, weekend toggle, and empty slot tap
        val expectedWeek = ScheduleLogic.teachingWeek(LocalDate.now(), SampleData.SIT_2026_FALL_FIRST_MONDAY)
        waitForText("第 $expectedWeek 周")
        rule.onNodeWithContentDescription("上一周").assertDoesNotExist()
        rule.onNodeWithContentDescription("下一周").assertDoesNotExist()
        rule.onNodeWithTag("active_week_pager").performTouchInput { swipeLeft() }
        waitForText("第 ${expectedWeek + 1} 周")
        rule.onNodeWithText("第 ${expectedWeek + 1} 周").performClick()
        waitForText("快速切换周次")
        rule.onNodeWithText("拖动进度条定位").assertDoesNotExist()
        rule.onNodeWithText("回到第 $expectedWeek 周（本周）").performClick()
        rule.onNodeWithText("切换到第 $expectedWeek 周").performClick()
        waitForText("第 $expectedWeek 周")

        // Verify WeekPickerSheet manual jump & return to current week, plus widget week-shortcut reset
        val otherWeek = if (expectedWeek == 12) 11 else 12
        rule.onNodeWithText("第 $expectedWeek 周").performClick()
        waitForText("快速切换周次")
        rule.onNodeWithText("手动输入周数").performTextReplacement(otherWeek.toString())
        rule.onNodeWithText("跳转").performClick()
        waitForText("第 $otherWeek 周")
        // Verify returning via WeekPicker
        rule.onNodeWithText("第 $otherWeek 周").performClick()
        waitForText("快速切换周次")
        rule.onNodeWithText("回到第 $expectedWeek 周（本周）").performClick()
        rule.onNodeWithText("切换到第 $expectedWeek 周").performClick()
        waitForText("第 $expectedWeek 周")
        // Verify week widget shortcut resets stale manual week back to current week when reopened
        rule.onNodeWithText("第 $expectedWeek 周").performClick()
        waitForText("快速切换周次")
        rule.onNodeWithText("手动输入周数").performTextReplacement(otherWeek.toString())
        rule.onNodeWithText("跳转").performClick()
        waitForText("第 $otherWeek 周")
        rule.onNodeWithText("今日").performClick()
        waitForText("付款码")
        val originalIntent = rule.activity.intent
        try {
            rule.runOnUiThread {
                InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(
                    rule.activity,
                    Intent(Intent.ACTION_VIEW, Uri.parse("kejian://shortcut/week"), rule.activity, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                )
            }
            waitForText("第 $expectedWeek 周")
        } finally {
            rule.runOnUiThread {
                rule.activity.intent = originalIntent
            }
        }
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("@A203", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // Verify WeekScreen view options dialog (weekend + teacher + dimmed non-current-week toggles)
        rule.onNodeWithContentDescription("课表显示设置").performClick()
        waitForText("周课表显示设置")
        rule.onNodeWithText("显示周六、周日").performClick()
        rule.onNodeWithText("显示周六、周日").performClick()
        rule.onNodeWithText("课块显示任课教师").performClick()
        rule.onNodeWithText("淡色显示非本周课程").performClick()
        rule.onNodeWithText("课块显示任课教师").performClick()
        rule.onNodeWithText("淡色显示非本周课程").performClick()
        rule.onNodeWithText("完成").performClick()

        // Tap a course card -> opens detail bottom sheet with single-day override -> change room -> restore cleanly
        rule.onAllNodesWithText("大学物理")[0].performClick()
        waitForText("临时改教室")
        rule.onNodeWithText("临时改教室").performScrollTo().performClick()
        rule.onNodeWithText("当天上课教室").performTextReplacement("阶梯101")
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("临时教室：阶梯101", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("改回/换教室").performScrollTo().performClick()
        rule.onNodeWithText("恢复默认").performClick()
        waitForText("已恢复默认教室")
        rule.onNodeWithText("编辑课程").performScrollTo().performClick()
        waitForText("保存课程")
        rule.onNodeWithContentDescription("关闭").performClick()

        // Tap empty slot (周一 第1节) -> opens CourseEditorDialog pre-filled
        rule.onNodeWithTag("active_week_grid").performTouchInput {
            click(Offset(width * 0.07f, 40f))
        }
        waitForText("保存课程")
        rule.onNodeWithContentDescription("关闭").performClick()

        // 5. Open CourseEditorDialog via FAB and verify validation boundaries
        rule.onNodeWithContentDescription("添加课程").performClick()
        waitForText("保存课程")

        // Empty course name
        rule.onNodeWithText("保存课程").performClick()
        waitForText("请填写课程名")

        // Start > end period
        rule.onNodeWithText("课程名 *").performTextInput("高等数学")
        scrollDialogListTo("开始节")
        rule.onNodeWithText("开始节").performTextReplacement("4")
        rule.onNodeWithText("结束节").performTextReplacement("2")
        rule.onNodeWithText("保存课程").performClick()
        waitForText("第 1 个上课时间的结束节次不能小于开始节次")

        // Empty weeks
        rule.onNodeWithText("开始节").performTextReplacement("5")
        rule.onNodeWithText("结束节").performTextReplacement("6")
        scrollDialogListTo("上课周次")
        rule.onNodeWithText("上课周次").performTextClearance()
        rule.onNodeWithText("保存课程").performClick()
        waitForText("请填写上课周次，例如 1-16")

        // Odd/even filter leaving empty weeks ("2,4" + 单周)
        rule.onNodeWithText("上课周次").performTextInput("2,4")
        scrollDialogListTo("单周")
        rule.onNode(hasText("单周") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.onNodeWithText("保存课程").performClick()
        waitForText("单双周规则过滤后没有任何上课周")

        // Valid multi-range + odd weeks on Tuesday 5-6 -> saves cleanly
        scrollDialogListTo("周二")
        rule.onNode(hasText("周二") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        scrollDialogListTo("上课周次")
        rule.onNodeWithText("上课周次").performTextReplacement("1-4,7-10")
        rule.onNodeWithText("保存课程").performClick()
        waitForText("课程已添加")
        waitForTextGone("课程已添加")

        // 6. Test conflict detection vs non-overlapping weeks on same day & periods (Tue 5-6)
        rule.onNodeWithContentDescription("添加课程").performClick()
        rule.onNodeWithText("课程名 *").performTextInput("线性代数")
        scrollDialogListTo("周二")
        rule.onNode(hasText("周二") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        scrollDialogListTo("开始节")
        rule.onNodeWithText("开始节").performTextReplacement("5")
        rule.onNodeWithText("结束节").performTextReplacement("6")
        scrollDialogListTo("上课周次")
        rule.onNodeWithText("上课周次").performTextReplacement("1-10")
        rule.onNodeWithText("保存课程").performClick()
        waitForText("与“高等数学”在周二的上课时间冲突")

        // Switch to 双周 -> does not conflict with 单周!
        scrollDialogListTo("双周")
        rule.onNode(hasText("双周") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.onNodeWithText("保存课程").performClick()
        waitForText("课程已添加")
        waitForTextGone("课程已添加")

        // Verify opt-in allowConflict lets concurrent overlapping courses coexist and re-edit cleanly
        rule.onNodeWithContentDescription("添加课程").performClick()
        rule.onNodeWithText("课程名 *").performTextInput("实验分班")
        scrollDialogListTo("周二")
        rule.onNode(hasText("周二") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        scrollDialogListTo("开始节")
        rule.onNodeWithText("开始节").performTextReplacement("5")
        rule.onNodeWithText("结束节").performTextReplacement("6")
        scrollDialogListTo("上课周次")
        rule.onNodeWithText("上课周次").performTextReplacement("1-10")
        rule.onNodeWithText("保存课程").performClick()
        waitForText("与“高等数学”在周二的上课时间冲突")
        scrollDialogListTo("允许与已有课程时间重叠")
        rule.onNode(isToggleable() and hasAnyAncestor(isDialog())).performClick()
        rule.onNodeWithText("保存课程").performClick()
        waitForText("课程已添加")
        waitForTextGone("课程已添加")

        // 7. Verify compact week range & concurrent overlap round-trip via My tab
        rule.onNodeWithText("我的").performClick()
        scrollMainListTo("8 门课 · 10 个上课时间")
        waitForText("8 门课 · 10 个上课时间")
        expandMyCard("全部课程")
        scrollMainListTo("实验分班")
        rule.onNodeWithText("实验分班").performScrollTo().performClick()
        waitForText("保存课程")
        rule.waitForIdle()
        rule.onNodeWithText("保存课程").performClick()
        waitForTextGone("保存课程")
        waitForTextGone("课程已保存")
        scrollMainListTo("实验分班")
        rule.onNodeWithText("实验分班").performScrollTo().performClick()
        waitForText("保存课程")
        scrollDialogListTo("删除这门课")
        rule.onNodeWithText("删除这门课").performClick()
        rule.onNodeWithText("确认删除").performClick()
        waitForText("课程已删除")
        waitForTextGone("课程已删除")
        scrollMainListTo("7 门课 · 9 个上课时间")
        waitForText("7 门课 · 9 个上课时间")
        scrollMainListTo("高等数学")
        rule.onNodeWithText("高等数学").performScrollTo().performClick()
        waitForText("保存课程")
        scrollDialogListTo("1-4,7-10")
        waitForText("1-4,7-10")
        scrollDialogListTo("删除这门课")
        rule.onNodeWithText("删除这门课").performClick()
        rule.onNodeWithText("确认删除").performClick()
        waitForText("课程已删除")
        scrollMainListTo("6 门课 · 8 个上课时间")
        waitForText("6 门课 · 8 个上课时间")

        // 8. Test merged semester & periods card, collapsed CSV tools, and sample restore
        expandMyCard("学期与作息")
        scrollMainListTo("调整当前日期与作息")
        rule.onNodeWithText("调整当前日期与作息").performClick()
        scrollMainListTo("学期总周数")
        rule.onNode(hasText("学期总周数") and hasSetTextAction()).performTextReplacement("10")
        rule.onNodeWithText("保存学期设置").performScrollTo().performClick()
        waitForText("现有课程用到了第 16 周，总周数不能更小")

        rule.onNode(hasText("学期总周数") and hasSetTextAction()).performTextReplacement("21")
        rule.onNodeWithText("保存学期设置").performScrollTo().performClick()
        waitForText("学期设置已保存")
        waitForTextGone("学期设置已保存")

        scrollMainListTo("开启新学期（归档旧课表并切换）")
        rule.onNodeWithText("开启新学期（归档旧课表并切换）").performClick()
        waitForText("开启新学期")
        rule.onNodeWithText("预览切换").assertExists()
        rule.onNodeWithText("取消").performClick()

        expandMyCard("数据与备份")
        scrollMainListTo("导出日历文件")
        rule.onNodeWithText("导出日历文件").assertExists()
        scrollMainListTo("从 CSV 表格导入")
        rule.onNodeWithText("从 CSV 表格导入").performClick()
        scrollMainListTo("CSV 模板")
        rule.onNodeWithText("CSV 模板").assertExists()
        rule.onNodeWithText("导入 CSV").assertExists()

        expandMyCard("学期与作息")
        scrollMainListTo("徐汇作息(08:00)")
        rule.onNodeWithText("徐汇作息(08:00)").performClick()
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("11 节 · 当前 08:00 开始", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("奉贤作息(08:20)").performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("11 节 · 当前 08:20 开始", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("已套用", substring = true).fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithText("编辑每节时间").performScrollTo().performClick()
        waitForText("收起作息编辑")
        rule.onNodeWithText("加一节").performScrollTo().performClick()
        waitForText("20:35")
        rule.onNodeWithText("删最后一节").performScrollTo().performClick()
        waitForTextGone("20:35")
        rule.onNodeWithText("保存作息时间").performScrollTo().performClick()
        waitForText("作息时间已保存")
        waitForTextGone("作息时间已保存")

        // Restore sample baseline inside collapsed Data & Backup card
        expandMyCard("数据与备份")
        val editionSuffix = if (EcardPaymentCodeClient.hasKey()) " · 自用版" else ""
        scrollMainListTo("课间 ${BuildConfig.VERSION_NAME} · Debug$editionSuffix")
        scrollMainListTo("恢复示例课程")
        rule.waitForIdle()
        rule.onNodeWithText("恢复示例课程").performClick()
        waitForText("替换为示例")
        rule.onNodeWithText("替换为示例").performClick()
        scrollMainListTo("5 门课 · 7 个上课时间")
        waitForText("5 门课 · 7 个上课时间")
        waitForTextGone("已恢复示例课程")
        rule.waitForIdle()
    }

    @Test
    fun blankScheduleOnboardingAndWeekSharePreviewWork() {
        val app = rule.activity.application as KeJianApplication
        try {
            waitForText("付款码")
            rule.onNodeWithText("我的").performClick()
            waitForText("我的课间")
            expandMyCard("数据与备份")
            scrollMainListTo("清空全部课程")
            rule.waitForIdle()
            rule.onNodeWithText("清空全部课程").performScrollTo().performClick()
            waitForText("确认清空")
            rule.onNodeWithText("确认清空").performClick()
            waitForText("全部课程已清空")
            waitForTextGone("全部课程已清空")

            // Empty-course state shows portal/manual onboarding on both Today and Week tabs
            rule.onNodeWithText("今日").performClick()
            waitForText("还没有录入课程")
            rule.onNodeWithText("从正方教务导入").assertExists()
            rule.onNodeWithText("手动添加").assertExists()
            rule.onNodeWithText("今天没有课").assertDoesNotExist()

            rule.onNodeWithText("课表").performClick()
            waitForText("当前课表为空")
            rule.onNodeWithText("从正方教务导入").assertExists()
            rule.onNodeWithText("手动添加").assertExists()

            // Restore sample courses via Debug menu, then test Week PNG share preview dialog
            rule.onNodeWithText("我的").performClick()
            // Returning to an existing tab retains its scroll position.
            rule.waitForIdle()
            scrollMainListTo("我的课间")
            waitForText("我的课间")
            expandMyCard("数据与备份")
            scrollMainListTo("恢复示例课程")
            rule.waitForIdle()
            rule.onNodeWithText("恢复示例课程").performScrollTo().performClick()
            waitForText("替换为示例")
            rule.onNodeWithText("替换为示例").performClick()
            waitForText("5 门课 · 7 个上课时间")
            waitForTextGone("已恢复示例课程")

            rule.onNodeWithText("课表").performClick()
            rule.onNodeWithContentDescription("分享周课表图片").performClick()
            waitForText("包含周六、周日")
            rule.onNodeWithText("保存 PNG").assertExists()
            rule.onNodeWithText("分享图片").assertExists()
            rule.waitUntil(timeoutMillis = 8_000) {
                rule.onAllNodesWithContentDescription("周课表成图预览").fetchSemanticsNodes().isNotEmpty()
            }
            // Toggle weekend setting and verify dialog + switch survive Activity recreation (rotation/process config change)
            rule.onNodeWithText("包含周六、周日").performClick()
            waitForText("仅导出周一至周五 5 天课表")
            rule.waitUntil(timeoutMillis = 8_000) {
                rule.onAllNodesWithContentDescription("周课表成图预览").fetchSemanticsNodes().isNotEmpty()
            }
            rule.runOnUiThread { rule.activity.recreate() }
            rule.waitForIdle()
            waitForText("分享周课表图片")
            waitForText("仅导出周一至周五 5 天课表")
            rule.waitUntil(timeoutMillis = 8_000) {
                rule.onAllNodesWithContentDescription("周课表成图预览").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("关闭").performClick()
        } finally {
            runBlocking { app.repository.restoreSample() }
        }
    }

    @Test
    fun paymentCodeOpensWithoutCampusSyncControls() {
        waitForText("付款码")
        rule.onNodeWithText("校园").performClick()
        waitForText("出示付款码")
        if (EcardPaymentCodeClient.hasKey()) {
            rule.onNodeWithText("出示付款码").performScrollTo().performClick()
            waitForText("导入付款码凭据")
            rule.onNodeWithText("保存并出码").assertExists()
            rule.onNodeWithText("取消").performClick()
            rule.onNodeWithContentDescription("校园卡与电费配置").performClick()
            waitForText("用网页版付款码")
            rule.onNodeWithText("用网页版付款码").performScrollTo().performClick()
        } else {
            rule.onNodeWithText("用网页版付款码").assertDoesNotExist()
            rule.onNodeWithText("出示付款码").performScrollTo().performClick()
        }
        waitForText("校园卡付款码")
        rule.onNodeWithText("同步余额与流水").assertDoesNotExist()
        rule.onNodeWithText("前往").assertDoesNotExist()
        rule.onNodeWithContentDescription("刷新页面").assertExists()
        rule.onNodeWithContentDescription("关闭网页").performClick()
        waitForText("出示付款码")
    }

    @Test
    fun campusCardElectricityAndGpaFlowWork() {
        waitForText("付款码")
        rule.onNodeWithText("校园").performClick()
        waitForText("上海应用技术大学 · 一卡通")
        waitForText("校园卡需要登录。校外先开 EasyConnect，再点「恢复校园卡」从「业务系统 → 校园卡业务」进入。")

        rule.onNodeWithText("免 VPN 查余额").assertDoesNotExist()
        rule.onNodeWithText("记一笔").assertDoesNotExist()

        // Open campus card login recovery when there is no cached session.
        rule.onNodeWithText("同步").performClick()
        waitForText("同步余额与流水")
        rule.onNodeWithContentDescription("关闭网页").performClick()
        waitForText("一卡通")

        // 2. Verify removal of manual electricity / transaction entrypoints and presence of elecCharge portal button
        scrollMainListTo("宿舍电费看板")
        rule.onNodeWithText("免 VPN 直查宿舍电费").assertDoesNotExist()
        rule.onNodeWithText("补记已缴电费").assertDoesNotExist()
        rule.onNodeWithText("更新读数").assertDoesNotExist()
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("暂无电表记录", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("宿舍充电费").performScrollTo().performClick()
        waitForText("充电费")
        rule.onNodeWithContentDescription("关闭网页").performClick()
        waitForText("宿舍电费看板")

        scrollMainListTo("教务一键同步（课表·考试·成绩）")
        waitForText("融合门户 / WebVPN")
        waitForText("教务一键同步（课表·考试·成绩）")
        waitForText("学工系统")
        rule.onNodeWithText("应网办（请假/事务）").assertDoesNotExist()
        rule.onNodeWithText("校园内网门户").assertDoesNotExist()

        // 5. Switch to Grades & GPA tab, add course, check SIT 4.0 GPA + What-If simulator, then delete
        rule.onAllNodes(verticalScrollable).onFirst().performScrollToNode(hasText("成绩"))
        rule.onNodeWithText("成绩").performClick()
        waitForText("总加权平均绩点 (GPA)")
        scrollMainListTo("添加成绩")
        rule.onNodeWithText("添加成绩").performClick()
        waitForText("保存成绩")
        rule.onNodeWithText("课程名称 *").performTextInput("高等数学A")
        rule.onNodeWithText("学分 *").performTextInput("4")
        rule.onNodeWithText("成绩 *").performTextInput("92")
        rule.onNodeWithText("保存成绩").performClick()
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("4.00").fetchSemanticsNodes().isNotEmpty()
        }
        waitForText("高等数学A")

        rule.onNodeWithText("目标绩点试算器").performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("试算后 GPA", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("目标绩点试算器").performScrollTo().performClick()
        rule.waitForIdle()

        scrollMainListTo("高等数学A")
        rule.waitForIdle()
        rule.onNodeWithText("高等数学A").performClick()
        waitForText("保存成绩")
        scrollDialogListTo("删除这条成绩")
        rule.onNodeWithText("删除这条成绩").performClick()
        rule.onNodeWithText("确认删除").performClick()
        waitForTextGone("高等数学A")

        // 6. Create an Online General Education Course, verify Today open/deadline display & Week strip, then clean up
        rule.onNodeWithText("课表").performClick()
        waitForText("教务")
        rule.onNodeWithContentDescription("添加课程").performClick()
        waitForText("线上通识课（无固定节次）")
        rule.onNodeWithText("线上通识课（无固定节次）").performClick()
        rule.onNodeWithText("课程名 *").performTextInput("中国近代史线上")
        rule.onNode(hasText("学习平台") and hasSetTextAction()).performTextInput("超星学习通")
        rule.onNodeWithText("保存课程").performClick()
        waitForText("超星学习通 · 中国近代史线上 (1-16周)")

        rule.onNodeWithText("今日").performClick()
        scrollMainListTo("线上通识课提醒")
        waitForText("中国近代史线上")
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("开课：第1周", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("截止：第16周", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("本周已看").assertDoesNotExist()
        rule.onNodeWithText("已打卡 ✓").assertDoesNotExist()

        // Delete temporary online course
        rule.onNodeWithText("中国近代史线上").performScrollTo().performClick()
        waitForText("保存课程")
        scrollDialogListTo("删除这门课")
        rule.onNodeWithText("删除这门课").performClick()
        rule.onNodeWithText("确认删除").performClick()
        waitForTextGone("中国近代史线上")

        // 7. Create a course-linked local todo, verify on Today card, then delete cleanly
        rule.onNodeWithText("课表").performClick()
        rule.onAllNodesWithText("大学物理")[0].performClick()
        waitForText("记一条待办")
        rule.onNodeWithText("记一条待办").performScrollTo().performClick()
        waitForText("作业或待办内容")
        rule.onNodeWithText("作业或待办内容").performTextInput("实验报告1")
        rule.onNodeWithText("明天").performClick()
        rule.onNodeWithText("保存待办").performClick()
        waitForText("实验报告1")
        rule.onNodeWithText("关闭").performScrollTo().performClick()

        rule.onNodeWithText("今日").performClick()
        scrollMainListTo("课程待办与作业")
        waitForText("实验报告1")
        rule.onNodeWithText("实验报告1").performScrollTo().performClick()
        waitForText("记一条待办")
        rule.onNodeWithText("删除").performScrollTo().performClick()
        waitForText("删除这条待办？")
        waitForText("保留待办")
        waitForText("实验报告1")
        rule.onNodeWithText("确认删除").performClick()
        waitForTextGone("实验报告1")
        rule.onNodeWithText("关闭").performScrollTo().performClick()

        // 8. Create a Club/Activity for periods 9-11, check Week grid @location display, My tab appearance/activity switch, and clean up
        rule.onNodeWithText("课表").performClick()
        rule.onNodeWithContentDescription("添加课程").performClick()
        waitForText("社团 / 活动")
        rule.onNodeWithText("社团 / 活动").performClick()
        rule.onNodeWithText("社团 / 活动名称 *").performTextInput("摄影社例会")
        rule.onNodeWithText("活动地点").performTextInput("学生活动中心203")
        rule.onNodeWithText("保存活动").performClick()
        waitForText("课程已添加")
        rule.onNodeWithText("@学生活动中心203").performScrollTo()
        waitForText("@学生活动中心203")

        rule.onNodeWithText("我的").performClick()
        expandMyCard("外观与背景")
        scrollMainListTo("启用自定义背景")
        waitForText("外观与背景")
        scrollMainListTo("桌面小组件外观（今日焦点 / 今日清单 / 本周课表）")
        waitForText("课块显示任课教师")
        expandMyCard("上课与考试提醒")
        scrollMainListTo("更多提醒选项")
        rule.onNodeWithText("更多提醒选项").performClick()
        waitForText("社团 / 活动课前提醒")
        scrollMainListTo("社团 / 活动课前提醒")
        rule.onNodeWithContentDescription("社团 / 活动课前提醒").performClick()
        rule.onNodeWithContentDescription("社团 / 活动课前提醒").performClick()
        scrollMainListTo("强提醒闹钟通道（抗省电拦截）")
        rule.onNodeWithContentDescription("强提醒闹钟通道").performClick()
        rule.onNodeWithContentDescription("强提醒闹钟通道").performClick()
        rule.onAllNodes(verticalScrollable).onFirst()
            .performScrollToNode(hasText("预排未来 14 天闹钟", substring = true))
        rule.onAllNodesWithText("预排未来 14 天闹钟", substring = true).onFirst().performScrollTo()
        rule.waitUntil(timeoutMillis = 8_000) {
            rule.onAllNodesWithText("预排未来 14 天闹钟", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // The course-edit test covers deletion via the UI. Clean up this activity fixture directly.
        val repo = (rule.activity.application as KeJianApplication).repository
        runBlocking {
            val club = repo.courses.first().single { it.kind == CourseKind.ACTIVITY && it.name == "摄影社例会" }
            check(repo.sessions.first().any { it.courseId == club.id && it.startPeriod == 9 && it.endPeriod == 11 })
            repo.deleteCourse(club.id)
        }
    }
}
