package com.zeder11.kejian.sit

import com.zeder11.kejian.data.CampusProfile
import com.zeder11.kejian.data.EcardSessionCache
import com.zeder11.kejian.logic.CampusLogic
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class EcardFailureTest {
    private val endpoint = URI("https://ecard.sit.edu.cn/openservice/miniprogram/accountinfo")
    private val h5Login = "/epeortal/pages/h5/login"

    @Test
    fun onlyKnownLoginRedirectsInvalidateTheToken() {
        for (status in listOf(302, 303, 307)) {
            assertEquals(
                EcardFailure(EcardErrorCategory.AUTH_EXPIRED, httpStatus = status, redirectHost = endpoint.host),
                SitEcardDirectClient.httpFailure(status, endpoint, "$h5Login?ticket=example#fragment")
            )
        }
        assertEquals(
            EcardErrorCategory.AUTH_EXPIRED,
            SitEcardDirectClient.httpFailure(302, endpoint, "https://authserver.sit.edu.cn/authserver/login").errorCategory
        )
        assertEquals(
            EcardErrorCategory.REDIRECT,
            SitEcardDirectClient.httpFailure(301, endpoint, h5Login).errorCategory
        )
        for (target in listOf("/unavailable", "https://my.sit.edu.cn/service", "https://ecard.sit.edu.cn.example.org$h5Login",
            "http://ecard.sit.edu.cn$h5Login", "https://name@ecard.sit.edu.cn$h5Login")) {
            assertEquals(EcardErrorCategory.REDIRECT, SitEcardDirectClient.httpFailure(302, endpoint, target).errorCategory)
        }
    }

    @Test
    fun forbiddenAndUnauthorizedResponsesHaveDifferentOutcomes() {
        assertEquals(EcardErrorCategory.AUTH_EXPIRED, SitEcardDirectClient.httpFailure(401, endpoint, null).errorCategory)
        assertEquals(EcardErrorCategory.FORBIDDEN, SitEcardDirectClient.httpFailure(403, endpoint, h5Login).errorCategory)
        assertEquals(EcardErrorCategory.AUTH_EXPIRED, SitEcardDirectClient.businessFailure("401").errorCategory)
        assertEquals(EcardErrorCategory.FORBIDDEN, SitEcardDirectClient.businessFailure("403").errorCategory)
        assertEquals(EcardFailure(EcardErrorCategory.BUSINESS), SitEcardDirectClient.businessFailure("unknown"))
    }

    @Test
    fun classifyResponseFailure_distinguishesExpiredSession403FromOpaque403AndMasksSensitiveText() {
        val expired403 = SitEcardDirectClient.classifyResponseFailure(
            baseFailure = EcardFailure(EcardErrorCategory.FORBIDDEN, httpStatus = 403),
            endpoint = "/miniprogram/accountinfo",
            bodyText = """{"retcode":"403","retmsg":"token已过期，请重新登录 eyJabc.def.ghi 学号2025000001"}""",
            hadCookie = true
        )
        assertEquals(EcardErrorCategory.AUTH_EXPIRED, expired403.errorCategory)
        assertTrue(expired403.serverMessage?.contains("eyJ") == false)
        assertTrue(expired403.serverMessage?.contains("2025000001") == false)

        val opaque403 = SitEcardDirectClient.classifyResponseFailure(
            baseFailure = EcardFailure(EcardErrorCategory.FORBIDDEN, httpStatus = 403),
            endpoint = "/miniprogram/accountinfo",
            bodyText = """{"retcode":403,"retmsg":"无权限访问"}""",
            hadCookie = true
        )
        assertEquals(EcardErrorCategory.FORBIDDEN, opaque403.errorCategory)
        assertEquals("accountinfo · HTTP403 · ret=403 · 无权限访问 · cookie=1", opaque403.shortDiagnosticTag())
    }

    @Test
    fun executeWithSingleRenewalRetry_rereadsClearedSessionAndDropsStaleCookie() = runTest {
        var currentSession = EcardSessionCache(
            accessToken = "old-token",
            boundRoomJson = """{"elcsysid":"101"}""",
            boundRoomName = "旧宿舍"
        )
        val recordedCalls = mutableListOf<Triple<String, EcardSessionCache, String?>>()

        val (finalToken, result) = SitEcardDirectClient.executeWithSingleRenewalRetry(
            initialToken = "old-token",
            initialSession = currentSession,
            initialCookieHeader = "JSESSIONID=stale",
            allowRenewalRetry = true,
            fetcher = { token, sess, cookie ->
                recordedCalls += Triple(token, sess, cookie)
                if (token == "old-token") {
                    EcardDirectFetchResult.Failed(EcardFailure(EcardErrorCategory.AUTH_EXPIRED, httpStatus = 401))
                } else {
                    EcardDirectFetchResult.Success("{}", emptyList())
                }
            },
            mintFreshToken = {
                // Simulate account switch clearing room binding before returning the new token.
                currentSession = EcardSessionCache(accessToken = "new-token", boundRoomJson = "", boundRoomName = "")
                "new-token"
            },
            readLatestSession = { currentSession }
        )

        assertEquals("new-token", finalToken)
        assertTrue(result is EcardDirectFetchResult.Success)
        assertEquals(2, recordedCalls.size)
        assertEquals("old-token", recordedCalls[0].first)
        assertEquals("""{"elcsysid":"101"}""", recordedCalls[0].second.boundRoomJson)
        assertEquals("JSESSIONID=stale", recordedCalls[0].third)
        assertEquals("new-token", recordedCalls[1].first)
        assertEquals("", recordedCalls[1].second.boundRoomJson)
        assertEquals(null, recordedCalls[1].third)
    }

    @Test
    fun executeWithSingleRenewalRetry_attemptsSingleRenewalForAccountInfo403WhenEnabled() = runTest {
        var currentSession = EcardSessionCache(accessToken = "stale-jwt", boundRoomJson = "", boundRoomName = "")
        var mintCount = 0
        val calls = mutableListOf<Pair<String, String?>>()

        val (finalToken, result) = SitEcardDirectClient.executeWithSingleRenewalRetry(
            initialToken = "stale-jwt",
            initialSession = currentSession,
            initialCookieHeader = "JSESSIONID=web",
            allowRenewalRetry = true,
            canAttemptForbiddenRenewal = true,
            fetcher = { token, _, cookie ->
                calls += token to cookie
                if (token == "stale-jwt") {
                    EcardDirectFetchResult.Failed(
                        EcardFailure(
                            errorCategory = EcardErrorCategory.FORBIDDEN,
                            httpStatus = 403,
                            endpoint = "/miniprogram/accountinfo",
                            serverMessage = "No message available",
                            hadCookie = cookie != null
                        )
                    )
                } else {
                    EcardDirectFetchResult.Success("""{"cardBalance":"57.50"}""", emptyList())
                }
            },
            mintFreshToken = {
                mintCount++
                currentSession = currentSession.copy(accessToken = "fresh-jwt")
                "fresh-jwt"
            },
            readLatestSession = { currentSession }
        )

        assertEquals(1, mintCount)
        assertEquals("fresh-jwt", finalToken)
        assertTrue(result is EcardDirectFetchResult.Success)
        assertEquals(listOf("stale-jwt" to "JSESSIONID=web", "fresh-jwt" to null), calls)
    }

    @Test
    fun executeWithSingleRenewalRetry_keeps403FailureWhenDisabledOrNonAccountInfoOrRetryStillFails() = runTest {
        val baseSession = EcardSessionCache(accessToken = "jwt-1")

        // 1. Share build / missing credentials (canAttemptForbiddenRenewal = false): zero renewal attempts.
        var mintCount = 0
        val account403 = EcardFailure(EcardErrorCategory.FORBIDDEN, httpStatus = 403, endpoint = "/miniprogram/accountinfo")
        val (_, shareResult) = SitEcardDirectClient.executeWithSingleRenewalRetry(
            initialToken = "jwt-1",
            initialSession = baseSession,
            initialCookieHeader = "JSESSIONID=web",
            allowRenewalRetry = true,
            canAttemptForbiddenRenewal = false,
            fetcher = { _, _, _ -> EcardDirectFetchResult.Failed(account403) },
            mintFreshToken = { mintCount++; "jwt-2" },
            readLatestSession = { baseSession }
        )
        assertEquals(0, mintCount)
        assertEquals(EcardDirectFetchResult.Failed(account403), shareResult)

        // 2. Non-accountinfo endpoint 403 (e.g. queryroominfo): zero renewal attempts.
        val room403 = EcardFailure(EcardErrorCategory.FORBIDDEN, httpStatus = 403, endpoint = "/miniprogram/queryroominfo")
        val (_, roomResult) = SitEcardDirectClient.executeWithSingleRenewalRetry(
            initialToken = "jwt-1",
            initialSession = baseSession,
            initialCookieHeader = null,
            allowRenewalRetry = true,
            canAttemptForbiddenRenewal = true,
            fetcher = { _, _, _ -> EcardDirectFetchResult.Failed(room403) },
            mintFreshToken = { mintCount++; "jwt-2" },
            readLatestSession = { baseSession }
        )
        assertEquals(0, mintCount)
        assertEquals(EcardDirectFetchResult.Failed(room403), roomResult)

        // 3. Enabled & retry also returns 403 -> retries only once and preserves final 403 diagnostic.
        val retry403 = EcardFailure(EcardErrorCategory.FORBIDDEN, httpStatus = 403, endpoint = "/miniprogram/accountinfo", serverMessage = "Denied")
        val (_, failedRetryResult) = SitEcardDirectClient.executeWithSingleRenewalRetry(
            initialToken = "jwt-1",
            initialSession = baseSession,
            initialCookieHeader = "JSESSIONID=web",
            allowRenewalRetry = true,
            canAttemptForbiddenRenewal = true,
            fetcher = { token, _, _ ->
                if (token == "jwt-1") EcardDirectFetchResult.Failed(account403) else EcardDirectFetchResult.Failed(retry403)
            },
            mintFreshToken = { mintCount++; "jwt-2" },
            readLatestSession = { baseSession.copy(accessToken = "jwt-2") }
        )
        assertEquals(1, mintCount)
        assertEquals(EcardDirectFetchResult.Failed(retry403), failedRetryResult)
    }

    @Test
    fun resolveAndExecuteDirectSync_emptyTokenMintingRereadsClearedSessionBeforeFirstRequest() = runTest {
        var session = EcardSessionCache(
            accessToken = "",
            boundRoomJson = """{"elcsysid":"999"}""",
            boundRoomName = "换号前宿舍"
        )
        var mintCount = 0
        val recordedCalls = mutableListOf<Triple<String, EcardSessionCache, String?>>()

        val outcome = SitEcardDirectClient.resolveAndExecuteDirectSync(
            readSession = { session },
            tokenOf = { it.accessToken },
            cookieWhenTokenPresent = { "JSESSIONID=stale" },
            canAttemptForbiddenRenewal = true,
            fetcher = { token, sess, cookie ->
                recordedCalls += Triple(token, sess, cookie)
                // Even if the freshly minted token gets 403, allowRenewalRetry=false stops after one fetch.
                EcardDirectFetchResult.Failed(
                    EcardFailure(EcardErrorCategory.FORBIDDEN, httpStatus = 403, endpoint = "/miniprogram/accountinfo")
                )
            },
            mintFreshToken = {
                mintCount++
                // Minting for a different student account clears bound room in DataStore.
                session = EcardSessionCache(accessToken = "minted-jwt", boundRoomJson = "", boundRoomName = "")
                "minted-jwt"
            }
        )

        assertEquals(1, mintCount)
        assertEquals(1, recordedCalls.size)
        assertEquals("minted-jwt", recordedCalls[0].first)
        assertEquals("", recordedCalls[0].second.boundRoomJson)
        assertEquals(null, recordedCalls[0].third)
        assertEquals("minted-jwt", outcome?.first)
    }

    @Test
    fun fetchDirectWithExecutor_continuesBillsAndElectricityWhenAccountInfoReturns403() = runTest {
        val requestedPaths = mutableListOf<String>()
        val result = SitEcardDirectClient.fetchDirectWithExecutor(
            accessToken = "jwt-sample",
            boundRoomJson = """{"elcsysid":"1","areaid":"2","buildid":"3","roomid":"402"}""",
            boundRoomName = "3号楼402",
            cookieHeader = "JSESSIONID=web",
            executor = { path, body, _, _ ->
                requestedPaths += path
                when (path) {
                    "/miniprogram/accountinfo" -> throw SitEcardDirectClient.RequestFailed(
                        EcardFailure(
                            errorCategory = EcardErrorCategory.FORBIDDEN,
                            httpStatus = 403,
                            endpoint = path,
                            serverMessage = "No message available",
                            hadCookie = true
                        )
                    )
                    "/miniprogram/getbilldata" -> {
                        if (body.contains(""""pageno":1""")) {
                            """{"retcode":"0","data":{"list":[{"tradetype":"2","amount":-14.5,"shopname":"二食堂","billname":"消费","paytime":"20261123120000"}]}}"""
                        } else {
                            """{"retcode":"0","data":{"list":[]}}"""
                        }
                    }
                    "/miniprogram/queryroominfo" ->
                        """{"retcode":"0","data":{"restElecDegree":"38.5","buiName":"3号楼","roomName":"402"}}"""
                    else -> error("unexpected path: $path")
                }
            }
        )

        assertTrue(requestedPaths.contains("/miniprogram/accountinfo"))
        assertTrue(requestedPaths.contains("/miniprogram/getbilldata"))
        assertTrue(requestedPaths.contains("/miniprogram/queryroominfo"))
        val success = result as EcardDirectFetchResult.Success
        assertEquals(1, success.diagnostics.size)
        assertEquals(EcardErrorCategory.FORBIDDEN, success.diagnostics.single().errorCategory)

        val parsed = SitPortalParser.parseEcardSyncJson(success.aggregatedJson).getOrThrow()
        assertNull(parsed.balanceYuan)
        assertEquals(1, parsed.records.size)
        assertEquals(38.5, parsed.electricityRemainingKwh!!, 0.001)
        assertEquals(EcardFetchStatus.COMPLETE, parsed.sections.currentBills)
        assertEquals(EcardFetchStatus.COMPLETE, parsed.sections.electricity)

        val merged = CampusLogic.mergeEcardSyncProfile(
            current = CampusProfile(studentId = "2025000001", cardBalance = 57.5, cardLastUpdated = "2026-11-23T13:10"),
            cleanStudentId = parsed.studentId.orEmpty(),
            nextBalance = parsed.balanceYuan,
            uniqueNewRecordCount = parsed.records.size,
            syncedAt = "2026-11-23T15:16",
            cleanRoom = parsed.electricityRoomLabel.orEmpty(),
            syncedKwh = parsed.electricityRemainingKwh,
            sections = parsed.sections,
            hasBoundRoomParams = true
        )
        assertEquals(57.5, merged.profile.cardBalance, 0.001)
        assertEquals("2026-11-23T13:10", merged.profile.cardLastUpdated)
        assertEquals("2026-11-23T15:16", merged.profile.billsLastUpdated)
        assertEquals("2026-11-23T15:16", merged.profile.electricityLastUpdated)
        assertEquals("余额未更新", merged.profile.lastSyncIncompleteHint)
    }

    @Test
    fun resolveAndExecuteDirectSync_account403WithWorkingBillsTriggersSingleRenewalForSelfUseAndSkipsForShare() = runTest {
        val baseSession = EcardSessionCache(accessToken = "old-jwt")
        suspend fun fakeExecutor(path: String, body: String, token: String): String = when (path) {
            "/miniprogram/accountinfo" ->
                if (token == "fresh-jwt") """{"retcode":"0","data":{"balance":6850,"stuempno":"2025000001"}}"""
                else throw SitEcardDirectClient.RequestFailed(
                    EcardFailure(EcardErrorCategory.FORBIDDEN, 403, endpoint = path, serverMessage = "No message available")
                )
            "/miniprogram/getbilldata" ->
                if (body.contains(""""pageno":1""")) {
                    """{"retcode":"0","data":{"list":[{"tradetype":"2","amount":-10.0,"shopname":"一食堂","billname":"消费","paytime":"20261123120000"}]}}"""
                } else {
                    """{"retcode":"0","data":{"list":[]}}"""
                }
            else -> error("unexpected path: $path")
        }

        // 1. Share / no PayVault credentials: does not renew, immediately keeps bill results + 403 diagnostic.
        var shareMints = 0
        val shareOutcome = SitEcardDirectClient.resolveAndExecuteDirectSync(
            readSession = { baseSession },
            tokenOf = { it.accessToken },
            cookieWhenTokenPresent = { "JSESSIONID=web" },
            canAttemptForbiddenRenewal = false,
            fetcher = { token, sess, cookie ->
                SitEcardDirectClient.fetchDirectWithExecutor(token, sess.boundRoomJson, sess.boundRoomName, cookie) { p, b, t, _ ->
                    fakeExecutor(p, b, t)
                }
            },
            mintFreshToken = { shareMints++; "fresh-jwt" }
        )!!
        assertEquals(0, shareMints)
        val shareSuccess = shareOutcome.second as EcardDirectFetchResult.Success
        val shareParsed = SitPortalParser.parseEcardSyncJson(shareSuccess.aggregatedJson).getOrThrow()
        assertNull(shareParsed.balanceYuan)
        assertEquals(1, shareParsed.records.size)

        // 2. Self-Use with PayVault credentials: still retries ONCE when accountinfo is 403 even if bills succeeded.
        var selfUseMints = 0
        val selfUseOutcome = SitEcardDirectClient.resolveAndExecuteDirectSync(
            readSession = { baseSession },
            tokenOf = { it.accessToken },
            cookieWhenTokenPresent = { "JSESSIONID=web" },
            canAttemptForbiddenRenewal = true,
            fetcher = { token, sess, cookie ->
                SitEcardDirectClient.fetchDirectWithExecutor(token, sess.boundRoomJson, sess.boundRoomName, cookie) { p, b, t, _ ->
                    fakeExecutor(p, b, t)
                }
            },
            mintFreshToken = { selfUseMints++; "fresh-jwt" }
        )!!
        assertEquals(1, selfUseMints)
        assertEquals("fresh-jwt", selfUseOutcome.first)
        val selfUseSuccess = selfUseOutcome.second as EcardDirectFetchResult.Success
        val selfUseParsed = SitPortalParser.parseEcardSyncJson(selfUseSuccess.aggregatedJson).getOrThrow()
        assertEquals(68.50, selfUseParsed.balanceYuan!!, 0.001)
        assertEquals(1, selfUseParsed.records.size)
        assertTrue(selfUseSuccess.diagnostics.isEmpty())
    }

    @Test
    fun executeWithSingleRenewalRetry_handlesConfirmedSameAccountPartialMergeAndUnknownOrSwitchedAccountIsolation() = runTest {
        suspend fun runSampleFetcher(
            path: String,
            body: String,
            accountStatus: Int,
            billsCurrentStatus: Int,
            billsPrevStatus: Int = 200,
            elecStatus: Int? = 200
        ): String = when (path) {
            "/miniprogram/accountinfo" ->
                if (accountStatus == 200) """{"retcode":"0","data":{"balance":6850,"stuempno":"2025000001"}}"""
                else throw SitEcardDirectClient.RequestFailed(
                    EcardFailure(EcardErrorCategory.FORBIDDEN, accountStatus, endpoint = path, serverMessage = "No message available", hadCookie = true)
                )
            "/miniprogram/getbilldata" -> {
                val monthNow = java.time.YearMonth.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"))
                val targetStatus = if (body.contains(monthNow)) billsCurrentStatus else billsPrevStatus
                if (targetStatus != 200) {
                    throw SitEcardDirectClient.RequestFailed(
                        EcardFailure(EcardErrorCategory.NETWORK, endpoint = path, serverMessage = "timeout")
                    )
                }
                if (body.contains(monthNow) && body.contains(""""pageno":1""")) {
                    """{"retcode":"0","data":{"list":[{"tradetype":"2","amount":-12.0,"shopname":"一食堂","billname":"消费","paytime":"20261123120000"}]}}"""
                } else {
                    """{"retcode":"0","data":{"list":[]}}"""
                }
            }
            "/miniprogram/queryroominfo" ->
                if (elecStatus == 200) """{"retcode":"0","data":{"restElecDegree":"42.5","buiName":"3号楼","roomName":"402"}}"""
                else throw SitEcardDirectClient.RequestFailed(
                    EcardFailure(EcardErrorCategory.NETWORK, endpoint = path, serverMessage = "room timeout")
                )
            else -> error("unexpected path: $path")
        }

        val knownSession = EcardSessionCache(
            accessToken = "old-jwt",
            boundRoomJson = """{"elcsysid":"1"}""",
            boundRoomName = "3号楼402",
            studentId = "2025000001"
        )
        val unknownSession = knownSession.copy(studentId = "")
        val retryNetworkError = EcardFailure(EcardErrorCategory.NETWORK, serverMessage = "timeout")
        var mintedStudentId = "2025000001"
        fun sameAccountPredicate(initial: EcardSessionCache): Boolean {
            val beforeId = initial.studentId.trim()
            return beforeId.isNotBlank() && beforeId == mintedStudentId
        }

        // 1. Confirmed same account: Round 1 has 403 account + bills + elec; Round 2 fails entirely -> keeps Round 1 partial + diagnostics.
        val (tok1, res1) = SitEcardDirectClient.resolveAndExecuteDirectSync(
            readSession = { knownSession },
            tokenOf = { it.accessToken },
            cookieWhenTokenPresent = { "JSESSIONID=web" },
            canAttemptForbiddenRenewal = true,
            fetcher = { token, sess, cookie ->
                if (token == "old-jwt") {
                    SitEcardDirectClient.fetchDirectWithExecutor(token, sess.boundRoomJson, sess.boundRoomName, cookie) { p, b, _, _ ->
                        runSampleFetcher(p, b, accountStatus = 403, billsCurrentStatus = 200, elecStatus = 200)
                    }
                } else {
                    EcardDirectFetchResult.Failed(retryNetworkError)
                }
            },
            mintFreshToken = { mintedStudentId = "2025000001"; "fresh-jwt" },
            canMergeInitialWithRetry = ::sameAccountPredicate
        )!!
        assertEquals("fresh-jwt", tok1)
        val keptPartial = res1 as EcardDirectFetchResult.Success
        val keptParsed = SitPortalParser.parseEcardSyncJson(keptPartial.aggregatedJson).getOrThrow()
        assertNull(keptParsed.balanceYuan)
        assertEquals(1, keptParsed.records.size)
        assertEquals(42.5, keptParsed.electricityRemainingKwh!!, 0.001)
        assertEquals(listOf(EcardErrorCategory.FORBIDDEN, EcardErrorCategory.NETWORK), keptPartial.diagnostics.map { it.errorCategory })

        // 2. Confirmed same account: Round 1 gets bills + elec (403 balance); Round 2 gets 200 balance ONLY (bills & elec timeout) -> merges all sections cleanly!
        val (_, res2) = SitEcardDirectClient.resolveAndExecuteDirectSync(
            readSession = { knownSession },
            tokenOf = { it.accessToken },
            cookieWhenTokenPresent = { "JSESSIONID=web" },
            canAttemptForbiddenRenewal = true,
            fetcher = { token, sess, cookie ->
                SitEcardDirectClient.fetchDirectWithExecutor(token, sess.boundRoomJson, sess.boundRoomName, cookie) { p, b, _, _ ->
                    if (token == "old-jwt") runSampleFetcher(p, b, accountStatus = 403, billsCurrentStatus = 200, elecStatus = 200)
                    else runSampleFetcher(p, b, accountStatus = 200, billsCurrentStatus = 500, elecStatus = 500)
                }
            },
            mintFreshToken = { mintedStudentId = "2025000001"; "fresh-jwt" },
            canMergeInitialWithRetry = ::sameAccountPredicate
        )!!
        val mergedSections = res2 as EcardDirectFetchResult.Success
        assertTrue(mergedSections.diagnostics.isEmpty())
        val mergedParsed = SitPortalParser.parseEcardSyncJson(mergedSections.aggregatedJson).getOrThrow()
        assertEquals(68.50, mergedParsed.balanceYuan!!, 0.001)
        assertEquals("2025000001", mergedParsed.studentId)
        assertEquals(1, mergedParsed.records.size)
        assertEquals(42.5, mergedParsed.electricityRemainingKwh!!, 0.001)
        assertEquals(EcardFetchStatus.COMPLETE, mergedParsed.sections.currentBills)
        assertEquals(EcardFetchStatus.COMPLETE, mergedParsed.sections.previousBills)
        assertEquals(EcardFetchStatus.COMPLETE, mergedParsed.sections.electricity)

        // 3. Unknown session owner (studentId == "") + retry fails -> MUST discard Round 1 bills (no assumption of same account!).
        val (_, res3) = SitEcardDirectClient.resolveAndExecuteDirectSync(
            readSession = { unknownSession },
            tokenOf = { it.accessToken },
            cookieWhenTokenPresent = { "JSESSIONID=web" },
            canAttemptForbiddenRenewal = true,
            fetcher = { token, sess, cookie ->
                if (token == "old-jwt") {
                    SitEcardDirectClient.fetchDirectWithExecutor(token, sess.boundRoomJson, sess.boundRoomName, cookie) { p, b, _, _ ->
                        runSampleFetcher(p, b, accountStatus = 403, billsCurrentStatus = 200, elecStatus = 200)
                    }
                } else {
                    EcardDirectFetchResult.Failed(retryNetworkError)
                }
            },
            mintFreshToken = { mintedStudentId = "2025000001"; "fresh-jwt" },
            canMergeInitialWithRetry = ::sameAccountPredicate
        )!!
        assertEquals(EcardDirectFetchResult.Failed(retryNetworkError), res3)

        // 4. Unknown or switched session owner + Round 2 partial success -> MUST keep only Round 2 (never mix Round 1 bills into Round 2!).
        mintedStudentId = "2510999999"
        val (_, res4) = SitEcardDirectClient.resolveAndExecuteDirectSync(
            readSession = { knownSession },
            tokenOf = { it.accessToken },
            cookieWhenTokenPresent = { "JSESSIONID=web" },
            canAttemptForbiddenRenewal = true,
            fetcher = { token, sess, cookie ->
                SitEcardDirectClient.fetchDirectWithExecutor(token, sess.boundRoomJson, sess.boundRoomName, cookie) { p, b, _, _ ->
                    if (token == "old-jwt") runSampleFetcher(p, b, accountStatus = 403, billsCurrentStatus = 200, elecStatus = 200)
                    else runSampleFetcher(p, b, accountStatus = 200, billsCurrentStatus = 500, billsPrevStatus = 200, elecStatus = 500)
                }
            },
            mintFreshToken = { "other-student-jwt" },
            canMergeInitialWithRetry = ::sameAccountPredicate
        )!!
        val unmergedRetry = res4 as EcardDirectFetchResult.Success
        val unmergedParsed = SitPortalParser.parseEcardSyncJson(unmergedRetry.aggregatedJson).getOrThrow()
        assertEquals(68.50, unmergedParsed.balanceYuan!!, 0.001)
        assertTrue(unmergedParsed.records.isEmpty())
        assertEquals(EcardFetchStatus.FAILED, unmergedParsed.sections.currentBills)
        assertNull(unmergedParsed.electricityRemainingKwh)
    }

    @Test
    fun isWriteSessionValid_rejectsStaleTokenChangedEpochLogoutOrOwnerMismatch() {
        val activeSession = EcardSessionCache(
            accessToken = "tok-b",
            boundRoomJson = """{"elcsysid":"2"}""",
            boundRoomName = "8号楼101",
            studentId = "2510999999",
            sessionEpoch = 5L
        )

        // Exact matching session passes
        assertTrue(
            com.zeder11.kejian.data.ScheduleRepository.isWriteSessionValid(
                currentSession = activeSession,
                expectedAccessToken = "tok-b",
                expectedSessionEpoch = 5L,
                incomingStudentId = "2510999999"
            )
        )
        // Old A token rejected after switching to B
        assertFalse(
            com.zeder11.kejian.data.ScheduleRepository.isWriteSessionValid(
                currentSession = activeSession,
                expectedAccessToken = "tok-a",
                expectedSessionEpoch = 4L,
                incomingStudentId = "2025000001"
            )
        )
        // Even if incoming studentId is blank (e.g. accountinfo 403 bills), old token is still rejected
        assertFalse(
            com.zeder11.kejian.data.ScheduleRepository.isWriteSessionValid(
                currentSession = activeSession,
                expectedAccessToken = "tok-a",
                expectedSessionEpoch = 4L,
                incomingStudentId = null
            )
        )
        // Logged-out session (empty token, bumped epoch) rejects stale sync
        assertFalse(
            com.zeder11.kejian.data.ScheduleRepository.isWriteSessionValid(
                currentSession = EcardSessionCache(accessToken = "", studentId = "", sessionEpoch = 6L),
                expectedAccessToken = "tok-a",
                expectedSessionEpoch = 4L,
                incomingStudentId = "2025000001"
            )
        )
        // Re-login with bumped epoch rejects pre-logout in-flight sync even if token string matched
        assertFalse(
            com.zeder11.kejian.data.ScheduleRepository.isWriteSessionValid(
                currentSession = activeSession.copy(sessionEpoch = 6L),
                expectedAccessToken = "tok-b",
                expectedSessionEpoch = 5L,
                incomingStudentId = "2510999999"
            )
        )
    }

    @Test
    fun webViewSessionEpochAllowsInSessionAccountSwitchButRejectsExternalChangesAndRoomMismatch() {
        val current = EcardSessionCache(
            accessToken = "tok-a",
            boundRoomJson = """{"elcsysid":"2"}""",
            boundRoomName = "5号楼108",
            studentId = "2025000001",
            sessionEpoch = 4L,
            roomStudentId = "2025000001",
            roomEpoch = 2L
        )
        // WebView (expectedAccessToken == null) with matching epoch allows switching to another student inside WebView
        assertTrue(
            com.zeder11.kejian.data.ScheduleRepository.isWriteSessionValid(
                currentSession = current,
                expectedAccessToken = null,
                expectedSessionEpoch = 4L,
                incomingStudentId = "2510999999"
            )
        )
        // WebView with stale epoch is rejected after PayCode / restoreBackup / logout moved epoch externally
        assertFalse(
            com.zeder11.kejian.data.ScheduleRepository.isWriteSessionValid(
                currentSession = current.copy(sessionEpoch = 5L),
                expectedAccessToken = null,
                expectedSessionEpoch = 4L,
                incomingStudentId = "2025000001"
            )
        )
        // Dorm switch rejects stale roomEpoch / boundRoomJson while preserving same-room writes
        assertTrue(
            com.zeder11.kejian.data.ScheduleRepository.isElectricityWriteValid(
                currentSession = current,
                expectedRoomEpoch = 2L,
                expectedBoundRoomJson = """{"elcsysid":"2"}"""
            )
        )
        assertFalse(
            com.zeder11.kejian.data.ScheduleRepository.isElectricityWriteValid(
                currentSession = current,
                expectedRoomEpoch = 1L,
                expectedBoundRoomJson = """{"elcsysid":"1"}"""
            )
        )
    }

    @Test
    fun onlyTheEcardLoginPageBlocksCampusCardSync() {
        assertTrue(PortalSyncOrigin.isEcardLogin("https://ecard.sit.edu.cn$h5Login/?next=bills"))
        assertFalse(PortalSyncOrigin.isEcardLogin("https://ecard.sit.edu.cn${h5Login}Help"))
        assertFalse(PortalSyncOrigin.isEcardLogin("https://jwxt.sit.edu.cn$h5Login"))
        assertFalse(PortalSyncOrigin.isEcardLogin(null))
    }
}
