package com.zeder11.kejian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class LimitedInputTest {
    @Test
    fun acceptsUtf8AtTheByteLimitAndRejectsOneAdditionalByte() {
        val contents = "学工数据" + "x".repeat(8192)
        val bytes = contents.toByteArray(Charsets.UTF_8)
        assertEquals(contents, bytes.inputStream().use { it.readUtf8Limited(bytes.size) })
        assertThrows(IOException::class.java) {
            (bytes + 0.toByte()).inputStream().use { it.readUtf8Limited(bytes.size) }
        }
    }
}
