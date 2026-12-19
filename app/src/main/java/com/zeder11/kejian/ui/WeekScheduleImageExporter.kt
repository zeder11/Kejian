package com.zeder11.kejian.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.DocumentsContract
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.logic.DaySchedulePlan
import com.zeder11.kejian.logic.PlacedOccurrence
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil

data class WeekShareSnapshot(
    val title: String,
    val week: Int,
    val totalWeeks: Int,
    val monday: LocalDate,
    val settings: SemesterSettings,
    val courses: List<CourseEntity>,
    val sessions: List<SessionEntity>,
    val dayOverrides: List<DayOverrideEntity>,
    val sessionExceptions: List<SessionExceptionEntity>,
    val exams: List<ExamEntity>,
    val campusActivities: List<CampusActivityEntity> = emptyList(),
    val suggestedFileBaseName: String = "课间-第${week}周课表"
)

data class WeekShareGridData(
    val days: List<Int>,
    val plansByDay: Map<Int, DaySchedulePlan>,
    val placedByDay: Map<Int, List<PlacedOccurrence>>,
    val examsByDate: Map<String, List<ExamEntity>>,
    val weekExams: List<ExamEntity>,
    val activitiesByDate: Map<String, List<CampusActivityEntity>> = emptyMap(),
    val weekActivities: List<CampusActivityEntity> = emptyList(),
    val activeOnlineCourses: List<CourseEntity>,
    val hasWeekendActivity: Boolean,
    val hasAnyTags: Boolean
)

object WeekScheduleImageExporter {

    private const val SHARE_DIR = "shared_schedules"

    internal fun computeWeekGridData(
        snapshot: WeekShareSnapshot,
        includeWeekend: Boolean
    ): WeekShareGridData {
        val plansByDay = (1..7).associateWith { day ->
            ScheduleLogic.planForDate(
                date = snapshot.monday.plusDays((day - 1).toLong()),
                courses = snapshot.courses,
                sessions = snapshot.sessions,
                settings = snapshot.settings,
                dayOverrides = snapshot.dayOverrides,
                sessionExceptions = snapshot.sessionExceptions
            )
        }
        val placedByDay = (1..7).associateWith { day ->
            val plan = plansByDay.getValue(day)
            if (plan.dayOverride?.type == DayOverrideType.SKIP) {
                emptyList()
            } else {
                ScheduleLogic.assignOverlapColumns(plan.occurrences)
            }
        }
        val dateStrings = plansByDay.values.map { it.date.toString() }.toSet()
        val weekExams = snapshot.exams
            .filter { it.date in dateStrings }
            .sortedWith(compareBy({ it.date }, { it.startTime }))
        val examsByDate = weekExams.groupBy { it.date }
        val weekActivities = snapshot.campusActivities
            .filter { SecondClassLogic.isSchedulable(it) && it.date?.trim() in dateStrings }
            .sortedWith(compareBy({ it.date.orEmpty() }, { it.startTime.orEmpty() }))
        val activitiesByDate = weekActivities.groupBy { it.date?.trim().orEmpty() }
        val activeOnline = snapshot.courses
            .filter { it.kind == CourseKind.ONLINE && snapshot.week in it.startWeek..it.endWeek }
            .sortedBy { it.name }
        val hasWeekendActivity = (6..7).any { day ->
            val plan = plansByDay.getValue(day)
            val dateStr = plan.date.toString()
            plan.occurrences.isNotEmpty() || plan.dayOverride != null ||
                examsByDate.containsKey(dateStr) || activitiesByDate.containsKey(dateStr)
        }
        val days = if (includeWeekend) (1..7).toList() else (1..5).toList()
        val hasAnyTags = days.any { day ->
            val plan = plansByDay.getValue(day)
            val dateStr = plan.date.toString()
            plan.dayOverride != null || examsByDate.containsKey(dateStr) || activitiesByDate.containsKey(dateStr)
        }
        return WeekShareGridData(
            days = days,
            plansByDay = plansByDay,
            placedByDay = placedByDay,
            examsByDate = examsByDate,
            weekExams = weekExams,
            activitiesByDate = activitiesByDate,
            weekActivities = weekActivities,
            activeOnlineCourses = activeOnline,
            hasWeekendActivity = hasWeekendActivity,
            hasAnyTags = hasAnyTags
        )
    }

    internal fun buildFooterLines(data: WeekShareGridData, supplementalDetails: List<String>): List<String> = buildList {
        // Keep all seven days in the model for the hidden-weekend hint. Only publish the visible dates.
        val visibleDates = data.days.map { data.plansByDay.getValue(it).date.toString() }.toSet()
        data.weekExams.filter { it.date in visibleDates }.forEach { exam ->
            val d = runCatching { LocalDate.parse(exam.date) }.getOrNull()
            val ds = d?.let { "${it.monthValue}/${it.dayOfMonth}" } ?: exam.date
            val loc = exam.location.ifBlank { "考场待填" }
            add("考试 · $ds ${exam.startTime}–${exam.endTime}  ${exam.title}  @ $loc")
        }
        data.weekActivities.filter { it.date?.trim() in visibleDates }.forEach { act ->
            val d = act.date?.trim()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val ds = d?.let { "${it.monthValue}/${it.dayOfMonth}" } ?: act.date.orEmpty()
            val loc = act.location.ifBlank { act.category.label }
            add("活动 · $ds ${act.startTime.orEmpty()}–${act.endTime.orEmpty()}  ${act.title}  @ $loc")
        }
        if (data.activeOnlineCourses.isNotEmpty()) {
            val names = data.activeOnlineCourses.joinToString("、") {
                if (it.platform.isNotBlank()) "${it.name}(${it.platform})" else it.name
            }
            add("本周线上课：$names")
        }
        addAll(supplementalDetails)
    }

    fun renderWeekBitmap(
        snapshot: WeekShareSnapshot,
        includeWeekend: Boolean
    ): Bitmap = renderWeekBitmap(snapshot, computeWeekGridData(snapshot, includeWeekend))

    internal fun renderWeekBitmap(snapshot: WeekShareSnapshot, data: WeekShareGridData): Bitmap {
        val periods = snapshot.settings.periods
        val periodCount = periods.size.coerceAtLeast(1)
        val dayCount = data.days.size

        val outerPad = 48f
        val railWidth = 108f
        val dayWidth = if (dayCount == 7) 172f else 224f
        val widthPx = (outerPad * 2 + railWidth + dayWidth * dayCount).toInt()

        val primaryColor = Brand.toArgb()
        val inkColor = Ink.toArgb()
        val subInkColor = SecondaryInk.toArgb()
        val hairlineColor = Hairline.toArgb()
        val lightColors = CourseLight.map { it.toArgb() }

        val headerHeight = 148f
        val colHeaderHeight = if (data.hasAnyTags) 104f else 74f
        val periodHeight = 136f
        val gridHeight = periodHeight * periodCount

        val gridLeft = outerPad
        val colHeaderTop = outerPad + headerHeight
        val gridBodyTop = colHeaderTop + colHeaderHeight
        val gridRight = widthPx - outerPad
        val gridBottom = gridBodyTop + gridHeight

        // Pass 1: measure course cell text layouts before sizing the footer so any truncated/omitted
        // course details can be printed in full inside the bottom card.
        val preparedBlocks = prepareCourseBlocks(
            data = data,
            dayWidth = dayWidth,
            gridLeft = gridLeft,
            railWidth = railWidth,
            gridBodyTop = gridBodyTop,
            gridBottom = gridBottom,
            periodHeight = periodHeight,
            primaryColor = primaryColor,
            inkColor = inkColor,
            subInkColor = subInkColor,
            lightColors = lightColors
        )

        val footerLines = buildFooterLines(data, preparedBlocks.supplementalDetails)

        val contentWidthPx = (widthPx - outerPad * 2).toInt()
        val footerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = 23f
        }
        val footerLayouts = footerLines.map { line ->
            buildStaticLayout(line, footerTextPaint, contentWidthPx - 36, maxLines = 4)
        }
        val footerContentHeight = if (footerLayouts.isEmpty()) {
            0f
        } else {
            40f + footerLayouts.sumOf { it.height + 10 }.toFloat() + 24f
        }
        val bottomBrandHeight = 62f
        val totalHeightPx = ceil(
            outerPad + headerHeight + colHeaderHeight + gridHeight +
                (if (footerContentHeight > 0f) footerContentHeight + 24f else 18f) +
                bottomBrandHeight + outerPad * 0.5f
        ).toInt()

        val bitmap = Bitmap.createBitmap(widthPx, totalHeightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Opaque Paper background so image shares cleanly across messaging apps.
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Paper.toArgb() }
        canvas.drawRect(0f, 0f, widthPx.toFloat(), totalHeightPx.toFloat(), bgPaint)

        // 1. Header block
        val headerTop = outerPad
        val eyebrowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryColor
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
        }
        val startDate = snapshot.monday
        val endDate = snapshot.monday.plusDays((dayCount - 1).toLong())
        val rangeText = "${startDate.year}年 · ${startDate.monthValue}月${startDate.dayOfMonth}日 – ${endDate.monthValue}月${endDate.dayOfMonth}日"
        canvas.drawText("第 ${snapshot.week} 周 / 共 ${snapshot.totalWeeks} 周", outerPad, headerTop + 26f, eyebrowPaint)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = 42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val titleLayout = buildStaticLayout(snapshot.title, titlePaint, contentWidthPx, maxLines = 1)
        canvas.save()
        canvas.translate(outerPad, headerTop + 42f)
        titleLayout.draw(canvas)
        canvas.restore()

        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subInkColor
            textSize = 24f
        }
        canvas.drawText(rangeText, outerPad, headerTop + 124f, subPaint)

        // 2. Grid container card (bounds already computed in Pass 1)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val gridRect = RectF(gridLeft, colHeaderTop, gridRight, gridBottom)
        canvas.drawRoundRect(gridRect, 24f, 24f, cardPaint)

        val gridBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = hairlineColor
            strokeWidth = 2f
        }

        // Column headers
        val colHeaderTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val colDatePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subInkColor
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }
        val skipTintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEFF2F1.toInt() }
        val tagBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val tagTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        data.days.forEachIndexed { idx, day ->
            val plan = data.plansByDay.getValue(day)
            val date = plan.date
            val colLeft = gridLeft + railWidth + idx * dayWidth
            val colCenterX = colLeft + dayWidth / 2f

            if (plan.dayOverride?.type == DayOverrideType.SKIP) {
                canvas.drawRect(colLeft, gridBodyTop, colLeft + dayWidth, gridBottom, skipTintPaint)
            }
            canvas.drawText(weekdayName(day), colCenterX, colHeaderTop + 34f, colHeaderTitlePaint)
            canvas.drawText("${date.monthValue}/${date.dayOfMonth}", colCenterX, colHeaderTop + 62f, colDatePaint)

            if (data.hasAnyTags) {
                val ov = plan.dayOverride
                val dayHasExam = data.examsByDate.containsKey(date.toString())
                val dayHasActivity = data.activitiesByDate.containsKey(date.toString())
                val tag = when {
                    ov?.type == DayOverrideType.SKIP -> "休"
                    ov?.type == DayOverrideType.MAKEUP -> "补${weekdayShort(ov.targetWeekday)}"
                    dayHasExam -> "考"
                    dayHasActivity -> "活动"
                    else -> null
                }
                if (tag != null) {
                    tagBgPaint.color = when {
                        ov?.type == DayOverrideType.SKIP -> 0xFFE4E8E7.toInt()
                        ov?.type == DayOverrideType.MAKEUP -> 0xFFD9EAE5.toInt()
                        dayHasExam -> 0xFFF2E6C8.toInt()
                        else -> 0xFFDCEBE6.toInt()
                    }
                    tagTextPaint.color = primaryColor
                    val pillRect = RectF(colCenterX - 30f, colHeaderTop + 70f, colCenterX + 30f, colHeaderTop + 96f)
                    canvas.drawRoundRect(pillRect, 8f, 8f, tagBgPaint)
                    canvas.drawText(tag, colCenterX, colHeaderTop + 89f, tagTextPaint)
                }
            }
        }

        // Hairlines (header bottom, row dividers, column dividers)
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = hairlineColor
            strokeWidth = 1.5f
        }
        canvas.drawLine(gridLeft, gridBodyTop, gridRight, gridBodyTop, linePaint)
        for (i in 1 until periodCount) {
            val y = gridBodyTop + periodHeight * i
            canvas.drawLine(gridLeft, y, gridRight, y, linePaint)
        }
        for (idx in 0 until dayCount) {
            val x = gridLeft + railWidth + idx * dayWidth
            canvas.drawLine(x, colHeaderTop, x, gridBottom, linePaint)
        }

        // Period rail
        val railNumPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val railTimePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subInkColor
            textSize = 17f
            textAlign = Paint.Align.CENTER
        }
        val railCenterX = gridLeft + railWidth / 2f
        periods.forEachIndexed { idx, p ->
            val rowTop = gridBodyTop + idx * periodHeight
            val centerY = rowTop + periodHeight / 2f
            canvas.drawText("${p.period}", railCenterX, centerY - 10f, railNumPaint)
            canvas.drawText(p.start, railCenterX, centerY + 14f, railTimePaint)
            canvas.drawText(p.end, railCenterX, centerY + 36f, railTimePaint)
        }

        // Course blocks & SKIP overlays
        val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val blockStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }

        data.days.forEachIndexed { idx, day ->
            val colLeft = gridLeft + railWidth + idx * dayWidth
            val plan = data.plansByDay.getValue(day)
            if (plan.dayOverride?.type == DayOverrideType.SKIP) {
                val pillTop = gridBodyTop + 18f
                val note = plan.dayOverride.note.trim()
                val boxHeight = if (note.isBlank()) 72f else 120f
                val pillRect = RectF(colLeft + 10f, pillTop, colLeft + dayWidth - 10f, pillTop + boxHeight)
                blockPaint.color = 0xFFFFFFFF.toInt()
                canvas.drawRoundRect(pillRect, 14f, 14f, blockPaint)
                blockStrokePaint.color = hairlineColor
                blockStrokePaint.strokeWidth = 1.5f
                canvas.drawRoundRect(pillRect, 14f, 14f, blockStrokePaint)

                val skipPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = subInkColor
                    textSize = 22f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("放假停课", colLeft + dayWidth / 2f, pillTop + 42f, skipPaint)
                if (note.isNotBlank()) {
                    val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = subInkColor
                        textSize = 18f
                    }
                    val noteLayout = buildStaticLayout(note, notePaint, (dayWidth - 32f).toInt(), maxLines = 2, alignment = Layout.Alignment.ALIGN_CENTER)
                    canvas.save()
                    canvas.translate(colLeft + 16f, pillTop + 56f)
                    noteLayout.draw(canvas)
                    canvas.restore()
                }
                return@forEachIndexed
            }

            // Skip overlay on holiday days
        }

        for (block in preparedBlocks.blocks) {
            blockPaint.color = block.colorArgb
            canvas.drawRoundRect(block.rect, block.radius, block.radius, blockPaint)

            if (block.isActivity) {
                blockStrokePaint.color = primaryColor
                blockStrokePaint.strokeWidth = 2.5f
            } else {
                blockStrokePaint.color = 0x1A17252D
                blockStrokePaint.strokeWidth = 1.2f
            }
            canvas.drawRoundRect(block.rect, block.radius, block.radius, blockStrokePaint)

            var cursorY = block.cursorStartY
            canvas.save()
            canvas.clipRect(block.rect.left + 2f, block.rect.top + 2f, block.rect.right - 2f, block.rect.bottom - 2f)

            canvas.save()
            canvas.translate(block.rect.left + block.innerPadX, cursorY)
            block.titleLayout.draw(canvas)
            canvas.restore()
            cursorY += block.titleLayout.height

            val locLayout = block.locLayout
            if (locLayout != null && cursorY + 4f < block.blockBottom - 4f) {
                cursorY += 5f
                canvas.save()
                canvas.translate(block.rect.left + block.innerPadX, cursorY)
                locLayout.draw(canvas)
                canvas.restore()
                cursorY += locLayout.height
            }

            val teacherLayout = block.teacherLayout
            if (teacherLayout != null && cursorY + 4f < block.blockBottom - 4f) {
                cursorY += 4f
                canvas.save()
                canvas.translate(block.rect.left + block.innerPadX, cursorY)
                teacherLayout.draw(canvas)
                canvas.restore()
            }
            canvas.restore()
        }

        // Re-stroke rounded border cleanly over grid
        canvas.drawRoundRect(gridRect, 24f, 24f, gridBorderPaint)

        // 3. Footer card (exams / active online courses)
        var cursorBottom = gridBottom + 24f
        if (footerLayouts.isNotEmpty()) {
            val footerRect = RectF(gridLeft, cursorBottom, gridRight, cursorBottom + footerContentHeight)
            canvas.drawRoundRect(footerRect, 18f, 18f, cardPaint)
            canvas.drawRoundRect(footerRect, 18f, 18f, gridBorderPaint)
            var fy = cursorBottom + 20f
            footerLayouts.forEach { layout ->
                canvas.save()
                canvas.translate(gridLeft + 18f, fy)
                layout.draw(canvas)
                canvas.restore()
                fy += layout.height + 10f
            }
            cursorBottom = footerRect.bottom + 18f
        }

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subInkColor
            textSize = 21f
        }
        canvas.drawText("由「课间」本地生成 · 离线可用", gridLeft + 4f, cursorBottom + 28f, brandPaint)
        return bitmap
    }

    private data class PreparedCourseBlock(
        val rect: RectF,
        val radius: Float,
        val colorArgb: Int,
        val isActivity: Boolean,
        val innerPadX: Float,
        val cursorStartY: Float,
        val blockBottom: Float,
        val titleLayout: StaticLayout,
        val locLayout: StaticLayout?,
        val teacherLayout: StaticLayout?
    )

    private data class PreparedCourseBlocksResult(
        val blocks: List<PreparedCourseBlock>,
        val supplementalDetails: List<String>
    )

    private fun StaticLayout.hasEllipsis(): Boolean =
        (0 until lineCount).any { line -> getEllipsisCount(line) > 0 }

    private fun prepareCourseBlocks(
        data: WeekShareGridData,
        dayWidth: Float,
        gridLeft: Float,
        railWidth: Float,
        gridBodyTop: Float,
        gridBottom: Float,
        periodHeight: Float,
        primaryColor: Int,
        inkColor: Int,
        subInkColor: Int,
        lightColors: List<Int>
    ): PreparedCourseBlocksResult {
        val blocks = mutableListOf<PreparedCourseBlock>()
        val supplemental = linkedSetOf<String>()

        data.days.forEachIndexed { idx, day ->
            val colLeft = gridLeft + railWidth + idx * dayWidth
            val plan = data.plansByDay.getValue(day)
            if (plan.dayOverride?.type == DayOverrideType.SKIP) return@forEachIndexed

            val placedItems = data.placedByDay.getValue(day)
            for (placed in placedItems) {
                val occ = placed.occurrence
                val course = occ.course
                val session = occ.session
                val span = (session.endPeriod - session.startPeriod + 1).coerceAtLeast(1)
                val colW = dayWidth / placed.columnCount
                val hPad = if (placed.columnCount > 1) 2.5f else 4.5f
                val blockLeft = colLeft + colW * placed.columnIndex + hPad
                val blockRight = colLeft + colW * (placed.columnIndex + 1) - hPad
                val blockTop = gridBodyTop + (session.startPeriod - 1) * periodHeight + 4f
                val blockBottom = (gridBodyTop + session.endPeriod * periodHeight - 4f).coerceAtMost(gridBottom - 3f)
                if (blockRight <= blockLeft + 8f || blockBottom <= blockTop + 8f) continue

                val rect = RectF(blockLeft, blockTop, blockRight, blockBottom)
                val colorArgb = lightColors[((course.colorIndex % lightColors.size) + lightColors.size) % lightColors.size]
                val radius = if (placed.columnCount > 1) 12f else 16f

                val isMultiCol = placed.columnCount > 1
                val innerPadX = if (isMultiCol) 6f else 10f
                val innerPadY = if (span == 1) 6f else 10f
                val availW = (rect.width() - innerPadX * 2).toInt().coerceAtLeast(16)
                val availH = (rect.height() - innerPadY * 2).coerceAtLeast(16f)

                val titlePrefix = if (course.kind == CourseKind.ACTIVITY && span >= 2 && !isMultiCol) "社团·" else ""
                val titleText = "$titlePrefix${course.name}"
                val locText = occ.effectiveLocation.trim()
                val teacherText = course.teacher.trim()

                val cellTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = inkColor
                    textSize = when {
                        placed.columnCount >= 3 -> 15.5f
                        isMultiCol -> 17.5f
                        span == 1 -> 19.5f
                        else -> 22f
                    }
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val locPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (occ.hasLocationOverride) primaryColor else subInkColor
                    textSize = if (isMultiCol) 14.5f else 18f
                    if (occ.hasLocationOverride) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val teacherPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = subInkColor
                    textSize = 16f
                }

                val roomDisplay = if (locText.isNotBlank()) {
                    if (occ.hasLocationOverride) "临·$locText" else "@$locText"
                } else {
                    ""
                }
                val locLayout = if (roomDisplay.isNotBlank()) {
                    buildStaticLayout(
                        roomDisplay,
                        locPaint,
                        availW,
                        maxLines = if (span >= 2 && !isMultiCol) 2 else 1,
                        alignment = Layout.Alignment.ALIGN_CENTER
                    )
                } else {
                    null
                }
                val reservedForLoc = if (locLayout != null) locLayout.height + 6f else 0f
                val maxTitleH = (availH - reservedForLoc).coerceAtLeast(22f)
                val approxLineH = cellTitlePaint.fontMetrics.let { it.descent - it.ascent + 2f }.coerceAtLeast(16f)
                val maxTitleLines = (maxTitleH / approxLineH).toInt().coerceIn(1, if (span >= 3) 8 else 5)
                val cellTitleLayout = buildStaticLayout(
                    titleText,
                    cellTitlePaint,
                    availW,
                    maxLines = maxTitleLines,
                    alignment = Layout.Alignment.ALIGN_CENTER
                )
                val usedAfterLoc = cellTitleLayout.height + (if (locLayout != null) 5f + locLayout.height else 0f)
                val teacherLayout = if (
                    span >= 2 && !isMultiCol && teacherText.isNotBlank() &&
                    (availH - usedAfterLoc) >= 26f
                ) {
                    buildStaticLayout(teacherText, teacherPaint, availW, maxLines = 1, alignment = Layout.Alignment.ALIGN_CENTER)
                } else {
                    null
                }

                val totalStackH = cellTitleLayout.height +
                    (if (locLayout != null) 5f + locLayout.height else 0f) +
                    (if (teacherLayout != null) 4f + teacherLayout.height else 0f)
                val cursorStartY = blockTop + innerPadY + ((availH - totalStackH).coerceAtLeast(0f) / 2f)

                val locClipped = locLayout != null &&
                    (cursorStartY + cellTitleLayout.height + 5f + locLayout.height > blockBottom - 4f)
                val teacherOmittedOrClipped = teacherText.isNotBlank() && (
                    teacherLayout == null ||
                        teacherLayout.hasEllipsis() ||
                        (cursorStartY + totalStackH > blockBottom - 4f)
                    )
                val needsSupplemental = cellTitleLayout.hasEllipsis() ||
                    locLayout?.hasEllipsis() == true ||
                    locClipped ||
                    teacherOmittedOrClipped
                if (needsSupplemental) {
                    val periodLabel = if (session.startPeriod == session.endPeriod) {
                        "第${session.startPeriod}节"
                    } else {
                        "第${session.startPeriod}-${session.endPeriod}节"
                    }
                    val detailParts = buildList {
                        add(course.name.trim())
                        if (locText.isNotBlank()) add(if (occ.hasLocationOverride) "临·$locText" else "@$locText")
                        if (teacherText.isNotBlank()) add("教师：$teacherText")
                    }
                    supplemental += "完整 · ${weekdayName(day)} $periodLabel：${detailParts.joinToString(" · ")}"
                }

                blocks += PreparedCourseBlock(
                    rect = rect,
                    radius = radius,
                    colorArgb = colorArgb,
                    isActivity = course.kind == CourseKind.ACTIVITY,
                    innerPadX = innerPadX,
                    cursorStartY = cursorStartY,
                    blockBottom = blockBottom,
                    titleLayout = cellTitleLayout,
                    locLayout = locLayout,
                    teacherLayout = teacherLayout
                )
            }
        }
        return PreparedCourseBlocksResult(blocks, supplemental.toList())
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        widthPx: Int,
        maxLines: Int,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
    ): StaticLayout = StaticLayout.Builder
        .obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(1))
        .setAlignment(alignment)
        .setIncludePad(false)
        .setMaxLines(maxLines)
        .setEllipsize(TextUtils.TruncateAt.END)
        .build()

    private const val SHARE_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
    private const val SHARE_CACHE_MAX_FILES = 10
    private val cacheFileCounter = AtomicInteger(0)

    internal fun pruneExpiredShareCache(
        dir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = SHARE_CACHE_MAX_AGE_MS,
        maxFilesToKeep: Int = SHARE_CACHE_MAX_FILES
    ) {
        val pngs = dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".png") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        val keepLimit = maxFilesToKeep.coerceAtLeast(0)
        pngs.forEachIndexed { index, file ->
            val ageMs = nowMs - file.lastModified()
            if (ageMs > maxAgeMs || index >= keepLimit) {
                file.delete()
            }
        }
    }

    fun writePngToUri(context: Context, uri: Uri, bitmap: Bitmap) {
        try {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG 压缩写入失败" }
                out.flush()
            } ?: error("无法打开保存路径")
        } catch (e: Throwable) {
            runCatching {
                if (uri.scheme == "file") {
                    uri.path?.let { File(it).delete() }
                } else {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                }
            }
            throw e
        }
    }

    fun writeShareCachePng(context: Context, snapshot: WeekShareSnapshot, bitmap: Bitmap): File {
        val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
        val nowMs = System.currentTimeMillis()
        pruneExpiredShareCache(dir, nowMs = nowMs, maxFilesToKeep = SHARE_CACHE_MAX_FILES - 1)
        val safeWeek = snapshot.week.coerceAtLeast(1)
        val seq = cacheFileCounter.incrementAndGet()
        val outFile = File(dir, "kejian_week_${safeWeek}_${nowMs}_$seq.png")
        try {
            outFile.outputStream().use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "生成分享图片失败" }
                out.flush()
            }
            return outFile
        } catch (failure: Throwable) {
            runCatching { outFile.delete() }
            throw failure
        }
    }

    fun createShareIntent(context: Context, snapshot: WeekShareSnapshot, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, snapshot.title)
            clipData = ClipData.newUri(context.contentResolver, snapshot.title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(shareIntent, "分享 ${snapshot.title}")
    }
}

private data class RenderedWeekPreview(
    val snapshot: WeekShareSnapshot,
    val includeWeekend: Boolean,
    val hasWeekendActivity: Boolean,
    val bitmap: Bitmap
)

@Composable
internal fun WeekSharePreviewDialog(
    snapshot: WeekShareSnapshot,
    initialIncludeWeekend: Boolean,
    onDismiss: () -> Unit,
    message: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var includeWeekend by rememberSaveable(snapshot.week, snapshot.monday.toString(), initialIncludeWeekend) {
        mutableStateOf(initialIncludeWeekend)
    }
    var previewState by remember { mutableStateOf<RenderedWeekPreview?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var renderAttempt by remember { mutableIntStateOf(0) }
    var operationError by remember { mutableStateOf<String?>(null) }
    var pendingSaveWeekend by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var pendingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    val canStart = !busy && pendingSaveWeekend == null

    LaunchedEffect(snapshot, includeWeekend, renderAttempt) {
        val renderWeekend = includeWeekend
        previewState = null
        previewError = null
        operationError = null
        var unpublished: Bitmap? = null
        try {
            previewState = withContext(Dispatchers.Default) {
                val grid = WeekScheduleImageExporter.computeWeekGridData(snapshot, renderWeekend)
                val bitmap = WeekScheduleImageExporter.renderWeekBitmap(snapshot, grid).also { unpublished = it }
                RenderedWeekPreview(snapshot, renderWeekend, grid.hasWeekendActivity, bitmap)
            }
            // Compose can retain published bitmaps for drawing after the preview changes.
            unpublished = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OutOfMemoryError) {
            previewError = "生成图片时内存不足，请释放内存后重试"
        } catch (_: Exception) {
            previewError = "预览生成失败，请重试"
        } finally {
            unpublished?.recycle()
        }
    }

    fun activePreview() = previewState?.takeIf { it.snapshot == snapshot && it.includeWeekend == includeWeekend }
    val preview = activePreview()
    val currentBmp = preview?.bitmap

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val targetWeekend = pendingSaveWeekend ?: includeWeekend
        val selectedBitmap = pendingBitmap
        pendingSaveWeekend = null
        pendingBitmap = null
        if (uri != null) {
            busy = true
            scope.launch {
                var temporary: Bitmap? = null
                try {
                    // Preserve the exact preview selected before opening the system picker.
                    val cachedMatch = selectedBitmap ?: previewState
                        ?.takeIf { it.snapshot == snapshot && it.includeWeekend == targetWeekend }
                        ?.bitmap
                    val bmpToWrite = cachedMatch ?: withContext(Dispatchers.Default) {
                        WeekScheduleImageExporter.renderWeekBitmap(snapshot, targetWeekend).also { temporary = it }
                    }
                    withContext(Dispatchers.IO) {
                        WeekScheduleImageExporter.writePngToUri(context, uri, bmpToWrite)
                    }
                    message("周课表图片已保存")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: OutOfMemoryError) {
                    operationError = "保存图片时内存不足，请释放内存后重试"
                } catch (_: Exception) {
                    operationError = "保存失败，请检查可用空间或更换保存位置后重试"
                } finally {
                    temporary?.recycle()
                    busy = false
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Column {
                Text("分享周课表图片")
                operationError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = canStart) { includeWeekend = !includeWeekend }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("包含周六、周日", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                            Text(
                                if (includeWeekend) "导出周一至周日 7 天课表" else "仅导出周一至周五 5 天课表",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!includeWeekend && preview?.hasWeekendActivity == true) {
                                Text(
                                    "周末安排已从课表和页脚中排除",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Switch(
                            checked = includeWeekend,
                            enabled = canStart,
                            onCheckedChange = { if (canStart) includeWeekend = it }
                        )
                    }
                }

                if (currentBmp == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val error = previewError
                        if (error == null) {
                            CircularProgressIndicator()
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(error, color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { renderAttempt++ }) { Text("重新生成") }
                            }
                        }
                    }
                } else {
                    Image(
                        bitmap = currentBmp.asImageBitmap(),
                        contentDescription = "周课表成图预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(currentBmp.width.toFloat() / currentBmp.height)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Paper)
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = canStart && currentBmp != null,
                    onClick = {
                        if (busy || pendingSaveWeekend != null) return@OutlinedButton
                        pendingBitmap = activePreview()?.bitmap ?: return@OutlinedButton
                        pendingSaveWeekend = includeWeekend
                        operationError = null
                        if (!ExternalAppHelper.tryLaunch { saveLauncher.launch("${snapshot.suggestedFileBaseName}.png") }) {
                            pendingSaveWeekend = null
                            pendingBitmap = null
                            operationError = "无法打开文件保存界面，请检查文件管理应用是否可用"
                        }
                    }
                ) { Text("保存 PNG") }
                Button(
                    enabled = canStart && currentBmp != null,
                    onClick = {
                        if (busy || pendingSaveWeekend != null) return@Button
                        val bmp = activePreview()?.bitmap ?: return@Button
                        operationError = null
                        busy = true
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) {
                                    WeekScheduleImageExporter.writeShareCachePng(context, snapshot, bmp)
                                }
                                val chooser = WeekScheduleImageExporter.createShareIntent(context, snapshot, file)
                                if (!ExternalAppHelper.tryLaunch { context.startActivity(chooser) }) {
                                    operationError = "无法打开系统分享，请检查接收图片的应用是否可用"
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: OutOfMemoryError) {
                                operationError = "分享图片时内存不足，请释放内存后重试"
                            } catch (_: Exception) {
                                operationError = "分享失败，请检查可用空间或改用保存 PNG"
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("分享图片") }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("关闭") }
        }
    )
}
