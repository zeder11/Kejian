package com.zeder11.kejian.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class CourseKind { SCHEDULED, ONLINE, ACTIVITY }

@Serializable
enum class WeekType { ALL, ODD, EVEN }

@Serializable
enum class DayOverrideType { SKIP, MAKEUP }

@Serializable
enum class CardRecordType { EXPENSE, TOPUP, ELECTRICITY }

object SitPortalUrls {
    const val EPORTAL_HOME = "https://my.sit.edu.cn"
    const val ECARD_RECOVERY_PORTAL = "https://portal.sit.edu.cn/r/w?cmd=com.awspaas.user.apps.datamanager_enter&appId=datamanager&html=gridMobile&ext1=ADP20250918001"
    const val JWXT_HOME = "https://jwxt.sit.edu.cn"
    const val XGXT_HOME = "https://xg.sit.edu.cn/"
    const val XG_SECOND_CLASS_SUMMARY = "https://xg.sit.edu.cn/dektxf/xfqktj?fwid=1FB1007C735D4516E06590EA73144BDF&redirect=%2F"
    const val XG_SECOND_CLASS_RECORDS = "https://xg.sit.edu.cn/apply-manage/xsrd?fwid=1FA2516EEB3F5AD2E06590EA73144BDF&redirect=%2F"
    const val XG_APPLIED_ACTIVITIES = "https://xg.sit.edu.cn/apply-manage/group/xshd?fwid=E1AAF038A14D1B3AE0534B1D470A5CF2&redirect=%2F"
    const val ECARD_BILLS = "https://ecard.sit.edu.cn/epeortal/pages/h5/tabbar?type=bills"
    const val ECARD_QRCODE = "https://ecard.sit.edu.cn/epeortal/pages/h5/qrcode"
    const val ECARD_ELEC = "https://ecard.sit.edu.cn/epeortal/pages/h5/elecCharge"
}

@Serializable
enum class GpaScale(val label: String, val summary: String) {
    SIT_4_0("上应大 4.0", "90+ 4.0 · 80-89 3.0 · 70-79 2.0 · 60-69 1.0"),
    FINE_4_0("细分 4.0", "90+ 4.0 · 85+ 3.7 · 82+ 3.3 · 78+ 3.0 · 75+ 2.7…"),
    LINEAR_5_0("5.0 线性", "60分=1.0 · 每高1分+0.1（最高5.0）"),
    CUSTOM_STORED("教务/原值", "优先使用教务导入或手动填写的绩点")
}

@Entity(tableName = "courses")
@Serializable
data class CourseEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val teacher: String = "",
    val location: String = "",
    val colorIndex: Int = 0,
    val note: String = "",
    val kind: CourseKind = CourseKind.SCHEDULED,
    val platform: String = "",
    val startWeek: Int = 1,
    val endWeek: Int = 16,
    val deadlineDate: String = "",
    val completedTasks: Int = 0,
    val totalTasks: Int = 0,
    val lastCheckedWeek: Int = 0,
    val portalSectionId: String? = null,
    @ColumnInfo(defaultValue = "''") val courseCode: String = "",
    @ColumnInfo(defaultValue = "''") val teachingClass: String = ""
)

@Entity(
    tableName = "sessions",
    foreignKeys = [ForeignKey(
        entity = CourseEntity::class,
        parentColumns = ["id"],
        childColumns = ["courseId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("courseId"), Index("weekday")]
)
@Serializable
data class SessionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val courseId: String,
    val weekday: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weekType: WeekType = WeekType.ALL,
    val weeks: List<Int>
)

@Entity(tableName = "day_overrides")
@Serializable
data class DayOverrideEntity(
    @PrimaryKey val date: String,
    val type: DayOverrideType,
    val targetWeek: Int = 1,
    val targetWeekday: Int = 1,
    val targetDate: String = "",
    val note: String = ""
)

@Entity(
    tableName = "session_exceptions",
    primaryKeys = ["date", "sessionId"],
    foreignKeys = [ForeignKey(
        entity = SessionEntity::class,
        parentColumns = ["id"],
        childColumns = ["sessionId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("sessionId"), Index("date")]
)
@Serializable
data class SessionExceptionEntity(
    val date: String,
    val sessionId: String,
    val cancelled: Boolean = false,
    val overrideLocation: String = ""
)

@Entity(
    tableName = "exams",
    foreignKeys = [ForeignKey(
        entity = CourseEntity::class,
        parentColumns = ["id"],
        childColumns = ["courseId"],
        onDelete = ForeignKey.SET_NULL
    )],
    indices = [Index("date"), Index("courseId")]
)
@Serializable
data class ExamEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val courseId: String? = null,
    val date: String,
    val startTime: String,
    val endTime: String,
    val location: String = "",
    val note: String = "",
    val colorIndex: Int = 0
)

@Entity(
    tableName = "grades",
    indices = [Index("semester"), Index("name")]
)
@Serializable
data class GradeEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val credit: Double,
    val scoreText: String,
    val scoreNumeric: Double? = null,
    val gradePoint: Double,
    val semester: String = "",
    val courseNature: String = "",
    val examType: String = "正常考试",
    val includedInGpa: Boolean = true,
    val source: String = "manual"
)

@Entity(
    tableName = "card_records",
    indices = [Index("occurredAt")]
)
@Serializable
data class CardRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val type: CardRecordType,
    val title: String,
    val amount: Double,
    val balanceAfter: Double? = null,
    val occurredAt: String
)

@Entity(
    tableName = "electricity_readings",
    indices = [Index("recordedAt")]
)
@Serializable
data class ElectricityReadingEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val roomLabel: String,
    val remainingKwh: Double,
    val remainingYuan: Double,
    val recordedAt: String,
    val note: String = ""
)

@Entity(
    tableName = "course_todos",
    foreignKeys = [ForeignKey(
        entity = CourseEntity::class,
        parentColumns = ["id"],
        childColumns = ["courseId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("courseId"), Index("dueDate"), Index("completed")]
)
@Serializable
data class CourseTodoEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val courseId: String,
    val title: String,
    val dueDate: String = "",
    val completed: Boolean = false,
    val createdAt: String = ""
)

@Serializable
data class CampusProfile(
    val studentId: String = "",
    val cardNumber: String = "",
    val cardBalance: Double = 0.0,
    val cardLastUpdated: String = "",
    val billsLastUpdated: String = "",
    val electricityLastUpdated: String = "",
    val lastSyncIncompleteHint: String = "",
    val payQrContent: String = "",
    val payQrImagePath: String = "",
    val campusCardPortalUrl: String = SitPortalUrls.ECARD_BILLS,
    // Retained for existing campus profiles and backups.
    val electricityPortalUrl: String = "",
    val alipayTopUpUrl: String = "",
    val dormRoomLabel: String = "",
    val pricePerKwh: Double = 0.60,
    val lowElectricityKwh: Double = 20.0,
    val lowElectricityAlertEnabled: Boolean = true,
    val gpaScale: GpaScale = GpaScale.SIT_4_0
)

@Serializable
data class PeriodTime(
    val period: Int,
    val start: String,
    val end: String
)

@Serializable
data class SemesterSettings(
    val firstWeekMonday: String,
    val totalWeeks: Int = 20,
    val periods: List<PeriodTime> = defaultPeriodTimes()
)

data class ReminderSettings(
    val enabled: Boolean = false,
    val minutesBefore: Int = 15,
    val examReminderEnabled: Boolean = true,
    val examDayBeforeEnabled: Boolean = true,
    val examMinutesBefore: Int = 60,
    val ongoingClassNotification: Boolean = false,
    val weeklyOnlineReminderEnabled: Boolean = false,
    val activityReminderEnabled: Boolean = false,
    val xiaomiFocusEnabled: Boolean = false,
    val alarmClockMode: Boolean = false
)

@Serializable
enum class BackgroundScope { ALL_TABS, SCHEDULE_AND_TODAY }

@Serializable
data class AppearanceSettings(
    val customBackgroundEnabled: Boolean = false,
    val backgroundImagePath: String = "",
    val backgroundScope: BackgroundScope = BackgroundScope.ALL_TABS,
    val backgroundDimAlpha: Float = 0.45f,
    val cardAlpha: Float = 0.88f,
    val showWeekTeacher: Boolean = false,
    val showNonCurrentWeekCourses: Boolean = false,
    val widgetBackgroundAlpha: Float = 1.0f,
    val widgetUseDynamicColor: Boolean = false
)

@Serializable
data class ArchivedSemesterPayload(
    val formatVersion: Int = 1,
    val settings: SemesterSettings,
    val courses: List<CourseEntity>,
    val sessions: List<SessionEntity>,
    val dayOverrides: List<DayOverrideEntity> = emptyList(),
    val sessionExceptions: List<SessionExceptionEntity> = emptyList(),
    val exams: List<ExamEntity> = emptyList(),
    val courseTodos: List<CourseTodoEntity> = emptyList()
)

@Entity(
    tableName = "archived_semesters",
    indices = [Index("archivedAt")]
)
@Serializable
data class ArchivedSemesterEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val firstWeekMonday: String,
    val totalWeeks: Int,
    val courseCount: Int,
    val archivedAt: String,
    val snapshotJson: String
)

@Serializable
enum class SecondClassTemplateId(val label: String, val description: String) {
    SIT_2024_FOUR_CATEGORIES(
        "上应教〔2024〕11号（2024级起）",
        "总目标 8.00 分 · 德育 3 / 劳育 3 / 美育 1 / 健康教育 1（含子项底线）"
    ),
    SIT_2019_FLEXIBLE(
        "2019–2023级 / 专升本参考",
        "不强制 2024 子项底线，可按所在培养方案调整目标"
    ),
    CUSTOM(
        "自定义培养方案",
        "自由设置总目标、大类目标上限与子项底线"
    )
}

@Serializable
enum class SecondClassCategory(val label: String) {
    MORAL("德育"),
    LABOR("劳育"),
    AESTHETIC("美育"),
    HEALTH("健康教育")
}

@Serializable
enum class SecondClassRecordStatus(val label: String) {
    CERTIFIED("学校认定"),
    ESTIMATED("本地估算")
}

@Serializable
enum class CampusActivityStatus(val label: String) {
    REGISTERED("已报名"),
    RESCHEDULED("已改期"),
    CANCELLED("已取消"),
    COMPLETED("已结束")
}

@Serializable
data class SecondClassSubItemRule(
    val key: String,
    val label: String,
    val floorScaled: Int = 0,
    val capScaled: Int = 300,
    val unitHint: String = ""
)

@Serializable
data class SecondClassCategoryRule(
    val category: SecondClassCategory,
    val targetScaled: Int,
    val capScaled: Int,
    val subItems: List<SecondClassSubItemRule> = emptyList()
)

@Serializable
data class SecondClassRubric(
    val templateId: SecondClassTemplateId = SecondClassTemplateId.SIT_2024_FOUR_CATEGORIES,
    val totalTargetScaled: Int = 800,
    val categories: List<SecondClassCategoryRule> = defaultSecondClassCategories2024()
)

@Serializable
data class SecondClassSummarySnapshot(
    val syncedAt: String = "",
    val ownerStudentId: String = "",
    val totalScoreScaled: Int? = null,
    val effectiveCreditsScaled: Int? = null,
    val moralTotalScaled: Int? = null,
    val moralLectureScaled: Int? = null,
    val moralSafetyScaled: Int? = null,
    val moralVolunteerScaled: Int? = null,
    val laborTotalScaled: Int? = null,
    val laborInnovationScaled: Int? = null,
    val laborPracticeScaled: Int? = null,
    val laborCivilizationScaled: Int? = null,
    val laborExperienceScaled: Int? = null,
    val aestheticTotalScaled: Int? = null,
    val healthTotalScaled: Int? = null
)

@Serializable
data class SecondClassConfig(
    val rubric: SecondClassRubric = SecondClassRubric(),
    val summary: SecondClassSummarySnapshot? = null,
    val syncEpoch: Long = 0L
)

@Entity(tableName = "second_class_config")
data class SecondClassConfigEntity(
    @PrimaryKey val id: String = ACTIVE_ID,
    val configJson: String
) {
    companion object {
        const val ACTIVE_ID = "active"
    }
}

@Entity(
    tableName = "second_class_records",
    indices = [Index("category"), Index("status"), Index("schoolRecordId")]
)
@Serializable
data class SecondClassRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val schoolRecordId: String? = null,
    val linkedRecordId: String? = null,
    val title: String,
    val category: SecondClassCategory,
    val subCategory: String = "",
    val creditsScaled: Int,
    val status: SecondClassRecordStatus = SecondClassRecordStatus.ESTIMATED,
    val source: String = "manual",
    val schoolYear: String = "",
    val semester: String = "",
    val createdAt: String = "",
    val note: String = ""
)

@Entity(
    tableName = "campus_activities",
    indices = [Index("date"), Index("schoolEventId"), Index("schoolStatus")]
)
@Serializable
data class CampusActivityEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val schoolEventId: String? = null,
    val title: String,
    val category: SecondClassCategory = SecondClassCategory.MORAL,
    val subCategory: String = "",
    val registeredAt: String = "",
    val date: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val location: String = "",
    val expectedCreditsScaled: Int = 0,
    val schoolStatus: CampusActivityStatus = CampusActivityStatus.REGISTERED,
    val showInSchedule: Boolean = true,
    val reminderEnabled: Boolean = false,
    val remindEvaluate: Boolean = false,
    val source: String = "manual",
    val note: String = ""
)

fun defaultSecondClassCategories2024(): List<SecondClassCategoryRule> = listOf(
    SecondClassCategoryRule(
        category = SecondClassCategory.MORAL,
        targetScaled = 300,
        capScaled = 300,
        subItems = listOf(
            SecondClassSubItemRule("moral_lecture", "讲座报告、主题教育", floorScaled = 180, capScaled = 180, unitHint = "0.15分/场 · 12场"),
            SecondClassSubItemRule("moral_safety", "安全教育", floorScaled = 20, capScaled = 20, unitHint = "0.20分"),
            SecondClassSubItemRule("moral_volunteer", "志愿公益", floorScaled = 100, capScaled = 100, unitHint = "0.02分/时 · 50小时")
        )
    ),
    SecondClassCategoryRule(
        category = SecondClassCategory.LABOR,
        targetScaled = 300,
        capScaled = 300,
        subItems = listOf(
            SecondClassSubItemRule("labor_innovation", "三创活动", floorScaled = 150, capScaled = 300, unitHint = "1.50~3.00分"),
            SecondClassSubItemRule("labor_practice", "社会实践", floorScaled = 100, capScaled = 300, unitHint = "1.00~3.00分"),
            SecondClassSubItemRule("labor_civilization", "校园文明", floorScaled = 0, capScaled = 300, unitHint = "0~3.00分"),
            SecondClassSubItemRule("labor_experience", "劳动教育实践", floorScaled = 0, capScaled = 300, unitHint = "0~3.00分")
        )
    ),
    SecondClassCategoryRule(
        category = SecondClassCategory.AESTHETIC,
        targetScaled = 100,
        capScaled = 100
    ),
    SecondClassCategoryRule(
        category = SecondClassCategory.HEALTH,
        targetScaled = 100,
        capScaled = 100
    )
)

fun defaultSecondClassCategories2019Flexible(): List<SecondClassCategoryRule> =
    defaultSecondClassCategories2024().map { cat ->
        cat.copy(subItems = cat.subItems.map { it.copy(floorScaled = 0) })
    }

fun defaultSecondClassRubric(templateId: SecondClassTemplateId = SecondClassTemplateId.SIT_2024_FOUR_CATEGORIES): SecondClassRubric =
    when (templateId) {
        SecondClassTemplateId.SIT_2024_FOUR_CATEGORIES -> SecondClassRubric(
            templateId = templateId,
            totalTargetScaled = 800,
            categories = defaultSecondClassCategories2024()
        )
        SecondClassTemplateId.SIT_2019_FLEXIBLE -> SecondClassRubric(
            templateId = templateId,
            totalTargetScaled = 800,
            categories = defaultSecondClassCategories2019Flexible()
        )
        SecondClassTemplateId.CUSTOM -> SecondClassRubric(
            templateId = templateId,
            totalTargetScaled = 800,
            categories = defaultSecondClassCategories2024()
        )
    }

@Serializable
data class BackupData(
    val schemaVersion: Int = 7,
    val exportedAt: String,
    val settings: SemesterSettings,
    val courses: List<CourseEntity>,
    val sessions: List<SessionEntity>,
    val dayOverrides: List<DayOverrideEntity> = emptyList(),
    val sessionExceptions: List<SessionExceptionEntity> = emptyList(),
    val exams: List<ExamEntity> = emptyList(),
    val grades: List<GradeEntity> = emptyList(),
    val cardRecords: List<CardRecordEntity> = emptyList(),
    val electricityReadings: List<ElectricityReadingEntity> = emptyList(),
    val campusProfile: CampusProfile? = null,
    val courseTodos: List<CourseTodoEntity> = emptyList(),
    val archivedSemesters: List<ArchivedSemesterEntity> = emptyList(),
    val secondClassConfig: SecondClassConfig? = null,
    val secondClassRecords: List<SecondClassRecordEntity>? = null,
    val campusActivities: List<CampusActivityEntity>? = null
)

@Entity(tableName = "app_config")
data class AppConfigEntity(
    @PrimaryKey val id: String = ACTIVE_ID,
    val semesterSettingsJson: String,
    val campusProfileJson: String
) {
    companion object {
        const val ACTIVE_ID = "active"
    }
}

enum class BackupArchiveRestoreMode {
    KEEP_LOCAL,
    MERGE_BY_ID,
    REPLACE_WITH_BACKUP
}

enum class BackupSecondClassRestoreMode {
    KEEP_LOCAL,
    REPLACE_WITH_BACKUP
}

data class BackupImportPreview(
    val backup: BackupData,
    val localArchivedSemesters: List<ArchivedSemesterEntity>,
    val localSecondClassRecordCount: Int = 0,
    val localCampusActivityCount: Int = 0,
    val localHasSecondClassSummary: Boolean = false
)

/** Official SIT Fengxian campus bell schedule (effective March 2, 2026). */
fun fengxianPeriodTimes(): List<PeriodTime> = listOf(
    PeriodTime(1, "08:20", "09:05"),
    PeriodTime(2, "09:10", "09:55"),
    PeriodTime(3, "10:15", "11:00"),
    PeriodTime(4, "11:05", "11:50"),
    PeriodTime(5, "13:00", "13:45"),
    PeriodTime(6, "13:50", "14:35"),
    PeriodTime(7, "14:55", "15:40"),
    PeriodTime(8, "15:45", "16:30"),
    PeriodTime(9, "18:00", "18:45"),
    PeriodTime(10, "18:50", "19:35"),
    PeriodTime(11, "19:40", "20:25")
)

/** Official SIT Xuhui campus bell schedule (effective March 2, 2026). */
fun xuhuiPeriodTimes(): List<PeriodTime> = listOf(
    PeriodTime(1, "08:00", "08:45"),
    PeriodTime(2, "08:50", "09:35"),
    PeriodTime(3, "09:55", "10:40"),
    PeriodTime(4, "10:45", "11:30"),
    PeriodTime(5, "13:00", "13:45"),
    PeriodTime(6, "13:50", "14:35"),
    PeriodTime(7, "14:55", "15:40"),
    PeriodTime(8, "15:45", "16:30"),
    PeriodTime(9, "18:00", "18:45"),
    PeriodTime(10, "18:50", "19:35"),
    PeriodTime(11, "19:40", "20:25")
)

/** Previous untouched default template kept only for safe one-time upgrade detection. */
internal fun legacyGenericPeriodTimes(): List<PeriodTime> = listOf(
    PeriodTime(1, "08:00", "08:45"),
    PeriodTime(2, "08:55", "09:40"),
    PeriodTime(3, "10:00", "10:45"),
    PeriodTime(4, "10:55", "11:40"),
    PeriodTime(5, "13:30", "14:15"),
    PeriodTime(6, "14:25", "15:10"),
    PeriodTime(7, "15:30", "16:15"),
    PeriodTime(8, "16:25", "17:10"),
    PeriodTime(9, "18:30", "19:15"),
    PeriodTime(10, "19:25", "20:10"),
    PeriodTime(11, "20:20", "21:05"),
    PeriodTime(12, "21:15", "22:00")
)

fun defaultPeriodTimes(): List<PeriodTime> = fengxianPeriodTimes()
