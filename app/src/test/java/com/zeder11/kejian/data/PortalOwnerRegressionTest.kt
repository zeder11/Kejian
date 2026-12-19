package com.zeder11.kejian.data

import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitPortalParser
import org.junit.Assert.*
import org.junit.Test

class PortalOwnerRegressionTest {
    private val a = "2500000001"
    private val b = "2500000002"
    private val roomA = """{"elcsysid":"1","areaid":"2","buildid":"3","roomid":"402"}"""
    private val roomB = """{"elcsysid":"1","areaid":"2","buildid":"3","roomid":"403"}"""
    private val old = EcardSessionCache(
        accessToken = "synthetic-a", studentId = a, sessionEpoch = 4L,
        boundRoomJson = roomA, boundRoomName = "3号楼402", roomStudentId = a, roomEpoch = 2L
    )

    @Test fun unreadableSectionCannotHideAnAccountConflict() {
        val raw = """{"studentId":"$a",
            "summary":{"studentId":"$a","fields":{"学分":"2.00"}},
            "records":{"studentId":"$b","items":[{"活动名称":"讲座","认定学分":"--"}]},
            "activities":{"items":[{"活动名称":"活动","活动编号":"b1"}]}}"""
        val mixed = SitPortalParser.parseSecondClassAllJson(raw)
        assertTrue(mixed.isFailure)
        assertTrue(mixed.exceptionOrNull()?.message.orEmpty().contains("学号"))
        val same = SitPortalParser.parseSecondClassAllJson(raw.replace(b, a)).getOrThrow()
        assertEquals(SecondClassSyncStatus.FAILED, same.records.status)
        assertEquals(200, same.summary.data?.effectiveCreditsScaled)
        assertEquals("b1", same.activities.data?.activities?.single()?.schoolEventId)
        assertNull(ScheduleRepository.planSecondClassWrite(
            SecondClassConfig(), emptyList(), emptyList(), same, 0L
        ).rejected)
    }

    @Test fun initialPortalBillWithoutAnOwnerIsNotSavedForTheNextLogin() {
        val parsed = SitPortalParser.parseEcardSyncJson("""{
            "account":{"retcode":500,"data":{"stuempno":"$a","balance":1100}},
            "billsCurrent":{"list":[{"billno":"a1","amount":"1.50","paytime":"20261201090000"}]},
            "sections":{"currentBills":"PARTIAL","previousBills":"FAILED","electricity":"SKIPPED"}
        }""").getOrThrow()
        assertEquals(1, parsed.records.size)
        assertNull(parsed.studentId)
        assertFalse(ScheduleRepository.canPersistEcardSync("", EcardSessionCache(), parsed.studentId.orEmpty(), parsed.authToken))
        assertFalse(ScheduleRepository.canPersistEcardSync("", EcardSessionCache(accessToken = "opaque"), "", "opaque"))
        assertTrue(ScheduleRepository.canPersistEcardSync("", EcardSessionCache(), b, "synthetic-b"))
        assertTrue(ScheduleRepository.canPersistEcardSync(a, old, "", old.accessToken))
        assertTrue(ScheduleRepository.canPersistEcardSync("", old, "", old.accessToken))
        assertFalse(ScheduleRepository.canPersistEcardSync(a, old, "", "synthetic-b"))
        assertTrue(ScheduleRepository.isWriteSessionValid(old, old.accessToken, 4L, parsed.studentId))
        assertFalse(ScheduleRepository.isWriteSessionValid(old, old.accessToken, 3L, parsed.studentId))
    }

    @Test fun switchingAccountsRejectsOldRoomsEvenIfTheyAreResentLater() {
        val guard = ScheduleRepository.PortalRoomGuard()
        val stale = """{"roomid":402,"buildid":"3","areaid":"2","elcsysid":"1","extra":"x"}"""
        assertFalse(guard.accepts(old, true, stale, b, "3号楼402", ""))
        val next = SettingsStore.computeUpdatedEcardSession(
            old, accessToken = "synthetic-b", studentId = b, resetAccount = true
        )
        assertTrue(next.boundRoomJson.isBlank())
        assertTrue(next.roomEpoch > old.roomEpoch)
        assertFalse(guard.accepts(next, false, roomA, b, "3号楼402", ""))
        assertFalse(guard.accepts(next, false, null, b, "3号楼402", ""))
        assertTrue(guard.accepts(next, false, null, b, "1-302", "奉贤1-302", fromPortal = false))
        assertTrue(guard.accepts(next, false, roomB, b, "3号楼403", ""))
        val bound = SettingsStore.computeUpdatedEcardSession(next, boundRoomJson = roomB, studentId = b)
        assertFalse(guard.accepts(bound, false, roomA, b, "3号楼402", "3号楼403"))
        assertTrue(guard.accepts(bound, false, roomB, b, "3号楼403", "3号楼403", fromPortal = false))
        assertTrue(guard.accepts(old, false, roomA, a, "3号楼402", ""))
        assertTrue(guard.accepts(old, false, roomB, a, "3号楼403", ""))
    }

    @Test fun aClearedBindingCanBeConfirmedWithoutTrustingAPassiveCachedRoom() {
        val next = SettingsStore.computeUpdatedEcardSession(
            old, accessToken = "synthetic-b", studentId = b, resetAccount = true
        )
        val guard = ScheduleRepository.PortalRoomGuard()
        assertFalse(guard.accepts(next, false, roomA, b, "3号楼402", ""))
        assertFalse(guard.accepts(next, false, roomA, b, "3号楼402", "3号楼403"))
        assertTrue(guard.accepts(next, false, roomA, b, "3号楼402", "3号楼402"))
        val raw = """{
            "account":{"retcode":"0","data":{"stuempno":"$b","balance":6100}},
            "boundRoomName":"3号楼403","boundRoomParams":$roomB,
            "elecRoom":{"retcode":"0","data":{"restElecDegree":"0.0"}},
            "dom":{"domRoomName":"3号楼403","domElecDegree":"0 度"}
        }"""
        val confirmed = SitPortalParser.parseEcardSyncJson(raw).getOrThrow()
        assertTrue(confirmed.visibleRoomMatches)
        assertTrue(guard.accepts(next, false, roomB, b, "3号楼403", "", confirmed.visibleRoomMatches))
        for (untrusted in listOf(
            raw.replace("0 度", "36 度"),
            raw.replace("domRoomName", "notVisible"),
            raw.replace("restElecDegree", "noReading"),
            raw.replace("stuempno", "notIdentified")
        )) {
            assertFalse(SitPortalParser.parseEcardSyncJson(untrusted).getOrThrow().visibleRoomMatches)
        }
        val first = ScheduleRepository.PortalRoomGuard()
        assertTrue(first.accepts(EcardSessionCache(), false, roomA, a, "3号楼402", ""))
        assertTrue(first.accepts(old, false, roomB, a, "3号楼403", ""))
        val rebound = SettingsStore.computeUpdatedEcardSession(next, boundRoomJson = roomB, studentId = b)
        assertTrue(first.accepts(rebound, false, roomB, b, "3号楼403", ""))
    }

    @Test fun unparseableSummaryOrActivityOwnerStillBlocksMixedBatches() {
        for (failed in listOf(
            """"summary":{"studentId":"$b","fields":{"学分":"--"}}""",
            """"activities":{"studentId":"$b","items":[{"活动名称":""}]}"""
        )) {
            val raw = """{"studentId":"$a","records":{"studentId":"$a","items":[]},$failed}"""
            assertTrue(SitPortalParser.parseSecondClassAllJson(raw).isFailure)
            val same = SitPortalParser.parseSecondClassAllJson(raw.replace(b, a)).getOrThrow()
            assertEquals(SecondClassSyncStatus.EMPTY, same.records.status)
        }
    }
}
