package com.zeder11.kejian.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.zeder11.kejian.BuildConfig
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.logic.DayOverrideChange
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassLogic
import com.zeder11.kejian.sit.EcardFetchStatus
import com.zeder11.kejian.sit.EcardPaymentCodeClient
import com.zeder11.kejian.sit.EcardSyncSections
import com.zeder11.kejian.sit.ParsedAppliedActivities
import com.zeder11.kejian.sit.ParsedPortalSchedule
import com.zeder11.kejian.sit.ParsedSecondClassAll
import com.zeder11.kejian.sit.ParsedSecondClassRecords
import com.zeder11.kejian.sit.PortalImportImpact
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SectionSyncOutcome
import com.zeder11.kejian.sit.SitPortalParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale
import java.util.UUID

object BackupCodec {
    // Missing sections are not an explicit request to replace them with empty data.
    internal fun defaultSecondClassRestoreMode(backup: BackupData): BackupSecondClassRestoreMode =
        if (backup.secondClassConfig != null && backup.secondClassRecords != null && backup.campusActivities != null) {
            BackupSecondClassRestoreMode.REPLACE_WITH_BACKUP
        } else {
            BackupSecondClassRestoreMode.KEEP_LOCAL
        }

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    fun encode(backup: BackupData): String = json.encodeToString(BackupData.serializer(), backup)

    fun decodeAndValidate(rawText: String): BackupData {
        val backup = json.decodeFromString(BackupData.serializer(), rawText)
        validate(backup)
        return backup
    }

    internal fun encodeAppConfig(settings: SemesterSettings, campusProfile: CampusProfile): AppConfigEntity =
        AppConfigEntity(
            id = AppConfigEntity.ACTIVE_ID,
            semesterSettingsJson = json.encodeToString(SemesterSettings.serializer(), settings),
            campusProfileJson = json.encodeToString(CampusProfile.serializer(), campusProfile)
        )

    internal fun decodeSemesterSettings(raw: String): SemesterSettings? =
        runCatching { json.decodeFromString(SemesterSettings.serializer(), raw) }.getOrNull()

    internal fun decodeCampusProfile(raw: String): CampusProfile? =
        runCatching { json.decodeFromString(CampusProfile.serializer(), raw) }.getOrNull()

    internal fun encodeSecondClassConfig(config: SecondClassConfig): SecondClassConfigEntity =
        SecondClassConfigEntity(
            id = SecondClassConfigEntity.ACTIVE_ID,
            configJson = json.encodeToString(SecondClassConfig.serializer(), config)
        )

    internal fun decodeSecondClassConfig(raw: String): SecondClassConfig? =
        runCatching { json.decodeFromString(SecondClassConfig.serializer(), raw) }.getOrNull()

    fun encodeArchivePayload(payload: ArchivedSemesterPayload): String =
        json.encodeToString(ArchivedSemesterPayload.serializer(), payload)

    fun decodeArchivePayload(rawText: String): ArchivedSemesterPayload {
        val payload = json.decodeFromString(ArchivedSemesterPayload.serializer(), rawText)
        require(payload.formatVersion == 1) { "不支持的历史学期快照格式" }
        validateScheduleBundle(
            settings = payload.settings,
            courses = payload.courses,
            sessions = payload.sessions,
            dayOverrides = payload.dayOverrides,
            sessionExceptions = payload.sessionExceptions,
            exams = payload.exams,
            courseTodos = payload.courseTodos
        )
        return payload
    }

    private fun validateScheduleBundle(
        settings: SemesterSettings,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        dayOverrides: List<DayOverrideEntity>,
        sessionExceptions: List<SessionExceptionEntity>,
        exams: List<ExamEntity>,
        courseTodos: List<CourseTodoEntity>
    ) {
        val ids = courses.map { it.id }
        require(ids.size == ids.toSet().size) { "备份中有重复的课程编号" }
        require(courses.all { it.name.isNotBlank() }) { "备份中有空课程名" }
        courses.forEach { course ->
            require(course.startWeek in 1..60 && course.endWeek >= course.startWeek) { "课程“${course.name}”周次范围不正确" }
            require(course.completedTasks >= 0 && course.totalTasks >= 0) { "课程“${course.name}”任务数不能为负数" }
            if (course.deadlineDate.isNotBlank()) {
                runCatching { LocalDate.parse(course.deadlineDate) }.getOrElse {
                    error("课程“${course.name}”截止日期格式不正确")
                }
            }
        }
        val idSet = ids.toSet()
        val sessionIds = sessions.map { it.id }
        require(sessionIds.size == sessionIds.toSet().size) { "备份中有重复的上课时间编号" }
        val sessionIdSet = sessionIds.toSet()
        val monday = runCatching { LocalDate.parse(settings.firstWeekMonday) }.getOrElse { error("学期日期格式不正确") }
        require(monday.dayOfWeek == DayOfWeek.MONDAY) { "学期第一天必须是周一" }
        require(settings.totalWeeks in 1..60) { "学期总周数不正确" }
        require(settings.periods.size in 1..20) { "每天节次数不正确" }
        settings.periods.forEachIndexed { index, period ->
            require(period.period == index + 1) { "节次编号不连续" }
            val start = runCatching { LocalTime.parse(period.start) }.getOrElse { error("第 ${index + 1} 节开始时间不正确") }
            val end = runCatching { LocalTime.parse(period.end) }.getOrElse { error("第 ${index + 1} 节结束时间不正确") }
            require(end > start) { "第 ${index + 1} 节结束时间必须晚于开始时间" }
        }
        sessions.forEach { session ->
            require(session.courseId in idSet) { "上课时间引用了不存在的课程" }
            require(session.weekday in 1..7) { "星期数据不正确" }
            require(session.startPeriod in 1..settings.periods.size && session.endPeriod in session.startPeriod..settings.periods.size) {
                "课程节次不正确"
            }
            require(session.weeks.isNotEmpty() && session.weeks.all { it in 1..settings.totalWeeks }) { "课程周次不正确" }
            require(ScheduleLogic.effectiveWeeks(session).isNotEmpty()) { "单双周规则过滤后没有任何上课周" }
        }

        val overrideDates = dayOverrides.map { it.date }
        require(overrideDates.size == overrideDates.toSet().size) { "备份中有重复的调休日期" }
        dayOverrides.forEach { ov ->
            runCatching { LocalDate.parse(ov.date) }.getOrElse { error("调休日期“${ov.date}”格式不正确") }
            if (ov.type == DayOverrideType.MAKEUP) {
                require(ov.targetWeek in 1..settings.totalWeeks) { "调休目标周次超出范围" }
                require(ov.targetWeekday in 1..7) { "调休目标星期不正确" }
                if (ov.targetDate.isNotBlank()) {
                    runCatching { LocalDate.parse(ov.targetDate) }.getOrElse { error("调休参考日期格式不正确") }
                }
            }
        }

        val exceptionKeys = sessionExceptions.map { it.date to it.sessionId }
        require(exceptionKeys.size == exceptionKeys.toSet().size) { "备份中有重复的单次调整记录" }
        sessionExceptions.forEach { ex ->
            runCatching { LocalDate.parse(ex.date) }.getOrElse { error("单次调整日期格式不正确") }
            require(ex.sessionId in sessionIdSet) { "单次调整引用了不存在的上课时间" }
        }

        val examIds = exams.map { it.id }
        require(examIds.size == examIds.toSet().size) { "备份中有重复的考试编号" }
        exams.forEach { exam ->
            require(exam.title.isNotBlank()) { "备份中有空考试名称" }
            if (exam.courseId != null) {
                require(exam.courseId in idSet) { "考试关联了不存在的课程" }
            }
            runCatching { LocalDate.parse(exam.date) }.getOrElse { error("考试“${exam.title}”的日期格式不正确") }
            val start = runCatching { LocalTime.parse(exam.startTime) }.getOrElse { error("考试“${exam.title}”开始时间不正确") }
            val end = runCatching { LocalTime.parse(exam.endTime) }.getOrElse { error("考试“${exam.title}”结束时间不正确") }
            require(end > start) { "考试“${exam.title}”结束时间必须晚于开始时间" }
        }

        val todoIds = courseTodos.map { it.id }
        require(todoIds.size == todoIds.toSet().size) { "备份中有重复的课程待办" }
        courseTodos.forEach { todo ->
            require(todo.courseId in idSet) { "备份中有课程待办对应不到课程：${todo.title}" }
            require(todo.title.isNotBlank()) { "备份中有空标题的课程待办" }
            if (todo.dueDate.isNotBlank()) {
                runCatching { LocalDate.parse(todo.dueDate) }
                    .getOrElse { error("备份中课程待办截止日期格式不正确：${todo.dueDate}") }
            }
        }
    }

    fun validate(backup: BackupData) {
        require(backup.schemaVersion in 1..7) { "不支持这个备份版本" }
        validateScheduleBundle(
            settings = backup.settings,
            courses = backup.courses,
            sessions = backup.sessions,
            dayOverrides = backup.dayOverrides,
            sessionExceptions = backup.sessionExceptions,
            exams = backup.exams,
            courseTodos = backup.courseTodos
        )

        val gradeIds = backup.grades.map { it.id }
        require(gradeIds.size == gradeIds.toSet().size) { "备份中有重复的成绩编号" }
        backup.grades.forEach { g ->
            require(g.name.isNotBlank()) { "备份中有空成绩课程名" }
            require(g.credit >= 0.0 && g.gradePoint >= 0.0) { "成绩“${g.name}”学分或绩点不能为负数" }
        }

        val cardIds = backup.cardRecords.map { it.id }
        require(cardIds.size == cardIds.toSet().size) { "备份中有重复的一卡通流水编号" }
        backup.cardRecords.forEach { rec ->
            require(rec.title.isNotBlank() && rec.amount >= 0.0) { "一卡通流水记录无效" }
            runCatching { LocalDateTime.parse(rec.occurredAt) }.getOrElse { error("一卡通流水时间格式不正确") }
        }

        val readingIds = backup.electricityReadings.map { it.id }
        require(readingIds.size == readingIds.toSet().size) { "备份中有重复的电费记录编号" }
        backup.electricityReadings.forEach { r ->
            require(r.remainingKwh >= 0.0 && r.remainingYuan >= 0.0) { "电费记录不能为负数" }
            runCatching { LocalDateTime.parse(r.recordedAt) }.getOrElse { error("电费记录时间格式不正确") }
        }

        backup.campusProfile?.let { profile ->
            require(profile.cardBalance >= 0.0 && profile.pricePerKwh > 0.0 && profile.lowElectricityKwh >= 0.0) {
                "校园卡余额、电费单价或预警阈值不正确"
            }
        }

        val archivedIds = backup.archivedSemesters.map { it.id }
        require(archivedIds.size == archivedIds.toSet().size) { "备份中有重复的历史学期编号" }
        backup.archivedSemesters.forEach { archive ->
            require(archive.name.isNotBlank()) { "备份中有空名称的历史学期" }
            val archiveMonday = runCatching { LocalDate.parse(archive.firstWeekMonday) }.getOrElse {
                error("历史学期“${archive.name}”首周日期格式不正确")
            }
            require(archiveMonday.dayOfWeek == DayOfWeek.MONDAY) { "历史学期“${archive.name}”第一天必须是周一" }
            require(archive.totalWeeks in 1..60 && archive.courseCount >= 0) { "历史学期“${archive.name}”周数或课程数无效" }
            decodeArchivePayload(archive.snapshotJson)
        }

        backup.secondClassConfig?.let { cfg ->
            require(cfg.rubric.totalTargetScaled >= 0) { "第二课堂总目标学分不能为负数" }
            cfg.rubric.categories.forEach { cat ->
                require(cat.targetScaled >= 0 && cat.capScaled >= 0) { "第二课堂大类目标或上限不能为负数" }
                cat.subItems.forEach { sub ->
                    require(sub.floorScaled >= 0 && sub.capScaled >= 0) { "第二课堂子项底线或上限不能为负数" }
                }
            }
        }

        backup.secondClassRecords?.let { records ->
            val recIds = records.map { it.id }
            require(recIds.size == recIds.toSet().size) { "备份中有重复的第二课堂记录编号" }
            records.forEach { rec ->
                require(rec.title.isNotBlank()) { "备份中有空标题的第二课堂记录" }
                require(rec.creditsScaled >= 0) { "第二课堂记录“${rec.title}”学分不能为负数" }
            }
        }

        backup.campusActivities?.let { activities ->
            val actIds = activities.map { it.id }
            require(actIds.size == actIds.toSet().size) { "备份中有重复的校园活动编号" }
            activities.forEach { act ->
                require(act.title.isNotBlank()) { "备份中有空标题的校园活动" }
                require(act.expectedCreditsScaled >= 0) { "校园活动“${act.title}”预计学分不能为负数" }
                val dateText = act.date?.trim().orEmpty()
                if (dateText.isNotBlank()) {
                    runCatching { LocalDate.parse(dateText) }.getOrElse {
                        error("校园活动“${act.title}”日期格式不正确")
                    }
                }
                val startText = act.startTime?.trim().orEmpty()
                val endText = act.endTime?.trim().orEmpty()
                val startParsed = if (startText.isNotBlank()) {
                    runCatching { LocalTime.parse(startText) }.getOrElse {
                        error("校园活动“${act.title}”开始时间格式不正确")
                    }
                } else null
                val endParsed = if (endText.isNotBlank()) {
                    runCatching { LocalTime.parse(endText) }.getOrElse {
                        error("校园活动“${act.title}”结束时间格式不正确")
                    }
                } else null
                if (startParsed != null && endParsed != null) {
                    require(endParsed > startParsed) { "校园活动“${act.title}”结束时间必须晚于开始时间" }
                }
            }
        }
    }
}

/** A retry must not be presented as a first import after the Room transaction committed. */
internal class BackupAppliedWithWarning(message: String) : IllegalStateException(message)

class ScheduleRepository(
    private val context: Context,
    private val dao: ScheduleDao,
    private val settingsStore: SettingsStore,
    private val afterRestore: (suspend () -> Unit)? = null,
    private val onDataChanged: suspend () -> Unit = {}
) {
    val courses: Flow<List<CourseEntity>> = dao.observeCourses()
    val sessions: Flow<List<SessionEntity>> = dao.observeSessions()
    val dayOverrides: Flow<List<DayOverrideEntity>> = dao.observeDayOverrides()
    val sessionExceptions: Flow<List<SessionExceptionEntity>> = dao.observeSessionExceptions()
    val exams: Flow<List<ExamEntity>> = dao.observeExams()
    val grades: Flow<List<GradeEntity>> = dao.observeGrades()
    val cardRecords: Flow<List<CardRecordEntity>> = dao.observeCardRecords()
    val electricityReadings: Flow<List<ElectricityReadingEntity>> = dao.observeElectricityReadings()
    val courseTodos: Flow<List<CourseTodoEntity>> = dao.observeCourseTodos()
    val settings: Flow<SemesterSettings> = combine(dao.observeAppConfig(), settingsStore.settings) { config, fallback ->
        config?.let { BackupCodec.decodeSemesterSettings(it.semesterSettingsJson) } ?: fallback
    }
    val reminderSettings: Flow<ReminderSettings> = settingsStore.reminderSettings
    val campusProfile: Flow<CampusProfile> = combine(dao.observeAppConfig(), settingsStore.campusProfile) { config, fallback ->
        config?.let { BackupCodec.decodeCampusProfile(it.campusProfileJson) } ?: fallback
    }
    val appearanceSettings: Flow<AppearanceSettings> = settingsStore.appearanceSettings
    val archivedSemesters: Flow<List<ArchivedSemesterEntity>> = dao.observeArchivedSemesters()
    val secondClassConfig: Flow<SecondClassConfig> = dao.observeSecondClassConfig().map { entity ->
        entity?.let { BackupCodec.decodeSecondClassConfig(it.configJson) } ?: SecondClassConfig()
    }
    val secondClassRecords: Flow<List<SecondClassRecordEntity>> = dao.observeSecondClassRecords()
    val campusActivities: Flow<List<CampusActivityEntity>> = dao.observeCampusActivities()

    private val writeMutex = Mutex()
    private val portalRooms = PortalRoomGuard()

    private suspend fun readSecondClassConfigLocked(): SecondClassConfig =
        dao.getSecondClassConfigOnce()?.let { BackupCodec.decodeSecondClassConfig(it.configJson) }
            ?: SecondClassConfig()

    suspend fun readSecondClassSyncEpoch(): Long = writeMutex.withLock {
        readSecondClassConfigLocked().syncEpoch
    }

    suspend fun saveSecondClassRubric(rubric: SecondClassRubric) {
        writeMutex.withLock {
            val current = readSecondClassConfigLocked()
            dao.upsertSecondClassConfig(BackupCodec.encodeSecondClassConfig(current.copy(rubric = rubric)))
        }
        onDataChanged()
    }

    enum class SecondClassSyncRejectReason {
        STALE_EPOCH,
        UNIDENTIFIED_ACCOUNT,
        UNBOUND_LOCAL_DATA,
        CONFLICTING_ACCOUNT_IN_BATCH,
        INCOMPLETE_ACCOUNT_SWITCH
    }

    /** Single-use, in memory only. Confirmation belongs to this response and the rows shown to the user. */
    class UnboundSecondClassConfirmation internal constructor(
        val parsed: ParsedSecondClassAll,
        val expectedSyncEpoch: Long,
        private val oldSummary: SecondClassSummarySnapshot?,
        private val oldRecords: Set<SecondClassRecordEntity>,
        private val oldActivities: Set<CampusActivityEntity>
    ) {
        val recordCount get() = oldRecords.size
        val activityCount get() = oldActivities.size
        @Volatile internal var cancelled = false
            private set
        private var consumed = false

        fun cancel() { cancelled = true }

        @Synchronized
        internal fun consume(
            response: ParsedSecondClassAll,
            current: SecondClassConfig,
            records: Set<SecondClassRecordEntity>,
            activities: Set<CampusActivityEntity>
        ): Boolean {
            if (cancelled || consumed) return false
            consumed = true
            return response === parsed && expectedSyncEpoch == current.syncEpoch &&
                oldSummary == current.summary && oldRecords == records && oldActivities == activities
        }

        override fun toString() = "UnboundSecondClassConfirmation"
    }

    internal class SecondClassWritePlan(
        val config: SecondClassConfig,
        val rejected: SecondClassSyncRejectReason? = null,
        val confirmationRequired: UnboundSecondClassConfirmation? = null,
        val switchedAccount: Boolean = false,
        val clearXgData: Boolean = false
    )

    data class SecondClassRecordsMergeOutcome(
        val addedCount: Int,
        val updatedCount: Int,
        val linkedEstimateCount: Int,
        val status: SecondClassSyncStatus
    )

    data class AppliedActivitiesMergeOutcome(
        val addedCount: Int,
        val updatedCount: Int,
        val rescheduledCount: Int,
        val cancelledCount: Int,
        val detailEnrichedCount: Int,
        val status: SecondClassSyncStatus
    )

    data class SecondClassBatchSyncOutcome(
        val rejected: SecondClassSyncRejectReason? = null,
        val switchedAccount: Boolean = false,
        val summaryApplied: Boolean = false,
        val recordsOutcome: SecondClassRecordsMergeOutcome? = null,
        val activitiesOutcome: AppliedActivitiesMergeOutcome? = null
    )

    suspend fun applySecondClassAllSync(
        parsed: ParsedSecondClassAll,
        expectedSyncEpoch: Long,
        confirmation: UnboundSecondClassConfirmation? = null,
        onConfirmationRequired: ((UnboundSecondClassConfirmation) -> Unit)? = null
    ): SecondClassBatchSyncOutcome {
        val outcome = writeMutex.withLock {
            val currentCfg = readSecondClassConfigLocked()
            val existingRecordsAll = dao.getSecondClassRecordsOnce()
            val existingActivitiesAll = dao.getCampusActivitiesOnce()
            val plan = planSecondClassWrite(currentCfg, existingRecordsAll, existingActivitiesAll,
                parsed, expectedSyncEpoch, confirmation)
            if (plan.rejected != null) {
                currentCoroutineContext().ensureActive()
                plan.confirmationRequired?.let { onConfirmationRequired?.invoke(it) }
                return@withLock SecondClassBatchSyncOutcome(rejected = plan.rejected)
            }
            val clearXgData = plan.clearXgData
            val updatedConfigEntity = plan.config.takeIf { it != currentCfg }?.let(BackupCodec::encodeSecondClassConfig)
            val xgRecordIds = existingRecordsAll.filter { it.source == "xg" }.mapTo(mutableSetOf()) { it.id }
            val baseRecords = if (clearXgData) {
                existingRecordsAll.filter { it.source != "xg" }.map { rec ->
                    if (rec.linkedRecordId != null && rec.linkedRecordId in xgRecordIds) {
                        rec.copy(linkedRecordId = null)
                    } else {
                        rec
                    }
                }
            } else {
                existingRecordsAll
            }

            val recordsToUpsert = mutableListOf<SecondClassRecordEntity>()
            if (clearXgData) {
                baseRecords.filter { rec ->
                    val orig = existingRecordsAll.firstOrNull { it.id == rec.id }
                    orig != null && orig.linkedRecordId != rec.linkedRecordId
                }.let { recordsToUpsert += it }
            }

            val recordsParsed = parsed.records.data
            val recordsOutcome = if (recordsParsed != null) {
                val mergeResult = mergeSecondClassRecords(baseRecords, recordsParsed)
                recordsToUpsert += mergeResult.recordsToUpsert
                mergeResult.outcome
            } else {
                null
            }

            val baseActivities = if (clearXgData) {
                existingActivitiesAll.filter { it.source != "xg" }
            } else {
                existingActivitiesAll
            }

            val activitiesToUpsert = mutableListOf<CampusActivityEntity>()
            val activitiesParsed = parsed.activities.data
            val activitiesOutcome = if (activitiesParsed != null) {
                val bySchoolEventId = baseActivities
                    .filter { !it.schoolEventId.isNullOrBlank() }
                    .associateBy { it.schoolEventId!! }
                val unidentifiedXgByTitleCat = baseActivities
                    .filter { it.source == "xg" && it.schoolEventId.isNullOrBlank() }
                    .groupBy { "${it.title.trim()}|${it.category.name}" }

                var added = 0
                var updated = 0
                var rescheduled = 0
                var cancelled = 0
                var detailEnriched = 0

                for (incoming in activitiesParsed.activities) {
                    // Distinct known schoolEventIds are NEVER merged across different IDs even if titles match.
                    val existingMatch = if (!incoming.schoolEventId.isNullOrBlank()) {
                        bySchoolEventId[incoming.schoolEventId]
                    } else {
                        unidentifiedXgByTitleCat["${incoming.title.trim()}|${incoming.category.name}"]?.singleOrNull()
                    }
                    if (existingMatch == null) {
                        added++
                        if (SecondClassLogic.parseActivityWindow(incoming) != null) {
                            detailEnriched++
                        }
                        activitiesToUpsert += incoming
                    } else {
                        updated++
                        val update = SecondClassLogic.mergeSyncedActivity(existingMatch, incoming)
                        if (update.timeAdded) detailEnriched++
                        if (update.timeChanged) rescheduled++
                        if (update.activity.schoolStatus == CampusActivityStatus.CANCELLED &&
                            existingMatch.schoolStatus != CampusActivityStatus.CANCELLED
                        ) {
                            cancelled++
                        }
                        activitiesToUpsert += update.activity
                    }
                }
                AppliedActivitiesMergeOutcome(
                    addedCount = added,
                    updatedCount = updated,
                    rescheduledCount = rescheduled,
                    cancelledCount = cancelled,
                    detailEnrichedCount = detailEnriched,
                    status = activitiesParsed.status
                )
            } else {
                null
            }

            if (clearXgData || updatedConfigEntity != null || recordsToUpsert.isNotEmpty() || activitiesToUpsert.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                if (confirmation?.cancelled == true) {
                    return@withLock SecondClassBatchSyncOutcome(rejected = SecondClassSyncRejectReason.STALE_EPOCH)
                }
                dao.applySecondClassBatchSync(
                    clearXgRecords = clearXgData,
                    clearXgActivities = clearXgData,
                    config = updatedConfigEntity,
                    recordsToUpsert = recordsToUpsert,
                    activitiesToUpsert = activitiesToUpsert
                )
            }

            SecondClassBatchSyncOutcome(
                rejected = null,
                switchedAccount = plan.switchedAccount,
                summaryApplied = parsed.summary.data != null,
                recordsOutcome = recordsOutcome,
                activitiesOutcome = activitiesOutcome
            )
        }
        if (outcome.rejected == null) onDataChanged()
        return outcome
    }

    suspend fun applySecondClassSummarySync(
        snapshot: SecondClassSummarySnapshot,
        expectedSyncEpoch: Long
    ): SecondClassBatchSyncOutcome {
        return applySecondClassAllSync(
            parsed = ParsedSecondClassAll(
                studentId = snapshot.ownerStudentId,
                summary = SectionSyncOutcome(SecondClassSyncStatus.COMPLETE, data = snapshot),
                records = SectionSyncOutcome(SecondClassSyncStatus.FAILED),
                activities = SectionSyncOutcome(SecondClassSyncStatus.FAILED)
            ),
            expectedSyncEpoch = expectedSyncEpoch
        )
    }

    suspend fun mergeSecondClassRecordsSync(
        parsed: ParsedSecondClassRecords,
        expectedSyncEpoch: Long
    ): SecondClassBatchSyncOutcome {
        return applySecondClassAllSync(
            parsed = ParsedSecondClassAll(
                studentId = parsed.studentId,
                summary = SectionSyncOutcome(SecondClassSyncStatus.FAILED),
                records = SectionSyncOutcome(parsed.status, data = parsed),
                activities = SectionSyncOutcome(SecondClassSyncStatus.FAILED)
            ),
            expectedSyncEpoch = expectedSyncEpoch
        )
    }

    suspend fun mergeAppliedActivitiesSync(
        parsed: ParsedAppliedActivities,
        expectedSyncEpoch: Long
    ): SecondClassBatchSyncOutcome {
        return applySecondClassAllSync(
            parsed = ParsedSecondClassAll(
                studentId = parsed.studentId,
                summary = SectionSyncOutcome(SecondClassSyncStatus.FAILED),
                records = SectionSyncOutcome(SecondClassSyncStatus.FAILED),
                activities = SectionSyncOutcome(parsed.status, data = parsed)
            ),
            expectedSyncEpoch = expectedSyncEpoch
        )
    }

    suspend fun saveSecondClassRecord(record: SecondClassRecordEntity) {
        writeMutex.withLock {
            dao.upsertSecondClassRecord(record)
        }
        onDataChanged()
    }

    suspend fun deleteSecondClassRecord(id: String) {
        writeMutex.withLock {
            dao.deleteSecondClassRecordAndUnlink(id)
        }
        onDataChanged()
    }

    suspend fun saveCampusActivity(activity: CampusActivityEntity) {
        writeMutex.withLock {
            dao.upsertCampusActivity(activity)
        }
        onDataChanged()
    }

    suspend fun deleteCampusActivity(id: String) {
        writeMutex.withLock {
            dao.deleteCampusActivity(id)
        }
        onDataChanged()
    }

    private suspend fun ensureConfigLocked() = ensureConfigLocked(dao.getAppConfigOnce())

    private suspend fun ensureConfigLocked(existing: AppConfigEntity?): Pair<SemesterSettings, CampusProfile> {
        if (existing != null) {
            val decodedSettings = BackupCodec.decodeSemesterSettings(existing.semesterSettingsJson)
            val decodedProfile = BackupCodec.decodeCampusProfile(existing.campusProfileJson)
            if (decodedSettings != null && decodedProfile != null) {
                return decodedSettings to decodedProfile
            }
        }
        val maxUsedPeriod = dao.getSessionsOnce().maxOfOrNull { it.endPeriod } ?: 0
        settingsStore.migrateSit2026DefaultsIfNeeded(maxUsedPeriod)
        val initialSettings = settingsStore.settings.first()
        val initialProfile = settingsStore.campusProfile.first()
        dao.upsertAppConfig(BackupCodec.encodeAppConfig(initialSettings, initialProfile))
        return initialSettings to initialProfile
    }

    suspend fun currentSettings(): SemesterSettings {
        dao.getAppConfigOnce()?.let { existing ->
            BackupCodec.decodeSemesterSettings(existing.semesterSettingsJson)?.let { return it }
        }
        return writeMutex.withLock { ensureConfigLocked().first }
    }

    suspend fun currentCampusProfile(): CampusProfile {
        dao.getAppConfigOnce()?.let { existing ->
            BackupCodec.decodeCampusProfile(existing.campusProfileJson)?.let { return it }
        }
        return writeMutex.withLock { ensureConfigLocked().second }
    }

    suspend fun currentAppearanceSettings(): AppearanceSettings = settingsStore.appearanceSettings.first()

    suspend fun ensureSampleData(allowSampleSeed: Boolean = BuildConfig.DEBUG) {
        var changed = false
        writeMutex.withLock {
            val seeded = settingsStore.wasSeeded()
            if (!seeded && dao.courseCount() == 0) {
                if (allowSampleSeed) {
                    val sample = SampleData.create()
                    val (_, existingProfile) = ensureConfigLocked()
                    dao.replaceScheduleAndConfig(
                        sample.courses,
                        sample.sessions,
                        BackupCodec.encodeAppConfig(sample.settings, existingProfile)
                    )
                    settingsStore.markSeeded()
                    changed = true
                } else {
                    ensureConfigLocked()
                    settingsStore.markSeeded()
                }
            } else {
                val existing = dao.getAppConfigOnce()
                ensureConfigLocked(existing)
                if (!seeded) settingsStore.markSeeded()
                if (existing == null) changed = true
            }
        }
        if (changed) onDataChanged()
    }

    suspend fun saveCourse(course: CourseEntity, sessions: List<SessionEntity>) {
        writeMutex.withLock {
            dao.saveCourse(course, sessions)
            settingsStore.markSeeded()
        }
        onDataChanged()
    }

    suspend fun deleteCourse(id: String) {
        writeMutex.withLock {
            dao.deleteCourse(id)
        }
        onDataChanged()
    }

    suspend fun saveDayOverride(item: DayOverrideEntity) {
        writeMutex.withLock {
            dao.upsertDayOverride(item)
        }
        onDataChanged()
    }

    internal suspend fun commitDayOverrides(change: DayOverrideChange) {
        writeMutex.withLock {
            change.checkCurrent(ensureConfigLocked().first, dao.getDayOverridesOnce())
            dao.applyDayOverrides(change.rows, change.movedFrom)
        }
        onDataChanged()
    }

    suspend fun saveDayOverrides(items: List<DayOverrideEntity>) {
        writeMutex.withLock {
            dao.upsertDayOverrides(items)
        }
        onDataChanged()
    }

    suspend fun deleteDayOverride(date: String) {
        writeMutex.withLock {
            dao.deleteDayOverride(date)
        }
        onDataChanged()
    }

    suspend fun saveSessionException(item: SessionExceptionEntity) {
        writeMutex.withLock {
            dao.upsertSessionException(item)
        }
        onDataChanged()
    }

    // A second edit can arrive before Room has emitted the updated UI snapshot.
    internal suspend fun updateSessionException(
        date: String, sessionId: String, change: (SessionExceptionEntity) -> SessionExceptionEntity
    ) {
        writeMutex.withLock {
            val current = dao.getSessionException(date, sessionId)
            val next = change(current ?: SessionExceptionEntity(date, sessionId))
            require(next.date == date && next.sessionId == sessionId)
            if (!next.cancelled && next.overrideLocation.isBlank()) {
                if (current == null) return
                dao.deleteSessionException(date, sessionId)
            } else {
                if (current == next) return
                dao.upsertSessionException(next)
            }
        }
        onDataChanged()
    }

    internal suspend fun changeSessionLocation(date: String, sessionId: String, expected: String, value: String) {
        val next = value.trim()
        updateSessionException(date, sessionId) { current ->
            require(current.overrideLocation == expected || current.overrideLocation == next) {
                "这节课的教室已变化，请关闭后重新核对"
            }
            current.copy(overrideLocation = next)
        }
    }

    internal suspend fun restoreSessionException(expected: SessionExceptionEntity) {
        writeMutex.withLock {
            require(dao.getSessionException(expected.date, expected.sessionId) == expected) {
                "单次调整已变化，请核对后再恢复"
            }
            dao.deleteSessionException(expected.date, expected.sessionId)
        }
        onDataChanged()
    }

    suspend fun deleteSessionException(date: String, sessionId: String) {
        writeMutex.withLock {
            dao.deleteSessionException(date, sessionId)
        }
        onDataChanged()
    }

    suspend fun saveExam(exam: ExamEntity) {
        writeMutex.withLock {
            dao.upsertExam(exam)
        }
        onDataChanged()
    }

    suspend fun importPortalExams(
        imported: List<ExamEntity>,
        pendingExamSnapshot: List<String>? = null
    ): CampusLogic.PortalExamMergeResult {
        var scheduledExamsChanged = false
        try {
            return writeMutex.withLock {
                val existing = dao.getExamsOnce()
                val res = CampusLogic.mergePortalExams(existing, imported)
                val snapshot = pendingExamSnapshot?.takeUnless { res.hasDuplicateRows(imported.size) }
                val titles = snapshot ?: settingsStore.pendingExamTitles.first()
                // Reject a cancelled response before committing. Once started, finish this batch
                // even if the WebView stops. No new requests are started in this section.
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    if (res.toUpsert.isNotEmpty()) {
                        dao.upsertExams(res.toUpsert)
                        scheduledExamsChanged = true
                    }
                    if (snapshot != null) settingsStore.savePendingExamTitles(snapshot)
                }
                val scheduled = (existing + res.toUpsert).associateBy { it.id }.values.toList()
                res.copy(pendingDisplay = CampusLogic.pendingExamDisplay(scheduled, titles))
            }
        } finally {
            // A failed cache write must not suppress reminders for exams already committed to Room.
            if (scheduledExamsChanged) withContext(NonCancellable) { onDataChanged() }
        }
    }

    suspend fun importPortalGrades(imported: List<GradeEntity>): CampusLogic.PortalGradeMergeResult =
        writeMutex.withLock {
            val result = CampusLogic.planPortalGrades(dao.getGradesOnce(), imported)
            if (result.toUpsert.isNotEmpty()) dao.upsertGrades(result.toUpsert)
            result
        }

    suspend fun saveExams(exams: List<ExamEntity>) {
        writeMutex.withLock {
            dao.upsertExams(exams)
        }
        onDataChanged()
    }

    suspend fun deleteExam(id: String) {
        writeMutex.withLock {
            dao.deleteExam(id)
        }
        onDataChanged()
    }

    suspend fun saveGrade(grade: GradeEntity) {
        writeMutex.withLock {
            dao.upsertGrade(grade)
        }
    }

    suspend fun saveGrades(grades: List<GradeEntity>) {
        writeMutex.withLock {
            dao.upsertGrades(grades)
        }
    }

    suspend fun setGradeIncludedInGpa(id: String, included: Boolean) {
        writeMutex.withLock { dao.setGradeIncludedInGpa(id, included) }
    }

    suspend fun deleteGrade(id: String) {
        writeMutex.withLock {
            dao.deleteGrade(id)
        }
    }

    suspend fun saveGpaScale(scale: GpaScale) {
        writeMutex.withLock {
            val (settings, current) = ensureConfigLocked()
            if (current.gpaScale == scale) return
            dao.upsertAppConfig(BackupCodec.encodeAppConfig(settings, current.copy(gpaScale = scale)))
        }
        onDataChanged()
    }

    suspend fun saveCampusProfile(profile: CampusProfile, original: CampusProfile? = null) {
        writeMutex.withLock {
            val (curSettings, storedProfile) = ensureConfigLocked()
            val currentSession = settingsStore.readEcardSession()
            val resolution = CampusLogic.resolveManualProfileSave(
                stored = storedProfile,
                incoming = profile,
                sessionStudentId = currentSession.studentId,
                sessionRoomStudentId = currentSession.roomStudentId,
                original = original
            )
            val encoded = BackupCodec.encodeAppConfig(curSettings, resolution.profile)
            if (resolution.clearEcardAccountData) {
                dao.commitCampusChanges(
                    cardRecords = emptyList(),
                    electricityReading = null,
                    config = encoded,
                    clearPreviousAccount = true
                )
            } else {
                dao.upsertAppConfig(encoded)
            }
            if (resolution.clearEcardSession) {
                withContext(NonCancellable) {
                    portalRooms.rememberClearedRoom(currentSession)
                    settingsStore.clearEcardSession(clearRoomBinding = true)
                    EcardPaymentCodeClient.clearCachedToken()
                }
            }
        }
        onDataChanged()
    }

    /** Records a card transaction and updates [CampusProfile.cardBalance] atomically. */
    suspend fun recordCardTransaction(
        type: CardRecordType,
        title: String,
        amount: Double,
        occurredAt: String
    ): Double {
        val nextBalance = writeMutex.withLock {
            val (curSettings, current) = ensureConfigLocked()
            val delta = when (type) {
                CardRecordType.TOPUP -> amount
                CardRecordType.EXPENSE, CardRecordType.ELECTRICITY -> -amount
            }
            val nextBal = round2((current.cardBalance + delta).coerceAtLeast(0.0))
            val record = CardRecordEntity(
                type = type,
                title = title,
                amount = amount,
                balanceAfter = nextBal,
                occurredAt = occurredAt
            )
            dao.commitCampusChanges(
                cardRecords = listOf(record),
                electricityReading = null,
                config = BackupCodec.encodeAppConfig(
                    curSettings,
                    current.copy(cardBalance = nextBal, cardLastUpdated = occurredAt)
                )
            )
            nextBal
        }
        onDataChanged()
        return nextBalance
    }

    suspend fun deleteCardRecord(id: String) {
        writeMutex.withLock {
            dao.deleteCardRecord(id)
        }
        onDataChanged()
    }

    /** Deducts [amountYuan] from campus card and credits equivalent kWh onto dorm electricity balance. */
    suspend fun recordPaidElectricity(
        amountYuan: Double,
        occurredAt: String
    ): Pair<Double, ElectricityReadingEntity> {
        val result = writeMutex.withLock {
            val (curSettings, current) = ensureConfigLocked()
            val safePrice = current.pricePerKwh.takeIf { it > 0.0 } ?: 0.60
            val nextBalance = round2((current.cardBalance - amountYuan).coerceAtLeast(0.0))
            val session = settingsStore.readEcardSession()
            val profileOwner = current.studentId.trim()
            val roomOwner = session.roomStudentId.trim().ifBlank { session.studentId.trim() }
            val boundRoomName = session.boundRoomName.trim().takeIf {
                session.boundRoomJson.isNotBlank() && (profileOwner.isBlank() || roomOwner.isBlank() || roomOwner == profileOwner)
            }.orEmpty()
            val roomLabel = boundRoomName.ifBlank { current.dormRoomLabel.trim() }.ifBlank { "默认宿舍" }
            val record = CardRecordEntity(
                type = CardRecordType.ELECTRICITY,
                title = "${roomLabel}交电费",
                amount = amountYuan,
                balanceAfter = nextBalance,
                occurredAt = occurredAt
            )
            val latest = dao.getElectricityReadingsOnce().firstOrNull { it.roomLabel.trim() == roomLabel }
            val addedKwh = amountYuan / safePrice
            val newYuan = round2((latest?.remainingYuan ?: 0.0) + amountYuan)
            val newKwh = round2((latest?.remainingKwh ?: 0.0) + addedKwh)
            val reading = ElectricityReadingEntity(
                id = UUID.randomUUID().toString(),
                roomLabel = roomLabel,
                remainingKwh = newKwh,
                remainingYuan = newYuan,
                recordedAt = occurredAt,
                note = "补记已缴电费 +${String.format(Locale.US, "%.2f", amountYuan)}元"
            )
            dao.commitCampusChanges(
                cardRecords = listOf(record),
                electricityReading = reading,
                config = BackupCodec.encodeAppConfig(
                    curSettings,
                    current.copy(cardBalance = nextBalance, cardLastUpdated = occurredAt)
                )
            )
            nextBalance to reading
        }
        onDataChanged()
        return result
    }

    suspend fun saveElectricityReading(reading: ElectricityReadingEntity) {
        writeMutex.withLock {
            dao.upsertElectricityReading(reading)
        }
        onDataChanged()
    }

    suspend fun deleteElectricityReading(id: String) {
        writeMutex.withLock {
            dao.deleteElectricityReading(id)
        }
        onDataChanged()
    }

    data class EcardSyncOutcome(
        val updatedBalance: Double?,
        val addedRecords: Int,
        val totalSyncedCandidates: Int,
        val syncedElectricityKwh: Double? = null,
        val electricityRoomLabel: String? = null,
        val triggeredLowElecAlert: Boolean = false,
        val accountSwitched: Boolean = false,
        val electricityWriteRejected: Boolean = false
    ) {
        fun appliedSections(reported: EcardSyncSections): EcardSyncSections =
            CampusLogic.appliedEcardSections(reported, syncedElectricityKwh)
    }

    class StaleEcardSessionException : IllegalStateException("Ecard session changed before sync completed")

    data class CommitEcardSessionResult(
        val committed: Boolean,
        val switchedFrom: String?
    )

    data class SecondClassRecordsMergeResult(
        val recordsToUpsert: List<SecondClassRecordEntity>,
        val outcome: SecondClassRecordsMergeOutcome
    )

    companion object {
        const val MAX_BACKUP_CHARS = 4_000_000

        internal fun planSecondClassWrite(
            current: SecondClassConfig,
            records: List<SecondClassRecordEntity>,
            activities: List<CampusActivityEntity>,
            parsed: ParsedSecondClassAll,
            expectedSyncEpoch: Long,
            confirmation: UnboundSecondClassConfirmation? = null
        ): SecondClassWritePlan {
            fun reject(reason: SecondClassSyncRejectReason) = SecondClassWritePlan(current, rejected = reason)
            if (current.syncEpoch != expectedSyncEpoch) return reject(SecondClassSyncRejectReason.STALE_EPOCH)
            val summary = parsed.summary.data
            val ids = listOfNotNull(parsed.studentId, summary?.ownerStudentId,
                parsed.records.data?.studentId, parsed.activities.data?.studentId)
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (ids.size > 1) return reject(SecondClassSyncRejectReason.CONFLICTING_ACCOUNT_IN_BATCH)
            val owner = ids.singleOrNull()?.takeIf(SitPortalParser::isSecondClassStudentId)
                ?: return reject(SecondClassSyncRejectReason.UNIDENTIFIED_ACCOUNT)
            val previousOwner = current.summary?.ownerStudentId?.trim().orEmpty()
            val firstBinding = !SitPortalParser.isSecondClassStudentId(previousOwner)
            val switched = !firstBinding && owner != previousOwner
            // A timed-out shell can still show a new owner. A partial page with no
            // rows confirms neither an empty list nor data worth switching to.
            if (switched && summary == null) {
                val hasRecords = parsed.records.data?.let {
                    it.records.isNotEmpty() || it.status == SecondClassSyncStatus.EMPTY
                } == true
                val hasActivities = parsed.activities.data?.let {
                    it.activities.isNotEmpty() || it.status == SecondClassSyncStatus.EMPTY
                } == true
                if (!hasRecords && !hasActivities) return reject(SecondClassSyncRejectReason.INCOMPLETE_ACCOUNT_SWITCH)
            }
            if (firstBinding) {
                val schoolRecords = records.filterTo(hashSetOf()) { it.source == "xg" }
                val schoolActivities = activities.filterTo(hashSetOf()) { it.source == "xg" }
                val hasUnboundRows = schoolRecords.isNotEmpty() || schoolActivities.isNotEmpty()
                val trustedSummary = parsed.summary.status == SecondClassSyncStatus.COMPLETE &&
                    summary?.ownerStudentId?.trim() == owner
                val incomingRecords = parsed.records.data
                val incomingActivities = parsed.activities.data
                val complete = trustedSummary && incomingRecords != null && incomingActivities != null &&
                    parsed.records.status == incomingRecords.status && parsed.activities.status == incomingActivities.status &&
                    incomingRecords.status == completeListStatus(incomingRecords.records) &&
                    incomingActivities.status == completeListStatus(incomingActivities.activities) &&
                    (incomingRecords.reportedTotal == null || incomingRecords.reportedTotal == incomingRecords.records.size)
                if (confirmation != null) {
                    if (!hasUnboundRows || !complete ||
                        !confirmation.consume(parsed, current, schoolRecords, schoolActivities)
                    ) return reject(SecondClassSyncRejectReason.STALE_EPOCH)
                } else if (hasUnboundRows || (current.summary != null && !trustedSummary)) {
                    val token = if (complete) UnboundSecondClassConfirmation(
                        parsed, expectedSyncEpoch, current.summary, schoolRecords, schoolActivities
                    ) else null
                    return SecondClassWritePlan(current, SecondClassSyncRejectReason.UNBOUND_LOCAL_DATA, token)
                }
            } else if (confirmation != null) {
                return reject(SecondClassSyncRejectReason.STALE_EPOCH)
            }
            // Never attach a new account to the previous account's scores or unowned legacy scores.
            val nextSummary = summary?.copy(ownerStudentId = owner)
                ?: if (firstBinding || switched) SecondClassSummarySnapshot(ownerStudentId = owner) else current.summary
            val nextEpoch = if (firstBinding || switched) current.syncEpoch + 1L else current.syncEpoch
            return SecondClassWritePlan(
                config = current.copy(summary = nextSummary, syncEpoch = nextEpoch),
                switchedAccount = switched,
                clearXgData = switched || confirmation != null
            )
        }

        private fun completeListStatus(rows: List<*>) =
            if (rows.isEmpty()) SecondClassSyncStatus.EMPTY else SecondClassSyncStatus.COMPLETE

        internal fun mergeSecondClassRecords(
            baseRecords: List<SecondClassRecordEntity>,
            recordsParsed: ParsedSecondClassRecords
        ): SecondClassRecordsMergeResult {
            fun contentHashKey(rec: SecondClassRecordEntity): String =
                SitPortalParser.fallbackSecondClassRecordSchoolId(
                    title = rec.title,
                    category = rec.category,
                    subCategory = rec.subCategory,
                    creditsScaled = rec.creditsScaled,
                    createdAt = rec.createdAt,
                    schoolYear = rec.schoolYear,
                    semester = rec.semester
                )

            val bySchoolId = baseRecords
                .filter { !it.schoolRecordId.isNullOrBlank() }
                .associateByTo(linkedMapOf()) { it.schoolRecordId!! }
            // Legacy versions stored hash-based schoolRecordId ("xg_rec_<hash>") when recordId was not read.
            // Allow at most one legacy hashed row to upgrade in-place when a real schoolRecordId matches its legacy hash.
            val legacyHashedByKey = baseRecords
                .filter { it.source == "xg" && it.schoolRecordId?.startsWith("xg_rec_") == true }
                .associateByTo(linkedMapOf()) { it.schoolRecordId!! }
            // If a real schoolRecordId is intermittently omitted in a later sync, allow reuse ONLY when
            // there is a single unambiguous same-account existing xg record with matching content hash.
            val realIdByContentKey = linkedMapOf<String, MutableList<SecondClassRecordEntity>>()
            for (rec in baseRecords) {
                val sid = rec.schoolRecordId?.trim().orEmpty()
                if (rec.source == "xg" && sid.isNotBlank() && !sid.startsWith("xg_rec_")) {
                    realIdByContentKey.getOrPut(contentHashKey(rec)) { mutableListOf() }.add(rec)
                }
            }
            val incomingRealIds = recordsParsed.records
                .mapNotNull { it.schoolRecordId?.trim()?.takeIf { sid -> sid.isNotBlank() && !sid.startsWith("xg_rec_") } }
                .toSet()

            fun consumeMatched(rec: SecondClassRecordEntity) {
                rec.schoolRecordId?.let { sid ->
                    bySchoolId.remove(sid)
                    legacyHashedByKey.remove(sid)
                }
                realIdByContentKey[contentHashKey(rec)]?.removeAll { it.id == rec.id }
            }

            val existingIds = baseRecords.mapTo(mutableSetOf()) { it.id }
            val usedTargetIds = mutableSetOf<String>()
            val unlinkedEstimates = baseRecords
                .filter { it.status == SecondClassRecordStatus.ESTIMATED && it.linkedRecordId == null }
                .toMutableList()

            fun allocateUniqueId(baseId: String): String {
                if (baseId !in usedTargetIds && baseId !in existingIds) return baseId
                var suffix = 2
                while ("${baseId}_$suffix" in usedTargetIds || "${baseId}_$suffix" in existingIds) {
                    suffix++
                }
                return "${baseId}_$suffix"
            }

            val recordsToUpsert = mutableListOf<SecondClassRecordEntity>()
            var added = 0
            var updated = 0
            var linked = 0
            for (incoming in recordsParsed.records) {
                val incomingSchoolId = incoming.schoolRecordId?.trim().orEmpty()
                val directMatch = incomingSchoolId.takeIf { it.isNotBlank() }?.let { bySchoolId[it] }
                val legacyMatch = if (directMatch == null && incomingSchoolId.isNotBlank() && !incomingSchoolId.startsWith("xg_rec_")) {
                    legacyHashedByKey[contentHashKey(incoming)]
                } else {
                    null
                }
                val uniqueContentMatch = if (directMatch == null && legacyMatch == null && incomingSchoolId.startsWith("xg_rec_")) {
                    val candidates = realIdByContentKey[incomingSchoolId]
                    val sole = candidates?.singleOrNull()
                    if (sole != null && sole.schoolRecordId !in incomingRealIds) sole else null
                } else {
                    null
                }
                val match = directMatch ?: legacyMatch ?: uniqueContentMatch
                if (match != null) {
                    consumeMatched(match)
                }
                val merged = if (match != null && usedTargetIds.add(match.id)) {
                    updated++
                    if (uniqueContentMatch != null) {
                        incoming.copy(id = match.id, schoolRecordId = match.schoolRecordId)
                    } else {
                        incoming.copy(id = match.id)
                    }
                } else {
                    val targetId = allocateUniqueId(incoming.id)
                    usedTargetIds.add(targetId)
                    added++
                    if (targetId == incoming.id) incoming else incoming.copy(id = targetId)
                }
                recordsToUpsert += merged

                val estIdx = unlinkedEstimates.indexOfFirst {
                    it.category == merged.category &&
                        it.title.trim().equals(merged.title.trim(), ignoreCase = true)
                }
                if (estIdx >= 0) {
                    val est = unlinkedEstimates.removeAt(estIdx)
                    recordsToUpsert += est.copy(linkedRecordId = merged.id)
                    linked++
                }
            }
            return SecondClassRecordsMergeResult(
                recordsToUpsert = recordsToUpsert,
                outcome = SecondClassRecordsMergeOutcome(added, updated, linked, recordsParsed.status)
            )
        }

        internal fun isWriteSessionValid(
            currentSession: EcardSessionCache,
            expectedAccessToken: String?,
            expectedSessionEpoch: Long?,
            incomingStudentId: String?
        ): Boolean {
            if (expectedAccessToken == null && expectedSessionEpoch == null) return true
            val activeToken = currentSession.accessToken.trim()
            if (expectedAccessToken != null) {
                val expectedToken = expectedAccessToken.trim()
                if (activeToken.isBlank() || activeToken != expectedToken) return false
            }
            if (expectedSessionEpoch != null && currentSession.sessionEpoch != expectedSessionEpoch) {
                return false
            }
            // Enforce active studentId match for direct-token requests; interactive WebView sync passes
            // expectedAccessToken = null so switching accounts in the same WebView session remains allowed
            // as long as sessionEpoch has not moved externally.
            if (expectedAccessToken != null) {
                val incomingId = incomingStudentId?.trim().orEmpty()
                val activeId = currentSession.studentId.trim()
                if (incomingId.isNotBlank() && activeId.isNotBlank() && activeId != incomingId) {
                    return false
                }
            }
            return true
        }

        internal fun isPortalEcardOwnershipConfirmed(
            existingOwner: String,
            incomingStudentId: String,
            currentAccessToken: String,
            incomingAuthToken: String?
        ): Boolean {
            if (existingOwner.isBlank() || incomingStudentId.isNotBlank()) return true
            val curToken = currentAccessToken.trim()
            val incToken = incomingAuthToken?.trim().orEmpty()
            return curToken.isNotBlank() && incToken.isNotBlank() && curToken == incToken
        }

        internal fun canPersistEcardSync(
            profileOwner: String, session: EcardSessionCache, studentId: String, token: String?
        ): Boolean {
            val owner = profileOwner.ifBlank { session.studentId.trim() }.ifBlank { session.roomStudentId.trim() }
            if (owner.isBlank() && studentId.isBlank()) return false
            return isPortalEcardOwnershipConfirmed(owner, studentId, session.accessToken, token)
        }

        internal fun isElectricityWriteValid(
            currentSession: EcardSessionCache,
            expectedRoomEpoch: Long?,
            expectedBoundRoomJson: String?
        ): Boolean {
            if (expectedRoomEpoch != null && currentSession.roomEpoch != expectedRoomEpoch) {
                return false
            }
            val expectedRoom = expectedBoundRoomJson?.trim()?.takeIf { it.isNotBlank() }
            if (expectedRoom != null) {
                val activeRoom = currentSession.boundRoomJson.trim()
                if (activeRoom.isBlank() || activeRoom != expectedRoom) return false
            }
            return true
        }
    }

    internal class PortalRoomGuard {
        // Accessed under writeMutex. No account or room identifiers are saved outside the session store.
        private var clearedRoom: List<String>? = null

        fun rememberClearedRoom(session: EcardSessionCache) {
            clearedRoom = SitPortalParser.roomIdentity(session.boundRoomJson)
        }

        fun accepts(
            session: EcardSessionCache,
            switched: Boolean,
            incomingRoom: String?,
            studentId: String,
            label: String,
            configuredLabel: String,
            visibleRoomMatches: Boolean = false,
            fromPortal: Boolean = true
        ): Boolean {
            if (switched) rememberClearedRoom(session)
            if (!fromPortal) return !switched
            val old = clearedRoom
            val bound = session.boundRoomJson.isNotBlank()
            if (!switched && old == null && (bound || session.roomEpoch == 0L)) return true
            val incoming = SitPortalParser.roomIdentity(incomingRoom)
            if (incoming.isEmpty() || incoming.first().isBlank()) return false
            if (!switched && bound && incoming == SitPortalParser.roomIdentity(session.boundRoomJson)) return true
            if (studentId.isBlank()) return false
            // Shared WebView storage can repeat the previous user's parameters even after logging in again.
            if (old != null && old.zip(incoming).any { (a, b) -> a.isNotBlank() && b.isNotBlank() && a != b }) {
                return true
            }
            // A cleared roomEpoch survives a restart even when the previous room is no longer in memory.
            return !switched && (visibleRoomMatches || (label.isNotBlank() && configuredLabel.trim() == label))
        }
    }

    /** Applies balance, deduplicated transaction bills, and optional dorm electricity from ecard.sit.edu.cn. */
    suspend fun applyEcardSync(
        balanceYuan: Double?,
        studentId: String?,
        records: List<CardRecordEntity>,
        syncedAt: String,
        electricityRoomLabel: String? = null,
        electricityRemainingKwh: Double? = null,
        sections: EcardSyncSections? = null,
        hasBoundRoomParams: Boolean? = null,
        expectedAccessToken: String? = null,
        expectedSessionEpoch: Long? = null,
        sessionAuthToken: String? = null,
        sessionBoundRoomJson: String? = null,
        expectedRoomEpoch: Long? = null,
        expectedBoundRoomJson: String? = null,
        clearAutoSyncPause: Boolean = false,
        visibleRoomMatches: Boolean = false
    ): EcardSyncOutcome {
        val outcome = writeMutex.withLock {
            val currentSession = settingsStore.readEcardSession()
            if (!isWriteSessionValid(currentSession, expectedAccessToken, expectedSessionEpoch, studentId)) {
                throw StaleEcardSessionException()
            }
            val cleanStudentId = studentId?.trim().orEmpty()
            val cleanRoom = electricityRoomLabel?.trim().orEmpty()
            val (curSettings, storedProfile) = ensureConfigLocked()
            val profileOwner = storedProfile.studentId.trim()
            // A delayed token can still be in DataStore if writing the new session failed after Room committed.
            if (profileOwner.isNotBlank()) {
                val sessionOwner = currentSession.studentId.trim().ifBlank { currentSession.roomStudentId.trim() }
                val conflictingSession = sessionOwner.isNotBlank() && sessionOwner != profileOwner
                val conflictingPayload = cleanStudentId.isNotBlank() && cleanStudentId != profileOwner
                if ((conflictingSession && (expectedAccessToken != null || cleanStudentId.isBlank())) ||
                    (conflictingPayload && expectedAccessToken != null)
                ) {
                    if (expectedAccessToken != null) {
                        withContext(NonCancellable) {
                            settingsStore.clearEcardSession(clearRoomBinding = true)
                            EcardPaymentCodeClient.clearCachedToken()
                        }
                    }
                    throw StaleEcardSessionException()
                }
            }
            if (!canPersistEcardSync(profileOwner, currentSession, cleanStudentId, expectedAccessToken ?: sessionAuthToken)) {
                error("未能确认校园卡账号归属，请重新登录电子校园卡后再同步")
            }
            val accountSwitched = previousEcardOwner(storedProfile, currentSession, cleanStudentId) != null
            val current = if (accountSwitched) {
                CampusLogic.resetEcardProfile(storedProfile, cleanStudentId)
            } else {
                storedProfile
            }
            // Portal calls always carry section metadata. A direct fetch uses its token and room epoch,
            // while a local reading without any web session has no shared WebView cache to validate.
            val fromPortal = expectedAccessToken == null && (sections != null || expectedSessionEpoch != null ||
                sessionAuthToken != null || sessionBoundRoomJson != null)
            val roomWriteValid = isElectricityWriteValid(
                currentSession = currentSession,
                expectedRoomEpoch = expectedRoomEpoch,
                expectedBoundRoomJson = expectedBoundRoomJson
            ) && portalRooms.accepts(
                currentSession, accountSwitched, sessionBoundRoomJson, cleanStudentId, cleanRoom,
                current.dormRoomLabel, visibleRoomMatches, fromPortal
            )

            val incomingRoomJson = sessionBoundRoomJson?.takeIf { roomWriteValid }
            val incomingRoomName = cleanRoom.takeIf { roomWriteValid && it.isNotBlank() }
            val sessionStudentId = cleanStudentId.ifBlank { null }
            val resumeAutoSync = if (clearAutoSyncPause) false else null
            val shouldUpdateSession = sessionAuthToken != null ||
                cleanStudentId.isNotBlank() ||
                !incomingRoomJson.isNullOrBlank() ||
                clearAutoSyncPause
            val nextSession = if (shouldUpdateSession) {
                SettingsStore.computeUpdatedEcardSession(
                    current = currentSession,
                    accessToken = sessionAuthToken,
                    boundRoomJson = incomingRoomJson,
                    boundRoomName = incomingRoomName,
                    preserveRoomBinding = !accountSwitched,
                    studentId = sessionStudentId,
                    autoSyncPaused = resumeAutoSync,
                    resetAccount = accountSwitched
                )
            } else {
                currentSession
            }
            val existing = if (accountSwitched) emptyList() else dao.getCardRecordsOnce()
            val existingIds = existing.mapTo(mutableSetOf()) { it.id }
            val existingKeys = existing.mapTo(mutableSetOf()) {
                ecardDedupeKey(it)
            }
            val uniqueNew = mutableListOf<CardRecordEntity>()
            for (rec in records) {
                if (rec.id in existingIds) continue
                val key = ecardDedupeKey(rec)
                if (!rec.id.startsWith("ecard-tx-") && key in existingKeys) continue
                existingIds += rec.id
                existingKeys += key
                uniqueNew += rec
            }
            val nextBalance = balanceYuan?.let { round2(it.coerceAtLeast(0.0)) }
            val rawSyncedKwh = electricityRemainingKwh?.let { round2(it.coerceAtLeast(0.0)) }
            val syncedKwh = if (roomWriteValid) rawSyncedKwh else null
            val effectiveCleanRoom = if (roomWriteValid) cleanRoom else ""
            val existingElectricityReadings = if (accountSwitched) emptyList() else dao.getElectricityReadingsOnce()
            val previousSyncedRoom = existingElectricityReadings
                .firstOrNull { it.note == "电子校园卡同步" }
                ?.roomLabel
                ?.trim()
                .orEmpty()
            val roomBindingChanged = !incomingRoomJson.isNullOrBlank() &&
                currentSession.boundRoomJson.isNotBlank() &&
                incomingRoomJson.trim() != currentSession.boundRoomJson.trim()
            val prevBoundRoomName = currentSession.boundRoomName.trim().ifBlank { previousSyncedRoom }
            val lowAlert = syncedKwh != null && current.lowElectricityAlertEnabled && syncedKwh <= current.lowElectricityKwh
            val reading = syncedKwh?.let { kwh ->
                val targetRoom = effectiveCleanRoom.ifBlank { current.dormRoomLabel.ifBlank { "校园卡绑定宿舍" } }
                val latestElec = existingElectricityReadings.firstOrNull { it.roomLabel == targetRoom }
                val sameReadingRecent = latestElec != null &&
                    kotlin.math.abs(latestElec.remainingKwh - kwh) < 0.01 &&
                    latestElec.recordedAt.take(15) == syncedAt.take(15)
                if (sameReadingRecent) {
                    null
                } else {
                    val price = current.pricePerKwh.takeIf { it > 0.0 } ?: 0.60
                    ElectricityReadingEntity(
                        roomLabel = targetRoom,
                        remainingKwh = kwh,
                        remainingYuan = round2(kwh * price),
                        recordedAt = syncedAt,
                        note = "电子校园卡同步"
                    )
                }
            }
            val boundRoomPresent = hasBoundRoomParams ?: nextSession.boundRoomJson.isNotBlank()
            val merged = CampusLogic.mergeEcardSyncProfile(
                current = current,
                cleanStudentId = cleanStudentId,
                nextBalance = nextBalance,
                uniqueNewRecordCount = uniqueNew.size,
                syncedAt = syncedAt,
                cleanRoom = effectiveCleanRoom,
                syncedKwh = syncedKwh,
                sections = sections,
                hasBoundRoomParams = boundRoomPresent,
                roomBindingChanged = roomBindingChanged,
                previousBoundRoomName = prevBoundRoomName
            )
            dao.commitCampusChanges(
                cardRecords = uniqueNew,
                electricityReading = reading,
                config = if (merged.profile != storedProfile) BackupCodec.encodeAppConfig(curSettings, merged.profile) else null,
                clearPreviousAccount = accountSwitched
            )
            if (shouldUpdateSession) withContext(NonCancellable) {
                if (accountSwitched) EcardPaymentCodeClient.clearCachedToken()
                settingsStore.saveEcardSession(
                    accessToken = sessionAuthToken,
                    boundRoomJson = incomingRoomJson,
                    boundRoomName = incomingRoomName,
                    preserveRoomBinding = !accountSwitched,
                    studentId = sessionStudentId,
                    autoSyncPaused = resumeAutoSync,
                    resetAccount = accountSwitched
                )
            }
            EcardSyncOutcome(
                updatedBalance = nextBalance,
                addedRecords = uniqueNew.size,
                totalSyncedCandidates = records.size,
                syncedElectricityKwh = syncedKwh,
                electricityRoomLabel = effectiveCleanRoom.ifBlank { null },
                triggeredLowElecAlert = lowAlert,
                accountSwitched = accountSwitched || merged.accountSwitched,
                electricityWriteRejected = !roomWriteValid && (rawSyncedKwh != null || !sessionBoundRoomJson.isNullOrBlank())
            )
        }
        onDataChanged()
        return outcome
    }

    suspend fun clearEcardPaySession() {
        writeMutex.withLock {
            settingsStore.clearEcardSession(clearRoomBinding = true)
            EcardPaymentCodeClient.clearCachedToken()
        }
    }

    private fun previousEcardOwner(
        profile: CampusProfile,
        session: EcardSessionCache,
        cleanId: String
    ): String? {
        if (cleanId.isBlank()) return null
        val sessionId = session.studentId.trim()
        val previous = profile.studentId.trim().ifBlank { sessionId }.ifBlank { session.roomStudentId.trim() }
        return previous.takeIf { it.isNotBlank() && (it != cleanId || (sessionId.isNotBlank() && sessionId != cleanId)) }
    }

    private suspend fun switchAccountLocked(
        cleanId: String,
        clearRoomBinding: Boolean = true,
        preloadedSession: EcardSessionCache? = null
    ): String? {
        if (cleanId.isBlank()) return null
        val (curSettings, current) = ensureConfigLocked()
        val loadedSession = preloadedSession ?: settingsStore.readEcardSession()
        val prev = previousEcardOwner(current, loadedSession, cleanId) ?: return null
        dao.commitCampusChanges(
            cardRecords = emptyList(),
            electricityReading = null,
            config = BackupCodec.encodeAppConfig(curSettings, CampusLogic.resetEcardProfile(current, cleanId)),
            clearPreviousAccount = true
        )
        if (clearRoomBinding) portalRooms.rememberClearedRoom(loadedSession)
        settingsStore.clearEcardSession(clearRoomBinding = clearRoomBinding)
        EcardPaymentCodeClient.clearCachedToken()
        return prev
    }

    suspend fun switchEcardAccountIfNeeded(newStudentId: String): String? {
        val cleanId = newStudentId.trim()
        if (cleanId.isBlank()) return null
        val previousId = writeMutex.withLock {
            switchAccountLocked(cleanId, clearRoomBinding = true)
        }
        if (previousId != null) onDataChanged()
        return previousId
    }

    suspend fun commitEcardLoginSession(
        studentId: String,
        accessToken: String,
        expectedPreMintEpoch: Long? = null,
        clearAutoSyncPause: Boolean = true
    ): CommitEcardSessionResult {
        val cleanId = studentId.trim()
        val result = writeMutex.withLock {
            val currentSession = settingsStore.readEcardSession()
            if (expectedPreMintEpoch != null && currentSession.sessionEpoch != expectedPreMintEpoch) {
                return@withLock CommitEcardSessionResult(committed = false, switchedFrom = null)
            }
            val switchedFrom = if (cleanId.isNotBlank()) {
                switchAccountLocked(cleanId, clearRoomBinding = true, preloadedSession = currentSession)
            } else {
                null
            }
            settingsStore.saveEcardSession(
                accessToken = accessToken,
                preserveRoomBinding = switchedFrom == null,
                studentId = cleanId.ifBlank { null },
                autoSyncPaused = if (clearAutoSyncPause) false else null
            )
            CommitEcardSessionResult(committed = true, switchedFrom = switchedFrom)
        }
        if (result.switchedFrom != null) onDataChanged()
        return result
    }

    suspend fun readEcardSession(): EcardSessionCache = settingsStore.readEcardSession()

    suspend fun saveEcardSession(
        accessToken: String? = null,
        boundRoomJson: String? = null,
        boundRoomName: String? = null,
        preserveRoomBinding: Boolean = false,
        studentId: String? = null,
        autoSyncPaused: Boolean? = null
    ) {
        writeMutex.withLock {
            settingsStore.saveEcardSession(
                accessToken = accessToken,
                boundRoomJson = boundRoomJson,
                boundRoomName = boundRoomName,
                preserveRoomBinding = preserveRoomBinding,
                studentId = studentId,
                autoSyncPaused = autoSyncPaused
            )
        }
    }

    suspend fun clearEcardAccessToken(
        expectedToken: String,
        expectedSessionEpoch: Long? = null
    ): Boolean =
        writeMutex.withLock {
            settingsStore.clearEcardAccessToken(expectedToken, expectedSessionEpoch)
        }

    suspend fun isEcardSessionValid(
        expectedAccessToken: String? = null,
        expectedSessionEpoch: Long? = null
    ): Boolean =
        writeMutex.withLock {
            val currentSession = settingsStore.readEcardSession()
            isWriteSessionValid(
                currentSession = currentSession,
                expectedAccessToken = expectedAccessToken,
                expectedSessionEpoch = expectedSessionEpoch,
                incomingStudentId = null
            )
        }

    suspend fun setEcardAutoSyncPaused(paused: Boolean) {
        writeMutex.withLock {
            settingsStore.setEcardAutoSyncPaused(paused)
        }
    }

    /** Toggles weekly check-in on an online course, bumping completedTasks when checking in for the week. */
    suspend fun toggleOnlineCourseCheckIn(courseId: String, currentWeek: Int): Boolean {
        val checkedNow = writeMutex.withLock {
            val existing = dao.getCoursesOnce().firstOrNull { it.id == courseId } ?: return false
            val targetWeek = currentWeek.coerceAtLeast(1)
            val alreadyChecked = existing.lastCheckedWeek == targetWeek
            val nextCheckedWeek = if (alreadyChecked) 0 else targetWeek
            val nextCompleted = when {
                !alreadyChecked && existing.totalTasks > 0 && existing.completedTasks < existing.totalTasks ->
                    existing.completedTasks + 1
                alreadyChecked && existing.totalTasks > 0 && existing.completedTasks > 0 ->
                    existing.completedTasks - 1
                else -> existing.completedTasks
            }
            dao.upsertCourse(
                existing.copy(
                    lastCheckedWeek = nextCheckedWeek,
                    completedTasks = nextCompleted
                )
            )
            !alreadyChecked
        }
        onDataChanged()
        return checkedNow
    }

    /** Merges portal-imported online/unscheduled courses without erasing user check-in progress. */
    suspend fun upsertOnlineCourses(candidates: List<CourseEntity>): Int {
        if (candidates.isEmpty()) return 0
        val count = writeMutex.withLock {
            val toSave = SitPortalParser.mergeOnlineCourseCandidates(candidates, dao.getCoursesOnce())
            if (toSave.isNotEmpty()) {
                dao.upsertCourses(toSave)
                settingsStore.markSeeded()
            }
            toSave.size
        }
        onDataChanged()
        return count
    }

    private fun ecardDedupeKey(rec: CardRecordEntity): String =
        "${rec.type.name}|${rec.occurredAt.trim()}|${round2(rec.amount)}|${rec.title.trim()}"

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    suspend fun saveCourseTodo(todo: CourseTodoEntity) {
        writeMutex.withLock {
            dao.upsertCourseTodo(todo)
        }
        onDataChanged()
    }

    suspend fun deleteCourseTodo(id: String) {
        writeMutex.withLock {
            dao.deleteCourseTodo(id)
        }
        onDataChanged()
    }

    suspend fun clearAll() {
        writeMutex.withLock {
            dao.replaceAll(emptyList(), emptyList())
            settingsStore.markSeeded()
        }
        onDataChanged()
    }

    suspend fun saveSettings(value: SemesterSettings) {
        writeMutex.withLock {
            val (_, curProfile) = ensureConfigLocked()
            dao.upsertAppConfig(BackupCodec.encodeAppConfig(value, curProfile))
        }
        onDataChanged()
    }

    // A settings screen may still be displaying the snapshot preceding another field's write.
    // Validate against current rows and merge just this edit under the same writer lock.
    internal suspend fun updateSemesterSettings(change: (SemesterSettings) -> SemesterSettings) {
        writeMutex.withLock {
            val (previous, profile) = ensureConfigLocked()
            val next = change(previous)
            if (previous.firstWeekMonday != next.firstWeekMonday || previous.totalWeeks != next.totalWeeks) {
                val usedMax = dao.getSessionsOnce().maxOfOrNull { it.weeks.maxOrNull() ?: 0 } ?: 0
                require(next.totalWeeks >= usedMax) { "现有课程用到了第 $usedMax 周，总周数不能更小" }
                val overrideMax = dao.getDayOverridesOnce().filter { it.type == DayOverrideType.MAKEUP }
                    .maxOfOrNull { it.targetWeek } ?: 0
                require(next.totalWeeks >= overrideMax) { "有调休记录用到了第 $overrideMax 周，总周数不能更小" }
            }
            if (previous.periods != next.periods) {
                val usedMax = dao.getSessionsOnce().maxOfOrNull { it.endPeriod } ?: 0
                require(next.periods.size >= usedMax) { "现有课程用到了第 $usedMax 节，不能直接删掉" }
            }
            if (next == previous) return
            dao.upsertAppConfig(BackupCodec.encodeAppConfig(next, profile))
        }
        onDataChanged()
    }

    internal suspend fun updateReminderSettings(change: (ReminderSettings) -> ReminderSettings) {
        writeMutex.withLock {
            val previous = reminderSettings.first()
            val next = change(previous)
            if (next == previous) return
            settingsStore.saveReminderSettings(next)
        }
        onDataChanged()
    }

    suspend fun saveReminderSettings(value: ReminderSettings) {
        writeMutex.withLock {
            settingsStore.saveReminderSettings(value)
        }
        onDataChanged()
    }

    /** Merge the field being edited with the latest settings inside the existing writer lock. */
    internal suspend fun updateAppearanceSettings(
        change: (AppearanceSettings) -> AppearanceSettings
    ): Pair<AppearanceSettings, AppearanceSettings> = writeMutex.withLock {
        val previous = currentAppearanceSettings()
        val next = change(previous)
        if (previous != next) settingsStore.saveAppearanceSettings(next)
        previous to next
    }

    suspend fun saveAppearanceSettings(value: AppearanceSettings) {
        writeMutex.withLock {
            settingsStore.saveAppearanceSettings(value)
        }
    }

    suspend fun replaceSchedule(courses: List<CourseEntity>, sessions: List<SessionEntity>) {
        writeMutex.withLock {
            dao.replaceAll(courses, sessions)
            settingsStore.markSeeded()
        }
        onDataChanged()
    }

    fun decodeArchivePayload(snapshotJson: String): ArchivedSemesterPayload =
        BackupCodec.decodeArchivePayload(snapshotJson)

    suspend fun deleteArchivedSemester(id: String) {
        writeMutex.withLock {
            dao.deleteArchivedSemester(id)
        }
    }

    private suspend fun snapshotCurrentSemesterEntityLocked(
        name: String,
        settings: SemesterSettings
    ): ArchivedSemesterEntity {
        val cleanName = name.trim().ifBlank { error("请填写归档学期名称") }
        val courses = dao.getCoursesOnce()
        val payload = ArchivedSemesterPayload(
            settings = settings,
            courses = courses,
            sessions = dao.getSessionsOnce(),
            dayOverrides = dao.getDayOverridesOnce(),
            sessionExceptions = dao.getSessionExceptionsOnce(),
            exams = dao.getExamsOnce(),
            courseTodos = dao.getCourseTodosOnce()
        )
        return ArchivedSemesterEntity(
            name = cleanName,
            firstWeekMonday = settings.firstWeekMonday,
            totalWeeks = settings.totalWeeks,
            courseCount = courses.size,
            archivedAt = Instant.now().toString(),
            snapshotJson = BackupCodec.encodeArchivePayload(payload)
        )
    }

    /**
     * Atomically archives the outgoing semester snapshot (if requested) and switches the active
     * schedule & semester settings in one Room transaction without touching grades or eCard history.
     */
    suspend fun archiveAndStartNewSemester(
        archiveCurrent: Boolean,
        archiveName: String,
        newSettings: SemesterSettings,
        newCourses: List<CourseEntity> = emptyList(),
        newSessions: List<SessionEntity> = emptyList()
    ): ArchivedSemesterEntity? {
        val archiveEntity = writeMutex.withLock {
            val (prevSettings, prevProfile) = ensureConfigLocked()
            val archive = if (archiveCurrent) {
                snapshotCurrentSemesterEntityLocked(archiveName, prevSettings)
            } else {
                null
            }
            val nextConfig = BackupCodec.encodeAppConfig(newSettings, prevProfile)
            dao.archiveAndSwitchSemester(
                archive = archive,
                courses = newCourses,
                sessions = newSessions,
                config = nextConfig
            )
            settingsStore.markSeeded(clearPendingExams = true)
            archive
        }
        onDataChanged()
        return archiveEntity
    }

    suspend fun appendPortalSchedule(parsed: ParsedPortalSchedule, includeOnline: Boolean): Int {
        val count = writeMutex.withLock {
            val (settings, profile) = ensureConfigLocked()
            val append = SitPortalParser.mergePortalScheduleForAppend(
                parsed, dao.getCoursesOnce(), dao.getSessionsOnce(), includeOnline
            )
            require(append.itemCount > 0) { "教务课表中的时段与现有课表全部相同" }
            val updatedConfig = if (parsed.requiredTotalWeeks > settings.totalWeeks) {
                BackupCodec.encodeAppConfig(
                    settings.copy(totalWeeks = parsed.requiredTotalWeeks.coerceAtMost(30)),
                    profile
                )
            } else {
                null
            }
            dao.appendPortalSchedule(append.courses, append.sessions, updatedConfig)
            settingsStore.markSeeded()
            append.itemCount
        }
        onDataChanged()
        return count
    }

    suspend fun replacePortalSchedule(
        parsed: ParsedPortalSchedule,
        includeOnline: Boolean,
        preserveLocalRecords: Boolean,
        confirmedImpact: PortalImportImpact?,
        archiveCurrentName: String? = null
    ): Int {
        val count = writeMutex.withLock {
            val (currentSettings, currentProfile) = ensureConfigLocked()
            val existingCourses = dao.getCoursesOnce()
            val existingSessions = dao.getSessionsOnce()
            val merged = SitPortalParser.mergePortalScheduleForReplace(parsed, existingCourses, existingSessions, includeOnline)
            val impact = SitPortalParser.portalImportImpact(
                merged, dao.getSessionExceptionsOnce(), dao.getCourseTodosOnce(), dao.getExamsOnce()
            )
            if (!preserveLocalRecords && impact.hasImpact) {
                require(confirmedImpact == impact) { "本地记录已变化，请重新查看导入预览" }
            }

            val courses = merged.scheduledCourses + merged.onlineCourses + merged.activityCourses
            val courseIds = courses.mapTo(mutableSetOf()) { it.id }
            val adjustedSessionIds = impact.adjustments.mapTo(mutableSetOf()) { it.sessionId }
            val retainedCourseIds = buildSet {
                addAll(impact.ambiguousCourseIds)
                impact.todos.forEach { add(it.courseId) }
                impact.exams.mapNotNullTo(this) { it.courseId }
                existingSessions.filter { it.id in adjustedSessionIds && it.courseId !in courseIds }
                    .mapTo(this) { it.courseId }
            }
            val retainedCourses = if (preserveLocalRecords) {
                existingCourses.filter { it.id in retainedCourseIds && it.id !in courseIds }
            } else {
                emptyList()
            }
            val retainedSessions = if (preserveLocalRecords) {
                val keptIds = merged.sessions.mapTo(mutableSetOf()) { it.id }
                existingSessions.filter {
                    it.id !in keptIds && (it.courseId in retainedCourseIds || it.id in adjustedSessionIds)
                }
            } else {
                emptyList()
            }
            val archiveName = archiveCurrentName?.trim()?.takeIf { it.isNotBlank() }
            val archive = if (archiveName != null && existingCourses.isNotEmpty()) {
                snapshotCurrentSemesterEntityLocked(archiveName, currentSettings)
            } else {
                null
            }
            val updatedConfig = if (parsed.requiredTotalWeeks > currentSettings.totalWeeks) {
                BackupCodec.encodeAppConfig(
                    currentSettings.copy(totalWeeks = parsed.requiredTotalWeeks.coerceAtMost(30)),
                    currentProfile
                )
            } else {
                null
            }
            dao.archiveSnapshotAndUpdatePortalSchedule(
                archive = archive,
                courses = courses + retainedCourses,
                sessions = merged.sessions + retainedSessions,
                config = updatedConfig
            )
            settingsStore.markSeeded()
            parsed.courses.size + if (includeOnline) parsed.onlineCandidates.size else 0
        }
        onDataChanged()
        return count
    }

    suspend fun restoreSample() {
        writeMutex.withLock {
            val sample = SampleData.create()
            val (_, curProfile) = ensureConfigLocked()
            dao.replaceScheduleAndConfig(
                sample.courses,
                sample.sessions,
                BackupCodec.encodeAppConfig(sample.settings, curProfile)
            )
            settingsStore.markSeeded()
        }
        onDataChanged()
    }

    suspend fun exportBackup(uri: Uri) = withContext(Dispatchers.IO) {
        try {
            val backup = writeMutex.withLock {
                val (curSettings, curProfile) = ensureConfigLocked()
                val curSecondClassConfig = readSecondClassConfigLocked()
                BackupData(
                    schemaVersion = 7,
                    exportedAt = Instant.now().toString(),
                    settings = curSettings,
                    courses = dao.getCoursesOnce(),
                    sessions = dao.getSessionsOnce(),
                    dayOverrides = dao.getDayOverridesOnce(),
                    sessionExceptions = dao.getSessionExceptionsOnce(),
                    exams = dao.getExamsOnce(),
                    grades = dao.getGradesOnce(),
                    cardRecords = dao.getCardRecordsOnce(),
                    electricityReadings = dao.getElectricityReadingsOnce(),
                    campusProfile = curProfile,
                    courseTodos = dao.getCourseTodosOnce(),
                    archivedSemesters = dao.getArchivedSemestersOnce(),
                    secondClassConfig = curSecondClassConfig,
                    secondClassRecords = dao.getSecondClassRecordsOnce(),
                    campusActivities = dao.getCampusActivitiesOnce()
                )
            }
            val encoded = BackupCodec.encode(backup)
            if (encoded.length > MAX_BACKUP_CHARS) {
                error("备份文件超过导入上限（${encoded.length} 字符，上限 $MAX_BACKUP_CHARS），请先清理部分历史归档后再导出")
            }
            writeText(uri, encoded)
        } catch (e: Throwable) {
            deleteDocumentQuietly(uri)
            throw e
        }
    }

    suspend fun exportIcs(uri: Uri) = withContext(Dispatchers.IO) {
        val icsContent = writeMutex.withLock {
            val (curSettings, _) = ensureConfigLocked()
            IcsScheduleExporter.export(
                courses = dao.getCoursesOnce(),
                sessions = dao.getSessionsOnce(),
                settings = curSettings,
                dayOverrides = dao.getDayOverridesOnce(),
                sessionExceptions = dao.getSessionExceptionsOnce(),
                exams = dao.getExamsOnce(),
                campusActivities = dao.getCampusActivitiesOnce()
            )
        }
        writeText(uri, icsContent)
    }

    suspend fun exportArchivedSemesterIcs(uri: Uri, archive: ArchivedSemesterEntity) = withContext(Dispatchers.IO) {
        try {
            val payload = decodeArchivePayload(archive.snapshotJson)
            val icsContent = IcsScheduleExporter.export(
                courses = payload.courses,
                sessions = payload.sessions,
                settings = payload.settings,
                dayOverrides = payload.dayOverrides,
                sessionExceptions = payload.sessionExceptions,
                exams = payload.exams,
                calendarName = "课间 · ${archive.name}"
            )
            writeText(uri, icsContent)
        } catch (e: Throwable) {
            deleteDocumentQuietly(uri)
            throw e
        }
    }

    suspend fun exportArchivedSemesterIcs(uri: Uri, archiveId: String) = withContext(Dispatchers.IO) {
        val archive = dao.getArchivedSemestersOnce().firstOrNull { it.id == archiveId }
        if (archive == null) {
            deleteDocumentQuietly(uri)
            error("历史学期已不存在")
        }
        exportArchivedSemesterIcs(uri, archive)
    }

    suspend fun exportCsvTemplate(uri: Uri) = withContext(Dispatchers.IO) {
        writeText(uri, CsvScheduleCodec.generateTemplateCsv())
    }

    suspend fun readCsvText(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching { readTextLimited(uri, maxChars = 1_000_000, label = "CSV 文件") }
    }

    internal fun defaultArchiveRestoreMode(backup: BackupData): BackupArchiveRestoreMode =
        if (backup.archivedSemesters.isEmpty()) {
            BackupArchiveRestoreMode.KEEP_LOCAL
        } else {
            BackupArchiveRestoreMode.MERGE_BY_ID
        }

    suspend fun previewBackupImport(uri: Uri): Result<BackupImportPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val text = readTextLimited(uri, maxChars = MAX_BACKUP_CHARS, label = "备份文件")
            val backup = BackupCodec.decodeAndValidate(text)
            val localArchives = dao.getArchivedSemestersOnce()
            val localSecondClassCfg = dao.getSecondClassConfigOnce()?.let { BackupCodec.decodeSecondClassConfig(it.configJson) }
            val localSecondClassRecords = dao.getSecondClassRecordsOnce()
            val localCampusActivities = dao.getCampusActivitiesOnce()
            BackupImportPreview(
                backup = backup,
                localArchivedSemesters = localArchives,
                localSecondClassRecordCount = localSecondClassRecords.size,
                localCampusActivityCount = localCampusActivities.size,
                localHasSecondClassSummary = localSecondClassCfg?.summary != null
            )
        }
    }

    suspend fun restoreBackup(
        backup: BackupData,
        archiveMode: BackupArchiveRestoreMode = defaultArchiveRestoreMode(backup),
        secondClassMode: BackupSecondClassRestoreMode = BackupCodec.defaultSecondClassRestoreMode(backup)
    ): Result<Unit> = withContext(Dispatchers.IO) {
        var committed = false
        val result = runCatching {
            BackupCodec.validate(backup)
            require(secondClassMode == BackupSecondClassRestoreMode.KEEP_LOCAL ||
                BackupCodec.defaultSecondClassRestoreMode(backup) == BackupSecondClassRestoreMode.REPLACE_WITH_BACKUP
            ) { "备份缺少部分二课数据，请保留本机二课再恢复" }
            writeMutex.withLock {
                // Once replacement starts, a rotation or leaving the screen must not interrupt
                // session cleanup or leave old pending exams next to the restored courses.
                withContext(NonCancellable) {
                    val keepSession = replaceEverythingAtomically(backup, archiveMode, secondClassMode)
                    committed = true
                    val session = runCatching {
                        if (!keepSession) {
                            try {
                                settingsStore.clearEcardSession(clearRoomBinding = true, pauseAutoSync = true)
                            } finally {
                                EcardPaymentCodeClient.clearCachedToken()
                            }
                        }
                    }
                    settingsStore.markSeeded(clearPendingExams = true)
                    session.getOrThrow()
                }
            }
        }
        if (!committed) return@withContext result
        // Refresh outside the write lock even if one of the separate DataStores failed.
        val refreshed = withContext(NonCancellable) { runCatching { (afterRestore ?: onDataChanged)() } }
        when {
            result.isFailure -> Result.failure(BackupAppliedWithWarning(
                "备份数据已写入，但本地状态未完全更新。请核对校园卡账号、待定考试和提醒"
            ))
            refreshed.isFailure -> Result.failure(BackupAppliedWithWarning(
                "备份数据已写入，提醒或小组件未刷新，请重新打开课间核对"
            ))
            else -> Result.success(Unit)
        }
    }

    suspend fun importBackup(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        val preview = previewBackupImport(uri).getOrElse { return@withContext Result.failure(it) }
        restoreBackup(
            backup = preview.backup,
            archiveMode = defaultArchiveRestoreMode(preview.backup),
            secondClassMode = BackupCodec.defaultSecondClassRestoreMode(preview.backup)
        )
    }

    private fun writeText(uri: Uri, text: String) {
        try {
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(text)
            } ?: error("无法打开要保存的文件")
        } catch (e: Throwable) {
            deleteDocumentQuietly(uri)
            throw e
        }
    }

    private fun deleteDocumentQuietly(uri: Uri) {
        runCatching {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            } else {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }
        }
    }

    private fun readTextLimited(uri: Uri, maxChars: Int, label: String): String =
        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
            val output = StringBuilder()
            val buffer = CharArray(8192)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                if (output.length + count > maxChars) error("${label}过大，无法读取")
                output.append(buffer, 0, count)
            }
            output.toString()
        } ?: error("无法读取所选文件")

    private suspend fun replaceEverythingAtomically(
        backup: BackupData,
        archiveMode: BackupArchiveRestoreMode,
        secondClassMode: BackupSecondClassRestoreMode
    ): Boolean {
        val (_, currentProfile) = ensureConfigLocked()
        val currentSecondClassConfig = readSecondClassConfigLocked()
        val preSession = settingsStore.readEcardSession()
        val backupId = backup.campusProfile?.studentId?.trim().orEmpty()
        val keepActiveSession = backup.campusProfile != null &&
            backupId.isNotBlank() &&
            preSession.studentId.isNotBlank() &&
            preSession.studentId.trim() == backupId
        val targetProfile = backup.campusProfile ?: currentProfile
        val config = BackupCodec.encodeAppConfig(backup.settings, targetProfile)
        val restoredSecondClassEntity = if (secondClassMode == BackupSecondClassRestoreMode.REPLACE_WITH_BACKUP) {
            val baseConfig = backup.secondClassConfig ?: SecondClassConfig()
            val bumpedEpoch = maxOf(currentSecondClassConfig.syncEpoch, baseConfig.syncEpoch) + 1L
            BackupCodec.encodeSecondClassConfig(baseConfig.copy(syncEpoch = bumpedEpoch))
        } else {
            null
        }
        dao.replaceEverythingWithConfig(
            courses = backup.courses,
            sessions = backup.sessions,
            dayOverrides = backup.dayOverrides,
            sessionExceptions = backup.sessionExceptions,
            exams = backup.exams,
            grades = backup.grades,
            cardRecords = backup.cardRecords,
            electricityReadings = backup.electricityReadings,
            courseTodos = backup.courseTodos,
            archivedSemesters = backup.archivedSemesters,
            archiveMode = archiveMode,
            secondClassMode = secondClassMode,
            secondClassConfig = restoredSecondClassEntity,
            secondClassRecords = backup.secondClassRecords.orEmpty(),
            campusActivities = backup.campusActivities.orEmpty(),
            config = config
        )
        return keepActiveSession
    }
}
