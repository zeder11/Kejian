package com.zeder11.kejian.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zeder11.kejian.BuildConfig
import com.zeder11.kejian.KeJianApplication
import com.zeder11.kejian.data.AppUpdateChecker
import com.zeder11.kejian.data.AppUpdateInfo
import com.zeder11.kejian.data.AppearanceSettings
import com.zeder11.kejian.data.ArchivedSemesterEntity
import com.zeder11.kejian.data.ArchivedSemesterPayload
import com.zeder11.kejian.data.BackgroundImageStorage
import com.zeder11.kejian.data.BackupArchiveRestoreMode
import com.zeder11.kejian.data.BackupImportPreview
import com.zeder11.kejian.data.BackupSecondClassRestoreMode
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.CampusProfile
import com.zeder11.kejian.data.CardRecordEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.CsvImportPreview
import com.zeder11.kejian.data.CsvScheduleCodec
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.EcardPayCredentials
import com.zeder11.kejian.data.EcardPayVault
import com.zeder11.kejian.data.EcardSessionCache
import com.zeder11.kejian.data.ElectricityReadingEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.ReminderSettings
import com.zeder11.kejian.data.SampleData
import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.data.SecondClassCategory
import com.zeder11.kejian.data.SecondClassConfig
import com.zeder11.kejian.data.SecondClassRecordEntity
import com.zeder11.kejian.data.SecondClassRecordStatus
import com.zeder11.kejian.data.SecondClassRubric
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.data.UpdateCheckOutcome
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.data.shouldAutoCheckUpdate
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.logic.ExamReminderEvent
import com.zeder11.kejian.logic.ReminderEvent
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassLogic
import com.zeder11.kejian.reminder.ReminderScheduler
import com.zeder11.kejian.sit.EcardDirectFetchResult
import com.zeder11.kejian.sit.EcardErrorCategory
import com.zeder11.kejian.sit.EcardFetchStatus
import com.zeder11.kejian.sit.EcardPaymentCodeClient
import com.zeder11.kejian.sit.EcardSyncSections
import com.zeder11.kejian.sit.PayCodeOutcome
import com.zeder11.kejian.sit.ParsedPortalSchedule
import com.zeder11.kejian.sit.PortalImportImpact
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitEcardDirectClient
import com.zeder11.kejian.sit.SitPortalParser
import com.zeder11.kejian.widget.KeJianWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.UUID

data class CourseInput(
    val id: String? = null,
    val name: String,
    val teacher: String,
    val location: String,
    val colorIndex: Int,
    val note: String,
    val sessions: List<SessionInput> = emptyList(),
    val allowConflict: Boolean = false,
    val kind: CourseKind = CourseKind.SCHEDULED,
    val platform: String = "",
    val startWeek: Int = 1,
    val endWeek: Int = 16,
    val deadlineDate: String = "",
    val completedTasks: Int = 0,
    val totalTasks: Int = 0,
    val lastCheckedWeek: Int = 0
)

data class SessionInput(
    val id: String = "",
    val weekday: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weekType: WeekType,
    val weekText: String
)

data class DayOverrideInput(
    val editingOriginalDate: String? = null,
    val startDateText: String,
    val endDateText: String = "",
    val type: DayOverrideType,
    val targetWeek: Int = 1,
    val targetWeekday: Int = 1,
    val targetDateText: String = "",
    val note: String = ""
)

data class ExamInput(
    val id: String? = null,
    val title: String,
    val courseId: String? = null,
    val dateText: String,
    val startTimeText: String,
    val endTimeText: String,
    val location: String,
    val note: String,
    val colorIndex: Int
)

data class GradeInput(
    val id: String? = null,
    val name: String,
    val creditText: String,
    val scoreText: String,
    val customPointText: String = "",
    val semester: String = "",
    val courseNature: String = "",
    val examType: String = "正常考试",
    val includedInGpa: Boolean = true
)

private data class NavigationState(
    val tab: Int = 0,
    val selectedWeek: Int = 0,
    val weekJumpToken: Long = 0L
)

private data class PayVaultMintResult(
    val accessToken: String,
    val mintedStudentId: String
)

private data class ScheduleSnapshot(
    val courses: List<CourseEntity>,
    val sessions: List<SessionEntity>,
    val dayOverrides: List<DayOverrideEntity>,
    val sessionExceptions: List<SessionExceptionEntity>,
    val exams: List<ExamEntity>,
    val courseTodos: List<CourseTodoEntity>
)

private data class CampusSnapshot(
    val grades: List<GradeEntity>,
    val cardRecords: List<CardRecordEntity>,
    val electricityReadings: List<ElectricityReadingEntity>,
    val campusProfile: CampusProfile,
    val appearanceSettings: AppearanceSettings,
    val archivedSemesters: List<ArchivedSemesterEntity>,
    val secondClassConfig: SecondClassConfig = SecondClassConfig(),
    val secondClassRecords: List<SecondClassRecordEntity> = emptyList(),
    val campusActivities: List<CampusActivityEntity> = emptyList()
)

private data class SettingsReminderSnapshot(
    val settings: SemesterSettings,
    val reminderSettings: ReminderSettings,
    val nextReminder: ReminderEvent?,
    val nextExamReminder: ExamReminderEvent?
)

data class UiState(
    val loading: Boolean = true,
    val courses: List<CourseEntity> = emptyList(),
    val sessions: List<SessionEntity> = emptyList(),
    val dayOverrides: List<DayOverrideEntity> = emptyList(),
    val sessionExceptions: List<SessionExceptionEntity> = emptyList(),
    val exams: List<ExamEntity> = emptyList(),
    val courseTodos: List<CourseTodoEntity> = emptyList(),
    val archivedSemesters: List<ArchivedSemesterEntity> = emptyList(),
    val grades: List<GradeEntity> = emptyList(),
    val cardRecords: List<CardRecordEntity> = emptyList(),
    val electricityReadings: List<ElectricityReadingEntity> = emptyList(),
    val campusProfile: CampusProfile = CampusProfile(),
    val secondClassConfig: SecondClassConfig = SecondClassConfig(),
    val secondClassRecords: List<SecondClassRecordEntity> = emptyList(),
    val campusActivities: List<CampusActivityEntity> = emptyList(),
    val appearanceSettings: AppearanceSettings = AppearanceSettings(),
    val settings: SemesterSettings = SemesterSettings(
        LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
    ),
    val reminderSettings: ReminderSettings = ReminderSettings(),
    val nextReminder: ReminderEvent? = null,
    val nextExamReminder: ExamReminderEvent? = null,
    val selectedTab: Int = 0,
    val selectedWeek: Int = 1,
    val currentWeek: Int = 1,
    val weekJumpToken: Long = 0L
)

sealed interface EcardManualSyncResult {
    data class Success(val summary: EcardSyncSummary) : EcardManualSyncResult
    data object NeedLogin : EcardManualSyncResult
    data class Failed(val message: String) : EcardManualSyncResult
}

data class EcardSyncNotice(val text: String, val needsLogin: Boolean = false)

data class EcardSyncSummary(
    val outcome: ScheduleRepository.EcardSyncOutcome,
    val sections: EcardSyncSections
) {
    fun message(): String {
        fun billStatus(label: String, status: EcardFetchStatus) = when (status) {
            EcardFetchStatus.COMPLETE -> "${label}流水已查完"
            EcardFetchStatus.PARTIAL -> "${label}流水仅同步部分"
            EcardFetchStatus.FAILED -> "${label}流水查询失败"
            EcardFetchStatus.SKIPPED -> "${label}流水未查询"
        }
        return buildList {
            add(outcome.updatedBalance?.let { "余额 ¥${CampusLogic.formatMoney(it)}" } ?: "余额未更新")
            add(billStatus("本月", sections.currentBills))
            add(billStatus("上月", sections.previousBills))
            if (outcome.addedRecords > 0) add("新增 ${outcome.addedRecords} 条")
            add(when (sections.electricity) {
                EcardFetchStatus.COMPLETE -> "余电 ${CampusLogic.formatDecimal(outcome.syncedElectricityKwh ?: 0.0)} 度"
                EcardFetchStatus.SKIPPED -> "余电未查询"
                else -> "余电查询失败"
            })
        }.joinToString(" · ")
    }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as KeJianApplication
    private val repository: ScheduleRepository = app.repository
    private val settingsStore = app.settingsStore
    private val navigation = MutableStateFlow(NavigationState())
    private val initializedFlow = MutableStateFlow(false)
    private val reminderRefreshTick = MutableStateFlow(0L)
    private val ecardSyncingFlow = MutableStateFlow(false)
    val ecardSyncing: StateFlow<Boolean> = ecardSyncingFlow.asStateFlow()
    private val ecardSyncNoticeFlow = MutableStateFlow<EcardSyncNotice?>(null)
    val ecardSyncNotice: StateFlow<EcardSyncNotice?> = ecardSyncNoticeFlow.asStateFlow()
    private var lastAutoEcardSyncAtMs = 0L
    private var startupUpdateCheckStarted = false
    private val checkingUpdateFlow = MutableStateFlow(false)
    internal val checkingUpdate = checkingUpdateFlow.asStateFlow()
    private val availableUpdateFlow = MutableStateFlow<AppUpdateInfo?>(null)
    internal val availableUpdate = availableUpdateFlow.asStateFlow()
    internal val autoCheckUpdateEnabled = settingsStore.updatePreferences
        .map { it.autoCheckEnabled }
        .catch { if (it is IOException) emit(false) else throw it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private val snapshotFlow = combine(
        repository.courses,
        repository.sessions,
        repository.dayOverrides,
        repository.sessionExceptions,
        combine(repository.exams, repository.courseTodos) { exams, todos -> exams to todos }
    ) { courses, sessions, dayOverrides, sessionExceptions, (exams, courseTodos) ->
        ScheduleSnapshot(courses, sessions, dayOverrides, sessionExceptions, exams, courseTodos)
    }

    private val secondClassFlow = combine(
        repository.secondClassConfig,
        repository.secondClassRecords,
        repository.campusActivities
    ) { config, records, activities ->
        Triple(config, records, activities)
    }

    private val campusFlow = combine(
        repository.grades,
        repository.cardRecords,
        repository.electricityReadings,
        combine(
            repository.campusProfile,
            repository.appearanceSettings,
            repository.archivedSemesters
        ) { profile, appearance, archives ->
            Triple(profile, appearance, archives)
        },
        secondClassFlow
    ) { grades, records, readings, (profile, appearance, archives), (scConfig, scRecords, scActivities) ->
        CampusSnapshot(
            grades = grades,
            cardRecords = records,
            electricityReadings = readings,
            campusProfile = profile,
            appearanceSettings = appearance,
            archivedSemesters = archives,
            secondClassConfig = scConfig,
            secondClassRecords = scRecords,
            campusActivities = scActivities
        )
    }

    private val settingsReminderFlow = combine(
        snapshotFlow,
        repository.settings,
        repository.reminderSettings,
        reminderRefreshTick
    ) { snap, settings, reminder, _ ->
        val now = LocalDateTime.now()
        val nextReminder = if (reminder.enabled) {
            ScheduleLogic.nextReminderEvent(
                now = now,
                courses = snap.courses,
                sessions = snap.sessions,
                settings = settings,
                minutesBefore = reminder.minutesBefore,
                dayOverrides = snap.dayOverrides,
                sessionExceptions = snap.sessionExceptions,
                includeActivities = reminder.activityReminderEnabled
            )
        } else {
            null
        }
        val nextExamReminder = ScheduleLogic.nextExamReminderEvent(now, snap.exams, reminder)
        SettingsReminderSnapshot(
            settings = settings,
            reminderSettings = reminder,
            nextReminder = nextReminder,
            nextExamReminder = nextExamReminder
        )
    }

    val state = combine(
        snapshotFlow,
        campusFlow,
        settingsReminderFlow,
        navigation,
        initializedFlow
    ) { snap, campus, sr, nav, initialized ->
        val monday = runCatching { LocalDate.parse(sr.settings.firstWeekMonday) }
            .getOrElse { LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        val today = LocalDate.now()
        val rawWeek = ScheduleLogic.teachingWeek(today, monday)
        val visibleCurrent = rawWeek.coerceIn(1, sr.settings.totalWeeks)
        UiState(
            loading = !initialized,
            courses = snap.courses,
            sessions = snap.sessions,
            dayOverrides = snap.dayOverrides,
            sessionExceptions = snap.sessionExceptions,
            exams = snap.exams,
            courseTodos = snap.courseTodos,
            archivedSemesters = campus.archivedSemesters,
            grades = campus.grades,
            cardRecords = campus.cardRecords,
            electricityReadings = campus.electricityReadings,
            campusProfile = campus.campusProfile,
            secondClassConfig = campus.secondClassConfig,
            secondClassRecords = campus.secondClassRecords,
            campusActivities = campus.campusActivities,
            appearanceSettings = campus.appearanceSettings,
            settings = sr.settings,
            reminderSettings = sr.reminderSettings,
            nextReminder = sr.nextReminder,
            nextExamReminder = sr.nextExamReminder,
            selectedTab = nav.tab,
            selectedWeek = if (nav.selectedWeek == 0) visibleCurrent else nav.selectedWeek.coerceIn(1, sr.settings.totalWeeks),
            currentWeek = rawWeek,
            weekJumpToken = nav.weekJumpToken
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    init {
        viewModelScope.launch {
            try {
                repository.ensureSampleData()
            } finally {
                initializedFlow.value = true
            }
            launch {
                runCatching { ReminderScheduler.sync(app) }
            }
        }
    }

    fun selectTab(tab: Int) { navigation.value = navigation.value.copy(tab = tab) }

    internal fun startAutomaticUpdateCheck() {
        if (startupUpdateCheckStarted) return
        startupUpdateCheckStarted = true
        checkForUpdates(manual = false)
    }

    internal fun checkForUpdates(manual: Boolean, onMessage: (String) -> Unit = {}) {
        if (!checkingUpdateFlow.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                if (!manual) {
                    val prefs = settingsStore.updatePreferences.first()
                    if (!shouldAutoCheckUpdate(prefs.autoCheckEnabled, prefs.lastCheckedAtMs, System.currentTimeMillis())) {
                        return@launch
                    }
                }
                when (val outcome = AppUpdateChecker.fetchLatestRelease(BuildConfig.VERSION_NAME)) {
                    UpdateCheckOutcome.UpToDate -> {
                        settingsStore.recordUpdateCheck(System.currentTimeMillis())
                        if (manual) onMessage("当前已是最新版 v${BuildConfig.VERSION_NAME}")
                    }
                    is UpdateCheckOutcome.UpdateAvailable -> {
                        val prefs = settingsStore.recordUpdateCheck(System.currentTimeMillis())
                        if ((manual || prefs.autoCheckEnabled) &&
                            AppUpdateChecker.shouldPromptForUpdate(outcome.info.versionName, prefs.ignoredVersion, manual)
                        ) {
                            availableUpdateFlow.value = outcome.info
                        }
                    }
                    is UpdateCheckOutcome.Error -> if (manual) onMessage(outcome.message)
                }
            } catch (_: IOException) {
                if (manual) onMessage("无法读取或保存更新设置，请稍后再试。")
            } finally {
                checkingUpdateFlow.value = false
            }
        }
    }

    internal fun ignoreUpdateVersion(versionName: String, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            try {
                settingsStore.setIgnoredUpdateVersion(versionName)
                if (availableUpdateFlow.value?.versionName == versionName) dismissUpdateDialog()
            } catch (_: IOException) {
                onMessage("无法保存忽略设置，请稍后再试。")
            }
        }
    }

    internal fun dismissUpdateDialog() {
        availableUpdateFlow.value = null
    }

    internal fun setAutoCheckUpdateEnabled(enabled: Boolean, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            try {
                settingsStore.setAutoCheckUpdateEnabled(enabled)
            } catch (_: IOException) {
                onMessage("无法保存自动检查设置，请稍后再试。")
            }
        }
    }

    fun selectWeek(week: Int) { navigation.value = navigation.value.copy(selectedWeek = week) }
    fun openCurrentWeekTab() {
        navigation.value = NavigationState(
            tab = 1,
            selectedWeek = 0,
            weekJumpToken = navigation.value.weekJumpToken + 1L
        )
    }

    suspend fun saveCourse(input: CourseInput): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            require(input.name.isNotBlank()) { "请填写课程名" }
            val currentSettings = repository.settings.first()
            val courseId = input.id ?: UUID.randomUUID().toString()
            val portalSectionId = input.id?.let { id ->
                repository.courses.first().firstOrNull { it.id == id }?.portalSectionId
            }
            if (input.kind == CourseKind.ONLINE) {
                require(input.startWeek in 1..currentSettings.totalWeeks) {
                    "起始周请在 1 到 ${currentSettings.totalWeeks} 之间"
                }
                require(input.endWeek in input.startWeek..currentSettings.totalWeeks) {
                    "结束周必须不早于起始周且不超过 ${currentSettings.totalWeeks}"
                }
                require(input.completedTasks >= 0 && input.totalTasks >= 0) { "任务数不能为负数" }
                val cleanDeadline = input.deadlineDate.trim()
                if (cleanDeadline.isNotBlank()) {
                    runCatching { LocalDate.parse(cleanDeadline) }
                        .getOrElse { error("截止日期请写成 2026-12-20") }
                }
                val course = CourseEntity(
                    id = courseId,
                    name = input.name.trim(),
                    teacher = input.teacher.trim(),
                    location = input.location.trim(),
                    colorIndex = input.colorIndex,
                    note = input.note.trim(),
                    kind = CourseKind.ONLINE,
                    platform = input.platform.trim(),
                    startWeek = input.startWeek,
                    endWeek = input.endWeek,
                    deadlineDate = cleanDeadline,
                    completedTasks = if (input.totalTasks > 0) input.completedTasks.coerceAtMost(input.totalTasks) else input.completedTasks,
                    totalTasks = input.totalTasks,
                    lastCheckedWeek = input.lastCheckedWeek,
                    portalSectionId = portalSectionId
                )
                repository.saveCourse(course, emptyList())
                return@runCatching
            }

            require(input.sessions.isNotEmpty()) { "至少添加一个上课时间" }
            val periodCount = currentSettings.periods.size
            val built = input.sessions.mapIndexed { index, item ->
                require(item.weekday in 1..7) { "第 ${index + 1} 个上课时间的星期不正确" }
                require(item.startPeriod in 1..periodCount) {
                    "第 ${index + 1} 个上课时间的开始节次必须在 1 到 $periodCount 之间"
                }
                require(item.endPeriod in 1..periodCount) {
                    "第 ${index + 1} 个上课时间的结束节次必须在 1 到 $periodCount 之间"
                }
                require(item.endPeriod >= item.startPeriod) {
                    "第 ${index + 1} 个上课时间的结束节次不能小于开始节次"
                }
                val weeks = ScheduleLogic.parseWeeks(item.weekText, currentSettings.totalWeeks).getOrElse { throw it }
                SessionEntity(
                    id = item.id.ifBlank { UUID.randomUUID().toString() },
                    courseId = courseId,
                    weekday = item.weekday,
                    startPeriod = item.startPeriod,
                    endPeriod = item.endPeriod,
                    weekType = item.weekType,
                    weeks = weeks
                ).also {
                    require(ScheduleLogic.effectiveWeeks(it).isNotEmpty()) { "单双周规则过滤后没有任何上课周" }
                }
            }
            for (i in built.indices) {
                for (j in i + 1 until built.size) {
                    require(!ScheduleLogic.hasConflict(built[i], built[j])) { "这门课自己的两个上课时间有冲突" }
                }
            }
            if (!input.allowConflict) {
                val existing = repository.sessions.first().filter { it.courseId != courseId }
                val courseList = repository.courses.first()
                for (candidate in built) {
                    val conflict = existing.firstOrNull { ScheduleLogic.hasConflict(candidate, it) }
                    if (conflict != null) {
                        val other = courseList.firstOrNull { it.id == conflict.courseId }?.name ?: "另一门课"
                        error("与“$other”在${weekdayName(conflict.weekday)}的上课时间冲突")
                    }
                }
            }
            val course = CourseEntity(
                id = courseId,
                name = input.name.trim(),
                teacher = input.teacher.trim(),
                location = input.location.trim(),
                colorIndex = input.colorIndex,
                note = input.note.trim(),
                kind = if (input.kind == CourseKind.ACTIVITY) CourseKind.ACTIVITY else CourseKind.SCHEDULED,
                portalSectionId = portalSectionId
            )
            repository.saveCourse(course, built)
        }
    }

    suspend fun saveAppearanceSettings(value: AppearanceSettings) {
        val prev = repository.currentAppearanceSettings()
        repository.saveAppearanceSettings(value)
        if (prev.widgetBackgroundAlpha != value.widgetBackgroundAlpha ||
            prev.widgetUseDynamicColor != value.widgetUseDynamicColor ||
            prev.showWeekTeacher != value.showWeekTeacher ||
            prev.showNonCurrentWeekCourses != value.showNonCurrentWeekCourses
        ) {
            KeJianWidgetProvider.updateAll(app)
        }
    }

    suspend fun importCustomBackground(uri: Uri): Result<Unit> = runCatching {
        val savedPath = BackgroundImageStorage.importBackgroundImage(app, uri).getOrThrow()
        val current = repository.appearanceSettings.first()
        repository.saveAppearanceSettings(
            current.copy(
                customBackgroundEnabled = true,
                backgroundImagePath = savedPath
            )
        )
    }

    suspend fun clearCustomBackground() {
        BackgroundImageStorage.clearBackgroundImages(app)
        val current = repository.appearanceSettings.first()
        repository.saveAppearanceSettings(
            current.copy(
                customBackgroundEnabled = false,
                backgroundImagePath = ""
            )
        )
    }

    fun deleteCourse(id: String) { viewModelScope.launch { repository.deleteCourse(id) } }
    fun clearAll() { viewModelScope.launch { repository.clearAll() } }
    fun restoreSample() { viewModelScope.launch { repository.restoreSample() } }

    suspend fun saveDayOverride(input: DayOverrideInput): Result<Int> = withContext(Dispatchers.Default) {
        runCatching {
            val currentSettings = repository.settings.first()
            val startDate = runCatching { LocalDate.parse(input.startDateText.trim()) }
                .getOrElse { error("日期请写成 2026-10-01") }
            val trimmedNote = input.note.trim()

            if (input.type == DayOverrideType.SKIP) {
                val endDate = if (input.editingOriginalDate == null && input.endDateText.isNotBlank()) {
                    runCatching { LocalDate.parse(input.endDateText.trim()) }
                        .getOrElse { error("结束日期请写成 2026-10-03") }
                } else {
                    startDate
                }
                require(!endDate.isBefore(startDate)) { "结束日期不能早于开始日期" }
                val days = ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1
                require(days <= 31) { "单次连续放假最多支持 31 天，请分段添加" }
                val items = (0 until days).map { offset ->
                    DayOverrideEntity(
                        date = startDate.plusDays(offset.toLong()).toString(),
                        type = DayOverrideType.SKIP,
                        note = trimmedNote
                    )
                }
                val newDateSet = items.map { it.date }.toSet()
                val oldDate = input.editingOriginalDate
                if (oldDate != null && oldDate !in newDateSet) {
                    repository.deleteDayOverride(oldDate)
                }
                repository.saveDayOverrides(items)
                days
            } else {
                require(input.targetWeek in 1..currentSettings.totalWeeks) {
                    "目标周次请在 1 到 ${currentSettings.totalWeeks} 之间"
                }
                require(input.targetWeekday in 1..7) { "目标星期不正确" }
                val cleanTargetDate = if (input.targetDateText.isNotBlank()) {
                    runCatching { LocalDate.parse(input.targetDateText.trim()).toString() }
                        .getOrElse { error("被补课日期请写成 2026-10-01") }
                } else {
                    ""
                }
                val oldDate = input.editingOriginalDate
                val item = DayOverrideEntity(
                    date = startDate.toString(),
                    type = DayOverrideType.MAKEUP,
                    targetWeek = input.targetWeek,
                    targetWeekday = input.targetWeekday,
                    targetDate = cleanTargetDate,
                    note = trimmedNote
                )
                if (oldDate != null && oldDate != item.date) {
                    repository.deleteDayOverride(oldDate)
                }
                repository.saveDayOverride(item)
                1
            }
        }
    }

    suspend fun importSit2026FallOverrides(): Int {
        val rules = SampleData.sit2026FallOverrides()
        repository.saveDayOverrides(rules)
        return rules.size
    }

    fun deleteDayOverride(date: String) {
        viewModelScope.launch { repository.deleteDayOverride(date) }
    }

    fun cancelSingleSession(date: LocalDate, sessionId: String) {
        viewModelScope.launch {
            val dateStr = date.toString()
            val existing = state.value.sessionExceptions.firstOrNull { it.date == dateStr && it.sessionId == sessionId }
            repository.saveSessionException(
                SessionExceptionEntity(
                    date = dateStr,
                    sessionId = sessionId,
                    cancelled = true,
                    overrideLocation = existing?.overrideLocation.orEmpty()
                )
            )
        }
    }

    fun saveSessionLocationOverride(date: LocalDate, sessionId: String, location: String) {
        viewModelScope.launch {
            val dateStr = date.toString()
            val trimmed = location.trim()
            val existing = state.value.sessionExceptions.firstOrNull { it.date == dateStr && it.sessionId == sessionId }
            val stillCancelled = existing?.cancelled ?: false
            if (trimmed.isBlank() && !stillCancelled) {
                repository.deleteSessionException(dateStr, sessionId)
            } else {
                repository.saveSessionException(
                    SessionExceptionEntity(
                        date = dateStr,
                        sessionId = sessionId,
                        cancelled = stillCancelled,
                        overrideLocation = trimmed
                    )
                )
            }
        }
    }

    fun deleteSessionException(date: String, sessionId: String) {
        viewModelScope.launch { repository.deleteSessionException(date, sessionId) }
    }

    suspend fun saveExam(input: ExamInput): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val title = input.title.trim()
            require(title.isNotBlank()) { "请填写考试名称" }
            val date = runCatching { LocalDate.parse(input.dateText.trim()) }
                .getOrElse { error("日期请写成 2026-12-20") }
            val start = runCatching { LocalTime.parse(input.startTimeText.trim()) }
                .getOrElse { error("开始时间请写成 09:00") }
            val end = runCatching { LocalTime.parse(input.endTimeText.trim()) }
                .getOrElse { error("结束时间请写成 11:00") }
            require(end.isAfter(start)) { "结束时间必须晚于开始时间" }
            val exam = ExamEntity(
                id = input.id ?: UUID.randomUUID().toString(),
                title = title,
                courseId = input.courseId,
                date = date.toString(),
                startTime = start.toString().take(5),
                endTime = end.toString().take(5),
                location = input.location.trim(),
                note = input.note.trim(),
                colorIndex = input.colorIndex
            )
            repository.saveExam(exam)
        }
    }

    fun deleteExam(id: String) {
        viewModelScope.launch { repository.deleteExam(id) }
    }

    suspend fun saveCourseTodo(
        courseId: String,
        title: String,
        dueDate: String,
        existing: CourseTodoEntity? = null
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val cleanTitle = title.trim()
            require(cleanTitle.isNotBlank()) { "请填写作业或待办内容" }
            val cleanDue = dueDate.trim()
            if (cleanDue.isNotBlank()) {
                runCatching { LocalDate.parse(cleanDue) }
                    .getOrElse { error("截止日期请写成 2026-12-20") }
            }
            val item = (existing ?: CourseTodoEntity(
                courseId = courseId,
                title = cleanTitle,
                dueDate = cleanDue,
                createdAt = LocalDateTime.now().toString().take(16)
            )).copy(
                title = cleanTitle,
                dueDate = cleanDue
            )
            repository.saveCourseTodo(item)
        }
    }

    fun toggleCourseTodo(todo: CourseTodoEntity) {
        viewModelScope.launch {
            repository.saveCourseTodo(todo.copy(completed = !todo.completed))
        }
    }

    fun deleteCourseTodo(id: String) {
        viewModelScope.launch { repository.deleteCourseTodo(id) }
    }

    suspend fun saveSemester(firstMonday: String, totalWeeks: Int): Result<Unit> = runCatching {
        val date = runCatching { LocalDate.parse(firstMonday) }.getOrElse { error("日期请写成 2026-09-07") }
        require(date.dayOfWeek == DayOfWeek.MONDAY) { "这里要填第一周的周一，不是第一天上课的日期" }
        require(totalWeeks in 1..60) { "总周数请在 1 到 60 之间" }
        val usedMax = repository.sessions.first().maxOfOrNull { s -> s.weeks.maxOrNull() ?: 0 } ?: 0
        require(totalWeeks >= usedMax) { "现有课程用到了第 $usedMax 周，总周数不能更小" }
        val overrideMax = repository.dayOverrides.first()
            .filter { it.type == DayOverrideType.MAKEUP }
            .maxOfOrNull { it.targetWeek } ?: 0
        require(totalWeeks >= overrideMax) { "有调休记录用到了第 $overrideMax 周，总周数不能更小" }
        val currentSettings = repository.settings.first()
        repository.saveSettings(currentSettings.copy(firstWeekMonday = date.toString(), totalWeeks = totalWeeks))
        selectWeek(ScheduleLogic.teachingWeek(LocalDate.now(), date).coerceIn(1, totalWeeks))
    }

    suspend fun savePeriods(periods: List<PeriodTime>): Result<Unit> = runCatching {
        require(periods.size in 1..20) { "每天节次数请在 1 到 20 之间" }
        periods.forEachIndexed { index, period ->
            val start = runCatching { LocalTime.parse(period.start) }.getOrElse { error("第 ${index + 1} 节开始时间请写成 08:00") }
            val end = runCatching { LocalTime.parse(period.end) }.getOrElse { error("第 ${index + 1} 节结束时间请写成 08:45") }
            require(end > start) { "第 ${index + 1} 节结束时间必须晚于开始时间" }
        }
        val usedMax = repository.sessions.first().maxOfOrNull { it.endPeriod } ?: 0
        require(periods.size >= usedMax) { "现有课程用到了第 $usedMax 节，不能直接删掉" }
        val currentSettings = repository.settings.first()
        repository.saveSettings(currentSettings.copy(periods = periods.mapIndexed { i, p -> p.copy(period = i + 1) }))
    }

    suspend fun exportBackup(uri: Uri): Result<Unit> = runCatching {
        repository.exportBackup(uri)
    }

    suspend fun previewBackupImport(uri: Uri): Result<BackupImportPreview> = repository.previewBackupImport(uri)

    suspend fun restoreBackup(
        preview: BackupImportPreview,
        archiveMode: BackupArchiveRestoreMode,
        secondClassMode: BackupSecondClassRestoreMode = repository.defaultSecondClassRestoreMode(preview.backup)
    ): Result<Unit> = repository.restoreBackup(preview.backup, archiveMode, secondClassMode)

    suspend fun readSecondClassSyncEpoch(): Long = repository.readSecondClassSyncEpoch()

    suspend fun syncSecondClassSummaryFromPortalJson(
        rawJson: String,
        expectedSyncEpoch: Long?
    ): Result<String> {
        val snapshot = SitPortalParser.parseSecondClassSummaryJson(rawJson)
            .getOrElse { return Result.failure(it) }
        val epoch = expectedSyncEpoch ?: repository.readSecondClassSyncEpoch()
        val applied = repository.applySecondClassSummarySync(snapshot, epoch)
        if (!applied) {
            return Result.failure(IllegalStateException("同步请求已过期（账号或备份已变更），请重新点击同步"))
        }
        val effText = SecondClassLogic.formatCredits(snapshot.effectiveCreditsScaled)
        val rawText = SecondClassLogic.formatCredits(snapshot.totalScoreScaled)
        return Result.success("已同步第二课堂学分：学校认定 $effText 分（原始得分 $rawText）")
    }

    suspend fun syncSecondClassRecordsFromPortalJson(
        rawJson: String,
        expectedSyncEpoch: Long?
    ): Result<String> {
        val parsed = SitPortalParser.parseSecondClassRecordsJson(rawJson)
            .getOrElse { return Result.failure(it) }
        val epoch = expectedSyncEpoch ?: repository.readSecondClassSyncEpoch()
        val outcome = repository.mergeSecondClassRecordsSync(parsed, epoch)
            ?: return Result.failure(IllegalStateException("同步请求已过期（账号或备份已变更），请重新点击同步"))
        val partialNote = if (outcome.status == com.zeder11.kejian.sit.SecondClassSyncStatus.PARTIAL) "（当前页部分同步，可翻页后继续同步）" else ""
        val linkedNote = if (outcome.linkedEstimateCount > 0) " · 关联 ${outcome.linkedEstimateCount} 条本地估算" else ""
        return Result.success("认定明细已合并：新增 ${outcome.addedCount} 条，更新 ${outcome.updatedCount} 条$linkedNote$partialNote")
    }

    suspend fun syncAppliedActivitiesFromPortalJson(
        rawJson: String,
        expectedSyncEpoch: Long?
    ): Result<String> {
        val parsed = SitPortalParser.parseAppliedActivitiesJson(rawJson)
            .getOrElse { return Result.failure(it) }
        val epoch = expectedSyncEpoch ?: repository.readSecondClassSyncEpoch()
        val outcome = repository.mergeAppliedActivitiesSync(parsed, epoch)
            ?: return Result.failure(IllegalStateException("同步请求已过期（账号或备份已变更），请重新点击同步"))
        val details = buildList {
            if (outcome.addedCount > 0) add("新增 ${outcome.addedCount} 项")
            if (outcome.updatedCount > 0) add("更新 ${outcome.updatedCount} 项")
            if (outcome.detailEnrichedCount > 0) add("自动补齐时间 ${outcome.detailEnrichedCount} 项")
            if (outcome.rescheduledCount > 0) add("改期 ${outcome.rescheduledCount} 项")
            if (outcome.cancelledCount > 0) add("取消 ${outcome.cancelledCount} 项")
        }.ifEmpty { listOf("已是最新") }.joinToString(" · ")
        val tip = if (outcome.detailEnrichedCount == 0 && parsed.detailMatchedCount == 0) {
            "（点开某条活动的「查看」再同步可自动补齐举办时间与地点）"
        } else ""
        return Result.success("已报名活动同步完成：$details$tip")
    }

    suspend fun syncAllSecondClassDetailed(
        rawJson: String,
        expectedSyncEpoch: Long?
    ): Result<GuidedSecondClassResult> {
        val parsed = SitPortalParser.parseSecondClassAllJson(rawJson)
            .getOrElse { return Result.failure(it) }
        val epoch = expectedSyncEpoch ?: repository.readSecondClassSyncEpoch()
        val batch = repository.applySecondClassAllSync(parsed, epoch)
        when (batch.rejected) {
            ScheduleRepository.SecondClassSyncRejectReason.STALE_EPOCH ->
                return Result.failure(IllegalStateException("同步请求已过期（账号或备份已变更），请重新同步"))
            ScheduleRepository.SecondClassSyncRejectReason.UNIDENTIFIED_ACCOUNT ->
                return Result.failure(IllegalStateException("当前页面未识别到学号，为避免混入已绑定账号数据，未写入"))
            ScheduleRepository.SecondClassSyncRejectReason.CONFLICTING_ACCOUNT_IN_BATCH ->
                return Result.failure(IllegalStateException("同步结果包含不一致的学号，已取消写入"))
            null -> Unit
        }
        return Result.success(GuidedPortalSyncReducer.buildSecondClassGuidedResult(parsed, batch))
    }

    suspend fun syncAllSecondClassFromPortalJson(
        rawJson: String,
        expectedSyncEpoch: Long?
    ): Result<String> = syncAllSecondClassDetailed(rawJson, expectedSyncEpoch).map { it.summaryMessage }

    suspend fun saveSecondClassRubric(rubric: SecondClassRubric): Result<Unit> = runCatching {
        repository.saveSecondClassRubric(rubric)
    }

    suspend fun saveSecondClassRecord(
        id: String?,
        title: String,
        category: SecondClassCategory,
        subCategory: String,
        creditsText: String,
        status: SecondClassRecordStatus,
        schoolYear: String = "",
        semester: String = "",
        note: String = ""
    ): Result<Unit> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return Result.failure(IllegalArgumentException("请填写活动或项目名称"))
        val scaled = SecondClassLogic.parseCreditsScaled(creditsText)
            ?: return Result.failure(IllegalArgumentException("请填写有效的学分数值（例如 0.15）"))
        val existing = id?.let { targetId -> state.value.secondClassRecords.firstOrNull { it.id == targetId } }
        val entity = SecondClassRecordEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            schoolRecordId = existing?.schoolRecordId,
            linkedRecordId = existing?.linkedRecordId,
            title = cleanTitle,
            category = category,
            subCategory = subCategory.trim(),
            creditsScaled = scaled,
            status = status,
            source = existing?.source ?: "manual",
            schoolYear = schoolYear.trim(),
            semester = semester.trim(),
            createdAt = existing?.createdAt?.ifBlank { LocalDateTime.now().withNano(0).toString() }
                ?: LocalDateTime.now().withNano(0).toString(),
            note = note.trim()
        )
        repository.saveSecondClassRecord(entity)
        return Result.success(Unit)
    }

    fun deleteSecondClassRecord(id: String) {
        viewModelScope.launch { repository.deleteSecondClassRecord(id) }
    }

    suspend fun saveCampusActivity(
        id: String?,
        title: String,
        category: SecondClassCategory,
        subCategory: String,
        dateText: String,
        startTimeText: String,
        endTimeText: String,
        location: String,
        expectedCreditsText: String,
        showInSchedule: Boolean,
        reminderEnabled: Boolean = false,
        remindEvaluate: Boolean = false,
        schoolStatus: CampusActivityStatus = CampusActivityStatus.REGISTERED,
        note: String = ""
    ): Result<Unit> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return Result.failure(IllegalArgumentException("请填写活动名称"))
        val cleanDate = dateText.trim().ifBlank { null }
        val cleanStart = startTimeText.trim().ifBlank { null }
        val cleanEnd = endTimeText.trim().ifBlank { null }
        if (cleanDate != null) {
            runCatching { LocalDate.parse(cleanDate) }.getOrElse {
                return Result.failure(IllegalArgumentException("日期格式应为 YYYY-MM-DD，例如 2026-11-26"))
            }
        }
        val parsedStart = cleanStart?.let {
            runCatching { LocalTime.parse(it) }.getOrElse {
                return Result.failure(IllegalArgumentException("开始时间格式应为 HH:mm，例如 14:00"))
            }
        }
        val parsedEnd = cleanEnd?.let {
            runCatching { LocalTime.parse(it) }.getOrElse {
                return Result.failure(IllegalArgumentException("结束时间格式应为 HH:mm，例如 16:00"))
            }
        }
        if ((cleanStart != null || cleanEnd != null) && (cleanDate == null || parsedStart == null || parsedEnd == null)) {
            return Result.failure(IllegalArgumentException("如果要排入课表，请同时填写完整的日期、开始时间和结束时间；或全部留空先放入「待安排」"))
        }
        if (parsedStart != null && parsedEnd != null && !parsedEnd.isAfter(parsedStart)) {
            return Result.failure(IllegalArgumentException("结束时间必须晚于开始时间"))
        }
        val creditsScaled = if (expectedCreditsText.isBlank()) {
            0
        } else {
            SecondClassLogic.parseCreditsScaled(expectedCreditsText)
                ?: return Result.failure(IllegalArgumentException("预计学分格式不正确，例如 0.15"))
        }
        val existing = id?.let { targetId -> state.value.campusActivities.firstOrNull { it.id == targetId } }
        val entity = CampusActivityEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            schoolEventId = existing?.schoolEventId,
            title = cleanTitle,
            category = category,
            subCategory = subCategory.trim(),
            registeredAt = existing?.registeredAt?.ifBlank { LocalDateTime.now().withNano(0).toString() }
                ?: LocalDateTime.now().withNano(0).toString(),
            date = cleanDate,
            startTime = cleanStart,
            endTime = cleanEnd,
            location = location.trim(),
            expectedCreditsScaled = creditsScaled,
            schoolStatus = schoolStatus,
            showInSchedule = showInSchedule,
            reminderEnabled = reminderEnabled,
            remindEvaluate = remindEvaluate,
            source = existing?.source ?: "manual",
            note = note.trim()
        )
        repository.saveCampusActivity(entity)
        return Result.success(Unit)
    }

    fun deleteCampusActivity(id: String) {
        viewModelScope.launch { repository.deleteCampusActivity(id) }
    }

    suspend fun importBackup(uri: Uri): Result<Unit> = repository.importBackup(uri)

    suspend fun exportIcs(uri: Uri): Result<Unit> = runCatching {
        repository.exportIcs(uri)
    }

    suspend fun exportArchivedSemesterIcs(uri: Uri, archive: ArchivedSemesterEntity): Result<Unit> = runCatching {
        repository.exportArchivedSemesterIcs(uri, archive)
    }

    suspend fun exportArchivedSemesterIcs(uri: Uri, archiveId: String): Result<Unit> = runCatching {
        repository.exportArchivedSemesterIcs(uri, archiveId)
    }

    fun decodeArchivedPayload(snapshotJson: String): Result<ArchivedSemesterPayload> = runCatching {
        repository.decodeArchivePayload(snapshotJson)
    }

    fun deleteArchivedSemester(id: String) {
        viewModelScope.launch { repository.deleteArchivedSemester(id) }
    }

    suspend fun previewCsvForNewSemester(uri: Uri, newSettings: SemesterSettings): Result<CsvImportPreview> =
        withContext(Dispatchers.Default) {
            val raw = repository.readCsvText(uri).getOrElse { return@withContext Result.failure(it) }
            runCatching {
                CsvScheduleCodec.parseCsv(
                    rawText = raw,
                    existingCourses = emptyList(),
                    existingSessions = emptyList(),
                    settings = newSettings,
                    replaceAll = true,
                    allowConflict = false
                )
            }
        }

    suspend fun startNewSemester(
        archiveCurrent: Boolean,
        archiveName: String,
        newSettings: SemesterSettings,
        csvPreview: CsvImportPreview? = null
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val monday = runCatching { LocalDate.parse(newSettings.firstWeekMonday.trim()) }
                .getOrElse { error("新学期第一周日期请写成 2027-02-22") }
            require(monday.dayOfWeek == DayOfWeek.MONDAY) { "新学期第一天必须是周一" }
            require(newSettings.totalWeeks in 1..60) { "新学期总周数请在 1 到 60 之间" }
            require(newSettings.periods.isNotEmpty()) { "请先选择新学期作息时间" }
            if (archiveCurrent) {
                require(archiveName.trim().isNotBlank()) { "请填写要归档的当前学期名称" }
            }
            val cleanSettings = newSettings.copy(firstWeekMonday = monday.toString())
            val (newCourses, newSessions) = if (csvPreview != null) {
                CsvScheduleCodec.buildImportData(csvPreview, emptyList(), emptyList())
            } else {
                emptyList<CourseEntity>() to emptyList()
            }
            repository.archiveAndStartNewSemester(
                archiveCurrent = archiveCurrent,
                archiveName = archiveName.trim(),
                newSettings = cleanSettings,
                newCourses = newCourses,
                newSessions = newSessions
            )
            selectWeek(ScheduleLogic.teachingWeek(LocalDate.now(), monday).coerceIn(1, cleanSettings.totalWeeks))
        }
    }

    suspend fun saveReminderSettings(settings: ReminderSettings) {
        repository.saveReminderSettings(settings)
    }

    fun refreshReminders() {
        reminderRefreshTick.value += 1L
        viewModelScope.launch { ReminderScheduler.sync(app) }
    }

    suspend fun exportCsvTemplate(uri: Uri): Result<Unit> = runCatching {
        repository.exportCsvTemplate(uri)
    }

    suspend fun previewCsv(
        uri: Uri,
        replaceAll: Boolean = false,
        allowConflict: Boolean = false
    ): Result<CsvImportPreview> =
        withContext(Dispatchers.Default) {
            val raw = repository.readCsvText(uri).getOrElse { return@withContext Result.failure(it) }
            val courses = repository.courses.first()
            val sessions = repository.sessions.first()
            val settings = repository.settings.first()
            runCatching { CsvScheduleCodec.parseCsv(raw, courses, sessions, settings, replaceAll, allowConflict) }
        }

    suspend fun commitCsvImport(preview: CsvImportPreview): Result<Int> =
        withContext(Dispatchers.Default) {
            runCatching {
                val existingCourses = repository.courses.first()
                val existingSessions = repository.sessions.first()
                val (newCourses, newSessions) = CsvScheduleCodec.buildImportData(preview, existingCourses, existingSessions)
                repository.replaceSchedule(newCourses, newSessions)
                preview.validCount
            }
        }

    // ---- Campus Life & GPA ----

    suspend fun saveGrade(input: GradeInput): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val name = input.name.trim()
            require(name.isNotBlank()) { "请填写课程名称" }
            val credit = input.creditText.trim().toDoubleOrNull()
                ?: error("学分请填数字，例如 3.0")
            require(credit > 0.0 && credit <= 30.0) { "学分请在 0.1 到 30 之间" }
            val scoreText = input.scoreText.trim()
            require(scoreText.isNotBlank()) { "请填写成绩，例如 88 或 良" }
            val scoreNumeric = CampusLogic.parseScoreNumeric(scoreText)
            val customPoint = input.customPointText.trim().toDoubleOrNull()
            if (input.customPointText.isNotBlank() && (customPoint == null || customPoint < 0.0 || customPoint > 6.0)) {
                error("绩点请填 0 到 6 之间的数字")
            }
            val currentScale = repository.campusProfile.first().gpaScale
            val computedPoint = customPoint ?: CampusLogic.computeGradePoint(
                scoreText = scoreText,
                scoreNumeric = scoreNumeric,
                scale = if (currentScale == GpaScale.CUSTOM_STORED) GpaScale.SIT_4_0 else currentScale
            )
            repository.saveGrade(
                GradeEntity(
                    id = input.id ?: UUID.randomUUID().toString(),
                    name = name,
                    credit = credit,
                    scoreText = scoreText,
                    scoreNumeric = scoreNumeric,
                    gradePoint = computedPoint,
                    semester = input.semester.trim(),
                    courseNature = input.courseNature.trim(),
                    examType = input.examType.trim().ifBlank { "正常考试" },
                    includedInGpa = input.includedInGpa,
                    source = "manual"
                )
            )
        }
    }

    fun deleteGrade(id: String) {
        viewModelScope.launch { repository.deleteGrade(id) }
    }

    fun setGradeIncludedInGpa(grade: GradeEntity, included: Boolean) {
        viewModelScope.launch { repository.saveGrade(grade.copy(includedInGpa = included)) }
    }

    fun setGpaScale(scale: GpaScale) {
        viewModelScope.launch {
            val current = repository.campusProfile.first()
            repository.saveCampusProfile(current.copy(gpaScale = scale))
        }
    }

    suspend fun saveCampusSettings(profile: CampusProfile): Result<Unit> = runCatching {
        require(profile.pricePerKwh > 0.0 && profile.pricePerKwh <= 10.0) { "电费单价请填 0.01 到 10 元/度" }
        require(profile.lowElectricityKwh >= 0.0 && profile.lowElectricityKwh <= 500.0) { "预警阈值请在 0 到 500 度之间" }
        repository.saveCampusProfile(profile)
    }

    fun deleteCardRecord(id: String) {
        viewModelScope.launch { repository.deleteCardRecord(id) }
    }

    fun deleteElectricityReading(id: String) {
        viewModelScope.launch { repository.deleteElectricityReading(id) }
    }

    suspend fun readEcardSessionEpoch(): Long = repository.readEcardSession().sessionEpoch

    suspend fun isEcardSessionEpochValid(expectedEpoch: Long): Boolean =
        repository.isEcardSessionValid(expectedSessionEpoch = expectedEpoch)

    suspend fun syncEcardFromPortalJson(
        rawJson: String,
        expectedAccessToken: String? = null,
        expectedSessionEpoch: Long? = null,
        expectedRoomEpoch: Long? = null,
        expectedBoundRoomJson: String? = null,
        clearAutoSyncPause: Boolean = false
    ): Result<EcardSyncSummary> =
        withContext(Dispatchers.Default) {
            runCatching {
                val parsed = SitPortalParser.parseEcardSyncJson(rawJson).getOrThrow()
                val outcome = repository.applyEcardSync(
                    balanceYuan = parsed.balanceYuan,
                    studentId = parsed.studentId,
                    records = parsed.records,
                    syncedAt = LocalDateTime.now().toString().take(16),
                    electricityRoomLabel = parsed.electricityRoomLabel,
                    electricityRemainingKwh = parsed.electricityRemainingKwh,
                    sections = parsed.sections,
                    hasBoundRoomParams = null,
                    expectedAccessToken = expectedAccessToken,
                    expectedSessionEpoch = expectedSessionEpoch,
                    sessionAuthToken = parsed.authToken,
                    sessionBoundRoomJson = parsed.boundRoomParamsJson,
                    expectedRoomEpoch = expectedRoomEpoch,
                    expectedBoundRoomJson = expectedBoundRoomJson,
                    clearAutoSyncPause = clearAutoSyncPause
                )
                lastAutoEcardSyncAtMs = System.currentTimeMillis()
                if (outcome.triggeredLowElecAlert && outcome.syncedElectricityKwh != null) {
                    val profile = repository.campusProfile.first()
                    val price = profile.pricePerKwh.takeIf { it > 0.0 } ?: 0.60
                    ReminderScheduler.postLowElectricityAlert(
                        context = app,
                        roomLabel = outcome.electricityRoomLabel ?: profile.dormRoomLabel,
                        remainingKwh = outcome.syncedElectricityKwh,
                        remainingYuan = Math.round(outcome.syncedElectricityKwh * price * 100.0) / 100.0,
                        thresholdKwh = profile.lowElectricityKwh
                    )
                }
                ecardSyncNoticeFlow.value = if (outcome.accountSwitched && outcome.syncedElectricityKwh == null) {
                    EcardSyncNotice("已切换至学号 ${parsed.studentId.orEmpty()}，已隔离旧账单并重置宿舍绑定，请重新确认宿舍。", needsLogin = false)
                } else {
                    null
                }
                EcardSyncSummary(outcome, parsed.sections)
            }
        }

    private fun reportEcardSyncResult(result: EcardManualSyncResult): EcardManualSyncResult {
        ecardSyncNoticeFlow.value = when (result) {
            EcardManualSyncResult.NeedLogin -> EcardSyncNotice(
                "校园卡需要登录。校外先开 EasyConnect，再点「恢复校园卡」从「业务系统 → 校园卡业务」进入。",
                needsLogin = true
            )
            is EcardManualSyncResult.Failed -> EcardSyncNotice(result.message)
            is EcardManualSyncResult.Success -> null
        }
        return result
    }

    fun onPaymentTokenRefreshed(studentId: String, token: String, expectedSessionEpoch: Long? = null) {
        val clean = token.trim()
        val cleanId = studentId.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val commit = repository.commitEcardLoginSession(
                studentId = cleanId,
                accessToken = clean,
                expectedPreMintEpoch = expectedSessionEpoch,
                clearAutoSyncPause = true
            )
            if (!commit.committed) return@launch
            if (commit.switchedFrom != null) {
                lastAutoEcardSyncAtMs = 0L
                ecardSyncNoticeFlow.value = EcardSyncNotice(
                    "已切换至学号 $cleanId，已清空旧账单并重置宿舍绑定，请确认宿舍或重新同步。",
                    needsLogin = false
                )
            }
            if (ecardSyncNoticeFlow.value != null || commit.switchedFrom != null) {
                withTimeoutOrNull(5_000L) { ecardSyncingFlow.first { !it } }
                val syncRes = syncEcardDirect(auto = true, force = true)
                if (commit.switchedFrom != null && syncRes is EcardManualSyncResult.Success &&
                    syncRes.summary.outcome.syncedElectricityKwh == null
                ) {
                    ecardSyncNoticeFlow.value = EcardSyncNotice(
                        "已切换至学号 $cleanId，已隔离旧账单并重置宿舍绑定，请重新确认宿舍。",
                        needsLogin = false
                    )
                }
            }
        }
    }

    fun clearEcardPaymentSession() {
        viewModelScope.launch {
            EcardPaymentCodeClient.clearCachedToken()
            repository.clearEcardPaySession()
            lastAutoEcardSyncAtMs = 0L
            ecardSyncNoticeFlow.value = EcardSyncNotice(
                "已清除付款码凭据并退出校园卡会话。请重新登录或导入凭据。",
                needsLogin = true
            )
        }
    }

    private suspend fun tryMintTokenFromPayVault(
        expectedPreMintEpoch: Long? = null,
        clearAutoSyncPause: Boolean = false
    ): PayVaultMintResult? {
        val creds = readUsablePayVaultCredentials() ?: return null
        return when (val minted = EcardPaymentCodeClient.refreshToken(creds.custname, creds.stuempno, creds.password)) {
            is PayCodeOutcome.Ok -> {
                val commit = repository.commitEcardLoginSession(
                    studentId = creds.stuempno,
                    accessToken = minted.value,
                    expectedPreMintEpoch = expectedPreMintEpoch,
                    clearAutoSyncPause = clearAutoSyncPause
                )
                if (!commit.committed) null
                else PayVaultMintResult(accessToken = minted.value, mintedStudentId = creds.stuempno.trim())
            }
            is PayCodeOutcome.Failed -> null
        }
    }

    private suspend fun readUsablePayVaultCredentials(): EcardPayCredentials? {
        if (!EcardPaymentCodeClient.hasKey()) return null
        return try {
            EcardPayVault(app).read()?.takeIf { it.isUsable }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    suspend fun syncEcardDirect(auto: Boolean, force: Boolean = false): EcardManualSyncResult {
        if (!ecardSyncingFlow.compareAndSet(false, true)) {
            return EcardManualSyncResult.Failed("正在同步中")
        }
        var trackedEpoch: Long? = null
        return try {
            val initialPreSession = repository.readEcardSession()
            trackedEpoch = initialPreSession.sessionEpoch
            val preProfile = repository.campusProfile.first()
            if (auto && initialPreSession.autoSyncPaused && (!force || initialPreSession.accessToken.isBlank())) {
                return EcardManualSyncResult.Failed("已暂停自动同步")
            }
            val vaultCreds = readUsablePayVaultCredentials()
            val vaultMatchesProfile = vaultCreds == null ||
                preProfile.studentId.isBlank() ||
                preProfile.studentId.trim() == vaultCreds.stuempno.trim()
            val canAttemptForbiddenRenewal = vaultCreds != null &&
                vaultMatchesProfile &&
                (!auto || !initialPreSession.autoSyncPaused)
            var renewalStudentId: String? = null
            var observedSession: EcardSessionCache? = null
            var lastQueryRoomJson: String? = null
            var lastQueryRoomEpoch: Long? = null
            val executed = SitEcardDirectClient.resolveAndExecuteDirectSync(
                readSession = {
                    repository.readEcardSession().also {
                        observedSession = it
                        trackedEpoch = it.sessionEpoch
                    }
                },
                tokenOf = { it.accessToken },
                cookieWhenTokenPresent = {
                    runCatching {
                        CookieManager.getInstance().getCookie("https://ecard.sit.edu.cn")
                    }.getOrNull()
                },
                canAttemptForbiddenRenewal = canAttemptForbiddenRenewal,
                shouldThrottle = {
                    auto && !force && (System.currentTimeMillis() - lastAutoEcardSyncAtMs) < 180_000L
                },
                fetcher = { token, sess, cookie ->
                    val sessOwner = sess.studentId.trim()
                    val roomOwner = sess.roomStudentId.trim()
                    val canQueryRoom = sess.boundRoomJson.isNotBlank() &&
                        (roomOwner.isBlank() || sessOwner.isBlank() || roomOwner == sessOwner)
                    val effectiveRoomJson = if (canQueryRoom) sess.boundRoomJson else ""
                    val effectiveRoomName = if (canQueryRoom) sess.boundRoomName else ""
                    lastQueryRoomJson = effectiveRoomJson.takeIf { it.isNotBlank() }
                    lastQueryRoomEpoch = sess.roomEpoch
                    SitEcardDirectClient.fetchDirect(
                        accessToken = token,
                        boundRoomJson = effectiveRoomJson,
                        boundRoomName = effectiveRoomName,
                        cookieHeader = cookie
                    )
                },
                mintFreshToken = {
                    val minted = if (vaultMatchesProfile) {
                        tryMintTokenFromPayVault(
                            expectedPreMintEpoch = observedSession?.sessionEpoch,
                            clearAutoSyncPause = !auto
                        )
                    } else {
                        null
                    }
                    renewalStudentId = minted?.mintedStudentId
                    minted?.accessToken
                },
                canMergeInitialWithRetry = { initialSession ->
                    val beforeId = initialSession.studentId.trim()
                    val afterId = renewalStudentId?.trim().orEmpty()
                    beforeId.isNotBlank() && beforeId == afterId
                }
            )
            if (executed == null) {
                val epoch = observedSession?.sessionEpoch ?: initialPreSession.sessionEpoch
                return if (repository.isEcardSessionValid(expectedSessionEpoch = epoch)) {
                    reportEcardSyncResult(EcardManualSyncResult.NeedLogin)
                } else {
                    EcardManualSyncResult.NeedLogin
                }
            }

            val activeToken = executed.first
            val fetched = executed.second
            if (fetched is EcardDirectFetchResult.Failed &&
                fetched.diagnostic.errorCategory == EcardErrorCategory.NETWORK &&
                fetched.diagnostic.serverMessage == "THROTTLED"
            ) {
                return EcardManualSyncResult.Failed("最近已同步")
            }
            var staleAbort = false
            val sessionEpochAtFetch = observedSession?.sessionEpoch
            val result = when (val finalFetched = fetched) {
                is EcardDirectFetchResult.Success -> {
                    finalFetched.diagnostics.forEach { Log.i("EcardSync", it.toString()) }
                    syncEcardFromPortalJson(
                        rawJson = finalFetched.aggregatedJson,
                        expectedAccessToken = activeToken,
                        expectedSessionEpoch = sessionEpochAtFetch,
                        expectedRoomEpoch = if (lastQueryRoomJson != null) lastQueryRoomEpoch else null,
                        expectedBoundRoomJson = lastQueryRoomJson,
                        clearAutoSyncPause = !auto
                    ).fold(
                        onSuccess = { outcome -> EcardManualSyncResult.Success(outcome) },
                        onFailure = { err ->
                            if (err is ScheduleRepository.StaleEcardSessionException) {
                                staleAbort = true
                                EcardManualSyncResult.Failed("登录状态已变更，请再同步一次")
                            } else {
                                EcardManualSyncResult.Failed("无法应用校园卡数据，请稍后重试")
                            }
                        }
                    )
                }
                is EcardDirectFetchResult.Failed -> {
                    val diagnostic = finalFetched.diagnostic
                    Log.i("EcardSync", diagnostic.toString())
                    when (diagnostic.errorCategory) {
                        EcardErrorCategory.AUTH_EXPIRED -> {
                            if (repository.clearEcardAccessToken(activeToken, sessionEpochAtFetch)) {
                                EcardPaymentCodeClient.clearCachedToken()
                                EcardManualSyncResult.NeedLogin
                            } else {
                                staleAbort = true
                                EcardManualSyncResult.Failed("登录状态已更新，请再同步一次")
                            }
                        }
                        EcardErrorCategory.FORBIDDEN -> {
                            val stillCurrent = repository.isEcardSessionValid(
                                expectedAccessToken = activeToken,
                                expectedSessionEpoch = sessionEpochAtFetch
                            )
                            if (!stillCurrent) {
                                staleAbort = true
                                EcardManualSyncResult.Failed("登录状态已变更")
                            } else {
                                val tag = diagnostic.shortDiagnosticTag().takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                                EcardManualSyncResult.Failed("校园卡服务拒绝访问，请在校园卡网页确认访问状态$tag")
                            }
                        }
                        else -> {
                            val stillCurrent = repository.isEcardSessionValid(
                                expectedAccessToken = activeToken,
                                expectedSessionEpoch = sessionEpochAtFetch
                            )
                            if (!stillCurrent) {
                                staleAbort = true
                                EcardManualSyncResult.Failed("登录状态已变更")
                            } else {
                                EcardManualSyncResult.Failed("校园卡服务暂不可用")
                            }
                        }
                    }
                }
            }
            if (staleAbort) result else reportEcardSyncResult(result)
        } catch (_: IOException) {
            val epochStillValid = trackedEpoch?.let {
                runCatching { repository.isEcardSessionValid(expectedSessionEpoch = it) }.getOrDefault(false)
            } ?: true
            val failure = EcardManualSyncResult.Failed("无法读取校园卡登录状态，请稍后重试")
            if (epochStillValid) reportEcardSyncResult(failure) else failure
        } finally {
            ecardSyncingFlow.value = false
        }
    }

    // ---- SIT Portal Integration ----

    suspend fun importPortalSchedule(
        parsed: ParsedPortalSchedule,
        replaceAll: Boolean,
        includeOnlineCandidates: Boolean = true,
        preserveLocalRecords: Boolean = true,
        confirmedImpact: PortalImportImpact? = null,
        archiveCurrentName: String? = null
    ): Result<Int> =
        withContext(Dispatchers.Default) {
            runCatching {
                if (replaceAll) {
                    return@runCatching repository.replacePortalSchedule(
                        parsed, includeOnlineCandidates, preserveLocalRecords, confirmedImpact, archiveCurrentName
                    )
                }
                val currentSettings = repository.settings.first()
                if (parsed.requiredTotalWeeks > currentSettings.totalWeeks) {
                    repository.saveSettings(
                        currentSettings.copy(totalWeeks = parsed.requiredTotalWeeks.coerceAtMost(30))
                    )
                }
                val existingCourses = repository.courses.first().toMutableList()
                val existingSessions = repository.sessions.first().toMutableList()
                val matches = SitPortalParser.matchPortalCourses(
                    parsed.courses, existingCourses.filter { it.kind == CourseKind.SCHEDULED },
                    parsed.sessions, existingSessions
                )
                val sessionIdToTargetCourse = mutableMapOf<String, String>()
                var addedCount = 0

                for (c in parsed.courses) {
                    val existing = matches[c.id]?.takeIf {
                        it.location.trim() == c.location.trim() || c.location.isBlank()
                    }
                    if (existing != null) {
                        sessionIdToTargetCourse[c.id] = existing.id
                    } else {
                        existingCourses += c
                        sessionIdToTargetCourse[c.id] = c.id
                    }
                }
                fun sessionKey(s: SessionEntity): String =
                    "${s.courseId}_${s.weekday}_${s.startPeriod}_${s.endPeriod}_${ScheduleLogic.effectiveWeeks(s).sorted().joinToString(",")}"
                val existingKeys = existingSessions.mapTo(mutableSetOf()) { sessionKey(it) }
                for (s in parsed.sessions) {
                    val mappedCourseId = sessionIdToTargetCourse[s.courseId] ?: s.courseId
                    val candidate = s.copy(courseId = mappedCourseId)
                    if (existingKeys.add(sessionKey(candidate))) {
                        existingSessions += candidate
                        addedCount++
                    }
                }
                val upsertedOnline = if (includeOnlineCandidates && parsed.onlineCandidates.isNotEmpty()) {
                    repository.upsertOnlineCourses(parsed.onlineCandidates)
                } else {
                    0
                }
                require(addedCount > 0 || upsertedOnline > 0) { "教务课表中的时段与现有课表全部相同" }
                if (addedCount > 0) {
                    repository.replaceSchedule(repository.courses.first().let { latest ->
                        val existingIds = latest.map { it.id }.toSet()
                        latest + existingCourses.filter { it.id !in existingIds }
                    }, existingSessions)
                }
                addedCount + upsertedOnline
            }
        }

    suspend fun importPortalExams(imported: List<ExamEntity>): Result<Int> = withContext(Dispatchers.Default) {
        runCatching {
            val existing = repository.exams.first()
            val seenKeys = existing.map { "${it.title.trim()}_${it.date}_${it.startTime}" }.toSet()
            val toSave = imported.filter { "${it.title.trim()}_${it.date}_${it.startTime}" !in seenKeys }
            if (toSave.isNotEmpty()) {
                repository.saveExams(toSave)
            }
            toSave.size
        }
    }

    suspend fun importPortalGrades(imported: List<GradeEntity>): Result<Int> = withContext(Dispatchers.Default) {
        runCatching {
            val existing = repository.grades.first()
            val existingByKey = existing.associateBy { "${it.name.trim()}_${it.semester.trim()}" }
            val merged = imported.map { incoming ->
                val prev = existingByKey["${incoming.name.trim()}_${incoming.semester.trim()}"]
                if (prev != null) incoming.copy(id = prev.id, includedInGpa = prev.includedInGpa) else incoming
            }
            repository.saveGrades(merged)
            merged.size
        }
    }

}
