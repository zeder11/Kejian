package com.zeder11.kejian.reminder

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zeder11.kejian.KeJianApplication
import com.zeder11.kejian.MainActivity
import com.zeder11.kejian.R
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.logic.ExamReminderEvent
import com.zeder11.kejian.logic.ExamReminderStage
import com.zeder11.kejian.logic.ReminderEvent
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.widget.WidgetAppearanceHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class ReminderSyncResult(
    val nextClass: ReminderEvent?,
    val nextExam: ExamReminderEvent?,
    val scheduledClassCount: Int = 0,
    val scheduledExamCount: Int = 0
)

object ReminderScheduler {
    const val CHANNEL_ID = "kejian_class_reminder"
    const val LIVE_CHANNEL_ID = "kejian_live_updates_v2"
    const val PRE_CLASS_LIVE_CHANNEL_ID = "kejian_preclass_live_v1"
    const val ONGOING_CHANNEL_ID = "kejian_ongoing_class"
    const val EXAM_CHANNEL_ID = "kejian_exam_reminder"
    const val CAMPUS_ALERT_CHANNEL_ID = "kejian_campus_alert"
    private const val CLASS_ALARM_REQUEST_CODE = 1001
    private const val EXAM_ALARM_REQUEST_CODE = 1002
    private const val ONGOING_START_ALARM_REQUEST_CODE = 1003
    private const val ONGOING_END_ALARM_REQUEST_CODE = 1004
    private const val ONLINE_DIGEST_ALARM_REQUEST_CODE = 1005
    private const val WIDGET_REFRESH_ALARM_REQUEST_CODE = 1006
    private const val TEST_BG_ALARM_REQUEST_CODE = 1007
    private const val RESYNC_WINDOW_ALARM_REQUEST_CODE = 1008
    private const val PRESCHEDULE_HORIZON_DAYS = 14L
    private const val RESYNC_WINDOW_LEAD_DAYS = 11L
    private const val CLASS_ALARM_BASE = 11_000
    private const val MAX_CLASS_ALARMS = 64
    private const val EXAM_ALARM_BASE = 12_000
    private const val MAX_EXAM_ALARMS = 24
    private const val ONGOING_START_ALARM_BASE = 13_000
    private const val MAX_ONGOING_START_ALARMS = 48
    private const val ALARM_CLOCK_SHOW_REQUEST_CODE = 14_000
    private const val ACTIVITY_ALARM_BASE = 15_000
    private const val MAX_ACTIVITY_ALARMS = 24
    private val syncMutex = Mutex()
    const val ONGOING_CLASS_NOTIFICATION_ID = 1009
    const val TEST_CLASS_NOTIFICATION_ID = 2001
    private const val LOW_ELECTRICITY_NOTIFICATION_ID = 2003
    const val ONLINE_DIGEST_NOTIFICATION_ID = 2005

    const val EXTRA_KIND = "reminder_kind"
    const val KIND_CLASS = "class"
    const val KIND_EXAM = "exam"
    const val KIND_ACTIVITY = "campus_activity"
    const val KIND_ONGOING_START = "ongoing_start"
    const val KIND_ONGOING_END = "ongoing_end"
    const val KIND_ONLINE_DIGEST = "online_digest"
    const val KIND_WIDGET_REFRESH = "widget_refresh"
    const val KIND_RESYNC_WINDOW = "resync_window"
    const val KIND_TEST_BG = "test_bg"
    const val KIND_DISMISS = "dismiss"

    const val EXTRA_COURSE_NAME = "course_name"
    const val EXTRA_COURSE_TIME = "course_time"
    const val EXTRA_COURSE_LOCATION = "course_location"
    const val EXTRA_MINUTES_BEFORE = "minutes_before"
    const val EXTRA_NOTIFICATION_ID = "notification_id"
    const val EXTRA_COURSE_START_MILLIS = "course_start_millis"
    const val EXTRA_COURSE_END_MILLIS = "course_end_millis"
    const val EXTRA_XIAOMI_FOCUS = "xiaomi_focus"
    const val EXTRA_NEXT_PREVIEW = "next_preview"

    const val EXTRA_EXAM_TITLE = "exam_title"
    const val EXTRA_EXAM_TIME = "exam_time"
    const val EXTRA_EXAM_LOCATION = "exam_location"
    const val EXTRA_EXAM_NOTE = "exam_note"
    const val EXTRA_EXAM_STAGE = "exam_stage"

    const val EXTRA_ACTIVITY_TITLE = "activity_title"
    const val EXTRA_ACTIVITY_TIME = "activity_time"
    const val EXTRA_ACTIVITY_LOCATION = "activity_location"
    const val EXTRA_ACTIVITY_STAGE = "activity_stage"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val classChannel = NotificationChannel(
            CHANNEL_ID,
            "上课提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "课前按设定时间发送本地课程提醒"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        val liveChannel = NotificationChannel(
            LIVE_CHANNEL_ID,
            "实况课程胶囊",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "支持 Android 16 实况通知 / 超级岛倒计时与课中常驻进度"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
        }
        val preClassLiveChannel = NotificationChannel(
            PRE_CLASS_LIVE_CHANNEL_ID,
            "课前震动实况胶囊",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "课前提前提醒发送实况胶囊（仅轻震、不响铃）"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 180L)
        }
        val ongoingChannel = NotificationChannel(
            ONGOING_CHANNEL_ID,
            "课堂实时进度",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "上课时静默显示下课倒计时、课堂进度与下节预告"
        }
        val examChannel = NotificationChannel(
            EXAM_CHANNEL_ID,
            "考试提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "考试前一天晚间及临考前发送本地通知"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        val campusAlertChannel = NotificationChannel(
            CAMPUS_ALERT_CHANNEL_ID,
            "电费与校园预警",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "宿舍电费低于设定阈值时发送本地预警通知"
        }
        manager.createNotificationChannel(classChannel)
        manager.createNotificationChannel(liveChannel)
        manager.createNotificationChannel(preClassLiveChannel)
        manager.createNotificationChannel(ongoingChannel)
        manager.createNotificationChannel(examChannel)
        manager.createNotificationChannel(campusAlertChannel)
    }

    fun canPostNotifications(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

    fun canScheduleExactAlarms(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isXiaomiOrHyperOs(): Boolean {
        val fingerprint = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return "xiaomi" in fingerprint || "redmi" in fingerprint || "poco" in fingerprint
    }

    fun openBatterySettings(context: Context): Boolean {
        val candidates = buildList {
            if (isXiaomiOrHyperOs()) {
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.miui.powerkeeper",
                            "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
                        )
                        putExtra("package_name", context.packageName)
                        putExtra("package_label", "课间")
                    }
                )
            }
            add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        }
        return startFirstResolvableActivity(context, candidates)
    }

    fun openAutostartSettings(context: Context): Boolean {
        val candidates = buildList {
            if (isXiaomiOrHyperOs()) {
                add(
                    Intent().apply {
                        component = ComponentName(
                            "com.miui.securitycenter",
                            "com.miui.permcenter.autostart.AutoStartManagementActivity"
                        )
                    }
                )
            }
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        }
        return startFirstResolvableActivity(context, candidates)
    }

    private fun startFirstResolvableActivity(context: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            val launched = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }.isSuccess
            if (launched) return true
        }
        return false
    }

    private const val META_PREFS_NAME = "kejian_reminder_meta"
    private const val KEY_LAST_FULL_SYNC_MS = "last_full_sync_ms"
    private const val RESYNC_THROTTLE_MS = 3L * 24L * 60L * 60L * 1_000L

    // Only accessed under syncMutex. Do not mistake a denied permission check for a scheduled window.
    // A fresh process must cancel any old alarms once, and a new permission grant must rebuild at once.
    private var lastDeniedCleanupMs: Long? = null

    internal fun needsWindowRefresh(
        nowMs: Long, lastFullMs: Long, deniedCleanupMs: Long?, allowed: Boolean
    ): Boolean {
        val last = if (allowed) {
            if (deniedCleanupMs != null) return true
            lastFullMs
        } else deniedCleanupMs ?: return true
        return last <= 0 || nowMs < last || nowMs - last >= RESYNC_THROTTLE_MS
    }

    internal inline fun <T> replaceAlarmWindow(
        allowed: Boolean, writeLastFullMs: (Long) -> Unit, replace: () -> T
    ): T {
        // Once cancellation starts, even the previous window's resync alarm can be gone.
        writeLastFullMs(0L)
        val result = replace()
        if (allowed) writeLastFullMs(System.currentTimeMillis())
        return result
    }

    internal inline fun refreshWidgetsAndRearm(
        clock: () -> LocalDateTime = LocalDateTime::now,
        refresh: () -> Unit,
        rearm: (LocalDateTime) -> Unit
    ) {
        // A render spanning midnight or a start/end must still schedule that boundary.
        val startedAt = clock()
        try {
            refresh()
        } finally {
            rearm(startedAt)
        }
    }

    // Widgets may need to catch up on a boundary crossed while drawing. Notifications
    // must instead exclude triggers already delivered during rendering or a lock wait.
    internal class WindowClock(
        val widgetAt: LocalDateTime,
        val reminderNow: () -> LocalDateTime = LocalDateTime::now
    )

    suspend fun sync(
        context: Context, now: LocalDateTime? = null, widgetAt: LocalDateTime = now ?: LocalDateTime.now()
    ): ReminderSyncResult = withContext(Dispatchers.IO) {
        syncMutex.withLock { syncLocked(context, WindowClock(widgetAt) { now ?: LocalDateTime.now() }) }
    }

    /**
     * Avoids cancelling and re-registering 160+ alarms after every single notification when the
     * 14-day schedule window is still fresh (< 3 days old).
     */
    suspend fun syncIfWindowStale(
        context: Context,
        widgetAt: LocalDateTime = LocalDateTime.now()
    ) = withContext(Dispatchers.IO) {
        // Recheck after acquiring the lock: a concurrent boot/resume may have rebuilt the window.
        syncMutex.withLock {
            val lastSync = context.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_FULL_SYNC_MS, 0L)
            if (needsWindowRefresh(System.currentTimeMillis(), lastSync, lastDeniedCleanupMs, canPostNotifications(context))) {
                syncLocked(context, WindowClock(widgetAt))
            }
        }
    }

    suspend fun syncWidgetBoundary(context: Context, now: LocalDateTime = LocalDateTime.now()) =
        withContext(Dispatchers.IO) {
            syncMutex.withLock {
                val app = context.applicationContext as KeJianApplication
                val semester = app.repository.currentSettings()
                val dao = app.database.scheduleDao()
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                scheduleWidgetBoundaryLocked(
                    context = context,
                    now = now,
                    alarmManager = alarmManager,
                    zone = ZoneId.systemDefault(),
                    courses = dao.getCoursesOnce(),
                    sessions = dao.getSessionsOnce(),
                    semester = semester,
                    dayOverrides = dao.getDayOverridesOnce(),
                    sessionExceptions = dao.getSessionExceptionsOnce(),
                    exams = dao.getExamsOnce(),
                    campusActivities = dao.getCampusActivitiesOnce()
                )
            }
        }

    private suspend fun syncLocked(context: Context, clock: WindowClock): ReminderSyncResult {
        val allowed = canPostNotifications(context)
        val cleanupOnly = !allowed && !WidgetAppearanceHelper.hasAnyPinnedWidgets(context)
        if (cleanupOnly && !needsWindowRefresh(System.currentTimeMillis(), 0L, lastDeniedCleanupMs, allowed = false)) {
            // A widget may have been removed since the last permission check.
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            cancelAlarm(alarmManager, context, WIDGET_REFRESH_ALARM_REQUEST_CODE)
            return ReminderSyncResult(null, null, 0, 0)
        }

        val meta = context.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
        lastDeniedCleanupMs = null
        val result = replaceAlarmWindow(allowed, writeLastFullMs = { stamp ->
            if (stamp != 0L) {
                meta.edit().putLong(KEY_LAST_FULL_SYNC_MS, stamp).apply()
            } else if (meta.getLong(KEY_LAST_FULL_SYNC_MS, 0L) != 0L) {
                // Already running on Dispatchers.IO. Persist invalidation before cancelling alarms.
                meta.edit().remove(KEY_LAST_FULL_SYNC_MS).commit()
            }
        }) {
            createChannels(context)
            if (cleanupOnly) {
                cancel(context)
                NotificationManagerCompat.from(context).cancel(ONGOING_CLASS_NOTIFICATION_ID)
                ReminderSyncResult(null, null, 0, 0)
            } else {
                scheduleWindowLocked(context, clock, allowed)
            }
        }
        if (!allowed) lastDeniedCleanupMs = System.currentTimeMillis()
        return result
    }

    private suspend fun scheduleWindowLocked(
        context: Context, clock: WindowClock, allowed: Boolean
    ): ReminderSyncResult {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val app = context.applicationContext as KeJianApplication
        val reminder = app.settingsStore.reminderSettings.first()
        val semester = app.repository.currentSettings()
        val dao = app.database.scheduleDao()
        val courses = dao.getCoursesOnce()
        val sessions = dao.getSessionsOnce()
        val dayOverrides = dao.getDayOverridesOnce()
        val sessionExceptions = dao.getSessionExceptionsOnce()
        val exams = dao.getExamsOnce()
        val campusActivities = dao.getCampusActivitiesOnce()

        val zone = ZoneId.systemDefault()

        val now = clock.reminderNow()
        cancel(context)
        scheduleWidgetBoundaryLocked(
            context = context,
            now = clock.widgetAt,
            alarmManager = alarmManager,
            zone = zone,
            courses = courses,
            sessions = sessions,
            semester = semester,
            dayOverrides = dayOverrides,
            sessionExceptions = sessionExceptions,
            exams = exams,
            campusActivities = campusActivities
        )
        if (!allowed) {
            NotificationManagerCompat.from(context).cancel(ONGOING_CLASS_NOTIFICATION_ID)
            return ReminderSyncResult(null, null, 0, 0)
        }

        val upcomingClasses = if (reminder.enabled) {
            ScheduleLogic.upcomingReminderEvents(
                now = now,
                courses = courses,
                sessions = sessions,
                settings = semester,
                minutesBefore = reminder.minutesBefore,
                dayOverrides = dayOverrides,
                sessionExceptions = sessionExceptions,
                includeActivities = reminder.activityReminderEnabled,
                horizonDays = PRESCHEDULE_HORIZON_DAYS,
                maxCount = MAX_CLASS_ALARMS
            )
        } else {
            emptyList()
        }
        upcomingClasses.forEachIndexed { index, event ->
            val triggerMillis = event.triggerAt.atZone(zone).toInstant().toEpochMilli()
            val startMillis = event.startAt.atZone(zone).toInstant().toEpochMilli()
            val endMillis = event.endAt.atZone(zone).toInstant().toEpochMilli()
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra(EXTRA_KIND, KIND_CLASS)
                putExtra(EXTRA_COURSE_NAME, event.course.name)
                putExtra(EXTRA_COURSE_TIME, "${event.startAt.toLocalTime()}–${event.endAt.toLocalTime()}")
                putExtra(EXTRA_COURSE_LOCATION, event.effectiveLocation)
                putExtra(EXTRA_MINUTES_BEFORE, reminder.minutesBefore)
                putExtra(EXTRA_NOTIFICATION_ID, (event.session.id + "|" + event.startAt.toLocalDate()).hashCode())
                putExtra(EXTRA_COURSE_START_MILLIS, startMillis)
                putExtra(EXTRA_COURSE_END_MILLIS, endMillis)
                putExtra(EXTRA_XIAOMI_FOCUS, reminder.xiaomiFocusEnabled)
            }
            scheduleAlarm(
                alarmManager = alarmManager,
                context = context,
                requestCode = CLASS_ALARM_BASE + index,
                triggerMillis = triggerMillis,
                intent = intent,
                useAlarmClock = reminder.alarmClockMode
            )
        }
        val nextClass = upcomingClasses.firstOrNull()

        // Ongoing live class progress notification + end cleanup + multi-day next start alarms
        if (reminder.ongoingClassNotification) {
            val today = now.toLocalDate()
            val todayPlan = ScheduleLogic.planForDate(
                date = today,
                courses = courses,
                sessions = sessions,
                settings = semester,
                dayOverrides = dayOverrides,
                sessionExceptions = sessionExceptions
            )
            val nowTime = now.toLocalTime()
            val ongoing = todayPlan.occurrences.firstOrNull {
                (reminder.activityReminderEnabled || it.course.kind != com.zeder11.kejian.data.CourseKind.ACTIVITY) &&
                    !nowTime.isBefore(it.start) && nowTime.isBefore(it.end)
            }
            if (ongoing != null) {
                val nextAfter = ScheduleLogic.nextClassAfter(ongoing, todayPlan)
                val nextPreview = nextAfter?.let { "下节 ${it.course.name} ${it.start}" } ?: "今日最后一节"
                val startAt = LocalDateTime.of(today, ongoing.start)
                val endAt = LocalDateTime.of(today, ongoing.end)
                val startMillis = startAt.atZone(zone).toInstant().toEpochMilli()
                val endMillis = endAt.atZone(zone).toInstant().toEpochMilli()
                val loc = ongoing.effectiveLocation.ifBlank { "地点待填写" }
                postLiveClassNotification(
                    context = context,
                    title = "正在上课 · ${ongoing.course.name}",
                    body = "${ongoing.start}–${ongoing.end} · $loc · $nextPreview",
                    shortIslandTitle = "${ongoing.course.name.take(4)}·下课",
                    detailText = "$loc · ${ongoing.end}下课",
                    notificationId = ONGOING_CLASS_NOTIFICATION_ID,
                    channelId = LIVE_CHANNEL_ID,
                    targetEpochMillis = endMillis,
                    startEpochMillis = startMillis,
                    endEpochMillis = endMillis,
                    progressPercent = null,
                    dismissLabel = "收起",
                    promotedLive = true,
                    xiaomiFocusEnabled = reminder.xiaomiFocusEnabled,
                    timeoutAfterMillis = (endMillis - System.currentTimeMillis()).coerceAtLeast(60_000L)
                )
                val endIntent = Intent(context, ReminderReceiver::class.java).apply {
                    putExtra(EXTRA_KIND, KIND_ONGOING_END)
                    putExtra(EXTRA_NOTIFICATION_ID, ONGOING_CLASS_NOTIFICATION_ID)
                }
                scheduleAlarm(
                    alarmManager = alarmManager,
                    context = context,
                    requestCode = ONGOING_END_ALARM_REQUEST_CODE,
                    triggerMillis = endMillis + 1_000L,
                    intent = endIntent,
                    useAlarmClock = false
                )
            } else {
                NotificationManagerCompat.from(context).cancel(ONGOING_CLASS_NOTIFICATION_ID)
            }
            val upcomingStarts = ScheduleLogic.upcomingReminderEvents(
                now = now,
                courses = courses,
                sessions = sessions,
                settings = semester,
                minutesBefore = 0,
                dayOverrides = dayOverrides,
                sessionExceptions = sessionExceptions,
                includeActivities = reminder.activityReminderEnabled,
                horizonDays = PRESCHEDULE_HORIZON_DAYS,
                maxCount = MAX_ONGOING_START_ALARMS
            )
            upcomingStarts.forEachIndexed { index, startEvent ->
                val startMillis = startEvent.startAt.atZone(zone).toInstant().toEpochMilli()
                val startIntent = Intent(context, ReminderReceiver::class.java).apply {
                    putExtra(EXTRA_KIND, KIND_ONGOING_START)
                }
                scheduleAlarm(
                    alarmManager = alarmManager,
                    context = context,
                    requestCode = ONGOING_START_ALARM_BASE + index,
                    triggerMillis = startMillis + 1_000L,
                    intent = startIntent,
                    useAlarmClock = reminder.alarmClockMode
                )
            }
        } else {
            NotificationManagerCompat.from(context).cancel(ONGOING_CLASS_NOTIFICATION_ID)
        }

        val upcomingExams = if (reminder.examReminderEnabled) {
            ScheduleLogic.upcomingExamReminderEvents(
                now = now,
                exams = exams,
                settings = reminder,
                horizonDays = PRESCHEDULE_HORIZON_DAYS,
                maxCount = MAX_EXAM_ALARMS
            )
        } else {
            emptyList()
        }
        upcomingExams.forEachIndexed { index, examEvent ->
            val triggerMillis = examEvent.triggerAt.atZone(zone).toInstant().toEpochMilli()
            val startMillis = examEvent.startAt.atZone(zone).toInstant().toEpochMilli()
            val endMillis = examEvent.endAt.atZone(zone).toInstant().toEpochMilli()
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra(EXTRA_KIND, KIND_EXAM)
                putExtra(EXTRA_EXAM_TITLE, examEvent.exam.title)
                putExtra(EXTRA_EXAM_TIME, "${examEvent.exam.date} ${examEvent.exam.startTime}–${examEvent.exam.endTime}")
                putExtra(EXTRA_EXAM_LOCATION, examEvent.exam.location)
                putExtra(EXTRA_EXAM_NOTE, examEvent.exam.note)
                putExtra(EXTRA_EXAM_STAGE, examEvent.stage.name)
                putExtra(EXTRA_MINUTES_BEFORE, examEvent.minutesBefore)
                putExtra(
                    EXTRA_NOTIFICATION_ID,
                    30_000 + ((examEvent.exam.id + examEvent.stage.name).hashCode() and 0x7FFF)
                )
                putExtra(EXTRA_COURSE_START_MILLIS, startMillis)
                putExtra(EXTRA_COURSE_END_MILLIS, endMillis)
                putExtra(EXTRA_XIAOMI_FOCUS, reminder.xiaomiFocusEnabled)
            }
            scheduleAlarm(
                alarmManager = alarmManager,
                context = context,
                requestCode = EXAM_ALARM_BASE + index,
                triggerMillis = triggerMillis,
                intent = intent,
                useAlarmClock = reminder.alarmClockMode
            )
        }
        val nextExam = upcomingExams.firstOrNull()

        val upcomingCampusActivities = ScheduleLogic.upcomingCampusActivityReminderEvents(
            now = now,
            activities = campusActivities,
            minutesBefore = reminder.minutesBefore.coerceAtLeast(15),
            horizonDays = PRESCHEDULE_HORIZON_DAYS,
            maxCount = MAX_ACTIVITY_ALARMS
        )
        upcomingCampusActivities.forEachIndexed { index, actEvent ->
            val triggerMillis = actEvent.triggerAt.atZone(zone).toInstant().toEpochMilli()
            val startMillis = actEvent.startAt.atZone(zone).toInstant().toEpochMilli()
            val endMillis = actEvent.endAt.atZone(zone).toInstant().toEpochMilli()
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra(EXTRA_KIND, KIND_ACTIVITY)
                putExtra(EXTRA_ACTIVITY_TITLE, actEvent.activity.title)
                putExtra(EXTRA_ACTIVITY_TIME, "${actEvent.activity.date.orEmpty()} ${actEvent.activity.startTime.orEmpty()}–${actEvent.activity.endTime.orEmpty()}")
                putExtra(EXTRA_ACTIVITY_LOCATION, actEvent.activity.location)
                putExtra(EXTRA_ACTIVITY_STAGE, actEvent.stage.name)
                putExtra(EXTRA_MINUTES_BEFORE, actEvent.minutesBefore)
                putExtra(
                    EXTRA_NOTIFICATION_ID,
                    50_000 + ((actEvent.activity.id + actEvent.stage.name).hashCode() and 0x7FFF)
                )
                putExtra(EXTRA_COURSE_START_MILLIS, startMillis)
                putExtra(EXTRA_COURSE_END_MILLIS, endMillis)
                putExtra(EXTRA_XIAOMI_FOCUS, reminder.xiaomiFocusEnabled)
            }
            scheduleAlarm(
                alarmManager = alarmManager,
                context = context,
                requestCode = ACTIVITY_ALARM_BASE + index,
                triggerMillis = triggerMillis,
                intent = intent,
                useAlarmClock = reminder.alarmClockMode
            )
        }

        if (reminder.weeklyOnlineReminderEnabled) {
            nextOnlineDigestTrigger(now, semester, courses)?.let { triggerAt ->
                val triggerMillis = triggerAt.atZone(zone).toInstant().toEpochMilli()
                val digestIntent = Intent(context, ReminderReceiver::class.java).apply {
                    putExtra(EXTRA_KIND, KIND_ONLINE_DIGEST)
                    putExtra(EXTRA_XIAOMI_FOCUS, reminder.xiaomiFocusEnabled)
                }
                scheduleAlarm(
                    alarmManager = alarmManager,
                    context = context,
                    requestCode = ONLINE_DIGEST_ALARM_REQUEST_CODE,
                    triggerMillis = triggerMillis,
                    intent = digestIntent,
                    useAlarmClock = false
                )
            }
        }

        val hasAnyActiveReminderFeature = reminder.enabled ||
            reminder.examReminderEnabled ||
            reminder.ongoingClassNotification ||
            reminder.weeklyOnlineReminderEnabled ||
            campusActivities.any { it.reminderEnabled || it.remindEvaluate }
        if (hasAnyActiveReminderFeature) {
            val resyncTriggerMillis = computeWindowResyncTriggerMillis(now, zone)
            val resyncIntent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra(EXTRA_KIND, KIND_RESYNC_WINDOW)
            }
            scheduleAlarm(
                alarmManager = alarmManager,
                context = context,
                requestCode = RESYNC_WINDOW_ALARM_REQUEST_CODE,
                triggerMillis = resyncTriggerMillis,
                intent = resyncIntent,
                useAlarmClock = false,
                wakeup = true
            )
        }

        return ReminderSyncResult(nextClass, nextExam, upcomingClasses.size, upcomingExams.size)
    }

    internal fun computeWindowResyncTriggerMillis(now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): Long =
        now.plusDays(RESYNC_WINDOW_LEAD_DAYS).atZone(zone).toInstant().toEpochMilli()

    private fun scheduleWidgetBoundaryLocked(
        context: Context,
        now: LocalDateTime,
        alarmManager: AlarmManager,
        zone: ZoneId,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        semester: SemesterSettings,
        dayOverrides: List<DayOverrideEntity>,
        sessionExceptions: List<SessionExceptionEntity>,
        exams: List<ExamEntity>,
        campusActivities: List<CampusActivityEntity> = emptyList()
    ) {
        if (!WidgetAppearanceHelper.hasAnyPinnedWidgets(context)) {
            cancelAlarm(alarmManager, context, WIDGET_REFRESH_ALARM_REQUEST_CODE)
            return
        }
        val nextAt = ScheduleLogic.nextWidgetRefreshAt(
            now = now,
            courses = courses,
            sessions = sessions,
            settings = semester,
            dayOverrides = dayOverrides,
            sessionExceptions = sessionExceptions,
            exams = exams,
            campusActivities = campusActivities
        )
        // Schedule +1s past the boundary so widget evaluate checks >= start/end cleanly.
        val triggerMillis = nextAt.atZone(zone).toInstant().toEpochMilli() + 1_000L
        val refreshIntent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_KIND, KIND_WIDGET_REFRESH)
        }
        scheduleAlarm(
            alarmManager = alarmManager,
            context = context,
            requestCode = WIDGET_REFRESH_ALARM_REQUEST_CODE,
            triggerMillis = triggerMillis,
            intent = refreshIntent,
            useAlarmClock = false,
            wakeup = false
        )
    }

    internal fun nextOnlineDigestTrigger(
        now: LocalDateTime, semester: SemesterSettings, courses: List<CourseEntity>
    ): LocalDateTime? {
        val monday = runCatching { java.time.LocalDate.parse(semester.firstWeekMonday) }.getOrNull()
            ?: now.toLocalDate()
        // The next active teaching week may start before the rolling alarm window is rebuilt.
        val windowEnd = now.plusDays(PRESCHEDULE_HORIZON_DAYS)
        var candidate = nextOnlineDigestTrigger(now)
        while (candidate <= windowEnd) {
            val date = candidate.toLocalDate()
            val week = ScheduleLogic.teachingWeek(date, monday)
            if (ScheduleLogic.focusOnlineCoursesForToday(courses, week, date).any { it.isActiveInWeek }) {
                return candidate
            }
            candidate = nextOnlineDigestTrigger(candidate)
        }
        return null
    }

    internal fun nextOnlineDigestTrigger(now: LocalDateTime): LocalDateTime {
        val today = now.toLocalDate()
        val candidates = listOf(
            LocalDateTime.of(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.WEDNESDAY)), LocalTime.of(20, 0)),
            LocalDateTime.of(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)), LocalTime.of(20, 0)),
            LocalDateTime.of(today.with(TemporalAdjusters.next(DayOfWeek.WEDNESDAY)), LocalTime.of(20, 0))
        )
        return candidates.filter { it.isAfter(now) }.min()
    }

    private fun scheduleAlarm(
        alarmManager: AlarmManager,
        context: Context,
        requestCode: Int,
        triggerMillis: Long,
        intent: Intent,
        useAlarmClock: Boolean = false,
        wakeup: Boolean = true
    ) {
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmType = if (wakeup) AlarmManager.RTC_WAKEUP else AlarmManager.RTC
        try {
            if (useAlarmClock && wakeup && canScheduleExactAlarms(context)) {
                val showActivityIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val showIntent = PendingIntent.getActivity(
                    context,
                    ALARM_CLOCK_SHOW_REQUEST_CODE,
                    showActivityIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerMillis, showIntent),
                    pendingIntent
                )
            } else if (!wakeup) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, triggerMillis, pendingIntent)
            } else if (canScheduleExactAlarms(context)) {
                alarmManager.setExactAndAllowWhileIdle(alarmType, triggerMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(alarmType, triggerMillis, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(alarmType, triggerMillis, pendingIntent)
        }
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelAlarm(alarmManager, context, CLASS_ALARM_REQUEST_CODE)
        cancelAlarm(alarmManager, context, EXAM_ALARM_REQUEST_CODE)
        cancelAlarm(alarmManager, context, ONGOING_START_ALARM_REQUEST_CODE)
        cancelAlarm(alarmManager, context, ONGOING_END_ALARM_REQUEST_CODE)
        cancelAlarm(alarmManager, context, ONLINE_DIGEST_ALARM_REQUEST_CODE)
        cancelAlarm(alarmManager, context, WIDGET_REFRESH_ALARM_REQUEST_CODE)
        cancelAlarm(alarmManager, context, RESYNC_WINDOW_ALARM_REQUEST_CODE)
        for (i in 0 until MAX_CLASS_ALARMS) {
            cancelAlarm(alarmManager, context, CLASS_ALARM_BASE + i)
        }
        for (i in 0 until MAX_EXAM_ALARMS) {
            cancelAlarm(alarmManager, context, EXAM_ALARM_BASE + i)
        }
        for (i in 0 until MAX_ONGOING_START_ALARMS) {
            cancelAlarm(alarmManager, context, ONGOING_START_ALARM_BASE + i)
        }
        for (i in 0 until MAX_ACTIVITY_ALARMS) {
            cancelAlarm(alarmManager, context, ACTIVITY_ALARM_BASE + i)
        }
    }

    private fun cancelAlarm(alarmManager: AlarmManager, context: Context, requestCode: Int) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val existing = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    @SuppressLint("MissingPermission")
    fun postLiveClassNotification(
        context: Context,
        title: String,
        body: String,
        shortIslandTitle: String,
        detailText: String,
        notificationId: Int,
        channelId: String = CHANNEL_ID,
        targetEpochMillis: Long? = null,
        startEpochMillis: Long? = null,
        endEpochMillis: Long? = null,
        progressPercent: Int? = null,
        dismissLabel: String? = "我已到达",
        promotedLive: Boolean = false,
        xiaomiFocusEnabled: Boolean = false,
        timeoutAfterMillis: Long? = null
    ): Boolean {
        createChannels(context)
        if (!canPostNotifications(context)) return false
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val ongoingChannel = channelId == ONGOING_CHANNEL_ID ||
            channelId == LIVE_CHANNEL_ID ||
            channelId == PRE_CLASS_LIVE_CHANNEL_ID ||
            promotedLive
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (channelId == ONGOING_CHANNEL_ID) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(!ongoingChannel)
            .setOngoing(ongoingChannel)
            .setOnlyAlertOnce(notificationId == ONGOING_CLASS_NOTIFICATION_ID || channelId == ONGOING_CHANNEL_ID)
            .setContentIntent(contentIntent)

        if (promotedLive) {
            builder.extras.putBoolean("android.requestPromotedOngoing", true)
            if (shortIslandTitle.isNotBlank()) {
                builder.extras.putString("android.shortCriticalText", shortIslandTitle.take(7))
            }
        }
        if (targetEpochMillis != null && targetEpochMillis > System.currentTimeMillis()) {
            builder.setWhen(targetEpochMillis)
            builder.setShowWhen(true)
            builder.setUsesChronometer(true)
            builder.setChronometerCountDown(true)
        }
        if (progressPercent != null && !promotedLive) {
            builder.setProgress(100, progressPercent.coerceIn(0, 100), false)
            if (detailText.isNotBlank()) {
                builder.setSubText(detailText)
            }
        }
        if (!dismissLabel.isNullOrBlank()) {
            val dismissIntent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra(EXTRA_KIND, KIND_DISMISS)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            val dismissPending = PendingIntent.getBroadcast(
                context,
                40_000 + (notificationId and 0x3FFF),
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, dismissLabel, dismissPending)
        }
        if (timeoutAfterMillis != null && timeoutAfterMillis > 0L) {
            builder.setTimeoutAfter(timeoutAfterMillis)
        }
        if (xiaomiFocusEnabled) {
            val focusJson = FocusNotificationHelper.buildFocusParamJson(
                ticker = title,
                shortTitle = shortIslandTitle,
                detailText = detailText,
                startEpochMillis = startEpochMillis,
                endEpochMillis = endEpochMillis,
                isCountDown = true,
                progressPercent = progressPercent
            )
            builder.extras.putString("miui.focus.param", focusJson)
        }
        NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        return true
    }

    @SuppressLint("MissingPermission")
    fun postNotification(
        context: Context,
        title: String,
        body: String,
        notificationId: Int,
        channelId: String = CHANNEL_ID
    ): Boolean = postLiveClassNotification(
        context = context,
        title = title,
        body = body,
        shortIslandTitle = title,
        detailText = body,
        notificationId = notificationId,
        channelId = channelId,
        dismissLabel = null,
        promotedLive = false,
        xiaomiFocusEnabled = false
    )

    fun scheduleDelayedTestReminder(
        context: Context,
        delaySeconds: Int = 10,
        useAlarmClock: Boolean,
        xiaomiFocusEnabled: Boolean
    ): Boolean {
        createChannels(context)
        if (!canPostNotifications(context)) return false
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerMillis = System.currentTimeMillis() + delaySeconds.coerceIn(3, 60) * 1_000L
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_KIND, KIND_TEST_BG)
            putExtra(EXTRA_NOTIFICATION_ID, TEST_CLASS_NOTIFICATION_ID)
            putExtra(EXTRA_XIAOMI_FOCUS, xiaomiFocusEnabled)
        }
        scheduleAlarm(
            alarmManager = alarmManager,
            context = context,
            requestCode = TEST_BG_ALARM_REQUEST_CODE,
            triggerMillis = triggerMillis,
            intent = intent,
            useAlarmClock = useAlarmClock
        )
        return true
    }

    fun postTestNotification(
        context: Context,
        nextEvent: ReminderEvent?,
        xiaomiFocusEnabled: Boolean = false
    ): Boolean {
        val title = nextEvent?.let { "测试上课提醒 · ${it.course.name}" } ?: "课间 · 上课提醒已就绪"
        val body = if (nextEvent != null) {
            val loc = nextEvent.effectiveLocation.ifBlank { "地点待填写" }
            "${nextEvent.startAt.toLocalTime()}–${nextEvent.endAt.toLocalTime()} · $loc"
        } else {
            "本地通知通道正常，新课程添加后将自动按提前时间提醒。"
        }
        val nowMillis = System.currentTimeMillis()
        return postLiveClassNotification(
            context = context,
            title = title,
            body = body,
            shortIslandTitle = nextEvent?.course?.name?.take(4)?.let { "$it·测试" } ?: "课间·测试",
            detailText = body,
            notificationId = TEST_CLASS_NOTIFICATION_ID,
            channelId = PRE_CLASS_LIVE_CHANNEL_ID,
            targetEpochMillis = nowMillis + 15 * 60_000L,
            startEpochMillis = nowMillis,
            endEpochMillis = nowMillis + 15 * 60_000L,
            dismissLabel = "知道了",
            promotedLive = true,
            xiaomiFocusEnabled = xiaomiFocusEnabled,
            timeoutAfterMillis = 120_000L
        )
    }

    fun postLowElectricityAlert(
        context: Context,
        roomLabel: String,
        remainingKwh: Double,
        remainingYuan: Double,
        thresholdKwh: Double
    ): Boolean {
        val room = roomLabel.ifBlank { "宿舍" }
        val title = "电费余量提醒 · $room"
        val body = "当前仅剩 ${CampusLogic.formatDecimal(remainingKwh)} 度（约 ¥${CampusLogic.formatMoney(remainingYuan)}），已低于 ${CampusLogic.formatDecimal(thresholdKwh)} 度，记得用校园卡充值。"
        return postNotification(context, title, body, LOW_ELECTRICITY_NOTIFICATION_ID, CAMPUS_ALERT_CHANNEL_ID)
    }
}
