package com.zeder11.kejian.sit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import com.zeder11.kejian.BuildConfig
import com.zeder11.kejian.data.readUtf8Limited
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 校园卡付款码直连客户端（不走 WebView、不需要校园网/VPN）。
 *
 * 链路说明：
 *  1) POST /openservice/epeortalAuth/login  {custname, pwd, stuempno} -> data.token（2 小时）
 *  2) POST /openservice/miniprogram/offline  Header: sw-Authorization: Bearer <token> -> data.qrcode
 *  3) 二维码内容就是 data.qrcode（SWL2_ 开头，112 字符），本地画成二维码即可
 *
 * 注意：`pwd` 是学校要求的密文（24 字符），不是明文密码。本项目只保存这份密文，
 * 不保存、也不需要一卡通明文密码。
 */
internal sealed interface PayCodeOutcome<out T> {
    data class Ok<T>(val value: T) : PayCodeOutcome<T>
    data class Failed(val message: String, val needRebind: Boolean = false) : PayCodeOutcome<Nothing>
}

internal object EcardPaymentCodeClient {
    private const val BASE_URL = "https://ecard.sit.edu.cn/openservice"
    private const val UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 14_0_1 like Mac OS X) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Mobile/15E148"

    private val json = Json { ignoreUnknownKeys = true }

    private data class CachedToken(
        val credKey: String,
        val token: String,
        val acquiredAtMs: Long
    )

    private const val TOKEN_CACHE_TTL_MS = 100L * 60L * 1000L

    @Volatile
    private var cachedToken: CachedToken? = null

    fun clearCachedToken() {
        cachedToken = null
    }

    private fun credentialKey(custname: String, stuempno: String, password: String): String =
        "${custname.trim()}|${stuempno.trim()}|${password.trim().hashCode()}"

    /**
     * 学校 `epeortalAuth/login` 要求 `pwd` 是 `base64(SM4-ECB(密码))`。
     *
     * 密钥不放源码：来自本机 `local.properties` 的 `ecard.sm4Key`，经 BuildConfig 注入，
     * 该文件已被 .gitignore 排除，仓库里只有空值。没配置时 [encodePwd] 返回 null，
     * 上层会给出"未配置密钥"的提示而不是静默失败。
     */
    private val PWD_KEY: ByteArray? =
        BuildConfig.ECARD_SM4_KEY.takeIf { it.isNotBlank() }?.toByteArray(Charsets.UTF_8)

    /** 把一卡通密码（通常 6 位数字）算成接口要的 pwd 字段；未配置密钥时返回 null。 */
    fun encodePwd(password: String): String? {
        val key = PWD_KEY ?: return null
        val cipher = Sm4.encryptEcbPkcs7(key, password.toByteArray(Charsets.UTF_8))
        return java.util.Base64.getEncoder().encodeToString(cipher)
    }

    fun hasKey(): Boolean = PWD_KEY != null

    /** 登录接口请求体（纯函数，单元测试覆盖）。 */
    fun buildLoginBody(custname: String, stuempno: String, pwdCipher: String): String =
        buildJsonObject {
            put("custname", custname.trim())
            put("pwd", pwdCipher.trim())
            put("stuempno", stuempno.trim())
        }.toString()

    fun parseToken(raw: String): String? = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        if (retcodeOf(root) != "0") return@runCatching null
        root["data"]?.jsonObject?.get("token")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun parseQrCode(raw: String): String? = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        if (retcodeOf(root) != "0") return@runCatching null
        root["data"]?.jsonObject?.get("qrcode")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun parseMessage(raw: String): String? = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        root["retmsg"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun retcode(raw: String): String? = runCatching {
        retcodeOf(json.parseToJsonElement(raw).jsonObject)
    }.getOrNull()

    private fun retcodeOf(root: JsonObject): String? =
        root["retcode"]?.jsonPrimitive?.content

    suspend fun refreshToken(
        custname: String,
        stuempno: String,
        password: String
    ): PayCodeOutcome<String> = withContext(Dispatchers.IO) {
        val pwd = encodePwd(password)
            ?: return@withContext PayCodeOutcome.Failed("本机未配置付款码密钥，无法生成凭据")
        try {
            val raw = post("/epeortalAuth/login", buildLoginBody(custname, stuempno, pwd))
            val token = parseToken(raw)
            if (token != null) {
                cachedToken = CachedToken(
                    credKey = credentialKey(custname, stuempno, password),
                    token = token,
                    acquiredAtMs = System.currentTimeMillis()
                )
                PayCodeOutcome.Ok(token)
            } else {
                clearCachedToken()
                PayCodeOutcome.Failed(
                    "换票失败：${parseMessage(raw) ?: "返回内容无法识别"}",
                    needRebind = parseMessage(raw)?.contains("密码") == true
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: HttpStatusFailure) {
            clearCachedToken()
            when (failure.code) {
                401, 403 -> PayCodeOutcome.Failed("凭据已失效，请重新导入", needRebind = true)
                else -> PayCodeOutcome.Failed("换票接口返回 HTTP ${failure.code}")
            }
        } catch (_: IOException) {
            PayCodeOutcome.Failed("网络不可用，请检查网络后重试")
        }
    }

    /** 优先复用未过期的 2 小时票据直接取码；首次或缓存票据失效时自动重新换票并重试。 */
    suspend fun fetchQrCodeWithAutoRefresh(
        custname: String,
        stuempno: String,
        password: String,
        onTokenRefreshed: ((String) -> Unit)? = null
    ): PayCodeOutcome<String> {
        val key = credentialKey(custname, stuempno, password)
        val cached = cachedToken
        if (cached != null && cached.credKey == key &&
            (System.currentTimeMillis() - cached.acquiredAtMs) in 0L..TOKEN_CACHE_TTL_MS
        ) {
            val direct = fetchQrCode(cached.token)
            if (direct is PayCodeOutcome.Ok) return direct
        }
        clearCachedToken()
        return when (val minted = refreshToken(custname, stuempno, password)) {
            is PayCodeOutcome.Ok -> {
                onTokenRefreshed?.invoke(minted.value)
                fetchQrCode(minted.value)
            }
            is PayCodeOutcome.Failed -> minted
        }
    }

    suspend fun fetchQrCode(token: String): PayCodeOutcome<String> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        if (clean.isBlank()) return@withContext PayCodeOutcome.Failed("没有可用的登录票据", needRebind = true)
        try {
            val raw = post("/miniprogram/offline", "{}", clean)
            val code = parseQrCode(raw)
            if (code != null) {
                PayCodeOutcome.Ok(code)
            } else {
                val msg = parseMessage(raw)
                PayCodeOutcome.Failed("取码失败：${msg ?: "返回内容无法识别"}")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: HttpStatusFailure) {
            when (failure.code) {
                401, 403 -> PayCodeOutcome.Failed("登录票据已过期", needRebind = false)
                else -> PayCodeOutcome.Failed("取码接口返回 HTTP ${failure.code}")
            }
        } catch (_: IOException) {
            PayCodeOutcome.Failed("网络不可用，请检查网络后重试")
        }
    }

    private class HttpStatusFailure(val code: Int) : IOException("HTTP $code")

    private fun post(path: String, bodyJson: String, token: String? = null): String {
        val url = URL("$BASE_URL$path")
        val conn = (url.openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.instanceFollowRedirects = false
            conn.doOutput = true
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Origin", "https://ecard.sit.edu.cn")
            conn.setRequestProperty("Referer", "https://ecard.sit.edu.cn/epeortal/pages/h5/qrcode")
            if (!token.isNullOrBlank()) {
                conn.setRequestProperty(
                    "sw-Authorization",
                    if (token.startsWith("Bearer ")) token else "Bearer $token"
                )
            }
            conn.outputStream.use { out -> out.write(bodyJson.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                runCatching { conn.errorStream?.close() }
                throw HttpStatusFailure(code)
            }
            return conn.inputStream.use { it.readUtf8Limited(512 * 1024) }
        } finally {
            conn.disconnect()
        }
    }
}
