package com.zeder11.kejian

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zeder11.kejian.data.BackupCodec
import com.zeder11.kejian.data.CampusProfile
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.logic.DayOverrideChange
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.KeJianDatabase
import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.data.SessionEntity
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsEditsInstrumentedTest {
    @Test
    fun separateSettingEditsSurviveAndValidateAgainstLatestRows() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val repo = ScheduleRepository(app, db.scheduleDao(), app.settingsStore) {}
            val seeded = app.settingsStore.wasSeeded()
            val initial = SemesterSettings(firstWeekMonday = "2026-09-14")
            db.scheduleDao().upsertAppConfig(BackupCodec.encodeAppConfig(initial, CampusProfile()))
            val times = initial.periods.mapIndexed { i, time ->
                if (i == 0) time.copy(start = "07:47") else time
            }
            coroutineScope {
                launch { repo.updateSemesterSettings { it.copy(totalWeeks = 22) } }
                launch { repo.updateSemesterSettings { it.copy(periods = times) } }
            }
            val expected = initial.copy(totalWeeks = 22, periods = times)
            assertEquals(expected, repo.currentSettings())
            val course = CourseEntity(id = "settings-test", name = "合成实验")
            // Insert directly into this in-memory DB. saveCourse also marks the app DataStore as seeded.
            db.scheduleDao().saveCourse(course, listOf(SessionEntity(
                id = "settings-slot", courseId = course.id, weekday = 1,
                startPeriod = 1, endPeriod = 2, weeks = listOf(21)
            )))
            assertTrue(runCatching { repo.updateSemesterSettings { it.copy(totalWeeks = 20) } }.isFailure)
            assertTrue(runCatching { repo.updateSemesterSettings { it.copy(periods = times.take(1)) } }.isFailure)
            assertEquals(expected, repo.currentSettings())
            assertEquals(seeded, app.settingsStore.wasSeeded())
        } finally {
            db.close()
        }
    }

    @Test
    fun singleClassChangesMergeUnderTheSameLockAndOnlyClearTheRequestedField() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val dao = db.scheduleDao()
            val repo = ScheduleRepository(app, dao, app.settingsStore) {}
            val day = "2026-09-14"
            val id = "single-change"
            val course = CourseEntity(id = "course", name = "测试课程")
            dao.saveCourse(course, listOf(SessionEntity(
                id = id, courseId = course.id, weekday = 1, startPeriod = 1, endPeriod = 2, weeks = listOf(1)
            )))
            repo.updateSessionException(day, id) { it.copy(overrideLocation = "示例教室") }
            repo.updateSessionException(day, id) { it.copy(overrideLocation = "") }
            assertEquals(null, dao.getSessionException(day, id))
            coroutineScope {
                launch { repo.updateSessionException(day, id) { it.copy(overrideLocation = "临时教室") } }
                launch { repo.updateSessionException(day, id) { it.copy(cancelled = true) } }
            }
            val saved = requireNotNull(dao.getSessionException(day, id))
            assertTrue(saved.cancelled)
            assertEquals("临时教室", saved.overrideLocation)
            assertTrue(runCatching { repo.changeSessionLocation(day, id, "旧教室", "") }.isFailure)
            assertTrue(runCatching { repo.changeSessionLocation(day, id, "", "另一间教室") }.isFailure)
            assertEquals(saved, dao.getSessionException(day, id))
            repo.changeSessionLocation(day, id, "", "临时教室")
            repo.changeSessionLocation(day, id, "临时教室", " 临时教室乙 ")
            assertEquals(saved.copy(overrideLocation = "临时教室乙"), dao.getSessionException(day, id))
            repo.changeSessionLocation(day, id, "临时教室乙", "")
            assertEquals(saved.copy(overrideLocation = ""), dao.getSessionException(day, id))
            repo.updateSessionException(day, id) { it.copy(overrideLocation = "") }
            assertEquals(saved.copy(overrideLocation = ""), dao.getSessionException(day, id))
            assertEquals(null, dao.getSessionException("2026-09-21", id))
        } finally {
            db.close()
        }
    }

    @Test
    fun rapidReminderEditsKeepBothValues() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        val repo = ScheduleRepository(app, db.scheduleDao(), app.settingsStore) {}
        val old = repo.reminderSettings.first()
        try {
            val minutes = (old.minutesBefore + 5) % 60
            val examMinutes = (old.examMinutesBefore + 10) % 240
            coroutineScope {
                launch { repo.updateReminderSettings { it.copy(minutesBefore = minutes) } }
                launch { repo.updateReminderSettings { it.copy(examMinutesBefore = examMinutes) } }
            }
            assertEquals(old.copy(minutesBefore = minutes, examMinutesBefore = examMinutes), repo.reminderSettings.first())
        } finally {
            repo.saveReminderSettings(old)
            db.close()
        }
    }

    @Test fun movingAnOverrideCannotLoseTheOriginalOrOverwriteAChangedDestination() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val dao = db.scheduleDao()
            val repo = ScheduleRepository(app, dao, app.settingsStore) {}
            val settings = SemesterSettings("2026-09-14")
            dao.upsertAppConfig(BackupCodec.encodeAppConfig(settings, CampusProfile()))
            val original = DayOverrideEntity("2026-09-20", DayOverrideType.SKIP, note = "需保留")
            val incoming = original.copy(date = "2026-09-21")
            dao.upsertDayOverride(original)
            val move = DayOverrideChange(listOf(incoming), original, settings, dao.getDayOverridesOnce())
            // Force the final deletion to fail after the new row has been inserted.
            val sql = db.openHelper.writableDatabase
            sql.execSQL("CREATE TRIGGER abort_test_move BEFORE DELETE ON day_overrides BEGIN SELECT RAISE(ABORT, 'test'); END")
            assertTrue(runCatching { repo.commitDayOverrides(move) }.isFailure)
            assertEquals(listOf(original), dao.getDayOverridesOnce())
            sql.execSQL("DROP TRIGGER abort_test_move")
            val other = incoming.copy(note = "并发修改")
            dao.upsertDayOverride(other)
            assertTrue(runCatching { repo.commitDayOverrides(move) }.isFailure)
            assertEquals(listOf(original, other), dao.getDayOverridesOnce())
            val reviewed = DayOverrideChange(listOf(incoming), original, settings, dao.getDayOverridesOnce())
            repo.commitDayOverrides(reviewed)
            assertEquals(listOf(incoming), dao.getDayOverridesOnce())
        } finally {
            db.close()
        }
    }
}
