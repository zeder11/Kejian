package com.zeder11.kejian.sit

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class EcardBillPagesTest {
    @Test
    fun fetchesUntilAnExplicitEmptyPage() = runTest {
        val requested = mutableListOf<Int>()
        val result = collectEcardBillPages(4) { page ->
            requested += page
            Json.parseToJsonElement(if (page < 3) """{"data":{"list":[{"id":$page}]}}""" else """{"list":[]}""")
        }
        assertEquals(listOf(1, 2, 3), requested)
        assertEquals(2, result.rows.size)
        assertEquals(EcardFetchStatus.COMPLETE, result.status)
    }

    @Test
    fun failedOrRepeatedPageKeepsDataWithoutMarkingItComplete() = runTest {
        val page = Json.parseToJsonElement("""{"data":{"list":[{"id":1}]}}""")
        val repeated = collectEcardBillPages(4) { page }
        val interrupted = collectEcardBillPages(4) { if (it == 1) page else null }
        val unavailable = collectEcardBillPages(4) { null }
        assertEquals(EcardFetchStatus.PARTIAL, repeated.status)
        assertEquals(EcardFetchStatus.PARTIAL, interrupted.status)
        assertEquals(1, interrupted.rows.size)
        assertEquals(EcardFetchStatus.FAILED, unavailable.status)
    }
}
