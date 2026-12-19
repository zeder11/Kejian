package com.zeder11.kejian.data

import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.sit.EcardFetchStatus
import com.zeder11.kejian.sit.EcardSyncSections
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitPortalParser
import com.zeder11.kejian.ui.EcardSyncSummary
import com.zeder11.kejian.ui.GuidedPortalSyncReducer
import com.zeder11.kejian.ui.GuidedResultTone
import org.junit.Assert.*
import org.junit.Test

class EcardWriteSafetyTest {
    @Test fun stalePageBalanceAloneCannotTurnTimeoutIntoSuccess() {
        for (sections in listOf("", ""","sections":{"currentBills":"FAILED","previousBills":"FAILED","electricity":"FAILED"}""")) {
            val result = SitPortalParser.parseEcardSyncJson("""
                {"account":null,"fallbackToken":"same","elecRoom":null,"dom":{"domBalanceText":"20.00"}$sections}
            """.trimIndent())
            assertTrue(result.isFailure)
        }
    }

    @Test fun billsCanRefreshWithoutReplacingCachedBalanceWithPageText() {
        for (account in listOf("null", """{"retcode":500,"data":{"balance":800}}""",
            """{"retcode":0,"data":{"stuempno":"2500000001"}}""")) {
            val parsed = SitPortalParser.parseEcardSyncJson("""
                {"account":$account,"fallbackToken":"same","dom":{"domBalanceText":"20.00"},
                 "billsCurrent":{"list":[]},"sections":{"currentBills":"COMPLETE"}}
            """.trimIndent()).getOrThrow()
            assertNull(parsed.balanceYuan)
            val profile = CampusLogic.mergeEcardSyncProfile(cached, "", parsed.balanceYuan, 0, now,
                "", null, parsed.sections).profile
            assertEquals(cached.cardBalance, profile.cardBalance, 0.001)
            assertEquals(cached.cardLastUpdated, profile.cardLastUpdated)
            assertEquals(now, profile.billsLastUpdated)
            assertTrue(profile.lastSyncIncompleteHint.contains("余额未更新"))
        }
    }

    @Test fun confirmedZeroBalanceOverridesStalePage() {
        val parsed = SitPortalParser.parseEcardSyncJson("""
            {"account":{"retcode":0,"data":{"balance":0}},"dom":{"domBalanceText":"20.00"}}
        """.trimIndent()).getOrThrow()
        val profile = CampusLogic.mergeEcardSyncProfile(cached, "", parsed.balanceYuan, 0, now,
            "", null, parsed.sections).profile
        assertEquals(0.0, profile.cardBalance, 0.001)
        assertEquals(now, profile.cardLastUpdated)
    }

    @Test fun failedElectricityCannotRefreshFromStalePage() {
        for (status in listOf("FAILED", "SKIPPED", "PARTIAL", "COMPLETE")) {
            val parsed = SitPortalParser.parseEcardSyncJson("""
                {"account":{"retcode":"0","data":{"balance":500,"stuempno":"2500000001"}},
                 "sections":{"electricity":"$status"},"elecRoom":null,
                 "dom":{"domRoomName":"A101","domElecDegree":"11.2"}}
            """.trimIndent()).getOrThrow()
            assertNull(parsed.electricityRemainingKwh)
            assertEquals(if (status == "SKIPPED") EcardFetchStatus.SKIPPED else EcardFetchStatus.FAILED,
                parsed.sections.electricity)
            val profile = CampusLogic.mergeEcardSyncProfile(cached, "", parsed.balanceYuan, 0, now,
                "", parsed.electricityRemainingKwh, parsed.sections).profile
            assertEquals(cached.electricityLastUpdated, profile.electricityLastUpdated)
            assertEquals(now, profile.cardLastUpdated)
        }
    }

    @Test fun explicitNullReadingIsNotLegacyDomOnlyData() {
        val parsed = SitPortalParser.parseEcardSyncJson("""
            {"account":null,"elecRoom":null,"dom":{"domBalanceText":"0.00","domElecDegree":"10.5"}}
        """.trimIndent()).getOrThrow()
        assertNull(parsed.electricityRemainingKwh)
        assertEquals(EcardFetchStatus.FAILED, parsed.sections.electricity)
    }

    @Test fun fallbackRequiresExistingMatchingSessionAndNoAccountError() {
        fun read(account: String) = SitPortalParser.parseEcardSyncJson("""
            {"account":$account,"fallbackToken":"same","dom":{"domBalanceText":"45.20"},
             "billsCurrent":{"list":[]},"sections":{"currentBills":"COMPLETE"}}
        """.trimIndent()).getOrThrow()
        val parsed = read("null")
        assertNull(parsed.balanceYuan)
        val session = EcardSessionCache(accessToken = "same", studentId = "2500000001")
        assertTrue(ScheduleRepository.canPersistEcardSync(session.studentId, session, "", parsed.authToken))
        assertFalse(ScheduleRepository.canPersistEcardSync(session.studentId, session.copy(accessToken = "other"), "", parsed.authToken))
        assertFalse(ScheduleRepository.canPersistEcardSync("", EcardSessionCache(), "", parsed.authToken))
        assertNull(read("""{"retcode":403}""").authToken)
        assertNull(read("""{"code":500}""").authToken)
    }

    @Test fun restoreRefreshTriesBothAndPropagatesFailuresOnlyWhenRequested() = kotlinx.coroutines.runBlocking {
        for (strict in listOf(false, true)) for (failReminder in listOf(false, true)) {
            val calls = mutableListOf<String>()
            val result = runCatching {
                com.zeder11.kejian.refreshScheduleOutputs(strict,
                    reminders = { calls += "alarm"; if (failReminder) error("alarm") },
                    widgets = { calls += "widget"; if (!failReminder) error("widget") })
            }
            assertEquals(listOf("alarm", "widget"), calls)
            assertEquals(strict, result.isFailure)
        }
    }

    private val cached = CampusProfile(
        cardBalance = 12.50, cardLastUpdated = "2026-11-26T15:30",
        billsLastUpdated = "2026-11-25T09:30", electricityLastUpdated = "2026-11-21T12:30",
        dormRoomLabel = "合成宿舍"
    )
    private val complete = EcardSyncSections(EcardFetchStatus.COMPLETE, EcardFetchStatus.COMPLETE, EcardFetchStatus.COMPLETE)
    private val now = "2026-11-28T10:00"

    @Test fun changingGpaOrElectricitySettingsCannotClearASessionOnlyOwner() {
        for (edited in listOf(cached.copy(gpaScale = GpaScale.LINEAR_5_0), cached.copy(pricePerKwh = 0.8))) {
            val save = CampusLogic.resolveManualProfileSave(cached, edited, "2500000001", "")
            assertFalse(save.clearEcardAccountData)
            assertFalse(save.clearEcardSession)
            assertEquals(edited, save.profile)
        }
    }

    @Test fun failedAccountWithACompleteEmptyBillPageCannotAuthorizeAnAccountSwitch() {
        val parsed = SitPortalParser.parseEcardSyncJson("""{
            "account":{"retcode":"500","data":{"stuempno":"2500000002","balance":7777,"username":"合成"}},
            "billsCurrent":{"list":[]},"sections":{"currentBills":"COMPLETE"}
        }""").getOrThrow()
        assertNull(parsed.studentId)
        assertNull(parsed.username)
        assertNull(parsed.balanceYuan)
        assertFalse(ScheduleRepository.isPortalEcardOwnershipConfirmed(
            "2500000001", parsed.studentId.orEmpty(), "synthetic-session", parsed.authToken
        ))
    }

    @Test fun missingElectricityReadingMustNotLookLikeACompleteUpdate() {
        val result = CampusLogic.mergeEcardSyncProfile(cached, "", 10.0, 0, now, "", null, complete)
        assertEquals(cached.electricityLastUpdated, result.profile.electricityLastUpdated)
        assertTrue(result.profile.lastSyncIncompleteHint.contains("余电未更新"))
        assertEquals(now, result.profile.cardLastUpdated)
        assertEquals(now, result.profile.billsLastUpdated)
    }

    @Test fun editingTariffDuringSyncRetainsCurrentAccountRoomBalanceAndTimestamps() {
        val fresh = cached.copy(
            studentId = "2500000001", cardBalance = 49.0, cardLastUpdated = now, billsLastUpdated = now,
            dormRoomLabel = "新宿舍", lowElectricityKwh = 14.0, gpaScale = GpaScale.FINE_4_0,
            lastSyncIncompleteHint = "余电未更新"
        )
        val changes = cached.copy(pricePerKwh = 0.77, lowElectricityAlertEnabled = false)
        val result = CampusLogic.resolveManualProfileSave(fresh, changes, fresh.studentId, fresh.studentId, cached)
        assertFalse(result.clearEcardSession)
        assertFalse(result.clearEcardAccountData)
        assertEquals(fresh.copy(pricePerKwh = 0.77, lowElectricityAlertEnabled = false), result.profile)
        val stale = cached.copy(studentId = "2500000002")
        assertTrue(runCatching {
            CampusLogic.resolveManualProfileSave(fresh, stale.copy(lowElectricityKwh = 9.0), fresh.studentId, "", stale)
        }.isFailure)
        assertTrue(runCatching {
            CampusLogic.resolveManualProfileSave(fresh, stale, fresh.studentId, "", cached)
        }.isFailure)
    }

    @Test fun unchangedRoundedFieldsAndUnrelatedProfileEditsPreserveSyncedValues() {
        val original = cached.copy(pricePerKwh = 0.634, lowElectricityKwh = 8.012)
        val saved = CampusLogic.resolveManualProfileSave(
            original,
            original.copy(pricePerKwh = 0.63, lowElectricityKwh = 8.01, dormRoomLabel = " 新名称 ",
                alipayTopUpUrl = " https://example.invalid ", cardBalance = 999.0),
            "", "2500000001", original
        )
        assertEquals(original.copy(dormRoomLabel = "新名称", alipayTopUpUrl = "https://example.invalid"), saved.profile)
        assertFalse(saved.clearEcardSession)
    }

    @Test fun intentionalClearAndSwitchStillResetCardRecordsAndSession() {
        val stored = cached.copy(studentId = "2500000001")
        for (other in listOf("", "2500000002")) {
            val result = CampusLogic.resolveManualProfileSave(
                stored, stored.copy(studentId = other), stored.studentId, stored.studentId, stored
            )
            assertTrue(result.clearEcardAccountData)
            assertTrue(result.clearEcardSession)
            assertEquals(other, result.profile.studentId)
            assertEquals(0.0, result.profile.cardBalance, 0.0)
            assertEquals("", result.profile.billsLastUpdated)
            assertEquals("", result.profile.electricityLastUpdated)
        }
    }

    @Test fun failedAccountDoesNotInvalidateVerifiedDirectBillsOrAdvanceOtherTimestamps() {
        val session = EcardSessionCache(accessToken = "synthetic-session", studentId = "2500000001", sessionEpoch = 5L)
        val owner = cached.copy(studentId = session.studentId)
        for (status in listOf(""""retcode":"403"""", """"retcode":500""", """"code":401""", """"retcode":null""")) {
            val parsed = SitPortalParser.parseEcardSyncJson("""{
                "account":{$status,"data":{"stuempno":"2500000002","balance":8888}},
                "authToken":"untrusted-response",
                "billsCurrent":{"list":[{"billno":"S1","amount":"4.25","paytime":"20261122153000"}]},
                "sections":{"currentBills":"PARTIAL","previousBills":"FAILED","electricity":"FAILED"}
            }""").getOrThrow()
            assertNull(parsed.studentId)
            assertNull(parsed.authToken)
            assertNull(parsed.balanceYuan)
            assertEquals(EcardFetchStatus.PARTIAL, parsed.sections.currentBills)
            assertEquals(4.25, parsed.records.single().amount, 0.0)
            assertTrue(ScheduleRepository.isWriteSessionValid(session, session.accessToken, 5L, parsed.studentId))
            assertFalse(ScheduleRepository.isWriteSessionValid(session, session.accessToken, 4L, parsed.studentId))
            val result = CampusLogic.mergeEcardSyncProfile(owner, parsed.studentId.orEmpty(), parsed.balanceYuan,
                parsed.records.size, now, "", parsed.electricityRemainingKwh, parsed.sections)
            assertFalse(result.accountSwitched)
            assertEquals(owner.studentId, result.profile.studentId)
            assertEquals(owner.cardBalance, result.profile.cardBalance, 0.0)
            assertEquals(owner.cardLastUpdated, result.profile.cardLastUpdated)
            assertEquals(owner.electricityLastUpdated, result.profile.electricityLastUpdated)
            assertEquals(now, result.profile.billsLastUpdated)
            assertTrue(result.profile.lastSyncIncompleteHint.contains("仅同步部分"))
            assertTrue(result.profile.lastSyncIncompleteHint.contains("上月流水未更新"))
        }
        assertTrue(SitPortalParser.parseEcardSyncJson(
            """{"account":{"retcode":"500","data":{"stuempno":"2500000002","balance":7777}}}"""
        ).isFailure)
    }

    @Test fun failedOrUnusableBillsDoNotAdvanceLastSuccessfulBillTime() {
        val parsed = SitPortalParser.parseEcardSyncJson("""{
            "account":{"retcode":"0","data":{"balance":1370,"stuempno":"2500000001"}},
            "billsCurrent":{"list":[{"amount":"NaN","paytime":"20261122153000"}]},
            "billsPrev":{"list":[{"amount":"5.50","paytime":"20261022153000"}]},
            "sections":{"currentBills":"COMPLETE","previousBills":"FAILED","electricity":"SKIPPED"}
        }""").getOrThrow()
        assertEquals(EcardFetchStatus.FAILED, parsed.sections.currentBills)
        assertEquals(EcardFetchStatus.FAILED, parsed.sections.previousBills)
        assertTrue(parsed.records.isEmpty())
        val result = CampusLogic.mergeEcardSyncProfile(cached, parsed.studentId.orEmpty(),
            parsed.balanceYuan, 0, now, "", null, parsed.sections)
        assertEquals(cached.billsLastUpdated, result.profile.billsLastUpdated)
        assertEquals(cached.electricityLastUpdated, result.profile.electricityLastUpdated)
        assertTrue(result.profile.lastSyncIncompleteHint.contains("流水未更新"))
    }

    @Test fun modifiedDormRejectsStaleReadingWhileRealZeroRemainsAValidCompleteReading() {
        val session = EcardSessionCache(boundRoomJson = "B", roomEpoch = 12)
        assertFalse(ScheduleRepository.isElectricityWriteValid(session, 11L, "A"))
        val stale = ScheduleRepository.EcardSyncOutcome(
            12.0, 0, 0, syncedElectricityKwh = null, electricityWriteRejected = true
        )
        val rejected = EcardSyncSummary(stale, stale.appliedSections(complete))
        assertEquals(EcardFetchStatus.FAILED, rejected.sections.electricity)
        assertFalse(rejected.message().contains("0 度"))
        val warning = GuidedPortalSyncReducer.buildEcardGuidedResult(rejected)
        assertEquals(GuidedResultTone.PARTIAL, warning.tone)
        assertEquals(SecondClassSyncStatus.FAILED, warning.sections.last().status)
        assertFalse(warning.sections.last().detail.contains("0 度"))

        assertTrue(ScheduleRepository.isElectricityWriteValid(session, 12L, "B"))
        val zero = stale.copy(syncedElectricityKwh = 0.0, electricityWriteRejected = false)
        val updated = EcardSyncSummary(zero, zero.appliedSections(complete))
        assertTrue(updated.message().contains("0 度"))
        assertEquals(GuidedResultTone.SUCCESS, GuidedPortalSyncReducer.buildEcardGuidedResult(updated).tone)
        val result = CampusLogic.mergeEcardSyncProfile(cached, "", 10.0, 0, now, "B", 0.0, complete)
        assertEquals(now, result.profile.electricityLastUpdated)
        assertTrue(result.profile.lastSyncIncompleteHint.isEmpty())
        val unbound = complete.copy(electricity = EcardFetchStatus.SKIPPED)
        assertEquals(unbound, stale.copy(electricityWriteRejected = false).appliedSections(unbound))
    }
}
