package com.zeder11.kejian.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.zeder11.kejian.KeJianApplication
import com.zeder11.kejian.R
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.logic.ScheduleLogic
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.time.LocalTime

private data class TodayWidgetRow(
    val start: LocalTime?,
    val title: String,
    val meta: String,
    val status: String,
    val colorArgb: Int,
    val active: Boolean,
    val finished: Boolean
)

class TodayListWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        TodayListViewsFactory(applicationContext)
}

internal class TodayListViewsFactory(
    private val context: Context,
    private val clock: () -> LocalDateTime = LocalDateTime::now
) : RemoteViewsService.RemoteViewsFactory {
    private var rows: List<TodayWidgetRow> = emptyList()
    private var theme: WidgetThemeColors = WidgetThemeColors(
        isNight = false,
        surfaceColor = 0xFFFBFCFB.toInt(),
        borderColor = 0xFFDCE3DF.toInt(),
        primaryColor = 0xFF2F6F68.toInt(),
        inkColor = 0xFF17252D.toInt(),
        secondaryInkColor = 0xFF68747A.toInt(),
        fillAlphaByte = 255
    )

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        runCatching {
            val app = context.applicationContext as KeJianApplication
            val dao = app.database.scheduleDao()
            runBlocking {
                val courses = dao.getCoursesOnce()
                val sessions = dao.getSessionsOnce()
                val dayOverrides = dao.getDayOverridesOnce()
                val sessionExceptions = dao.getSessionExceptionsOnce()
                val exams = dao.getExamsOnce()
                val campusActivities = dao.getCampusActivitiesOnce()
                val settings = app.repository.currentSettings()
                val appearance = app.repository.currentAppearanceSettings()
                theme = WidgetAppearanceHelper.resolveTheme(context, appearance)

                val now = clock()
                val today = now.toLocalDate()
                val nowTime = now.toLocalTime()
                val list = mutableListOf<TodayWidgetRow>()

                exams.filter { it.date == today.toString() }
                    .sortedBy { it.startTime }
                    .forEach { exam ->
                        val start = runCatching { LocalTime.parse(exam.startTime) }.getOrNull()
                        val end = runCatching { LocalTime.parse(exam.endTime) }.getOrNull()
                        val ongoing = start != null && end != null && !nowTime.isBefore(start) && nowTime.isBefore(end)
                        val finished = end != null && !nowTime.isBefore(end)
                        val loc = exam.location.ifBlank { "考场待填" }
                        list += TodayWidgetRow(
                            start = start,
                            title = "考试 · ${exam.title}",
                            meta = "${exam.startTime}–${exam.endTime} · $loc",
                            status = when {
                                ongoing -> "考试中"
                                finished -> "已考"
                                else -> "今日考试"
                            },
                            colorArgb = WidgetAppearanceHelper.courseAccentColor(exam.colorIndex, theme.isNight),
                            active = ongoing,
                            finished = finished
                        )
                    }

                ScheduleLogic.scheduledActivitiesForDate(today, campusActivities)
                    .forEach { act ->
                        val start = act.startTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                        val end = act.endTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                        val ongoing = start != null && end != null && !nowTime.isBefore(start) && nowTime.isBefore(end)
                        val finished = end != null && !nowTime.isBefore(end)
                        val loc = act.location.ifBlank { act.category.label }
                        list += TodayWidgetRow(
                            start = start,
                            title = "活动 · ${act.title}",
                            meta = "${act.startTime.orEmpty()}–${act.endTime.orEmpty()} · $loc",
                            status = when {
                                ongoing -> "进行中"
                                finished -> "已结束"
                                else -> "二课活动"
                            },
                            colorArgb = theme.primaryColor,
                            active = ongoing,
                            finished = finished
                        )
                    }

                val plan = ScheduleLogic.planForDate(
                    date = today,
                    courses = courses,
                    sessions = sessions,
                    settings = settings,
                    dayOverrides = dayOverrides,
                    sessionExceptions = sessionExceptions
                )
                plan.occurrences.forEach { occ ->
                    val ongoing = !nowTime.isBefore(occ.start) && nowTime.isBefore(occ.end)
                    val finished = !nowTime.isBefore(occ.end)
                    val periodLabel = if (occ.session.startPeriod == occ.session.endPeriod) {
                        "第${occ.session.startPeriod}节"
                    } else {
                        "第${occ.session.startPeriod}-${occ.session.endPeriod}节"
                    }
                    val loc = if (occ.effectiveLocation.isBlank()) {
                        "地点待填"
                    } else if (occ.hasLocationOverride) {
                        "临·${occ.effectiveLocation}"
                    } else {
                        "@${occ.effectiveLocation}"
                    }
                    val prefix = if (occ.course.kind == CourseKind.ACTIVITY) "社团·" else ""
                    list += TodayWidgetRow(
                        start = occ.start,
                        title = "$prefix${occ.course.name}",
                        meta = "${occ.start}–${occ.end} · $periodLabel · $loc",
                        status = when {
                            ongoing -> "上课中"
                            finished -> "已下课"
                            else -> "待上"
                        },
                        colorArgb = WidgetAppearanceHelper.courseAccentColor(occ.course.colorIndex, theme.isNight),
                        active = ongoing,
                        finished = finished
                    )
                }
                // Keep ongoing and upcoming entries above completed ones regardless of type.
                rows = list.sortedWith(compareBy({ it.finished }, { it.start ?: LocalTime.MAX }))
            }
        }
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_today_list_item)
        return RemoteViews(context.packageName, R.layout.widget_today_list_item).apply {
            setInt(R.id.widget_item_color_bar, "setColorFilter", row.colorArgb)
            setTextViewText(R.id.widget_item_title, row.title)
            setTextColor(R.id.widget_item_title, if (row.finished) theme.secondaryInkColor else theme.inkColor)
            setTextViewText(R.id.widget_item_meta, row.meta)
            setTextColor(R.id.widget_item_meta, theme.secondaryInkColor)
            setTextViewText(R.id.widget_item_status, row.status)
            setTextColor(
                R.id.widget_item_status,
                when {
                    row.active -> theme.primaryColor
                    row.finished -> theme.secondaryInkColor
                    else -> theme.inkColor
                }
            )
            setOnClickFillInIntent(R.id.widget_item_root, Intent())
        }
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}
