package com.zeder11.kejian.widget

import org.junit.Assert.assertTrue
import org.junit.Test

class WeekGridWidgetRendererTest {
    @Test
    fun computeBitmapSize_alwaysStaysWithinBinderIpcByteBudget() {
        val sizes = listOf(
            180 to 160,
            260 to 260,
            320 to 340,
            420 to 520,
            600 to 640
        )
        for ((wDp, hDp) in sizes) {
            val (wPx, hPx) = WeekGridWidgetRenderer.computeBitmapSize(wDp, hDp)
            assertTrue("Expected min pixel size for $wDp x $hDp", wPx >= 280 && hPx >= 240)
            val byteCount = wPx.toLong() * hPx.toLong() * 4L
            assertTrue("Expected Binder-safe buffer <= 780KB, got $byteCount", byteCount <= 780_000L)
        }
    }
}
