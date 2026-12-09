package com.zeder11.kejian.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.zeder11.kejian.KeJianApplication
import com.zeder11.kejian.R
import com.zeder11.kejian.logic.ScheduleLogic
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

class WeekGridWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetAppearanceHelper.runProviderUpdate(this, context) {
            updateWidgets(context, appWidgetManager, appWidgetIds)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        WidgetAppearanceHelper.runProviderUpdate(this, context) {
            updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId))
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

            val today = LocalDate.now()
            val monday = runCatching { LocalDate.parse(settings.firstWeekMonday) }.getOrElse {
                today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            }
            val rawWeek = ScheduleLogic.teachingWeek(today, monday)
            val displayWeek = rawWeek.coerceIn(1, settings.totalWeeks.coerceAtLeast(1))
            val weekMonday = monday.plusWeeks((displayWeek - 1).toLong())
            val weekSunday = weekMonday.plusDays(6)
            val weekDateStrings = (0L..6L).map { weekMonday.plusDays(it).toString() }.toSet()
            val hasWeekActivities = campusActivities.any {
                com.zeder11.kejian.logic.SecondClassLogic.isSchedulable(it) && it.date?.trim() in weekDateStrings
            }

            val titleText = when {
                rawWeek < 1 -> "未开学 · 预览第 1 周"
                rawWeek > settings.totalWeeks -> "已结课 · 第 $displayWeek/${settings.totalWeeks} 周"
                else -> "第 $displayWeek/${settings.totalWeeks} 周 · 本周课表"
            }
            val subText = "${weekMonday.monthValue}/${weekMonday.dayOfMonth}–${weekSunday.monthValue}/${weekSunday.dayOfMonth}"

            val launchWeek = WidgetAppearanceHelper.launchShortcutIntent(context, 301, "kejian://shortcut/week")
            val payQrIntent = WidgetAppearanceHelper.launchShortcutIntent(context, 302, "kejian://shortcut/qrcode")

            for (id in widgetIds) {
                val opts = manager.getAppWidgetOptions(id)
                val widthDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 290).coerceAtLeast(200)
                val heightDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 260).coerceAtLeast(180)
                val gridHeightDp = (heightDp - 44).coerceAtLeast(140)

                val bmp = if (courses.isNotEmpty() || hasWeekActivities) {
                    WeekGridWidgetRenderer.renderWeekGridBitmap(
                        widthDp = (widthDp - 22).coerceAtLeast(180),
                        heightDp = gridHeightDp,
                        today = today,
                        weekMonday = weekMonday,
                        courses = courses,
                        sessions = sessions,
                        settings = settings,
                        dayOverrides = dayOverrides,
                        sessionExceptions = sessionExceptions,
                        exams = exams,
                        campusActivities = campusActivities,
                        appearance = appearance,
                        theme = theme
                    )
                } else {
                    null
                }
                try {
                    val views = RemoteViews(context.packageName, R.layout.widget_week_grid).apply {
                        WidgetAppearanceHelper.applyContainerTheme(this, theme)
                        setTextViewText(R.id.widget_week_title, titleText)
                        setTextColor(R.id.widget_week_title, theme.primaryColor)
                        setTextViewText(R.id.widget_week_sub, subText)
                        setTextColor(R.id.widget_week_sub, theme.secondaryInkColor)
                        if (bmp != null) {
                            setViewVisibility(R.id.widget_week_grid_image, View.VISIBLE)
                            setViewVisibility(R.id.widget_week_empty, View.GONE)
                            setImageViewBitmap(R.id.widget_week_grid_image, bmp)
                        } else {
                            setViewVisibility(R.id.widget_week_grid_image, View.GONE)
                            setViewVisibility(R.id.widget_week_empty, View.VISIBLE)
                            setTextColor(R.id.widget_week_empty, theme.secondaryInkColor)
                        }
                        setOnClickPendingIntent(R.id.widget_week_root, launchWeek)
                        setOnClickPendingIntent(R.id.widget_week_header, launchWeek)
                        setOnClickPendingIntent(R.id.widget_pay_qr_button, payQrIntent)
                    }
                    manager.updateAppWidget(id, views)
                } finally {
                    if (bmp != null && !bmp.isRecycled) bmp.recycle()
                }
            }
        }
    }
}
