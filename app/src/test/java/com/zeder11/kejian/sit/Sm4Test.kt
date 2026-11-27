package com.zeder11.kejian.sit

import com.zeder11.kejian.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * SM4 实现单测：
 * 1) GB/T 32907-2016 官方测试向量
 * 2) 对 6 位密码做 PKCS7 填充加密的确定性校验
 * 3) 未注入自定义密钥时，[EcardPaymentCodeClient.encodePwd] 明确返回 null
 */
class Sm4Test {

    private fun hex(s: String): ByteArray =
        s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun toHex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    @Test
    fun `matches official GB-T 32907 vector`() {
        val key = hex("0123456789abcdeffedcba9876543210")
        val plain = hex("0123456789abcdeffedcba9876543210")
        val out = Sm4.encryptEcbPkcs7(key, plain)
        // 输入整块，PKCS7 会再补一整块 0x10，所以只比前 16 字节
        assertEquals("681edf34d206965e86b3e94f536e4246", toHex(out.copyOfRange(0, 16)))
    }

    @Test
    fun `encrypts 6-digit password with PKCS7 padding deterministically`() {
        val syntheticKey = "0123456789abcdef".toByteArray(Charsets.UTF_8)
        val out1 = Sm4.encryptEcbPkcs7(syntheticKey, "123456".toByteArray(Charsets.UTF_8))
        val out2 = Sm4.encryptEcbPkcs7(syntheticKey, "123456".toByteArray(Charsets.UTF_8))
        assertEquals(16, out1.size)
        assertEquals(toHex(out1), toHex(out2))
    }

    @Test
    fun `encodePwd yields 24 base64 chars or null without key`() {
        if (!EcardPaymentCodeClient.hasKey() || BuildConfig.ECARD_SM4_KEY.isBlank()) {
            assertNull("未配置密钥时应明确返回 null", EcardPaymentCodeClient.encodePwd("123456"))
            return
        }
        val encoded = EcardPaymentCodeClient.encodePwd("000000")!!
        assertEquals(24, encoded.length)
    }
}
