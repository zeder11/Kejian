package com.zeder11.kejian.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import com.zeder11.kejian.BuildConfig
import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.data.SitLoginVault
import com.zeder11.kejian.sit.ParsedPortalSchedule
import com.zeder11.kejian.sit.PortalSyncOrigin
import com.zeder11.kejian.sit.JwxtSection
import com.zeder11.kejian.sit.EcardPaymentCodeClient
import com.zeder11.kejian.sit.LocalExamTimes
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitJsScripts
import com.zeder11.kejian.sit.SitLoginPage
import com.zeder11.kejian.sit.SitPortalParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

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
    val returnRetry = remember { PortalReturnRetry() }
    val paymentWindow = remember(context) { paymentWindowFor(context.paymentHostWindow()) }
    var loginConfigured by remember { mutableStateOf(false) }
    var fillingLogin by remember { mutableStateOf(false) }
    var loginFillHint by remember { mutableStateOf<String?>(null) }
    var showLoginSettings by remember { mutableStateOf(false) }

    var guidedState by remember(activeGuidedTask) {
        mutableStateOf(GuidedPortalSyncReducer.initialState(activeGuidedTask ?: GuidedPortalTask.SECOND_CLASS_ALL))
    }
    var guidedLandingStalled by remember { mutableStateOf(false) }
    var guidedDisposed by remember { mutableStateOf(false) }
    var retrySection by remember { mutableStateOf<JwxtSection?>(null) }
    var previousRows by remember { mutableStateOf<List<GuidedSectionRow>>(emptyList()) }
    var manualReport by remember { mutableStateOf<GuidedSectionRow?>(null) }
    var guidedParsedSchedule by remember { mutableStateOf<ParsedPortalSchedule?>(null) }
    var pendingScheduleSemesterLabel by remember { mutableStateOf<String?>(null) }
    var activeSyncJob by remember { mutableStateOf<Job?>(null) }
    val guidedOverlayVisible by rememberUpdatedState(isGuidedMode && GuidedPortalSyncReducer.shouldShowOverlay(guidedState))

    var pendingSchedule by remember { mutableStateOf<ParsedPortalSchedule?>(null) }
    val webViewHolder = remember { mutableStateOf<WebView?>(null) }
    var pendingAutoSync by remember { mutableStateOf<Runnable?>(null) }
    var pendingGuidedSync by remember { mutableStateOf<Runnable?>(null) }
    var lastAutoUrl by remember { mutableStateOf("") }
    var pendingCardRead by remember { mutableStateOf<PendingCardRead?>(null) }
    var jwxtOwner by remember { mutableStateOf<PortalOwner?>(null) }
    var unboundPrompt by remember { mutableStateOf<UnboundPrompt?>(null) }
    var activeRequest by remember { mutableStateOf<PortalRequest?>(null) }
    val canSync = remember { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }
    val ecardLoginPage = PortalSyncOrigin.isEcardLogin(currentUrl)
    val isAuthLoginPage = !paymentCodeOnly && SitLoginPage.matches(currentUrl)

    fun live(view: WebView): Boolean = !guidedDisposed && webViewHolder.value === view &&
        lifecycle.currentState != Lifecycle.State.DESTROYED

    fun cancelGuidedInFlight(view: WebView? = webViewHolder.value) {
        returnRetry.cancel()
        pendingGuidedSync?.let { view?.removeCallbacks(it) }
        pendingGuidedSync = null
        pendingAutoSync?.let { view?.removeCallbacks(it) }
        pendingAutoSync = null
        pendingCardRead = null
        val active = activeRequest
        activeRequest = null
        activeSyncJob?.cancel()
        activeSyncJob = null
        if (view != null && active != null && !active.processing && PortalSyncOrigin.of(view.url) == active.origin) {
            view.evaluateJavascript(SitJsScripts.cancelPendingScript(active.scriptMarker), null)
        }
    }

    fun current(request: PortalRequest, view: WebView): Boolean = request.isCurrent(
        activeRequest, guidedState, latestViewModel.state.value.portalOwner(),
        live(view) && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            !isLoading && networkErrorHost == null && request.acceptsFrame(view.url, request.origin, true)
    )

    fun closePortal() {
        if (guidedDisposed) return
        guidedDisposed = true
        cancelGuidedInFlight()
        webViewHolder.value?.stopLoading()
        onDismiss()
    }

    LaunchedEffect(loginVault) { loginConfigured = loginVault.isConfigured() }

    // A pending response is timed. A claimed reply may wait for the user's confirmation.
    LaunchedEffect(activeRequest?.id, activeRequest?.processing, activeGuidedTask) {
        val request = activeRequest?.takeUnless { it.processing } ?: return@LaunchedEffect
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
        if (activeRequest?.id != request.id || activeRequest?.processing == true) return@LaunchedEffect
        cancelGuidedInFlight()
        if (guidedRequestTask != null && request.guidedAttemptId != null) {
            if (!guidedDisposed) {
                guidedState = GuidedPortalSyncReducer.onSyncFailed(
                    guidedState,
                    request.guidedAttemptId,
                    "数据加载超时。可重试，或点「查看网页」确认${guidedRequestTask.systemName}是否已加载。"
                )
            }
        } else {
            if (recoveryMode && (request.kind == "ecard" || request.kind == "ecard_auto")) {
                recoveryResult = "同步超时。可在校园卡页面点「同步余额与流水」重试。"
            }
            if (request.kind != "ecard_auto") latestMessage("同步超时，请重试。")
        }
    }

    // One deadline for the entire connection attempt, independent of redirects and progress callbacks.
    LaunchedEffect(activeGuidedTask, guidedState.phase, guidedState.attemptId, guidedState.manualWebMode) {
        val task = activeGuidedTask ?: return@LaunchedEffect
        if (guidedState.phase != GuidedSyncPhase.CONNECTING || guidedState.manualWebMode) return@LaunchedEffect
        val attempt = guidedState.attemptId
        delay(PortalFlow.CONNECT_TIMEOUT_MS)
        if (guidedDisposed) return@LaunchedEffect
        val next = PortalFlow.connectionExpired(guidedState, task, attempt, isLoading)
        if (next != guidedState) {
            cancelGuidedInFlight()
            guidedState = next
        }
    }

    // A preview can outlive its network request during single-section retries.
    // Once another login starts, even the same apparent local owner must re-read the timetable.
    fun discardStalePreview(url: String?): Boolean {
        val previous = jwxtOwner ?: return false
        if (PortalFlow.canReuseJwxtPreview(previous, latestViewModel.state.value.portalOwner(), url)) return false
        jwxtOwner = null
        previousRows = emptyList()
        guidedParsedSchedule = null
        pendingSchedule = null
        pendingScheduleSemesterLabel = null
        manualReport = null
        if (activeGuidedTask?.isJwxtTask == true && guidedState.result != null) {
            guidedState = guidedState.copy(
                phase = GuidedSyncPhase.FAILED, result = null, failedExamTimes = null,
                failureMessage = "登录状态已变化，旧预览已关闭，请重新同步。"
            )
        }
        return true
    }

    LaunchedEffect(state.portalOwner()) {
        discardStalePreview(currentUrl)
        if (pendingCardRead?.owner != latestViewModel.state.value.portalOwner()) pendingCardRead = null
        val active = activeRequest ?: return@LaunchedEffect
        // Account-changing saves for cards and second class are guarded by their own repository epochs.
        if (active.owner != latestViewModel.state.value.portalOwner() &&
            (!active.processing || active.origin == PortalSyncOrigin.forKind("jwxt_all"))) {
            cancelGuidedInFlight()
            val reason = "账号或同步状态已变化，请重新同步。"
            active.guidedAttemptId?.let {
                guidedState = GuidedPortalSyncReducer.onSyncFailed(guidedState, it, reason)
            } ?: latestMessage(reason)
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
        if (!live(view) || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (kind == "ecard_auto" && activeRequest != null) return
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
        // Reserve the request before any suspend point so concurrent manual clicks and epoch reads
        // cannot start a superseded script. The epoch is attached before JavaScript can reply.
        cancelGuidedInFlight(view)
        val capturedUrl = view.url
        val request = PortalRequest(
            id = UUID.randomUUID().toString(), kind = kind, origin = expectedOrigin,
            owner = latestViewModel.state.value.portalOwner(), guidedAttemptId = guidedAttemptId
        )
        activeRequest = request
        activeSyncJob = scope.launch {
            try {
                val epoch = when (expectedOrigin) {
                    PortalSyncOrigin.forKind("second_class_all") -> latestViewModel.readSecondClassSyncEpoch()
                    PortalSyncOrigin.forKind("ecard") -> latestViewModel.readEcardSessionEpoch()
                    else -> null
                }
                currentCoroutineContext().ensureActive()
                if (!current(request, view) || view.url != capturedUrl) {
                    if (activeRequest == request) {
                        activeRequest = null
                        failEarly("页面或账号已变化，请重新同步。")
                    }
                    return@launch
                }
                activeRequest = request.copy(sessionEpoch = epoch)
                if (kind == "second_class_all" && !guidedOverlayVisible) {
                    latestMessage("正在一键同步第二课堂（学分·明细·活动时间），请稍候…")
                }
                view.evaluateJavascript(SitJsScripts.withOriginCheckedMessage(script, request.id, request.scriptMarker), null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (activeRequest?.id == request.id) {
                    activeRequest = null
                    failEarly("无法启动同步，请重试。")
                }
            }
        }
    }

    fun scheduleEcardSync(view: WebView, url: String) {
        if (!live(view) || activeRequest != null) return
        if (activeGuidedTask == GuidedPortalTask.ECARD_SYNC) return
        if (paymentCodeOnly && !recoveryMode) return
        if (!canSync || isLoading || networkErrorHost != null || !PortalSyncOrigin.isEcardBusinessPage(url) || url == lastAutoUrl) return
        if (recoveryMode && recoveryResult != null) return
        pendingAutoSync?.let { view.removeCallbacks(it) }
        val scheduled = PendingCardRead(url, latestViewModel.state.value.portalOwner())
        pendingCardRead = scheduled
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val delayMs = if (paymentCodeOnly && recoveryMode) 600L else 1500L
        val runnable = Runnable {
            pendingAutoSync = null
            if (pendingCardRead == scheduled && live(view) && activeRequest == null &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                scheduled.matches(view.url, latestViewModel.state.value.portalOwner())) {
                lastAutoUrl = url
                startSync(view, "ecard_auto", SitJsScripts.fetchEcardDataAsync(silent = true))
            }
        }
        pendingAutoSync = runnable
        view.postDelayed(runnable, delayMs)
    }

    fun scheduleGuidedSync(view: WebView, url: String) {
        if (!live(view) || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val task = activeGuidedTask ?: return
        if (!GuidedPortalSyncReducer.shouldAutoTriggerSync(guidedState, url, isLoading, networkErrorHost, canSync, task)) return
        pendingGuidedSync?.let { view.removeCallbacks(it) }
        val targetAttemptId = guidedState.attemptId
        val scheduledOwner = latestViewModel.state.value.portalOwner()
        val runnable = Runnable {
            pendingGuidedSync = null
            if (!live(view) || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@Runnable
            if (guidedState.attemptId != targetAttemptId || activeRequest != null) return@Runnable
            if (scheduledOwner != latestViewModel.state.value.portalOwner()) {
                guidedState = GuidedPortalSyncReducer.onSyncFailed(guidedState, targetAttemptId, "账号已变化，请重新同步。")
                return@Runnable
            }
            val liveUrl = view.url ?: url
            if (!GuidedPortalSyncReducer.shouldAutoTriggerSync(guidedState, liveUrl, isLoading, networkErrorHost, canSync, task)) {
                return@Runnable
            }
            guidedLandingStalled = false
            guidedState = GuidedPortalSyncReducer.markAutoSyncStarted(guidedState, task)
            val script = if (task == GuidedPortalTask.JWXT_ALL && retrySection != null) {
                SitJsScripts.jwxtQuery(retrySection)
            } else task.script()
            startSync(view, task.syncKind, script, guidedAttemptId = targetAttemptId)
        }
        pendingGuidedSync = runnable
        val delayMs = when {
            task == GuidedPortalTask.ECARD_SYNC -> 1_500L
            task.isJwxtTask -> 1_000L
            else -> 700L
        }
        view.postDelayed(runnable, delayMs)
    }

    fun interruptNavigation() {
        cancelGuidedInFlight()
        if (activeGuidedTask != null && guidedState.phase == GuidedSyncPhase.SYNCING) {
            guidedState = GuidedPortalSyncReducer.startNewAttempt(guidedState, activeGuidedTask)
                .copy(manualWebMode = guidedState.manualWebMode)
        }
    }

    fun navigateTo(raw: String) {
        if (guidedDisposed) return
        interruptNavigation()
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
        paymentWindow.entering(fixed)
        webViewHolder.value?.loadUrl(fixed)
    }

    var recoveryGuard by remember(activeGuidedTask) { mutableStateOf(PortalRecoveryGuardState()) }

    fun ensurePortalWindowOpenPatched(view: WebView, url: String?) {
        if (!live(view) || isLoading || networkErrorHost != null) return
        if (!GuidedPortalSyncReducer.isPortalHop(url)) return
        view.evaluateJavascript(SitJsScripts.patchPortalWindowOpen, null)
    }

    fun maybeAutoHopPortal(view: WebView, url: String?) {
        val task = activeGuidedTask ?: return
        if (!task.usesPortalHop || !live(view) || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        ensurePortalWindowOpenPatched(view, url)
        if (isLoading || networkErrorHost != null) return
        if (!GuidedPortalSyncReducer.isPortalHop(url)) return
        val hopScript = task.portalHopScript() ?: return
        if (GuidedPortalSyncReducer.shouldShowOverlay(guidedState) &&
            guidedState.phase == GuidedSyncPhase.CONNECTING && !recoveryGuard.recoveredInRun) {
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

    fun retryGuidedTask(only: JwxtSection? = null) {
        val task = activeGuidedTask ?: return
        if (guidedDisposed) return
        cancelGuidedInFlight()
        recoveryGuard = PortalRecoveryGuardState()
        guidedLandingStalled = false
        retrySection = only
        discardStalePreview(currentUrl)
        previousRows = if (only == null) emptyList() else
            (guidedState.result?.sections ?: previousRows).map { it.copy(localExamTimes = null) }
        if (only == null || only == JwxtSection.SCHEDULE) {
            guidedParsedSchedule = null
            pendingScheduleSemesterLabel = null
        }
        pendingSchedule = null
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

    fun openEasyConnect(retryWhenBack: Boolean) {
        returnRetry.cancel()
        if (retryWhenBack) returnRetry.arm(guidedState, latestViewModel.state.value.portalOwner())
        if (!ExternalAppHelper.launchPackage(context, ExternalAppHelper.PKG_EASYCONNECT)) {
            returnRetry.cancel()
            latestMessage("未能打开 EasyConnect。")
        }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            val view = webViewHolder.value ?: return@LifecycleEventObserver
            if (!live(view)) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    returnRetry.onPause()
                    view.onPause()
                }
                Lifecycle.Event.ON_STOP -> {
                    val request = activeRequest
                    val interrupted = when {
                        request == null -> pendingCardRead
                        request.kind == "ecard_auto" && !request.processing -> PendingCardRead(lastAutoUrl, request.owner)
                        else -> null
                    }
                    pendingAutoSync?.let { view.removeCallbacks(it) }
                    pendingAutoSync = null
                    if (request != null) {
                        cancelGuidedInFlight(view)
                        request.guidedAttemptId?.let {
                            guidedState = GuidedPortalSyncReducer.onSyncFailed(guidedState, it, "已离开同步页面，请重试。")
                        }
                    }
                    pendingCardRead = interrupted
                    if (interrupted != null) lastAutoUrl = ""
                }
                Lifecycle.Event.ON_RESUME -> {
                    view.onResume()
                    if (returnRetry.consume(guidedState, latestViewModel.state.value.portalOwner())) {
                        if (isGuidedMode && !guidedState.manualWebMode &&
                            guidedState.phase in setOf(GuidedSyncPhase.NETWORK_ERROR, GuidedSyncPhase.FAILED)) {
                            retryGuidedTask(retrySection)
                        } else if (!isGuidedMode && (recoveryMode || paymentCodeOnly)) {
                            navigateTo(if (PortalSyncOrigin.isEcardLogin(currentUrl)) SitPortalUrls.ECARD_RECOVERY_PORTAL else currentUrl)
                        }
                    } else if (!isLoading) {
                        if (guidedState.phase == GuidedSyncPhase.CONNECTING) scheduleGuidedSync(view, currentUrl)
                        val interrupted = pendingCardRead
                        if (interrupted?.matches(view.url, latestViewModel.state.value.portalOwner()) == true) {
                            scheduleEcardSync(view, interrupted.url)
                        }
                    }
                }
                else -> Unit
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

    suspend fun receivePortalResult(view: WebView, request: PortalRequest, payload: String) {
        val kind = request.kind
        val attempt = request.guidedAttemptId
        val ownerEpoch = request.sessionEpoch
        val vm = latestViewModel
        val snapshot = vm.state.value
        if (request.origin == PortalSyncOrigin.forKind("jwxt_all")) jwxtOwner = request.owner
        fun valid() = current(request, view)

        fun complete(result: GuidedSecondClassResult) {
            if (attempt != null) {
                guidedState = GuidedPortalSyncReducer.onSyncCompleted(guidedState, attempt, result)
            } else {
                latestMessage(result.summaryMessage)
            }
        }

        fun fail(message: String, times: LocalExamTimes? = null) {
            val clean = GuidedPortalSyncReducer.stripJwxtAuthPrefix(message)
            if (attempt != null) {
                guidedState = GuidedPortalSyncReducer.onSyncFailed(guidedState, attempt, clean, times)
            } else {
                latestMessage(clean)
            }
        }

        fun scheduleRow(sched: ParsedPortalSchedule, semester: String = ""): GuidedSectionRow {
            val count = sched.courses.size + sched.onlineCandidates.size
            return GuidedSectionRow(
                label = "教务课表", status = SecondClassSyncStatus.PARTIAL,
                detail = "已识别 $count 门课$semester（${sched.sessions.size} 个时段），待核对导入",
                badgeOverride = "待核对"
            )
        }

        when (kind) {
            "schedule" -> {
                val parsed = readPortalData(::valid) {
                    SitPortalParser.parseZhengfangScheduleJson(payload, snapshot.settings)
                } ?: return
                parsed.onSuccess { sched ->
                    if (attempt != null) {
                        guidedParsedSchedule = sched
                        complete(GuidedPortalSyncReducer.buildJwxtGuidedResult(
                            "教务课表已获取", "请核对并导入教务课表", listOf(scheduleRow(sched))
                        ))
                    }
                    pendingSchedule = sched
                }.onFailure { err ->
                    val reason = err.message ?: "未能识别教务课表，请重试或查看个人课表页。"
                    if (attempt != null && GuidedPortalSyncReducer.isJwxtAuthErrorMessage(reason)) {
                        tryAutoRecoverViaPortal(view, currentUrl, reason, attempt)
                    } else fail(reason)
                }
            }
            "exams", "grades" -> {
                val row = if (kind == "exams") {
                    val samples = if (BuildConfig.DEBUG && EcardPaymentCodeClient.hasKey()) LocalExamTimes() else null
                    val read = readPortalData(::valid) {
                        SitPortalParser.readExams(Result.success(payload), snapshot.courses, samples)
                    } ?: return
                    vm.importExamRow(read.result, read.stats, read.examDiagnostic,
                        read.pendingExamSnapshot, read.unconfirmedPendingExams)
                        .copy(localExamTimes = samples?.takeIf { it.hasSamples })
                } else {
                    val read = readPortalData(::valid) { SitPortalParser.readGrades(Result.success(payload)) } ?: return
                    vm.importGradeRow(read.result, read.stats)
                }
                currentCoroutineContext().ensureActive()
                if (!valid()) return
                if (attempt == null) manualReport = row
                else if (row.status == SecondClassSyncStatus.FAILED) fail(row.detail, row.localExamTimes)
                else complete(GuidedPortalSyncReducer.buildJwxtGuidedResult(
                    "${row.label}同步完成", "${row.label}部分同步", listOf(row)
                ))
            }
            "jwxt_all" -> {
                val only = retrySection.takeIf { attempt != null }
                val samples = if (BuildConfig.DEBUG && (only == null || only == JwxtSection.EXAMS) &&
                    EcardPaymentCodeClient.hasKey()) LocalExamTimes() else null
                val parsed = readPortalData(::valid) {
                    SitPortalParser.parseJwxtAllJson(payload, snapshot.settings, snapshot.courses, samples)
                } ?: return
                val localTimes = samples?.takeIf { it.hasSamples }
                fun report(fresh: List<GuidedSectionRow>) = complete(GuidedPortalSyncReducer.buildJwxtGuidedResult(
                    "教务同步完成", "教务部分同步完成", JwxtSyncReport.combine(previousRows, fresh, only)
                ))
                val bundle = parsed.getOrElse { err ->
                    val reason = err.message ?: "一键同步教务失败，请查看网页后重试。"
                    when {
                        attempt != null && GuidedPortalSyncReducer.isJwxtAllFailureAuthError(reason) ->
                            tryAutoRecoverViaPortal(view, currentUrl, reason, attempt)
                        only != null -> report(listOf(JwxtSyncReport.failed(only, reason).copy(localExamTimes = localTimes)))
                        else -> fail(reason, localTimes)
                    }
                    return
                }
                if (attempt != null && GuidedPortalSyncReducer.isAllJwxtSectionsAuthFailed(bundle)) {
                    tryAutoRecoverViaPortal(view, currentUrl, "正方教务认证已失效，请从融合门户重新进入。", attempt)
                    return
                }
                val fresh = mutableListOf<GuidedSectionRow>()
                val sched = bundle.schedule.getOrNull().takeIf { only == null || only == JwxtSection.SCHEDULE }
                if (only == null || only == JwxtSection.SCHEDULE) {
                    val semester = bundle.queriedSemesterLabel.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                    fresh += if (sched != null) scheduleRow(sched, semester) else JwxtSyncReport.failed(
                        JwxtSection.SCHEDULE, bundle.schedule.exceptionOrNull()?.message ?: "未能识别教务课表"
                    )
                }
                if (only == null || only == JwxtSection.EXAMS) {
                    if (!valid()) return
                    fresh += vm.importExamRow(bundle.exams, bundle.examStats, bundle.examDiagnostic,
                        bundle.pendingExamSnapshot, bundle.unconfirmedPendingExams)
                        .copy(localExamTimes = localTimes)
                    currentCoroutineContext().ensureActive()
                }
                if (only == null || only == JwxtSection.GRADES) {
                    if (!valid()) return
                    fresh += vm.importGradeRow(bundle.grades, bundle.gradeStats)
                    currentCoroutineContext().ensureActive()
                }
                if (!valid()) return
                report(fresh)
                if (sched != null) {
                    if (attempt != null) guidedParsedSchedule = sched
                    pendingScheduleSemesterLabel = bundle.queriedSemesterLabel.ifBlank { null }
                    pendingSchedule = sched
                }
            }
            "ecard", "ecard_auto" -> {
                val result = vm.syncEcardFromPortalJson(
                    rawJson = payload, expectedSessionEpoch = ownerEpoch, clearAutoSyncPause = true
                )
                currentCoroutineContext().ensureActive()
                if (activeRequest != request || !live(view)) return
                val error = result.exceptionOrNull()
                if (kind == "ecard_auto") {
                    if (error is ScheduleRepository.StaleEcardSessionException || !recoveryMode) return
                    recoveryResult = result.getOrNull()?.message() ?: "未能更新校园卡，请确认已登录后重试。"
                    if (paymentCodeOnly && result.isSuccess) {
                        recoveryMode = false
                        result.getOrNull()?.message()?.let(latestMessage)
                        if (!PortalFlow.isPaymentPage(currentUrl)) navigateTo(SitPortalUrls.ECARD_QRCODE)
                    }
                } else if (attempt != null) {
                    result.onSuccess { complete(GuidedPortalSyncReducer.buildEcardGuidedResult(it)) }
                        .onFailure { err ->
                            val stale = err is ScheduleRepository.StaleEcardSessionException
                            val reason = if (stale) "校园卡登录状态已变更，请点击「重试」重新同步。"
                                else err.message ?: "同步校园卡失败，请从融合门户重新进入。"
                            if (!stale && listOf("无访问权限", "未登录", "账号归属", "未能识别", "未检测到").any { reason.contains(it) }) {
                                tryAutoRecoverViaPortal(view, currentUrl, reason, attempt)
                            } else fail(reason)
                        }
                } else {
                    if (error is ScheduleRepository.StaleEcardSessionException &&
                        ownerEpoch != null && !vm.isEcardSessionEpochValid(ownerEpoch)) return
                    val text = result.getOrNull()?.message() ?: error?.message ?: "同步校园卡失败，请确认已登录后重试。"
                    if (recoveryMode) recoveryResult = text
                    latestMessage(text)
                }
            }
            "second_class_all" -> {
                val result = vm.syncAllSecondClassDetailed(payload, ownerEpoch) { records, activities ->
                    val prompt = UnboundPrompt(records, activities)
                    if (!valid()) return@syncAllSecondClassDetailed false
                    unboundPrompt = prompt
                    try {
                        prompt.answer.await() && valid()
                    } finally {
                        if (unboundPrompt === prompt) unboundPrompt = null
                    }
                }
                currentCoroutineContext().ensureActive()
                if (activeRequest != request || !live(view)) return
                result.onSuccess { complete(it) }.onFailure { err ->
                    fail(err.message ?: "一键同步第二课堂失败，请查看学工页面后重试。")
                }
            }
            "second_class_summary", "second_class_records", "campus_activities" -> {
                val result = when (kind) {
                    "second_class_summary" -> vm.syncSecondClassSummaryFromPortalJson(payload, ownerEpoch)
                    "second_class_records" -> vm.syncSecondClassRecordsFromPortalJson(payload, ownerEpoch)
                    else -> vm.syncAppliedActivitiesFromPortalJson(payload, ownerEpoch)
                }
                currentCoroutineContext().ensureActive()
                if (activeRequest != request || !live(view)) return
                latestMessage(result.getOrNull() ?: result.exceptionOrNull()?.message ?: "同步失败，请查看网页后重试。")
            }
        }
    }

    suspend fun receivePortalError(view: WebView, request: PortalRequest, error: String) {
        val kind = request.kind
        val attempt = request.guidedAttemptId
        val label = when (kind) {
            "schedule" -> "课表"
            "exams" -> "考试"
            "grades" -> "成绩"
            "jwxt_all" -> "教务数据"
            "second_class_summary" -> "第二课堂学分"
            "second_class_records" -> "认定明细"
            "campus_activities" -> "已报名活动"
            "ecard", "ecard_auto" -> "校园卡"
            else -> "第二课堂"
        }
        if (kind == "ecard" || kind == "ecard_auto") {
            val epoch = request.sessionEpoch
            val valid = epoch != null && latestViewModel.isEcardSessionEpochValid(epoch)
            if (!current(request, view)) return
            if (!valid) {
                if (attempt != null) guidedState = GuidedPortalSyncReducer.onSyncFailed(
                    guidedState, attempt, "校园卡登录状态已变更，请重新同步。"
                )
                return
            }
            if (kind == "ecard_auto" && !recoveryMode) return
            if (recoveryMode) recoveryResult = "未能更新校园卡，请确认已登录后重试。"
        }
        val network = error.startsWith("XG_NETWORK_ERROR:")
        val clean = GuidedPortalSyncReducer.stripJwxtAuthPrefix(error)
            .removePrefix("ECARD_AUTH_EXPIRED:").removePrefix("XG_AUTH_EXPIRED:").removePrefix("XG_NETWORK_ERROR:")
        val reason = if (network) "$clean。${PortalFlow.NETWORK_HINT}" else "提取${label}失败：$clean"
        when {
            attempt == null -> latestMessage(reason)
            network -> guidedState = GuidedPortalSyncReducer.onNetworkError(guidedState, GuidedPortalTask.SECOND_CLASS_ALL.hostLabel)
            activeGuidedTask?.usesPortalHop == true && (GuidedPortalSyncReducer.isJwxtAuthErrorMessage(error) ||
                error.startsWith("ECARD_AUTH_EXPIRED:") || error.contains("登录凭证")) ->
                tryAutoRecoverViaPortal(view, currentUrl, reason, attempt)
            else -> guidedState = GuidedPortalSyncReducer.onSyncFailed(guidedState, attempt, reason)
        }
    }

    fun handleLoadError(view: WebView, request: WebResourceRequest, code: Int? = null, http: Int? = null) {
        if (!live(view)) return
        val failed = request.url.toString()
        val denied = http == 401 || http == 403
        val unreachable = code == WebViewClient.ERROR_HOST_LOOKUP || code == WebViewClient.ERROR_CONNECT
        if (!request.isForMainFrame) {
            val active = activeRequest ?: return
            if ((unreachable || denied) && active.kind == "second_class_all" && !active.processing &&
                current(active, view)) {
                SitJsScripts.secondClassFrameFailure(active.scriptMarker, failed, denied)?.let {
                    view.evaluateJavascript(it, null)
                }
            }
            return
        }
        if (GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(recoveryGuard, failed)) return
        if (failed.substringBefore('#').trimEnd('/') != currentUrl.substringBefore('#').trimEnd('/') &&
            failed.substringBefore('#') != view.url?.substringBefore('#')) return
        val host = request.url.host ?: activeGuidedTask?.hostLabel ?: "学校系统"
        isLoading = false
        networkErrorHost = host
        if (guidedState.phase in setOf(GuidedSyncPhase.RESULT, GuidedSyncPhase.FAILED, GuidedSyncPhase.NETWORK_ERROR) &&
            !guidedState.manualWebMode) return
        cancelGuidedInFlight(view)
        val task = activeGuidedTask ?: return
        recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
        guidedState = when {
            denied -> GuidedPortalSyncReducer.onSyncFailed(
                guidedState, guidedState.attemptId, "${task.systemName}登录已失效或无访问权限，请查看网页并重新登录。"
            )
            http != null -> GuidedPortalSyncReducer.onSyncFailed(
                guidedState, guidedState.attemptId, "学校页面返回 HTTP $http，请稍后重试或查看网页。"
            )
            code == WebViewClient.ERROR_TIMEOUT -> GuidedPortalSyncReducer.onNetworkError(guidedState, host)
                .copy(failureMessage = "连接超时，学校系统可能响应较慢。${PortalFlow.NETWORK_HINT}")
            else -> GuidedPortalSyncReducer.onNetworkError(guidedState, host)
        }
    }

    BackHandler {
        if (guidedOverlayVisible) {
            closePortal()
        } else {
            val wv = webViewHolder.value
            if (wv != null && wv.canGoBack()) {
                interruptNavigation()
                wv.goBack()
            } else {
                closePortal()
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
                    IconButton(onClick = ::closePortal) { Icon(Icons.Filled.Close, contentDescription = "关闭网页") }
                    if (!guidedOverlayVisible) {
                        IconButton(onClick = { interruptNavigation(); webViewHolder.value?.goBack() }, enabled = canGoBack) {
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
                                returnRetry.cancel()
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
                            interruptNavigation()
                            networkErrorHost = null
                            lastAutoUrl = ""
                            recoveryResult = null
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
                            guidedState.statusDetail,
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
                            if (activeRequest?.kind == "ecard_auto") "正在同步校园卡…" else recoveryResult ?: when {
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
                                } else if (guidedState.phase == GuidedSyncPhase.FAILED && guidedState.failureMessage != null) {
                                    guidedState.failureMessage.orEmpty()
                                } else if (paymentCodeOnly && isPublicEcard) {
                                    "暂时无法加载学校付款码。请检查网络后刷新，或连接校园网 / EasyConnect 后从「业务系统 → 校园卡业务」重新进入校园卡。"
                                } else if (isPublicEcard) {
                                    "无法访问 ${networkErrorHost}：电子校园卡页面正常情况下无需校内 VPN，请检查设备网络或代理设置后点击刷新重试。"
                                } else {
                                    "无法访问 ${networkErrorHost}。${PortalFlow.NETWORK_HINT}"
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
                                    Text("前往融合门户")
                                }
                                if ((paymentCodeOnly || ecardLoginPage || !isPublicEcard) &&
                                    ExternalAppHelper.isInstalled(context, ExternalAppHelper.PKG_EASYCONNECT)
                                ) {
                                    OutlinedButton(onClick = {
                                        if (ecardLoginPage) recoveryMode = true
                                        openEasyConnect(recoveryMode || paymentCodeOnly)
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
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                                WebViewCompat.addWebMessageListener(
                                    this, PORTAL_MESSAGE_OBJECT, PortalSyncOrigin.allowed
                                ) { view, webMessage, sourceOrigin, isMainFrame, _ ->
                                    val active = activeRequest ?: return@addWebMessageListener
                                    if (active.processing || !current(active, view) ||
                                        !active.acceptsFrame(view.url, sourceOrigin.toString(), isMainFrame)
                                    ) return@addWebMessageListener
                                    val raw = runCatching { webMessage.data }.getOrNull() ?: return@addWebMessageListener
                                    scope.launch {
                                        val reply = active.decode(raw) ?: return@launch
                                        if (!current(active, view)) return@launch
                                        // Only the first matching reply claims this request. All work, including any
                                        // confirmation dialog, stays in this cancellable job until the result is shown.
                                        val claimed = active.copy(processing = true)
                                        activeRequest = claimed
                                        activeSyncJob = currentCoroutineContext()[Job]
                                        try {
                                            if (reply.isError) receivePortalError(view, claimed, reply.payload)
                                            else receivePortalResult(view, claimed, reply.payload)
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            if (activeRequest == claimed && live(view)) {
                                                val reason = "未能处理同步结果，请重试。"
                                                claimed.guidedAttemptId?.let {
                                                    guidedState = GuidedPortalSyncReducer.onSyncFailed(guidedState, it, reason)
                                                } ?: latestMessage(reason)
                                            }
                                        } finally {
                                            if (activeRequest == claimed) {
                                                if (claimed.guidedAttemptId != null && live(view) &&
                                                    guidedState.attemptId == claimed.guidedAttemptId &&
                                                    guidedState.phase == GuidedSyncPhase.SYNCING) {
                                                    guidedState = GuidedPortalSyncReducer.onSyncFailed(
                                                        guidedState, claimed.guidedAttemptId, "页面或账号已变化，请重新同步。"
                                                    )
                                                }
                                                activeRequest = null
                                                activeSyncJob = null
                                            }
                                        }
                                    }
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    if (!live(view)) return true
                                    if (request.isForMainFrame) paymentWindow.entering(request.url.toString())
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
                                    if (!live(view)) return
                                    discardStalePreview(url)
                                    paymentWindow.entering(url)
                                    val hitSubSystemLogin = activeGuidedTask != null && (
                                        (activeGuidedTask == GuidedPortalTask.ECARD_SYNC && PortalSyncOrigin.isEcardLogin(url)) ||
                                            (activeGuidedTask.isJwxtTask && PortalSyncOrigin.isJwxtLogin(url))
                                        )
                                    if (hitSubSystemLogin && activeGuidedTask != null && !guidedState.manualWebMode &&
                                        guidedState.phase !in setOf(GuidedSyncPhase.RESULT, GuidedSyncPhase.NETWORK_ERROR, GuidedSyncPhase.FAILED)) {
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
                                        currentUrl = url
                                        urlInput = url
                                    }
                                }

                                override fun onPageCommitVisible(view: WebView, url: String?) {
                                    if (live(view) && view.url == url) paymentWindow.visible(url)
                                }

                                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                    if (!live(view)) return
                                    if (!url.isNullOrBlank()) {
                                        discardStalePreview(url)
                                        paymentWindow.entering(url)
                                        if (!isLoading && !PortalFlow.isPaymentPage(url) && paymentWindow.isProtecting) {
                                            view.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                                                override fun onComplete(requestId: Long) {
                                                    if (live(view) && !isLoading && view.url == url) paymentWindow.visible(url)
                                                }
                                            })
                                        }
                                        val allowRecovery = !guidedState.manualWebMode &&
                                            guidedState.phase !in setOf(GuidedSyncPhase.RESULT, GuidedSyncPhase.NETWORK_ERROR, GuidedSyncPhase.FAILED)
                                        if (allowRecovery && activeGuidedTask == GuidedPortalTask.ECARD_SYNC && PortalSyncOrigin.isEcardLogin(url)) {
                                            tryAutoRecoverViaPortal(
                                                view = view,
                                                triggerUrl = url,
                                                failureMessage = "电子校园卡登录已失效，请从融合门户点击「业务系统 → 校园卡业务」重新进入。"
                                            )
                                            return
                                        }
                                        if (PortalSyncOrigin.isEcardLogin(url) || PortalSyncOrigin.isJwxtLogin(url) || SitLoginPage.matches(url)) {
                                            cancelGuidedInFlight(view)
                                            if (activeGuidedTask != null && guidedState.phase == GuidedSyncPhase.SYNCING) {
                                                guidedState = GuidedPortalSyncReducer.onPageStarted(guidedState, url, activeGuidedTask)
                                            }
                                            recoveryResult = null
                                        }
                                        if (allowRecovery && activeGuidedTask?.isJwxtTask == true && PortalSyncOrigin.isJwxtLogin(url)) {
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
                                    if (!live(view) || (!url.isNullOrBlank() && !view.url.isNullOrBlank() && view.url != url)) return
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
                                    if (activeGuidedTask != null && !guidedState.manualWebMode &&
                                        guidedState.phase == GuidedSyncPhase.CONNECTING && PortalFlow.isVpnLanding(url, pageTitle)) {
                                        cancelGuidedInFlight(view)
                                        guidedState = PortalFlow.vpnRedirect(guidedState, activeGuidedTask)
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
                                    discardStalePreview(finishedUrl)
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
                                    handleLoadError(view, request, code = error.errorCode)
                                }

                                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                    handleLoadError(view, request, http = response.statusCode)
                                }
                            }
                            webViewHolder.value = this
                            paymentWindow.entering(currentUrl)
                            loadUrl(currentUrl)
                        }
                    }
                    )

                    if (guidedOverlayVisible && activeGuidedTask != null) {
                        GuidedSecondClassOverlay(
                            state = guidedState,
                            landingStalled = guidedLandingStalled,
                            easyConnectInstalled = ExternalAppHelper.isInstalled(context, ExternalAppHelper.PKG_EASYCONNECT),
                            onDone = ::closePortal,
                            onRetry = { retryGuidedTask(if (guidedState.phase == GuidedSyncPhase.RESULT) null else retrySection) },
                            onRetrySection = { retryGuidedTask(it) },
                            onSwitchToWeb = {
                                returnRetry.cancel()
                                recoveryGuard = GuidedPortalSyncReducer.onLeftLoginRedirect(recoveryGuard)
                                guidedState = GuidedPortalSyncReducer.toggleManualWebMode(guidedState, showWeb = true)
                            },
                            onOpenEasyConnect = { openEasyConnect(retryWhenBack = true) },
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
                        webViewHolder.value?.let { wv ->
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                                WebViewCompat.removeWebMessageListener(wv, PORTAL_MESSAGE_OBJECT)
                            }
                            wv.webViewClient = WebViewClient()
                            wv.stopLoading()
                            (wv.parent as? ViewGroup)?.removeView(wv)
                            wv.destroy()
                        }
                        webViewHolder.value = null
                        paymentWindow.restore()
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
                                    retrySection = null
                                    previousRows = emptyList()
                                    guidedParsedSchedule = null
                                    pendingScheduleSemesterLabel = null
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

    unboundPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { prompt.answer.complete(false) },
            title = { Text("替换归属不明的二课数据？") },
            text = {
                Text("无法确认旧数据是否属于当前学号。继续会用本次完整结果替换旧学工汇总、${prompt.records} 条明细和 ${prompt.activities} 项活动，手填记录保留。若不确定，请先取消并导出备份。")
            },
            confirmButton = {
                TextButton(onClick = { prompt.answer.complete(true) }) {
                    Text("确认替换", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { prompt.answer.complete(false) }) { Text("保留旧数据") }
            }
        )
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

    manualReport?.let { row ->
        AlertDialog(
            onDismissRequest = { manualReport = null },
            title = { Text(row.label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(row.detail)
                    ExamDiagnosticButton(row.examDiagnostic)
                    LocalExamTimeButton(row.localExamTimes)
                }
            },
            confirmButton = { TextButton(onClick = { manualReport = null }) { Text("知道了") } }
        )
    }

    pendingSchedule?.let { parsed ->
        var includeOnline by remember(parsed) { mutableStateOf(true) }
        var preserveLocal by remember(parsed) { mutableStateOf(true) }
        var archiveBeforeReplace by remember(parsed) { mutableStateOf(parsed.skippedCount > 0) }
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
                    Text(JwxtSyncReport.scheduleRead(parsed), style = MaterialTheme.typography.bodySmall)
                    if (parsed.skippedCount > 0 && latestState.courses.isNotEmpty()) {
                        Text("有未识别的课程。覆盖可能移除原有时段，建议先归档或只追加。",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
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
                    if (scheduleDiff == null) {
                        val added = parsed.courses.size + if (includeOnline) parsed.onlineCandidates.size else 0
                        Text("新增 $added 门 · 更新 0 门 · 未变 0 门", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val summaryLine = if (scheduleDiff.hasChanges) {
                                    buildString {
                                        append("按覆盖预览：新增 ${scheduleDiff.addedCourses.size} 门")
                                        append(" · 变动 ${scheduleDiff.updatedCourses.size} 门")
                                        append(" · 未变 ${scheduleDiff.unchangedCourses.size} 门")
                                        if (scheduleDiff.removedScheduledCourses.isNotEmpty()) {
                                            append(" · 本次缺少 ${scheduleDiff.removedScheduledCourses.size} 门")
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
                                scheduleDiff.changes.forEach { change ->
                                    Text(JwxtSyncReport.courseChange(change), style = MaterialTheme.typography.bodySmall)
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
                        if (importing || pendingSchedule !== parsed || discardStalePreview(currentUrl)) return@TextButton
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
                                                JwxtSyncReport.scheduleSaved(target, "已追加 $count 项课程内容")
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
                    TextButton(enabled = !importing && (parsed.courses.isNotEmpty() || includeOnline), onClick = {
                        if (importing || pendingSchedule !== parsed || discardStalePreview(currentUrl)) return@TextButton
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
                                                JwxtSyncReport.scheduleSaved(target, "已导入 $count 门教务课程")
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

private class UnboundPrompt(val records: Int, val activities: Int) {
    val answer = CompletableDeferred<Boolean>()
}
