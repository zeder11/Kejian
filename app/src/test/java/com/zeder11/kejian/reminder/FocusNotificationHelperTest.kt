package com.zeder11.kejian.reminder

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusNotificationHelperTest {
    @Test
    fun buildFocusParamJson_producesValidCompactParamV2UnderSizeLimit() {
        val raw = FocusNotificationHelper.buildFocusParamJson(
            ticker = "15 分钟后上课 · 物理化学",
            shortTitle = "物理化学",
            detailText = "实验楼 B106 · 15:45–16:30",
            startEpochMillis = 1_795_000_000_000L,
            endEpochMillis = 1_795_002_700_000L,
            isCountDown = true,
            progressPercent = 40
        )
        assertTrue("Expected compact payload < 3072 bytes, was ${raw.toByteArray().size}", raw.toByteArray().size < 3072)

        val root = Json.parseToJsonElement(raw).jsonObject
        val v2 = root["param_v2"]!!.jsonObject
        assertEquals(1, v2["protocol"]!!.jsonPrimitive.int)
        val island = v2["param_island"]!!.jsonObject
        val big = island["bigIslandArea"]!!.jsonObject
        assertEquals("物理化学", big["leftContent"]!!.jsonObject["baseInfo"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals(40, big["progressInfo"]!!.jsonObject["progress"]!!.jsonPrimitive.int)
    }
}
