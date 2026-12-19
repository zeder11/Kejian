package com.zeder11.kejian.ui

import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.sit.PortalSyncOrigin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PortalFlowTest {
    private val task = GuidedPortalTask.JWXT_ALL
    private val owner = PortalOwner("00000001", "00000001", 5L)
    private val connecting = GuidedPortalSyncReducer.initialState(task)

    @Test fun networkHintsNameTheFailingStepWithoutShowingTechnicalHostnames() {
        assertTrue(PortalFlow.networkMessage("my.sit.edu.cn").contains("融合门户"))
        assertTrue(PortalFlow.networkMessage("authserver.sit.edu.cn").contains("统一认证"))
        assertTrue(PortalFlow.networkMessage("xg.sit.edu.cn").contains("重试"))
        assertFalse(PortalFlow.networkMessage("ecard.sit.edu.cn").contains("VPN"))
        assertFalse(PortalFlow.networkMessage("other.invalid").contains("other.invalid"))
    }

    @Test fun previewIsBoundToTheCurrentLoginAndBothAccountSources() {
        val portal = SitPortalUrls.JWXT_HOME
        assertTrue(PortalFlow.canReuseJwxtPreview(owner, owner, portal))
        for (url in listOf("https://authserver.sit.edu.cn/authserver/login", "https://jwxt.sit.edu.cn/xtgl/login_slogin.html")) {
            assertFalse(url, PortalFlow.canReuseJwxtPreview(owner, owner, url))
        }
        for (other in listOf(owner.copy(syncEpoch = 6L), owner.copy(studentId = ""), owner.copy(secondClassOwner = "00000002"))) {
            assertFalse(PortalFlow.canReuseJwxtPreview(owner, other, portal))
        }
    }

    @Test fun resumeOnlyAnUnfinishedCardReadOnTheSamePageAndAccount() {
        val page = PendingCardRead(SitPortalUrls.ECARD_BILLS, owner)
        assertTrue(page.matches(SitPortalUrls.ECARD_BILLS, owner))
        assertFalse(page.matches(SitPortalUrls.ECARD_QRCODE, owner))
        assertFalse(page.matches(SitPortalUrls.ECARD_BILLS, owner.copy(studentId = "")))
        assertFalse(page.matches(SitPortalUrls.ECARD_BILLS, owner.copy(syncEpoch = 6L)))
        assertFalse(PendingCardRead(SitPortalUrls.JWXT_HOME, owner).matches(SitPortalUrls.JWXT_HOME, owner))
    }

    @Test
    fun vpnLandingIsNotAnAllowedOriginAndFileNoticesAreNotVpnPages() {
        for (url in listOf("https://myvpn.sit.edu.cn/", "https://MYVPN.sit.edu.cn:443/login",
            "https://file.sit.edu.cn/vpn/index.html")) {
            assertTrue(url, PortalFlow.isVpnLanding(url))
            assertNull(PortalSyncOrigin.of(url))
            assertFalse(GuidedPortalSyncReducer.isPortalHop(url))
        }
        assertTrue(PortalFlow.isVpnLanding("https://file.sit.edu.cn/", "上海应用技术大学 VPN 登录"))
        for (url in listOf(null, "about:blank", "https://myvpn.sit.edu.cn.example.org/",
            "https://fake@myvpn.sit.edu.cn/", "https://myvpn.sit.edu.cn:444/",
            "https://my.sit.edu.cn/?next=https://myvpn.sit.edu.cn/", "https://file.sit.edu.cn/",
            "https://file.sit.edu.cn/notice/2026.html?link=vpn", "https://file.sit.edu.cn/download/easyconnect.apk")) {
            assertFalse(url, PortalFlow.isVpnLanding(url, "普通公告"))
        }
        assertFalse(PortalFlow.isVpnLanding("https://file.sit.edu.cn/news", "VPN 升级通知"))
        assertFalse(PortalFlow.isVpnLanding("https://file.sit.edu.cn/vpn/guide.pdf", "VPN 登录使用说明"))
    }

    @Test
    fun redirectNeverRestartsDeadlineAndLateFinishDoesNotRearmAutomaticSync() {
        var state = connecting
        for (url in listOf("https://my.sit.edu.cn", "https://portal.sit.edu.cn", "https://file.sit.edu.cn/news")) {
            state = GuidedPortalSyncReducer.onPageStarted(state, url, task)
            assertEquals(connecting.attemptId, state.attemptId)
            assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        }
        val expired = PortalFlow.connectionExpired(state, task, state.attemptId, false)
        assertEquals(GuidedSyncPhase.NETWORK_ERROR, expired.phase)
        assertTrue(expired.failureMessage.orEmpty().contains("未跳转"))
        assertTrue(expired.failureMessage.orEmpty().contains("EasyConnect"))
        assertEquals(expired, GuidedPortalSyncReducer.onPageStarted(expired, SitPortalUrls.JWXT_HOME, task))
        assertFalse(GuidedPortalSyncReducer.shouldAutoTriggerSync(expired, SitPortalUrls.JWXT_HOME, false, null, true, task))
        val stillLoading = PortalFlow.connectionExpired(state, task, state.attemptId, true)
        assertTrue(stillLoading.failureMessage.orEmpty().contains("连接超时"))
        assertFalse(stillLoading.failureMessage.orEmpty().contains("未连接 VPN"))
        val login = GuidedPortalSyncReducer.onPageStarted(connecting, "https://authserver.sit.edu.cn/authserver/login", task)
        for (untouched in listOf(login, GuidedPortalSyncReducer.markAutoSyncStarted(state, task),
            GuidedPortalSyncReducer.startNewAttempt(state, task), state.copy(manualWebMode = true))) {
            assertEquals(untouched, PortalFlow.connectionExpired(untouched, task, connecting.attemptId, true))
        }
    }

    @Test
    fun vpnRedirectIsActionableButManualModeStillAllowsNavigation() {
        val vpn = GuidedPortalSyncReducer.onPageStarted(connecting, "https://myvpn.sit.edu.cn/", task)
        assertEquals(GuidedSyncPhase.NETWORK_ERROR, vpn.phase)
        assertTrue(vpn.failureMessage.orEmpty().contains("校园网"))
        assertTrue(vpn.failureMessage.orEmpty().contains("电脑"))
        val manual = GuidedPortalSyncReducer.toggleManualWebMode(vpn, true)
        assertEquals(GuidedSyncPhase.CONNECTING, GuidedPortalSyncReducer.onPageStarted(manual, SitPortalUrls.JWXT_HOME, task).phase)
        assertFalse(GuidedPortalSyncReducer.shouldShowOverlay(manual))
        assertEquals("登录已失效或无访问权限", PortalFlow.failureTitle("教务返回 HTTP 401"))
        assertEquals("数据加载超时", PortalFlow.failureTitle("学工系统加载超时，请重试"))
        assertEquals("同步未完成", PortalFlow.failureTitle("未能识别课表，请确认已登录"))
    }

    @Test
    fun explicitClientReturnIsConsumedOnceAndNeverAfterManualRetryOrAccountChange() {
        val gate = PortalReturnRetry()
        val error = GuidedPortalSyncReducer.onNetworkError(connecting, task.hostLabel)
        assertFalse(gate.consume(error, owner))
        gate.arm(error, owner)
        assertFalse(gate.consume(error, owner))
        gate.arm(error, owner)
        gate.onPause()
        assertTrue(gate.consume(error, owner))
        gate.onPause()
        assertFalse(gate.consume(error, owner))
        for ((state, account) in listOf(
            GuidedPortalSyncReducer.startNewAttempt(error, task) to owner,
            error.copy(manualWebMode = true) to owner,
            error.copy(phase = GuidedSyncPhase.RESULT) to owner,
            error to owner.copy(studentId = "00000002"), error to owner.copy(syncEpoch = 6L))) {
            gate.arm(error, owner)
            gate.onPause()
            assertFalse(gate.consume(state, account))
            assertFalse(gate.consume(error, owner))
        }
        gate.arm(error, owner)
        gate.onPause()
        gate.cancel()
        assertFalse(gate.consume(error, owner))
    }

    @Test
    fun onlyTheCurrentMainFrameRequestCanConsumeAReply() = runBlocking {
        val state = GuidedPortalSyncReducer.markAutoSyncStarted(connecting, task)
        val request = PortalRequest("r1", task.syncKind, SitPortalUrls.JWXT_HOME, owner, guidedAttemptId = state.attemptId)
        val reply = """{"requestId":"r1","kind":"jwxt_all","payload":"{}","isError":false}"""
        assertEquals("{}", request.decode(reply)?.payload)
        for (bad in listOf("", "{}", reply.replace("r1","r2"), reply.replace(task.syncKind, "grades"))) {
            assertNull(request.decode(bad))
        }
        fun accepts(url: String = request.origin, source: String = request.origin, main: Boolean = true) =
            request.acceptsFrame(url, source, main)
        assertTrue(accepts())
        assertFalse(accepts(main = false))
        assertFalse(accepts(source = "https://xg.sit.edu.cn"))
        assertFalse(accepts(url = "https://jwxt.sit.edu.cn/jwglxt/xtgl/login_slogin.html"))
        assertFalse(accepts(url = "https://myvpn.sit.edu.cn"))
        assertTrue(request.isCurrent(request, state, owner, true))
        assertFalse(request.isCurrent(request.copy(id = "r2"), state, owner, true))
        assertFalse(request.isCurrent(request, state, owner, false))
        assertFalse(request.isCurrent(request, state.copy(phase = GuidedSyncPhase.FAILED), owner, true))
        assertFalse(request.isCurrent(request, GuidedPortalSyncReducer.startNewAttempt(state, task), owner, true))
        assertFalse(request.isCurrent(request, state, owner.copy(syncEpoch = 6L), true))
        assertFalse(request.isCurrent(request, state, owner.copy(studentId = ""), true))
    }

    @Test
    fun interruptedBackgroundReadNeverReachesTheWrite() = runBlocking {
        for (event in listOf("normal", "retry", "switch", "close", "cancel")) {
            val start = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val request = PortalRequest("r1", task.syncKind, SitPortalUrls.JWXT_HOME, owner, guidedAttemptId = 1L)
            var active = request
            var account = owner
            var live = true
            var state = GuidedPortalSyncReducer.markAutoSyncStarted(connecting, task)
            val uiThread = Thread.currentThread()
            var written = false
            val job = launch {
                val parsed = readPortalData({ request.isCurrent(active, state, account, live) }) {
                    start.complete(Unit)
                    finish.await()
                    assertNotSame(uiThread, Thread.currentThread())
                    "payload"
                } ?: return@launch
                written = parsed == "payload"
            }
            start.await()
            when (event) {
                "cancel" -> job.cancelAndJoin()
                "retry" -> {
                    active = request.copy(id = "r2")
                    state = GuidedPortalSyncReducer.startNewAttempt(state, task)
                }
                "switch" -> account = owner.copy(studentId = "00000002")
                "close" -> live = false
            }
            finish.complete(Unit)
            job.join()
            assertEquals(event, event == "normal", written)
        }
    }

    @Test
    fun paymentProtectionRecognizesBusinessRoutesWithoutTrustingQueryOrLookalikeHosts() {
        for (url in listOf(SitPortalUrls.ECARD_QRCODE, SitPortalUrls.ECARD_QRCODE + "?v=1",
            "https://ecard.sit.edu.cn/epeortal/pages/h5/payCode/",
            "https://ecard.sit.edu.cn/epeortal/pages/h5/tabbar?type=qrcode",
            "https://ecard.sit.edu.cn/epeortal/pages/h5/#/tabbar?type=qrcode",
            "https://ecard.sit.edu.cn/epeortal/pages/h5/#/tabbar?from=home&tab=payCode",
            "https://ecard.sit.edu.cn/epeortal/pages/h5/#/qrcode?from=home")) {
            assertTrue(url, PortalFlow.isPaymentPage(url))
        }
        for (url in listOf(null, SitPortalUrls.ECARD_BILLS, SitPortalUrls.JWXT_HOME + "?qrcode",
            "https://ecard.sit.edu.cn/epeortal/pages/h5/login?next=qrcode",
            "https://ecard.sit.edu.cn.example.org/epeortal/pages/h5/qrcode")) {
            assertFalse(url, PortalFlow.isPaymentPage(url))
        }
    }

    @Test
    fun secureAndBrightnessAreRestoredAfterBackOrCloseOnlyOnce() {
        for (secure in listOf(true, false)) {
            val original = secure to -1f
            var window = original
            val guard = PortalPaymentWindow({ window }) { flag, brightness -> window = flag to brightness }
            guard.entering(SitPortalUrls.ECARD_QRCODE)
            guard.entering(SitPortalUrls.ECARD_QRCODE)
            assertEquals(true to 0.92f, window)
            guard.entering(SitPortalUrls.ECARD_BILLS)
            assertTrue(guard.isProtecting)
            guard.visible(SitPortalUrls.ECARD_BILLS)
            assertEquals(original, window)
            guard.visible(SitPortalUrls.ECARD_QRCODE)
            assertEquals(true to 0.92f, window)
            guard.restore()
            assertEquals(original, window)
            window = true to 0.55f
            guard.restore()
            assertEquals(true to 0.55f, window)
        }
    }

    @Test
    fun signalCanTargetOnlyAnExactKnownFrameAndNeverUsesTheMessageId() {
        val scripts = com.zeder11.kejian.sit.SitJsScripts
        for (url in listOf(SitPortalUrls.XG_SECOND_CLASS_SUMMARY, SitPortalUrls.XG_SECOND_CLASS_RECORDS,
            SitPortalUrls.XG_APPLIED_ACTIVITIES)) {
            val error = scripts.secondClassFrameFailure("run-2", url, false).orEmpty()
            assertTrue(error.contains("kj-xg-run-2"))
            assertTrue(error.contains("frame.src === '$url'"))
            assertTrue(error.contains("kjFailure = 'network'"))
            assertNull(scripts.secondClassFrameFailure("run-2", url + "&different=1", true))
        }
        assertNull(scripts.secondClassFrameFailure("run-2", "https://xg.sit.edu.cn/logo.png", false))
        assertNull(scripts.secondClassFrameFailure("run-2", "https://myvpn.sit.edu.cn/", true))
        val wrapped = scripts.withOriginCheckedMessage(scripts.fetchSecondClassAllAsync, "private-1", "run-2")
        assertTrue(wrapped.contains("var syncMarker = 'run-2'"))
        assertTrue(wrapped.contains("requestId: 'private-1'"))
        assertFalse(wrapped.contains("kj-xg-private-1"))
    }
}
