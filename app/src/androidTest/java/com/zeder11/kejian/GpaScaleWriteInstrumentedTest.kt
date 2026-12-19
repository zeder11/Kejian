package com.zeder11.kejian

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeder11.kejian.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GpaScaleWriteInstrumentedTest {
    @Test fun inclusionToggleKeepsNewScoresAndDoesNotResurrectDeletedGrades() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val dao = db.scheduleDao()
            val repo = ScheduleRepository(app, dao, app.settingsStore) {}
            val original = GradeEntity(id = "g", name = "合成课程", credit = 2.0, scoreText = "85", gradePoint = 3.5)
            val latest = original.copy(scoreText = "90", gradePoint = 4.0)
            repo.saveGrade(original)
            repo.saveGrade(latest)
            repo.setGradeIncludedInGpa(original.id, false)
            assertEquals(latest.copy(includedInGpa = false), dao.getGradesOnce().single())
            repo.deleteGrade(original.id)
            repo.setGradeIncludedInGpa(original.id, true)
            assertEquals(emptyList<GradeEntity>(), dao.getGradesOnce())
        } finally {
            db.close()
        }
    }

    @Test fun changingScaleOnlyTouchesThatFieldInLatestProfile() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val dao = db.scheduleDao()
            val semester = SemesterSettings("2026-09-07")
            val syncedAt = "2026-12-01T10:00"
            val latest = CampusProfile(
                cardBalance = 34.5, billsLastUpdated = syncedAt, electricityLastUpdated = syncedAt,
                lastSyncIncompleteHint = "余额未更新", dormRoomLabel = "合成宿舍"
            )
            val bills = listOf(CardRecordEntity("r", CardRecordType.EXPENSE, "合成消费", 4.5, null, syncedAt))
            val readings = listOf(ElectricityReadingEntity("e", latest.dormRoomLabel, 0.0, 0.0, syncedAt))
            dao.upsertAppConfig(BackupCodec.encodeAppConfig(semester, latest))
            dao.upsertCardRecords(bills)
            dao.upsertElectricityReadings(readings)
            var writes = 0
            val repo = ScheduleRepository(app, dao, app.settingsStore) { writes++ }
            repeat(2) { repo.saveGpaScale(GpaScale.LINEAR_5_0) }
            assertEquals(1, writes)
            assertEquals(latest.copy(gpaScale = GpaScale.LINEAR_5_0), repo.currentCampusProfile())
            assertEquals(semester, repo.currentSettings())
            assertEquals(bills, dao.getCardRecordsOnce())
            assertEquals(readings, dao.getElectricityReadingsOnce())
        } finally {
            db.close()
        }
    }
}
