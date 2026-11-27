package com.zeder11.kejian.reminder

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Builds optional Xiaomi HyperOS Focus / Super Island (`miui.focus.param`) metadata JSON.
 *
 * Note: Stock HyperOS checks an OEM package/signature whitelist before rendering `miui.focus.param`
 * natively and falls back to standard notifications for non-whitelisted APKs, whereas standard
 * Android Chronometer + Progress + Actions work across all ROMs and tools like HyperBridge.
 */
object FocusNotificationHelper {
    fun buildFocusParamJson(
        business: String = "kejian_schedule",
        ticker: String,
        shortTitle: String,
        detailText: String,
        startEpochMillis: Long? = null,
        endEpochMillis: Long? = null,
        isCountDown: Boolean = true,
        progressPercent: Int? = null
    ): String {
        val safeTicker = ticker.take(40)
        val safeShort = shortTitle.take(14)
        val safeDetail = detailText.take(48)
        val hasTimer = startEpochMillis != null && endEpochMillis != null && endEpochMillis > startEpochMillis

        val root = buildJsonObject {
            putJsonObject("param_v2") {
                put("protocol", 1)
                put("business", business)
                put("enableFloat", true)
                put("updatable", true)
                put("aodTitle", safeTicker)
                put("ticker", safeTicker)
                putJsonObject("baseInfo") {
                    put("type", 1)
                    put("title", safeShort)
                    put("content", safeDetail)
                }
                putJsonObject("param_island") {
                    put("islandProperty", 1)
                    putJsonObject("smallIslandArea") {
                        putJsonObject("leftContent") {
                            putJsonObject("baseInfo") {
                                put("type", 1)
                                put("title", safeShort)
                            }
                        }
                        if (hasTimer) {
                            putJsonObject("rightContent") {
                                putJsonObject("timerInfo") {
                                    put("startTime", startEpochMillis!!)
                                    put("endTime", endEpochMillis!!)
                                    put("isCountDown", isCountDown)
                                    put("format", "mm:ss")
                                }
                            }
                        }
                    }
                    putJsonObject("bigIslandArea") {
                        putJsonObject("leftContent") {
                            putJsonObject("baseInfo") {
                                put("type", 1)
                                put("title", safeShort)
                                put("content", safeDetail)
                            }
                        }
                        if (hasTimer) {
                            putJsonObject("rightContent") {
                                putJsonObject("timerInfo") {
                                    put("startTime", startEpochMillis!!)
                                    put("endTime", endEpochMillis!!)
                                    put("isCountDown", isCountDown)
                                    put("format", "mm:ss")
                                }
                            }
                        }
                        if (progressPercent != null) {
                            putJsonObject("progressInfo") {
                                put("progress", progressPercent.coerceIn(0, 100))
                            }
                        }
                    }
                }
            }
        }
        return root.toString()
    }
}
