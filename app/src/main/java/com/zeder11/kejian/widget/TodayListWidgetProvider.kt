package com.zeder11.kejian.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.zeder11.kejian.KeJianApplication
import com.zeder11.kejian.R
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.ui.weekdayName
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

class TodayListWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetAppearanceHelper.runProviderUpdate(this, context) {
            updateWidgets(context, appWidgetManager, appWidgetIds)
        }
    }

    override fun onDisabled(context: Context) {
        WidgetAppearanceHelper.runProviderUpdate(this, context) {}
    }

    companion object {
        suspend fun updateWidgets(context: Context, manager: AppWidgetManager, widgetIds: IntArray) {
            val app = context.applicationContext as KeJianApplication
            val dao = app.database.scheduleDao()
            val courses = dao.getCoursesOnce()
            val sessions = dao.getSessionsOnce()
            val dayOverrides = dao.getDayOverridesOnce()
            val sessionExceptions = dao.getSessionExceptionsOnce()
            val exams = dao.getExamsOnce()
            val campusActivities = dao.getCampusActivitiesOnce()
            val settings = app.repository.currentSettings()
            val appearance = app.repository.currentAppearanceSettings()
            val theme = WidgetAppearanceHelper.resolveTheme(context, appearance)

            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            val monday = runCatching { LocalDate.parse(settings.firstWeekMonday) }.getOrElse {
                today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            }
            val week = ScheduleLogic.teachingWeek(today, monday)
            val weekText = when {
                week < 1 -> "尚未开学"
                week > settings.totalWeeks -> "学期已结束"
                else -> "第 $week/${settings.totalWeeks} 周"
            }

            val todayPlan = ScheduleLogic.planForDate(today, courses, sessions, settings, dayOverrides, sessionExceptions)
            val todayExams = exams.filter { it.date == today.toString() }
            val todayActivities = ScheduleLogic.scheduledActivitiesForDate(today, campusActivities)
            val tomorrowOccs = ScheduleLogic.occurrencesForDate(
                today.plusDays(1), courses, sessions, settings, dayOverrides, sessionExceptions
            )

            val overrideTag = when (todayPlan.dayOverride?.type) {
                DayOverrideType.SKIP -> " · 放假"
                DayOverrideType.MAKEUP -> " · 补${weekdayName(todayPlan.dayOverride.targetWeekday)}"
                null -> ""
            }
            val eyebrow = "$weekText · ${weekdayName(today.dayOfWeek.value)} ${today.monthValue}/${today.dayOfMonth}$overrideTag"

            val summaryBadge = when {
                todayPlan.dayOverride?.type == DayOverrideType.SKIP && todayActivities.isEmpty() -> "放假停课"
                todayPlan.occurrences.isNotEmpty() && todayActivities.isNotEmpty() ->
                    "今日 ${todayPlan.occurrences.size} 节 · ${todayActivities.size} 活动"
                todayExams.isNotEmpty() && todayPlan.occurrences.isEmpty() -> "${todayExams.size} 场考试"
                todayActivities.isNotEmpty() && todayPlan.occurrences.isEmpty() -> "${todayActivities.size} 项活动"
                todayPlan.occurrences.isEmpty() -> "今日无课"
                else -> "今日 ${todayPlan.occurrences.size} 节"
            }

            val emptyText = when {
                courses.isEmpty() -> "还没有导入课表，点击这里添加或从教务同步"
                todayPlan.dayOverride?.type == DayOverrideType.SKIP ->
                    todayPlan.dayOverride.note.takeIf { it.isNotBlank() }?.let { "今日放假：$it" }
                        ?: "今日放假停课，好好休息"
                tomorrowOccs.isNotEmpty() -> {
                    val first = tomorrowOccs.first()
                    "今天没有课 · 明天 ${tomorrowOccs.size} 节 · 首节 ${first.start} ${first.course.name}"
                }
                else -> "今天没有课 · 明天也没有课"
            }

            val launchToday = WidgetAppearanceHelper.launchShortcutIntent(context, 201, "kejian://shortcut/today")
            val payQrIntent = WidgetAppearanceHelper.launchShortcutIntent(context, 202, "kejian://shortcut/qrcode")

            for (id in widgetIds) {
                val serviceIntent = Intent(context, TodayListWidgetService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                val views = RemoteViews(context.packageName, R.layout.widget_today_list).apply {
                    WidgetAppearanceHelper.applyContainerTheme(this, theme)
                    setTextViewText(R.id.widget_today_eyebrow, eyebrow)
                    setTextColor(R.id.widget_today_eyebrow, theme.primaryColor)
                    setTextViewText(R.id.widget_today_summary, summaryBadge)
                    setTextColor(R.id.widget_today_summary, theme.primaryColor)
                    setTextViewText(R.id.widget_today_empty, emptyText)
                    setTextColor(R.id.widget_today_empty, theme.secondaryInkColor)
                    setRemoteAdapter(R.id.widget_today_list, serviceIntent)
                    setEmptyView(R.id.widget_today_list, R.id.widget_today_empty)
                    setPendingIntentTemplate(R.id.widget_today_list, launchToday)
                    setOnClickPendingIntent(R.id.widget_today_list_root, launchToday)
                    setOnClickPendingIntent(R.id.widget_today_header, launchToday)
                    setOnClickPendingIntent(R.id.widget_pay_qr_button, payQrIntent)
                }
                manager.updateAppWidget(id, views)
            }
            manager.notifyAppWidgetViewDataChanged(widgetIds, R.id.widget_today_list)
        }
    }
}
