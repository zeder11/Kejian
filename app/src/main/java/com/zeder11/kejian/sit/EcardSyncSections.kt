package com.zeder11.kejian.sit

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class EcardFetchStatus { COMPLETE, PARTIAL, FAILED, SKIPPED }

data class EcardSyncSections(
    val currentBills: EcardFetchStatus,
    val previousBills: EcardFetchStatus,
    val electricity: EcardFetchStatus
)

internal fun ecardResponseCode(value: JsonObject): String? =
    (value["retcode"] as? JsonPrimitive)?.contentOrNull

internal fun ecardBillRows(value: JsonElement?): JsonArray? {
    val envelope = value as? JsonObject ?: return null
    if (ecardResponseCode(envelope)?.let { it != "0" } == true) return null
    val outer = envelope["data"] as? JsonObject
    val inner = outer?.get("data") as? JsonObject
    return sequenceOf(inner, outer, envelope).mapNotNull { it?.get("list") as? JsonArray }.firstOrNull()
}

internal data class EcardBillPages(val rows: JsonArray, val status: EcardFetchStatus)

internal suspend fun collectEcardBillPages(
    maxPages: Int,
    fetchPage: suspend (Int) -> JsonElement?
): EcardBillPages {
    val rows = mutableListOf<JsonElement>()
    val seenPages = mutableSetOf<JsonArray>()
    fun incomplete() = EcardBillPages(
        JsonArray(rows), if (rows.isEmpty()) EcardFetchStatus.FAILED else EcardFetchStatus.PARTIAL
    )
    for (page in 1..maxPages) {
        val response = try {
            fetchPage(page)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return incomplete()
        }
        val items = ecardBillRows(response) ?: return incomplete()
        if (items.isEmpty()) return EcardBillPages(JsonArray(rows), EcardFetchStatus.COMPLETE)
        if (!seenPages.add(items)) return incomplete()
        rows.addAll(items)
    }
    return incomplete()
}
