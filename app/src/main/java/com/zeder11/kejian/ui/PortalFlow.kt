package com.zeder11.kejian.ui

import com.zeder11.kejian.sit.PortalSyncOrigin
import com.zeder11.kejian.sit.SitLoginPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI

internal object PortalFlow {
    const val CONNECT_TIMEOUT_MS = 20_000L
    const val NETWORK_HINT = "请检查校园网或 EasyConnect，再点「重试」。使用模拟器时，请检查电脑上的 VPN。"

    fun networkMessage(host: String?): String = when (host?.lowercase()) {
        GuidedPortalTask.ECARD_SYNC.hostLabel ->
            "校园卡页面连接失败。请检查设备网络并重试，登录失效时可从融合门户重新进入。"
        "my.sit.edu.cn", "portal.sit.edu.cn" -> "暂时无法打开融合门户。$NETWORK_HINT"
        "authserver.sit.edu.cn" -> "暂时无法打开统一认证。$NETWORK_HINT"
        else -> NETWORK_HINT
    }

    // Identification only. Neither landing host is a trusted message source.
    fun isVpnLanding(url: String?, title: String? = null): Boolean {
        val uri = url?.let { runCatching { URI(it) }.getOrNull() } ?: return false
        if (uri.scheme != "https" || uri.userInfo != null || uri.port !in setOf(-1, 443)) return false
        return when (uri.host?.lowercase()) {
            "myvpn.sit.edu.cn" -> true
            "file.sit.edu.cn" -> {
                val path = uri.path.orEmpty().trim('/').lowercase()
                Regex("""(?:web)?vpn(?:\.html?|/index\.html?)?""").matches(path) ||
                    Regex("""(?i)(?:上海应用技术大学\s*)?(?:WebVPN|VPN|EasyConnect)\s*(?:登录|认证|入口|网关)(?:系统|平台)?""")
                        .matches(title.orEmpty().trim())
            }
            else -> false
        }
    }

    fun canReuseJwxtPreview(previous: PortalOwner, current: PortalOwner, url: String?): Boolean =
        previous == current && !PortalSyncOrigin.isJwxtLogin(url) && !SitLoginPage.matches(url)

    fun isPaymentPage(url: String?): Boolean {
        if (!PortalSyncOrigin.isEcardBusinessPage(url)) return false
        val uri = URI(url)
        fun hasPaymentQuery(query: String?) = query.orEmpty().split('&').any {
            it.substringBefore('=').lowercase() in setOf("type", "tab", "page") &&
                it.substringAfter('=').lowercase() in setOf("qrcode", "paycode")
        }
        if (hasPaymentQuery(uri.query) || hasPaymentQuery(uri.fragment?.substringAfter('?', ""))) return true
        return listOf(uri.path, uri.fragment).any { route ->
            route.orEmpty().substringBefore('?').split('/').any {
                it.equals("qrcode", true) || it.equals("payCode", true)
            }
        }
    }

    fun vpnRedirect(state: GuidedSyncState, task: GuidedPortalTask): GuidedSyncState =
        GuidedPortalSyncReducer.onNetworkError(state, task.hostLabel).copy(
            failureMessage = "学校将访问转到了 VPN 入口，尚未进入${task.systemName}。$NETWORK_HINT"
        )

    fun connectionExpired(
        state: GuidedSyncState, task: GuidedPortalTask, attemptId: Long, loading: Boolean
    ): GuidedSyncState {
        if (state.attemptId != attemptId || state.phase != GuidedSyncPhase.CONNECTING || state.manualWebMode) return state
        val reason = if (loading) "连接超时，学校系统可能响应较慢。"
            else "门户未跳转到${task.systemName}。可点「查看网页」处理公告或登录提示。"
        return GuidedPortalSyncReducer.onNetworkError(state, task.hostLabel).copy(
            failureMessage = reason + NETWORK_HINT
        )
    }

    fun failureTitle(message: String?): String = when {
        GuidedPortalSyncReducer.isJwxtAuthErrorMessage(message) -> "登录已失效或无访问权限"
        message.orEmpty().contains("超时") -> "数据加载超时"
        else -> "同步未完成"
    }
}

internal data class PortalOwner(val studentId: String, val secondClassOwner: String, val syncEpoch: Long)

/** Only resume an unclaimed automatic read on the same foreground page and account. */
internal data class PendingCardRead(val url: String, val owner: PortalOwner) {
    fun matches(currentUrl: String?, currentOwner: PortalOwner): Boolean =
        currentUrl == url && currentOwner == owner && PortalSyncOrigin.isEcardBusinessPage(url)
}

internal fun UiState.portalOwner() = PortalOwner(
    campusProfile.studentId.trim(), secondClassConfig.summary?.ownerStudentId.orEmpty().trim(), secondClassConfig.syncEpoch
)

/** Only an explicit launch followed by an actual departure can arm one foreground retry. */
internal class PortalReturnRetry {
    private var pending: Pair<GuidedSyncState, PortalOwner>? = null
    private var paused = false

    fun arm(state: GuidedSyncState, owner: PortalOwner) {
        pending = state to owner
        paused = false
    }

    fun onPause() {
        paused = pending != null
    }

    fun consume(state: GuidedSyncState, owner: PortalOwner): Boolean {
        val retry = paused && pending == (state to owner)
        cancel()
        return retry
    }

    fun cancel() {
        pending = null
        paused = false
    }
}

@Serializable
internal data class PortalMessage(val requestId: String, val kind: String, val payload: String, val isError: Boolean)

internal data class PortalRequest(
    val id: String,
    val kind: String,
    val origin: String,
    val owner: PortalOwner,
    val sessionEpoch: Long? = null,
    val guidedAttemptId: Long? = null,
    val processing: Boolean = false,
    val scriptMarker: String = java.util.UUID.randomUUID().toString()
) {
    fun acceptsFrame(url: String?, source: String, isMainFrame: Boolean): Boolean =
        isMainFrame && PortalSyncOrigin.of(source) == origin && PortalSyncOrigin.of(url) == origin &&
            !PortalSyncOrigin.isEcardLogin(url) && !PortalSyncOrigin.isJwxtLogin(url)

    fun isCurrent(active: PortalRequest?, state: GuidedSyncState, account: PortalOwner, live: Boolean): Boolean =
        live && this == active && owner == account &&
            (guidedAttemptId == null || (guidedAttemptId == state.attemptId && state.phase == GuidedSyncPhase.SYNCING))

    suspend fun decode(raw: String): PortalMessage? = withContext(Dispatchers.Default) {
        runCatching { Json.decodeFromString<PortalMessage>(raw) }.getOrNull()
            ?.takeIf { it.requestId == id && it.kind == kind }
    }
}

/** Check on the UI dispatcher before reading and immediately before the caller can import. */
internal suspend fun <T> readPortalData(current: () -> Boolean, parse: suspend () -> T): T? {
    if (!current()) return null
    val parsed = withContext(Dispatchers.Default) { parse() }
    currentCoroutineContext().ensureActive()
    return parsed.takeIf { current() }
}

/** Native and web payment screens can briefly own the same Activity window. */
internal class PaymentWindowState {
    var original: Pair<Boolean, Float>? = null
    var users: Int = 0
}

/** Protect before loading the code. Restore only when its replacement is visible. */
internal class PortalPaymentWindow(
    private val capture: () -> Pair<Boolean, Float>,
    private val shared: PaymentWindowState = PaymentWindowState(),
    private val apply: (Boolean, Float) -> Unit
) {
    var isProtecting = false
        private set

    fun protect() {
        if (isProtecting) return
        if (shared.users == 0) {
            shared.original = capture()
            apply(true, 0.92f)
        }
        shared.users++
        isProtecting = true
    }

    fun entering(url: String?) {
        if (PortalFlow.isPaymentPage(url)) protect()
    }

    fun visible(url: String?) {
        if (url.isNullOrBlank()) return
        if (PortalFlow.isPaymentPage(url)) protect() else restore()
    }

    fun restore() {
        if (!isProtecting) return
        isProtecting = false
        if (--shared.users > 0) return
        val (secure, brightness) = shared.original ?: return
        shared.original = null
        apply(secure, brightness)
    }
}
