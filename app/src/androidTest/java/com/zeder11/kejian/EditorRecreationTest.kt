package com.zeder11.kejian

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.SessionEntity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class EditorRecreationTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val list = SemanticsMatcher("vertical list") {
        it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
    }

    private fun await(text: String) {
        rule.waitUntil(8_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tapInList(text: String) {
        rule.waitUntil(8_000) { rule.onAllNodes(list).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(list).onFirst().performScrollToNode(hasText(text))
        rule.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun editAndRecreate(field: String, value: String) {
        await(field)
        rule.onNodeWithText(field).performTextReplacement(value)
        await(value)
        val old = rule.activity
        rule.runOnUiThread { old.recreate() }
        rule.waitUntil(8_000) { runCatching { rule.activity !== old }.getOrDefault(false) }
        await(value)
    }

    private fun recreateWithConfirmation(label: String) {
        await(label)
        val old = rule.activity
        rule.runOnUiThread { old.recreate() }
        rule.waitUntil(8_000) { runCatching { rule.activity !== old }.getOrDefault(false) }
        await(label)
    }

    private fun discard() {
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.onNodeWithText("放弃修改").performClick()
    }

    @Test
    fun courseDraftCanRevertToOriginalAfterRecreation() {
        await("课表")
        rule.onNodeWithText("课表").performClick()
        rule.onNodeWithContentDescription("添加课程").performClick()
        editAndRecreate("课程名 *", "合成课程草稿")
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.onNodeWithText("继续编辑").performClick()
        rule.onNodeWithText("课程名 *").performTextReplacement("")
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.onNodeWithText("放弃修改").assertDoesNotExist()
        rule.onNodeWithText("保存课程").assertDoesNotExist()
    }

    @Test
    fun examDiscardClearsDraftBeforeReopening() {
        tapInList("加考试")
        editAndRecreate("考试名称 *", "合成考试草稿")
        discard()
        tapInList("加考试")
        rule.onNodeWithText("合成考试草稿").assertDoesNotExist()
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.onNodeWithText("保存考试").assertDoesNotExist()
    }

    @Test
    fun gradeDraftPreservesUnsavedInput() {
        await("校园")
        rule.onNodeWithText("校园").performClick()
        await("成绩")
        rule.onNodeWithText("成绩").performClick()
        tapInList("添加成绩")
        editAndRecreate("课程名称 *", "合成成绩草稿")
        discard()
        rule.onNodeWithText("保存成绩").assertDoesNotExist()
    }

    @Test
    fun campusActivityAndCreditDraftsSurviveRecreationAndDiscardSeparately() {
        await("校园")
        rule.onNodeWithText("校园").performClick()
        await("第二课堂")
        rule.onNodeWithText("第二课堂").performClick()
        tapInList("添加")
        editAndRecreate("活动名称", "合成活动新增草稿")
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("放弃修改").performClick()
        tapInList("添加")
        rule.onNodeWithText("合成活动新增草稿").assertDoesNotExist()
        rule.onNodeWithText("取消").performClick()

        rule.onNodeWithText("学分明细 (", substring = true).performScrollTo().performClick()
        tapInList("补录")
        editAndRecreate("活动/项目名称", "合成学分草稿")
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("放弃修改").performClick()
        tapInList("补录")
        rule.onNodeWithText("合成学分草稿").assertDoesNotExist()
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("放弃修改").assertDoesNotExist()
    }

    @Test
    fun existingActivityFromTodayRetainsDraftAndOriginal() {
        val repo = (rule.activity.application as KeJianApplication).repository
        val activity = CampusActivityEntity(
            title = "合成活动原名", date = LocalDate.now().toString(),
            startTime = "00:00", endTime = "23:59"
        )
        try {
            runBlocking { repo.saveCampusActivity(activity) }
            tapInList(activity.title)
            editAndRecreate("活动名称", "合成活动草稿")
            rule.onNodeWithText("取消").performClick()
            rule.onNodeWithText("放弃修改").performClick()
            rule.onNodeWithText("编辑校园活动").assertDoesNotExist()
            tapInList(activity.title)
            rule.onNodeWithText("合成活动草稿").assertDoesNotExist()
            rule.onNodeWithText("取消").performClick()
        } finally {
            runBlocking { repo.deleteCampusActivity(activity.id) }
        }
    }

    @Test
    fun overlapSwitchAndNestedDraftsSurviveRecreationWithoutWriting() {
        val repo = (rule.activity.application as KeJianApplication).repository
        val a = CourseEntity(name = "甲课", location = "实验室甲")
        val b = CourseEntity(name = "乙课", location = "实验室乙")
        val c = CourseEntity(name = "丙课", location = "实验室丙")
        await("课表")
        try {
            runBlocking {
                val weeks = (1..repo.currentSettings().totalWeeks).toList()
                for (course in listOf(a, b, c)) {
                    val start = if (course == c) 3 else 1
                    repo.saveCourse(course, listOf(SessionEntity(
                        id = course.id + "-slot", courseId = course.id, weekday = 3, startPeriod = start,
                        endPeriod = start + 1, weeks = weeks
                    )))
                }
            }
            rule.onNodeWithText("课表").performClick()
            await("甲课")
            rule.onNodeWithText("甲课").performClick()
            await("同一时段还有")
            rule.onNodeWithText("  丙课", substring = true).assertDoesNotExist()
            rule.onNodeWithText("  乙课", substring = true).performScrollTo().performClick()
            await("实验室乙")
            rule.onNodeWithText("记一条待办").performScrollTo().performClick()
            editAndRecreate("作业或待办内容", "复习实验")
            rule.onNodeWithText("取消").performClick()
            rule.onNodeWithText("继续编辑").performClick()
            await("复习实验")
            rule.onNodeWithText("取消").performClick()
            rule.onNodeWithText("放弃修改").performClick()
            rule.onNodeWithText("复习实验").assertDoesNotExist()
            rule.onNodeWithText("临时改教室").performScrollTo().performClick()
            editAndRecreate("当天上课教室", "合成临时教室")
            rule.onNodeWithText("取消").performClick()
            rule.onNodeWithText("放弃修改").performClick()
            rule.onNodeWithText("仅本次停课").performScrollTo().performClick()
            recreateWithConfirmation("确认停课")
            rule.onNodeWithText("照常上课").performClick()
            rule.onNodeWithText("确认停课").assertDoesNotExist()
            rule.onNodeWithText("关闭").performScrollTo().performClick()
        } finally {
            runBlocking { listOf(a, b, c).forEach { repo.deleteCourse(it.id) } }
        }
    }

    @Test fun dayOverrideDraftAndCalendarPreviewDoNotCommitOnDismiss() {
        await("我的")
        rule.onNodeWithText("我的").performClick()
        tapInList("调休与放假")
        tapInList("管理调休与单次调整")
        await("调休与单次调整")
        rule.onNodeWithText("添加调休").performClick()
        editAndRecreate("备注（选填）", "合成调休日")
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("放弃修改").performClick()
        rule.onNodeWithText("导入 2026秋上应大校历放假调休").performScrollTo().performClick()
        await("导入 2026 秋校历？")
        recreateWithConfirmation("导入 2026 秋校历？")
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("整天放假与调休（0）").assertExists()
    }

    @Test fun updatingFirstMondayKeepsTheSeparateUnsavedPeriodDraft() {
        val repo = (rule.activity.application as KeJianApplication).repository
        await("我的")
        val original = runBlocking { repo.currentSettings() }
        val nextMonday = LocalDate.parse(original.firstWeekMonday).plusWeeks(1).toString()
        val unsaved = if (original.periods.first().start == "07:58") "07:59" else "07:58"
        try {
            rule.onNodeWithText("我的").performClick()
            tapInList("学期与作息")
            tapInList("调整当前日期与作息")
            tapInList("编辑每节时间")
            rule.onAllNodesWithText("开始").onFirst().performScrollTo().performTextReplacement(unsaved)
            await(unsaved)
            rule.onNodeWithText("第一周周一").performScrollTo().performTextReplacement(nextMonday)
            rule.onNodeWithText("保存学期设置").performScrollTo().performClick()
            await("学期设置已保存")
            rule.waitForIdle()
            val actual = runBlocking { repo.currentSettings() }
            org.junit.Assert.assertEquals(nextMonday, actual.firstWeekMonday)
            org.junit.Assert.assertEquals(original.periods, actual.periods)
            rule.onNodeWithText(unsaved).assertExists()
        } finally {
            runBlocking { repo.saveSettings(original) }
        }
    }
}
