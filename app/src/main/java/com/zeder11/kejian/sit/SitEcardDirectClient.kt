package com.zeder11.kejian.sit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.YearMonth
import java.time.format.DateTimeFormatter

sealed interface EcardDirectFetchResult {
    data class Success(val aggregatedJson: String, val diagnostics: List<EcardFailure>) : EcardDirectFetchResult
    data class Failed(val diagnostic: EcardFailure) : EcardDirectFetchResult
}

enum class EcardErrorCategory { AUTH_EXPIRED, FORBIDDEN, REDIRECT, HTTP, BUSINESS, NETWORK, INVALID_RESPONSE }

data class EcardFailure(
    val errorCategory: EcardErrorCategory,
    val httpStatus: Int? = null,
    val retcode: Int? = null,
    val redirectHost: String? = null,
    val endpoint: String? = null,
    val serverMessage: String? = null,
    val hadCookie: Boolean? = null
) {
    fun shortDiagnosticTag(): String = buildList {
        endpoint?.trimStart('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }?.let { add(it) }
        httpStatus?.let { add("HTTP$it") }
        retcode?.let { add("ret=$it") }
        serverMessage?.takeIf { it.isNotBlank() }?.let { add(it) }
        hadCookie?.let { add(if (it) "cookie=1" else "cookie=0") }
    }.joinToString(" · ")
}

/**
 * Direct no-VPN client for SIT eCard `/openservice/miniprogram` APIs using a cached
 * `accessToken` and bound dorm params captured from WebView login.
 */
object SitEcardDirectClient {
    private const val BASE_URL = "https://ecard.sit.edu.cn/openservice"
    private const val REFERER_URL = "https://ecard.sit.edu.cn/epeortal/pages/h5/tabbar?type=bills"
    private val json = Json { ignoreUnknownKeys = true }
    private val ymDayFormat = DateTimeFormatter.ofPattern("yyyyMMdd")
    private const val BILL_PAGE_SIZE = 50
    private const val MAX_BILL_PAGES = 12
    private val tokenLikeRegex = Regex("""eyJ[A-Za-z0-9._-]+""")
    private val longDigitsRegex = Regex("""\d{6,}""")

    internal class RequestFailed(val diagnostic: EcardFailure) : IOException()

    internal fun httpFailure(status: Int, requestUrl: URI, location: String?): EcardFailure {
        val target = if (status in 300..399 && !location.isNullOrBlank()) {
            runCatching { requestUrl.resolve(location.trim()) }.getOrNull()
        } else null
        val host = target?.host?.lowercase()
        val path = target?.path.orEmpty().trimEnd('/')
        val signIn = target?.scheme.equals("https", ignoreCase = true) &&
            target?.userInfo == null && target?.port in setOf(-1, 443) &&
            when (host) {
                "authserver.sit.edu.cn" -> path == "/authserver/login"
                "my.sit.edu.cn" -> path.isEmpty() || path == "/login"
                "ecard.sit.edu.cn" -> PortalSyncOrigin.isEcardLogin(target.toString())
                else -> false
            }
        val category = when {
            status == 401 || (status in setOf(302, 303, 307) && signIn) -> EcardErrorCategory.AUTH_EXPIRED
            status == 403 -> EcardErrorCategory.FORBIDDEN
            status in 300..399 -> EcardErrorCategory.REDIRECT
            else -> EcardErrorCategory.HTTP
        }
        return EcardFailure(category, httpStatus = status, redirectHost = host)
    }

    internal fun businessFailure(code: String): EcardFailure {
        val category = when (code) {
            "401" -> EcardErrorCategory.AUTH_EXPIRED
            "403" -> EcardErrorCategory.FORBIDDEN
            else -> EcardErrorCategory.BUSINESS
        }
        return EcardFailure(category, retcode = code.toIntOrNull())
    }

    internal fun sanitizeServerMessage(raw: String?): String? {
        val cleaned = raw?.replace('\r', ' ')?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val masked = cleaned
            .replace(tokenLikeRegex, "***")
            .replace(longDigitsRegex, "***")
        return masked.take(48)
    }

    internal fun isExplicitSessionInvalidMessage(serverMessage: String?): Boolean {
        val m = serverMessage?.lowercase().orEmpty()
        if (m.isBlank()) return false
        return m.contains("token") ||
            m.contains("jwt") ||
            m.contains("过期") ||
            m.contains("失效") ||
            m.contains("未登录") ||
            m.contains("重新登录") ||
            m.contains("expired") ||
            m.contains("unauthorized")
    }

    internal fun classifyResponseFailure(
        baseFailure: EcardFailure,
        endpoint: String,
        bodyText: String?,
        hadCookie: Boolean
    ): EcardFailure {
        val obj = bodyText?.trim()?.takeIf { it.startsWith("{") }?.let {
            runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull()
        }
        val bodyCode = obj?.let {
            (it["retcode"] as? JsonPrimitive)?.contentOrNull
                ?: (it["code"] as? JsonPrimitive)?.contentOrNull
        }
        val rawMsg = obj?.let {
            listOf("retmsg", "msg", "message")
                .firstNotNullOfOrNull { key -> (it[key] as? JsonPrimitive)?.contentOrNull }
        }
        val safeMsg = sanitizeServerMessage(rawMsg)
        val upgradedCategory = if (
            baseFailure.errorCategory == EcardErrorCategory.FORBIDDEN &&
            (bodyCode == "401" || isExplicitSessionInvalidMessage(safeMsg))
        ) {
            EcardErrorCategory.AUTH_EXPIRED
        } else {
            baseFailure.errorCategory
        }
        return baseFailure.copy(
            errorCategory = upgradedCategory,
            retcode = baseFailure.retcode ?: bodyCode?.toIntOrNull(),
            endpoint = endpoint,
            serverMessage = safeMsg,
            hadCookie = hadCookie
        )
    }

    fun buildAggregatedEcardJson(
        accountJson: String?,
        billsCurrentJson: String?,
        billsPrevJson: String?,
        elecRoomJson: String?,
        boundRoomName: String,
        authToken: String? = null,
        boundRoomParamsJson: String? = null,
        sections: EcardSyncSections? = null
    ): String {
        fun parseOrNull(raw: String?): JsonElement? = raw
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }

        return buildJsonObject {
            parseOrNull(accountJson)?.let { put("account", it) }
            parseOrNull(billsCurrentJson)?.let { put("billsCurrent", it) }
            parseOrNull(billsPrevJson)?.let { put("billsPrev", it) }
            parseOrNull(elecRoomJson)?.let { put("elecRoom", it) }
            put("boundRoomName", boundRoomName)
            parseOrNull(boundRoomParamsJson)?.let { put("boundRoomParams", it) }
            authToken?.trim()?.takeIf { it.isNotBlank() }?.let { put("authToken", it) }
            sections?.let {
                put("sections", buildJsonObject {
                    put("currentBills", it.currentBills.name)
                    put("previousBills", it.previousBills.name)
                    put("electricity", it.electricity.name)
                })
            }
        }.toString()
    }

    private fun fetchStatusRank(status: EcardFetchStatus?): Int = when (status) {
        EcardFetchStatus.COMPLETE -> 3
        EcardFetchStatus.PARTIAL -> 2
        EcardFetchStatus.SKIPPED -> 1
        EcardFetchStatus.FAILED, null -> 0
    }

    private fun mergeSameAccountPartialResults(
        initial: EcardDirectFetchResult.Success,
        retried: EcardDirectFetchResult
    ): EcardDirectFetchResult.Success {
        if (retried is EcardDirectFetchResult.Failed) {
            return initial.copy(diagnostics = (initial.diagnostics + retried.diagnostic).distinct())
        }
        val retriedSuccess = retried as EcardDirectFetchResult.Success
        val initialRoot = runCatching { json.parseToJsonElement(initial.aggregatedJson) as? JsonObject }.getOrNull()
        val retriedRoot = runCatching { json.parseToJsonElement(retriedSuccess.aggregatedJson) as? JsonObject }.getOrNull()
        if (initialRoot == null || retriedRoot == null) {
            return retriedSuccess
        }

        fun statusOf(root: JsonObject, key: String): EcardFetchStatus? =
            (root["sections"] as? JsonObject)?.get(key)?.let { el ->
                (el as? JsonPrimitive)?.contentOrNull?.let { name ->
                    EcardFetchStatus.entries.firstOrNull { it.name == name }
                }
            }

        fun pickBillSection(jsonKey: String, sectionKey: String): Pair<JsonElement?, EcardFetchStatus> {
            val initStatus = statusOf(initialRoot, sectionKey)
            val retryStatus = statusOf(retriedRoot, sectionKey)
            val initRank = if (initialRoot[jsonKey] != null) fetchStatusRank(initStatus) else 0
            val retryRank = if (retriedRoot[jsonKey] != null) fetchStatusRank(retryStatus) else 0
            val useInitial = initRank > retryRank
            val element = if (useInitial) initialRoot[jsonKey] else retriedRoot[jsonKey]
            val status = (if (useInitial) initStatus else retryStatus) ?: EcardFetchStatus.FAILED
            return element to status
        }

        val mergedAccount = retriedRoot["account"] ?: initialRoot["account"]
        val (mergedCurrentEl, mergedCurrentStatus) = pickBillSection("billsCurrent", "currentBills")
        val (mergedPrevEl, mergedPrevStatus) = pickBillSection("billsPrev", "previousBills")

        val initElecStatus = statusOf(initialRoot, "electricity")
        val retryElecStatus = statusOf(retriedRoot, "electricity")
        val initElecRank = if (initialRoot["elecRoom"] != null) 3 else fetchStatusRank(initElecStatus)
        val retryElecRank = if (retriedRoot["elecRoom"] != null) 3 else fetchStatusRank(retryElecStatus)
        val useInitialElec = initElecRank > retryElecRank
        val elecSource = if (useInitialElec) initialRoot else retriedRoot
        val mergedElecEl = elecSource["elecRoom"]
        val mergedElecStatus = (if (useInitialElec) initElecStatus else retryElecStatus) ?: EcardFetchStatus.FAILED
        val mergedRoomName = elecSource["boundRoomName"] ?: retriedRoot["boundRoomName"] ?: initialRoot["boundRoomName"]
        val mergedRoomParams = elecSource["boundRoomParams"] ?: retriedRoot["boundRoomParams"] ?: initialRoot["boundRoomParams"]
        val mergedAuthToken = retriedRoot["authToken"] ?: initialRoot["authToken"]

        val mergedJson = buildJsonObject {
            mergedAccount?.let { put("account", it) }
            mergedCurrentEl?.let { put("billsCurrent", it) }
            mergedPrevEl?.let { put("billsPrev", it) }
            mergedElecEl?.let { put("elecRoom", it) }
            mergedRoomName?.let { put("boundRoomName", it) }
            mergedRoomParams?.let { put("boundRoomParams", it) }
            mergedAuthToken?.let { put("authToken", it) }
            put("sections", buildJsonObject {
                put("currentBills", mergedCurrentStatus.name)
                put("previousBills", mergedPrevStatus.name)
                put("electricity", mergedElecStatus.name)
            })
        }.toString()

        val allBillsComplete = mergedCurrentStatus == EcardFetchStatus.COMPLETE &&
            mergedPrevStatus == EcardFetchStatus.COMPLETE
        val filteredDiagnostics = (retriedSuccess.diagnostics + initial.diagnostics).distinct().filter { diag ->
            when (diag.endpoint) {
                "/miniprogram/accountinfo" -> mergedAccount == null
                "/miniprogram/getbilldata" -> !allBillsComplete
                "/miniprogram/queryroominfo" -> mergedElecStatus == EcardFetchStatus.FAILED
                else -> true
            }
        }
        return EcardDirectFetchResult.Success(mergedJson, filteredDiagnostics)
    }

    internal suspend fun <S> executeWithSingleRenewalRetry(
        initialToken: String,
        initialSession: S,
        initialCookieHeader: String?,
        allowRenewalRetry: Boolean,
        canAttemptForbiddenRenewal: Boolean = false,
        fetcher: suspend (token: String, session: S, cookieHeader: String?) -> EcardDirectFetchResult,
        mintFreshToken: suspend () -> String?,
        readLatestSession: suspend () -> S,
        canMergeInitialWithRetry: (initialSession: S) -> Boolean = { false }
    ): Pair<String, EcardDirectFetchResult> {
        var activeToken = initialToken
        var fetched = fetcher(activeToken, initialSession, initialCookieHeader)
        val retryReason = if (!allowRenewalRetry) {
            null
        } else {
            when (fetched) {
                is EcardDirectFetchResult.Failed -> when (fetched.diagnostic.errorCategory) {
                    EcardErrorCategory.AUTH_EXPIRED -> fetched.diagnostic
                    EcardErrorCategory.FORBIDDEN ->
                        fetched.diagnostic.takeIf { canAttemptForbiddenRenewal && it.endpoint == "/miniprogram/accountinfo" }
                    else -> null
                }
                is EcardDirectFetchResult.Success -> if (canAttemptForbiddenRenewal) {
                    fetched.diagnostics.firstOrNull {
                        it.errorCategory == EcardErrorCategory.FORBIDDEN && it.endpoint == "/miniprogram/accountinfo"
                    }
                } else {
                    null
                }
            }
        }
        if (retryReason != null) {
            val minted = mintFreshToken()
            if (!minted.isNullOrBlank()) {
                val canMergeSameAccount = canMergeInitialWithRetry(initialSession)
                activeToken = minted
                val refreshedSession = readLatestSession()
                val retried = fetcher(activeToken, refreshedSession, null)
                val initialSuccess = fetched as? EcardDirectFetchResult.Success
                fetched = if (initialSuccess != null && canMergeSameAccount) {
                    mergeSameAccountPartialResults(initialSuccess, retried)
                } else {
                    retried
                }
            }
        }
        return activeToken to fetched
    }

    internal suspend fun <S> resolveAndExecuteDirectSync(
        readSession: suspend () -> S,
        tokenOf: (S) -> String,
        cookieWhenTokenPresent: () -> String?,
        canAttemptForbiddenRenewal: Boolean,
        shouldThrottle: suspend () -> Boolean = { false },
        fetcher: suspend (token: String, session: S, cookieHeader: String?) -> EcardDirectFetchResult,
        mintFreshToken: suspend () -> String?,
        canMergeInitialWithRetry: (initialSession: S) -> Boolean = { false }
    ): Pair<String, EcardDirectFetchResult>? {
        var session = readSession()
        var activeToken = tokenOf(session)
        val mintedOnEmpty = activeToken.isBlank()
        if (mintedOnEmpty) {
            activeToken = mintFreshToken().orEmpty()
            if (activeToken.isBlank()) return null
            session = readSession()
        } else if (shouldThrottle()) {
            return activeToken to EcardDirectFetchResult.Failed(EcardFailure(EcardErrorCategory.NETWORK, serverMessage = "THROTTLED"))
        }
        val initialCookie = if (mintedOnEmpty) null else cookieWhenTokenPresent()
        return executeWithSingleRenewalRetry(
            initialToken = activeToken,
            initialSession = session,
            initialCookieHeader = initialCookie,
            allowRenewalRetry = !mintedOnEmpty,
            canAttemptForbiddenRenewal = canAttemptForbiddenRenewal,
            fetcher = fetcher,
            mintFreshToken = mintFreshToken,
            readLatestSession = readSession,
            canMergeInitialWithRetry = canMergeInitialWithRetry
        )
    }

    suspend fun fetchDirect(
        accessToken: String,
        boundRoomJson: String,
        boundRoomName: String,
        cookieHeader: String? = null
    ): EcardDirectFetchResult = withContext(Dispatchers.IO) {
        fetchDirectWithExecutor(
            accessToken = accessToken,
            boundRoomJson = boundRoomJson,
            boundRoomName = boundRoomName,
            cookieHeader = cookieHeader,
            executor = { path, body, token, cookie -> postJson(path, body, token, cookie) }
        )
    }

    internal suspend fun fetchDirectWithExecutor(
        accessToken: String,
        boundRoomJson: String,
        boundRoomName: String,
        cookieHeader: String? = null,
        executor: suspend (path: String, bodyJson: String, accessToken: String, cookieHeader: String?) -> String
    ): EcardDirectFetchResult {
        val cleanToken = accessToken.trim()
        if (cleanToken.isBlank()) {
            return EcardDirectFetchResult.Failed(EcardFailure(EcardErrorCategory.AUTH_EXPIRED))
        }

        val (account, accountFailure) = fetchEndpoint("/miniprogram/accountinfo", "{}", cleanToken, cookieHeader, executor)
        if (accountFailure?.errorCategory == EcardErrorCategory.AUTH_EXPIRED) {
            return EcardDirectFetchResult.Failed(accountFailure)
        }

        val nowYm = YearMonth.now()
        val prevYm = nowYm.minusMonths(1)
        val curStart = nowYm.atDay(1).format(ymDayFormat)
        val curEnd = nowYm.atEndOfMonth().format(ymDayFormat)
        val prevStart = prevYm.atDay(1).format(ymDayFormat)
        val prevEnd = prevYm.atEndOfMonth().format(ymDayFormat)

        return coroutineScope {
            val billsCurrentDef = async {
                fetchBills(curStart, curEnd, cleanToken, cookieHeader, executor)
            }
            val billsPrevDef = async {
                fetchBills(prevStart, prevEnd, cleanToken, cookieHeader, executor)
            }
            val elecDef = async {
                if (boundRoomJson.isBlank()) {
                    null to null
                } else {
                    fetchEndpoint("/miniprogram/queryroominfo", boundRoomJson, cleanToken, cookieHeader, executor)
                }
            }
            val (current, currentFailure) = billsCurrentDef.await()
            val (previous, previousFailure) = billsPrevDef.await()
            val (electricity, electricityFailure) = elecDef.await()
            val diagnostics = listOfNotNull(accountFailure, currentFailure, previousFailure, electricityFailure).distinct()
            if (account == null && current.status == EcardFetchStatus.FAILED &&
                previous.status == EcardFetchStatus.FAILED && electricity == null
            ) {
                return@coroutineScope EcardDirectFetchResult.Failed(
                    diagnostics.firstOrNull { it.errorCategory == EcardErrorCategory.AUTH_EXPIRED }
                        ?: diagnostics.firstOrNull() ?: EcardFailure(EcardErrorCategory.INVALID_RESPONSE)
                )
            }
            val aggregated = buildAggregatedEcardJson(
                accountJson = account?.toString(),
                billsCurrentJson = packBillRows(current),
                billsPrevJson = packBillRows(previous),
                elecRoomJson = electricity?.toString(),
                boundRoomName = boundRoomName,
                authToken = null,
                boundRoomParamsJson = boundRoomJson,
                sections = EcardSyncSections(
                    current.status,
                    previous.status,
                    when {
                        boundRoomJson.isBlank() -> EcardFetchStatus.SKIPPED
                        electricity == null -> EcardFetchStatus.FAILED
                        else -> EcardFetchStatus.COMPLETE
                    }
                )
            )
            EcardDirectFetchResult.Success(aggregated, diagnostics)
        }
    }

    private suspend fun fetchEndpoint(
        path: String,
        body: String,
        token: String,
        cookie: String?,
        executor: suspend (path: String, bodyJson: String, accessToken: String, cookieHeader: String?) -> String
    ): Pair<JsonObject?, EcardFailure?> {
        val hasCookie = !cookie.isNullOrBlank()
        return try {
            val raw = executor(path, body, token, cookie)
            val value = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                ?: return null to EcardFailure(EcardErrorCategory.INVALID_RESPONSE, endpoint = path, hadCookie = hasCookie)
            val code = ecardResponseCode(value)
            if (code == null || code == "0") {
                value to null
            } else {
                null to classifyResponseFailure(
                    baseFailure = businessFailure(code),
                    endpoint = path,
                    bodyText = raw,
                    hadCookie = hasCookie
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RequestFailed) {
            null to failure.diagnostic
        } catch (_: IOException) {
            null to EcardFailure(EcardErrorCategory.NETWORK, endpoint = path, hadCookie = hasCookie)
        }
    }

    private fun packBillRows(result: EcardBillPages): String =
        buildJsonObject { put("list", result.rows) }.toString()

    private suspend fun fetchBills(
        start: String,
        end: String,
        token: String,
        cookie: String?,
        executor: suspend (path: String, bodyJson: String, accessToken: String, cookieHeader: String?) -> String
    ): Pair<EcardBillPages, EcardFailure?> {
        var diagnostic: EcardFailure? = null
        val pages = collectEcardBillPages(MAX_BILL_PAGES) { page ->
            val body = buildJsonObject {
                put("pageno", page)
                put("pagesize", BILL_PAGE_SIZE)
                put("startdate", start)
                put("enddate", end)
            }
            val (response, failure) = fetchEndpoint("/miniprogram/getbilldata", body.toString(), token, cookie, executor)
            diagnostic = failure
            response
        }
        return pages to diagnostic
    }

    private fun postJson(
        path: String,
        bodyJson: String,
        accessToken: String,
        cookieHeader: String?
    ): String {
        val authHeader = if (accessToken.startsWith("Bearer ")) accessToken else "Bearer $accessToken"
        val url = URL("$BASE_URL$path")
        val conn = (url.openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 6_000
            conn.readTimeout = 8_000
            conn.instanceFollowRedirects = false
            conn.doOutput = true
            conn.setRequestProperty("sw-Authorization", authHeader)
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Origin", "https://ecard.sit.edu.cn")
            conn.setRequestProperty("Referer", REFERER_URL)
            if (!cookieHeader.isNullOrBlank()) {
                conn.setRequestProperty("Cookie", cookieHeader)
            }
            conn.outputStream.use { out ->
                out.write(bodyJson.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errorText = runCatching {
                    conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                        val buf = CharArray(2048)
                        val count = reader.read(buf)
                        if (count > 0) String(buf, 0, count) else null
                    }
                }.getOrNull()
                val base = httpFailure(code, url.toURI(), conn.getHeaderField("Location"))
                throw RequestFailed(
                    classifyResponseFailure(
                        baseFailure = base,
                        endpoint = path,
                        bodyText = errorText,
                        hadCookie = !cookieHeader.isNullOrBlank()
                    )
                )
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
