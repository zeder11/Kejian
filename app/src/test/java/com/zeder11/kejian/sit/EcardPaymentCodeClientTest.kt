package com.zeder11.kejian.sit

import com.zeder11.kejian.ui.computeQrSecondsLeft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 只测纯函数：解析逻辑按 2026-11-22 抓到的真实响应结构写死。
 * 网络部分（换票 / 取码）不在这里测，靠真机验证。
 */
class EcardPaymentCodeClientTest {

    private val tokenResponse =
        """{"retcode":"0","retmsg":"成功","retEnMsg":null,"data":{"type":"SIT","token":"eyJhbGciOiJIUzUxMiJ9.eyJpc3MiOiJjb20uc3Vwd2lzZG9tIn0.sig"}}"""

    private val qrResponse =
        """{"retcode":"0","retmsg":"成功","retEnMsg":null,"data":{"qrcode":"SWL2_rM0p4jtBJg6nVY7-VWo_Vbdu25-KSk5MFCC75VC5uQDjmCLxueeVfJRhc4oYlktjgKcKqej70BHE5Xm_4UHsPMbN7z5F46dZADcYeLUeJLY"}}"""

    private val errorResponse =
        """{"retcode":"1","retmsg":"参数验证失败！","retEnMsg":null,"data":null}"""

    @Test
    fun `login body carries three fields`() {
        val body = EcardPaymentCodeClient.buildLoginBody("张三", "2510724109", "AAAAAAAAAAAAAAAAAAAAAAAA")
        assertTrue(body.contains("\"custname\""))
        assertTrue(body.contains("\"stuempno\""))
        assertTrue(body.contains("\"pwd\""))
        assertTrue(body.contains("2510724109"))
        assertTrue(!body.contains("\"password\""))
    }

    @Test
    fun `token is parsed from success payload`() {
        val token = EcardPaymentCodeClient.parseToken(tokenResponse)
        assertEquals("eyJhbGciOiJIUzUxMiJ9.eyJpc3MiOiJjb20uc3Vwd2lzZG9tIn0.sig", token)
    }

    @Test
    fun `qr code is parsed from success payload`() {
        val code = EcardPaymentCodeClient.parseQrCode(qrResponse)
        assertEquals(
            "SWL2_rM0p4jtBJg6nVY7-VWo_Vbdu25-KSk5MFCC75VC5uQDjmCLxueeVfJRhc4oYlktjgKcKqej70BHE5Xm_4UHsPMbN7z5F46dZADcYeLUeJLY",
            code
        )
        assertEquals(112, code!!.length)
        assertTrue(code.startsWith("SWL2_"))
    }

    @Test
    fun `failed retcode yields null and readable message`() {
        assertNull(EcardPaymentCodeClient.parseToken(errorResponse))
        assertNull(EcardPaymentCodeClient.parseQrCode(errorResponse))
        assertEquals("1", EcardPaymentCodeClient.retcode(errorResponse))
        assertEquals("参数验证失败！", EcardPaymentCodeClient.parseMessage(errorResponse))
    }

    @Test
    fun `garbage payload does not crash`() {
        assertNull(EcardPaymentCodeClient.parseToken("<html>502</html>"))
        assertNull(EcardPaymentCodeClient.parseQrCode(""))
        assertNull(EcardPaymentCodeClient.retcode("not json"))
    }

    @Test
    fun `qr countdown respects real elapsed clock across screen lock`() {
        assertEquals(60, computeQrSecondsLeft(issuedAtElapsedMs = 1_000L, nowElapsedMs = 1_000L, ttlSeconds = 60))
        assertEquals(25, computeQrSecondsLeft(issuedAtElapsedMs = 1_000L, nowElapsedMs = 36_000L, ttlSeconds = 60))
        assertEquals(0, computeQrSecondsLeft(issuedAtElapsedMs = 1_000L, nowElapsedMs = 61_000L, ttlSeconds = 60))
        assertEquals(0, computeQrSecondsLeft(issuedAtElapsedMs = 1_000L, nowElapsedMs = 95_000L, ttlSeconds = 60))
        assertEquals(0, computeQrSecondsLeft(issuedAtElapsedMs = 0L, nowElapsedMs = 10_000L, ttlSeconds = 60))
    }
}
