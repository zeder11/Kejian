package com.zeder11.kejian

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeder11.kejian.data.*
import com.zeder11.kejian.data.ScheduleRepository.SecondClassSyncRejectReason.*
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitPortalParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SecondClassOwnershipInstrumentedTest {
    @Test fun unownedRowsAreKeptUntilConfirmedAndStaleRepliesCannotRebind() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val dao = db.scheduleDao()
            var writes = 0
            val repository = ScheduleRepository(app, dao, app.settingsStore) { writes++ }
            val anonymous = SitPortalParser.parseSecondClassRecordsJson(
                """{"items":[{"schoolRecordId":"anon","活动名称":"身份未知","认定学分":"0.10"}]}"""
            ).getOrThrow()
            assertEquals(UNIDENTIFIED_ACCOUNT, repository.mergeSecondClassRecordsSync(anonymous, 0L).rejected)
            assertTrue(dao.getSecondClassRecordsOnce().isEmpty())
            assertNull(dao.getSecondClassConfigOnce())

            val old = anonymous.records.single()
            val local = SecondClassRecordEntity(id = "local", title = "手填", category = SecondClassCategory.MORAL,
                creditsScaled = 20, linkedRecordId = old.id, note = "保留个人记录")
            val schoolActivity = CampusActivityEntity(id = "old", title = "旧活动", source = "xg")
            val manualActivity = CampusActivityEntity(id = "personal", title = "个人活动")
            dao.upsertSecondClassRecords(listOf(old, local))
            dao.upsertCampusActivities(listOf(schoolActivity, manualActivity))
            val partial = """{"studentId":"2500000001",
                "summary":{"studentId":"2500000001","fields":{"学分":"1.20"}},
                "records":{"status":"PARTIAL","items":[{"schoolRecordId":"new","活动名称":"新记录","认定学分":"0.15"}]},
                "activities":{"timedOut":true}}"""
            val incomplete = SitPortalParser.parseSecondClassAllJson(partial).getOrThrow()
            val blocked = repository.applySecondClassAllSync(incomplete, 0L) { fail("部分同步不得触发覆盖确认") }
            assertEquals(UNBOUND_LOCAL_DATA, blocked.rejected)
            val raw = partial.replace("PARTIAL", "COMPLETE").replace("\"timedOut\":true", "\"items\":[]")
            val batch = SitPortalParser.parseSecondClassAllJson(raw, "2026-12-01T08:00").getOrThrow()
            suspend fun request(): ScheduleRepository.UnboundSecondClassConfirmation {
                var pending: ScheduleRepository.UnboundSecondClassConfirmation? = null
                val awaitingConfirmation = repository.applySecondClassAllSync(batch, 0L) { pending = it }
                assertEquals(UNBOUND_LOCAL_DATA, awaitingConfirmation.rejected)
                assertEquals(setOf(old, local), dao.getSecondClassRecordsOnce().toSet())
                assertEquals(setOf(schoolActivity, manualActivity), dao.getCampusActivitiesOnce().toSet())
                assertNull(dao.getSecondClassConfigOnce())
                assertEquals(0, writes)
                return checkNotNull(pending)
            }
            val cancelled = request().also { it.cancel() }
            assertEquals(STALE_EPOCH, repository.applySecondClassAllSync(batch, 0L, cancelled).rejected)
            val confirmation = request()
            val accepted = repository.applySecondClassAllSync(batch, 0L, confirmation)
            assertNull(accepted.rejected)
            assertEquals(SecondClassSyncStatus.COMPLETE, accepted.recordsOutcome?.status)
            assertEquals(SecondClassSyncStatus.EMPTY, accepted.activitiesOutcome?.status)
            assertEquals(1, writes)
            val rows = dao.getSecondClassRecordsOnce()
            assertEquals(2, rows.size)
            assertEquals(local.copy(linkedRecordId = null), rows.single { it.id == "local" })
            assertEquals("new", rows.single { it.source == "xg" }.schoolRecordId)
            assertEquals(listOf(manualActivity), dao.getCampusActivitiesOnce())
            val config = repository.secondClassConfig.first()
            assertEquals("2026-12-01T08:00", config.summary?.syncedAt)
            assertEquals("2500000001", config.summary?.ownerStudentId)
            assertEquals(1L, config.syncEpoch)
            val different = SitPortalParser.parseSecondClassAllJson(raw.replace("2500000001", "2500000002")).getOrThrow()
            assertEquals(STALE_EPOCH, repository.applySecondClassAllSync(different, 0L).rejected)
            val blankPage = SitPortalParser.parseSecondClassAllJson(
                """{"studentId":"2500000002","summary":{"timedOut":true},"records":{"status":"PARTIAL","items":[]},"activities":{"timedOut":true}}"""
            ).getOrThrow()
            val refused = repository.applySecondClassAllSync(blankPage, 1L)
            assertEquals(ScheduleRepository.SecondClassSyncRejectReason.INCOMPLETE_ACCOUNT_SWITCH, refused.rejected)
            assertEquals(config, repository.secondClassConfig.first())
            assertEquals(rows.toSet(), dao.getSecondClassRecordsOnce().toSet())
            assertEquals(listOf(manualActivity), dao.getCampusActivitiesOnce())
            assertEquals(1, writes)
            val switched = repository.applySecondClassAllSync(different, 1L)
            assertTrue(switched.switchedAccount)
            assertEquals(STALE_EPOCH, repository.applySecondClassAllSync(batch, 1L).rejected)
            assertEquals("2500000002", repository.secondClassConfig.first().summary?.ownerStudentId)
            assertEquals(2L, repository.readSecondClassSyncEpoch())
            assertEquals(2, writes)
            assertTrue(dao.getSecondClassRecordsOnce().any { it.id == local.id })
        } finally {
            db.close()
        }
    }
}
