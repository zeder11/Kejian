package com.zeder11.kejian

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.zeder11.kejian.ui.GuidedPortalTask
import com.zeder11.kejian.ui.GuidedPortalSyncReducer
import com.zeder11.kejian.ui.JwxtSyncReport
import com.zeder11.kejian.sit.JwxtReadStats
import com.zeder11.kejian.sit.JwxtSection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.ui.GuidedResultTone
import com.zeder11.kejian.ui.GuidedSecondClassOverlay
import com.zeder11.kejian.ui.GuidedSecondClassResult
import com.zeder11.kejian.ui.GuidedSectionRow
import com.zeder11.kejian.ui.GuidedSyncPhase
import com.zeder11.kejian.ui.GuidedSyncState
import com.zeder11.kejian.ui.PortalSyncAction
import com.zeder11.kejian.ui.PortalSyncBar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortalSyncBarTest {
    @Test
    fun guidedJwxtOverviewKeepsWarningsAndAllowsOneSectionRetry() {
        var retried: JwxtSection? = null
        val exams = JwxtSyncReport.counts(JwxtSection.EXAMS, JwxtReadStats(2, 1, pendingExams = 1), 0, 0, 1)
        val grades = JwxtSyncReport.counts(JwxtSection.GRADES, JwxtReadStats(2, 1), 1, 0, 0)
        val result = GuidedPortalSyncReducer.buildJwxtGuidedResult("完成", "教务部分同步完成", listOf(exams, grades))
        rule.setContent {
            GuidedSecondClassOverlay(
                state = GuidedSyncState(phase = GuidedSyncPhase.RESULT, result = result),
                landingStalled = false, easyConnectInstalled = false, task = GuidedPortalTask.JWXT_ALL,
                onDone = {}, onRetry = {}, onSwitchToWeb = {}, onOpenEasyConnect = {}, onOpenWebVpnManual = {},
                onRetrySection = { retried = it }
            )
        }
        rule.onNodeWithText("教务部分同步完成").assertExists()
        rule.onNodeWithText("1 场暂未公布考试时间", substring = true).assertExists()
        rule.onNodeWithText("1 条成绩字段无法识别", substring = true).assertExists()
        rule.onNodeWithText("返回 2", substring = true).assertDoesNotExist()
        rule.onNodeWithText("查看详细统计").performScrollTo().performClick()
        rule.onNodeWithText("返回 2 · 解析 1 · 跳过 1", substring = true).assertExists()
        rule.onNodeWithText("收起详细统计").performScrollTo().performClick()
        rule.onNodeWithText("仅重试考试安排").assertDoesNotExist()
        rule.onNodeWithText("仅重试教务成绩").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(JwxtSection.GRADES, retried) }
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun syncActionsFollowThePageAndItsLoadingState() {
        val url = mutableStateOf("https://my.sit.edu.cn/")
        val loading = mutableStateOf(false)
        val failed = mutableStateOf(false)
        val supported = mutableStateOf(true)
        val clicks = mutableListOf<PortalSyncAction>()
        rule.setContent {
            PortalSyncBar(url.value, supported.value, loading.value, failed.value, clicks::add)
        }
        val schedule = rule.onNodeWithText("同步课表")
        val exams = rule.onNodeWithText("同步考试")
        val grades = rule.onNodeWithText("同步成绩")
        val ecard = rule.onNodeWithText("同步余额与流水")
        val secondClass = rule.onNodeWithText("同步二课")

        schedule.assertIsNotEnabled()
        ecard.assertIsNotEnabled()
        secondClass.assertIsNotEnabled()
        rule.onNodeWithText("打开「正方教务」、「学工系统」或「电子校园卡」后可同步。").assertExists()

        rule.runOnIdle { url.value = "https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu" }
        schedule.assertIsEnabled().performClick()
        exams.assertIsEnabled()
        grades.assertIsEnabled()
        ecard.assertIsNotEnabled()
        secondClass.assertIsNotEnabled()

        rule.runOnIdle {
            url.value = "https://ecard.sit.edu.cn/epeortal/pages/h5"
            loading.value = true
        }
        schedule.assertIsNotEnabled()
        ecard.assertIsNotEnabled()
        rule.onNodeWithText("页面加载完成后可同步。").assertExists()

        rule.runOnIdle {
            loading.value = false
            failed.value = true
        }
        ecard.assertIsNotEnabled()
        rule.onNodeWithText("页面加载失败，请刷新后再同步。").assertExists()

        rule.runOnIdle {
            failed.value = false
            url.value = "https://ecard.sit.edu.cn/epeortal/pages/h5/login"
        }
        ecard.assertIsNotEnabled()
        rule.onNodeWithText("重新从融合门户进入电子校园卡后可同步。").assertExists()

        rule.runOnIdle { url.value = "https://jwxt.sit.edu.cn/jwglxt/xtgl/login_slogin.html" }
        schedule.assertIsNotEnabled()
        exams.assertIsNotEnabled()
        grades.assertIsNotEnabled()
        rule.onNodeWithText("重新从融合门户进入正方教务后可同步。").assertExists()

        rule.runOnIdle { url.value = "https://ecard.sit.edu.cn/epeortal/pages/h5" }
        ecard.assertIsEnabled().performClick()
        schedule.assertIsNotEnabled()
        rule.onNodeWithText("同步课表/成绩请开「正方教务」，同步二课请开「学工系统」。").assertExists()

        rule.runOnIdle { url.value = "https://xg.sit.edu.cn/dektxf/xfqktj" }
        secondClass.assertIsEnabled().performClick()
        ecard.assertIsNotEnabled()
        schedule.assertIsNotEnabled()
        rule.onNodeWithText("登录后点「同步二课」即可拉取学分与活动。").assertExists()

        rule.runOnIdle { supported.value = false }
        ecard.assertIsNotEnabled()
        secondClass.assertIsNotEnabled()
        rule.onNodeWithText("更新 Android System WebView 后可同步。").assertExists()
        rule.runOnIdle {
            assertEquals(
                listOf(
                    PortalSyncAction.SCHEDULE,
                    PortalSyncAction.ECARD,
                    PortalSyncAction.SECOND_CLASS_ALL
                ),
                clicks
            )
        }
    }

    @Test
    fun guidedSecondClassOverlayShowsPartialResultAndActions() {
        val guidedState = mutableStateOf(
            GuidedSyncState(
                phase = GuidedSyncPhase.RESULT,
                result = GuidedSecondClassResult(
                    tone = GuidedResultTone.PARTIAL,
                    headline = "第二课堂部分同步完成",
                    switchedAccount = false,
                    sections = listOf(
                        GuidedSectionRow("学分汇总", SecondClassSyncStatus.COMPLETE, "已更新 · 有效 4.75 分"),
                        GuidedSectionRow("认定明细", SecondClassSyncStatus.EMPTY, "学校暂无已认定明细（0 条）"),
                        GuidedSectionRow("报名活动", SecondClassSyncStatus.FAILED, "活动列表加载超时")
                    ),
                    summaryMessage = "二课同步：汇总 4.75 分 · 明细 0 条 · 活动失败"
                )
            )
        )
        var doneCount = 0
        var retryCount = 0
        var webCount = 0
        rule.setContent {
            GuidedSecondClassOverlay(
                state = guidedState.value,
                landingStalled = false,
                easyConnectInstalled = true,
                onDone = { doneCount++ },
                onRetry = { retryCount++ },
                onSwitchToWeb = { webCount++ },
                onOpenEasyConnect = {},
                onOpenWebVpnManual = {}
            )
        }

        rule.onNodeWithText("第二课堂部分同步完成").assertExists()
        rule.onNodeWithText("已更新 · 有效 4.75 分").assertExists()
        rule.onNodeWithText("空列表").assertExists()
        rule.onNodeWithText("活动列表加载超时").assertExists()

        rule.onNodeWithText("完成返回").performClick()
        rule.onNodeWithText("再同步一次").performClick()
        rule.onNodeWithText("查看网页").performClick()

        rule.runOnIdle {
            assertEquals(1, doneCount)
            assertEquals(1, retryCount)
            assertEquals(1, webCount)
        }
    }

    @Test
    fun guidedSecondClassOverlayShowsEasyConnectOnTimeoutFailure() {
        var easyConnectClicks = 0
        rule.setContent {
            GuidedSecondClassOverlay(
                state = GuidedSyncState(
                    phase = GuidedSyncPhase.FAILED,
                    failureMessage = "学工汇总页加载超时，请重试"
                ),
                landingStalled = false,
                easyConnectInstalled = true,
                onDone = {},
                onRetry = {},
                onSwitchToWeb = {},
                onOpenEasyConnect = { easyConnectClicks++ },
                onOpenWebVpnManual = {}
            )
        }
        rule.onNodeWithText("同步未完成").assertExists()
        rule.onNodeWithText("数据加载超时").assertExists()
        rule.onNodeWithText("学工汇总页加载超时，请重试").assertExists()
        rule.onNodeWithText("3. 完成").assertDoesNotExist()
        rule.onNodeWithText("打开 EasyConnect（返回后自动重试）").assertExists().performClick()
        rule.runOnIdle {
            assertEquals(1, easyConnectClicks)
        }
    }
}
