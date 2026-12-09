package com.zeder11.kejian.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.logic.SecondClassLogic
import com.zeder11.kejian.sit.EcardFetchStatus
import com.zeder11.kejian.sit.ParsedJwxtAll
import com.zeder11.kejian.sit.ParsedSecondClassAll
import com.zeder11.kejian.sit.PortalSyncOrigin
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitJsScripts
import com.zeder11.kejian.sit.SitLoginPage
import java.net.URI

enum class GuidedPortalTask(
    val title: String,
    val systemName: String,
    val hostLabel: String,
    val entryUrl: String,
    val syncKind: String,
    val authHint: String,
    val syncingDetail: String,
    val timeoutMs: Long
) {
    SECOND_CLASS_ALL(
        title = "同步第二课堂",
        systemName = "学工系统",
        hostLabel = "xg.sit.edu.cn",
        entryUrl = SitPortalUrls.XG_SECOND_CLASS_SUMMARY,
        syncKind = "second_class_all",
        authHint = "完成统一认证后将自动同步第二课堂。",
        syncingDetail = "正在抓取学分汇总、认定明细与活动时间…",
        timeoutMs = 60_000L
    ),
    JWXT_SCHEDULE(
        title = "导入教务课表",
        systemName = "正方教务",
        hostLabel = "jwxt.sit.edu.cn",
        entryUrl = SitPortalUrls.EPORTAL_HOME,
        syncKind = "schedule",
        authHint = "请先完成统一认证，进入融合门户后点击「业务系统 → 教务系统」，将自动获取教务课表供核对。",
        syncingDetail = "正在读取当前学期教务课表…",
        timeoutMs = 30_000L
    ),
    JWXT_GRADES(
        title = "同步教务成绩",
        systemName = "正方教务",
        hostLabel = "jwxt.sit.edu.cn",
        entryUrl = SitPortalUrls.EPORTAL_HOME,
        syncKind = "grades",
        authHint = "请先完成统一认证，进入融合门户后点击「业务系统 → 教务系统」，将自动同步成绩与绩点。",
        syncingDetail = "正在同步教务成绩并更新绩点…",
        timeoutMs = 30_000L
    ),
    JWXT_ALL(
        title = "一键同步教务",
        systemName = "正方教务",
        hostLabel = "jwxt.sit.edu.cn",
        entryUrl = SitPortalUrls.EPORTAL_HOME,
        syncKind = "jwxt_all",
        authHint = "请先完成统一认证，进入融合门户后点击「业务系统 → 教务系统」，将自动同步课表、考试与成绩。",
        syncingDetail = "正在同步课表、考试与成绩…",
        timeoutMs = 40_000L
    ),
    ECARD_SYNC(
        title = "同步余额与流水",
        systemName = "电子校园卡",
        hostLabel = "ecard.sit.edu.cn",
        entryUrl = SitPortalUrls.EPORTAL_HOME,
        syncKind = "ecard",
        authHint = "请先完成统一认证，进入融合门户后点击「业务系统 → 校园卡业务」，将自动同步余额与流水。",
        syncingDetail = "正在同步校园卡余额、本月/上月流水与宿舍余电…",
        timeoutMs = 35_000L
    );

    val isJwxtTask: Boolean
        get() = this == JWXT_SCHEDULE || this == JWXT_GRADES || this == JWXT_ALL

    val usesPortalHop: Boolean
        get() = this == ECARD_SYNC || isJwxtTask

    val portalEntryLabel: String
        get() = if (this == ECARD_SYNC) "业务系统 → 校园卡业务" else "业务系统 → 教务系统"

    val portalRecoveryButtonLabel: String
        get() = if (this == ECARD_SYNC) "从融合门户进入校园卡" else "从融合门户进入教务系统"

    fun portalHopScript(): String? = when {
        this == ECARD_SYNC -> SitJsScripts.autoNavigatePortalToEcard
        isJwxtTask -> SitJsScripts.autoNavigatePortalToJwxt
        else -> null
    }

    fun script(): String = when (this) {
        SECOND_CLASS_ALL -> SitJsScripts.fetchSecondClassAllAsync
        JWXT_SCHEDULE -> SitJsScripts.fetchScheduleAsync
        JWXT_GRADES -> SitJsScripts.fetchGradesAsync
        JWXT_ALL -> SitJsScripts.fetchJwxtAllAsync
        ECARD_SYNC -> SitJsScripts.fetchEcardDataAsync()
    }
}

enum class GuidedSyncPhase {
    CONNECTING,
    NEEDS_LOGIN,
    SYNCING,
    NETWORK_ERROR,
    RESULT,
    FAILED
}

enum class GuidedResultTone {
    SUCCESS,
    PARTIAL,
    FAILED
}

data class GuidedSectionRow(
    val label: String,
    val status: SecondClassSyncStatus,
    val detail: String,
    val badgeOverride: String? = null
)

data class GuidedSecondClassResult(
    val tone: GuidedResultTone,
    val headline: String,
    val switchedAccount: Boolean,
    val sections: List<GuidedSectionRow>,
    val summaryMessage: String
)

data class GuidedSyncState(
    val attemptId: Long = 1L,
    val autoTriggeredAttemptId: Long? = null,
    val phase: GuidedSyncPhase = GuidedSyncPhase.CONNECTING,
    val manualWebMode: Boolean = false,
    val statusDetail: String = "正在连接学校系统…",
    val errorHost: String? = null,
    val result: GuidedSecondClassResult? = null,
    val failureMessage: String? = null
)

internal data class PortalRecoveryGuardState(
    val recoveredInRun: Boolean = false,
    val pendingLoginRecoveryActive: Boolean = false
)

internal enum class PortalRecoveryDecision {
    IGNORE_DUPLICATE,
    TRIGGER_PORTAL_RECOVERY,
    FAIL_ALREADY_RECOVERED
}

internal object GuidedPortalSyncReducer {
    private val explicitJwxtAuthSignals = listOf(
        "jwxt_auth_expired:",
        "http 401",
        "http 403",
        "无访问权限",
        "没有访问权限",
        "无权访问",
        "未授权",
        "未登录",
        "尚未登录",
        "登录已失效",
        "登录已过期",
        "登录超时",
        "会话已过期",
        "会话过期"
    )

    fun isJwxtAuthErrorMessage(msg: String?): Boolean {
        val raw = msg.orEmpty().lowercase()
        if (raw.isBlank()) return false
        return explicitJwxtAuthSignals.any { signal -> raw.contains(signal) }
    }

    fun isJwxtAllFailureAuthError(msg: String?): Boolean {
        val parts = msg.orEmpty()
            .split('；')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return parts.isNotEmpty() && parts.all { isJwxtAuthErrorMessage(it) }
    }

    fun isAllJwxtSectionsAuthFailed(bundle: ParsedJwxtAll): Boolean =
        bundle.schedule.isFailure &&
            bundle.exams.isFailure &&
            bundle.grades.isFailure &&
            listOf(bundle.schedule, bundle.exams, bundle.grades).all {
                isJwxtAuthErrorMessage(it.exceptionOrNull()?.message)
            }

    fun stripJwxtAuthPrefix(msg: String): String =
        msg.replace("JWXT_AUTH_EXPIRED:", "")

    fun decideSubsystemLoginRecovery(
        state: PortalRecoveryGuardState
    ): Pair<PortalRecoveryGuardState, PortalRecoveryDecision> {
        if (state.pendingLoginRecoveryActive) {
            return state to PortalRecoveryDecision.IGNORE_DUPLICATE
        }
        if (state.recoveredInRun) {
            return state.copy(pendingLoginRecoveryActive = true) to PortalRecoveryDecision.FAIL_ALREADY_RECOVERED
        }
        return PortalRecoveryGuardState(
            recoveredInRun = true,
            pendingLoginRecoveryActive = true
        ) to PortalRecoveryDecision.TRIGGER_PORTAL_RECOVERY
    }

    fun decideApiAuthRecovery(
        state: PortalRecoveryGuardState
    ): Pair<PortalRecoveryGuardState, PortalRecoveryDecision> {
        if (state.recoveredInRun) {
            return state to PortalRecoveryDecision.FAIL_ALREADY_RECOVERED
        }
        return state.copy(
            recoveredInRun = true,
            pendingLoginRecoveryActive = false
        ) to PortalRecoveryDecision.TRIGGER_PORTAL_RECOVERY
    }

    fun onLeftLoginRedirect(state: PortalRecoveryGuardState): PortalRecoveryGuardState =
        if (state.pendingLoginRecoveryActive) state.copy(pendingLoginRecoveryActive = false) else state

    fun shouldIgnoreCallbackDuringLoginRecovery(
        state: PortalRecoveryGuardState,
        callbackUrl: String?
    ): Boolean {
        if (!state.pendingLoginRecoveryActive) return false
        val raw = callbackUrl?.trim().orEmpty()
        if (raw.isEmpty() || raw.equals("about:blank", ignoreCase = true)) return true
        return PortalSyncOrigin.isEcardLogin(raw) || PortalSyncOrigin.isJwxtLogin(raw)
    }
    fun initialState(task: GuidedPortalTask = GuidedPortalTask.SECOND_CLASS_ALL): GuidedSyncState =
        GuidedSyncState(statusDetail = "正在连接${task.systemName}…")

    fun shouldShowOverlay(state: GuidedSyncState): Boolean =
        !state.manualWebMode && state.phase != GuidedSyncPhase.NEEDS_LOGIN

    fun isPortalHop(url: String?): Boolean {
        val uri = url?.trim()?.let { runCatching { URI(it) }.getOrNull() } ?: return false
        if (uri.scheme?.lowercase() != "https" || uri.userInfo != null || uri.port !in setOf(-1, 443)) {
            return false
        }
        return uri.host?.lowercase() in setOf("my.sit.edu.cn", "portal.sit.edu.cn")
    }

    fun isEcardPortalHop(url: String?): Boolean = isPortalHop(url)

    fun fallbackToManualPortalStep(
        state: GuidedSyncState,
        task: GuidedPortalTask = GuidedPortalTask.ECARD_SYNC
    ): GuidedSyncState =
        state.copy(
            phase = GuidedSyncPhase.NEEDS_LOGIN,
            errorHost = null,
            statusDetail = if (task == GuidedPortalTask.ECARD_SYNC) {
                "请点击「业务系统 → 校园卡业务」，进入后将自动同步余额与流水"
            } else {
                "请点击「${task.portalEntryLabel}」，进入后将自动${task.title}"
            }
        )

    fun onPageStarted(
        state: GuidedSyncState,
        url: String?,
        task: GuidedPortalTask = GuidedPortalTask.SECOND_CLASS_ALL,
        allowPortalAutoHop: Boolean = true
    ): GuidedSyncState {
        val needsManualStep = SitLoginPage.matches(url) ||
            (task == GuidedPortalTask.ECARD_SYNC && PortalSyncOrigin.isEcardLogin(url)) ||
            (task.isJwxtTask && PortalSyncOrigin.isJwxtLogin(url))
        if (needsManualStep) {
            val interruptedSync = state.phase == GuidedSyncPhase.SYNCING
            return state.copy(
                attemptId = if (interruptedSync) state.attemptId + 1L else state.attemptId,
                autoTriggeredAttemptId = null,
                phase = GuidedSyncPhase.NEEDS_LOGIN,
                errorHost = null,
                statusDetail = if (SitLoginPage.matches(url)) {
                    "请先完成统一身份认证"
                } else {
                    "请从融合门户进入「${task.portalEntryLabel}」"
                }
            )
        }
        if (task.usesPortalHop && isPortalHop(url)) {
            val interruptedSync = state.phase == GuidedSyncPhase.SYNCING
            val nextState = state.copy(
                attemptId = if (interruptedSync) state.attemptId + 1L else state.attemptId,
                autoTriggeredAttemptId = null
            )
            return if (allowPortalAutoHop) {
                nextState.copy(
                    phase = GuidedSyncPhase.CONNECTING,
                    errorHost = null,
                    statusDetail = "正在从融合门户进入「${task.portalEntryLabel}」…"
                )
            } else {
                fallbackToManualPortalStep(nextState, task)
            }
        }
        if (state.phase == GuidedSyncPhase.SYNCING) {
            return state.copy(
                attemptId = state.attemptId + 1L,
                autoTriggeredAttemptId = null,
                phase = GuidedSyncPhase.CONNECTING,
                errorHost = null,
                statusDetail = "页面已刷新，正在重新连接${task.systemName}…"
            )
        }
        if (state.phase == GuidedSyncPhase.NEEDS_LOGIN || state.phase == GuidedSyncPhase.NETWORK_ERROR) {
            return state.copy(
                autoTriggeredAttemptId = null,
                phase = GuidedSyncPhase.CONNECTING,
                errorHost = null,
                statusDetail = "正在进入${task.systemName}…"
            )
        }
        return state
    }

    fun shouldAutoTriggerSync(
        state: GuidedSyncState,
        url: String?,
        isLoading: Boolean,
        networkErrorHost: String?,
        canSync: Boolean,
        task: GuidedPortalTask = GuidedPortalTask.SECOND_CLASS_ALL
    ): Boolean {
        if (!canSync || isLoading || networkErrorHost != null) return false
        val expectedOrigin = PortalSyncOrigin.forKind(task.syncKind) ?: return false
        if (PortalSyncOrigin.of(url) != expectedOrigin) return false
        if (task == GuidedPortalTask.ECARD_SYNC && !PortalSyncOrigin.isEcardBusinessPage(url)) return false
        if (task.isJwxtTask && PortalSyncOrigin.isJwxtLogin(url)) return false
        if (state.autoTriggeredAttemptId == state.attemptId) return false
        return state.phase == GuidedSyncPhase.CONNECTING || state.phase == GuidedSyncPhase.NEEDS_LOGIN
    }

    fun markAutoSyncStarted(
        state: GuidedSyncState,
        task: GuidedPortalTask = GuidedPortalTask.SECOND_CLASS_ALL
    ): GuidedSyncState =
        state.copy(
            autoTriggeredAttemptId = state.attemptId,
            phase = GuidedSyncPhase.SYNCING,
            errorHost = null,
            result = null,
            failureMessage = null,
            statusDetail = task.syncingDetail
        )

    fun onSyncCompleted(
        state: GuidedSyncState,
        resultAttemptId: Long,
        result: GuidedSecondClassResult
    ): GuidedSyncState {
        if (resultAttemptId != state.attemptId) return state
        return state.copy(
            phase = GuidedSyncPhase.RESULT,
            result = result,
            failureMessage = null,
            errorHost = null
        )
    }

    fun onSyncFailed(
        state: GuidedSyncState,
        resultAttemptId: Long,
        message: String
    ): GuidedSyncState {
        if (resultAttemptId != state.attemptId) return state
        return state.copy(
            phase = GuidedSyncPhase.FAILED,
            failureMessage = message,
            result = null
        )
    }

    fun onNetworkError(state: GuidedSyncState, host: String): GuidedSyncState =
        state.copy(
            phase = GuidedSyncPhase.NETWORK_ERROR,
            errorHost = host,
            failureMessage = null
        )

    fun startNewAttempt(
        state: GuidedSyncState,
        task: GuidedPortalTask = GuidedPortalTask.SECOND_CLASS_ALL
    ): GuidedSyncState =
        GuidedSyncState(
            attemptId = state.attemptId + 1L,
            autoTriggeredAttemptId = null,
            phase = GuidedSyncPhase.CONNECTING,
            manualWebMode = false,
            statusDetail = "正在重新连接${task.systemName}…"
        )

    fun toggleManualWebMode(state: GuidedSyncState, showWeb: Boolean): GuidedSyncState =
        state.copy(manualWebMode = showWeb)

    fun onManualBarAction(
        state: GuidedSyncState,
        task: GuidedPortalTask,
        actionKind: String
    ): GuidedSyncState =
        if (actionKind == task.syncKind) {
            markAutoSyncStarted(startNewAttempt(state, task), task)
        } else if (state.phase == GuidedSyncPhase.SYNCING) {
            startNewAttempt(state, task).copy(manualWebMode = true)
        } else {
            state.copy(manualWebMode = true)
        }

    fun buildSecondClassGuidedResult(
        parsed: ParsedSecondClassAll,
        batch: ScheduleRepository.SecondClassBatchSyncOutcome
    ): GuidedSecondClassResult {
        val summaryStatus = if (parsed.summary.status == SecondClassSyncStatus.FAILED || !batch.summaryApplied) {
            if (parsed.summary.status == SecondClassSyncStatus.EMPTY) SecondClassSyncStatus.EMPTY
            else SecondClassSyncStatus.FAILED
        } else {
            parsed.summary.status
        }
        val summaryDetail = when (summaryStatus) {
            SecondClassSyncStatus.COMPLETE, SecondClassSyncStatus.PARTIAL -> {
                val eff = SecondClassLogic.formatCredits(parsed.summary.data?.effectiveCreditsScaled)
                "已更新 · 有效 $eff 分"
            }
            SecondClassSyncStatus.EMPTY -> "学校页面无汇总数据"
            SecondClassSyncStatus.FAILED -> parsed.summary.errorMessage ?: "未能加载学分汇总"
        }
        val summaryPart = when (summaryStatus) {
            SecondClassSyncStatus.COMPLETE, SecondClassSyncStatus.PARTIAL -> {
                val eff = SecondClassLogic.formatCredits(parsed.summary.data?.effectiveCreditsScaled)
                "汇总 $eff 分"
            }
            SecondClassSyncStatus.EMPTY -> "汇总空"
            SecondClassSyncStatus.FAILED -> "汇总失败"
        }

        val recordsStatus = parsed.records.status
        val recordsTotal = parsed.records.data?.records?.size ?: 0
        val recordsAdded = batch.recordsOutcome?.addedCount ?: 0
        val recordsDetail = when (recordsStatus) {
            SecondClassSyncStatus.EMPTY -> "学校暂无已认定明细（0 条）"
            SecondClassSyncStatus.PARTIAL -> "已同步 $recordsTotal 条（列表分页未取全）"
            SecondClassSyncStatus.COMPLETE -> {
                if (recordsAdded > 0) "共 $recordsTotal 条，本次新增 $recordsAdded 条"
                else "共 $recordsTotal 条，已是最新"
            }
            SecondClassSyncStatus.FAILED -> parsed.records.errorMessage ?: "未能加载认定明细"
        }
        val recordsPart = when (recordsStatus) {
            SecondClassSyncStatus.EMPTY -> "明细 0 条"
            SecondClassSyncStatus.PARTIAL -> "明细 $recordsTotal 条(部分)"
            SecondClassSyncStatus.COMPLETE -> if (recordsAdded > 0) "明细 $recordsTotal 条(+$recordsAdded)" else "明细 $recordsTotal 条"
            SecondClassSyncStatus.FAILED -> "明细失败"
        }

        val activitiesStatus = parsed.activities.status
        val actsData = parsed.activities.data
        val actsCount = actsData?.activities?.size ?: 0
        val actsTimed = actsData?.detailMatchedCount ?: 0
        val actsResched = batch.activitiesOutcome?.rescheduledCount ?: 0
        val activitiesDetail = when (activitiesStatus) {
            SecondClassSyncStatus.EMPTY -> "暂无已报名活动（0 项）"
            SecondClassSyncStatus.PARTIAL -> buildString {
                append("已同步 $actsCount 项（列表未取全")
                if (actsTimed > 0) append("，含时间 $actsTimed 项")
                append("）")
            }
            SecondClassSyncStatus.COMPLETE -> buildString {
                append("共 $actsCount 项")
                if (actsTimed > 0) append(" · 含时间 $actsTimed 项")
                if (actsResched > 0) append(" · 改期 $actsResched 项")
            }
            SecondClassSyncStatus.FAILED -> parsed.activities.errorMessage ?: "未能加载报名活动"
        }
        val activitiesPart = when (activitiesStatus) {
            SecondClassSyncStatus.EMPTY -> "活动 0 项"
            SecondClassSyncStatus.PARTIAL -> if (actsTimed > 0) "活动 $actsCount 项(部分·含时间 $actsTimed)" else "活动 $actsCount 项(部分)"
            SecondClassSyncStatus.COMPLETE -> buildString {
                append("活动 $actsCount 项")
                if (actsTimed > 0) append("(含时间 $actsTimed)")
                if (actsResched > 0) append("·改期 $actsResched")
            }
            SecondClassSyncStatus.FAILED -> "活动失败"
        }

        val rows = listOf(
            GuidedSectionRow("学分汇总", summaryStatus, summaryDetail),
            GuidedSectionRow("认定明细", recordsStatus, recordsDetail),
            GuidedSectionRow("报名活动", activitiesStatus, activitiesDetail)
        )
        val allFailed = rows.all { it.status == SecondClassSyncStatus.FAILED }
        val allClean = rows.all { it.status == SecondClassSyncStatus.COMPLETE || it.status == SecondClassSyncStatus.EMPTY }
        val tone = when {
            allFailed -> GuidedResultTone.FAILED
            allClean -> GuidedResultTone.SUCCESS
            else -> GuidedResultTone.PARTIAL
        }
        val headline = when {
            tone == GuidedResultTone.FAILED -> "未能获取到第二课堂数据"
            batch.switchedAccount && tone == GuidedResultTone.SUCCESS -> "已切换账号并同步完成"
            batch.switchedAccount -> "已切换账号（部分同步）"
            tone == GuidedResultTone.SUCCESS -> "第二课堂同步完成"
            else -> "第二课堂部分同步完成"
        }
        val prefix = if (batch.switchedAccount) "已切换账号并同步：" else "二课同步："
        return GuidedSecondClassResult(
            tone = tone,
            headline = headline,
            switchedAccount = batch.switchedAccount,
            sections = rows,
            summaryMessage = "$prefix$summaryPart · $recordsPart · $activitiesPart"
        )
    }

    fun buildJwxtGuidedResult(
        headlineSuccess: String,
        headlinePartial: String,
        rows: List<GuidedSectionRow>
    ): GuidedSecondClassResult {
        val allFailed = rows.all { it.status == SecondClassSyncStatus.FAILED }
        val allClean = rows.all { it.status == SecondClassSyncStatus.COMPLETE || it.status == SecondClassSyncStatus.EMPTY }
        val tone = when {
            allFailed -> GuidedResultTone.FAILED
            allClean -> GuidedResultTone.SUCCESS
            else -> GuidedResultTone.PARTIAL
        }
        val headline = when (tone) {
            GuidedResultTone.SUCCESS -> headlineSuccess
            GuidedResultTone.PARTIAL -> headlinePartial
            GuidedResultTone.FAILED -> "未能获取到教务数据"
        }
        return GuidedSecondClassResult(
            tone = tone,
            headline = headline,
            switchedAccount = false,
            sections = rows,
            summaryMessage = rows.joinToString(" · ") { "${it.label}：${it.detail}" }
        )
    }

    fun buildEcardGuidedResult(summary: EcardSyncSummary): GuidedSecondClassResult {
        val balance = summary.outcome.updatedBalance
        val balanceRow = if (balance != null) {
            GuidedSectionRow("校园卡余额", SecondClassSyncStatus.COMPLETE, "¥${CampusLogic.formatMoney(balance)}")
        } else {
            GuidedSectionRow("校园卡余额", SecondClassSyncStatus.FAILED, "余额未更新")
        }

        fun billRow(label: String, status: EcardFetchStatus, added: Int? = null): GuidedSectionRow = when (status) {
            EcardFetchStatus.COMPLETE -> {
                val extra = if (added != null && added > 0) "（本次新增 $added 条）" else ""
                GuidedSectionRow(label, SecondClassSyncStatus.COMPLETE, "已查完$extra")
            }
            EcardFetchStatus.PARTIAL -> GuidedSectionRow(label, SecondClassSyncStatus.PARTIAL, "仅同步部分流水")
            EcardFetchStatus.SKIPPED -> GuidedSectionRow(label, SecondClassSyncStatus.EMPTY, "本次未查询", badgeOverride = "未查询")
            EcardFetchStatus.FAILED -> GuidedSectionRow(label, SecondClassSyncStatus.FAILED, "${label}查询失败")
        }

        val currentBillRow = billRow("本月流水", summary.sections.currentBills, summary.outcome.addedRecords)
        val prevBillRow = billRow("上月流水", summary.sections.previousBills)
        val elecRow = when (summary.sections.electricity) {
            EcardFetchStatus.COMPLETE -> {
                val kwh = CampusLogic.formatDecimal(summary.outcome.syncedElectricityKwh ?: 0.0)
                val room = summary.outcome.electricityRoomLabel?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                GuidedSectionRow("宿舍余电", SecondClassSyncStatus.COMPLETE, "余电 $kwh 度$room")
            }
            EcardFetchStatus.PARTIAL -> GuidedSectionRow("宿舍余电", SecondClassSyncStatus.PARTIAL, "仅同步部分余电信息")
            EcardFetchStatus.SKIPPED -> GuidedSectionRow("宿舍余电", SecondClassSyncStatus.EMPTY, "未绑定宿舍，已跳过", badgeOverride = "未绑定")
            EcardFetchStatus.FAILED -> GuidedSectionRow("宿舍余电", SecondClassSyncStatus.FAILED, "余电查询失败")
        }

        val rows = listOf(balanceRow, currentBillRow, prevBillRow, elecRow)
        val activeRows = rows.filter { it.badgeOverride != "未查询" && it.badgeOverride != "未绑定" }
        val allFailed = activeRows.isNotEmpty() && activeRows.all { it.status == SecondClassSyncStatus.FAILED }
        val allClean = rows.all { it.status == SecondClassSyncStatus.COMPLETE || it.status == SecondClassSyncStatus.EMPTY }
        val tone = when {
            allFailed -> GuidedResultTone.FAILED
            allClean -> GuidedResultTone.SUCCESS
            else -> GuidedResultTone.PARTIAL
        }
        val headline = when {
            tone == GuidedResultTone.FAILED -> "未能获取到校园卡数据"
            summary.outcome.accountSwitched && tone == GuidedResultTone.SUCCESS -> "已切换账号并同步完成"
            summary.outcome.accountSwitched -> "已切换账号（部分同步）"
            tone == GuidedResultTone.SUCCESS -> "校园卡同步完成"
            else -> "校园卡部分同步完成"
        }
        return GuidedSecondClassResult(
            tone = tone,
            headline = headline,
            switchedAccount = summary.outcome.accountSwitched,
            sections = rows,
            summaryMessage = summary.message()
        )
    }
}

@Composable
internal fun GuidedSecondClassOverlay(
    state: GuidedSyncState,
    landingStalled: Boolean,
    easyConnectInstalled: Boolean,
    onDone: () -> Unit,
    onRetry: () -> Unit,
    onSwitchToWeb: () -> Unit,
    onOpenEasyConnect: () -> Unit,
    onOpenWebVpnManual: () -> Unit,
    task: GuidedPortalTask = GuidedPortalTask.SECOND_CLASS_ALL,
    hasPendingSchedulePreview: Boolean = false,
    onOpenSchedulePreview: (() -> Unit)? = null,
    onOpenPortalRecovery: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                tonalElevation = 2.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GuidedStepIndicator(phase = state.phase, systemName = task.systemName)

                    when (state.phase) {
                        GuidedSyncPhase.CONNECTING, GuidedSyncPhase.SYNCING -> {
                            CircularProgressIndicator(modifier = Modifier.size(40.dp))
                            Text(
                                text = if (state.phase == GuidedSyncPhase.CONNECTING) "正在连接${task.systemName}" else task.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (landingStalled && state.phase == GuidedSyncPhase.CONNECTING) {
                                    "页面未自动跳转至${task.systemName}，可能存在学校公告或登录提示，可点击「重试」或「查看网页」。"
                                } else {
                                    state.statusDetail
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (landingStalled && state.phase == GuidedSyncPhase.CONNECTING) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(onClick = onRetry) { Text("重试") }
                                    OutlinedButton(onClick = onSwitchToWeb) { Text("查看网页") }
                                }
                            } else {
                                TextButton(onClick = onSwitchToWeb) { Text("查看原网页") }
                            }
                        }

                        GuidedSyncPhase.RESULT -> {
                            val res = state.result
                            if (res != null) {
                                val (icon, tint) = when (res.tone) {
                                    GuidedResultTone.SUCCESS -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.primary
                                    GuidedResultTone.PARTIAL -> Icons.Filled.Info to MaterialTheme.colorScheme.tertiary
                                    GuidedResultTone.FAILED -> Icons.Filled.ErrorOutline to MaterialTheme.colorScheme.error
                                }
                                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(44.dp))
                                Text(
                                    text = res.headline,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        res.sections.forEachIndexed { idx, row ->
                                            if (idx > 0) {
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                            }
                                            GuidedSectionResultRow(row)
                                        }
                                    }
                                }
                                if (hasPendingSchedulePreview && onOpenSchedulePreview != null) {
                                    Button(
                                        onClick = onOpenSchedulePreview,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("核对并导入课表")
                                    }
                                    OutlinedButton(
                                        onClick = onDone,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("完成返回")
                                    }
                                } else {
                                    Button(
                                        onClick = onDone,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("完成返回")
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = onRetry) { Text("再同步一次") }
                                    TextButton(onClick = onSwitchToWeb) { Text("查看网页") }
                                }
                            }
                        }

                        GuidedSyncPhase.FAILED -> {
                            Icon(
                                Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = "同步未完成",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = state.failureMessage ?: "未能完成同步，请重试或查看网页确认登录状态。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (task.usesPortalHop && onOpenPortalRecovery != null) {
                                Button(
                                    onClick = onOpenPortalRecovery,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(task.portalRecoveryButtonLabel)
                                }
                                OutlinedButton(
                                    onClick = onRetry,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("重试")
                                }
                            } else {
                                Button(
                                    onClick = onRetry,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("重试")
                                }
                            }
                            if (easyConnectInstalled) {
                                OutlinedButton(
                                    onClick = onOpenEasyConnect,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("打开 EasyConnect（返回后自动重试）")
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = onSwitchToWeb) { Text("查看网页") }
                                TextButton(onClick = onDone) { Text("关闭") }
                            }
                        }

                        GuidedSyncPhase.NETWORK_ERROR -> {
                            Icon(
                                Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = "无法连接${task.systemName}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            val hostLabel = state.errorHost?.takeIf { it.isNotBlank() } ?: task.hostLabel
                            Text(
                                text = "无法直连 $hostLabel：校外访问${task.systemName}需连接校园网或先开启 EasyConnect VPN，也可切到融合门户 / WebVPN 手动访问。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onRetry,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("重试")
                            }
                            if (easyConnectInstalled) {
                                OutlinedButton(
                                    onClick = onOpenEasyConnect,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("打开 EasyConnect（返回后自动重试）")
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextButton(onClick = onOpenWebVpnManual) { Text("试 WebVPN（手动）") }
                                TextButton(onClick = onSwitchToWeb) { Text("查看网页") }
                            }
                        }

                        GuidedSyncPhase.NEEDS_LOGIN -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun GuidedStepIndicator(phase: GuidedSyncPhase, systemName: String) {
    val activeStep = when (phase) {
        GuidedSyncPhase.CONNECTING, GuidedSyncPhase.NEEDS_LOGIN, GuidedSyncPhase.NETWORK_ERROR -> 0
        GuidedSyncPhase.SYNCING -> 1
        GuidedSyncPhase.RESULT, GuidedSyncPhase.FAILED -> 2
    }
    val steps = listOf("1. 连接$systemName", "2. 同步数据", "3. 完成")
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        steps.forEachIndexed { idx, label ->
            val highlighted = idx <= activeStep
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (idx == activeStep) FontWeight.SemiBold else FontWeight.Normal,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
    }
}

@Composable
private fun GuidedSectionResultRow(row: GuidedSectionRow) {
    val (badgeText, badgeBg, badgeFg) = when (row.status) {
        SecondClassSyncStatus.COMPLETE -> Triple(
            "已完成",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary
        )
        SecondClassSyncStatus.EMPTY -> Triple(
            "空列表",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        SecondClassSyncStatus.PARTIAL -> Triple(
            row.badgeOverride ?: "部分同步",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer
        )
        SecondClassSyncStatus.FAILED -> Triple(
            "失败",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                row.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            color = badgeBg,
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall,
                color = badgeFg,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
