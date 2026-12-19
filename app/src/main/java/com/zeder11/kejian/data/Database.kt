package com.zeder11.kejian.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

internal fun secondClassRecordsToUnlink(
    records: List<SecondClassRecordEntity>,
    deletedId: String
): List<SecondClassRecordEntity> =
    records.filter { it.id != deletedId && it.linkedRecordId == deletedId }
        .map { it.copy(linkedRecordId = null) }

class ScheduleConverters {
    @TypeConverter
    fun weeksToString(weeks: List<Int>): String = weeks.joinToString(",")

    @TypeConverter
    fun stringToWeeks(value: String): List<Int> =
        if (value.isBlank()) emptyList() else value.split(',').mapNotNull { it.toIntOrNull() }

    @TypeConverter
    fun weekTypeToString(value: WeekType): String = value.name

    @TypeConverter
    fun stringToWeekType(value: String): WeekType = WeekType.valueOf(value)

    @TypeConverter
    fun dayOverrideTypeToString(value: DayOverrideType): String = value.name

    @TypeConverter
    fun stringToDayOverrideType(value: String): DayOverrideType = DayOverrideType.valueOf(value)

    @TypeConverter
    fun cardRecordTypeToString(value: CardRecordType): String = value.name

    @TypeConverter
    fun stringToCardRecordType(value: String): CardRecordType = CardRecordType.valueOf(value)

    @TypeConverter
    fun courseKindToString(value: CourseKind): String = value.name

    @TypeConverter
    fun stringToCourseKind(value: String): CourseKind =
        runCatching { CourseKind.valueOf(value) }.getOrDefault(CourseKind.SCHEDULED)

    @TypeConverter
    fun secondClassCategoryToString(value: SecondClassCategory): String = value.name

    @TypeConverter
    fun stringToSecondClassCategory(value: String): SecondClassCategory =
        runCatching { SecondClassCategory.valueOf(value) }.getOrDefault(SecondClassCategory.MORAL)

    @TypeConverter
    fun secondClassRecordStatusToString(value: SecondClassRecordStatus): String = value.name

    @TypeConverter
    fun stringToSecondClassRecordStatus(value: String): SecondClassRecordStatus =
        runCatching { SecondClassRecordStatus.valueOf(value) }.getOrDefault(SecondClassRecordStatus.ESTIMATED)

    @TypeConverter
    fun campusActivityStatusToString(value: CampusActivityStatus): String = value.name

    @TypeConverter
    fun stringToCampusActivityStatus(value: String): CampusActivityStatus =
        runCatching { CampusActivityStatus.valueOf(value) }.getOrDefault(CampusActivityStatus.REGISTERED)
}

@Dao
abstract class ScheduleDao {
    @Query("SELECT * FROM courses ORDER BY name COLLATE LOCALIZED")
    abstract fun observeCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM sessions ORDER BY weekday, startPeriod")
    abstract fun observeSessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM day_overrides ORDER BY date")
    abstract fun observeDayOverrides(): Flow<List<DayOverrideEntity>>

    @Query("SELECT * FROM session_exceptions ORDER BY date, sessionId")
    abstract fun observeSessionExceptions(): Flow<List<SessionExceptionEntity>>

    @Query("SELECT * FROM exams ORDER BY date, startTime, title COLLATE LOCALIZED")
    abstract fun observeExams(): Flow<List<ExamEntity>>

    @Query("SELECT * FROM grades ORDER BY semester DESC, name COLLATE LOCALIZED")
    abstract fun observeGrades(): Flow<List<GradeEntity>>

    @Query("SELECT * FROM card_records ORDER BY occurredAt DESC")
    abstract fun observeCardRecords(): Flow<List<CardRecordEntity>>

    @Query("SELECT * FROM electricity_readings ORDER BY recordedAt DESC")
    abstract fun observeElectricityReadings(): Flow<List<ElectricityReadingEntity>>

    @Query(
        "SELECT * FROM course_todos ORDER BY completed ASC, CASE WHEN dueDate = '' THEN '9999-12-31' ELSE dueDate END ASC, createdAt DESC"
    )
    abstract fun observeCourseTodos(): Flow<List<CourseTodoEntity>>

    @Query("SELECT * FROM archived_semesters ORDER BY archivedAt DESC")
    abstract fun observeArchivedSemesters(): Flow<List<ArchivedSemesterEntity>>

    @Query("SELECT * FROM app_config WHERE id = '${AppConfigEntity.ACTIVE_ID}' LIMIT 1")
    abstract fun observeAppConfig(): Flow<AppConfigEntity?>

    @Query("SELECT * FROM second_class_config WHERE id = '${SecondClassConfigEntity.ACTIVE_ID}' LIMIT 1")
    abstract fun observeSecondClassConfig(): Flow<SecondClassConfigEntity?>

    @Query("SELECT * FROM second_class_records ORDER BY createdAt DESC, title COLLATE LOCALIZED")
    abstract fun observeSecondClassRecords(): Flow<List<SecondClassRecordEntity>>

    @Query("SELECT * FROM campus_activities ORDER BY CASE WHEN date IS NULL OR date = '' THEN 0 ELSE 1 END ASC, date ASC, startTime ASC, title COLLATE LOCALIZED")
    abstract fun observeCampusActivities(): Flow<List<CampusActivityEntity>>

    @Query("SELECT * FROM courses ORDER BY name COLLATE LOCALIZED")
    abstract suspend fun getCoursesOnce(): List<CourseEntity>

    @Query("SELECT * FROM sessions ORDER BY weekday, startPeriod")
    abstract suspend fun getSessionsOnce(): List<SessionEntity>

    @Query("SELECT * FROM day_overrides ORDER BY date")
    abstract suspend fun getDayOverridesOnce(): List<DayOverrideEntity>

    @Query("SELECT * FROM session_exceptions ORDER BY date, sessionId")
    abstract suspend fun getSessionExceptionsOnce(): List<SessionExceptionEntity>

    @Query("SELECT * FROM session_exceptions WHERE date = :date AND sessionId = :sessionId")
    abstract suspend fun getSessionException(date: String, sessionId: String): SessionExceptionEntity?

    @Query("SELECT * FROM exams ORDER BY date, startTime, title COLLATE LOCALIZED")
    abstract suspend fun getExamsOnce(): List<ExamEntity>

    @Query("SELECT * FROM grades ORDER BY semester DESC, name COLLATE LOCALIZED")
    abstract suspend fun getGradesOnce(): List<GradeEntity>

    @Query("SELECT * FROM card_records ORDER BY occurredAt DESC")
    abstract suspend fun getCardRecordsOnce(): List<CardRecordEntity>

    @Query("SELECT * FROM electricity_readings ORDER BY recordedAt DESC")
    abstract suspend fun getElectricityReadingsOnce(): List<ElectricityReadingEntity>

    @Query(
        "SELECT * FROM course_todos ORDER BY completed ASC, CASE WHEN dueDate = '' THEN '9999-12-31' ELSE dueDate END ASC, createdAt DESC"
    )
    abstract suspend fun getCourseTodosOnce(): List<CourseTodoEntity>

    @Query("SELECT * FROM archived_semesters ORDER BY archivedAt DESC")
    abstract suspend fun getArchivedSemestersOnce(): List<ArchivedSemesterEntity>

    @Query("SELECT * FROM app_config WHERE id = '${AppConfigEntity.ACTIVE_ID}' LIMIT 1")
    abstract suspend fun getAppConfigOnce(): AppConfigEntity?

    @Query("SELECT * FROM second_class_config WHERE id = '${SecondClassConfigEntity.ACTIVE_ID}' LIMIT 1")
    abstract suspend fun getSecondClassConfigOnce(): SecondClassConfigEntity?

    @Query("SELECT * FROM second_class_records ORDER BY createdAt DESC, title COLLATE LOCALIZED")
    abstract suspend fun getSecondClassRecordsOnce(): List<SecondClassRecordEntity>

    @Query("SELECT * FROM campus_activities ORDER BY CASE WHEN date IS NULL OR date = '' THEN 0 ELSE 1 END ASC, date ASC, startTime ASC, title COLLATE LOCALIZED")
    abstract suspend fun getCampusActivitiesOnce(): List<CampusActivityEntity>

    @Query("SELECT id FROM courses")
    abstract suspend fun getAllCourseIds(): List<String>

    @Query("SELECT id FROM sessions")
    abstract suspend fun getAllSessionIds(): List<String>

    @Query("SELECT id FROM sessions WHERE courseId = :courseId")
    abstract suspend fun getSessionIdsForCourse(courseId: String): List<String>

    @Query("SELECT COUNT(*) FROM courses")
    abstract suspend fun courseCount(): Int

    @Upsert
    abstract suspend fun upsertCourse(course: CourseEntity)

    @Upsert
    abstract suspend fun upsertCourses(courses: List<CourseEntity>)

    @Upsert
    abstract suspend fun upsertSessions(sessions: List<SessionEntity>)

    @Upsert
    abstract suspend fun upsertDayOverride(override: DayOverrideEntity)

    @Upsert
    abstract suspend fun upsertDayOverrides(overrides: List<DayOverrideEntity>)

    @Upsert
    abstract suspend fun upsertSessionException(exception: SessionExceptionEntity)

    @Upsert
    abstract suspend fun upsertSessionExceptions(exceptions: List<SessionExceptionEntity>)

    @Upsert
    abstract suspend fun upsertExam(exam: ExamEntity)

    @Upsert
    abstract suspend fun upsertExams(exams: List<ExamEntity>)

    @Upsert
    abstract suspend fun upsertGrade(grade: GradeEntity)

    @Upsert
    abstract suspend fun upsertGrades(grades: List<GradeEntity>)

    @Upsert
    abstract suspend fun upsertCardRecord(record: CardRecordEntity)

    @Upsert
    abstract suspend fun upsertCardRecords(records: List<CardRecordEntity>)

    @Upsert
    abstract suspend fun upsertElectricityReading(reading: ElectricityReadingEntity)

    @Upsert
    abstract suspend fun upsertElectricityReadings(readings: List<ElectricityReadingEntity>)

    @Upsert
    abstract suspend fun upsertCourseTodo(todo: CourseTodoEntity)

    @Upsert
    abstract suspend fun upsertCourseTodos(todos: List<CourseTodoEntity>)

    @Upsert
    abstract suspend fun upsertArchivedSemester(item: ArchivedSemesterEntity)

    @Upsert
    abstract suspend fun upsertArchivedSemesters(items: List<ArchivedSemesterEntity>)

    @Upsert
    abstract suspend fun upsertAppConfig(config: AppConfigEntity)

    @Upsert
    abstract suspend fun upsertSecondClassConfig(config: SecondClassConfigEntity)

    @Upsert
    abstract suspend fun upsertSecondClassRecord(record: SecondClassRecordEntity)

    @Upsert
    abstract suspend fun upsertSecondClassRecords(records: List<SecondClassRecordEntity>)

    @Upsert
    abstract suspend fun upsertCampusActivity(activity: CampusActivityEntity)

    @Upsert
    abstract suspend fun upsertCampusActivities(activities: List<CampusActivityEntity>)

    @Query("DELETE FROM sessions WHERE id IN (:ids)")
    abstract suspend fun deleteSessionsByIds(ids: List<String>)

    @Query("DELETE FROM courses WHERE id IN (:ids)")
    abstract suspend fun deleteCoursesByIds(ids: List<String>)

    @Query("DELETE FROM courses WHERE id = :courseId")
    abstract suspend fun deleteCourse(courseId: String)

    @Query("DELETE FROM day_overrides WHERE date = :date")
    abstract suspend fun deleteDayOverride(date: String)

    @Transaction
    open suspend fun applyDayOverrides(rows: List<DayOverrideEntity>, removeDate: String?) {
        if (rows.isNotEmpty()) upsertDayOverrides(rows)
        if (removeDate != null) deleteDayOverride(removeDate)
    }

    @Query("DELETE FROM session_exceptions WHERE date = :date AND sessionId = :sessionId")
    abstract suspend fun deleteSessionException(date: String, sessionId: String)

    @Query("DELETE FROM exams WHERE id = :id")
    abstract suspend fun deleteExam(id: String)

    @Query("UPDATE grades SET includedInGpa = :included WHERE id = :id AND includedInGpa != :included")
    abstract suspend fun setGradeIncludedInGpa(id: String, included: Boolean): Int

    @Query("DELETE FROM grades WHERE id = :id")
    abstract suspend fun deleteGrade(id: String)

    @Query("DELETE FROM card_records WHERE id = :id")
    abstract suspend fun deleteCardRecord(id: String)

    @Query("DELETE FROM electricity_readings WHERE id = :id")
    abstract suspend fun deleteElectricityReading(id: String)

    @Query("DELETE FROM course_todos WHERE id = :id")
    abstract suspend fun deleteCourseTodo(id: String)

    @Query("DELETE FROM archived_semesters WHERE id = :id")
    abstract suspend fun deleteArchivedSemester(id: String)

    @Query("DELETE FROM second_class_records WHERE id = :id")
    abstract suspend fun deleteSecondClassRecord(id: String)

    @Transaction
    open suspend fun deleteSecondClassRecordAndUnlink(id: String) {
        val updatedRecords = secondClassRecordsToUnlink(getSecondClassRecordsOnce(), id)
        if (updatedRecords.isNotEmpty()) upsertSecondClassRecords(updatedRecords)
        deleteSecondClassRecord(id)
    }

    @Query("DELETE FROM campus_activities WHERE id = :id")
    abstract suspend fun deleteCampusActivity(id: String)

    @Query("DELETE FROM second_class_config")
    abstract suspend fun deleteAllSecondClassConfig()

    @Query("DELETE FROM second_class_records")
    abstract suspend fun deleteAllSecondClassRecords()

    @Query("DELETE FROM campus_activities")
    abstract suspend fun deleteAllCampusActivities()

    @Query("DELETE FROM second_class_records WHERE source = 'xg'")
    abstract suspend fun deleteXgSecondClassRecords()

    @Query("DELETE FROM campus_activities WHERE source = 'xg'")
    abstract suspend fun deleteXgCampusActivities()

    /** Atomically commits second-class account switches, summary snapshot, records, and activities. */
    @Transaction
    open suspend fun applySecondClassBatchSync(
        clearXgRecords: Boolean,
        clearXgActivities: Boolean,
        config: SecondClassConfigEntity?,
        recordsToUpsert: List<SecondClassRecordEntity>,
        activitiesToUpsert: List<CampusActivityEntity>
    ) {
        if (clearXgRecords) deleteXgSecondClassRecords()
        if (clearXgActivities) deleteXgCampusActivities()
        if (config != null) upsertSecondClassConfig(config)
        if (recordsToUpsert.isNotEmpty()) upsertSecondClassRecords(recordsToUpsert)
        if (activitiesToUpsert.isNotEmpty()) upsertCampusActivities(activitiesToUpsert)
    }

    @Query("DELETE FROM sessions")
    abstract suspend fun deleteAllSessions()

    @Query("DELETE FROM courses")
    abstract suspend fun deleteAllCourses()

    @Query("DELETE FROM day_overrides")
    abstract suspend fun deleteAllDayOverrides()

    @Query("DELETE FROM session_exceptions")
    abstract suspend fun deleteAllSessionExceptions()

    @Query("DELETE FROM exams")
    abstract suspend fun deleteAllExams()

    @Query("DELETE FROM grades")
    abstract suspend fun deleteAllGrades()

    @Query("DELETE FROM card_records")
    abstract suspend fun deleteAllCardRecords()

    @Query("DELETE FROM electricity_readings")
    abstract suspend fun deleteAllElectricityReadings()

    @Query("DELETE FROM course_todos")
    abstract suspend fun deleteAllCourseTodos()

    @Query("DELETE FROM archived_semesters")
    abstract suspend fun deleteAllArchivedSemesters()

    /** Updates course and surviving sessions in place so linked exams and per-date exceptions stay intact. */
    @Transaction
    open suspend fun saveCourse(course: CourseEntity, sessions: List<SessionEntity>) {
        upsertCourse(course)
        val existingIds = getSessionIdsForCourse(course.id)
        val keepIds = sessions.map { it.id }.toSet()
        val toDelete = existingIds.filterNot { it in keepIds }
        toDelete.chunked(500).forEach { deleteSessionsByIds(it) }
        upsertSessions(sessions)
    }

    @Transaction
    open suspend fun replaceAll(courses: List<CourseEntity>, sessions: List<SessionEntity>) {
        if (courses.isEmpty() && sessions.isEmpty()) {
            deleteAllSessions()
            deleteAllCourses()
            return
        }
        val keepCourseIds = courses.map { it.id }.toSet()
        val keepSessionIds = sessions.map { it.id }.toSet()
        val removedSessions = getAllSessionIds().filterNot { it in keepSessionIds }
        val removedCourses = getAllCourseIds().filterNot { it in keepCourseIds }
        removedSessions.chunked(500).forEach { deleteSessionsByIds(it) }
        removedCourses.chunked(500).forEach { deleteCoursesByIds(it) }
        upsertCourses(courses)
        upsertSessions(sessions)
    }

    /** Replaces active semester schedule entities without touching grades, eCard records, or archives. */
    @Transaction
    open suspend fun replaceSemesterSchedule(
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList(),
        exams: List<ExamEntity> = emptyList(),
        courseTodos: List<CourseTodoEntity> = emptyList()
    ) {
        deleteAllSessionExceptions()
        deleteAllDayOverrides()
        deleteAllExams()
        deleteAllCourseTodos()
        deleteAllSessions()
        deleteAllCourses()
        if (courses.isNotEmpty()) upsertCourses(courses)
        if (sessions.isNotEmpty()) upsertSessions(sessions)
        if (dayOverrides.isNotEmpty()) upsertDayOverrides(dayOverrides)
        if (sessionExceptions.isNotEmpty()) upsertSessionExceptions(sessionExceptions)
        if (exams.isNotEmpty()) upsertExams(exams)
        if (courseTodos.isNotEmpty()) upsertCourseTodos(courseTodos)
    }

    @Transaction
    open suspend fun replaceScheduleAndConfig(
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        config: AppConfigEntity
    ) {
        replaceAll(courses, sessions)
        upsertAppConfig(config)
    }

    @Transaction
    open suspend fun appendPortalSchedule(
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        config: AppConfigEntity?
    ) {
        if (courses.isNotEmpty()) upsertCourses(courses)
        if (sessions.isNotEmpty()) upsertSessions(sessions)
        if (config != null) upsertAppConfig(config)
    }

    /** Atomically snapshots current semester and applies portal schedule/config update in one transaction. */
    @Transaction
    open suspend fun archiveSnapshotAndUpdatePortalSchedule(
        archive: ArchivedSemesterEntity?,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        config: AppConfigEntity?
    ) {
        if (archive != null) {
            upsertArchivedSemester(archive)
        }
        replaceAll(courses, sessions)
        if (config != null) {
            upsertAppConfig(config)
        }
    }

    /** Atomically archives the outgoing semester snapshot and installs incoming schedule + semester config. */
    @Transaction
    open suspend fun archiveAndSwitchSemester(
        archive: ArchivedSemesterEntity?,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList(),
        exams: List<ExamEntity> = emptyList(),
        courseTodos: List<CourseTodoEntity> = emptyList(),
        config: AppConfigEntity? = null
    ) {
        if (archive != null) {
            upsertArchivedSemester(archive)
        }
        replaceSemesterSchedule(
            courses = courses,
            sessions = sessions,
            dayOverrides = dayOverrides,
            sessionExceptions = sessionExceptions,
            exams = exams,
            courseTodos = courseTodos
        )
        if (config != null) {
            upsertAppConfig(config)
        }
    }

    @Transaction
    open suspend fun replaceEverythingWithConfig(
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        dayOverrides: List<DayOverrideEntity>,
        sessionExceptions: List<SessionExceptionEntity>,
        exams: List<ExamEntity>,
        grades: List<GradeEntity> = emptyList(),
        cardRecords: List<CardRecordEntity> = emptyList(),
        electricityReadings: List<ElectricityReadingEntity> = emptyList(),
        courseTodos: List<CourseTodoEntity> = emptyList(),
        archivedSemesters: List<ArchivedSemesterEntity> = emptyList(),
        archiveMode: BackupArchiveRestoreMode = BackupArchiveRestoreMode.KEEP_LOCAL,
        secondClassMode: BackupSecondClassRestoreMode = BackupSecondClassRestoreMode.KEEP_LOCAL,
        secondClassConfig: SecondClassConfigEntity? = null,
        secondClassRecords: List<SecondClassRecordEntity> = emptyList(),
        campusActivities: List<CampusActivityEntity> = emptyList(),
        config: AppConfigEntity
    ) {
        deleteAllSessionExceptions()
        deleteAllDayOverrides()
        deleteAllExams()
        deleteAllGrades()
        deleteAllCardRecords()
        deleteAllElectricityReadings()
        deleteAllCourseTodos()
        when (archiveMode) {
            BackupArchiveRestoreMode.KEEP_LOCAL -> Unit
            BackupArchiveRestoreMode.MERGE_BY_ID -> {
                if (archivedSemesters.isNotEmpty()) upsertArchivedSemesters(archivedSemesters)
            }
            BackupArchiveRestoreMode.REPLACE_WITH_BACKUP -> {
                deleteAllArchivedSemesters()
                if (archivedSemesters.isNotEmpty()) upsertArchivedSemesters(archivedSemesters)
            }
        }
        when (secondClassMode) {
            BackupSecondClassRestoreMode.KEEP_LOCAL -> Unit
            BackupSecondClassRestoreMode.REPLACE_WITH_BACKUP -> {
                deleteAllSecondClassConfig()
                deleteAllSecondClassRecords()
                deleteAllCampusActivities()
                if (secondClassConfig != null) upsertSecondClassConfig(secondClassConfig)
                if (secondClassRecords.isNotEmpty()) upsertSecondClassRecords(secondClassRecords)
                if (campusActivities.isNotEmpty()) upsertCampusActivities(campusActivities)
            }
        }
        deleteAllSessions()
        deleteAllCourses()
        upsertCourses(courses)
        upsertSessions(sessions)
        upsertDayOverrides(dayOverrides)
        upsertSessionExceptions(sessionExceptions)
        upsertExams(exams)
        upsertGrades(grades)
        upsertCardRecords(cardRecords)
        upsertElectricityReadings(electricityReadings)
        upsertCourseTodos(courseTodos)
        upsertAppConfig(config)
    }

    @Transaction
    open suspend fun replaceEverything(
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        dayOverrides: List<DayOverrideEntity>,
        sessionExceptions: List<SessionExceptionEntity>,
        exams: List<ExamEntity>,
        grades: List<GradeEntity> = emptyList(),
        cardRecords: List<CardRecordEntity> = emptyList(),
        electricityReadings: List<ElectricityReadingEntity> = emptyList(),
        courseTodos: List<CourseTodoEntity> = emptyList(),
        archivedSemesters: List<ArchivedSemesterEntity> = emptyList()
    ) {
        deleteAllSessionExceptions()
        deleteAllDayOverrides()
        deleteAllExams()
        deleteAllGrades()
        deleteAllCardRecords()
        deleteAllElectricityReadings()
        deleteAllCourseTodos()
        deleteAllArchivedSemesters()
        deleteAllSessions()
        deleteAllCourses()
        upsertCourses(courses)
        upsertSessions(sessions)
        upsertDayOverrides(dayOverrides)
        upsertSessionExceptions(sessionExceptions)
        upsertExams(exams)
        upsertGrades(grades)
        upsertCardRecords(cardRecords)
        upsertElectricityReadings(electricityReadings)
        upsertCourseTodos(courseTodos)
        if (archivedSemesters.isNotEmpty()) upsertArchivedSemesters(archivedSemesters)
    }

    @Transaction
    open suspend fun commitCampusChanges(
        cardRecords: List<CardRecordEntity>,
        electricityReading: ElectricityReadingEntity?,
        config: AppConfigEntity?,
        clearPreviousAccount: Boolean = false
    ) {
        if (clearPreviousAccount) {
            deleteAllCardRecords()
            deleteAllElectricityReadings()
        }
        if (cardRecords.isNotEmpty()) upsertCardRecords(cardRecords)
        if (electricityReading != null) upsertElectricityReading(electricityReading)
        if (config != null) upsertAppConfig(config)
    }
}

@Database(
    entities = [
        CourseEntity::class,
        SessionEntity::class,
        DayOverrideEntity::class,
        SessionExceptionEntity::class,
        ExamEntity::class,
        GradeEntity::class,
        CardRecordEntity::class,
        ElectricityReadingEntity::class,
        CourseTodoEntity::class,
        ArchivedSemesterEntity::class,
        AppConfigEntity::class,
        SecondClassConfigEntity::class,
        SecondClassRecordEntity::class,
        CampusActivityEntity::class
    ],
    version = 10,
    exportSchema = true
)
@TypeConverters(ScheduleConverters::class)
abstract class KeJianDatabase : RoomDatabase() {
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `day_overrides` (
                        `date` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `targetWeek` INTEGER NOT NULL,
                        `targetWeekday` INTEGER NOT NULL,
                        `targetDate` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`date`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `session_exceptions` (
                        `date` TEXT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `cancelled` INTEGER NOT NULL,
                        `overrideLocation` TEXT NOT NULL,
                        PRIMARY KEY(`date`, `sessionId`),
                        FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_sessionId` ON `session_exceptions` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exceptions_date` ON `session_exceptions` (`date`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exams` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `courseId` TEXT,
                        `date` TEXT NOT NULL,
                        `startTime` TEXT NOT NULL,
                        `endTime` TEXT NOT NULL,
                        `location` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `colorIndex` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_date` ON `exams` (`date`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_courseId` ON `exams` (`courseId`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `grades` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `credit` REAL NOT NULL,
                        `scoreText` TEXT NOT NULL,
                        `scoreNumeric` REAL,
                        `gradePoint` REAL NOT NULL,
                        `semester` TEXT NOT NULL,
                        `courseNature` TEXT NOT NULL,
                        `examType` TEXT NOT NULL,
                        `includedInGpa` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_semester` ON `grades` (`semester`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_grades_name` ON `grades` (`name`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `card_records` (
                        `id` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `balanceAfter` REAL,
                        `occurredAt` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_records_occurredAt` ON `card_records` (`occurredAt`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `electricity_readings` (
                        `id` TEXT NOT NULL,
                        `roomLabel` TEXT NOT NULL,
                        `remainingKwh` REAL NOT NULL,
                        `remainingYuan` REAL NOT NULL,
                        `recordedAt` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_electricity_readings_recordedAt` ON `electricity_readings` (`recordedAt`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'SCHEDULED'")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `platform` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `startWeek` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `endWeek` INTEGER NOT NULL DEFAULT 16")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `deadlineDate` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `completedTasks` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `totalTasks` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `lastCheckedWeek` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `course_todos` (
                        `id` TEXT NOT NULL,
                        `courseId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `dueDate` TEXT NOT NULL,
                        `completed` INTEGER NOT NULL,
                        `createdAt` TEXT NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`courseId`) REFERENCES `courses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_todos_courseId` ON `course_todos` (`courseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_todos_dueDate` ON `course_todos` (`dueDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_course_todos_completed` ON `course_todos` (`completed`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `portalSectionId` TEXT")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `archived_semesters` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `firstWeekMonday` TEXT NOT NULL,
                        `totalWeeks` INTEGER NOT NULL,
                        `courseCount` INTEGER NOT NULL,
                        `archivedAt` TEXT NOT NULL,
                        `snapshotJson` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_archived_semesters_archivedAt` ON `archived_semesters` (`archivedAt`)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_config` (
                        `id` TEXT NOT NULL,
                        `semesterSettingsJson` TEXT NOT NULL,
                        `campusProfileJson` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `second_class_config` (
                        `id` TEXT NOT NULL,
                        `configJson` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `second_class_records` (
                        `id` TEXT NOT NULL,
                        `schoolRecordId` TEXT,
                        `linkedRecordId` TEXT,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `subCategory` TEXT NOT NULL,
                        `creditsScaled` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `schoolYear` TEXT NOT NULL,
                        `semester` TEXT NOT NULL,
                        `createdAt` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_second_class_records_category` ON `second_class_records` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_second_class_records_status` ON `second_class_records` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_second_class_records_schoolRecordId` ON `second_class_records` (`schoolRecordId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `campus_activities` (
                        `id` TEXT NOT NULL,
                        `schoolEventId` TEXT,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `subCategory` TEXT NOT NULL,
                        `registeredAt` TEXT NOT NULL,
                        `date` TEXT,
                        `startTime` TEXT,
                        `endTime` TEXT,
                        `location` TEXT NOT NULL,
                        `expectedCreditsScaled` INTEGER NOT NULL,
                        `schoolStatus` TEXT NOT NULL,
                        `showInSchedule` INTEGER NOT NULL,
                        `reminderEnabled` INTEGER NOT NULL,
                        `remindEvaluate` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_campus_activities_date` ON `campus_activities` (`date`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_campus_activities_schoolEventId` ON `campus_activities` (`schoolEventId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_campus_activities_schoolStatus` ON `campus_activities` (`schoolStatus`)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `courseCode` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `teachingClass` TEXT NOT NULL DEFAULT ''")
            }
        }

        fun create(context: Context): KeJianDatabase =
            Room.databaseBuilder(context, KeJianDatabase::class.java, "kejian.db")
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10
                )
                .build()
    }
}
