package com.zeder11.kejian.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.zeder11.kejian.KeJianApplication
import com.zeder11.kejian.MainActivity
import com.zeder11.kejian.R
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.ui.weekdayName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

class KeJianWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetAppearanceHelper.runProviderUpdate(this, context) {
            updateWidgets(context, appWidgetManager, appWidgetIds)
        }
    }

    override fun onDisabled(context: Context) {
        WidgetAppearanceHelper.runProviderUpdate(this, context) {}
    }

    companion object {
        suspend fun updateAll(context: Context) = withContext(Dispatchers.IO) {
            val manager = AppWidgetManager.getInstance(context)
            suspend fun runIsolated(block: suspend () -> Unit) {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                }
            }
            runIsolated {
                val focusIds = manager.getAppWidgetIds(ComponentName(context, KeJianWidgetProvider::class.java))
                if (focusIds.isNotEmpty()) updateWidgets(context, manager, focusIds)
            }
            runIsolated {
                val listIds = manager.getAppWidgetIds(ComponentName(context, TodayListWidgetProvider::class.java))
                if (listIds.isNotEmpty()) TodayListWidgetProvider.updateWidgets(context, manager, listIds)
            }
            runIsolated {
                val gridIds = manager.getAppWidgetIds(ComponentName(context, WeekGridWidgetProvider::class.java))
                if (gridIds.isNotEmpty()) WeekGridWidgetProvider.updateWidgets(context, manager, gridIds)
            }
        }

        private suspend fun updateWidgets(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
            val app = context.applicationContext as KeJianApplication
            val dao = app.database.scheduleDao()
            val courses = dao.getCoursesOnce()
            val sessions = dao.getSessionsOnce()
            val dayOverrides = dao.getDayOverridesOnce()
            val sessionExceptions = dao.getSessionExceptionsOnce()
            val exams = dao.getExamsOnce()
            val campusActivities = dao.getCampusActivitiesOnce()
            val electricityReadings = dao.getElectricityReadingsOnce()
            val settings = app.repository.currentSettings()
            val campusProfile = app.repository.currentCampusProfile()
            val electricitySummary = CampusLogic.analyzeElectricity(electricityReadings, campusProfile)
            val lowElectricityHint = if (
                electricitySummary.isLowBalance &&
                campusProfile.lowElectricityAlertEnabled &&
                electricitySummary.latest != null
            ) {
                "电费偏低：余 ${CampusLogic.formatDecimal(electricitySummary.latest.remainingKwh)} 度"
            } else {
                null
            }

            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            val monday = runCatching { LocalDate.parse(settings.firstWeekMonday) }.getOrElse {
                today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            }
            val week = ScheduleLogic.teachingWeek(today, monday)
            val weekText = when {
                week < 1 -> "尚未开学"
                week > settings.totalWeeks -> "学期已结束"
                else -> "第 $week 周"
            }

            val todayPlan = ScheduleLogic.planForDate(today, courses, sessions, settings, dayOverrides, sessionExceptions)
            val todayOccs = todayPlan.occurrences
            val todayOverride = todayPlan.dayOverride
            val focus = ScheduleLogic.focusOccurrence(todayOccs, now)
            val todayActivities = ScheduleLogic.scheduledActivitiesForDate(today, campusActivities)
            val focusActivity = ScheduleLogic.focusCampusActivity(todayActivities, today, now)
            val tomorrowOccs = ScheduleLogic.occurrencesForDate(
                today.plusDays(1), courses, sessions, settings, dayOverrides, sessionExceptions
            )
            val tomorrowActivities = ScheduleLogic.scheduledActivitiesForDate(today.plusDays(1), campusActivities)
            val upcomingExams = ScheduleLogic.partitionExams(exams, now).first
            val nextExam = upcomingExams.firstOrNull()
            val todayExam = upcomingExams.firstOrNull { it.date == today.toString() }

            val overrideTag = when (todayOverride?.type) {
                DayOverrideType.SKIP -> " · 放假"
                DayOverrideType.MAKEUP -> " · 补${weekdayName(todayOverride.targetWeekday)}"
                null -> ""
            }
            val eyebrow = "$weekText · ${weekdayName(today.dayOfWeek.value)} ${today.monthValue}/${today.dayOfMonth}$overrideTag"

            val upcomingExamHint = nextExam?.let { exam ->
                val examDate = runCatching { LocalDate.parse(exam.date) }.getOrNull() ?: return@let null
                val days = ChronoUnit.DAYS.between(today, examDate)
                if (days in 0..14) {
                    val whenLabel = when (days) {
                        0L -> "今天 ${exam.startTime}"
                        1L -> "明天 ${exam.startTime}"
                        else -> "${days}天后"
                    }
                    "${exam.title}（$whenLabel）"
                } else {
                    null
                }
            }
            val urgentOnlineHint = ScheduleLogic.focusOnlineCoursesForToday(courses, week, today)
                .firstOrNull { it.daysUntilDeadline != null && it.daysUntilDeadline in 0L..7L }
                ?.let { status ->
                    val days = status.daysUntilDeadline ?: 0L
                    val whenLabel = when (days) {
                        0L -> "今天截止"
                        1L -> "明天截止"
                        else -> "${days}天后截止"
                    }
                    "线上课：${status.course.name}（$whenLabel）"
                }

            val badge: String
            val title: String
            val meta: String
            val preview: String

            val earliestFocusStart: LocalDateTime? = listOfNotNull(
                focus?.start?.atDate(today),
                focusActivity?.startTime?.let { runCatching { LocalTime.parse(it).atDate(today) }.getOrNull() }
            ).minOrNull()

            val todayExamPriority = todayExam?.let { exam ->
                val examStart = runCatching { LocalTime.parse(exam.startTime).atDate(today) }.getOrNull()
                val examEnd = runCatching { LocalTime.parse(exam.endTime).atDate(today) }.getOrNull()
                if (examStart != null && examEnd != null && examEnd.isAfter(now)) {
                    val examOngoing = !now.isBefore(examStart)
                    if (earliestFocusStart == null || examOngoing || (now.isBefore(earliestFocusStart) && examStart.isBefore(earliestFocusStart))) {
                        Triple(examOngoing, examStart, exam)
                    } else null
                } else null
            }

            if (todayExamPriority != null) {
                val (examOngoing, _, exam) = todayExamPriority
                badge = if (examOngoing) "考试中" else "今日考试"
                title = exam.title
                meta = "${exam.startTime}–${exam.endTime} · ${exam.location.ifBlank { "考场待填写" }}"
                preview = when {
                    focus != null -> "今日课程：${focus.start} ${focus.course.name}"
                    focusActivity != null -> "今日活动：${focusActivity.startTime.orEmpty()} ${focusActivity.title}"
                    tomorrowOccs.isNotEmpty() -> "明天 ${tomorrowOccs.size} 节 · 首节 ${tomorrowOccs.first().start}"
                    tomorrowActivities.isNotEmpty() -> "明天活动：${tomorrowActivities.first().startTime.orEmpty()} ${tomorrowActivities.first().title}"
                    else -> exam.note.ifBlank { "带齐证件，祝考试顺利" }
                }
            } else if (ScheduleLogic.shouldPreferCampusActivityOverClass(focus, focusActivity, today, now)) {
                val act = focusActivity!!
                val actStart = runCatching { LocalTime.parse(act.startTime.orEmpty()).atDate(today) }.getOrNull()
                val ongoing = actStart != null && !now.isBefore(actStart)
                badge = if (ongoing) "活动进行中" else "二课活动"
                title = act.title
                val loc = act.location.ifBlank { act.category.label }
                meta = "${act.startTime.orEmpty()}–${act.endTime.orEmpty()} · $loc"
                val actIdx = todayActivities.indexOf(act)
                val nextActivity = todayActivities.getOrNull(actIdx + 1)
                preview = when {
                    focus != null && nextActivity != null -> {
                        val nextActStart = runCatching { LocalTime.parse(nextActivity.startTime.orEmpty()) }.getOrNull()
                        if (nextActStart != null && nextActStart.isBefore(focus.start)) {
                            "之后 ${nextActivity.startTime.orEmpty()} ${nextActivity.title}"
                        } else {
                            "之后 ${focus.start} ${focus.course.name}"
                        }
                    }
                    focus != null -> "之后 ${focus.start} ${focus.course.name}"
                    nextActivity != null -> "之后 ${nextActivity.startTime.orEmpty()} ${nextActivity.title}"
                    upcomingExamHint != null -> "今日活动 · 考试：$upcomingExamHint"
                    lowElectricityHint != null -> "今日活动 · $lowElectricityHint"
                    tomorrowOccs.isNotEmpty() -> "明日 ${tomorrowOccs.size} 节 · 首节 ${tomorrowOccs.first().start} ${tomorrowOccs.first().course.name}"
                    tomorrowActivities.isNotEmpty() -> "明天活动：${tomorrowActivities.first().startTime.orEmpty()} ${tomorrowActivities.first().title}"
                    else -> "明日无安排"
                }
            } else if (focus == null) {
                if (todayOverride?.type == DayOverrideType.SKIP) {
                    badge = "放假"
                    title = "今日放假停课"
                    meta = todayOverride.note.ifBlank { "休息调整 · 暂无课程安排" }
                } else if (todayOccs.isEmpty() && todayActivities.isNotEmpty()) {
                    badge = "已结束"
                    title = "今天的活动结束了"
                    meta = "今日共 ${todayActivities.size} 项活动 · 已全部完成"
                } else {
                    badge = if (todayOccs.isEmpty()) "今日无课" else "已结束"
                    title = if (todayOccs.isEmpty()) "今天没有课" else "今天的课结束了"
                    meta = if (todayOccs.isEmpty()) "好好休息或预习明天安排" else "今日共 ${todayOccs.size} 节 · 已全部完成"
                }
                preview = when {
                    lowElectricityHint != null && upcomingExamHint != null -> "$lowElectricityHint · 考试：$upcomingExamHint"
                    lowElectricityHint != null && tomorrowOccs.isNotEmpty() -> "$lowElectricityHint · 明天 ${tomorrowOccs.size} 节"
                    lowElectricityHint != null -> lowElectricityHint
                    upcomingExamHint != null && tomorrowOccs.isEmpty() -> "近期考试：$upcomingExamHint"
                    upcomingExamHint != null -> "明天 ${tomorrowOccs.size} 节 · 考试：$upcomingExamHint"
                    urgentOnlineHint != null && tomorrowOccs.isNotEmpty() -> "明天 ${tomorrowOccs.size} 节 · $urgentOnlineHint"
                    urgentOnlineHint != null -> urgentOnlineHint
                    tomorrowOccs.isNotEmpty() -> {
                        val first = tomorrowOccs.first()
                        "明天 ${tomorrowOccs.size} 节 · 首节 ${first.start} ${first.course.name}"
                    }
                    tomorrowActivities.isNotEmpty() -> {
                        val firstAct = tomorrowActivities.first()
                        "明天活动：${firstAct.startTime.orEmpty()} ${firstAct.title}"
                    }
                    else -> "明天也没有课"
                }
            } else {
                val startAt = focus.start.atDate(today)
                val endAt = focus.end.atDate(today)
                val ongoing = !now.isBefore(startAt) && now.isBefore(endAt)
                badge = if (ongoing) "正在上课" else "下一节"
                title = focus.course.name
                val loc = focus.effectiveLocation.ifBlank { "地点待填写" }
                meta = "${focus.start}–${focus.end} · $loc"
                val focusIdx = todayOccs.indexOf(focus)
                val remaining = (todayOccs.size - focusIdx - 1).coerceAtLeast(0)
                val afterFocus = todayOccs.getOrNull(focusIdx + 1)
                preview = when {
                    afterFocus != null -> "之后 ${afterFocus.start} ${afterFocus.course.name}（今天还剩 $remaining 节）"
                    focusActivity != null -> "之后 ${focusActivity.startTime.orEmpty()} 活动·${focusActivity.title}"
                    upcomingExamHint != null -> "今日最后一节 · 考试：$upcomingExamHint"
                    lowElectricityHint != null -> "今日最后一节 · $lowElectricityHint"
                    tomorrowOccs.isNotEmpty() -> "今日最后一节 · 明天 ${tomorrowOccs.size} 节"
                    tomorrowActivities.isNotEmpty() -> "今日最后一节 · 明天活动 ${tomorrowActivities.first().title}"
                    else -> "今日最后一节 · 明天无课"
                }
            }

            val appearance = app.repository.currentAppearanceSettings()
            val theme = WidgetAppearanceHelper.resolveTheme(context, appearance)

            val launchIntent = WidgetAppearanceHelper.launchShortcutIntent(context, 0, "kejian://shortcut/today")
            val payQrIntent = WidgetAppearanceHelper.launchShortcutIntent(context, 101, "kejian://shortcut/qrcode")

            for (id in widgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_schedule).apply {
                    WidgetAppearanceHelper.applyContainerTheme(this, theme)
                    setTextViewText(R.id.widget_eyebrow, eyebrow)
                    setTextColor(R.id.widget_eyebrow, theme.primaryColor)
                    setTextViewText(R.id.widget_status_badge, badge)
                    setTextColor(R.id.widget_status_badge, theme.primaryColor)
                    setTextViewText(R.id.widget_course_name, title)
                    setTextColor(R.id.widget_course_name, theme.inkColor)
                    setTextViewText(R.id.widget_course_meta, meta)
                    setTextColor(R.id.widget_course_meta, theme.secondaryInkColor)
                    setTextViewText(R.id.widget_next_preview, preview)
                    setTextColor(R.id.widget_next_preview, theme.secondaryInkColor)
                    setOnClickPendingIntent(R.id.widget_root, launchIntent)
                    setOnClickPendingIntent(R.id.widget_pay_qr_button, payQrIntent)
                }
                manager.updateAppWidget(id, views)
            }
        }
    }
}
