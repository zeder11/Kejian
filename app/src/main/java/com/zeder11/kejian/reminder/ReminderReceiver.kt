package com.zeder11.kejian.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.zeder11.kejian.KeJianApplication
import com.zeder11.kejian.logic.CampusActivityReminderStage
import com.zeder11.kejian.logic.ExamReminderStage
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.widget.KeJianWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** A late pre-event alarm must describe the actual time left at delivery. */
internal fun deliveredReminderTitle(
    kind: String, stage: String?, name: String, configuredMinutes: Int,
    startMillis: Long?, endMillis: Long?, postedAt: Long, zone: ZoneId = ZoneId.systemDefault()
): String? {
    if (kind == ReminderScheduler.KIND_ACTIVITY && stage == CampusActivityReminderStage.POST_EVALUATE.name) {
        return "二课活动评价提醒 · $name"
    }
    if (endMillis != null && postedAt >= endMillis) return null
    if (startMillis != null && postedAt >= startMillis) {
        return when (kind) {
            ReminderScheduler.KIND_EXAM -> "考试已开始 · $name"
            ReminderScheduler.KIND_ACTIVITY -> "活动已开始 · $name"
            else -> "课程已开始 · $name"
        }
    }
    if (kind == ReminderScheduler.KIND_EXAM && stage == ExamReminderStage.DAY_BEFORE.name) {
        if (startMillis == null) return "明天有考试 · $name"
        val today = Instant.ofEpochMilli(postedAt).atZone(zone).toLocalDate()
        return when (Instant.ofEpochMilli(startMillis).atZone(zone).toLocalDate()) {
            today -> "今天有考试 · $name"
            today.plusDays(1) -> "明天有考试 · $name"
            else -> "考试提醒 · $name"
        }
    }
    // Older pending intents can lack timestamps. Keep their original lead as a fallback.
    val minutes = if (startMillis == null) configuredMinutes.toLong() else {
        val remaining = startMillis - postedAt
        if (remaining < 60_000L) 0L else (remaining - 1L) / 60_000L + 1L
    }
    return when (kind) {
        ReminderScheduler.KIND_EXAM -> if (minutes > 0) "$minutes 分钟后考试 · $name" else "即将考试 · $name"
        ReminderScheduler.KIND_ACTIVITY -> if (minutes > 0) "$minutes 分钟后活动 · $name" else "活动即将开始 · $name"
        else -> if (minutes > 0) "$minutes 分钟后上课 · $name" else "即将上课 · $name"
    }
}

class ReminderReceiver : BroadcastReceiver() {
    private inline fun runIsolated(block: () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(ReminderScheduler.EXTRA_KIND) ?: ReminderScheduler.KIND_CLASS
        val notificationId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 1002)
        val xiaomiFocusEnabled = intent.getBooleanExtra(ReminderScheduler.EXTRA_XIAOMI_FOCUS, false)

        if (kind == ReminderScheduler.KIND_DISMISS) {
            NotificationManagerCompat.from(context).cancel(notificationId)
            return
        }

        if (kind == ReminderScheduler.KIND_TEST_BG) {
            val nowMillis = System.currentTimeMillis()
            runIsolated {
                ReminderScheduler.postLiveClassNotification(
                    context = context,
                    title = "后台测试通知已送达 · 课间",
                    body = "本次 10 秒后台测试通知已送达（实际课程与考试排程请查看「我的 → 提醒」下次提醒时间）。",
                    shortIslandTitle = "测试通知·送达",
                    detailText = "本次 10 秒后台测试已送达",
                    notificationId = ReminderScheduler.TEST_CLASS_NOTIFICATION_ID,
                    channelId = ReminderScheduler.PRE_CLASS_LIVE_CHANNEL_ID,
                    targetEpochMillis = nowMillis + 15 * 60_000L,
                    startEpochMillis = nowMillis,
                    endEpochMillis = nowMillis + 15 * 60_000L,
                    dismissLabel = "知道了",
                    promotedLive = true,
                    xiaomiFocusEnabled = xiaomiFocusEnabled,
                    timeoutAfterMillis = 120_000L
                )
            }
            return
        }

        if (kind == ReminderScheduler.KIND_RESYNC_WINDOW) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    runIsolated { ReminderScheduler.sync(context) }
                    runIsolated { KeJianWidgetProvider.updateAll(context) }
                } finally {
                    pending.finish()
                }
            }
            return
        }

        if (kind == ReminderScheduler.KIND_WIDGET_REFRESH) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    ReminderScheduler.refreshWidgetsAndRearm(
                        refresh = { runIsolated { KeJianWidgetProvider.updateAll(context) } },
                        rearm = { runIsolated { ReminderScheduler.syncWidgetBoundary(context, it) } }
                    )
                } finally {
                    pending.finish()
                }
            }
            return
        }

        if (kind == ReminderScheduler.KIND_ONGOING_START || kind == ReminderScheduler.KIND_ONGOING_END) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (kind == ReminderScheduler.KIND_ONGOING_END) {
                        runIsolated { NotificationManagerCompat.from(context).cancel(ReminderScheduler.ONGOING_CLASS_NOTIFICATION_ID) }
                    }
                    runIsolated { ReminderScheduler.sync(context) }
                    runIsolated { KeJianWidgetProvider.updateAll(context) }
                } finally {
                    pending.finish()
                }
            }
            return
        }

        if (kind == ReminderScheduler.KIND_ONLINE_DIGEST) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    // Digest candidates are strictly future. Advancing the clock can skip other alarms.
                    val receivedAt = LocalDateTime.now()
                    runIsolated {
                        val app = context.applicationContext as KeJianApplication
                        val semester = app.repository.currentSettings()
                        val courses = app.database.scheduleDao().getCoursesOnce()
                        val today = LocalDate.now()
                        val monday = runCatching { LocalDate.parse(semester.firstWeekMonday) }.getOrNull() ?: today
                        val currentWeek = ScheduleLogic.teachingWeek(today, monday)
                        val active = ScheduleLogic.focusOnlineCoursesForToday(courses, currentWeek, today)
                            .filter { it.isActiveInWeek }
                        if (active.isNotEmpty()) {
                            val names = active.take(3).joinToString("、") { it.course.name }
                            val suffix = if (active.size > 3) " 等 ${active.size} 门" else ""
                            ReminderScheduler.postLiveClassNotification(
                                context = context,
                                title = "本周有 ${active.size} 门进行中的线上通识课",
                                body = "${names}${suffix}，别忘了关注开课与截止时间。",
                                shortIslandTitle = "线上课 (${active.size})",
                                detailText = names,
                                notificationId = ReminderScheduler.ONLINE_DIGEST_NOTIFICATION_ID,
                                channelId = ReminderScheduler.CHANNEL_ID,
                                dismissLabel = "知道了",
                                promotedLive = false,
                                xiaomiFocusEnabled = xiaomiFocusEnabled
                            )
                        }
                    }
                    runIsolated { ReminderScheduler.sync(context, widgetAt = receivedAt) }
                } finally {
                    pending.finish()
                }
            }
            return
        }

        val startMillis = intent.getLongExtra(ReminderScheduler.EXTRA_COURSE_START_MILLIS, 0L).takeIf { it > 0L }
        val endMillis = intent.getLongExtra(ReminderScheduler.EXTRA_COURSE_END_MILLIS, 0L).takeIf { it > 0L }
        val name: String
        val stageName: String?
        val minutesBefore: Int
        val body: String
        val shortTitle: String
        val detailText: String
        val channelId: String
        val isClass = kind == ReminderScheduler.KIND_CLASS

        if (kind == ReminderScheduler.KIND_EXAM) {
            name = intent.getStringExtra(ReminderScheduler.EXTRA_EXAM_TITLE) ?: return
            val time = intent.getStringExtra(ReminderScheduler.EXTRA_EXAM_TIME).orEmpty()
            val location = intent.getStringExtra(ReminderScheduler.EXTRA_EXAM_LOCATION).orEmpty()
            val note = intent.getStringExtra(ReminderScheduler.EXTRA_EXAM_NOTE).orEmpty()
            stageName = intent.getStringExtra(ReminderScheduler.EXTRA_EXAM_STAGE)
            minutesBefore = intent.getIntExtra(ReminderScheduler.EXTRA_MINUTES_BEFORE, 60)
            channelId = ReminderScheduler.EXAM_CHANNEL_ID
            body = listOf(time, location.ifBlank { "考场待填写" }, note)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            shortTitle = name
            detailText = listOf(time, location).filter { it.isNotBlank() }.joinToString(" · ")
        } else if (kind == ReminderScheduler.KIND_ACTIVITY) {
            name = intent.getStringExtra(ReminderScheduler.EXTRA_ACTIVITY_TITLE) ?: return
            val time = intent.getStringExtra(ReminderScheduler.EXTRA_ACTIVITY_TIME).orEmpty()
            val location = intent.getStringExtra(ReminderScheduler.EXTRA_ACTIVITY_LOCATION).orEmpty()
            stageName = intent.getStringExtra(ReminderScheduler.EXTRA_ACTIVITY_STAGE)
            minutesBefore = intent.getIntExtra(ReminderScheduler.EXTRA_MINUTES_BEFORE, 30)
            channelId = ReminderScheduler.CAMPUS_ALERT_CHANNEL_ID
            if (stageName == CampusActivityReminderStage.POST_EVALUATE.name) {
                body = "活动已结束，记得去学工系统完成有效评价（+0.1 诚信积分）"
                shortTitle = "活动评价"
                detailText = name
            } else {
                body = listOf(time, location.ifBlank { "地点待填写" })
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                shortTitle = "${name.take(4)}·活动"
                detailText = listOf(location.ifBlank { "地点待填" }, time).joinToString(" · ")
            }
        } else {
            name = intent.getStringExtra(ReminderScheduler.EXTRA_COURSE_NAME) ?: return
            stageName = null
            val time = intent.getStringExtra(ReminderScheduler.EXTRA_COURSE_TIME).orEmpty()
            val location = intent.getStringExtra(ReminderScheduler.EXTRA_COURSE_LOCATION).orEmpty()
            minutesBefore = intent.getIntExtra(ReminderScheduler.EXTRA_MINUTES_BEFORE, 15)
            channelId = ReminderScheduler.PRE_CLASS_LIVE_CHANNEL_ID
            body = listOf(time, location.ifBlank { "地点待填写" })
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            shortTitle = "${name.take(4)}·上课"
            detailText = listOf(location.ifBlank { "教室待填" }, time).joinToString(" · ")
        }

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runIsolated {
                    val postedAt = System.currentTimeMillis()
                    val title = deliveredReminderTitle(
                        kind, stageName, name, minutesBefore, startMillis, endMillis, postedAt
                    ) ?: return@runIsolated
                    ReminderScheduler.postLiveClassNotification(
                        context = context,
                        title = title,
                        body = body,
                        shortIslandTitle = shortTitle,
                        detailText = detailText,
                        notificationId = notificationId,
                        channelId = channelId,
                        targetEpochMillis = if (isClass) startMillis else null,
                        startEpochMillis = if (isClass) postedAt else null,
                        endEpochMillis = if (isClass) startMillis else null,
                        progressPercent = null,
                        dismissLabel = if (isClass) "我已到达" else null,
                        promotedLive = isClass,
                        xiaomiFocusEnabled = xiaomiFocusEnabled,
                        timeoutAfterMillis = if (isClass) {
                            startMillis?.let { (it - postedAt + 60_000L).coerceAtLeast(60_000L) }
                        } else {
                            null
                        }
                    )
                }
                // Only resync the 14-day alarm window when stale (>= 3 days) to avoid waking & re-registering 160+ alarms on every class.
                ReminderScheduler.refreshWidgetsAndRearm(
                    refresh = { runIsolated { KeJianWidgetProvider.updateAll(context) } },
                    rearm = { runIsolated { ReminderScheduler.syncIfWindowStale(context, widgetAt = it) } }
                )
            } finally {
                pending.finish()
            }
        }
    }
}
