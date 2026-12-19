package com.zeder11.kejian.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zeder11.kejian.data.AppearanceSettings
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.logic.DaySchedulePlan
import com.zeder11.kejian.logic.NonCurrentWeekSession
import com.zeder11.kejian.logic.PlacedOccurrence
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassLogic
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

private val PeriodHeight = 76.dp
private val RailWidth = 34.dp

/** The strip is a preview only. The grid and exports keep their original date order. */
internal sealed class WeekAgendaItem(
    val key: String, val date: String, val start: String, val end: String
) {
    class Exam(val exam: ExamEntity) : WeekAgendaItem("exam:${exam.id}", exam.date, exam.startTime, exam.endTime)
    class Activity(val activity: CampusActivityEntity) : WeekAgendaItem(
        "activity:${activity.id}", activity.date.orEmpty().trim(), activity.startTime.orEmpty().trim(), activity.endTime.orEmpty().trim()
    )
}

internal fun weekAgenda(
    exams: List<ExamEntity>, activities: List<CampusActivityEntity>, now: LocalDateTime
): List<WeekAgendaItem> {
    val today = now.toLocalDate().toString()
    val time = now.toLocalTime().toString()
    // Both sources have ISO dates and zero-padded 24-hour times. At the end minute an item is over.
    return (exams.map(WeekAgendaItem::Exam) + activities.map(WeekAgendaItem::Activity))
        .sortedWith(compareBy({ it.date < today || (it.date == today && it.end <= time) }, { it.date }, { it.start }))
}

private data class WeekPageModel(
    val week: Int,
    val monday: LocalDate,
    val plansByDay: Map<Int, DaySchedulePlan>,
    val placedByDay: Map<Int, List<PlacedOccurrence>>,
    val nonCurrentByDay: Map<Int, List<NonCurrentWeekSession>>,
    val examsByDate: Map<String, List<ExamEntity>>,
    val weekExams: List<ExamEntity>,
    val weekActivities: List<CampusActivityEntity>,
    val overridesCount: Int,
    val hasWeekend: Boolean
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WeekScreen(
    state: UiState,
    onWeek: (Int) -> Unit,
    onCourseOccurrence: (CourseEntity, SessionEntity?, LocalDate?) -> Unit,
    onEmptySlot: (slot: SessionInput, makeupHint: String?) -> Unit,
    onManageOverrides: (LocalDate?) -> Unit,
    onEditExam: (ExamEntity?) -> Unit,
    onOpenPortal: (String) -> Unit,
    onImportScheduleGuided: () -> Unit = { onOpenPortal(SitPortalUrls.JWXT_HOME) },
    onSyncJwxtAllGuided: () -> Unit = onImportScheduleGuided,
    onEditCourse: (CourseEntity?) -> Unit,
    onAddOnlineCourse: () -> Unit,
    onUpdateAppearance: ((AppearanceSettings) -> AppearanceSettings) -> Unit = {},
    onMessage: (String) -> Unit = {},
    onEditActivity: (CampusActivityEntity) -> Unit = {},
    onCurrentWeek: () -> Unit = { onWeek(state.currentWeek.coerceIn(1, state.settings.totalWeeks.coerceAtLeast(1))) },
    onWeekSettled: (Int, Long) -> Unit = { week, _ -> onWeek(week) }
) {
    var showWeekend by rememberSaveable { mutableStateOf(true) }
    var weekPickerVisible by remember { mutableStateOf(false) }
    var sharePreviewVisible by rememberSaveable { mutableStateOf(false) }
    var viewOptionsVisible by remember { mutableStateOf(false) }
    // Keep one pixel offset across pages and tab switches without recomposing on every scroll.
    val sharedScrollOffset = rememberSaveable { IntArray(1) }
    var lastJump by rememberSaveable { mutableLongStateOf(state.weekJumpToken) }
    val appearance = state.appearanceSettings
    val days = if (showWeekend) 1..7 else 1..5
    val totalWeeks = state.settings.totalWeeks.coerceAtLeast(1)
    val firstMonday = runCatching { LocalDate.parse(state.settings.firstWeekMonday) }.getOrElse {
        LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
    val now = rememberScheduleTime()
    val today = now.toLocalDate()
    val liveCurrentWeek = remember(today, firstMonday) { ScheduleLogic.teachingWeek(today, firstMonday) }
    val actualCurrentWeek = liveCurrentWeek.coerceIn(1, totalWeeks)
    val selectedWeek = if (state.followCurrentWeek) actualCurrentWeek else state.selectedWeek.coerceIn(1, totalWeeks)
    val inSemester = liveCurrentWeek in 1..totalWeeks
    val compactToolbar = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 390
    val cardAlpha = LocalCardAlpha.current
    val allOnlineCourses = remember(state.courses) {
        state.courses.filter { it.kind == CourseKind.ONLINE }
            .sortedWith(compareBy({ it.startWeek }, { it.name }))
    }

    // Reserve space by semester, not by page. Changing the pager's constraints mid-swipe
    // also moves the time rail when the vertical scroll offset stays unchanged.
    val termDates = remember(firstMonday, totalWeeks) {
        firstMonday.toString()..firstMonday.plusWeeks(totalWeeks.toLong()).minusDays(1).toString()
    }
    val hasAgenda = remember(termDates, state.exams, state.campusActivities) {
        state.exams.any { it.date in termDates } || state.campusActivities.any {
            it.date.orEmpty().trim() in termDates && SecondClassLogic.isSchedulable(it)
        }
    }
    val reserveTags = hasAgenda || remember(termDates, state.dayOverrides) {
        state.dayOverrides.any { it.date in termDates }
    }

    val weekModelCache = remember(
        state.courses,
        state.sessions,
        state.settings,
        state.dayOverrides,
        state.sessionExceptions,
        state.exams,
        state.campusActivities,
        appearance.showNonCurrentWeekCourses,
        firstMonday
    ) {
        mutableMapOf<Int, WeekPageModel>()
    }

    fun modelForWeek(week: Int): WeekPageModel = weekModelCache.getOrPut(week) {
        val monday = firstMonday.plusWeeks((week - 1).toLong())
        val plansByDay = (1..7).associateWith { day ->
            ScheduleLogic.planForDate(
                date = monday.plusDays((day - 1).toLong()),
                courses = state.courses,
                sessions = state.sessions,
                settings = state.settings,
                dayOverrides = state.dayOverrides,
                sessionExceptions = state.sessionExceptions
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
        val nonCurrentByDay = if (appearance.showNonCurrentWeekCourses) {
            (1..7).associateWith { day ->
                val plan = plansByDay.getValue(day)
                ScheduleLogic.nonCurrentWeekSessionsForDay(
                    date = plan.date,
                    courses = state.courses,
                    sessions = state.sessions,
                    settings = state.settings,
                    dayOverrides = state.dayOverrides,
                    activeOccurrences = plan.occurrences
                )
            }
        } else {
            emptyMap()
        }
        val dateStrings = plansByDay.values.map { it.date.toString() }.toSet()
        val weekExams = state.exams
            .filter { it.date in dateStrings }
            .sortedWith(compareBy({ it.date }, { it.startTime }))
        val examsByDate = weekExams.groupBy { it.date }
        val weekActivities = state.campusActivities
            .filter { SecondClassLogic.isSchedulable(it) && it.date?.trim() in dateStrings }
            .sortedWith(compareBy({ it.date.orEmpty() }, { it.startTime.orEmpty() }))
        val activitiesByDate = weekActivities.groupBy { it.date.orEmpty() }
        val overridesCount = plansByDay.values.count { it.dayOverride != null }
        val hasWeekend = plansByDay.filterKeys { it >= 6 }.values.any {
            it.occurrences.isNotEmpty() || it.dayOverride != null ||
                examsByDate.containsKey(it.date.toString()) ||
                activitiesByDate.containsKey(it.date.toString())
        }
        WeekPageModel(
            week = week,
            monday = monday,
            plansByDay = plansByDay,
            placedByDay = placedByDay,
            nonCurrentByDay = nonCurrentByDay,
            examsByDate = examsByDate,
            weekExams = weekExams,
            weekActivities = weekActivities,
            overridesCount = overridesCount,
            hasWeekend = hasWeekend
        )
    }

    val pagerState = rememberPagerState(
        initialPage = (selectedWeek - 1).coerceIn(0, totalWeeks - 1),
        pageCount = { totalWeeks }
    )
    val displayedWeek by remember(pagerState, totalWeeks) {
        derivedStateOf { (pagerState.currentPage + 1).coerceIn(1, totalWeeks) }
    }
    val displayedModel = modelForWeek(displayedWeek)
    val currentOnWeekSettled by rememberUpdatedState(onWeekSettled)

    // selectedWeek also echoes completed swipes. A late echo must never cancel the next fling.
    val jumpToken = state.weekJumpToken
    LaunchedEffect(pagerState, totalWeeks, firstMonday, actualCurrentWeek, jumpToken) {
        val target = selectedWeek - 1
        if (pagerState.currentPage != target || pagerState.isScrollInProgress) {
            launch {
                if (abs(pagerState.currentPage - target) == 1) pagerState.animateScrollToPage(target)
                else pagerState.scrollToPage(target)
            }.join()
        }
        var reported = target
        snapshotFlow { pagerState.settledPage }
            .collect { settled ->
                if (settled != reported && settled in 0 until totalWeeks) {
                    reported = settled
                    currentOnWeekSettled(settled + 1, jumpToken)
                }
            }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f).padding(vertical = 4.dp)
                ) {
                    Row(Modifier.fillMaxWidth().clickable { weekPickerVisible = true }, verticalAlignment = Alignment.CenterVertically) {
                        Text("第 $displayedWeek 周", maxLines = 1, style = if (compactToolbar) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
                        Icon(
                            Icons.Filled.KeyboardArrowDown, contentDescription = "快速切换周次",
                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)
                        )
                    }
                    val monday = displayedModel.monday
                    val away = displayedWeek != actualCurrentWeek
                    val label = when {
                        away && inSemester -> "回本周"
                        away && liveCurrentWeek < 1 -> "回第一周"
                        away -> "回最后一周"
                        liveCurrentWeek < 1 -> "未开学"
                        liveCurrentWeek > totalWeeks -> "已结课"
                        else -> "本周"
                    }
                    // Keep the pager height stable when crossing the current week.
                    Text(
                        text = if (compactToolbar && away) label else "${monday.monthValue}/${monday.dayOfMonth} 起 · $label",
                        modifier = Modifier.fillMaxWidth().clickable {
                            if (away) onCurrentWeek() else weekPickerVisible = true
                        }.padding(vertical = 3.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (away) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onSyncJwxtAllGuided,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) { Text("教务") }
                TextButton(
                    onClick = { onManageOverrides(null) },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Text(if (!compactToolbar && displayedModel.overridesCount > 0) "调休 (${displayedModel.overridesCount})" else "调休")
                }
                IconButton(
                    onClick = { viewOptionsVisible = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Filled.Tune,
                        contentDescription = "课表显示设置",
                        modifier = Modifier.size(19.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { sharePreviewVisible = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = "分享周课表图片",
                        modifier = Modifier.size(19.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            val hiddenWeekend = !showWeekend && displayedModel.hasWeekend
            if (!state.loading && state.courses.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f * cardAlpha),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column {
                            Text("当前课表为空", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "可去正方教务自动同步，或点击下方手动添加课程",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onImportScheduleGuided,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) { Text("从正方教务导入", maxLines = 1) }
                            OutlinedButton(
                                onClick = { onEditCourse(null) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) { Text("手动添加", maxLines = 1) }
                        }
                    }
                }
            }
            val agenda = remember(displayedModel, now) {
                weekAgenda(displayedModel.weekExams, displayedModel.weekActivities, now)
            }
            if (hasAgenda || allOnlineCourses.isNotEmpty() || !showWeekend) key(displayedModel.monday, agenda.firstOrNull()?.key) {
                val stripHeight = 32.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                LazyRow(
                    Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp)
                        .height(stripHeight).testTag("week_info_strip"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!showWeekend) item(key = "weekend") {
                        Text(
                            if (hiddenWeekend) "周末有安排，显示周末" else "显示周末",
                            modifier = Modifier.clickable { showWeekend = true }.padding(6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                    if (hasAgenda && agenda.isEmpty() && allOnlineCourses.isEmpty()) item(key = "empty") {
                        Text("本周暂无考试或活动", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    items(agenda, key = { it.key }) { entry ->
                        val date = LocalDate.parse(entry.date)
                        val prefix = "${date.monthValue}/${date.dayOfMonth} ${entry.start}"
                        when (entry) {
                            is WeekAgendaItem.Exam -> {
                                val exam = entry.exam
                                Surface(
                                    color = courseColor(exam.colorIndex).copy(alpha = cardAlpha),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.clickable { onEditExam(exam) }
                                ) {
                                    Text(
                                        "考试 · $prefix ${exam.title}",
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            is WeekAgendaItem.Activity -> {
                                val act = entry.activity
                                val conflict = remember(
                                    act, state.courses, state.sessions, state.settings, state.dayOverrides,
                                    state.sessionExceptions, state.exams, state.campusActivities
                                ) {
                                    ScheduleLogic.activityConflictsOnDate(
                                        activity = act,
                                        courses = state.courses,
                                        sessions = state.sessions,
                                        settings = state.settings,
                                        dayOverrides = state.dayOverrides,
                                        sessionExceptions = state.sessionExceptions,
                                        exams = state.exams,
                                        otherActivities = state.campusActivities
                                    ).isNotEmpty()
                                }
                                val colors = MaterialTheme.colorScheme
                                Surface(
                                    color = (if (conflict) colors.errorContainer else colors.secondaryContainer)
                                        .copy(alpha = cardAlpha),
                                    contentColor = if (conflict) colors.onErrorContainer else colors.onSecondaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.clickable { onEditActivity(act) }
                                ) {
                                    Text(
                                        "${if (conflict) "⚠ " else ""}活动 · $prefix ${act.title}",
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                    items(allOnlineCourses, key = { "online:${it.id}" }) { course ->
                        val activeInSelected = displayedWeek in course.startWeek..course.endWeek
                        val checked = displayedWeek == liveCurrentWeek && course.lastCheckedWeek == liveCurrentWeek
                        val plat = course.platform.ifBlank { "线上课" }
                        val checkMark = if (checked) " ✓" else ""
                        val weekSpan = "${course.startWeek}-${course.endWeek}周"
                        Surface(
                            color = if (activeInSelected) {
                                courseColor(course.colorIndex).copy(alpha = 0.9f * cardAlpha)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f * cardAlpha)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.clickable { onEditCourse(course) }
                        ) {
                            Text(
                                "$plat · ${course.name} ($weekSpan)$checkMark",
                                maxLines = 1,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (activeInSelected) FontWeight.Medium else FontWeight.Normal,
                                color = if (activeInSelected) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        // Text on the rail, weekday headings and dividers has no card of its own.
        val gridScrim = if (cardAlpha < 1f) {
            Modifier.background(MaterialTheme.colorScheme.background.copy(alpha = 0.42f))
        } else Modifier
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).then(gridScrim)) {
            val dayCount = if (showWeekend) 7 else 5
            val dayWidth = ((maxWidth - RailWidth - 6.dp) / dayCount).coerceAtLeast(36.dp)
            val density = LocalDensity.current
            val dayWidthPx = with(density) { dayWidth.toPx() }
            val periodHeightPx = with(density) { PeriodHeight.toPx() }
            val strokePx = with(density) { 1.dp.toPx() }
            val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            val periodCount = state.settings.periods.size.coerceAtLeast(1)

            HorizontalPager(
                state = pagerState,
                beyondBoundsPageCount = 1,
                key = { it + 1 },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("active_week_pager")
            ) { page ->
                val pageWeek = page + 1
                val isSelectedPage = pageWeek == displayedWeek
                val pageModel = modelForWeek(pageWeek)
                val pageVertical = remember { ScrollState(sharedScrollOffset[0]) }

                LaunchedEffect(isSelectedPage, state.weekJumpToken) {
                    if (!isSelectedPage) {
                        // Align preloaded neighbours when a swipe starts, before the page
                        // crosses the midpoint. Avoid scrolling hidden grids on every vertical drag.
                        snapshotFlow { pagerState.isScrollInProgress }.collect { moving ->
                            val offset = sharedScrollOffset[0]
                            if (moving && !pageVertical.isScrollInProgress && pageVertical.value != offset) {
                                pageVertical.scrollTo(offset)
                            }
                        }
                        return@LaunchedEffect
                    }
                    if (lastJump != state.weekJumpToken) {
                        lastJump = state.weekJumpToken
                        if (state.followCurrentWeek) sharedScrollOffset[0] = 0
                    }
                    val saved = sharedScrollOffset[0]
                    if (pageVertical.value != saved && !pageVertical.isScrollInProgress) {
                        pageVertical.scrollTo(saved)
                    }
                    snapshotFlow { pageVertical.value }.collect { offset ->
                        if (page == pagerState.currentPage && !pagerState.isScrollInProgress) {
                            sharedScrollOffset[0] = offset
                        }
                    }
                }

                Column(
                    Modifier
                        .fillMaxSize()
                        .then(if (isSelectedPage) Modifier else Modifier.clearAndSetSemantics {})
                ) {
                    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 4.dp)) {
                        Spacer(Modifier.width(RailWidth))
                        Row(Modifier.weight(1f)) {
                            days.forEach { day ->
                                val plan = pageModel.plansByDay.getValue(day)
                                val date = plan.date
                                val isToday = date == today
                                val ov = plan.dayOverride
                                val dayHasExam = pageModel.examsByDate.containsKey(date.toString())
                                Column(
                                    Modifier
                                        .width(dayWidth)
                                        .padding(horizontal = 2.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .then(
                                            if (isToday) {
                                                Modifier.background(
                                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = (0.82f * cardAlpha).coerceAtMost(0.95f))
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable(onClickLabel = "设置${weekdayName(day)}调休") { onManageOverrides(date) }
                                        .padding(vertical = 3.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        if (isToday && compactToolbar) "今天" else if (isToday) "${weekdayName(day)}·今" else weekdayName(day),
                                        style = if (dayWidth < 52.dp) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        "${date.monthValue}/${date.dayOfMonth}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = if (dayWidth < 52.dp) 10.sp else 11.sp,
                                        maxLines = 1,
                                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (reserveTags) {
                                        Box(Modifier.height(18.dp * density.fontScale.coerceAtLeast(1f)), contentAlignment = Alignment.Center) {
                                            val tag = when {
                                                ov?.type == DayOverrideType.SKIP -> "休"
                                                ov?.type == DayOverrideType.MAKEUP -> "补${weekdayShort(ov.targetWeekday)}"
                                                dayHasExam -> "考"
                                                pageModel.weekActivities.any { it.date == date.toString() } -> "活动"
                                                else -> null
                                            }
                                            if (tag != null) {
                                                Surface(
                                                    color = when {
                                                        ov?.type == DayOverrideType.SKIP -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = cardAlpha)
                                                        ov?.type == DayOverrideType.MAKEUP -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = cardAlpha)
                                                        else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = cardAlpha)
                                                    },
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        tag,
                                                        fontSize = 9.sp,
                                                        lineHeight = 12.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                }
                            }
                        }
                    }

                    // Allow the last weekend cells to scroll clear of the floating add button.
                    Box(
                        Modifier.fillMaxWidth().weight(1f)
                            .then(if (isSelectedPage) Modifier.testTag("active_week_scroll") else Modifier)
                            .verticalScroll(pageVertical)
                            .padding(bottom = 80.dp)
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 2.dp, end = 4.dp)
                                .height(PeriodHeight * periodCount)
                        ) {
                            Column(Modifier.width(RailWidth).fillMaxHeight()) {
                                state.settings.periods.forEach { period ->
                                    Box(Modifier.height(PeriodHeight).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "${period.period}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                period.start,
                                                fontSize = 8.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .then(if (isSelectedPage) Modifier.testTag("active_week_grid") else Modifier)
                                    .drawBehind {
                                        for (i in 1..periodCount) {
                                            val y = periodHeightPx * i
                                            drawLine(
                                                color = dividerColor,
                                                start = Offset(0f, y),
                                                end = Offset(size.width, y),
                                                strokeWidth = strokePx
                                            )
                                        }
                                    }
                                    .pointerInput(pageWeek, dayCount, periodCount, dayWidthPx, periodHeightPx, pageModel) {
                                        detectTapGestures { offset ->
                                            val dayIdx = (offset.x / dayWidthPx).toInt().coerceIn(0, dayCount - 1)
                                            val day = dayIdx + 1
                                            val plan = pageModel.plansByDay.getValue(day)
                                            val clickedPeriod = (offset.y / periodHeightPx).toInt().coerceIn(0, periodCount - 1) + 1
                                            val slot = plan.emptySlot(clickedPeriod, state.sessions, periodCount, totalWeeks)
                                                ?: return@detectTapGestures
                                            onEmptySlot(slot, plan.makeupHint())
                                        }
                                    }
                            ) {
                                days.forEach { day ->
                                    val plan = pageModel.plansByDay.getValue(day)
                                    val date = plan.date
                                    val isToday = date == today
                                    val isSkipped = plan.dayOverride?.type == DayOverrideType.SKIP
                                    Box(
                                        Modifier.width(dayWidth).fillMaxHeight().background(
                                            when {
                                                isSkipped -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f * cardAlpha)
                                                isToday -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = (0.28f * cardAlpha).coerceAtMost(0.45f))
                                                else -> ColorTransparent
                                            }
                                        )
                                    ) {
                                        if (isSkipped) {
                                            Column(
                                                Modifier
                                                    .padding(horizontal = 2.dp, vertical = 10.dp)
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = cardAlpha))
                                                    .clickable { onManageOverrides(date) }
                                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Text(
                                                    "放假停课",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                val noteText = plan.dayOverride?.note.orEmpty()
                                                if (noteText.isNotBlank()) {
                                                    Spacer(Modifier.height(3.dp))
                                                    Text(
                                                        noteText,
                                                        fontSize = 8.sp,
                                                        lineHeight = 10.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        } else {
                                            if (appearance.showNonCurrentWeekCourses) {
                                                val nonCurrent = pageModel.nonCurrentByDay[day].orEmpty()
                                                for (item in nonCurrent) {
                                                    val s = item.session
                                                    val periodSpan = (s.endPeriod - s.startPeriod + 1).coerceAtLeast(1)
                                                    val top = PeriodHeight * (s.startPeriod - 1)
                                                    val height = PeriodHeight * periodSpan
                                                    Column(
                                                        Modifier
                                                            .width(dayWidth)
                                                            .offset(y = top + 2.dp)
                                                            .padding(horizontal = 1.5.dp)
                                                            .height(height - 4.dp)
                                                            .clip(RoundedCornerShape(9.dp))
                                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f * cardAlpha))
                                                            .border(
                                                                width = 1.dp,
                                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                                                shape = RoundedCornerShape(9.dp)
                                                            )
                                                            .clickable { onCourseOccurrence(item.course, null, null) }
                                                            .padding(horizontal = 4.dp, vertical = 4.dp),
                                                        verticalArrangement = Arrangement.Center,
                                                        horizontalAlignment = Alignment.CenterHorizontally
                                                    ) {
                                                        Text(
                                                            text = "非本周·${item.course.name}",
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                                            fontSize = 9.5.sp,
                                                            lineHeight = 11.5.sp,
                                                            maxLines = if (periodSpan >= 2) 3 else 2,
                                                            textAlign = TextAlign.Center,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }

                                            val placedItems = pageModel.placedByDay.getValue(day)
                                            for (placed in placedItems) {
                                                val occ = placed.occurrence
                                                val course = occ.course
                                                val session = occ.session
                                                val periodSpan = (session.endPeriod - session.startPeriod + 1).coerceAtLeast(1)
                                                val top = PeriodHeight * (session.startPeriod - 1)
                                                val height = PeriodHeight * periodSpan
                                                val colWidth = dayWidth / placed.columnCount
                                                val isMultiCol = placed.columnCount > 1
                                                val isCompact = isMultiCol || dayWidth < 52.dp
                                                val locText = occ.effectiveLocation.trim()
                                                val teacherText = course.teacher.trim()
                                                val isActivity = course.kind == CourseKind.ACTIVITY
                                                val cornerRadius = if (isMultiCol) 7.dp else 9.dp
                                                Column(
                                                    Modifier
                                                        .width(colWidth)
                                                        .offset(x = colWidth * placed.columnIndex, y = top + 2.dp)
                                                        .padding(horizontal = if (isMultiCol) 1.dp else 1.5.dp)
                                                        .height(height - 4.dp)
                                                        .clip(RoundedCornerShape(cornerRadius))
                                                        .background(courseColor(course.colorIndex).copy(alpha = cardAlpha))
                                                        .then(
                                                            if (isActivity) {
                                                                Modifier.border(
                                                                    width = 1.dp,
                                                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                                                    shape = RoundedCornerShape(cornerRadius)
                                                                )
                                                            } else {
                                                                Modifier
                                                            }
                                                        )
                                                        .clickable { onCourseOccurrence(course, session, date) }
                                                        .padding(
                                                            horizontal = when {
                                                                colWidth < 22.dp -> 0.dp
                                                                isMultiCol || dayWidth < 48.dp -> 2.dp
                                                                else -> 4.dp
                                                            },
                                                            vertical = if (periodSpan == 1) 3.dp else 7.dp
                                                        ),
                                                    verticalArrangement = Arrangement.Center,
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    val titlePrefix = if (isActivity && periodSpan >= 2 && !isMultiCol) "社团·" else ""
                                                    Text(
                                                        text = "$titlePrefix${course.name}",
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        fontSize = when {
                                                            isMultiCol -> 9.sp
                                                            isCompact -> 10.sp
                                                            else -> if (periodSpan >= 3) 12.sp else 11.sp
                                                        },
                                                        lineHeight = when {
                                                            isMultiCol -> 10.5.sp
                                                            isCompact -> 12.sp
                                                            else -> if (periodSpan >= 3) 15.sp else 13.5.sp
                                                        },
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = when {
                                                            periodSpan == 1 -> 2
                                                            isMultiCol -> if (colWidth < 30.dp || periodSpan >= 3) 5 else 3
                                                            periodSpan == 2 -> 4
                                                            else -> 6
                                                        },
                                                        textAlign = TextAlign.Center,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (locText.isNotBlank() && (!isMultiCol || colWidth >= 30.dp)) {
                                                        Spacer(Modifier.height(if (periodSpan == 1) 1.dp else 4.dp))
                                                        val roomPrefix = if (occ.hasLocationOverride) "临·" else "@"
                                                        Text(
                                                            text = "$roomPrefix$locText",
                                                            fontSize = if (isMultiCol) 8.sp else 8.5.sp,
                                                            lineHeight = if (isMultiCol) 9.5.sp else 10.5.sp,
                                                            color = if (occ.hasLocationOverride) {
                                                                MaterialTheme.colorScheme.primary
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            },
                                                            maxLines = when {
                                                                periodSpan == 1 -> 1
                                                                periodSpan >= 3 && !isMultiCol -> 3
                                                                else -> 2
                                                            },
                                                            textAlign = TextAlign.Center,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    if (
                                                        appearance.showWeekTeacher &&
                                                        teacherText.isNotBlank() &&
                                                        !isMultiCol &&
                                                        (periodSpan >= 2 || locText.isBlank())
                                                    ) {
                                                        Text(
                                                            text = teacherText,
                                                            fontSize = 8.sp,
                                                            lineHeight = 9.5.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            textAlign = TextAlign.Center,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                            if (isToday) {
                                                val currentFraction = remember(now, state.settings.periods) {
                                                    ScheduleLogic.currentPeriodTimelineFraction(now.toLocalTime(), state.settings.periods)
                                                }
                                                if (currentFraction != null) {
                                                    val lineY = PeriodHeight * currentFraction
                                                    Box(
                                                        Modifier
                                                            .offset(y = lineY - 1.dp)
                                                            .fillMaxWidth()
                                                            .height(2.dp)
                                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.8f))
                                                    )
                                                    Box(
                                                        Modifier
                                                            .offset(x = 1.dp, y = lineY - 3.dp)
                                                            .size(6.dp)
                                                            .clip(CircleShape)
                                                            .background(MaterialTheme.colorScheme.primary)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (weekPickerVisible) {
        WeekPickerSheet(
            selectedWeek = displayedWeek,
            actualCurrentWeek = liveCurrentWeek,
            totalWeeks = totalWeeks,
            firstWeekMonday = firstMonday,
            onSelectWeek = { week ->
                if (week == liveCurrentWeek) onCurrentWeek() else onWeek(week)
            },
            onDismiss = { weekPickerVisible = false }
        )
    }

    if (sharePreviewVisible) {
        val shareSnapshot = remember(
            displayedWeek, displayedModel, state.settings, state.courses,
            state.sessions, state.dayOverrides, state.sessionExceptions, state.exams,
            state.campusActivities
        ) {
            WeekShareSnapshot(
                title = "第 $displayedWeek 周课表",
                week = displayedWeek,
                totalWeeks = totalWeeks,
                monday = displayedModel.monday,
                settings = state.settings,
                courses = state.courses,
                sessions = state.sessions,
                dayOverrides = state.dayOverrides,
                sessionExceptions = state.sessionExceptions,
                exams = state.exams,
                campusActivities = state.campusActivities
            )
        }
        WeekSharePreviewDialog(
            snapshot = shareSnapshot,
            initialIncludeWeekend = showWeekend,
            onDismiss = { sharePreviewVisible = false },
            message = onMessage
        )
    }
    if (viewOptionsVisible) {
        AlertDialog(
            onDismissRequest = { viewOptionsVisible = false },
            title = { Text("周课表显示设置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { showWeekend = !showWeekend },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("显示周六、周日", style = MaterialTheme.typography.titleSmall)
                            Text("关闭后仅显示周一至周五", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = showWeekend, onCheckedChange = { showWeekend = it })
                    }
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            onUpdateAppearance { it.copy(showWeekTeacher = !it.showWeekTeacher) }
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("课块显示任课教师", style = MaterialTheme.typography.titleSmall)
                            Text("在非重叠且空间充足的课块内显示教师姓名", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = appearance.showWeekTeacher,
                            onCheckedChange = { checked -> onUpdateAppearance { it.copy(showWeekTeacher = checked) } }
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            onUpdateAppearance { it.copy(showNonCurrentWeekCourses = !it.showNonCurrentWeekCourses) }
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("淡色显示非本周课程", style = MaterialTheme.typography.titleSmall)
                            Text("不遮挡本周正常排课，方便核对单双周或已停课时段", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = appearance.showNonCurrentWeekCourses,
                            onCheckedChange = { checked -> onUpdateAppearance { it.copy(showNonCurrentWeekCourses = checked) } }
                        )
                    }
                    HorizontalDivider()
                    TextButton(
                        onClick = {
                            viewOptionsVisible = false
                            onAddOnlineCourse()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("+ 添加线上通识课")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewOptionsVisible = false }) { Text("完成") }
            }
        )
    }
}

private val ColorTransparent = androidx.compose.ui.graphics.Color.Transparent
