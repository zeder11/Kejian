package com.zeder11.kejian.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

internal fun InputStream.readUtf8Limited(maxBytes: Int): String {
    require(maxBytes > 0)
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val remaining = maxBytes - output.size()
        val count = read(buffer, 0, minOf(buffer.size - 1, remaining) + 1)
        if (count == -1) return output.toString(Charsets.UTF_8.name())
        if (count > remaining) throw IOException("Response exceeded the size limit")
        output.write(buffer, 0, count)
    }
}
