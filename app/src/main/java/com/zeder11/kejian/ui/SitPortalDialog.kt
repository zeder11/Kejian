package com.zeder11.kejian.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.data.SitLoginVault
import com.zeder11.kejian.sit.ParsedPortalSchedule
import com.zeder11.kejian.sit.PortalSyncOrigin
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitJsScripts
import com.zeder11.kejian.sit.SitLoginPage
import com.zeder11.kejian.sit.SitPortalParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.coroutines.resume

@Serializable
private data class PortalMessage(val requestId: String, val kind: String, val payload: String, val isError: Boolean)

private data class PortalRequest(
    val id: String,
    val kind: String,
    val origin: String,
    val sessionEpoch: Long? = null,
    val guidedAttemptId: Long? = null
)

private const val PORTAL_MESSAGE_OBJECT = "KeJianPortalSync"

internal enum class PortalSyncAction(val kind: String, val label: String, val script: () -> String) {
    SCHEDULE("schedule", "同步课表", { SitJsScripts.fetchScheduleAsync }),
    EXAMS("exams", "同步考试", { SitJsScripts.fetchExamsAsync }),
    GRADES("grades", "同步成绩", { SitJsScripts.fetchGradesAsync }),
    ECARD("ecard", "同步余额与流水", { SitJsScripts.fetchEcardDataAsync(silent = false) }),
    SECOND_CLASS_ALL("second_class_all", "同步二课", { SitJsScripts.fetchSecondClassAllAsync })
}

@Composable
internal fun PortalSyncBar(
    url: String,
    canSync: Boolean,
    isLoading: Boolean,
    pageFailed: Boolean,
    onSync: (PortalSyncAction) -> Unit
) {
    val origin = PortalSyncOrigin.of(url)
    val ecardLoginPage = PortalSyncOrigin.isEcardLogin(url)
    val jwxtLoginPage = PortalSyncOrigin.isJwxtLogin(url)
    val pageReady = canSync && !isLoading && !pageFailed && !ecardLoginPage && !jwxtLoginPage
    val hint = when {
        !canSync -> "更新 Android System WebView 后可同步。"
        isLoading -> "页面加载完成后可同步。"
        pageFailed -> "页面加载失败，请刷新后再同步。"
        ecardLoginPage -> "重新从融合门户进入电子校园卡后可同步。"
        jwxtLoginPage -> "重新从融合门户进入正方教务后可同步。"
        origin == PortalSyncOrigin.forKind("second_class_all") -> "登录后点「同步二课」即可拉取学分与活动。"
        origin == PortalSyncOrigin.forKind("schedule") -> "同步余额请开「电子校园卡」，同步二课请开「学工系统」。"
        origin == PortalSyncOrigin.forKind("ecard") -> "同步课表/成绩请开「正方教务」，同步二课请开「学工系统」。"
        else -> "打开「正方教务」、「学工系统」或「电子校园卡」后可同步。"
    }
    val actions = remember(origin) {
        PortalSyncAction.entries.sortedBy { PortalSyncOrigin.forKind(it.kind) != origin }
    }
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider()
        Text(
            hint,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        key(origin) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                actions.forEach { action ->
                    OutlinedButton(
                        enabled = pageReady && origin == PortalSyncOrigin.forKind(action.kind),
                        onClick = { onSync(action) }
                    ) { Text(action.label) }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SitPortalDialog(
    initialUrl: String,
    recoverEcard: Boolean = false,
    guidedTask: GuidedPortalTask? = null,
    state: UiState,
    viewModel: AppViewModel,
    onDismiss: () -> Unit,
    message: (String) -> Unit,
    snackbarHostState: SnackbarHostState? = null
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val loginVault = remember(context) { SitLoginVault(context) }
    val latestState by rememberUpdatedState(state)
    val latestMessage by rememberUpdatedState(message)
    val latestViewModel by rememberUpdatedState(viewModel)
    val paymentCodeOnly = initialUrl == SitPortalUrls.ECARD_QRCODE
    val activeGuidedTask = if (paymentCodeOnly) null else guidedTask
    val isGuidedMode = activeGuidedTask != null
    var currentUrl by remember { mutableStateOf(initialUrl.ifBlank { "https://my.sit.edu.cn" }) }
    var urlInput by remember { mutableStateOf(currentUrl) }
    var pageTitle by remember { mutableStateOf("上应大服务入口") }
    var isLoading by remember { mutableStateOf(true) }
    var networkErrorHost by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var recoveryMode by remember { mutableStateOf(recoverEcard) }
    var recoveryResult by remember { mutableStateOf<String?>(null) }
    var retryOnResume by remember { mutableStateOf(false) }
    var loginConfigured by remember { mutableStateOf(false) }
    var fillingLogin by remember { mutableStateOf(false) }
    var loginFillHint by remember { mutableStateOf<String?>(null) }
    var showLoginSettings by remember { mutableStateOf(false) }

    var guidedState by remember(activeGuidedTask) {
        mutableStateOf(GuidedPortalSyncReducer.initialState(activeGuidedTask ?: GuidedPortalTask.SECOND_CLASS_ALL))
    }
    var guidedLandingStalled by remember { mutableStateOf(false) }
    var guidedDisposed by remember { mutableStateOf(false) }
    var guidedParsedSchedule by remember { mutableStateOf<ParsedPortalSchedule?>(null) }
    var pendingScheduleSemesterLabel by remember { mutableStateOf<String?>(null) }
    var activeGuidedJob by remember { mutableStateOf<Job?>(null) }
    val guidedOverlayVisible = isGuidedMode && GuidedPortalSyncReducer.shouldShowOverlay(guidedState)

    var pendingSchedule by remember { mutableStateOf<ParsedPortalSchedule?>(null) }
    val webViewHolder = remember { mutableStateOf<WebView?>(null) }
    var pendingAutoSync by remember { mutableStateOf<Runnable?>(null) }
    var pendingGuidedSync by remember { mutableStateOf<Runnable?>(null) }
    var lastAutoUrl by remember { mutableStateOf("") }
    var activeRequest by remember { mutableStateOf<PortalRequest?>(null) }
    val canSync = remember { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }
    val ecardLoginPage = PortalSyncOrigin.isEcardLogin(currentUrl)
    val isAuthLoginPage = !paymentCodeOnly && SitLoginPage.matches(currentUrl)

    LaunchedEffect(loginVault) { loginConfigured = loginVault.isConfigured() }

    LaunchedEffect(activeRequest, activeGuidedTask) {
        val request = activeRequest ?: return@LaunchedEffect
        val guidedRequestTask = activeGuidedTask?.takeIf {
            request.kind == it.syncKind && request.guidedAttemptId != null
        }
        val timeout = guidedRequestTask?.timeoutMs ?: when (request.kind) {
            "second_class_all" -> GuidedPortalTask.SECOND_CLASS_ALL.timeoutMs
            "jwxt_all" -> GuidedPortalTask.JWXT_ALL.timeoutMs
            "ecard" -> GuidedPortalTask.ECARD_SYNC.timeoutMs
            else -> 30_000L
        }
        delay(timeout)
        if (activeRequest != request) return@LaunchedEffect
        activeRequest = null
        if (guidedRequestTask != null && request.guidedAttemptId != null) {
            if (!guidedDisposed) {
                guidedState = GuidedPortalSyncReducer.onSyncFailed(
                    guidedState,
                    request.guidedAttemptId,
                    "同步超时，可点击「重试」或切到「查看网页」确认${guidedRequestTask.systemName}状态。"
                )
            }
        } else {
            if (recoveryMode && (request.kind == "ecard" || request.kind == "ecard_auto")) {
                recoveryResult = "同步超时。可在校园卡页面点「同步余额与流水」重试。"
            }
            if (request.kind != "ecard_auto") latestMessage("同步超时，请重试。")
        }
    }

    LaunchedEffect(activeGuidedTask, guidedState.phase, guidedState.attemptId) {
        val task = activeGuidedTask ?: return@LaunchedEffect
        if (guidedState.phase == GuidedSyncPhase.SYNCING) {
            val syncingAttemptId = guidedState.attemptId
            delay(task.timeoutMs + 3_000L)
            if (!guidedDisposed &&
                guidedState.attemptId == syncingAttemptId &&
                guidedState.phase == GuidedSyncPhase.SYNCING
            ) {
                activeRequest = null
                guidedState = GuidedPortalSyncReducer.onSyncFailed(
                    guidedState,
                    syncingAttemptId,
                    "同步超时，可点击「重试」或切到「查看网页」确认${task.systemName}状态。"
                )
            }
        }
    }

    LaunchedEffect(activeGuidedTask, guidedOverlayVisible, guidedState.phase, guidedState.attemptId, currentUrl, isLoading, networkErrorHost) {
        guidedLandingStalled = false
        val task = activeGuidedTask ?: return@LaunchedEffect
        val expectedOrigin = PortalSyncOrigin.forKind(task.syncKind)
        if (guidedOverlayVisible &&
            guidedState.phase == GuidedSyncPhase.CONNECTING &&
            !isLoading &&
            networkErrorHost == null &&
            PortalSyncOrigin.of(currentUrl) != expectedOrigin &&
            !SitLoginPage.matches(currentUrl)
        ) {
            if (task.usesPortalHop && GuidedPortalSyncReducer.isPortalHop(currentUrl)) {
                delay(6_000)
                if (!guidedDisposed &&
                    guidedState.phase == GuidedSyncPhase.CONNECTING &&
                    !isLoading &&
                    networkErrorHost == null &&
                    GuidedPortalSyncReducer.isPortalHop(currentUrl)
                ) {
                    guidedState = GuidedPortalSyncReducer.fallbackToManualPortalStep(guidedState, task)
                }
            } else {
                delay(8_000)
                if (!guidedDisposed &&
                    guidedState.phase == GuidedSyncPhase.CONNECTING &&
                    !isLoading &&
                    networkErrorHost == null &&
                    PortalSyncOrigin.of(currentUrl) != expectedOrigin
                ) {
                    guidedLandingStalled = true
                }
            }
        }
    }

    fun startSync(view: WebView, kind: String, script: String, guidedAttemptId: Long? = null) {
        fun failEarly(msg: String) {
            if (guidedAttemptId != null && isGuidedMode) {
                guidedState = GuidedPortalSyncReducer.onSyncFailed(guidedState, guidedAttemptId, msg)
            } else if (kind != "ecard_auto") {
                latestMessage(msg)
            }
        }
        if (!canSync) {
            failEarly(
                if (guidedAttemptId != null && isGuidedMode) "请更新 Android System WebView 后再同步。"
                else "请更新 Android System WebView 后再同步"
            )
            return
        }
        val expectedOrigin = PortalSyncOrigin.forKind(kind) ?: run {
            failEarly("不支持的同步类型")
            return
        }
        if (PortalSyncOrigin.isEcardLogin(view.url) ||
            (kind in setOf("schedule", "exams", "grades", "jwxt_all") && PortalSyncOrigin.isJwxtLogin(view.url))
        ) {
            failEarly(
                if (PortalSyncOrigin.isEcardLogin(view.url)) {
                    "电子校园卡需要重新登录，请从融合门户进入「业务系统 → 校园卡业务」后再同步。"
                } else {
                    "正方教务需要重新登录，请从融合门户进入「业务系统 → 教务系统」后再同步。"
                }
            )
            return
        }
        if (PortalSyncOrigin.of(view.url) != expectedOrigin || isLoading || networkErrorHost != null) {
            failEarly(
                when (kind) {
                    "ecard" -> "请先打开电子校园卡并完成登录"
                    "second_class_all" -> "请先打开学工系统「第二课堂」页面"
                    "second_class_summary" -> "请先打开学工系统「第二课堂学分情况」页面"
                    "second_class_records" -> "请先打开学工系统「认定明细」页面"
                    "campus_activities" -> "请先打开学工系统「已报名活动」页面"
                    else -> "请先打开正方教务页面"
                }
            )
            return
        }
        if (kind in setOf("second_class_all", "second_class_summary", "second_class_records", "campus_activities")) {
            val capturedUrl = view.url
            fun abortGuidedSyncIfStuck(reason: String? = null) {
                if (guidedAttemptId != null && !guidedDisposed &&
                    guidedState.attemptId == guidedAttemptId &&
                    guidedState.phase == GuidedSyncPhase.SYNCING
                ) {
                    guidedState = if (reason != null) {
                        GuidedPortalSyncReducer.onSyncFailed(guidedState, guidedAttemptId, reason)
                    } else {
                        guidedState.copy(phase = GuidedSyncPhase.CONNECTING, autoTriggeredAttemptId = null)
                    }
                }
            }
            scope.launch {
                val epoch = runCatching { latestViewModel.readSecondClassSyncEpoch() }.getOrNull() ?: run {
                    abortGuidedSyncIfStuck("读取本地同步状态失败，请重试")
                    return@launch
                }
                if (guidedDisposed) return@launch
                if (guidedAttemptId != null && guidedState.attemptId != guidedAttemptId) return@launch
                val currentView = webViewHolder.value ?: view
                if (currentView !== view ||
                    currentView.url != capturedUrl ||
                    PortalSyncOrigin.of(currentView.url) != expectedOrigin ||
                    isLoading ||
                    networkErrorHost != null
                ) {
                    abortGuidedSyncIfStuck()
                    return@launch
                }
                val request = PortalRequest(
                    id = UUID.randomUUID().toString(),
                    kind = kind,
                    origin = expectedOrigin,
                    sessionEpoch = epoch,
                    guidedAttemptId = guidedAttemptId
                )
                activeRequest = request
                if (kind == "second_class_all" && !guidedOverlayVisible) {
                    latestMessage("正在一键同步第二课堂（学分·明细·活动时间），请稍候…")
                }
                view.evaluateJavascript(SitJsScripts.withOriginCheckedMessage(script, request.id), null)
            }
            return
        }
        if (kind == "ecard" || kind == "ecard_auto") {
            val capturedUrl = view.url
            if (kind == "ecard") {
                pendingAutoSync?.let(view::removeCallbacks)
                pendingAutoSync = null
            }
            fun abortGuidedSyncIfStuck(reason: String? = null) {
                if (guidedAttemptId != null && !guidedDisposed &&
                    guidedState.attemptId == guidedAttemptId &&
                    guidedState.phase == GuidedSyncPhase.SYNCING
                ) {
                    guidedState = if (reason != null) {
                        GuidedPortalSyncReducer.onSyncFailed(guidedState, guidedAttemptId, reason)
                    } else {
                        guidedState.copy(phase = GuidedSyncPhase.CONNECTING, autoTriggeredAttemptId = null)
                    }
                }
            }
            scope.launch {
                val epoch = runCatching { latestViewModel.readEcardSessionEpoch() }.getOrNull() ?: run {
                    abortGuidedSyncIfStuck("读取校园卡会话状态失败，请重试")
                    return@launch
                }
                if (guidedDisposed) return@launch
                if (guidedAttemptId != null && guidedState.attemptId != guidedAttemptId) return@launch
                val inFlightKind = activeRequest?.kind
                if (inFlightKind != null && !(kind == "ecard" && inFlightKind == "ecard_auto")) {
                    abortGuidedSyncIfStuck()
                    return@launch
                }
                val currentView = webViewHolder.value ?: view
                if (currentView !== view ||
                    currentView.url != capturedUrl ||
                    PortalSyncOrigin.isEcardLogin(currentView.url) ||
                    PortalSyncOrigin.of(currentView.url) != expectedOrigin ||
                    isLoading ||
                    networkErrorHost != null
                ) {
                    abortGuidedSyncIfStuck()
                    return@launch
                }
                val request = PortalRequest(
                    id = UUID.randomUUID().toString(),
                    kind = kind,
                    origin = expectedOrigin,
                    sessionEpoch = epoch,
                    guidedAttemptId = guidedAttemptId
                )
                activeRequest = request
                if (recoveryMode && kind == "ecard_auto") recoveryResult = "正在同步校园卡…"
                view.evaluateJavascript(SitJsScripts.withOriginCheckedMessage(script, request.id), null)
            }
            return
        }
        val request = PortalRequest(
            id = UUID.randomUUID().toString(),
            kind = kind,
            origin = expectedOrigin,
            guidedAttemptId = guidedAttemptId
        )
        activeRequest = request
        view.evaluateJavascript(SitJsScripts.withOriginCheckedMessage(script, request.id), null)
    }

    fun scheduleEcardSync(view: WebView, url: String) {
        if (activeGuidedTask == GuidedPortalTask.ECARD_SYNC) return
        if (paymentCodeOnly && !recoveryMode) return
        if (!canSync || isLoading || networkErrorHost != null || !PortalSyncOrigin.isEcardBusinessPage(url) || url == lastAutoUrl) return
        if (recoveryMode && recoveryResult != null) return
        pendingAutoSync?.let { view.removeCallbacks(it) }
        lastAutoUrl = url
        val delayMs = if (paymentCodeOnly && recoveryMode) 600L else 1500L
        val runnable = Runnable {
            pendingAutoSync = null
            if (!guidedDisposed && webViewHolder.value === view && view.url == url && activeRequest == null) {
                startSync(view, "ecard_auto", SitJsScripts.fetchEcardDataAsync(silent = true))
            }
        }
        pendingAutoSync = runnable
        view.postDelayed(runnable, delayMs)
    }

    fun scheduleGuidedSync(view: WebView, url: String) {
        val task = activeGuidedTask ?: return
        if (!GuidedPortalSyncReducer.shouldAutoTriggerSync(guidedState, url, isLoading, networkErrorHost, canSync, task)) return
        pendingGuidedSync?.let { view.removeCallbacks(it) }
        val targetAttemptId = guidedState.attemptId
        val runnable = Runnable {
            pendingGuidedSync = null
            if (guidedDisposed || webViewHolder.value !== view) return@Runnable
            if (guidedState.attemptId != targetAttemptId || activeRequest != null) return@Runnable
            val liveUrl = view.url ?: url
            if (!GuidedPortalSyncReducer.shouldAutoTriggerSync(guidedState, liveUrl, isLoading, networkErrorHost, canSync, task)) {
                return@Runnable
            }
            guidedLandingStalled = false
            guidedState = GuidedPortalSyncReducer.markAutoSyncStarted(guidedState, task)
            startSync(view, task.syncKind, task.script(), guidedAttemptId = targetAttemptId)
        }
        pendingGuidedSync = runnable
        val delayMs = when {
            task == GuidedPortalTask.ECARD_SYNC -> 1_500L
            task.isJwxtTask -> 1_000L
            else -> 700L
        }
        view.postDelayed(runnable, delayMs)
    }

    fun navigateTo(raw: String) {
        val trimmed = raw.trim()
        val fixed = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            else -> "https://$trimmed"
        }
        isLoading = true
        networkErrorHost = null
        recoveryResult = null
        loginFillHint = null
        lastAutoUrl = ""
        urlInput = fixed
        currentUrl = fixed
        webViewHolder.value?.loadUrl(fixed)
    }

    fun cancelGuidedInFlight(view: WebView? = webViewHolder.value) {
        pendingGuidedSync?.let { view?.removeCallbacks(it) }
        pendingGuidedSync = null
        activeGuidedJob?.cancel()
        activeGuidedJob = null
        activeRequest = null
    }

    var recoveryGuard by remember(activeGuidedTask) { mutableStateOf(PortalRecoveryGuardState()) }

    fun ensurePortalWindowOpenPatched(view: WebView, url: String?) {
        if (isLoading || networkErrorHost != null) return
        if (!GuidedPortalSyncReducer.isPortalHop(url)) return
        view.evaluateJavascript(SitJsScripts.patchPortalWindowOpen, null)
    }

    fun maybeAutoHopPortal(view: WebView, url: String?) {
        val task = activeGuidedTask ?: return
        if (!task.usesPortalHop) return
        ensurePortalWindowOpenPatched(view, url)
        if (isLoading || networkErrorHost != null) return
        if (!GuidedPortalSyncReducer.isPortalHop(url)) return
        val hopScript = task.portalHopScript() ?: return
        if (guidedOverlayVisible && guidedState.phase == GuidedSyncPhase.CONNECTING && !recoveryGuard.recoveredInRun) {
            view.evaluateJavascript(hopScript, null)
        }
    }

    fun openPortalRecoveryManually(view: WebView? = webViewHolder.value) {
        val task = activeGuidedTask ?: return
        if (!task.usesPortalHop) return
        cancelGuidedInFlight(view)
        recoveryGuard = PortalRecoveryGuardState(recoveredInRun = true, pendingLoginRecoveryActive = false)
        guidedLandingStalled = false
        guidedState = GuidedPortalSyncReducer.fallbackToManualPortalStep(
            GuidedPortalSyncReducer.startNewAttempt(guidedState, task),
            task
        )
        if (!GuidedPortalSyncReducer.isPortalHop(currentUrl)) {
            navigateTo(SitPortalUrls.EPORTAL_HOME)
        }
    }

    fun tryAutoRecoverViaPortal(
        view: WebView? = webViewHolder.value,
        triggerUrl: String? = null,
        failureMessage: String,
        attemptId: Long? = null
    ): Boolean {
        val task = activeGuidedTask ?: return false
        if (!task.usesPortalHop) return false
        val isLoginTrigger = PortalSyncOrigin.isEcardLogin(triggerUrl) || PortalSyncOrigin.isJwxtLogin(triggerUrl)
        val (nextGuard, decision) = if (isLoginTrigger) {
            GuidedPortalSyncReducer.decideSubsystemLoginRecovery(recoveryGuard)
        } else {
            GuidedPortalSyncReducer.decideApiAuthRecovery(recoveryGuard)
        }
        if (decision == PortalRecoveryDecision.IGNORE_DUPLICATE) {
            return true
        }
        recoveryGuard = nextGuard
        if (isLoginTrigger) {
            view?.stopLoading()
        }
        val cleanFailure = GuidedPortalSyncReducer.stripJwxtAuthPrefix(failureMessage)
        if (decision == PortalRecoveryDecision.FAIL_ALREADY_RECOVERED) {
            cancelGuidedInFlight(view)
            isLoading = false
            guidedState = GuidedPortalSyncReducer.onSyncFailed(
                guidedState,
                attemptId ?: guidedState.attemptId,
                cleanFailure
            )
            return false
        }
        cancelGuidedInFlight(view)
        guidedState = GuidedPortalSyncReducer.fallbackToManualPortalStep(guidedState, task)
        val effectiveUrl = triggerUrl ?: currentUrl
        if (!GuidedPortalSyncReducer.isPortalHop(effectiveUrl)) {
            navigateTo(SitPortalUrls.EPORTAL_HOME)
        }
        return true
    }

    fun retryGuidedTask() {
        val task = activeGuidedTask ?: return
        cancelGuidedInFlight()
        recoveryGuard = PortalRecoveryGuardState()
        guidedLandingStalled = false
        guidedParsedSchedule = null
        pendingSchedule = null
        pendingScheduleSemesterLabel = null
        guidedState = GuidedPortalSyncReducer.startNewAttempt(guidedState, task)
        navigateTo(task.entryUrl)
    }

    LaunchedEffect(
        activeGuidedTask,
        guidedOverlayVisible,
        guidedState.phase,
        guidedState.attemptId,
        guidedState.autoTriggeredAttemptId,
        currentUrl,
        isLoading,
        networkErrorHost
    ) {
        val task = activeGuidedTask ?: return@LaunchedEffect
        val wv = webViewHolder.value ?: return@LaunchedEffect
        if (!guidedOverlayVisible ||
            isLoading ||
            networkErrorHost != null ||
            guidedState.phase != GuidedSyncPhase.CONNECTING ||
            activeRequest != null ||
            pendingGuidedSync != null
        ) {
            return@LaunchedEffect
        }
        val liveUrl = wv.url ?: currentUrl
        if (GuidedPortalSyncReducer.shouldAutoTriggerSync(guidedState, liveUrl, isLoading, networkErrorHost, canSync, task)) {
            scheduleGuidedSync(wv, liveUrl)
        } else if (task.usesPortalHop && GuidedPortalSyncReducer.isPortalHop(liveUrl)) {
            maybeAutoHopPortal(wv, liveUrl)
        }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                (retryOnResume || (recoveryMode && networkErrorHost != null))) {
                retryOnResume = false
                if (isGuidedMode) {
                    retryGuidedTask()
                } else {
                    val retryUrl = if (PortalSyncOrigin.isEcardLogin(currentUrl)) SitPortalUrls.ECARD_RECOVERY_PORTAL else currentUrl
                    navigateTo(retryUrl)
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun fillSavedLoginCredentials() {
        val view = webViewHolder.value ?: return
        if (!SitLoginPage.matches(view.url) || isLoading || fillingLogin) return
        fillingLogin = true
        scope.launch {
            try {
                val credentials = loginVault.read()
                if (credentials == null) {
                    loginConfigured = false
                    loginFillHint = "请先在「设置已保存账号」录入，或直接用系统密码填充。"
                } else if (view == webViewHolder.value && SitLoginPage.matches(view.url) && !isLoading) {
                    val result = withTimeoutOrNull(5_000) {
                        suspendCancellableCoroutine<String?> { continuation ->
                            val script = SitLoginPage.fillScript(credentials.account, credentials.password, submit = false)
                            view.evaluateJavascript(script) { value ->
                                if (continuation.isActive) continuation.resume(value)
                            }
                        }
                    }
                    loginFillHint = when (result) {
                        "\"filled\"" -> "已填入账号和密码，请在学校页面点「登录」。"
                        "\"filled_needs_verification\"" -> "已填入账号和密码，请输入验证码后点登录。"
                        "\"kept_existing\"" -> "网页已有输入，已保留当前内容。"
                        null -> "未能读取操作结果，请在学校页面操作。"
                        else -> "未识别到学校登录框，请手动或用系统密码填写。"
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                loginFillHint = "无法读取本机账号，请在学校页面手动登录。"
            } finally {
                fillingLogin = false
            }
        }
    }

    val bookmarks = remember(state.campusProfile) {
        buildList {
            add("融合门户" to SitPortalUrls.EPORTAL_HOME)
            add("正方教务" to SitPortalUrls.JWXT_HOME)
            add("学工系统" to SitPortalUrls.XGXT_HOME)
            add("电子校园卡" to SitPortalUrls.ECARD_BILLS)
            add("付款码" to SitPortalUrls.ECARD_QRCODE)
            add("充电费" to SitPortalUrls.ECARD_ELEC)
            add("统一认证" to SitLoginPage.URL)
            val cardUrl = state.campusProfile.campusCardPortalUrl.trim()
            if (cardUrl.isNotBlank() && cardUrl !in setOf(
                    SitPortalUrls.EPORTAL_HOME, "${SitPortalUrls.EPORTAL_HOME}/",
                    SitPortalUrls.ECARD_BILLS, SitPortalUrls.ECARD_QRCODE,
                    "https://portal.sit.edu.cn/", "https://myportal.sit.edu.cn", "https://myportal.sit.edu.cn/"
                )
            ) {
                add("自定义卡页" to cardUrl)
            }
        }
    }

    val needsHighBrightness = PortalSyncOrigin.of(currentUrl) == PortalSyncOrigin.forKind("ecard") &&
        (currentUrl.contains("qrcode") || currentUrl.contains("payCode"))
    DisposableEffect(context, needsHighBrightness) {
        val window = (context as? Activity)?.window
        val original = window?.attributes?.screenBrightness ?: -1f
        if (window != null && needsHighBrightness) {
            window.attributes = window.attributes.apply { screenBrightness = 0.92f }
        }
        onDispose {
            if (window != null) {
                window.attributes = window.attributes.apply { screenBrightness = original }
            }
        }
    }

    BackHandler {
        if (guidedOverlayVisible) {
            onDismiss()
        } else {
            val wv = webViewHolder.value
            if (wv != null && wv.canGoBack()) {
                wv.goBack()
            } else {
                onDismiss()
            }
        }
    }

    Surface(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "关闭网页") }
                    if (!guidedOverlayVisible) {
                        IconButton(onClick = { webViewHolder.value?.goBack() }, enabled = canGoBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "后退")
                        }
                    }
                    val authHostSubtitle = remember(currentUrl, isAuthLoginPage) {
                        if (!isAuthLoginPage) {
                            currentUrl
                        } else {
                            runCatching {
                                val uri = Uri.parse(currentUrl)
                                "${uri.host.orEmpty()}${uri.path.orEmpty()}"
                            }.getOrDefault("authserver.sit.edu.cn/authserver/login")
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                paymentCodeOnly -> "校园卡付款码"
                                isAuthLoginPage -> "统一身份认证"
                                activeGuidedTask != null && !guidedState.manualWebMode -> activeGuidedTask.title
                                else -> pageTitle
                            },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!paymentCodeOnly && !guidedOverlayVisible) {
                            Text(
                                authHostSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (isGuidedMode) {
                        TextButton(
                            onClick = {
                                val nextShowWeb = !guidedState.manualWebMode
                                if (nextShowWeb) {
                                    recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
                                }
                                guidedState = GuidedPortalSyncReducer.toggleManualWebMode(
                                    guidedState,
                                    showWeb = nextShowWeb
                                )
                            }
                        ) {
                            Text(if (guidedState.manualWebMode) "返回引导" else "查看网页")
                        }
                    }
                    if (!guidedOverlayVisible) {
                        IconButton(onClick = {
                            networkErrorHost = null
                            lastAutoUrl = ""
                            loginFillHint = null
                            if (ecardLoginPage) {
                                recoveryMode = true
                                navigateTo(SitPortalUrls.ECARD_RECOVERY_PORTAL)
                            } else {
                                webViewHolder.value?.reload()
                            }
                        }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "刷新页面")
                        }
                    }
                }

                if (isLoading && !guidedOverlayVisible) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }

                if (!paymentCodeOnly && !isAuthLoginPage && !guidedOverlayVisible) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = urlInput,
                                onValueChange = { urlInput = it },
                                singleLine = true,
                                placeholder = { Text("输入学校门户或教务链接") },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { navigateTo(urlInput) }),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { navigateTo(urlInput) }) { Text("前往") }
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            bookmarks.forEach { (label, url) ->
                                FilterChip(
                                    selected = currentUrl.startsWith(url),
                                    onClick = { navigateTo(url) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }

                if (activeGuidedTask?.usesPortalHop == true &&
                    !guidedOverlayVisible &&
                    guidedState.phase == GuidedSyncPhase.NEEDS_LOGIN &&
                    !isAuthLoginPage &&
                    networkErrorHost == null
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            activeGuidedTask.authHint,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }

                if (recoveryMode && !ecardLoginPage && !isAuthLoginPage && networkErrorHost == null && !guidedOverlayVisible) {
                    if (paymentCodeOnly && !isLoading && PortalSyncOrigin.isEcardBusinessPage(currentUrl)) {
                        TextButton(
                            onClick = {
                                recoveryMode = false
                                navigateTo(SitPortalUrls.ECARD_QRCODE)
                            },
                            modifier = Modifier.align(Alignment.End).padding(horizontal = 12.dp)
                        ) { Text("返回付款码") }
                    } else {
                        Text(
                            recoveryResult ?: when {
                                paymentCodeOnly -> "请从融合门户进入「业务系统 → 校园卡业务」（或首页消费详情）。"
                                else -> "请从融合门户进入「业务系统 → 校园卡业务」（或首页消费详情），可用后自动同步。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                if (isAuthLoginPage && !isLoading && networkErrorHost == null && !guidedOverlayVisible) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (loginConfigured) {
                                OutlinedButton(onClick = { fillSavedLoginCredentials() }, enabled = !fillingLogin) {
                                    Text("填入已保存账号")
                                }
                                TextButton(onClick = { showLoginSettings = true }, enabled = !fillingLogin) {
                                    Text("修改账号")
                                }
                            } else {
                                TextButton(onClick = { showLoginSettings = true }) {
                                    Text("设置已保存账号（可选）")
                                }
                            }
                        }
                        val authHint = loginFillHint ?: when {
                            activeGuidedTask != null -> activeGuidedTask.authHint
                            recoveryMode -> "完成统一认证后进入「业务系统 → 校园卡业务」将自动同步。"
                            !loginConfigured -> "可直接用系统密码填充，或在网页登录。"
                            else -> null
                        }
                        authHint?.let { text ->
                            Text(
                                text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                }

                if ((ecardLoginPage || networkErrorHost != null) && !guidedOverlayVisible) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val isPublicEcard = networkErrorHost.equals("ecard.sit.edu.cn", ignoreCase = true)
                            Text(
                                if (ecardLoginPage) {
                                    "电子校园卡需要重新登录。请先连接校园网或 EasyConnect，再点「前往融合门户」，进入「业务系统 → 校园卡业务」。"
                                } else if (paymentCodeOnly && isPublicEcard) {
                                    "暂时无法加载学校付款码。请检查网络后刷新，或连接校园网 / EasyConnect 后从「业务系统 → 校园卡业务」重新进入校园卡。"
                                } else if (isPublicEcard) {
                                    "无法访问 ${networkErrorHost}：电子校园卡页面正常情况下无需校内 VPN，请检查设备网络或代理设置后点击刷新重试。"
                                } else {
                                    "无法直连 ${networkErrorHost}：上应大教务/学工等校内服务需连接校园网或开启 EasyConnect VPN，也可先尝试「融合门户 / WebVPN」。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (isPublicEcard && !ecardLoginPage && !paymentCodeOnly) {
                                    OutlinedButton(onClick = { networkErrorHost = null; webViewHolder.value?.reload() }) {
                                        Text("刷新重试")
                                    }
                                }
                                OutlinedButton(onClick = {
                                    if (ecardLoginPage || paymentCodeOnly) recoveryMode = true
                                    navigateTo(if (recoveryMode) SitPortalUrls.ECARD_RECOVERY_PORTAL else SitPortalUrls.EPORTAL_HOME)
                                }) {
                                    Text(if (ecardLoginPage || paymentCodeOnly) "前往融合门户" else "试 WebVPN (my.sit)")
                                }
                                if ((paymentCodeOnly || ecardLoginPage || !isPublicEcard) &&
                                    ExternalAppHelper.isInstalled(context, ExternalAppHelper.PKG_EASYCONNECT)
                                ) {
                                    OutlinedButton(onClick = {
                                        if (ecardLoginPage) recoveryMode = true
                                        retryOnResume = recoveryMode || paymentCodeOnly
                                        if (!ExternalAppHelper.launchPackage(context, ExternalAppHelper.PKG_EASYCONNECT)) {
                                            retryOnResume = false
                                            latestMessage("未能打开 EasyConnect。")
                                        }
                                    }) {
                                        Text("打开 EasyConnect")
                                    }
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            val onPortalResult: (String, String, Long?, Long?) -> Unit = { kind, payload, requestSessionEpoch, requestGuidedAttemptId ->
                                when (kind) {
                                    "schedule" -> {
                                        val parsed = SitPortalParser.parseZhengfangScheduleJson(payload, latestState.settings)
                                        if (isGuidedMode && requestGuidedAttemptId != null) {
                                            if (!guidedDisposed && guidedState.attemptId == requestGuidedAttemptId) {
                                                parsed.onSuccess { sched ->
                                                    guidedParsedSchedule = sched
                                                    pendingSchedule = sched
                                                    val totalFound = sched.courses.size + sched.onlineCandidates.size
                                                    guidedState = GuidedPortalSyncReducer.onSyncCompleted(
                                                        guidedState,
                                                        requestGuidedAttemptId,
                                                        GuidedPortalSyncReducer.buildJwxtGuidedResult(
                                                            headlineSuccess = "教务课表已获取",
                                                            headlinePartial = "请核对并导入教务课表",
                                                            rows = listOf(
                                                                GuidedSectionRow(
                                                                    label = "教务课表",
                                                                    status = SecondClassSyncStatus.PARTIAL,
                                                                    detail = "已识别 $totalFound 门课（${sched.sessions.size} 个时段），待核对导入",
                                                                    badgeOverride = "待核对"
                                                                )
                                                            )
                                                        )
                                                    )
                                                }.onFailure { err ->
                                                    val rawMsg = err.message ?: "未能识别教务课表，请重试或切到「查看网页」进入个人课表页"
                                                    val msg = GuidedPortalSyncReducer.stripJwxtAuthPrefix(rawMsg)
                                                    if (activeGuidedTask?.isJwxtTask == true && GuidedPortalSyncReducer.isJwxtAuthErrorMessage(rawMsg)) {
                                                        tryAutoRecoverViaPortal(
                                                            view = webViewHolder.value,
                                                            triggerUrl = currentUrl,
                                                            failureMessage = msg,
                                                            attemptId = requestGuidedAttemptId
                                                        )
                                                        return@onFailure
                                                    }
                                                    guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                        guidedState,
                                                        requestGuidedAttemptId,
                                                        msg
                                                    )
                                                }
                                            }
                                        } else {
                                            parsed.onSuccess { pendingSchedule = it }
                                                .onFailure { latestMessage(GuidedPortalSyncReducer.stripJwxtAuthPrefix(it.message ?: "未能识别教务课表，请先进入个人课表页")) }
                                        }
                                    }
                                    "exams" -> {
                                        val examsPartial = SitPortalParser.hasMoreZhengfangPages(payload)
                                        val partialNote = if (examsPartial) "（接口存在后续页）" else ""
                                        if (examsPartial && SitPortalParser.isRawItemArrayEmpty(payload)) {
                                            latestMessage("考试数据未完整返回（接口存在后续页），请重试")
                                        } else {
                                            val parsed = SitPortalParser.parseZhengfangExamsJson(payload, latestState.courses)
                                            parsed.onSuccess { list ->
                                                scope.launch {
                                                    latestViewModel.importPortalExams(list).onSuccess { mergeRes ->
                                                        val msg = when {
                                                            mergeRes.addedCount > 0 && mergeRes.updatedCount > 0 ->
                                                                "已导入 ${mergeRes.addedCount} 场新考试并更新 ${mergeRes.updatedCount} 场安排$partialNote"
                                                            mergeRes.addedCount > 0 ->
                                                                "已导入 ${mergeRes.addedCount} 场新考试并更新提醒$partialNote"
                                                            mergeRes.updatedCount > 0 ->
                                                                "已更新 ${mergeRes.updatedCount} 场考试安排（匹配 ${list.size} 场）$partialNote"
                                                            examsPartial ->
                                                                "仅核对到 ${list.size} 场考试（接口存在后续页）"
                                                            else -> "考试安排已是最新（匹配 ${list.size} 场）"
                                                        }
                                                        latestMessage(msg)
                                                    }.onFailure { err ->
                                                        latestMessage(err.message ?: "写入考试安排失败，请重试")
                                                    }
                                                }
                                            }.onFailure { latestMessage(GuidedPortalSyncReducer.stripJwxtAuthPrefix(it.message ?: "未识别到考试数据，请先进入考试查询页")) }
                                        }
                                    }
                                    "grades" -> {
                                        val gradesPartial = SitPortalParser.hasMoreZhengfangPages(payload)
                                        val partialNote = if (gradesPartial) "（接口存在后续页）" else ""
                                        if (isGuidedMode && requestGuidedAttemptId != null && SitPortalParser.isExplicitEmptyItems(payload)) {
                                            if (!guidedDisposed && guidedState.attemptId == requestGuidedAttemptId) {
                                                guidedState = GuidedPortalSyncReducer.onSyncCompleted(
                                                    guidedState,
                                                    requestGuidedAttemptId,
                                                    GuidedPortalSyncReducer.buildJwxtGuidedResult(
                                                        headlineSuccess = "教务成绩同步完成",
                                                        headlinePartial = "教务成绩部分同步完成",
                                                        rows = listOf(
                                                            GuidedSectionRow(
                                                                label = "教务成绩",
                                                                status = SecondClassSyncStatus.EMPTY,
                                                                detail = "暂无成绩记录（0 条）"
                                                            )
                                                        )
                                                    )
                                                )
                                            }
                                        } else {
                                            val parsed = if (gradesPartial && SitPortalParser.isRawItemArrayEmpty(payload)) {
                                                Result.failure(IllegalStateException("成绩数据未完整返回（接口存在后续页），请重试"))
                                            } else {
                                                SitPortalParser.parseZhengfangGradesJson(payload)
                                            }
                                            if (isGuidedMode && requestGuidedAttemptId != null) {
                                                parsed.onSuccess { list ->
                                                    activeGuidedJob?.cancel()
                                                    activeGuidedJob = scope.launch {
                                                        if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@launch
                                                        val res = latestViewModel.importPortalGrades(list)
                                                        if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@launch
                                                        res.onSuccess { count ->
                                                            val status = when {
                                                                gradesPartial -> SecondClassSyncStatus.PARTIAL
                                                                count > 0 -> SecondClassSyncStatus.COMPLETE
                                                                else -> SecondClassSyncStatus.EMPTY
                                                            }
                                                            guidedState = GuidedPortalSyncReducer.onSyncCompleted(
                                                                guidedState,
                                                                requestGuidedAttemptId,
                                                                GuidedPortalSyncReducer.buildJwxtGuidedResult(
                                                                    headlineSuccess = "教务成绩同步完成",
                                                                    headlinePartial = "教务成绩部分同步完成",
                                                                    rows = listOf(
                                                                        GuidedSectionRow(
                                                                            label = "教务成绩",
                                                                            status = status,
                                                                            detail = if (count > 0) "已同步 $count 条成绩并更新绩点$partialNote" else "暂无成绩记录（0 条）"
                                                                        )
                                                                    )
                                                                )
                                                            )
                                                        }.onFailure { err ->
                                                            guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                                guidedState,
                                                                requestGuidedAttemptId,
                                                                err.message ?: "写入成绩数据失败，请重试"
                                                            )
                                                        }
                                                    }
                                                }.onFailure { err ->
                                                    if (!guidedDisposed && guidedState.attemptId == requestGuidedAttemptId) {
                                                        val rawMsg = err.message ?: "未识别到成绩表，请重试或切到「查看网页」"
                                                        val msg = GuidedPortalSyncReducer.stripJwxtAuthPrefix(rawMsg)
                                                        if (activeGuidedTask?.isJwxtTask == true && GuidedPortalSyncReducer.isJwxtAuthErrorMessage(rawMsg)) {
                                                            tryAutoRecoverViaPortal(
                                                                view = webViewHolder.value,
                                                                triggerUrl = currentUrl,
                                                                failureMessage = msg,
                                                                attemptId = requestGuidedAttemptId
                                                            )
                                                            return@onFailure
                                                        }
                                                        guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                            guidedState,
                                                            requestGuidedAttemptId,
                                                            msg
                                                        )
                                                    }
                                                }
                                            } else {
                                                parsed.onSuccess { list ->
                                                    scope.launch {
                                                        latestViewModel.importPortalGrades(list).onSuccess { count ->
                                                            latestMessage("已同步 $count 条成绩并更新绩点$partialNote")
                                                        }.onFailure { err ->
                                                            latestMessage(err.message ?: "写入成绩数据失败，请重试")
                                                        }
                                                    }
                                                }.onFailure { latestMessage(GuidedPortalSyncReducer.stripJwxtAuthPrefix(it.message ?: "未识别到成绩表，请先进入成绩查询页")) }
                                            }
                                        }
                                    }
                                    "jwxt_all" -> {
                                        val parsedAll = SitPortalParser.parseJwxtAllJson(payload, latestState.settings, latestState.courses)
                                        parsedAll.onFailure { err ->
                                            val rawMsg = err.message ?: "一键同步教务失败，请确认已登录正方教务后重试"
                                            val msg = GuidedPortalSyncReducer.stripJwxtAuthPrefix(rawMsg)
                                            if (isGuidedMode && requestGuidedAttemptId != null) {
                                                if (!guidedDisposed && guidedState.attemptId == requestGuidedAttemptId) {
                                                    if (activeGuidedTask?.isJwxtTask == true && GuidedPortalSyncReducer.isJwxtAllFailureAuthError(rawMsg)) {
                                                        tryAutoRecoverViaPortal(
                                                            view = webViewHolder.value,
                                                            triggerUrl = currentUrl,
                                                            failureMessage = msg,
                                                            attemptId = requestGuidedAttemptId
                                                        )
                                                        return@onFailure
                                                    }
                                                    guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                        guidedState,
                                                        requestGuidedAttemptId,
                                                        msg
                                                    )
                                                }
                                            } else {
                                                latestMessage(msg)
                                            }
                                        }.onSuccess { bundle ->
                                            if (isGuidedMode && requestGuidedAttemptId != null &&
                                                activeGuidedTask?.isJwxtTask == true &&
                                                GuidedPortalSyncReducer.isAllJwxtSectionsAuthFailed(bundle)
                                            ) {
                                                if (!guidedDisposed && guidedState.attemptId == requestGuidedAttemptId) {
                                                    tryAutoRecoverViaPortal(
                                                        view = webViewHolder.value,
                                                        triggerUrl = currentUrl,
                                                        failureMessage = "正方教务认证已失效，请从融合门户点击「业务系统 → 教务系统」重新进入。",
                                                        attemptId = requestGuidedAttemptId
                                                    )
                                                }
                                                return@onSuccess
                                            }
                                            activeGuidedJob?.cancel()
                                            activeGuidedJob = scope.launch {
                                                if (isGuidedMode && requestGuidedAttemptId != null &&
                                                    (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId)
                                                ) {
                                                    return@launch
                                                }
                                                val semesterSuffix = bundle.queriedSemesterLabel.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                                                val parsedSched = bundle.schedule.getOrNull()
                                                val scheduleRow = bundle.schedule.fold(
                                                    onSuccess = { sched ->
                                                        val totalFound = sched.courses.size + sched.onlineCandidates.size
                                                        GuidedSectionRow(
                                                            label = "教务课表",
                                                            status = SecondClassSyncStatus.PARTIAL,
                                                            detail = "已识别 $totalFound 门课$semesterSuffix，待核对导入",
                                                            badgeOverride = "待核对"
                                                        )
                                                    },
                                                    onFailure = { err ->
                                                        GuidedSectionRow(
                                                            label = "教务课表",
                                                            status = SecondClassSyncStatus.FAILED,
                                                            detail = err.message?.let(GuidedPortalSyncReducer::stripJwxtAuthPrefix) ?: "未能识别教务课表"
                                                        )
                                                    }
                                                )
                                                val examRow = bundle.exams.fold(
                                                    onSuccess = { list ->
                                                        if (isGuidedMode && requestGuidedAttemptId != null &&
                                                            (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId)
                                                        ) {
                                                            return@launch
                                                        }
                                                        if (list.isEmpty()) {
                                                            GuidedSectionRow("考试安排", SecondClassSyncStatus.EMPTY, "暂无考试安排（0 场）")
                                                        } else {
                                                            latestViewModel.importPortalExams(list).fold(
                                                                onSuccess = { mergeRes ->
                                                                    val partialNote = if (bundle.examsPartial) "（接口存在后续页）" else ""
                                                                    val detail = when {
                                                                        mergeRes.addedCount > 0 && mergeRes.updatedCount > 0 ->
                                                                            "共 ${list.size} 场，新增 ${mergeRes.addedCount} 场、更新 ${mergeRes.updatedCount} 场"
                                                                        mergeRes.addedCount > 0 ->
                                                                            "共 ${list.size} 场，新增 ${mergeRes.addedCount} 场并更新提醒"
                                                                        mergeRes.updatedCount > 0 ->
                                                                            "共 ${list.size} 场，更新 ${mergeRes.updatedCount} 场考试信息"
                                                                        else -> "共 ${list.size} 场，已是最新"
                                                                    }
                                                                    GuidedSectionRow(
                                                                        "考试安排",
                                                                        if (bundle.examsPartial) SecondClassSyncStatus.PARTIAL else SecondClassSyncStatus.COMPLETE,
                                                                        detail + partialNote
                                                                    )
                                                                },
                                                                onFailure = { err ->
                                                                    GuidedSectionRow("考试安排", SecondClassSyncStatus.FAILED, err.message ?: "写入考试安排失败")
                                                                }
                                                            )
                                                        }
                                                    },
                                                    onFailure = { err ->
                                                        GuidedSectionRow("考试安排", SecondClassSyncStatus.FAILED, err.message?.let(GuidedPortalSyncReducer::stripJwxtAuthPrefix) ?: "未能获取考试安排")
                                                    }
                                                )
                                                val gradeRow = bundle.grades.fold(
                                                    onSuccess = { list ->
                                                        if (isGuidedMode && requestGuidedAttemptId != null &&
                                                            (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId)
                                                        ) {
                                                            return@launch
                                                        }
                                                        if (list.isEmpty()) {
                                                            GuidedSectionRow("教务成绩", SecondClassSyncStatus.EMPTY, "暂无成绩记录（0 条）")
                                                        } else {
                                                            latestViewModel.importPortalGrades(list).fold(
                                                                onSuccess = { count ->
                                                                    val partialNote = if (bundle.gradesPartial) "（接口存在后续页）" else ""
                                                                    GuidedSectionRow(
                                                                        "教务成绩",
                                                                        if (bundle.gradesPartial) SecondClassSyncStatus.PARTIAL else SecondClassSyncStatus.COMPLETE,
                                                                        "已同步 $count 条成绩并更新绩点$partialNote"
                                                                    )
                                                                },
                                                                onFailure = { err ->
                                                                    GuidedSectionRow("教务成绩", SecondClassSyncStatus.FAILED, err.message ?: "写入成绩失败")
                                                                }
                                                            )
                                                        }
                                                    },
                                                    onFailure = { err ->
                                                        GuidedSectionRow("教务成绩", SecondClassSyncStatus.FAILED, err.message?.let(GuidedPortalSyncReducer::stripJwxtAuthPrefix) ?: "未能获取成绩表")
                                                    }
                                                )
                                                val result = GuidedPortalSyncReducer.buildJwxtGuidedResult(
                                                    headlineSuccess = "教务同步完成",
                                                    headlinePartial = "教务同步完成（含待核对项）",
                                                    rows = listOf(scheduleRow, examRow, gradeRow)
                                                )
                                                if (isGuidedMode && requestGuidedAttemptId != null) {
                                                    if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@launch
                                                    guidedState = GuidedPortalSyncReducer.onSyncCompleted(
                                                        guidedState,
                                                        requestGuidedAttemptId,
                                                        result
                                                    )
                                                    if (parsedSched != null) {
                                                        guidedParsedSchedule = parsedSched
                                                        pendingScheduleSemesterLabel = bundle.queriedSemesterLabel.ifBlank { null }
                                                        pendingSchedule = parsedSched
                                                    }
                                                } else {
                                                    if (parsedSched != null) {
                                                        pendingScheduleSemesterLabel = bundle.queriedSemesterLabel.ifBlank { null }
                                                        pendingSchedule = parsedSched
                                                    }
                                                    latestMessage(result.summaryMessage)
                                                }
                                            }
                                        }
                                    }
                                    "ecard" -> {
                                        if (isGuidedMode && requestGuidedAttemptId != null) {
                                            activeGuidedJob?.cancel()
                                            activeGuidedJob = scope.launch {
                                                if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@launch
                                                latestViewModel.syncEcardFromPortalJson(
                                                    rawJson = payload,
                                                    expectedSessionEpoch = requestSessionEpoch,
                                                    clearAutoSyncPause = true
                                                ).onSuccess { summary ->
                                                    if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@onSuccess
                                                    guidedState = GuidedPortalSyncReducer.onSyncCompleted(
                                                        guidedState,
                                                        requestGuidedAttemptId,
                                                        GuidedPortalSyncReducer.buildEcardGuidedResult(summary)
                                                    )
                                                }.onFailure { err ->
                                                    if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@onFailure
                                                    val rawErr = err.message.orEmpty()
                                                    val failureMsg = if (err is ScheduleRepository.StaleEcardSessionException) {
                                                        "校园卡登录状态已变更，请点击「重试」重新同步。"
                                                    } else {
                                                        err.message ?: "同步校园卡失败，请从融合门户点击「业务系统 → 校园卡业务」进入后重试"
                                                    }
                                                    val needsPortalEntry = activeGuidedTask == GuidedPortalTask.ECARD_SYNC &&
                                                        err !is ScheduleRepository.StaleEcardSessionException &&
                                                        (rawErr.contains("无访问权限") ||
                                                            rawErr.contains("未登录") ||
                                                            rawErr.contains("账号归属") ||
                                                            rawErr.contains("未能识别") ||
                                                            rawErr.contains("未检测到"))
                                                    if (needsPortalEntry) {
                                                        tryAutoRecoverViaPortal(
                                                            view = webViewHolder.value,
                                                            triggerUrl = currentUrl,
                                                            failureMessage = failureMsg,
                                                            attemptId = requestGuidedAttemptId
                                                        )
                                                        return@onFailure
                                                    }
                                                    guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                        guidedState,
                                                        requestGuidedAttemptId,
                                                        failureMsg
                                                    )
                                                }
                                            }
                                        } else {
                                            scope.launch {
                                                latestViewModel.syncEcardFromPortalJson(
                                                    rawJson = payload,
                                                    expectedSessionEpoch = requestSessionEpoch,
                                                    clearAutoSyncPause = true
                                                ).onSuccess { summary ->
                                                    if (recoveryMode) recoveryResult = summary.message()
                                                    latestMessage(summary.message())
                                                }.onFailure { err ->
                                                    if (err is ScheduleRepository.StaleEcardSessionException) {
                                                        val stillSameEpoch = requestSessionEpoch == null ||
                                                            runCatching { latestViewModel.isEcardSessionEpochValid(requestSessionEpoch) }
                                                                .getOrDefault(false)
                                                        if (!stillSameEpoch) return@launch
                                                    }
                                                    if (recoveryMode) recoveryResult = "未能更新校园卡，请确认已登录后重试。"
                                                    latestMessage(err.message ?: "同步校园卡失败，请确认已在电子校园卡登录后重试")
                                                }
                                            }
                                        }
                                    }
                                    "ecard_auto" -> {
                                        scope.launch {
                                            val result = latestViewModel.syncEcardFromPortalJson(
                                                rawJson = payload,
                                                expectedSessionEpoch = requestSessionEpoch,
                                                clearAutoSyncPause = true
                                            )
                                            if (result.exceptionOrNull() is ScheduleRepository.StaleEcardSessionException) {
                                                return@launch
                                            }
                                            if (recoveryMode) {
                                                recoveryResult = result.getOrNull()?.message()
                                                    ?: "未能更新校园卡，请确认已登录后重试。"
                                                if (paymentCodeOnly && result.isSuccess) {
                                                    recoveryMode = false
                                                    result.getOrNull()?.message()?.let(latestMessage)
                                                    if (!currentUrl.startsWith(SitPortalUrls.ECARD_QRCODE)) {
                                                        navigateTo(SitPortalUrls.ECARD_QRCODE)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    "second_class_all" -> {
                                        if (isGuidedMode && requestGuidedAttemptId != null) {
                                            activeGuidedJob?.cancel()
                                            activeGuidedJob = scope.launch {
                                                if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@launch
                                                val detailedRes = latestViewModel.syncAllSecondClassDetailed(
                                                    rawJson = payload,
                                                    expectedSyncEpoch = requestSessionEpoch
                                                )
                                                if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@launch
                                                detailedRes.onSuccess { detailed ->
                                                    guidedState = GuidedPortalSyncReducer.onSyncCompleted(
                                                        guidedState,
                                                        requestGuidedAttemptId,
                                                        detailed
                                                    )
                                                }.onFailure { err ->
                                                    guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                        guidedState,
                                                        requestGuidedAttemptId,
                                                        err.message ?: "一键同步第二课堂失败，请确认已在学工系统登录后重试"
                                                    )
                                                }
                                            }
                                        } else {
                                            scope.launch {
                                                latestViewModel.syncAllSecondClassDetailed(
                                                    rawJson = payload,
                                                    expectedSyncEpoch = requestSessionEpoch
                                                ).onSuccess { detailed ->
                                                    latestMessage(detailed.summaryMessage)
                                                }.onFailure { err ->
                                                    latestMessage(err.message ?: "一键同步第二课堂失败，请确认已在学工系统登录后重试")
                                                }
                                            }
                                        }
                                    }
                                    "second_class_summary" -> {
                                        scope.launch {
                                            latestViewModel.syncSecondClassSummaryFromPortalJson(
                                                rawJson = payload,
                                                expectedSyncEpoch = requestSessionEpoch
                                            ).onSuccess { msg ->
                                                latestMessage(msg)
                                            }.onFailure { err ->
                                                latestMessage(err.message ?: "未能识别第二课堂学分汇总，请确认已在汇总页加载完成后重试")
                                            }
                                        }
                                    }
                                    "second_class_records" -> {
                                        scope.launch {
                                            latestViewModel.syncSecondClassRecordsFromPortalJson(
                                                rawJson = payload,
                                                expectedSyncEpoch = requestSessionEpoch
                                            ).onSuccess { msg ->
                                                latestMessage(msg)
                                            }.onFailure { err ->
                                                latestMessage(err.message ?: "未能识别认定明细，请确认列表已加载完成后重试")
                                            }
                                        }
                                    }
                                    "campus_activities" -> {
                                        scope.launch {
                                            latestViewModel.syncAppliedActivitiesFromPortalJson(
                                                rawJson = payload,
                                                expectedSyncEpoch = requestSessionEpoch
                                            ).onSuccess { msg ->
                                                latestMessage(msg)
                                            }.onFailure { err ->
                                                latestMessage(err.message ?: "未能识别已报名活动，请确认列表已加载完成后重试")
                                            }
                                        }
                                    }
                                }
                            }
                            val onPortalError: (String, String, Long?, Long?) -> Unit = { kind, errorMsg, requestSessionEpoch, requestGuidedAttemptId ->
                                if (kind in setOf("ecard", "ecard_auto")) {
                                    scope.launch {
                                        val stillSameEpoch = requestSessionEpoch == null ||
                                            runCatching { latestViewModel.isEcardSessionEpochValid(requestSessionEpoch) }
                                                .getOrDefault(true)
                                        if (isGuidedMode && requestGuidedAttemptId != null && kind == activeGuidedTask?.syncKind) {
                                            if (guidedDisposed || guidedState.attemptId != requestGuidedAttemptId) return@launch
                                            if (!stillSameEpoch) {
                                                guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                    guidedState,
                                                    requestGuidedAttemptId,
                                                    "校园卡登录状态已变更，请点击「重试」重新同步。"
                                                )
                                                return@launch
                                            }
                                            if (errorMsg.startsWith("ECARD_AUTH_EXPIRED:") ||
                                                errorMsg.contains("无访问权限") ||
                                                errorMsg.contains("登录凭证") ||
                                                errorMsg.contains("未授权")
                                            ) {
                                                tryAutoRecoverViaPortal(
                                                    view = webViewHolder.value,
                                                    triggerUrl = currentUrl,
                                                    failureMessage = "提取校园卡失败：${errorMsg.removePrefix("ECARD_AUTH_EXPIRED:")}",
                                                    attemptId = requestGuidedAttemptId
                                                )
                                                return@launch
                                            }
                                            guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                guidedState,
                                                requestGuidedAttemptId,
                                                "提取校园卡失败：${errorMsg.removePrefix("ECARD_AUTH_EXPIRED:")}"
                                            )
                                        } else {
                                            if (!stillSameEpoch || (kind == "ecard_auto" && !recoveryMode)) return@launch
                                            if (recoveryMode) {
                                                recoveryResult = "未能更新校园卡，请确认已登录后重试。"
                                            }
                                            latestMessage("提取校园卡失败：${errorMsg.removePrefix("ECARD_AUTH_EXPIRED:")}")
                                        }
                                    }
                                } else if (isGuidedMode && requestGuidedAttemptId != null && kind == activeGuidedTask?.syncKind) {
                                    if (!guidedDisposed && guidedState.attemptId == requestGuidedAttemptId) {
                                        val label = when (kind) {
                                            "schedule" -> "课表"
                                            "grades" -> "成绩"
                                            "jwxt_all" -> "教务数据"
                                            else -> "第二课堂"
                                        }
                                        val cleanError = GuidedPortalSyncReducer.stripJwxtAuthPrefix(errorMsg)
                                        val fullMsg = "提取${label}失败：$cleanError"
                                        if (activeGuidedTask.isJwxtTask && GuidedPortalSyncReducer.isJwxtAuthErrorMessage(errorMsg)) {
                                            tryAutoRecoverViaPortal(
                                                view = webViewHolder.value,
                                                triggerUrl = currentUrl,
                                                failureMessage = fullMsg,
                                                attemptId = requestGuidedAttemptId
                                            )
                                        } else {
                                            guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                guidedState,
                                                requestGuidedAttemptId,
                                                fullMsg
                                            )
                                        }
                                    }
                                } else {
                                    val label = when (kind) {
                                        "schedule" -> "课表"
                                        "exams" -> "考试"
                                        "jwxt_all" -> "教务数据"
                                        "second_class_all" -> "第二课堂"
                                        "second_class_summary" -> "第二课堂学分"
                                        "second_class_records" -> "认定明细"
                                        "campus_activities" -> "已报名活动"
                                        else -> "成绩"
                                    }
                                    latestMessage("提取${label}失败：${GuidedPortalSyncReducer.stripJwxtAuthPrefix(errorMsg)}")
                                }
                            }
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                                WebViewCompat.addWebMessageListener(
                                    this, PORTAL_MESSAGE_OBJECT, PortalSyncOrigin.allowed
                                ) { view, webMessage, sourceOrigin, isMainFrame, _ ->
                                    val active = activeRequest ?: return@addWebMessageListener
                                    if (
                                        !isMainFrame || PortalSyncOrigin.isEcardLogin(view.url) ||
                                        (active.kind in setOf("schedule", "exams", "grades", "jwxt_all") && PortalSyncOrigin.isJwxtLogin(view.url)) ||
                                        PortalSyncOrigin.of(sourceOrigin.toString()) != active.origin ||
                                        PortalSyncOrigin.of(view.url) != active.origin
                                    ) {
                                        return@addWebMessageListener
                                    }
                                    val reply = runCatching {
                                        Json.decodeFromString<PortalMessage>(webMessage.data.orEmpty())
                                    }.getOrNull() ?: return@addWebMessageListener
                                    if (reply.requestId != active.id || reply.kind != active.kind) return@addWebMessageListener
                                    activeRequest = null
                                    if (reply.isError) onPortalError(reply.kind, reply.payload, active.sessionEpoch, active.guidedAttemptId)
                                    else onPortalResult(reply.kind, reply.payload, active.sessionEpoch, active.guidedAttemptId)
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val scheme = request.url.scheme.orEmpty().lowercase()
                                    if (scheme == "http" || scheme == "https" || request.url.toString() == "about:blank") {
                                        return false
                                    }
                                    if (request.isForMainFrame && request.hasGesture() &&
                                        scheme in setOf("alipays", "weixin", "tel", "mailto")
                                    ) {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(Intent.ACTION_VIEW, request.url)
                                                    .addCategory(Intent.CATEGORY_BROWSABLE)
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }
                                    }
                                    return true
                                }

                                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                    val hitSubSystemLogin = activeGuidedTask != null && (
                                        (activeGuidedTask == GuidedPortalTask.ECARD_SYNC && PortalSyncOrigin.isEcardLogin(url)) ||
                                            (activeGuidedTask.isJwxtTask && PortalSyncOrigin.isJwxtLogin(url))
                                        )
                                    if (hitSubSystemLogin && activeGuidedTask != null) {
                                        tryAutoRecoverViaPortal(
                                            view = view,
                                            triggerUrl = url,
                                            failureMessage = "${activeGuidedTask.systemName}登录已失效，请从融合门户点击「${activeGuidedTask.portalEntryLabel}」重新进入。"
                                        )
                                        return
                                    }
                                    val inFlightKind = activeRequest?.kind
                                    if (recoveryMode && (inFlightKind == "ecard" || inFlightKind == "ecard_auto")) {
                                        recoveryResult = null
                                    }
                                    cancelGuidedInFlight(view)
                                    pendingAutoSync?.let { view.removeCallbacks(it) }
                                    pendingAutoSync = null
                                    guidedLandingStalled = false
                                    networkErrorHost = null
                                    loginFillHint = null
                                    isLoading = true
                                    if (activeGuidedTask != null) {
                                        if (!GuidedPortalSyncReducer.isPortalHop(url)) {
                                            recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
                                        }
                                        guidedState = GuidedPortalSyncReducer.onPageStarted(
                                            state = guidedState,
                                            url = url,
                                            task = activeGuidedTask,
                                            allowPortalAutoHop = !recoveryGuard.recoveredInRun
                                        )
                                    }
                                    if (!url.isNullOrBlank()) {
                                        if (SitLoginPage.matches(url)) {
                                            val authService = runCatching { Uri.parse(url).getQueryParameter("service") }.getOrNull()
                                            if (!authService.isNullOrBlank()) {
                                                val parsedService = runCatching { Uri.parse(authService) }.getOrNull()
                                                val safeService = if (parsedService?.scheme != null && parsedService.host != null) {
                                                    "${parsedService.scheme}://${parsedService.host}${parsedService.encodedPath.orEmpty()}"
                                                } else {
                                                    authService.substringBefore('?')
                                                }
                                                Log.i("PortalRecovery", "auth service=$safeService")
                                            }
                                        }
                                        currentUrl = url
                                        urlInput = url
                                    }
                                }

                                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                    if (!url.isNullOrBlank()) {
                                        if (activeGuidedTask == GuidedPortalTask.ECARD_SYNC && PortalSyncOrigin.isEcardLogin(url)) {
                                            tryAutoRecoverViaPortal(
                                                view = view,
                                                triggerUrl = url,
                                                failureMessage = "电子校园卡登录已失效，请从融合门户点击「业务系统 → 校园卡业务」重新进入。"
                                            )
                                            return
                                        }
                                        if (PortalSyncOrigin.isEcardLogin(url)) {
                                            activeRequest = null
                                            recoveryResult = null
                                        }
                                        if (activeGuidedTask?.isJwxtTask == true && PortalSyncOrigin.isJwxtLogin(url)) {
                                            tryAutoRecoverViaPortal(
                                                view = view,
                                                triggerUrl = url,
                                                failureMessage = "正方教务登录已失效，请从融合门户点击「业务系统 → 教务系统」重新进入。"
                                            )
                                            return
                                        }
                                        if (activeGuidedTask != null &&
                                            PortalSyncOrigin.of(url) == PortalSyncOrigin.forKind(activeGuidedTask.syncKind)
                                        ) {
                                            recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
                                        }
                                        currentUrl = url
                                        urlInput = url
                                        scheduleEcardSync(view, url)
                                        if (!isLoading) {
                                            ensurePortalWindowOpenPatched(view, url)
                                        }
                                        if (isGuidedMode && !isLoading) {
                                            maybeAutoHopPortal(view, url)
                                            scheduleGuidedSync(view, url)
                                        }
                                    }
                                    canGoBack = view.canGoBack()
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    if (activeGuidedTask != null &&
                                        GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(recoveryGuard, url)
                                    ) {
                                        return
                                    }
                                    isLoading = false
                                    canGoBack = view.canGoBack()
                                    pageTitle = view.title?.takeIf { it.isNotBlank() } ?: "上应大服务入口"
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                        urlInput = url
                                    }
                                    CookieManager.getInstance().flush()
                                    if (activeGuidedTask != null && !url.isNullOrBlank()) {
                                        val isSubLogin =
                                            (activeGuidedTask == GuidedPortalTask.ECARD_SYNC && PortalSyncOrigin.isEcardLogin(url)) ||
                                                (activeGuidedTask.isJwxtTask && PortalSyncOrigin.isJwxtLogin(url))
                                        if (GuidedPortalSyncReducer.isPortalHop(url) ||
                                            (PortalSyncOrigin.of(url) == PortalSyncOrigin.forKind(activeGuidedTask.syncKind) && !isSubLogin)
                                        ) {
                                            recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
                                        }
                                    }
                                    val finishedUrl = view.url ?: url
                                    if (finishedUrl != null) {
                                        scheduleEcardSync(view, finishedUrl)
                                        ensurePortalWindowOpenPatched(view, finishedUrl)
                                        if (isGuidedMode) {
                                            maybeAutoHopPortal(view, finishedUrl)
                                            scheduleGuidedSync(view, finishedUrl)
                                        }
                                    }
                                }

                                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                    if (request.isForMainFrame) {
                                        val failedUrl = request.url?.toString()
                                        if (activeGuidedTask != null &&
                                            GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(recoveryGuard, failedUrl)
                                        ) {
                                            return
                                        }
                                        isLoading = false
                                        val host = request.url.host ?: currentUrl
                                        networkErrorHost = host
                                        if (isGuidedMode) {
                                            recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
                                            pendingGuidedSync?.let { view.removeCallbacks(it) }
                                            pendingGuidedSync = null
                                            guidedState = GuidedPortalSyncReducer.onNetworkError(guidedState, host)
                                        }
                                    }
                                }
                            }
                            loadUrl(currentUrl)
                            webViewHolder.value = this
                        }
                    }
                    )

                    if (guidedOverlayVisible && activeGuidedTask != null) {
                        GuidedSecondClassOverlay(
                            state = guidedState,
                            landingStalled = guidedLandingStalled,
                            easyConnectInstalled = ExternalAppHelper.isInstalled(context, ExternalAppHelper.PKG_EASYCONNECT),
                            onDone = onDismiss,
                            onRetry = { retryGuidedTask() },
                            onSwitchToWeb = {
                                recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
                                guidedState = GuidedPortalSyncReducer.toggleManualWebMode(guidedState, showWeb = true)
                            },
                            onOpenEasyConnect = {
                                retryOnResume = true
                                if (!ExternalAppHelper.launchPackage(context, ExternalAppHelper.PKG_EASYCONNECT)) {
                                    retryOnResume = false
                                    latestMessage("未能打开 EasyConnect。")
                                }
                            },
                            onOpenWebVpnManual = {
                                recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
                                guidedState = GuidedPortalSyncReducer.toggleManualWebMode(guidedState, showWeb = true)
                                navigateTo(SitPortalUrls.EPORTAL_HOME)
                            },
                            task = activeGuidedTask,
                            hasPendingSchedulePreview = guidedParsedSchedule != null,
                            onOpenSchedulePreview = guidedParsedSchedule?.let { sched ->
                                { pendingSchedule = sched }
                            },
                            onOpenPortalRecovery = { openPortalRecoveryManually(webViewHolder.value) }
                        )
                    }
                }

                DisposableEffect(Unit) {
                    onDispose {
                        guidedDisposed = true
                        cancelGuidedInFlight()
                        pendingAutoSync?.let { webViewHolder.value?.removeCallbacks(it) }
                        pendingAutoSync = null
                        webViewHolder.value?.let { wv ->
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                                WebViewCompat.removeWebMessageListener(wv, PORTAL_MESSAGE_OBJECT)
                            }
                            wv.stopLoading()
                            wv.loadUrl("about:blank")
                            (wv.parent as? ViewGroup)?.removeView(wv)
                            wv.destroy()
                        }
                        webViewHolder.value = null
                    }
                }

                if (!paymentCodeOnly && !isAuthLoginPage && !guidedOverlayVisible) {
                    PortalSyncBar(currentUrl, canSync, isLoading, pageFailed = networkErrorHost != null) { action ->
                        webViewHolder.value?.let { wv ->
                            if (isGuidedMode && activeGuidedTask != null) {
                                val matchingTask = action.kind == activeGuidedTask.syncKind
                                val interruptingSync = guidedState.phase == GuidedSyncPhase.SYNCING
                                if (matchingTask || interruptingSync) {
                                    cancelGuidedInFlight(wv)
                                }
                                recoveryGuard = PortalRecoveryGuardState()
                                val nextGuided = GuidedPortalSyncReducer.onManualBarAction(
                                    guidedState,
                                    activeGuidedTask,
                                    action.kind
                                )
                                guidedState = nextGuided
                                if (matchingTask) {
                                    startSync(wv, action.kind, activeGuidedTask.script(), guidedAttemptId = nextGuided.attemptId)
                                } else {
                                    startSync(wv, action.kind, action.script())
                                }
                            } else {
                                startSync(wv, action.kind, action.script())
                            }
                        }
                    }
                }
            }
            if (snackbarHostState != null) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (!paymentCodeOnly && !isAuthLoginPage) 60.dp else 16.dp)
                )
            }
        }
    }

    if (showLoginSettings) {
        SitLoginSettingsDialog(
            onDismiss = {
                showLoginSettings = false
                scope.launch {
                    loginConfigured = runCatching { loginVault.isConfigured() }.getOrDefault(false)
                }
            },
            onMessage = { msg ->
                latestMessage(msg)
                when (msg) {
                    "已加密保存到本机" -> {
                        loginConfigured = true
                        if (SitLoginPage.matches(currentUrl)) {
                            fillSavedLoginCredentials()
                        }
                    }
                    "已删除本机登录信息" -> {
                        loginConfigured = false
                        loginFillHint = null
                    }
                }
            }
        )
    }

    pendingSchedule?.let { parsed ->
        var includeOnline by remember(parsed) { mutableStateOf(true) }
        var preserveLocal by remember(parsed) { mutableStateOf(true) }
        var archiveBeforeReplace by remember(parsed) { mutableStateOf(false) }
        var archiveNameInput by remember(parsed) {
            mutableStateOf(suggestArchiveSemesterName(latestState.settings.firstWeekMonday))
        }
        var importing by remember(parsed) { mutableStateOf(false) }
        val scheduleDiff = remember(parsed, latestState.courses, latestState.sessions, includeOnline) {
            if (latestState.courses.isEmpty()) {
                null
            } else {
                SitPortalParser.diffPortalSchedule(
                    parsed = parsed,
                    existingCourses = latestState.courses,
                    existingSessions = latestState.sessions,
                    includeOnlineCandidates = includeOnline
                )
            }
        }
        val impact = remember(
            parsed, latestState.courses, latestState.sessions, latestState.sessionExceptions,
            latestState.courseTodos, latestState.exams, includeOnline
        ) {
            val merged = SitPortalParser.mergePortalScheduleForReplace(
                parsed, latestState.courses, latestState.sessions, includeOnline
            )
            SitPortalParser.portalImportImpact(
                merged, latestState.sessionExceptions, latestState.courseTodos, latestState.exams
            )
        }
        val onCancelSchedulePreview: () -> Unit = {
            val totalFound = parsed.courses.size + parsed.onlineCandidates.size
            pendingSchedule = null
            if (isGuidedMode) {
                val prev = guidedState.result
                if (prev != null) {
                    val updatedRows = prev.sections.map { row ->
                        if (row.label == "教务课表" && row.status != SecondClassSyncStatus.COMPLETE) {
                            GuidedSectionRow(
                                label = "教务课表",
                                status = SecondClassSyncStatus.PARTIAL,
                                detail = "已识别 $totalFound 门课 · 课表未导入",
                                badgeOverride = "未导入"
                            )
                        } else row
                    }
                    guidedState = guidedState.copy(
                        result = GuidedPortalSyncReducer.buildJwxtGuidedResult(
                            headlineSuccess = if (activeGuidedTask == GuidedPortalTask.JWXT_ALL) "教务同步完成" else "教务课表导入完成",
                            headlinePartial = if (activeGuidedTask == GuidedPortalTask.JWXT_ALL) "教务同步完成（课表未导入）" else "教务课表未导入",
                            rows = updatedRows
                        )
                    )
                }
            }
        }
        AlertDialog(
            onDismissRequest = { if (!importing) onCancelSchedulePreview() },
            title = { Text("已识别教务课表") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val detected = buildList {
                        if (parsed.courses.isNotEmpty()) add("${parsed.courses.size} 门定时课")
                        if (parsed.onlineCandidates.isNotEmpty()) add("${parsed.onlineCandidates.size} 门线上或无固定时段课程")
                        if (parsed.sessions.isNotEmpty()) add("${parsed.sessions.size} 个上课时段")
                    }
                    Text("识别到${detected.joinToString("、")}。")
                    val localTargetLabel = "${suggestArchiveSemesterName(latestState.settings.firstWeekMonday)}（第1周 ${latestState.settings.firstWeekMonday}）"
                    val semesterCheckText = buildString {
                        pendingScheduleSemesterLabel?.takeIf { it.isNotBlank() }?.let {
                            append("教务查询学期：$it\n")
                        }
                        append("本地目标学期：$localTargetLabel")
                    }
                    Text(
                        semesterCheckText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (scheduleDiff != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val summaryLine = if (scheduleDiff.hasChanges) {
                                    buildString {
                                        append("对比本地课表：新增 ${scheduleDiff.addedCourses.size} 门")
                                        append(" · 变动 ${scheduleDiff.updatedCourses.size} 门")
                                        append(" · 未变 ${scheduleDiff.unchangedCourses.size} 门")
                                        if (scheduleDiff.removedScheduledCourses.isNotEmpty()) {
                                            append(" · 移除 ${scheduleDiff.removedScheduledCourses.size} 门")
                                        }
                                    }
                                } else {
                                    "所选课程与本地课表一致，暂无变动。"
                                }
                                Text(summaryLine, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                val detailParts = buildList {
                                    if (scheduleDiff.addedCourses.isNotEmpty()) {
                                        val preview = scheduleDiff.addedCourses.take(3).joinToString("、") { it.name }
                                        val more = if (scheduleDiff.addedCourses.size > 3) " 等" else ""
                                        add("新增：$preview$more")
                                    }
                                    if (scheduleDiff.updatedCourses.isNotEmpty()) {
                                        val preview = scheduleDiff.updatedCourses.take(3).joinToString("、") { it.name }
                                        val more = if (scheduleDiff.updatedCourses.size > 3) " 等" else ""
                                        add("变动：$preview$more")
                                    }
                                    if (scheduleDiff.removedScheduledCourses.isNotEmpty()) {
                                        val preview = scheduleDiff.removedScheduledCourses.take(3).joinToString("、") { it.name }
                                        val more = if (scheduleDiff.removedScheduledCourses.size > 3) " 等" else ""
                                        add("教务本次未提供：$preview$more")
                                    }
                                }
                                if (detailParts.isNotEmpty()) {
                                    Text(
                                        detailParts.joinToString("\n"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (impact.hasImpact) {
                        val coursesById = latestState.courses.associateBy { it.id }
                        val sessionsById = latestState.sessions.associateBy { it.id }
                        Text("覆盖会影响以下本地记录", fontWeight = FontWeight.SemiBold)
                        impact.ambiguousCourseIds.mapNotNull(coursesById::get).forEach { course ->
                            val label = listOf(course.name, course.teacher, course.location).filter { it.isNotBlank() }.joinToString(" · ")
                            Text("无法确定对应课程 · $label", style = MaterialTheme.typography.bodySmall)
                        }
                        impact.adjustments.forEach { item ->
                            val name = sessionsById[item.sessionId]?.courseId?.let { coursesById[it]?.name }.orEmpty()
                            Text("单次调整 · ${item.date} $name", style = MaterialTheme.typography.bodySmall)
                        }
                        impact.todos.forEach { Text("待办 · ${it.title}", style = MaterialTheme.typography.bodySmall) }
                        impact.exams.forEach { Text("考试关联 · ${it.title}", style = MaterialTheme.typography.bodySmall) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = preserveLocal, onCheckedChange = { preserveLocal = it }, enabled = !importing)
                            Text("保留原课程和时段，继续显示上述记录")
                        }
                        Text(
                            if (preserveLocal) "保留的旧时段可能与新课表并排显示。"
                            else "覆盖将删除上面列出的单次调整和待办。考试仍可查看，课程关联会解除。",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (parsed.requiredTotalWeeks > latestState.settings.totalWeeks) {
                        Text(
                            "检测到第 ${parsed.requiredTotalWeeks} 周课程，导入时会自动将总周数扩展为 ${parsed.requiredTotalWeeks} 周。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (parsed.onlineCandidates.isNotEmpty()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { includeOnline = !includeOnline }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = includeOnline, onCheckedChange = { includeOnline = it })
                            Text(
                                "同时导入线上或无固定时段课程（${parsed.onlineCandidates.take(3).joinToString("、") { it.name }}${if (parsed.onlineCandidates.size > 3) " 等" else ""}）",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                        if (latestState.courses.isNotEmpty()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !importing) { archiveBeforeReplace = !archiveBeforeReplace }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = archiveBeforeReplace,
                                onCheckedChange = { archiveBeforeReplace = it },
                                enabled = !importing
                            )
                            Text(
                                "覆盖导入前先将当前课表归档到历史记录（保留同学期考试与待办）",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (archiveBeforeReplace) {
                            OutlinedTextField(
                                value = archiveNameInput,
                                onValueChange = { archiveNameInput = it },
                                label = { Text("当前学期快照名称") },
                                supportingText = { Text("仅做覆盖前快照留底；若要更换第1周日期开启新学期，请走「我的 → 开启新学期」。") },
                                singleLine = true,
                                enabled = !importing,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    if (parsed.practiceNotes.isNotEmpty()) {
                        Text(
                            "无固定节次的实践或实验备注（${parsed.practiceNotes.take(3).joinToString("、")}${if (parsed.practiceNotes.size > 3) " 等" else ""}）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (parsed.skippedReasons.isNotEmpty()) {
                        Text(
                            "未识别时段（${parsed.skippedReasons.size}）：${parsed.skippedReasons.take(3).joinToString("；")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(enabled = !importing, onClick = {
                        val target = parsed
                        val withOnline = includeOnline
                        importing = true
                        scope.launch {
                            val res = viewModel.importPortalSchedule(target, replaceAll = false, includeOnlineCandidates = withOnline)
                            importing = false
                            res.onSuccess { count ->
                                pendingSchedule = null
                                if (isGuidedMode) {
                                    guidedParsedSchedule = null
                                    val prev = guidedState.result
                                    if (prev != null) {
                                        val updatedRows = prev.sections.map { row ->
                                            if (row.label == "教务课表") {
                                                GuidedSectionRow("教务课表", SecondClassSyncStatus.COMPLETE, "已追加 $count 项课程内容")
                                            } else row
                                        }
                                        guidedState = guidedState.copy(
                                            result = GuidedPortalSyncReducer.buildJwxtGuidedResult(
                                                headlineSuccess = if (activeGuidedTask == GuidedPortalTask.JWXT_ALL) "教务同步完成" else "教务课表导入完成",
                                                headlinePartial = "教务部分同步完成",
                                                rows = updatedRows
                                            )
                                        )
                                    }
                                }
                                message("已追加 $count 项课程内容")
                            }.onFailure { err ->
                                message(err.message ?: "追加失败")
                            }
                        }
                    }) { Text("追加") }
                    TextButton(enabled = !importing, onClick = {
                        val target = parsed
                        val withOnline = includeOnline
                        val keepRecords = preserveLocal
                        val archiveName = if (archiveBeforeReplace && latestState.courses.isNotEmpty()) {
                            archiveNameInput.trim().ifBlank { suggestArchiveSemesterName(latestState.settings.firstWeekMonday) }
                        } else {
                            null
                        }
                        importing = true
                        scope.launch {
                            val res = viewModel.importPortalSchedule(
                                target, replaceAll = true, includeOnlineCandidates = withOnline,
                                preserveLocalRecords = keepRecords, confirmedImpact = impact,
                                archiveCurrentName = archiveName
                            )
                            importing = false
                            res.onSuccess { count ->
                                pendingSchedule = null
                                if (isGuidedMode) {
                                    guidedParsedSchedule = null
                                    val prev = guidedState.result
                                    if (prev != null) {
                                        val updatedRows = prev.sections.map { row ->
                                            if (row.label == "教务课表") {
                                                GuidedSectionRow("教务课表", SecondClassSyncStatus.COMPLETE, "已导入 $count 门教务课程")
                                            } else row
                                        }
                                        guidedState = guidedState.copy(
                                            result = GuidedPortalSyncReducer.buildJwxtGuidedResult(
                                                headlineSuccess = if (activeGuidedTask == GuidedPortalTask.JWXT_ALL) "教务同步完成" else "教务课表导入完成",
                                                headlinePartial = "教务部分同步完成",
                                                rows = updatedRows
                                            )
                                        )
                                    }
                                }
                                message("已导入 $count 门教务课程")
                            }.onFailure { message(it.message ?: "导入失败") }
                        }
                    }) { Text(if (impact.hasImpact && !preserveLocal) "覆盖并移除" else "覆盖导入") }
                }
            },
            dismissButton = {
                TextButton(enabled = !importing, onClick = onCancelSchedulePreview) { Text("取消") }
            }
        )
    }
}
