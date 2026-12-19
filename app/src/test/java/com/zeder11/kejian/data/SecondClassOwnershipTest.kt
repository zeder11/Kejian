package com.zeder11.kejian.data

import com.zeder11.kejian.data.ScheduleRepository.SecondClassSyncRejectReason.*
import com.zeder11.kejian.sit.ParsedSecondClassAll
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitPortalParser
import org.junit.Assert.*
import org.junit.Test

class SecondClassOwnershipTest {
    private val initial = SecondClassConfig(syncEpoch = 7L)
    private val manual = SecondClassRecordEntity(
        id = "m", title = "手填", category = SecondClassCategory.MORAL, creditsScaled = 20
    )
    private val legacy = manual.copy(id = "old", source = "xg", schoolRecordId = "old-id")
    private val activity = CampusActivityEntity(id = "old-act", source = "xg", title = "旧活动")
    private val a = "2500000001"
    private val b = "2500000002"
    private val unowned = initial.copy(summary = SecondClassSummarySnapshot(
        syncedAt = "2026-12-01T12:00", effectiveCreditsScaled = 330
    ))

    private fun read(id: String, summary: String = "", items: String = record("r1")): ParsedSecondClassAll =
        SitPortalParser.parseSecondClassAllJson(
            """{"studentId":"$id",$summary"records":{"studentId":"$id","items":[$items]},"activities":{"items":[]}}""",
            "2026-12-05T11:00"
        ).getOrThrow()

    private fun record(id: String) =
        """{"schoolRecordId":"$id","活动名称":"活动$id","学分大类":"德育","认定学分":"0.10"}"""

    private fun summary(id: String) = """"summary":{"studentId":"$id","fields":{"学分":"5.00"}},"""

    private fun plan(
        parsed: ParsedSecondClassAll,
        config: SecondClassConfig = initial,
        records: List<SecondClassRecordEntity> = listOf(manual),
        activities: List<CampusActivityEntity> = emptyList(),
        epoch: Long = config.syncEpoch,
        token: ScheduleRepository.UnboundSecondClassConfirmation? = null
    ) = ScheduleRepository.planSecondClassWrite(config, records, activities, parsed, epoch, token)

    @Test fun firstAnonymousAndConflictingBatchesCannotWriteEvenWhenNoOwnerExists() {
        for (id in listOf("", "  ", "null", "匿名", "123")) {
            val attempt = plan(read(id))
            assertEquals(UNIDENTIFIED_ACCOUNT, attempt.rejected)
            assertSame(initial, attempt.config)
            assertFalse(attempt.clearXgData)
            assertNull(attempt.confirmationRequired)
        }
        assertEquals(CONFLICTING_ACCOUNT_IN_BATCH, plan(read(a, summary(b))).rejected)
        assertEquals(UNIDENTIFIED_ACCOUNT, plan(read(""), unowned, listOf(legacy)).rejected)
        val ownerFromSummary = plan(read("", summary(a)))
        assertNull(ownerFromSummary.rejected)
        assertEquals(a, ownerFromSummary.config.summary?.ownerStudentId)
    }

    @Test fun firstBindAndSwitchInvalidateOlderRequestsButSameAccountRetainsSummary() {
        val bound = plan(read(a, summary(a)))
        assertNull(bound.rejected)
        assertFalse(bound.switchedAccount)
        assertFalse(bound.clearXgData)
        assertEquals(8L, bound.config.syncEpoch)
        assertEquals("2026-12-05T11:00", bound.config.summary?.syncedAt)
        assertEquals(STALE_EPOCH, plan(read(b), bound.config, epoch = 7L).rejected)
        assertEquals(UNIDENTIFIED_ACCOUNT, plan(read(""), bound.config).rejected)
        val again = plan(read(a), bound.config)
        assertEquals(bound.config, again.config)
        assertFalse(again.clearXgData)
        val switched = plan(read(b, items = ""), bound.config)
        assertTrue(switched.switchedAccount)
        assertTrue(switched.clearXgData)
        assertEquals(9L, switched.config.syncEpoch)
        assertEquals(SecondClassSummarySnapshot(ownerStudentId = b), switched.config.summary)
        assertEquals(STALE_EPOCH, plan(read(a), switched.config, epoch = 8L).rejected)
    }

    @Test fun anonymousSummaryCannotBeAdoptedByIncomingDetailsOrFailedSummary() {
        val tentative = plan(read(a), unowned)
        assertEquals(UNBOUND_LOCAL_DATA, tentative.rejected)
        assertSame(unowned, tentative.config)
        assertNull(tentative.confirmationRequired)
        for (failed in listOf(""""timedOut":true""", """"status":"FAILED"""", """"status":"PARTIAL"""")) {
            val response = read(a, """"summary":{$failed,"studentId":"$a","fields":{"学分":"9.00"}},""")
            assertEquals(SecondClassSyncStatus.FAILED, response.summary.status)
            val attempt = plan(response, unowned, listOf(legacy))
            assertEquals(UNBOUND_LOCAL_DATA, attempt.rejected)
            assertSame(unowned, attempt.config)
            assertNull(attempt.confirmationRequired)
        }
        val replacement = plan(read(a, summary(a)), unowned)
        assertNull(replacement.rejected)
        assertEquals(a, replacement.config.summary?.ownerStudentId)
        assertEquals(500, replacement.config.summary?.effectiveCreditsScaled)
    }

    @Test fun legacyRowsRequireTrustedSummaryAndConsentBoundToResponseAndSnapshot() {
        val rows = listOf(manual, legacy)
        val acts = listOf(activity)
        val response = read(a, summary(a))
        val blocked = plan(read(a), initial, rows, acts)
        assertEquals(UNBOUND_LOCAL_DATA, blocked.rejected)
        assertNull(blocked.confirmationRequired)
        assertNull(plan(read(a, summary("")), initial, rows, acts).confirmationRequired)
        val waiting = plan(response, initial, rows, acts)
        val badOwner = initial.copy(summary = SecondClassSummarySnapshot(ownerStudentId = "null"))
        assertEquals(UNBOUND_LOCAL_DATA, plan(response, badOwner, rows, acts).rejected)
        assertEquals(UNBOUND_LOCAL_DATA, waiting.rejected)
        assertFalse(waiting.clearXgData)
        assertSame(initial, waiting.config)
        val token = waiting.confirmationRequired!!
        assertEquals(1, token.recordCount)
        assertEquals(1, token.activityCount)
        assertFalse(token.toString().contains(a))
        val confirmed = plan(response, initial, rows, acts, token = token)
        assertNull(confirmed.rejected)
        assertTrue(confirmed.clearXgData)
        assertFalse(confirmed.switchedAccount)
        assertEquals(a, confirmed.config.summary?.ownerStudentId)
        assertEquals(STALE_EPOCH, plan(response, initial, rows, acts, token = token).rejected)
    }

    @Test fun cancelledChangedReplayedAndStaleConfirmationsCannotClearData() {
        val response = read(a, summary(a))
        val acts = listOf(activity)
        fun token() = plan(response, unowned, activities = acts).confirmationRequired!!
        val cancelled = token().also { it.cancel() }
        for (invalid in listOf(
            plan(response, unowned, activities = acts, token = cancelled),
            plan(response.copy(), unowned, activities = acts, token = token()),
            plan(response, unowned, activities = listOf(activity.copy(note = "编辑")), token = token()),
            plan(response, unowned, activities = acts, epoch = 6L, token = token()),
            plan(response, unowned, listOf(legacy), acts, token = token()),
            plan(response, unowned, token = token())
        )) {
            assertEquals(STALE_EPOCH, invalid.rejected)
            assertFalse(invalid.clearXgData)
            assertSame(unowned, invalid.config)
        }
    }

    @Test fun incompleteOrAmbiguousListsDoNotOfferToReplaceLegacyRows() {
        val single = record("r1")
        val raw = """{"studentId":"$a",${summary(a)}"records":{"items":[$single]},"activities":{"items":[]}}"""
        for (payload in listOf(
            raw.replace("\"activities\":{", "\"activities\":{\"timedOut\":true,"),
            raw.replace("\"activities\":{", "\"activities\":{\"status\":\"PARTIAL\","),
            raw.replace("\"activities\":{", "\"activities\":{\"status\":\"UNKNOWN\","),
            raw.replace("\"records\":{", "\"records\":{\"reportedTotal\":2,"),
            raw.replace(single, "$single,$single"),
            raw.replace(single, "$single,{}")
        )) {
            val parsed = SitPortalParser.parseSecondClassAllJson(payload).getOrThrow()
            val attempt = plan(parsed, unowned, listOf(legacy))
            assertEquals(UNBOUND_LOCAL_DATA, attempt.rejected)
            assertNull(attempt.confirmationRequired)
            assertSame(unowned, attempt.config)
            assertFalse(attempt.clearXgData)
        }
    }

    @Test fun mixedPageResultsRetainSchoolIdsAndLastGoodSummary() {
        val bound = plan(read(a, summary(a))).config
        val repeated = listOf("r2", "r1", "r2").joinToString { record(it) }
        val raw = """{"studentId":"$a","summary":{"timedOut":true},
            "records":{"items":[$repeated],"reportedTotal":3,"status":"PARTIAL"},
            "activities":{"timedOut":true}}"""
        val response = SitPortalParser.parseSecondClassAllJson(raw).getOrThrow()
        assertEquals(SecondClassSyncStatus.FAILED, response.summary.status)
        assertEquals(SecondClassSyncStatus.FAILED, response.activities.status)
        val planned = plan(response, bound, listOf(manual, legacy))
        assertFalse(planned.clearXgData)
        assertEquals(bound, planned.config)
        val merged = ScheduleRepository.mergeSecondClassRecords(listOf(manual, legacy), response.records.data!!)
        assertEquals(SecondClassSyncStatus.PARTIAL, merged.outcome.status)
        assertEquals(listOf("r2", "r1"), merged.recordsToUpsert.map { it.schoolRecordId })
        assertEquals(2, merged.outcome.addedCount)
        val retry = read(a, items = repeated)
        val replay = ScheduleRepository.mergeSecondClassRecords(merged.recordsToUpsert, retry.records.data!!)
        assertEquals(0, replay.outcome.addedCount)
        assertEquals(merged.recordsToUpsert.map { it.id }, replay.recordsToUpsert.map { it.id })
    }

    @Test fun switchingAccountWithOnlyAPartialBlankPageCannotClearTheLastGoodData() {
        val bound = plan(read(a, summary(a))).config
        for (key in listOf("records", "activities")) {
            val other = if (key == "records") "activities" else "records"
            val payload = """{"studentId":"$b","summary":{"timedOut":true},"$key":{"studentId":"$b","status":"PARTIAL","items":[]},"$other":{"timedOut":true}}"""
            val parsed = SitPortalParser.parseSecondClassAllJson(payload).getOrThrow()
            val attempt = plan(parsed, bound, listOf(legacy, manual), listOf(activity))
            assertFalse(attempt.clearXgData)
            assertFalse(attempt.switchedAccount)
            assertSame(bound, attempt.config)
            assertNotNull(attempt.rejected)
        }
        val switched = plan(read(b, items = ""), bound, listOf(legacy, manual), listOf(activity))
        assertTrue(switched.switchedAccount)
        assertTrue(switched.clearXgData)
    }
}
