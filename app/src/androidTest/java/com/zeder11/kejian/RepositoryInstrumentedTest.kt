package com.zeder11.kejian

import android.Manifest
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zeder11.kejian.data.AppearanceSettings
import com.zeder11.kejian.data.ArchivedSemesterEntity
import com.zeder11.kejian.data.ArchivedSemesterPayload
import com.zeder11.kejian.data.BackupArchiveRestoreMode
import com.zeder11.kejian.data.BackupCodec
import com.zeder11.kejian.data.BackupData
import com.zeder11.kejian.data.BackgroundImageStorage
import com.zeder11.kejian.data.CampusProfile
import com.zeder11.kejian.data.CardRecordEntity
import com.zeder11.kejian.data.CardRecordType
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.CsvScheduleCodec
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ElectricityReadingEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.KeJianDatabase
import com.zeder11.kejian.data.ReminderSettings
import com.zeder11.kejian.data.SecondClassCategory
import com.zeder11.kejian.data.SecondClassRecordEntity
import com.zeder11.kejian.data.SecondClassRecordStatus
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.reminder.ReminderScheduler
import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.sit.ParsedPortalSchedule
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitPortalParser
import com.zeder11.kejian.ui.WeekScheduleImageExporter
import com.zeder11.kejian.ui.WeekShareSnapshot
import com.zeder11.kejian.widget.KeJianWidgetProvider
import com.zeder11.kejian.widget.WeekGridWidgetRenderer
import com.zeder11.kejian.widget.WidgetAppearanceHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

@RunWith(AndroidJUnit4::class)
class RepositoryInstrumentedTest {
    @Test
    fun portalOverwriteRequiresExplicitChoiceBeforeDeletingLocalRows() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val dao = db.scheduleDao()
            val repo = ScheduleRepository(app, dao, app.settingsStore) {}
            val oldCourse = CourseEntity(id = "old", name = "需要交作业的课")
            val oldSlot = SessionEntity(id = "old-slot", courseId = oldCourse.id, weekday = 1, startPeriod = 1, endPeriod = 2, weeks = listOf(1))
            val adjustment = SessionExceptionEntity("2026-09-14", oldSlot.id, overrideLocation = "临时教室")
            val todo = CourseTodoEntity(courseId = oldCourse.id, title = "完成作业", dueDate = "2026-09-30")
            dao.saveCourse(oldCourse, listOf(oldSlot))
            dao.upsertSessionException(adjustment)
            dao.upsertCourseTodo(todo)

            val incomingCourse = CourseEntity(id = "new", name = "另一门课", portalSectionId = "new-section")
            val incomingSlot = oldSlot.copy(id = "new-slot", courseId = incomingCourse.id, weekday = 2)
            val parsed = ParsedPortalSchedule(listOf(incomingCourse), listOf(incomingSlot))
            assertTrue(runCatching { repo.replacePortalSchedule(parsed, true, false, null) }.isFailure)
            repo.replacePortalSchedule(parsed, true, true, null)
            assertEquals(setOf(oldCourse.id, incomingCourse.id), dao.getCoursesOnce().map { it.id }.toSet())
            assertEquals(listOf(adjustment), dao.getSessionExceptionsOnce())
            assertEquals(listOf(todo), dao.getCourseTodosOnce())

            val merged = SitPortalParser.mergePortalScheduleForReplace(parsed, dao.getCoursesOnce(), dao.getSessionsOnce(), true)
            val impact = SitPortalParser.portalImportImpact(merged, dao.getSessionExceptionsOnce(), dao.getCourseTodosOnce(), emptyList())
            repo.replacePortalSchedule(parsed, true, false, impact)
            assertEquals(listOf(incomingCourse.id), dao.getCoursesOnce().map { it.id })
            assertTrue(dao.getSessionExceptionsOnce().isEmpty())
            assertTrue(dao.getCourseTodosOnce().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun exportAndImportBackup_roundTripsV2EntitiesAndPreservesDataOnCorruptFile() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val repo = app.repository
        repo.restoreSample()

        val sampleCourse = repo.courses.first().first()
        val sampleSession = repo.sessions.first().first { it.courseId == sampleCourse.id }
        val testOverride = DayOverrideEntity("2026-10-01", DayOverrideType.SKIP, note = "国庆")
        val testMakeup = DayOverrideEntity("2026-10-10", DayOverrideType.MAKEUP, targetWeek = 4, targetWeekday = 4, targetDate = "2026-10-01")
        val testException = SessionExceptionEntity("2026-09-14", sampleSession.id, cancelled = false, overrideLocation = "阶梯101")
        val testExam = ExamEntity("exam-1", "${sampleCourse.name}期末", sampleCourse.id, "2026-12-28", "09:00", "11:00", "A301", "带计算器", 1)

        repo.saveDayOverrides(listOf(testOverride, testMakeup))
        repo.saveSessionException(testException)
        repo.saveExam(testExam)

        val initialCourses = repo.courses.first()
        val initialSessions = repo.sessions.first()
        val initialOverrides = repo.dayOverrides.first()
        val initialExceptions = repo.sessionExceptions.first()
        val initialExams = repo.exams.first()
        val initialSettings = repo.settings.first()
        assertEquals(5, initialCourses.size)
        assertEquals(7, initialSessions.size)
        assertTrue(initialOverrides.containsAll(listOf(testOverride, testMakeup)))
        assertTrue(initialExceptions.contains(testException))
        assertTrue(initialExams.contains(testExam))

        val backupFile = File(app.cacheDir, "test_backup.json")
        val corruptFile = File(app.cacheDir, "corrupt_backup.json")
        try {
            repo.exportBackup(Uri.fromFile(backupFile))
            assertTrue(backupFile.exists() && backupFile.length() > 100)

            corruptFile.writeText("{ broken json !!!")
            val badResult = repo.importBackup(Uri.fromFile(corruptFile))
            assertTrue(badResult.isFailure)
            assertEquals(initialCourses, repo.courses.first())
            assertEquals(initialExams, repo.exams.first())

            repo.deleteDayOverride("2026-10-01")
            repo.deleteDayOverride("2026-10-10")
            repo.deleteSessionException("2026-09-14", sampleSession.id)
            repo.deleteExam("exam-1")
            repo.clearAll()
            assertEquals(0, repo.courses.first().size)
            assertTrue(repo.exams.first().none { it.id == "exam-1" })

            val goodResult = repo.importBackup(Uri.fromFile(backupFile))
            assertTrue(goodResult.isSuccess)
            assertEquals(initialCourses, repo.courses.first())
            assertEquals(initialSessions, repo.sessions.first())
            assertEquals(initialOverrides, repo.dayOverrides.first())
            assertEquals(initialExceptions, repo.sessionExceptions.first())
            assertEquals(initialExams, repo.exams.first())
            assertEquals(initialSettings, repo.settings.first())
        } finally {
            backupFile.delete()
            corruptFile.delete()
            repo.deleteDayOverride("2026-10-01")
            repo.deleteDayOverride("2026-10-10")
            repo.deleteSessionException("2026-09-14", sampleSession.id)
            repo.deleteExam("exam-1")
            repo.restoreSample()
        }
    }

    @Test
    fun saveCourseEdit_preservesLinkedExamCourseIdAndSessionExceptions() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val repo = app.repository
        val cId = "test-course-upsert"
        val sId = "test-session-upsert"
        val eId = "test-exam-upsert"
        try {
            val course = CourseEntity(cId, "编译原理", "王老师", "C101")
            val session = SessionEntity(sId, cId, weekday = 2, startPeriod = 1, endPeriod = 2, weekType = WeekType.ALL, weeks = (1..16).toList())
            repo.saveCourse(course, listOf(session))
            repo.saveSessionException(SessionExceptionEntity("2026-09-15", sId, overrideLocation = "D202"))
            repo.saveExam(ExamEntity(eId, "编译原理期末", courseId = cId, date = "2026-12-20", startTime = "09:00", endTime = "11:00"))

            // Edit course name & room while retaining sId
            repo.saveCourse(course.copy(location = "C102", note = "已调教室"), listOf(session.copy(startPeriod = 3, endPeriod = 4)))

            val preservedExam = repo.exams.first().first { it.id == eId }
            assertEquals(cId, preservedExam.courseId)
            val preservedException = repo.sessionExceptions.first().firstOrNull { it.sessionId == sId && it.date == "2026-09-15" }
            assertEquals("D202", preservedException?.overrideLocation)
        } finally {
            repo.deleteExam(eId)
            repo.deleteCourse(cId)
            repo.restoreSample()
        }
    }

    @Test
    fun roomMigration1To2_preservesExistingV1DataAndAllowsV2Writes() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val dbName = "migration_test_v1_v2.db"
        app.deleteDatabase(dbName)
        try {
            // Create genuine v1 SQLite schema matching schemas/1.json
            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(app)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL("CREATE TABLE IF NOT EXISTS `courses` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `teacher` TEXT NOT NULL, `location` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `sessions` (`id` TEXT NOT NULL, `courseId` TEXT NOT NULL, `weekday` INTEGER NOT NULL, `startPeriod` INTEGER NOT NULL, `endPeriod` INTEGER NOT NULL, `weekType` TEXT NOT NULL, `weeks` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_courseId` ON `sessions` (`courseId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_weekday` ON `sessions` (`weekday`)")
                            db.execSQL("INSERT INTO courses (id, name, teacher, location, colorIndex, note) VALUES ('v1-c', '信号与系统', '赵老师', 'E201', 2, '旧版数据')")
                            db.execSQL("INSERT INTO sessions (id, courseId, weekday, startPeriod, endPeriod, weekType, weeks) VALUES ('v1-s', 'v1-c', 1, 1, 2, 'ALL', '1,2,3')")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build()
            )
            helper.writableDatabase.close()

            val migratedDb = Room.databaseBuilder(app, KeJianDatabase::class.java, dbName)
                .addMigrations(
                    KeJianDatabase.MIGRATION_1_2,
                    KeJianDatabase.MIGRATION_2_3,
                    KeJianDatabase.MIGRATION_3_4,
                    KeJianDatabase.MIGRATION_4_5,
                    KeJianDatabase.MIGRATION_5_6,
                    KeJianDatabase.MIGRATION_6_7,
                    KeJianDatabase.MIGRATION_7_8,
                    KeJianDatabase.MIGRATION_8_9,
                    KeJianDatabase.MIGRATION_9_10
                )
                .build()
            try {
                val dao = migratedDb.scheduleDao()
                val courses = dao.getCoursesOnce()
                val sessions = dao.getSessionsOnce()
                assertEquals(1, courses.size)
                assertEquals("信号与系统", courses.first().name)
                assertEquals(1, sessions.size)
                assertEquals(listOf(1, 2, 3), sessions.first().weeks)

                dao.upsertDayOverride(DayOverrideEntity("2026-10-01", DayOverrideType.SKIP, note = "放假"))
                dao.upsertSessionException(SessionExceptionEntity("2026-09-07", "v1-s", overrideLocation = "E205"))
                dao.upsertExam(ExamEntity("v2-e", "信号期末", "v1-c", "2026-12-26", "09:00", "11:00"))
                dao.upsertGrade(GradeEntity("v3-g", "信号与系统", 4.0, "91", 91.0, 4.0, "2026-2027-1"))
                dao.upsertCardRecord(CardRecordEntity("v3-c", CardRecordType.EXPENSE, "二食堂", 12.5, 87.5, "2026-11-18T12:00"))
                dao.upsertElectricityReading(ElectricityReadingEntity("v3-el", "302", 42.0, 25.2, "2026-11-18T12:00"))
                assertEquals(1, dao.getDayOverridesOnce().size)
                assertEquals(1, dao.getSessionExceptionsOnce().size)
                assertEquals(1, dao.getExamsOnce().size)
                assertEquals(1, dao.getGradesOnce().size)
                assertEquals(1, dao.getCardRecordsOnce().size)
                assertEquals(1, dao.getElectricityReadingsOnce().size)

                val migratedCourse = courses.single()
                assertEquals("", migratedCourse.courseCode)
                assertEquals("", migratedCourse.teachingClass)
                val withMetadata = migratedCourse.copy(courseCode = "000105", teachingClass = "信号教学班")
                dao.upsertCourse(withMetadata)
                assertEquals(withMetadata, dao.getCoursesOnce().single())
                assertEquals(sessions, dao.getSessionsOnce())
            } finally {
                migratedDb.close()
            }
        } finally {
            app.deleteDatabase(dbName)
        }
    }

    @Test
    fun roomMigration2To3_preservesExistingV2DataAndAllowsV3Writes() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val dbName = "migration_test_v2_v3.db"
        app.deleteDatabase(dbName)
        try {
            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(app)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL("CREATE TABLE IF NOT EXISTS `courses` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `teacher` TEXT NOT NULL, `location` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `sessions` (`id` TEXT NOT NULL, `courseId` TEXT NOT NULL, `weekday` INTEGER NOT NULL, `startPeriod` INTEGER NOT NULL, `endPeriod` INTEGER NOT NULL, `weekType` TEXT NOT NULL, `weeks` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_courseId` ON `sessions` (`courseId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_weekday` ON `sessions` (`weekday`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `day_overrides` (`date` TEXT NOT NULL, `type` TEXT NOT NULL, `targetWeek` INTEGER NOT NULL, `targetWeekday` INTEGER NOT NULL, `targetDate` TEXT NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`date`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `session_exceptions` (`date` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `cancelled` INTEGER NOT NULL, `overrideLocation` TEXT NOT NULL, PRIMARY KEY(`date`, `sessionId`), FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_sessionId` ON `session_exceptions` (`sessionId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_date` ON `session_exceptions` (`date`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `exams` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `courseId` TEXT, `date` TEXT NOT NULL, `startTime` TEXT NOT NULL, `endTime` TEXT NOT NULL, `location` TEXT NOT NULL, `note` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_date` ON `exams` (`date`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_courseId` ON `exams` (`courseId`)")
                            db.execSQL("INSERT INTO courses (id, name, teacher, location, colorIndex, note) VALUES ('v2-c', '概率论', '陈老师', 'B102', 1, '')")
                            db.execSQL("INSERT INTO sessions (id, courseId, weekday, startPeriod, endPeriod, weekType, weeks) VALUES ('v2-s', 'v2-c', 2, 3, 4, 'ALL', '1,2,3,4')")
                            db.execSQL("INSERT INTO exams (id, title, courseId, date, startTime, endTime, location, note, colorIndex) VALUES ('v2-e', '概率论期末', 'v2-c', '2026-12-28', '09:00', '11:00', 'B102', '', 1)")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build()
            )
            helper.writableDatabase.close()

            val migratedDb = Room.databaseBuilder(app, KeJianDatabase::class.java, dbName)
                .addMigrations(
                    KeJianDatabase.MIGRATION_1_2,
                    KeJianDatabase.MIGRATION_2_3,
                    KeJianDatabase.MIGRATION_3_4,
                    KeJianDatabase.MIGRATION_4_5,
                    KeJianDatabase.MIGRATION_5_6,
                    KeJianDatabase.MIGRATION_6_7,
                    KeJianDatabase.MIGRATION_7_8,
                    KeJianDatabase.MIGRATION_8_9,
                    KeJianDatabase.MIGRATION_9_10
                )
                .build()
            try {
                val dao = migratedDb.scheduleDao()
                assertEquals(1, dao.getCoursesOnce().size)
                assertEquals("概率论期末", dao.getExamsOnce().first().title)

                dao.upsertGrade(GradeEntity("v3-g2", "概率论", 3.0, "87", 87.0, 3.0, "2026-2027-1"))
                dao.upsertCardRecord(CardRecordEntity("v3-c2", CardRecordType.TOPUP, "充卡", 50.0, 150.0, "2026-11-18T10:00"))
                dao.upsertElectricityReading(ElectricityReadingEntity("v3-el2", "205", 28.0, 16.8, "2026-11-18T10:00"))
                assertEquals(1, dao.getGradesOnce().size)
                assertEquals(1, dao.getCardRecordsOnce().size)
                assertEquals(1, dao.getElectricityReadingsOnce().size)
            } finally {
                migratedDb.close()
            }
        } finally {
            app.deleteDatabase(dbName)
        }
    }

    @Test
    fun clearAll_preventsEnsureSampleDataFromReseeding() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val repo = app.repository
        repo.restoreSample()
        assertEquals(5, repo.courses.first().size)

        repo.clearAll()
        assertEquals(0, repo.courses.first().size)

        // Simulates next cold launch calling ensureSampleData()
        repo.ensureSampleData()
        assertEquals(0, repo.courses.first().size)

        // Restore sample data cleanly at end
        repo.restoreSample()
        assertEquals(5, repo.courses.first().size)
    }

    @Test
    fun csvTemplateAndImportAndReminderSync_workOnDevice() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val repo = app.repository
        val csvFile = File(app.cacheDir, "test_template.csv")
        try {
            repo.exportCsvTemplate(Uri.fromFile(csvFile))
            val text = repo.readCsvText(Uri.fromFile(csvFile)).getOrThrow()
            val settings = repo.settings.first()
            val preview = CsvScheduleCodec.parseCsv(text, emptyList(), emptyList(), settings, replaceAll = true)
            assertEquals(0, preview.errorCount)
            assertEquals(2, preview.validCount)

            val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, emptyList(), emptyList())
            repo.replaceSchedule(courses, sessions)
            assertEquals(2, repo.courses.first().size)
            assertEquals(2, repo.sessions.first().size)

            // Verify reminder scheduler & widget update run cleanly without throwing
            ReminderScheduler.sync(app)
            KeJianWidgetProvider.updateAll(app)
        } finally {
            csvFile.delete()
            repo.restoreSample()
        }
    }

    @Test
    fun campusTopUpElectricityAlertQrAndV3Backup_workOnDevice() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val repo = app.repository
        val v3File = File(app.cacheDir, "v3_backup_test.json")
        val gradeId = "inst-grade-1"
        try {
            repo.cardRecords.first().forEach { repo.deleteCardRecord(it.id) }
            repo.electricityReadings.first().forEach { repo.deleteElectricityReading(it.id) }
            repo.restoreSample()
            repo.saveCampusProfile(
                CampusProfile(
                    studentId = "2210400001",
                    cardNumber = "900123",
                    cardBalance = 120.0,
                    dormRoomLabel = "奉贤1-302",
                    pricePerKwh = 0.60,
                    lowElectricityKwh = 20.0,
                    gpaScale = GpaScale.SIT_4_0
                )
            )

            val (newBalance, reading) = repo.recordPaidElectricity(30.0, "2026-11-18T10:00")
            assertEquals(90.0, newBalance, 0.001)
            assertEquals(50.0, reading.remainingKwh, 0.001)
            assertEquals(30.0, reading.remainingYuan, 0.001)
            assertEquals("奉贤1-302", reading.roomLabel)

            repo.saveGrade(GradeEntity(gradeId, "操作系统", 3.5, "91", 91.0, 4.0, "2026-2027-1", "必修"))
            repo.exportBackup(Uri.fromFile(v3File))
            assertTrue(v3File.exists() && v3File.length() > 150)

            repo.clearAll()
            repo.deleteGrade(gradeId)
            repo.saveCampusProfile(CampusProfile())
            assertEquals(0, repo.grades.first().size)

            assertTrue(repo.importBackup(Uri.fromFile(v3File)).isSuccess)
            assertEquals(1, repo.grades.first().size)
            assertEquals("900123", repo.campusProfile.first().cardNumber)
            assertEquals(90.0, repo.campusProfile.first().cardBalance, 0.001)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                    app.packageName,
                    Manifest.permission.POST_NOTIFICATIONS
                )
            }
            assertTrue(ReminderScheduler.postLowElectricityAlert(app, "奉贤1-302", 12.0, 7.2, 20.0))
            assertTrue(ReminderScheduler.postTestNotification(app, nextEvent = null, xiaomiFocusEnabled = true))

            // Verify eCard deduplicated sync (including dorm electricity reading) & online course check-in persistence
            val syncedBill = CardRecordEntity("ecard-sync-1", CardRecordType.EXPENSE, "一食堂", 11.5, null, "2026-11-18T11:30:00")
            val firstSync = repo.applyEcardSync(
                balanceYuan = 108.5,
                studentId = "2210400001",
                records = listOf(syncedBill),
                syncedAt = "2026-11-18T11:35",
                electricityRoomLabel = "1-302",
                electricityRemainingKwh = 42.5
            )
            assertEquals(1, firstSync.addedRecords)
            assertEquals(108.5, repo.campusProfile.first().cardBalance, 0.001)
            assertTrue(repo.electricityReadings.first().any { it.roomLabel == "1-302" && it.remainingKwh == 42.5 })
            val dupSync = repo.applyEcardSync(108.5, "2210400001", listOf(syncedBill), "2026-11-18T11:36")
            assertEquals(0, dupSync.addedRecords)

            val online = CourseEntity(
                id = "inst-online-1",
                name = "测试线上通识课",
                kind = CourseKind.ONLINE,
                platform = "超星学习通",
                startWeek = 1,
                endWeek = 16,
                totalTasks = 10
            )
            repo.saveCourse(online, emptyList())
            assertTrue(repo.toggleOnlineCourseCheckIn("inst-online-1", 10))
            val reloadedOnline = repo.courses.first().first { it.id == "inst-online-1" }
            assertEquals(10, reloadedOnline.lastCheckedWeek)
            assertEquals(1, reloadedOnline.completedTasks)

            // Verify low electricity balance reading + card transaction trigger repository linkage and widget refresh cleanly
            repo.saveElectricityReading(
                ElectricityReadingEntity("inst-low-el", "103402", 12.0, 7.2, "2026-11-18T11:00", note = "低电量验证")
            )
            val afterSpend = repo.recordCardTransaction(CardRecordType.EXPENSE, "二食堂午餐", 15.0, "2026-11-18T12:00")
            assertEquals(93.5, afterSpend, 0.001)
            KeJianWidgetProvider.updateAll(app)
        } finally {
            v3File.delete()
            repo.deleteCourse("inst-online-1")
            repo.deleteGrade(gradeId)
            repo.cardRecords.first().forEach { repo.deleteCardRecord(it.id) }
            repo.electricityReadings.first().forEach { repo.deleteElectricityReading(it.id) }
            repo.saveCampusProfile(CampusProfile())
            repo.restoreSample()
        }
    }

    @Test
    fun roomMigration3To4_preservesExistingV3DataAndAllowsOnlineCourses() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val dbName = "migration_test_v3_v4.db"
        app.deleteDatabase(dbName)
        try {
            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(app)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL("CREATE TABLE IF NOT EXISTS `courses` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `teacher` TEXT NOT NULL, `location` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `sessions` (`id` TEXT NOT NULL, `courseId` TEXT NOT NULL, `weekday` INTEGER NOT NULL, `startPeriod` INTEGER NOT NULL, `endPeriod` INTEGER NOT NULL, `weekType` TEXT NOT NULL, `weeks` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_courseId` ON `sessions` (`courseId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_weekday` ON `sessions` (`weekday`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `day_overrides` (`date` TEXT NOT NULL, `type` TEXT NOT NULL, `targetWeek` INTEGER NOT NULL, `targetWeekday` INTEGER NOT NULL, `targetDate` TEXT NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`date`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `session_exceptions` (`date` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `cancelled` INTEGER NOT NULL, `overrideLocation` TEXT NOT NULL, PRIMARY KEY(`date`, `sessionId`), FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_sessionId` ON `session_exceptions` (`sessionId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_date` ON `session_exceptions` (`date`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `exams` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `courseId` TEXT, `date` TEXT NOT NULL, `startTime` TEXT NOT NULL, `endTime` TEXT NOT NULL, `location` TEXT NOT NULL, `note` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_date` ON `exams` (`date`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_courseId` ON `exams` (`courseId`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `grades` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `credit` REAL NOT NULL, `scoreText` TEXT NOT NULL, `scoreNumeric` REAL, `gradePoint` REAL NOT NULL, `semester` TEXT NOT NULL, `courseNature` TEXT NOT NULL, `examType` TEXT NOT NULL, `includedInGpa` INTEGER NOT NULL, `source` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_semester` ON `grades` (`semester`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_name` ON `grades` (`name`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `card_records` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `balanceAfter` REAL, `occurredAt` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_records_occurredAt` ON `card_records` (`occurredAt`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `electricity_readings` (`id` TEXT NOT NULL, `roomLabel` TEXT NOT NULL, `remainingKwh` REAL NOT NULL, `remainingYuan` REAL NOT NULL, `recordedAt` TEXT NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_electricity_readings_recordedAt` ON `electricity_readings` (`recordedAt`)")
                            db.execSQL("INSERT INTO courses (id, name, teacher, location, colorIndex, note) VALUES ('v3-c', '物理化学', '李老师', 'B106', 2, '')")
                            db.execSQL("INSERT INTO card_records (id, type, title, amount, balanceAfter, occurredAt) VALUES ('v3-rec', 'EXPENSE', '一食堂', 12.0, 88.0, '2026-11-18T12:00')")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build()
            )
            helper.writableDatabase.close()

            val migratedDb = Room.databaseBuilder(app, KeJianDatabase::class.java, dbName)
                .addMigrations(
                    KeJianDatabase.MIGRATION_1_2,
                    KeJianDatabase.MIGRATION_2_3,
                    KeJianDatabase.MIGRATION_3_4,
                    KeJianDatabase.MIGRATION_4_5,
                    KeJianDatabase.MIGRATION_5_6,
                    KeJianDatabase.MIGRATION_6_7,
                    KeJianDatabase.MIGRATION_7_8,
                    KeJianDatabase.MIGRATION_8_9,
                    KeJianDatabase.MIGRATION_9_10
                )
                .build()
            try {
                val dao = migratedDb.scheduleDao()
                val courses = dao.getCoursesOnce()
                assertEquals(1, courses.size)
                assertEquals("物理化学", courses.first().name)
                assertEquals(CourseKind.SCHEDULED, courses.first().kind)
                assertEquals(1, dao.getCardRecordsOnce().size)

                dao.saveCourse(
                    CourseEntity(
                        id = "v4-online",
                        name = "现代礼仪",
                        kind = CourseKind.ONLINE,
                        platform = "超星学习通",
                        startWeek = 1,
                        endWeek = 16,
                        totalTasks = 8
                    ),
                    emptyList()
                )
                val all = dao.getCoursesOnce()
                assertEquals(2, all.size)
                assertEquals(CourseKind.ONLINE, all.first { it.id == "v4-online" }.kind)
            } finally {
                migratedDb.close()
            }
        } finally {
            app.deleteDatabase(dbName)
        }
    }

    @Test
    fun roomMigration4To5_preservesExistingDataAndSupportsCourseTodos() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val dbName = "migration_test_v4_v5.db"
        app.deleteDatabase(dbName)
        try {
            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(app)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL("CREATE TABLE IF NOT EXISTS `courses` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `teacher` TEXT NOT NULL, `location` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, `note` TEXT NOT NULL, `kind` TEXT NOT NULL, `platform` TEXT NOT NULL, `startWeek` INTEGER NOT NULL, `endWeek` INTEGER NOT NULL, `deadlineDate` TEXT NOT NULL, `completedTasks` INTEGER NOT NULL, `totalTasks` INTEGER NOT NULL, `lastCheckedWeek` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `sessions` (`id` TEXT NOT NULL, `courseId` TEXT NOT NULL, `weekday` INTEGER NOT NULL, `startPeriod` INTEGER NOT NULL, `endPeriod` INTEGER NOT NULL, `weekType` TEXT NOT NULL, `weeks` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_courseId` ON `sessions` (`courseId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_weekday` ON `sessions` (`weekday`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `day_overrides` (`date` TEXT NOT NULL, `type` TEXT NOT NULL, `targetWeek` INTEGER NOT NULL, `targetWeekday` INTEGER NOT NULL, `targetDate` TEXT NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`date`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `session_exceptions` (`date` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `cancelled` INTEGER NOT NULL, `overrideLocation` TEXT NOT NULL, PRIMARY KEY(`date`, `sessionId`), FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_sessionId` ON `session_exceptions` (`sessionId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_date` ON `session_exceptions` (`date`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `exams` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `courseId` TEXT, `date` TEXT NOT NULL, `startTime` TEXT NOT NULL, `endTime` TEXT NOT NULL, `location` TEXT NOT NULL, `note` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_date` ON `exams` (`date`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_courseId` ON `exams` (`courseId`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `grades` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `credit` REAL NOT NULL, `scoreText` TEXT NOT NULL, `scoreNumeric` REAL, `gradePoint` REAL NOT NULL, `semester` TEXT NOT NULL, `courseNature` TEXT NOT NULL, `examType` TEXT NOT NULL, `includedInGpa` INTEGER NOT NULL, `source` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_semester` ON `grades` (`semester`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_name` ON `grades` (`name`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `card_records` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `balanceAfter` REAL, `occurredAt` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_records_occurredAt` ON `card_records` (`occurredAt`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `electricity_readings` (`id` TEXT NOT NULL, `roomLabel` TEXT NOT NULL, `remainingKwh` REAL NOT NULL, `remainingYuan` REAL NOT NULL, `recordedAt` TEXT NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_electricity_readings_recordedAt` ON `electricity_readings` (`recordedAt`)")
                            db.execSQL("INSERT INTO `courses` VALUES ('v4-c1', '大学化学', '陈老师', '二教202', 2, '带实验服', 'SCHEDULED', '', 1, 16, '', 0, 0, 0)")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build()
            )
            helper.writableDatabase.close()

            val migratedDb = Room.databaseBuilder(app, KeJianDatabase::class.java, dbName)
                .addMigrations(
                    KeJianDatabase.MIGRATION_1_2,
                    KeJianDatabase.MIGRATION_2_3,
                    KeJianDatabase.MIGRATION_3_4,
                    KeJianDatabase.MIGRATION_4_5,
                    KeJianDatabase.MIGRATION_5_6,
                    KeJianDatabase.MIGRATION_6_7,
                    KeJianDatabase.MIGRATION_7_8,
                    KeJianDatabase.MIGRATION_8_9,
                    KeJianDatabase.MIGRATION_9_10
                )
                .build()
            try {
                val dao = migratedDb.scheduleDao()
                val courses = dao.getCoursesOnce()
                assertEquals(1, courses.size)
                assertEquals("大学化学", courses.first().name)

                val todo = CourseTodoEntity(
                    id = "v5-todo-1",
                    courseId = "v4-c1",
                    title = "预习滴定分析",
                    dueDate = "2026-11-21",
                    completed = false,
                    createdAt = "2026-11-19T09:00"
                )
                dao.upsertCourseTodo(todo)
                val todos = dao.getCourseTodosOnce()
                assertEquals(1, todos.size)
                assertEquals("预习滴定分析", todos.first().title)

                // Deleting the parent course cascades to course_todos
                dao.deleteCourse("v4-c1")
                assertTrue(dao.getCourseTodosOnce().isEmpty())
            } finally {
                migratedDb.close()
            }
        } finally {
            app.deleteDatabase(dbName)
        }
    }

    @Test
    fun appearanceGesturesCommitOnlyTheEditedField() = runBlocking {
        val repo = ApplicationProvider.getApplicationContext<KeJianApplication>().repository
        val original = repo.currentAppearanceSettings()
        try {
            val changeCard: (com.zeder11.kejian.data.AppearanceSettings) -> com.zeder11.kejian.data.AppearanceSettings =
                { it.copy(cardAlpha = 0.71f) }
            repo.updateAppearanceSettings { it.copy(backgroundDimAlpha = 0.67f) }
            repo.updateAppearanceSettings(changeCard)
            assertEquals(original.copy(cardAlpha = 0.71f, backgroundDimAlpha = 0.67f), repo.currentAppearanceSettings())
        } finally {
            repo.saveAppearanceSettings(original)
        }
    }

    @Test
    fun backgroundImageStorage_importsAndReloadsRealImageUri() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val sourceFile = File(app.cacheDir, "test_bg_source.jpg")
        BackgroundImageStorage.clearBackgroundImages(app)
        try {
            val bmp = Bitmap.createBitmap(2000, 1200, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(0xFF2F6F68.toInt())
            sourceFile.outputStream().use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.JPEG, 90, out))
            }
            bmp.recycle()

            val result = BackgroundImageStorage.importBackgroundImage(app, Uri.fromFile(sourceFile))
            assertTrue("Expected import success but got: ${result.exceptionOrNull()}", result.isSuccess)
            val savedPath = result.getOrThrow()
            var rejectedPath = ""
            val rejected = BackgroundImageStorage.importBackgroundImage(app, Uri.fromFile(sourceFile)) { replacement ->
                rejectedPath = replacement
                error("合成设置提交失败")
            }
            assertTrue(rejected.isFailure)
            assertTrue(rejectedPath.isNotBlank())
            assertFalse(File(rejectedPath).exists())
            assertTrue(File(savedPath).exists())
            val reloaded = BackgroundImageStorage.loadBackgroundBitmap(savedPath)
            assertNotNull(reloaded)
            assertTrue(maxOf(reloaded!!.width, reloaded.height) <= 1600)
            reloaded.recycle()
        } finally {
            sourceFile.delete()
            BackgroundImageStorage.clearBackgroundImages(app)
        }
    }

    @Test
    fun reminderScheduler_preschedulesMultiDayAlarmsAndSupportsAlarmClockMode() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val repo = app.repository
        val originalSettings = repo.settings.first()
        val originalReminder = repo.reminderSettings.first()
        val testCourseId = "inst-rem-course"
        val testExamId = "inst-rem-exam"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                app.packageName,
                Manifest.permission.POST_NOTIFICATIONS
            )
        }

        try {
            val now = LocalDateTime.now().plusMinutes(10)
            val monday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val tomorrow = now.toLocalDate().plusDays(1)
            val dayAfter = now.toLocalDate().plusDays(2)
            val examDate = now.toLocalDate().plusDays(3)

            repo.saveSettings(SemesterSettings(firstWeekMonday = monday.toString(), totalWeeks = 20))
            val course = CourseEntity(testCourseId, "物理化学实验", "李老师", "奉贤2教301")
            val s1 = SessionEntity("inst-rem-s1", testCourseId, tomorrow.dayOfWeek.value, 1, 2, WeekType.ALL, (1..16).toList())
            val s2 = SessionEntity("inst-rem-s2", testCourseId, dayAfter.dayOfWeek.value, 3, 4, WeekType.ALL, (1..16).toList())
            repo.saveCourse(course, listOf(s1, s2))
            repo.saveExam(
                ExamEntity(
                    id = testExamId,
                    title = "物化实验测验",
                    courseId = testCourseId,
                    date = examDate.toString(),
                    startTime = "09:00",
                    endTime = "11:00",
                    location = "A202"
                )
            )

            val modeSettings = ReminderSettings(
                enabled = true,
                minutesBefore = 15,
                examReminderEnabled = true,
                examDayBeforeEnabled = true,
                examMinutesBefore = 60,
                ongoingClassNotification = true,
                alarmClockMode = true
            )
            repo.saveReminderSettings(modeSettings)
            assertTrue(repo.reminderSettings.first().alarmClockMode)
            assertTrue(ReminderScheduler.canScheduleExactAlarms(app))

            val result = ReminderScheduler.sync(app, now)
            assertNotNull(result.nextClass)
            assertNotNull(result.nextExam)
            assertTrue("Expected >= 2 pre-scheduled classes, got ${result.scheduledClassCount}", result.scheduledClassCount >= 2)
            assertTrue("Expected >= 1 pre-scheduled exam, got ${result.scheduledExamCount}", result.scheduledExamCount >= 1)
        } finally {
            ReminderScheduler.cancel(app)
            repo.deleteExam(testExamId)
            repo.deleteCourse(testCourseId)
            repo.saveReminderSettings(originalReminder)
            repo.saveSettings(originalSettings)
            ReminderScheduler.cancel(app)
        }
    }

    @Test
    fun roomMigration6To8_portalArchivePreservesRecords_andBackupArchiveModesRollBackAtomically() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val dbName = "migration_test_v6_v8.db"
        app.deleteDatabase(dbName)
        try {
            val helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(app)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL("CREATE TABLE IF NOT EXISTS `courses` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `teacher` TEXT NOT NULL, `location` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, `note` TEXT NOT NULL, `kind` TEXT NOT NULL, `platform` TEXT NOT NULL, `startWeek` INTEGER NOT NULL, `endWeek` INTEGER NOT NULL, `deadlineDate` TEXT NOT NULL, `completedTasks` INTEGER NOT NULL, `totalTasks` INTEGER NOT NULL, `lastCheckedWeek` INTEGER NOT NULL, `portalSectionId` TEXT, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `sessions` (`id` TEXT NOT NULL, `courseId` TEXT NOT NULL, `weekday` INTEGER NOT NULL, `startPeriod` INTEGER NOT NULL, `endPeriod` INTEGER NOT NULL, `weekType` TEXT NOT NULL, `weeks` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_courseId` ON `sessions` (`courseId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_weekday` ON `sessions` (`weekday`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `day_overrides` (`date` TEXT NOT NULL, `type` TEXT NOT NULL, `targetWeek` INTEGER NOT NULL, `targetWeekday` INTEGER NOT NULL, `targetDate` TEXT NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`date`))")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `session_exceptions` (`date` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `cancelled` INTEGER NOT NULL, `overrideLocation` TEXT NOT NULL, PRIMARY KEY(`date`, `sessionId`), FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_sessionId` ON `session_exceptions` (`sessionId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_date` ON `session_exceptions` (`date`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `exams` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `courseId` TEXT, `date` TEXT NOT NULL, `startTime` TEXT NOT NULL, `endTime` TEXT NOT NULL, `location` TEXT NOT NULL, `note` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_date` ON `exams` (`date`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_courseId` ON `exams` (`courseId`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `grades` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `credit` REAL NOT NULL, `scoreText` TEXT NOT NULL, `scoreNumeric` REAL, `gradePoint` REAL NOT NULL, `semester` TEXT NOT NULL, `courseNature` TEXT NOT NULL, `examType` TEXT NOT NULL, `includedInGpa` INTEGER NOT NULL, `source` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_semester` ON `grades` (`semester`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_name` ON `grades` (`name`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `card_records` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `balanceAfter` REAL, `occurredAt` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_records_occurredAt` ON `card_records` (`occurredAt`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `electricity_readings` (`id` TEXT NOT NULL, `roomLabel` TEXT NOT NULL, `remainingKwh` REAL NOT NULL, `remainingYuan` REAL NOT NULL, `recordedAt` TEXT NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`id`))")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_electricity_readings_recordedAt` ON `electricity_readings` (`recordedAt`)")
                            db.execSQL("CREATE TABLE IF NOT EXISTS `course_todos` (`id` TEXT NOT NULL, `courseId` TEXT NOT NULL, `title` TEXT NOT NULL, `dueDate` TEXT NOT NULL, `completed` INTEGER NOT NULL, `createdAt` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_todos_courseId` ON `course_todos` (`courseId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_todos_dueDate` ON `course_todos` (`dueDate`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_todos_completed` ON `course_todos` (`completed`)")
                            db.execSQL("INSERT INTO `courses` VALUES ('v6-c1', '旧课', '王老师', 'A101', 0, '', 'SCHEDULED', '', 1, 16, '', 0, 0, 0, 'sec-1')")
                            db.execSQL("INSERT INTO `sessions` VALUES ('v6-s1', 'v6-c1', 1, 1, 2, 'ALL', '1,2')")
                            db.execSQL("INSERT INTO `course_todos` VALUES ('v6-todo-1', 'v6-c1', '预习报告', '2026-11-30', 0, '2026-11-20T10:00')")
                            db.execSQL("INSERT INTO `exams` VALUES ('v6-ex-1', '旧课期末', 'v6-c1', '2027-01-10', '09:00', '11:00', 'B101', '', 0)")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build()
            )
            helper.writableDatabase.close()

            val db = Room.databaseBuilder(app, KeJianDatabase::class.java, dbName)
                .addMigrations(
                    KeJianDatabase.MIGRATION_1_2,
                    KeJianDatabase.MIGRATION_2_3,
                    KeJianDatabase.MIGRATION_3_4,
                    KeJianDatabase.MIGRATION_4_5,
                    KeJianDatabase.MIGRATION_5_6,
                    KeJianDatabase.MIGRATION_6_7,
                    KeJianDatabase.MIGRATION_7_8,
                    KeJianDatabase.MIGRATION_8_9,
                    KeJianDatabase.MIGRATION_9_10
                )
                .build()
            try {
                val dao = db.scheduleDao()
                val repo = ScheduleRepository(app, dao, app.settingsStore) {}
                assertEquals(1, dao.getCoursesOnce().size)
                assertEquals(1, dao.getCourseTodosOnce().size)

                // Portal replace WITH archiveCurrentName + preserveLocalRecords must BOTH archive AND preserve active records.
                val incoming = ParsedPortalSchedule(
                    courses = listOf(CourseEntity(id = "in-c2", name = "新课", portalSectionId = "sec-2")),
                    sessions = listOf(SessionEntity(id = "in-s2", courseId = "in-c2", weekday = 2, startPeriod = 3, endPeriod = 4, weeks = listOf(1)))
                )
                repo.replacePortalSchedule(
                    parsed = incoming,
                    includeOnline = true,
                    preserveLocalRecords = true,
                    confirmedImpact = null,
                    archiveCurrentName = "同学期留底"
                )
                assertEquals(1, dao.getArchivedSemestersOnce().size)
                assertTrue(dao.getCoursesOnce().any { it.id == "v6-c1" })
                assertEquals(1, dao.getCourseTodosOnce().size)
                assertEquals(1, dao.getExamsOnce().size)

                // Simulate interrupted Room transaction: neither archive nor new settings should partially commit.
                val beforeSettings = repo.currentSettings()
                val failSwitch = runCatching {
                    db.runInTransaction {
                        db.openHelper.writableDatabase.execSQL(
                            "INSERT INTO archived_semesters (id, name, firstWeekMonday, totalWeeks, courseCount, archivedAt, snapshotJson) VALUES ('abort-id', '中断测试', '2027-02-22', 20, 0, '2026-11-23T00:00:00Z', '{}')"
                        )
                        throw IllegalStateException("simulated crash mid-transaction")
                    }
                }
                assertTrue(failSwitch.isFailure)
                assertTrue(dao.getArchivedSemestersOnce().none { it.id == "abort-id" })
                assertEquals(beforeSettings, repo.currentSettings())

                // Restoring a v5 backup (without archives) must preserve local archives under default KEEP_LOCAL mode.
                val v5Backup = BackupData(
                    schemaVersion = 5,
                    exportedAt = "2026-11-20T00:00:00Z",
                    settings = SemesterSettings("2026-09-14", 20),
                    courses = listOf(CourseEntity(id = "b-c1", name = "恢复课")),
                    sessions = listOf(SessionEntity(id = "b-s1", courseId = "b-c1", weekday = 3, startPeriod = 1, endPeriod = 2, weeks = listOf(1))),
                    campusProfile = CampusProfile(studentId = "2510724109", cardBalance = 88.8),
                    archivedSemesters = emptyList()
                )
                assertTrue(repo.restoreBackup(v5Backup).isSuccess)
                assertEquals(1, dao.getArchivedSemestersOnce().size)
                assertEquals("同学期留底", dao.getArchivedSemestersOnce().first().name)
                assertEquals(88.8, repo.currentCampusProfile().cardBalance, 0.001)

                // Restoring a v6 backup with MERGE_BY_ID keeps local archive + imports backup archive.
                val extraArchive = ArchivedSemesterEntity(
                    id = "arch-from-backup",
                    name = "备份里的学期",
                    firstWeekMonday = "2026-02-23",
                    totalWeeks = 18,
                    courseCount = 0,
                    archivedAt = "2026-07-01T00:00:00Z",
                    snapshotJson = BackupCodec.encodeArchivePayload(
                        ArchivedSemesterPayload(settings = SemesterSettings("2026-02-23", 18), courses = emptyList(), sessions = emptyList())
                    )
                )
                assertTrue(
                    repo.restoreBackup(
                        v5Backup.copy(schemaVersion = 6, archivedSemesters = listOf(extraArchive)),
                        BackupArchiveRestoreMode.MERGE_BY_ID
                    ).isSuccess
                )
                assertEquals(2, dao.getArchivedSemestersOnce().size)
            } finally {
                db.close()
            }
        } finally {
            app.deleteDatabase(dbName)
        }
    }

    @Test
    fun ensureSampleData_disablesAutoSeedWhenFlagFalseAndWeekPngShareCacheWorks() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val dao = db.scheduleDao()
            val repo = ScheduleRepository(app, dao, app.settingsStore) {}
            repo.ensureSampleData(allowSampleSeed = false)
            assertEquals(0, dao.courseCount())
            assertNotNull(dao.getAppConfigOnce())
        } finally {
            db.close()
        }

        val monday = LocalDate.of(2026, 9, 14)
        val cClean = CourseEntity(id = "png-clean", name = "高等数学", location = "一教101", colorIndex = 0)
        val sClean = SessionEntity(id = "png-s-clean", courseId = cClean.id, weekday = 1, startPeriod = 1, endPeriod = 2, weeks = listOf(1))
        val cleanSnapshot = WeekShareSnapshot(
            title = "第 1 周课表",
            week = 1,
            totalWeeks = 20,
            monday = monday,
            settings = SemesterSettings(firstWeekMonday = monday.toString(), totalWeeks = 20),
            courses = listOf(cClean),
            sessions = listOf(sClean),
            dayOverrides = emptyList(),
            sessionExceptions = emptyList(),
            exams = emptyList()
        )

        val cLong = CourseEntity(
            id = "png-c1",
            name = "化工单元操作与工程综合实践设计课程超长标题完整展示验证",
            teacher = "王教授",
            location = "奉贤校区二教G406教室",
            colorIndex = 0
        )
        val cOverlapA = CourseEntity(id = "png-c2", name = "高等数学（上）", teacher = "李老师", location = "一教101", colorIndex = 1)
        val cOverlapB = CourseEntity(id = "png-c3", name = "线性代数", teacher = "张老师", location = "一教203", colorIndex = 2)
        val cSinglePeriod = CourseEntity(id = "png-c4", name = "形势与政策", teacher = "赵老师", location = "图文B102", colorIndex = 3)
        val cOnline = CourseEntity(id = "png-online", name = "大学生心理健康", kind = CourseKind.ONLINE, platform = "智慧树", startWeek = 1, endWeek = 8)
        val sLong = SessionEntity(id = "png-s1", courseId = cLong.id, weekday = 1, startPeriod = 1, endPeriod = 4, weeks = listOf(1))
        val sOvA = SessionEntity(id = "png-s2", courseId = cOverlapA.id, weekday = 2, startPeriod = 5, endPeriod = 6, weeks = listOf(1))
        val sOvB = SessionEntity(id = "png-s3", courseId = cOverlapB.id, weekday = 2, startPeriod = 5, endPeriod = 6, weeks = listOf(1))
        val sSingle = SessionEntity(id = "png-s4", courseId = cSinglePeriod.id, weekday = 4, startPeriod = 7, endPeriod = 7, weeks = listOf(1))
        val sSat = SessionEntity(id = "png-s5", courseId = cOverlapA.id, weekday = 6, startPeriod = 1, endPeriod = 2, weeks = listOf(1))

        val snapshot = WeekShareSnapshot(
            title = "第 1 周课表",
            week = 1,
            totalWeeks = 20,
            monday = monday,
            settings = SemesterSettings(firstWeekMonday = monday.toString(), totalWeeks = 20),
            courses = listOf(cLong, cOverlapA, cOverlapB, cSinglePeriod, cOnline),
            sessions = listOf(sLong, sOvA, sOvB, sSingle, sSat),
            dayOverrides = listOf(
                DayOverrideEntity(date = monday.plusDays(2).toString(), type = DayOverrideType.SKIP, note = "测试放假"),
                DayOverrideEntity(date = monday.plusDays(6).toString(), type = DayOverrideType.MAKEUP, targetWeek = 1, targetWeekday = 1)
            ),
            sessionExceptions = listOf(
                SessionExceptionEntity(date = monday.toString(), sessionId = sLong.id, overrideLocation = "三教D105")
            ),
            exams = listOf(
                ExamEntity(id = "png-ex", title = "高等数学随堂测", date = monday.plusDays(3).toString(), startTime = "14:00", endTime = "15:30", location = "B101")
            )
        )

        val bmpClean = WeekScheduleImageExporter.renderWeekBitmap(cleanSnapshot, includeWeekend = false)
        val bmp5 = WeekScheduleImageExporter.renderWeekBitmap(snapshot, includeWeekend = false)
        val bmp7 = WeekScheduleImageExporter.renderWeekBitmap(snapshot, includeWeekend = true)
        var shareFile1: File? = null
        var shareFile2: File? = null
        try {
            assertTrue(bmp5.width >= 1200 && bmp5.height >= 1600)
            assertTrue(bmp5.height > bmpClean.height) // Supplemental truncated/omitted course details expand the footer height
            assertTrue(bmp7.width > bmp5.width)
            val cornerPixel = bmp7.getPixel(4, 4)
            val centerPixel = bmp7.getPixel(bmp7.width / 2, bmp7.height / 2)
            assertTrue(cornerPixel != 0 && centerPixel != 0)

            shareFile1 = WeekScheduleImageExporter.writeShareCachePng(app, snapshot, bmp7)
            shareFile2 = WeekScheduleImageExporter.writeShareCachePng(app, cleanSnapshot, bmp5)
            assertTrue(shareFile1.exists() && shareFile1.length() > 10_000L)
            assertTrue(shareFile2.exists() && shareFile1.canonicalPath != shareFile2.canonicalPath)
            val header = shareFile1.inputStream().use { ByteArray(4).also { buf -> it.read(buf) } }
            assertEquals(listOf(0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte()), header.toList())

            val uri1 = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", shareFile1)
            assertEquals("${app.packageName}.fileprovider", uri1.authority)
            app.contentResolver.openInputStream(uri1).use { stream ->
                assertNotNull(stream)
                assertTrue(stream!!.read() == 0x89)
            }
        } finally {
            shareFile1?.delete()
            shareFile2?.delete()
            if (!bmpClean.isRecycled) bmpClean.recycle()
            if (!bmp5.isRecycled) bmp5.recycle()
            if (!bmp7.isRecycled) bmp7.recycle()
        }
    }

    @Test
    fun widgetExpansion_rendersWeekGridUnderIpcBudgetAndPersistsAppearanceSettings() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val originalAppearance = app.repository.currentAppearanceSettings()
        try {
            val updated = originalAppearance.copy(
                showWeekTeacher = true,
                showNonCurrentWeekCourses = true,
                widgetBackgroundAlpha = 0.72f
            )
            app.repository.saveAppearanceSettings(updated)
            val saved = app.repository.currentAppearanceSettings()
            assertEquals(true, saved.showWeekTeacher)
            assertEquals(true, saved.showNonCurrentWeekCourses)
            assertEquals(0.72f, saved.widgetBackgroundAlpha, 0.001f)

            val theme = WidgetAppearanceHelper.resolveTheme(app, saved)
            val monday = LocalDate.of(2026, 9, 14)
            val course = CourseEntity(id = "wg-c1", name = "高等数学", teacher = "张老师", location = "一教101")
            val nonCurrCourse = CourseEntity(id = "wg-c2", name = "双周化学", location = "B202")
            val s1 = SessionEntity(id = "wg-s1", courseId = course.id, weekday = 1, startPeriod = 1, endPeriod = 2, weeks = listOf(1))
            val s2 = SessionEntity(id = "wg-s2", courseId = nonCurrCourse.id, weekday = 2, startPeriod = 3, endPeriod = 4, weeks = listOf(2))

            val bmp = WeekGridWidgetRenderer.renderWeekGridBitmap(
                widthDp = 310,
                heightDp = 300,
                today = monday,
                weekMonday = monday,
                courses = listOf(course, nonCurrCourse),
                sessions = listOf(s1, s2),
                settings = SemesterSettings(firstWeekMonday = monday.toString(), totalWeeks = 20),
                dayOverrides = emptyList(),
                sessionExceptions = emptyList(),
                exams = emptyList(),
                appearance = saved,
                theme = theme
            )
            try {
                assertTrue(bmp.byteCount <= 780_000)
                assertTrue(bmp.width >= 300 && bmp.height >= 260)
                // Also verify all 3 RemoteViews widget layouts can be instantiated and themed cleanly.
                for (layoutRes in listOf(R.layout.widget_schedule, R.layout.widget_today_list, R.layout.widget_week_grid)) {
                    val rv = RemoteViews(app.packageName, layoutRes)
                    WidgetAppearanceHelper.applyContainerTheme(rv, theme)
                    assertNotNull(rv)
                }
                KeJianWidgetProvider.updateAll(app)
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        } finally {
            app.repository.saveAppearanceSettings(originalAppearance)
        }
    }

    @Test
    fun ecardSession_tracksStudentOwnershipDropsUnknownDormAndRejectsStaleConcurrentSync() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val originalSession = app.repository.readEcardSession()
        val originalProfile = app.repository.currentCampusProfile()
        try {
            app.repository.clearEcardPaySession()
            app.repository.saveCampusProfile(CampusProfile(studentId = "2510724109", cardBalance = 50.0))
            app.repository.saveEcardSession(
                accessToken = "tok-a",
                boundRoomJson = """{"elcsysid":"1"}""",
                boundRoomName = "3号楼402",
                preserveRoomBinding = false,
                studentId = "2510724109"
            )
            // Confirmed same-owner token renewal inherits room binding cleanly
            app.repository.saveEcardSession(
                accessToken = "tok-a-renewed",
                preserveRoomBinding = true,
                studentId = "2510724109"
            )
            var current = app.repository.readEcardSession()
            assertEquals("tok-a-renewed", current.accessToken)
            assertEquals("2510724109", current.studentId)
            assertEquals("""{"elcsysid":"1"}""", current.boundRoomJson)

            // Unknown-owner replacement MUST clear both studentId and old room binding even with preserveRoomBinding=true
            app.repository.saveEcardSession(
                accessToken = "tok-unknown",
                preserveRoomBinding = true,
                studentId = null
            )
            current = app.repository.readEcardSession()
            assertEquals("tok-unknown", current.accessToken)
            assertEquals("", current.studentId)
            assertEquals("", current.boundRoomJson)
            assertEquals("", current.boundRoomName)

            // Restore confirmed A session, then switch to B concurrently before A's applyEcardSync commits
            val commitA = app.repository.commitEcardLoginSession(studentId = "2510724109", accessToken = "tok-a-live")
            assertTrue(commitA.committed)
            val sessionA = app.repository.readEcardSession()

            val commitB = app.repository.commitEcardLoginSession(studentId = "2510999999", accessToken = "tok-b-live")
            assertTrue(commitB.committed)
            val sessionB = app.repository.readEcardSession()

            val staleMint = app.repository.commitEcardLoginSession(
                studentId = "2510724109",
                accessToken = "tok-a-stale-mint",
                expectedPreMintEpoch = sessionA.sessionEpoch
            )
            assertEquals(false, staleMint.committed)

            var rejectedOnSwitch = false
            try {
                app.repository.applyEcardSync(
                    balanceYuan = 999.0,
                    studentId = "2510724109",
                    records = listOf(CardRecordEntity("stale-a-1", CardRecordType.EXPENSE, "一食堂", 9.0, null, "2026-11-23T18:00:00")),
                    syncedAt = "2026-11-23T18:05",
                    expectedAccessToken = sessionA.accessToken,
                    expectedSessionEpoch = sessionA.sessionEpoch
                )
            } catch (_: ScheduleRepository.StaleEcardSessionException) {
                rejectedOnSwitch = true
            }
            assertTrue(rejectedOnSwitch)
            assertEquals("2510999999", app.repository.currentCampusProfile().studentId)
            assertEquals("tok-b-live", app.repository.readEcardSession().accessToken)

            // Mid-sync logout also rejects B's in-flight write cleanly
            app.repository.clearEcardPaySession()
            var rejectedOnLogout = false
            try {
                app.repository.applyEcardSync(
                    balanceYuan = 888.0,
                    studentId = "2510999999",
                    records = emptyList(),
                    syncedAt = "2026-11-23T18:06",
                    expectedAccessToken = sessionB.accessToken,
                    expectedSessionEpoch = sessionB.sessionEpoch
                )
            } catch (_: ScheduleRepository.StaleEcardSessionException) {
                rejectedOnLogout = true
            }
            assertTrue(rejectedOnLogout)
            assertEquals("", app.repository.readEcardSession().accessToken)
            assertEquals("", app.repository.readEcardSession().studentId)
        } finally {
            app.repository.clearEcardPaySession()
            app.repository.setEcardAutoSyncPaused(false)
            app.repository.saveCampusProfile(originalProfile)
            if (originalSession.accessToken.isNotBlank() || originalSession.boundRoomJson.isNotBlank()) {
                app.repository.saveEcardSession(
                    accessToken = originalSession.accessToken.ifBlank { null },
                    boundRoomJson = originalSession.boundRoomJson.ifBlank { null },
                    boundRoomName = originalSession.boundRoomName.ifBlank { null },
                    preserveRoomBinding = true,
                    studentId = originalSession.studentId.ifBlank { null }
                )
            }
        }
    }

    @Test
    fun ecardStabilityFixes_backupOwnership401DormRetentionDormEpochAndSecondDedupeWork() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val originalSession = app.repository.readEcardSession()
        val snapshot = BackupData(
            exportedAt = "2026-11-23T19:00:00Z",
            settings = app.repository.settings.first(),
            courses = app.repository.courses.first(),
            sessions = app.repository.sessions.first(),
            dayOverrides = app.repository.dayOverrides.first(),
            sessionExceptions = app.repository.sessionExceptions.first(),
            exams = app.repository.exams.first(),
            grades = app.repository.grades.first(),
            cardRecords = app.repository.cardRecords.first(),
            electricityReadings = app.repository.electricityReadings.first(),
            campusProfile = app.repository.currentCampusProfile(),
            courseTodos = app.repository.courseTodos.first(),
            archivedSemesters = app.repository.archivedSemesters.first()
        )
        val tmpDir = File(app.cacheDir, "backup_size_test").apply { mkdirs() }
        val oversizeFile = File(tmpDir, "oversize.json")
        try {
            app.repository.clearEcardPaySession()
            app.repository.setEcardAutoSyncPaused(false)
            app.repository.saveCampusProfile(CampusProfile(studentId = "2510724109", cardBalance = 50.0))

            // 1. 401 expiry clears token while keeping same-account roomStudentId & dorm binding across re-login
            app.repository.saveEcardSession(
                accessToken = "tok-a1",
                boundRoomJson = """{"elcsysid":"101"}""",
                boundRoomName = "4号楼201",
                preserveRoomBinding = false,
                studentId = "2510724109"
            )
            val pre401Epoch = app.repository.readEcardSession().sessionEpoch
            assertTrue(app.repository.clearEcardAccessToken("tok-a1", pre401Epoch))
            val after401 = app.repository.readEcardSession()
            assertEquals("", after401.accessToken)
            assertEquals("2510724109", after401.roomStudentId)
            assertEquals("""{"elcsysid":"101"}""", after401.boundRoomJson)

            // Re-login same account without dorm params preserves 4号楼201
            val relogin = app.repository.commitEcardLoginSession("2510724109", "tok-a2")
            assertTrue(relogin.committed)
            assertEquals("""{"elcsysid":"101"}""", app.repository.readEcardSession().boundRoomJson)

            // 2. Dorm switch X -> Y during in-flight direct sync rejects stale X electricity while saving balance & same-minute 2 bills
            val inflightSession = app.repository.readEcardSession()
            app.repository.saveEcardSession(
                boundRoomJson = """{"elcsysid":"202"}""",
                boundRoomName = "6号楼508",
                preserveRoomBinding = true,
                studentId = "2510724109"
            )
            val sameMinuteBills = listOf(
                CardRecordEntity("ecard-tx-1", CardRecordType.EXPENSE, "一食堂", 8.0, null, "2026-11-23T12:00:10"),
                CardRecordEntity("ecard-tx-2", CardRecordType.EXPENSE, "一食堂", 8.0, null, "2026-11-23T12:00:10"),
                CardRecordEntity("bill-sec-1", CardRecordType.EXPENSE, "超市", 4.5, null, "2026-11-23T12:05:10"),
                CardRecordEntity("bill-sec-2", CardRecordType.EXPENSE, "超市", 4.5, null, "2026-11-23T12:05:45")
            )
            val outcome = app.repository.applyEcardSync(
                balanceYuan = 88.5,
                studentId = "2510724109",
                records = sameMinuteBills,
                syncedAt = "2026-11-23T12:06",
                electricityRoomLabel = "4号楼201",
                electricityRemainingKwh = 11.1,
                expectedAccessToken = inflightSession.accessToken,
                expectedSessionEpoch = inflightSession.sessionEpoch,
                expectedRoomEpoch = inflightSession.roomEpoch,
                expectedBoundRoomJson = """{"elcsysid":"101"}"""
            )
            assertEquals(88.5, outcome.updatedBalance!!, 0.001)
            assertEquals(4, outcome.addedRecords)
            assertEquals(null, outcome.syncedElectricityKwh)
            assertTrue(app.repository.electricityReadings.first().none { it.roomLabel == "4号楼201" })

            // 3. Stale WebView sessionEpoch is rejected after external login/restore, while same-epoch WebView account switch works
            val curEpoch = app.repository.readEcardSession().sessionEpoch
            var staleWebRejected = false
            try {
                app.repository.applyEcardSync(
                    balanceYuan = 12.0,
                    studentId = "2510724109",
                    records = emptyList(),
                    syncedAt = "2026-11-23T12:07",
                    expectedAccessToken = null,
                    expectedSessionEpoch = pre401Epoch
                )
            } catch (_: ScheduleRepository.StaleEcardSessionException) {
                staleWebRejected = true
            }
            assertTrue(staleWebRejected)

            // Same-epoch WebView login switches cleanly from A to B
            app.repository.applyEcardSync(
                balanceYuan = 33.0,
                studentId = "2510888888",
                records = emptyList(),
                syncedAt = "2026-11-23T12:08",
                expectedAccessToken = null,
                expectedSessionEpoch = curEpoch,
                sessionAuthToken = "tok-b-web",
                clearAutoSyncPause = true
            )
            val sessionB = app.repository.readEcardSession()
            assertEquals("2510888888", sessionB.studentId)
            assertFalse(sessionB.autoSyncPaused)

            // 4. Restoring another account's backup (or unknown-account backup) clears session, pauses auto sync, and rejects in-flight B request
            val backupForC = snapshot.copy(
                campusProfile = CampusProfile(studentId = "2510777777", cardBalance = 120.0),
                cardRecords = listOf(CardRecordEntity("c-1", CardRecordType.TOPUP, "圈存", 120.0, 120.0, "2026-11-23T11:00:00")),
                electricityReadings = emptyList()
            )
            assertTrue(app.repository.restoreBackup(backupForC).isSuccess)
            val postRestoreSession = app.repository.readEcardSession()
            assertEquals("", postRestoreSession.accessToken)
            assertEquals("", postRestoreSession.studentId)
            assertTrue(postRestoreSession.autoSyncPaused)

            var rejectedAfterRestore = false
            try {
                app.repository.applyEcardSync(
                    balanceYuan = 999.0,
                    studentId = null,
                    records = emptyList(),
                    syncedAt = "2026-11-23T12:09",
                    expectedAccessToken = sessionB.accessToken,
                    expectedSessionEpoch = sessionB.sessionEpoch
                )
            } catch (_: ScheduleRepository.StaleEcardSessionException) {
                rejectedAfterRestore = true
            }
            assertTrue(rejectedAfterRestore)

            // 5. Oversize backup export rejects cleanly and removes empty target file (cumulative multi-course check, avoids single-row SQLite CursorWindow)
            val chunkCourses = (1..22).map { idx ->
                CourseEntity(id = "big-c-$idx", name = "大容量测试$idx", note = "x".repeat(200_000))
            }
            app.repository.replaceSchedule(chunkCourses, emptyList())
            oversizeFile.createNewFile()
            assertTrue(oversizeFile.exists())
            var exportThrew = false
            try {
                app.repository.exportBackup(Uri.fromFile(oversizeFile))
            } catch (_: Throwable) {
                exportThrew = true
            }
            assertTrue(exportThrew)
            assertFalse(oversizeFile.exists())

            // 6. Single-row CursorWindow oversize read failure also cleans up newly created empty file
            val hugeCourse = CourseEntity(id = "huge-cursor-row", name = "单行超窗测试", note = "y".repeat(2_500_000))
            app.repository.replaceSchedule(listOf(hugeCourse), emptyList())
            oversizeFile.createNewFile()
            assertTrue(oversizeFile.exists())
            var cursorThrew = false
            try {
                app.repository.exportBackup(Uri.fromFile(oversizeFile))
            } catch (_: Throwable) {
                cursorThrew = true
            }
            assertTrue(cursorThrew)
            assertFalse(oversizeFile.exists())
        } finally {
            oversizeFile.delete()
            tmpDir.deleteRecursively()
            app.repository.restoreBackup(snapshot)
            app.repository.clearEcardPaySession()
            app.repository.setEcardAutoSyncPaused(false)
            if (originalSession.accessToken.isNotBlank() || originalSession.boundRoomJson.isNotBlank()) {
                app.repository.saveEcardSession(
                    accessToken = originalSession.accessToken.ifBlank { null },
                    boundRoomJson = originalSession.boundRoomJson.ifBlank { null },
                    boundRoomName = originalSession.boundRoomName.ifBlank { null },
                    preserveRoomBinding = true,
                    studentId = originalSession.studentId.ifBlank { null }
                )
            }
        }
    }

    @Test
    fun secondClassAccountSwitchUnidentifiedAndSameTitleDifferentIdRegression() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val tmpDir = app.cacheDir.resolve("sc-regression-backup").apply { mkdirs() }
        val backupFile = File(tmpDir, "pre-sc-test.json")
        app.repository.exportBackup(Uri.fromFile(backupFile))
        try {
            val epoch0 = app.repository.readSecondClassSyncEpoch()
            // 1. Sync Account A (summary + record + activity ev-1) + keep one local manual record
            val syncAJson = """
                {
                  "studentId": "2500000001",
                  "summary": { "routePath": "/dektxf/xfqktj", "studentId": "2500000001", "fields": { "第二课堂得分": "5.35", "学分": "4.75" } },
                  "records": { "routePath": "/apply-manage/xsrd", "studentId": "2500000001", "status": "COMPLETE", "items": [
                    { "schoolRecordId": "rec-a1", "活动名称": "A学分记录", "学分大类": "德育", "认定学分": "0.15", "创建时间": "2026-10-01 10:00:00" }
                  ] },
                  "activities": { "routePath": "/apply-manage/group/xshd", "studentId": "2500000001", "status": "COMPLETE", "items": [
                    { "schoolEventId": "ev-a1", "活动名称": "同名宣讲会", "活动时间": "2026-11-30 18:00:00-2026-11-30 19:00:00", "活动地点": "A101", "学分大类": "德育", "审核状态": "通过", "创建时间": "2026-11-20 09:00:00" }
                  ] }
                }
            """.trimIndent()
            val batchA = app.repository.applySecondClassAllSync(
                SitPortalParser.parseSecondClassAllJson(syncAJson, "2026-11-24T12:00:00").getOrThrow(),
                epoch0
            )
            assertNull(batchA.rejected)
            app.repository.saveSecondClassRecord(
                SecondClassRecordEntity(
                    id = "manual-local-1",
                    title = "本地手动补录",
                    category = SecondClassCategory.MORAL,
                    creditsScaled = 15,
                    status = SecondClassRecordStatus.ESTIMATED,
                    source = "manual"
                )
            )

            // 2. Unidentified studentId (blank) cannot write into bound Account A
            val unidentifiedJson = """
                {
                  "studentId": "",
                  "records": { "routePath": "/apply-manage/xsrd", "studentId": "", "status": "COMPLETE", "items": [
                    { "schoolRecordId": "rec-anon", "活动名称": "匿名混入记录", "学分大类": "德育", "认定学分": "0.50", "创建时间": "2026-10-05 10:00:00" }
                  ] }
                }
            """.trimIndent()
            val rejectedUnidentified = app.repository.applySecondClassAllSync(
                SitPortalParser.parseSecondClassAllJson(unidentifiedJson, "2026-11-24T12:05:00").getOrThrow(),
                app.repository.readSecondClassSyncEpoch()
            )
            assertEquals(ScheduleRepository.SecondClassSyncRejectReason.UNIDENTIFIED_ACCOUNT, rejectedUnidentified.rejected)
            assertFalse(app.repository.secondClassRecords.first().any { it.schoolRecordId == "rec-anon" })

            // 3. Same-title activity with a DIFFERENT schoolEventId ev-a2 under Account A stays a distinct row!
            val sameTitleDiffIdJson = """
                {
                  "studentId": "2500000001",
                  "activities": { "routePath": "/apply-manage/group/xshd", "studentId": "2500000001", "status": "COMPLETE", "items": [
                    { "schoolEventId": "ev-a2", "活动名称": "同名宣讲会", "活动时间": "2026-12-05 14:00:00-2026-12-05 15:30:00", "活动地点": "B202", "学分大类": "德育", "审核状态": "通过", "创建时间": "2026-11-21 09:00:00" }
                  ] }
                }
            """.trimIndent()
            val resDiffId = app.repository.applySecondClassAllSync(
                SitPortalParser.parseSecondClassAllJson(sameTitleDiffIdJson, "2026-11-24T12:10:00").getOrThrow(),
                app.repository.readSecondClassSyncEpoch()
            )
            assertNull(resDiffId.rejected)
            val activitiesUnderA = app.repository.campusActivities.first()
            assertEquals("2500000001下的两条同名不同ID活动必须共存", 2, activitiesUnderA.count { it.title == "同名宣讲会" })
            assertEquals("2026-11-30", activitiesUnderA.first { it.schoolEventId == "ev-a1" }.date)
            assertEquals("2026-12-05", activitiesUnderA.first { it.schoolEventId == "ev-a2" }.date)

            // 4. Switch to Account B with empty records & partial activities -> clears ALL Account A xg data atomically, keeps manual record
            val syncBJson = """
                {
                  "studentId": "2500000002",
                  "summary": { "routePath": "/dektxf/xfqktj", "studentId": "2500000002", "fields": { "第二课堂得分": "2.00", "学分": "2.00" } },
                  "records": { "routePath": "/apply-manage/xsrd", "studentId": "2500000002", "status": "COMPLETE", "reportedTotal": 0, "items": [] },
                  "activities": { "routePath": "/apply-manage/group/xshd", "studentId": "2500000002", "status": "PARTIAL", "items": [
                    { "schoolEventId": "ev-b1", "活动名称": "B账号活动", "活动时间": "2026-12-10 18:00:00-2026-12-10 19:00:00", "学分大类": "美育", "审核状态": "通过", "创建时间": "2026-11-24 11:00:00" }
                  ] }
                }
            """.trimIndent()
            val batchB = app.repository.applySecondClassAllSync(
                SitPortalParser.parseSecondClassAllJson(syncBJson, "2026-11-24T12:15:00").getOrThrow(),
                app.repository.readSecondClassSyncEpoch()
            )
            assertNull(batchB.rejected)
            assertTrue(batchB.switchedAccount)
            assertEquals(SecondClassSyncStatus.EMPTY, batchB.recordsOutcome?.status)
            assertEquals(SecondClassSyncStatus.PARTIAL, batchB.activitiesOutcome?.status)

            val scConfigAfter = app.repository.secondClassConfig.first()
            assertEquals("2500000002", scConfigAfter.summary?.ownerStudentId)
            assertEquals(200, scConfigAfter.summary?.effectiveCreditsScaled)

            val recsAfter = app.repository.secondClassRecords.first()
            assertFalse("换号后不得残留A的xg明细", recsAfter.any { it.schoolRecordId == "rec-a1" })
            assertTrue("换号后本地手动补录应保留", recsAfter.any { it.id == "manual-local-1" })

            val actsAfter = app.repository.campusActivities.first()
            assertFalse("换号后不得残留A的xg活动", actsAfter.any { it.schoolEventId == "ev-a1" || it.schoolEventId == "ev-a2" })
            assertEquals(listOf("ev-b1"), actsAfter.map { it.schoolEventId })
        } finally {
            app.repository.importBackup(Uri.fromFile(backupFile))
            backupFile.delete()
            tmpDir.deleteRecursively()
        }
    }
}
