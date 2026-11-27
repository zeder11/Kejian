package com.zeder11.kejian.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import com.zeder11.kejian.data.AppearanceSettings
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.ui.CourseDark
import com.zeder11.kejian.ui.CourseLight
import com.zeder11.kejian.ui.weekdayShort
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object WeekGridWidgetRenderer {
    // Strictly cap pixel buffer under Android RemoteViews Binder IPC limit (< 1 MB).
    private const val MAX_BITMAP_BYTES = 780_000

    internal fun computeBitmapSize(widthDp: Int, heightDp: Int): Pair<Int, Int> {
        val safeW = widthDp.coerceIn(180, 600).toFloat()
        val safeH = heightDp.coerceIn(160, 640).toFloat()
        val aspect = safeW / safeH
        val maxPixels = (MAX_BITMAP_BYTES / 4).toDouble()
        val widthPx = sqrt(maxPixels * aspect).roundToInt().coerceIn(300, 620)
        val heightPx = (widthPx / aspect).roundToInt().coerceIn(260, 620)
        // Re-clamp just in case rounding pushed above MAX_BITMAP_BYTES.
        return if (widthPx * heightPx * 4 <= MAX_BITMAP_BYTES) {
            widthPx to heightPx
        } else {
            (widthPx - 8) to (heightPx - 8)
        }
    }

    internal fun renderWeekGridBitmap(
        widthDp: Int,
        heightDp: Int,
        today: LocalDate,
        weekMonday: LocalDate,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        dayOverrides: List<DayOverrideEntity>,
        sessionExceptions: List<SessionExceptionEntity>,
        exams: List<ExamEntity>,
        appearance: AppearanceSettings,
        theme: WidgetThemeColors
    ): Bitmap {
        val (widthPx, heightPx) = computeBitmapSize(widthDp, heightDp)
        val plansByDay = (1..7).associateWith { day ->
            ScheduleLogic.planForDate(
                date = weekMonday.plusDays((day - 1).toLong()),
                courses = courses,
                sessions = sessions,
                settings = settings,
                dayOverrides = dayOverrides,
                sessionExceptions = sessionExceptions
            )
        }
        val dateSet = plansByDay.values.map { it.date.toString() }.toSet()
        val examsByDate = exams.filter { it.date in dateSet }.groupBy { it.date }
        val hasWeekendActivity = (6..7).any { day ->
            val p = plansByDay.getValue(day)
            p.occurrences.isNotEmpty() || p.dayOverride != null || examsByDate.containsKey(p.date.toString())
        }
        val includeWeekend = hasWeekendActivity || today.dayOfWeek.value >= 6
        val days = if (includeWeekend) (1..7).toList() else (1..5).toList()

        val placedByDay = days.associateWith { day ->
            val p = plansByDay.getValue(day)
            if (p.dayOverride?.type == DayOverrideType.SKIP) emptyList()
            else ScheduleLogic.assignOverlapColumns(p.occurrences)
        }
        val maxUsedPeriod = days.maxOfOrNull { day ->
            placedByDay.getValue(day).maxOfOrNull { it.occurrence.session.endPeriod } ?: 0
        } ?: 0
        val totalPeriods = settings.periods.size.coerceAtLeast(1)
        val visiblePeriods = maxOf(8.coerceAtMost(totalPeriods), maxUsedPeriod).coerceIn(1, totalPeriods)

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val railWidth = 24f
        val headerHeight = 32f
        val dayCount = days.size
        val dayWidth = (widthPx - railWidth) / dayCount
        val bodyHeight = (heightPx - headerHeight).coerceAtLeast(60f)
        val periodHeight = bodyHeight / visiblePeriods

        val primaryColor = theme.primaryColor
        val inkColor = theme.inkColor
        val subInkColor = theme.secondaryInkColor
        val borderColor = theme.borderColor
        val blockPalette = (if (theme.isNight) CourseDark else CourseLight).map { it.toArgb() }

        val todayBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (primaryColor and 0x00FFFFFF) or 0x20000000
        }
        val todayHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (primaryColor and 0x00FFFFFF) or 0x2E000000
        }
        val skipColumnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (theme.isNight) 0x28FFFFFF else 0x30C7D0CD
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (borderColor and 0x00FFFFFF) or 0x99000000.toInt()
            strokeWidth = 1f
        }
        val headerTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = if (includeWeekend) 11.5f else 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val headerDatePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
        }
        val railPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subInkColor
            textSize = 10f
            textAlign = Paint.Align.CENTER
        }

        // Day column headers & background column highlight
        days.forEachIndexed { idx, day ->
            val plan = plansByDay.getValue(day)
            val isToday = plan.date == today
            val colLeft = railWidth + idx * dayWidth
            val colCenterX = colLeft + dayWidth / 2f

            if (plan.dayOverride?.type == DayOverrideType.SKIP) {
                canvas.drawRect(colLeft, headerHeight, colLeft + dayWidth, heightPx.toFloat(), skipColumnPaint)
            } else if (isToday) {
                canvas.drawRect(colLeft, headerHeight, colLeft + dayWidth, heightPx.toFloat(), todayBgPaint)
                val pillRect = RectF(colLeft + 2f, 1f, colLeft + dayWidth - 2f, headerHeight - 3f)
                canvas.drawRoundRect(pillRect, 7f, 7f, todayHeaderPaint)
            }

            val ov = plan.dayOverride
            val dayLabel = when {
                ov?.type == DayOverrideType.SKIP -> "${weekdayShort(day)}休"
                ov?.type == DayOverrideType.MAKEUP -> "${weekdayShort(day)}补"
                else -> weekdayShort(day)
            }
            headerTitlePaint.color = if (isToday) primaryColor else inkColor
            headerDatePaint.color = if (isToday) primaryColor else subInkColor
            canvas.drawText(dayLabel, colCenterX, 13f, headerTitlePaint)
            canvas.drawText("${plan.date.dayOfMonth}", colCenterX, 25f, headerDatePaint)
        }

        // Hairlines & Period rail
        canvas.drawLine(0f, headerHeight, widthPx.toFloat(), headerHeight, linePaint)
        for (p in 1..visiblePeriods) {
            val top = headerHeight + (p - 1) * periodHeight
            if (p > 1) canvas.drawLine(railWidth, top, widthPx.toFloat(), top, linePaint)
            canvas.drawText("$p", railWidth / 2f, top + periodHeight * 0.5f + 3.5f, railPaint)
        }

        val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val ghostStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = subInkColor
            alpha = 110
            pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = if (includeWeekend) 10.5f else 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val locPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subInkColor
            textSize = if (includeWeekend) 8.5f else 9.5f
        }
        val ghostTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subInkColor
            alpha = 190
            textSize = if (includeWeekend) 9.5f else 10.5f
        }

        days.forEachIndexed { idx, day ->
            val colLeft = railWidth + idx * dayWidth
            val plan = plansByDay.getValue(day)
            if (plan.dayOverride?.type == DayOverrideType.SKIP) return@forEachIndexed

            // Optional dimmed non-current-week courses
            if (appearance.showNonCurrentWeekCourses) {
                val nonCurrent = ScheduleLogic.nonCurrentWeekSessionsForDay(
                    date = plan.date,
                    courses = courses,
                    sessions = sessions,
                    settings = settings,
                    dayOverrides = dayOverrides,
                    activeOccurrences = plan.occurrences
                )
                for (item in nonCurrent) {
                    if (item.session.startPeriod > visiblePeriods) continue
                    val clippedEnd = item.session.endPeriod.coerceAtMost(visiblePeriods)
                    val top = headerHeight + (item.session.startPeriod - 1) * periodHeight + 1.5f
                    val bottom = headerHeight + clippedEnd * periodHeight - 1.5f
                    val rect = RectF(colLeft + 1.5f, top, colLeft + dayWidth - 1.5f, bottom)
                    if (rect.width() <= 6f || rect.height() <= 6f) continue
                    blockPaint.color = if (theme.isNight) 0x38283430 else 0x55DCE3E0
                    canvas.drawRoundRect(rect, 6f, 6f, blockPaint)
                    canvas.drawRoundRect(rect, 6f, 6f, ghostStrokePaint)
                    val availW = (rect.width() - 6f).toInt().coerceAtLeast(8)
                    val layout = StaticLayout.Builder
                        .obtain("非·${item.course.name}", 0, "非·${item.course.name}".length, ghostTextPaint, availW)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setIncludePad(false)
                        .setMaxLines(if (clippedEnd - item.session.startPeriod >= 1) 2 else 1)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .build()
                    canvas.save()
                    canvas.clipRect(rect)
                    canvas.translate(rect.left + 3f, rect.top + ((rect.height() - layout.height).coerceAtLeast(0f) / 2f))
                    layout.draw(canvas)
                    canvas.restore()
                }
            }

            // Active course blocks
            for (placed in placedByDay.getValue(day)) {
                val occ = placed.occurrence
                val session = occ.session
                if (session.startPeriod > visiblePeriods) continue
                val clippedEnd = session.endPeriod.coerceAtMost(visiblePeriods)
                val colW = dayWidth / placed.columnCount
                val left = colLeft + colW * placed.columnIndex + 1.5f
                val right = colLeft + colW * (placed.columnIndex + 1) - 1.5f
                val top = headerHeight + (session.startPeriod - 1) * periodHeight + 1.5f
                val bottom = headerHeight + clippedEnd * periodHeight - 1.5f
                val rect = RectF(left, top, right, bottom)
                if (rect.width() <= 6f || rect.height() <= 6f) continue

                blockPaint.color = blockPalette[((occ.course.colorIndex % blockPalette.size) + blockPalette.size) % blockPalette.size]
                canvas.drawRoundRect(rect, 7f, 7f, blockPaint)

                val availW = (rect.width() - 6f).toInt().coerceAtLeast(8)
                val loc = occ.effectiveLocation.trim()
                val titleMaxLines = when {
                    clippedEnd - session.startPeriod >= 2 -> 3
                    clippedEnd - session.startPeriod == 1 -> 2
                    else -> 1
                }
                val titleLayout = StaticLayout.Builder
                    .obtain(occ.course.name, 0, occ.course.name.length, titlePaint, availW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false)
                    .setMaxLines(titleMaxLines)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
                val locLayout = if (loc.isNotBlank() && rect.height() - titleLayout.height >= 13f) {
                    val roomTxt = if (occ.hasLocationOverride) "临·$loc" else "@$loc"
                    StaticLayout.Builder
                        .obtain(roomTxt, 0, roomTxt.length, locPaint, availW)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER)
                        .setIncludePad(false)
                        .setMaxLines(1)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .build()
                } else {
                    null
                }
                val totalH = titleLayout.height + (if (locLayout != null) 2f + locLayout.height else 0f)
                var cy = rect.top + ((rect.height() - totalH).coerceAtLeast(0f) / 2f)
                canvas.save()
                canvas.clipRect(rect)
                canvas.translate(rect.left + 3f, cy)
                titleLayout.draw(canvas)
                canvas.restore()
                if (locLayout != null) {
                    cy += titleLayout.height + 2f
                    canvas.save()
                    canvas.clipRect(rect)
                    canvas.translate(rect.left + 3f, cy)
                    locLayout.draw(canvas)
                    canvas.restore()
                }
            }
        }
        return bitmap
    }
}
