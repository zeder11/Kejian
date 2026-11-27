package com.zeder11.kejian.sit

/**
 * 纯 Kotlin 的 SM4（GB/T 32907-2016）分组加密，只实现 ECB + PKCS7。
 *
 * 为什么自己写：整个 SM4 只有一个用途——把 6 位一卡通密码加密成
 * `epeortalAuth` 要的 16 字节密文（`base64(SM4-ECB(password))`）。
 * 为一个函数引入 BouncyCastle（约 7 MB）不划算。
 *
 * 正确性由单元测试保证：内置国标 GB/T 32907-2016 官方测试向量。
 */
internal object Sm4 {
    private const val BLOCK = 16

    private val SBOX: IntArray = (
        "d690e9fecce13db716b614c228fb2c05" +
            "2b679a762abe04c3aa44132649860699" +
            "9c4250f491ef987a33540b43edcfac62" +
            "e4b31ca9c908e89580df94fa758f3fa6" +
            "4707a7fcf37317ba83593c19e6854fa8" +
            "686b81b27164da8bf8eb0f4b70569d35" +
            "1e240e5e6358d1a225227c3b01217887" +
            "d40046579fd327524c3602e7a0c4c89e" +
            "eabf8ad240c738b5a3f7f2cef96115a1" +
            "e0ae5da49b341a55ad933230f58cb1e3" +
            "1df6e22e8266ca60c02923ab0d534e6f" +
            "d5db3745defd8e2f03ff6a726d6c5b51" +
            "8d1baf92bbddbc7f11d95c411f105ad8" +
            "0ac13188a5cd7bbd2d74d012b8e5b4b0" +
            "8969974a0c96777e65b9f109c56ec684" +
            "18f07dec3adc4d2079ee5f3ed7cb3948"
        ).chunked(2).map { it.toInt(16) }.toIntArray()

    private val FK = intArrayOf(
        0xa3b1bac6.toInt(), 0x56aa3350, 0x677d9197, 0xb27022dc.toInt()
    )

    // CK 的每个字节 = (4i + j) × 7 mod 256
    private val CK = IntArray(32) { i ->
        (((4 * i) * 7) and 0xff shl 24) or
            (((4 * i + 1) * 7) and 0xff shl 16) or
            (((4 * i + 2) * 7) and 0xff shl 8) or
            (((4 * i + 3) * 7) and 0xff)
    }

    /** 对明文做 ECB + PKCS7 加密。明文长度任意，密文长度必为 16 的倍数。 */
    fun encryptEcbPkcs7(key: ByteArray, plain: ByteArray): ByteArray {
        require(key.size == BLOCK) { "SM4 key must be 16 bytes" }
        val roundKeys = expandKey(key)
        val padded = pkcs7Pad(plain)
        val out = ByteArray(padded.size)
        val block = ByteArray(BLOCK)
        var offset = 0
        while (offset < padded.size) {
            System.arraycopy(padded, offset, block, 0, BLOCK)
            val enc = encryptBlock(roundKeys, block)
            System.arraycopy(enc, 0, out, offset, BLOCK)
            offset += BLOCK
        }
        return out
    }

    private fun pkcs7Pad(input: ByteArray): ByteArray {
        val pad = BLOCK - input.size % BLOCK
        val out = ByteArray(input.size + pad)
        System.arraycopy(input, 0, out, 0, input.size)
        for (i in input.size until out.size) out[i] = pad.toByte()
        return out
    }

    private fun expandKey(key: ByteArray): IntArray {
        val k = IntArray(4)
        for (i in 0 until 4) k[i] = readWord(key, i * 4) xor FK[i]
        val rk = IntArray(32)
        for (i in 0 until 32) {
            val t = tau(k[(i + 1) % 4] xor k[(i + 2) % 4] xor k[(i + 3) % 4] xor CK[i])
            val next = k[i % 4] xor t xor rotl(t, 13) xor rotl(t, 23)
            rk[i] = next
            k[i % 4] = next
        }
        return rk
    }

    private fun encryptBlock(rk: IntArray, input: ByteArray): ByteArray {
        val x = IntArray(4) { readWord(input, it * 4) }
        for (i in 0 until 32) {
            val t = tau(x[(i + 1) % 4] xor x[(i + 2) % 4] xor x[(i + 3) % 4] xor rk[i])
            val next = x[i % 4] xor t xor rotl(t, 2) xor rotl(t, 10) xor rotl(t, 18) xor rotl(t, 24)
            x[i % 4] = next
        }
        val out = ByteArray(BLOCK)
        for (i in 0 until 4) writeWord(out, i * 4, x[3 - i])
        return out
    }

    private fun tau(value: Int): Int =
        (SBOX[(value ushr 24) and 0xff] shl 24) or
            (SBOX[(value ushr 16) and 0xff] shl 16) or
            (SBOX[(value ushr 8) and 0xff] shl 8) or
            SBOX[value and 0xff]

    private fun rotl(value: Int, bits: Int): Int = (value shl bits) or (value ushr (32 - bits))

    private fun readWord(src: ByteArray, offset: Int): Int =
        ((src[offset].toInt() and 0xff) shl 24) or
            ((src[offset + 1].toInt() and 0xff) shl 16) or
            ((src[offset + 2].toInt() and 0xff) shl 8) or
            (src[offset + 3].toInt() and 0xff)

    private fun writeWord(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value ushr 24).toByte()
        dst[offset + 1] = (value ushr 16).toByte()
        dst[offset + 2] = (value ushr 8).toByte()
        dst[offset + 3] = value.toByte()
    }
}
