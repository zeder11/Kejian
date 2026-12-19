package com.zeder11.kejian

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.ui.CourseDetailSheet
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.SecondClassRubric
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.ui.CampusActivityEditorDialog
import com.zeder11.kejian.ui.CourseEditorDialog
import com.zeder11.kejian.ui.ExamEditorDialog
import com.zeder11.kejian.ui.GradeEditorDialog
import com.zeder11.kejian.ui.SecondClassRecordEditorDialog
import com.zeder11.kejian.ui.SessionInput
import com.zeder11.kejian.ui.UiState
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorDialogsTest {
    @get:Rule val rule = createComposeRule()

    private val verticalList = SemanticsMatcher("vertical list") {
        it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
    }

    @Test fun deletingTodoRequiresConfirmationAndFailureCanRetry() {
        val calls = mutableListOf<String>()
        val item = CourseTodoEntity("todo-test", "course", "合成作业")
        rule.setContent {
            CourseDetailSheet(
                CourseEntity("course", "示例"), emptyList(), emptyList(), courseTodos = listOf(item),
                onDeleteTodo = { id ->
                    calls.add(id)
                    if (calls.size == 1) Result.failure(IllegalStateException()) else Result.success(Unit)
                },
                onDismiss = {}, onEdit = {}
            )
        }
        rule.onNodeWithText("删除").performScrollTo().performClick()
        rule.onNodeWithText("保留待办").performClick()
        rule.runOnIdle { assertEquals(emptyList<String>(), calls) }
        rule.onNodeWithText("删除").performClick()
        rule.onNodeWithText("确认删除").performClick()
        rule.onNodeWithText("删除失败，请重试").assertExists()
        rule.onNodeWithText("确认删除").performClick()
        rule.onNodeWithText("确认删除").assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf(item.id, item.id), calls) }
    }

    @Test
    fun slotSummaryAndSystemBackCompareWithOriginalDraft() {
        val visible = mutableStateOf(true)
        rule.setContent {
            if (visible.value) CourseEditorDialog(
                course = null,
                initialSession = SessionInput(weekday = 3, startPeriod = 1, endPeriod = 2, weekType = WeekType.ALL, weekText = "1-20"),
                allSessions = emptyList(), periodCount = 12, totalWeeks = 20,
                onDismiss = { visible.value = false }, onSave = { error("unexpected save") }, onDelete = { error("unexpected delete") }
            )
        }
        rule.onNodeWithText("初始预填 · 周三第 1–2 节 · 1–20 周").assertExists()
        rule.onNodeWithText("社团 / 活动").performClick()
        pressBack()
        rule.onNodeWithText("继续编辑").performClick()
        rule.onNodeWithText("固定节次课程").performClick()
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.onNodeWithText("放弃修改").assertDoesNotExist()
        rule.onNodeWithText("保存课程").assertDoesNotExist()
    }

    @Test
    fun pickerChangesOnlySelectedPeriodAndKeepsSessionIdentity() {
        val saved = mutableListOf<SessionInput>()
        rule.setContent {
            CourseEditorDialog(
                course = CourseEntity(id = "course", name = "示例"),
                allSessions = listOf(SessionEntity("stored", "course", 1, 1, 2, WeekType.ALL, listOf(1, 3))),
                periodCount = 12, totalWeeks = 20, onDismiss = {},
                onSave = { saved.addAll(it.sessions); Result.success(Unit) }, onDelete = { error("unexpected delete") }
            )
        }
        rule.onNode(verticalList).performScrollToNode(hasContentDescription("选择结束节"))
        rule.onNodeWithContentDescription("选择结束节").performClick()
        rule.onNodeWithText("第 3节").performClick()
        rule.onNodeWithText("保存课程").performClick()
        rule.runOnIdle {
            assertEquals(listOf(SessionInput("stored", 1, 1, 3, WeekType.ALL, "1,3")), saved)
        }
    }

    @Test
    fun examRejectsBadDateThenKeepsFailedSubmissionEditable() {
        val gate = CompletableDeferred<Unit>()
        var saves = 0
        val visible = mutableStateOf(true)
        rule.setContent {
            if (visible.value) ExamEditorDialog(
                exam = null, courses = emptyList(), settings = SemesterSettings("2026-09-07"),
                onDismiss = { visible.value = false }, onDelete = { error("unexpected delete") },
                onSave = {
                    saves++
                    gate.await()
                    Result.failure(IllegalStateException("合成保存失败"))
                }
            )
        }
        rule.onNodeWithText("考试名称 *").performTextReplacement("示例考试")
        rule.onNodeWithText("考试日期 *").performTextReplacement("2027-02-29")
        rule.onNodeWithText("保存考试").performClick()
        rule.onNodeWithText("日期格式应为", substring = true).assertExists()
        rule.runOnIdle { assertEquals(0, saves) }
        rule.onNodeWithText("考试日期 *").performTextReplacement("2028-02-29")
        rule.onNodeWithText("保存考试").performClick()
        rule.onNodeWithText("保存中…").assertIsNotEnabled()
        rule.onNodeWithContentDescription("关闭").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(1, saves); gate.complete(Unit) }
        rule.onNodeWithText("合成保存失败").assertExists()
        rule.onNodeWithText("保存考试").assertIsEnabled()
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.onNodeWithText("继续编辑").performClick()
        rule.onNodeWithText("示例考试").assertExists()
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.onNodeWithText("放弃修改").performClick()
        rule.onNodeWithText("保存考试").assertDoesNotExist()
    }

    @Test
    fun gradeChecksDecimalWithoutRemovingGradeText() {
        val saved = mutableListOf<String>()
        rule.setContent {
            GradeEditorDialog(
                grade = null, gpaScale = GpaScale.SIT_4_0, onDismiss = {}, onDelete = { error("unexpected delete") },
                onSave = { saved.add(it.creditText + "/" + it.scoreText); Result.success(Unit) }
            )
        }
        rule.onNodeWithText("课程名称 *").performTextReplacement("示例课程")
        rule.onNodeWithText("学分 *").performTextReplacement("-2")
        rule.onNodeWithText("成绩 *").performTextReplacement("良")
        rule.onNodeWithText("保存成绩").performClick()
        rule.onNodeWithText("学分须大于", substring = true).assertExists()
        rule.onNodeWithText("学分 *").performTextReplacement("２．５")
        rule.onNodeWithText("保存成绩").performClick()
        rule.runOnIdle { assertEquals(listOf("2.5/良"), saved) }
    }

    @Test
    fun recordCancelPreservesDraftAndExplicitDiscardCloses() {
        val visible = mutableStateOf(true)
        rule.setContent {
            if (visible.value) SecondClassRecordEditorDialog(
                initial = null, rubric = SecondClassRubric(), onDismiss = { visible.value = false },
                onSave = { _, _, _, _, _, _, _ -> error("unexpected save") }
            )
        }
        rule.onNodeWithText("活动/项目名称").performTextReplacement("示例项目")
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("继续编辑").performClick()
        rule.onNodeWithText("示例项目").assertExists()
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithText("放弃修改").performClick()
        rule.onNodeWithText("手动补录二课学分").assertDoesNotExist()
    }

    @Test
    fun activityDeleteRequiresConfirmationAndPendingDatesCanBeBlank() {
        verifyActivityDelete(invalidDraft = false)
    }

    @Test fun deleteFailureTakesPriorityOverInvalidActivityTitle() {
        verifyActivityDelete(invalidDraft = true)
    }

    private fun verifyActivityDelete(invalidDraft: Boolean) {
        val visible = mutableStateOf(true)
        var deleted = 0
        rule.setContent {
            if (visible.value) CampusActivityEditorDialog(
                initial = CampusActivityEntity(id = "activity", title = "示例活动"),
                state = UiState(), onDismiss = { visible.value = false }, onDelete = {
                    deleted++
                    if (deleted == 1) Result.failure(IllegalStateException("删除失败，请重试"))
                    else {
                        visible.value = false
                        Result.success(Unit)
                    }
                },
                onSave = { _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> error("unexpected save") }
            )
        }
        if (invalidDraft) {
            rule.onNodeWithText("活动名称").performTextReplacement("")
            rule.onNodeWithText("保存").performClick()
            rule.onNodeWithText("请填写活动名称").assertExists()
        }
        rule.onNodeWithText("活动日期").performScrollTo().assertExists()
        rule.onNodeWithText("删除").performClick()
        rule.onNodeWithText("删除这项校园活动？").assertExists()
        // Dispatch to the focused confirmation window instead of asking Espresso for the base activity.
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.onNodeWithText("删除这项校园活动？").assertDoesNotExist()
        rule.runOnIdle { assertEquals(0, deleted) }
        rule.onNodeWithText("删除").performClick()
        rule.onNodeWithText("确认删除").performClick()
        rule.runOnIdle { assertEquals(1, deleted) }
        rule.onNodeWithText("编辑校园活动").assertExists()
        rule.onNodeWithText("删除失败，请重试").assertExists()
        if (invalidDraft) {
            rule.onNodeWithText("请填写活动名称").assertDoesNotExist()
            rule.onNodeWithText("保存").performClick()
            rule.onNodeWithText("请填写活动名称").assertExists()
        }
        rule.onNodeWithText("删除").performClick()
        rule.onNodeWithText("确认删除").performClick()
        rule.runOnIdle { assertEquals(2, deleted) }
        rule.onNodeWithText("编辑校园活动").assertDoesNotExist()
    }

    @Test fun cancellationIsExplicitAndCanRetryWithoutClosingTheDetail() {
        var calls = 0
        val course = CourseEntity(name = "合成课程")
        val slot = SessionEntity("slot", course.id, 1, 3, 4, weeks = listOf(1))
        rule.setContent {
            CourseDetailSheet(
                course, listOf(slot), emptyList(), selectedDate = java.time.LocalDate.of(2026, 9, 14),
                selectedSession = slot, onCancelSingleSession = {
                    if (++calls == 1) Result.failure(IllegalStateException()) else Result.success(Unit)
                }, onDismiss = {}, onEdit = {}
            )
        }
        rule.onNodeWithText("仅本次停课").performScrollTo().performClick()
        rule.onNodeWithText("照常上课").performClick()
        rule.runOnIdle { assertEquals(0, calls) }
        rule.onNodeWithText("仅本次停课").performClick()
        rule.onNodeWithText("确认停课").performClick()
        rule.onNodeWithText("停课保存失败，请重试").assertExists()
        rule.onNodeWithText("确认停课").performClick()
        rule.onNodeWithText("确认停课").assertDoesNotExist()
        rule.runOnIdle { assertEquals(2, calls) }
    }

    @Test fun overridesAloneDefaultToArchivingWhenStartingANewSemester() {
        val day = com.zeder11.kejian.data.DayOverrideEntity("2026-09-21", com.zeder11.kejian.data.DayOverrideType.SKIP)
        rule.setContent {
            com.zeder11.kejian.ui.StartNewSemesterDialog(
                state = UiState(loading = false, dayOverrides = listOf(day)),
                viewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
                onDismiss = {}, message = {}
            )
        }
        rule.onNodeWithText("切换前自动归档当前学期").assertExists()
        rule.onNodeWithText("旧学期归档名称").assertExists()
    }
}
