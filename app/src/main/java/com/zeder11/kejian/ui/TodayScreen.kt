package com.zeder11.kejian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import com.zeder11.kejian.logic.CampusLogic
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.logic.ClassOccurrence
import com.zeder11.kejian.logic.CourseTodoDisplay
import com.zeder11.kejian.logic.DaySchedulePlan
import com.zeder11.kejian.logic.OnlineCourseStatus
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassLogic
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

@Composable
fun TodayScreen(
    state: UiState,
    onCourseOccurrence: (CourseEntity, SessionEntity, LocalDate) -> Unit,
    onShowWeek: () -> Unit,
    onEditExam: (ExamEntity?) -> Unit,
    onManageOverrides: (LocalDate?) -> Unit,
    onEditCourse: (CourseEntity?) -> Unit,
    onAddOnlineCourse: () -> Unit,
    onToggleCourseTodo: (CourseTodoEntity) -> Unit = {},
    onOpenCourseById: (String) -> Unit = {},
    onOpenPayCode: () -> Unit = {},
    onOpenPortal: (String) -> Unit = {},
    onImportScheduleGuided: () -> Unit = { onOpenPortal(SitPortalUrls.JWXT_HOME) },
    onEditActivity: (CampusActivityEntity) -> Unit = {},
    onShowExams: () -> Unit = {},
    tabReselect: Int = 0
) {
    val now = rememberScheduleTime()
    val today = now.toLocalDate()
    val tomorrow = today.plusDays(1)
    val todayPlan = remember(
        state.courses, state.sessions, state.settings, state.dayOverrides, state.sessionExceptions, today
    ) {
        ScheduleLogic.planForDate(today, state.courses, state.sessions, state.settings, state.dayOverrides, state.sessionExceptions)
    }
    val tomorrowPlan = remember(
        state.courses, state.sessions, state.settings, state.dayOverrides, state.sessionExceptions, tomorrow
    ) {
        ScheduleLogic.planForDate(tomorrow, state.courses, state.sessions, state.settings, state.dayOverrides, state.sessionExceptions)
    }
    val occurrences = todayPlan.occurrences
    val tomorrowOccurrences = tomorrowPlan.occurrences
    val focus = ScheduleLogic.focusOccurrence(occurrences, now)
    val upcomingExams = remember(state.exams, now) {
        ScheduleLogic.partitionExams(state.exams, now).first
    }
    val pending = remember(state.exams, state.pendingExamTitles, now) {
        CampusLogic.pendingExamDisplay(state.exams, state.pendingExamTitles, now)
    }
    val tomorrowExtras = remember(state.exams, state.campusActivities, tomorrow) {
        scheduleExtrasLabel(tomorrow, state.exams, ScheduleLogic.scheduledActivitiesForDate(tomorrow, state.campusActivities))
    }
    val todayActivities = remember(state.campusActivities, today) {
        ScheduleLogic.scheduledActivitiesForDate(today, state.campusActivities)
    }
    val todayExtras = remember(upcomingExams, todayActivities, now) {
        scheduleExtrasLabel(today, upcomingExams, todayActivities, now)
    }
    val firstMonday = remember(state.settings.firstWeekMonday) {
        runCatching { LocalDate.parse(state.settings.firstWeekMonday) }.getOrNull()
    }
    val liveCurrentWeek = remember(today, firstMonday, state.currentWeek) {
        firstMonday?.let { ScheduleLogic.teachingWeek(today, it) } ?: state.currentWeek
    }
    val onlineStatuses = remember(state.courses, liveCurrentWeek, today) {
        ScheduleLogic.focusOnlineCoursesForToday(state.courses, liveCurrentWeek, today)
    }
    val activeTodos = remember(state.courseTodos, state.courses, today) {
        ScheduleLogic.activeCourseTodosForToday(state.courseTodos, state.courses, today)
    }

    val semesterProgress = remember(liveCurrentWeek, state.settings.totalWeeks) {
        ScheduleLogic.semesterProgress(liveCurrentWeek, state.settings.totalWeeks)
    }
    val weekLabel = semesterProgress.statusLabel
    val skipped = todayPlan.dayOverride?.type == DayOverrideType.SKIP
    val compactHeader = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 340
    val headlineText = when (todayPlan.dayOverride?.type) {
        DayOverrideType.SKIP -> "${today.monthValue}月${today.dayOfMonth}日，放假停课"
        DayOverrideType.MAKEUP -> "${today.monthValue}月${today.dayOfMonth}日，调休补${weekdayName(todayPlan.dayOverride.targetWeekday)} · ${
            if (occurrences.isEmpty()) "无课" else "${occurrences.size} 节"
        }"
        null -> "${today.monthValue}月${today.dayOfMonth}日 · ${if (occurrences.isEmpty()) "无课" else "${occurrences.size} 节课"}"
    }

    LazyColumn(
        state = rememberTabListState(tabReselect),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "today-header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Eyebrow(if (compactHeader) weekdayName(today.dayOfWeek.value) else "TODAY · ${weekdayName(today.dayOfWeek.value)}", weekLabel)
                    Spacer(Modifier.height(5.dp))
                    Text(headlineText, style = if (compactHeader) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall)
                }
                FilledTonalButton(
                    onClick = onOpenPayCode,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("付款码")
                }
            }
        }
        todayPlan.dayOverride?.takeIf { it.type == DayOverrideType.MAKEUP }?.let { ov ->
            item(key = "today-override") {
                TodayMakeupBanner(ov, today, onManageOverrides)
            }
        }
        val showEmpty = !state.loading && state.courses.isEmpty()
        if (!showEmpty || skipped) {
            item(key = "today-focus") {
                FocusCard(focus, todayPlan, now, todayExtras, onCourseOccurrence, onShowWeek, onManageOverrides)
            }
        }
        // An exam or activity on an otherwise empty timetable takes priority over setup help.
        fun emptySchedule() = item(key = "today-empty") {
            FirstLaunchEmptyScheduleCard(
                onImportPortal = onImportScheduleGuided,
                onAddManual = { onEditCourse(null) }
            )
        }
        if (showEmpty && todayExtras.isEmpty()) emptySchedule()
        if (upcomingExams.isNotEmpty() || state.pendingExamTitles.isNotEmpty()) {
            item(key = "today-exams") {
                UpcomingExamsCard(
                    exams = upcomingExams,
                    pending = pending.pendingTitles,
                    review = pending.reviewTitles,
                    now = now,
                    onEditExam = onEditExam,
                    onShowExams = onShowExams
                )
            }
        }
        if (todayActivities.isNotEmpty()) {
            item(key = "today-activities") {
                TodayCampusActivitiesCard(
                    activities = todayActivities,
                    now = now,
                    state = state,
                    onEditActivity = onEditActivity
                )
            }
        }
        if (showEmpty && todayExtras.isNotEmpty()) emptySchedule()
        if (occurrences.isNotEmpty()) {
            item(key = "today-timeline") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("今日时间线", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onShowWeek) { Text("看本周") }
                }
            }
            items(occurrences, key = { "session:${it.session.id}" }) { item ->
                TodayTimelineItem(item, today, now, onCourseOccurrence)
            }
        }
        if (onlineStatuses.isNotEmpty()) {
            item(key = "today-online") {
                OnlineCoursesTodayCard(
                    items = onlineStatuses,
                    currentWeek = liveCurrentWeek.coerceAtLeast(1),
                    firstWeekMonday = firstMonday,
                    onEditCourse = { course -> onEditCourse(course) }
                )
            }
        }
        if (activeTodos.isNotEmpty()) {
            item(key = "today-todos") {
                CourseTodosTodayCard(
                    items = activeTodos,
                    onToggleTodo = onToggleCourseTodo,
                    onOpenCourse = onOpenCourseById
                )
            }
        }
        if (state.courses.isNotEmpty() || tomorrowExtras.isNotEmpty()) {
            item(key = "today-tomorrow") {
                TomorrowPreviewCard(tomorrow, tomorrowPlan, tomorrowOccurrences, tomorrowExtras, onCourseOccurrence)
            }
        }
        item(key = "today-shortcuts") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(
                    onClick = { onManageOverrides(today) },
                    modifier = Modifier.weight(1f)
                ) { Text("调休", maxLines = 1) }
                TextButton(
                    onClick = onAddOnlineCourse,
                    modifier = Modifier.weight(1f)
                ) { Text("加线上课", maxLines = 1) }
                TextButton(
                    onClick = { onEditExam(null) },
                    modifier = Modifier.weight(1f)
                ) { Text("加考试", maxLines = 1) }
            }
        }
    }
}

@Composable
private fun TodayCampusActivitiesCard(
    activities: List<CampusActivityEntity>,
    now: LocalDateTime,
    state: UiState,
    onEditActivity: (CampusActivityEntity) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f * LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "今日校园活动（${activities.size}）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            var showAll by rememberSaveable { mutableStateOf(false) }
            val preview = remember(activities, now) { ScheduleLogic.todayActivityPreview(activities, now) }
            (if (showAll) activities else preview).forEachIndexed { idx, act ->
                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                val conflicts = remember(
                    act,
                    state.courses,
                    state.sessions,
                    state.settings,
                    state.dayOverrides,
                    state.sessionExceptions,
                    state.exams,
                    state.campusActivities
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
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditActivity(act) }
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            act.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${act.startTime.orEmpty()}-${act.endTime.orEmpty()}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    val meta = listOf(act.category.label, act.location).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    conflicts.firstOrNull()?.let { c ->
                        Text(
                            "⚠ 与${c.kind}「${c.label}」(${c.start}-${c.end})冲突",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            if (activities.size > 3) {
                TextButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showAll) "收起" else "展开其余 ${activities.size - preview.size} 项")
                }
            }
        }
    }
}

@Composable
private fun FirstLaunchEmptyScheduleCard(
    onImportPortal: () -> Unit,
    onAddManual: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Eyebrow("GET STARTED", "纯本地离线 · 无需账号")
            Text("还没有录入课程", style = MaterialTheme.typography.titleLarge)
            Text(
                "可以直接登录上应大正方教务自动导入课表，也可以手动添加课程，或在「我的 → 数据与备份」导入 CSV / 恢复旧备份。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(onClick = onImportPortal, modifier = Modifier.weight(1f)) {
                    Text("从正方教务导入")
                }
                OutlinedButton(onClick = onAddManual, modifier = Modifier.weight(1f)) {
                    Text("手动添加")
                }
            }
        }
    }
}

/** Callers supply partitionExams' upcoming list for today, and the full list for tomorrow. */
internal fun scheduleExtrasLabel(
    date: LocalDate, exams: List<ExamEntity>, activitiesOnDate: List<CampusActivityEntity>,
    now: LocalDateTime? = null
): String {
    val dateText = date.toString()
    val examCount = exams.count { it.date == dateText }
    val activityCount = if (now == null) activitiesOnDate.size else activitiesOnDate.count { activity ->
        SecondClassLogic.parseActivityWindow(activity)?.let { it.end.atDate(it.date) > now } == true
    }
    return buildList {
        if (examCount > 0) add("$examCount 场考试")
        if (activityCount > 0) add("$activityCount 项校园活动")
    }.joinToString(" · ")
}

@Composable
private fun TodayMakeupBanner(
    override: DayOverrideEntity,
    today: LocalDate,
    onManage: (LocalDate?) -> Unit
) {
    val text = buildString {
        append("按第 ${override.targetWeek} 周 ${weekdayName(override.targetWeekday)} 课表上课")
        if (override.note.isNotBlank()) append(" · ${override.note}")
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable { onManage(today) }
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
            Text("调整", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun UpcomingExamsCard(
    exams: List<ExamEntity>,
    pending: List<String>,
    review: List<String>,
    now: LocalDateTime,
    onEditExam: (ExamEntity?) -> Unit,
    onShowExams: () -> Unit
) {
    val compact = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 340
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow(examCountLabel(exams.size, pending.size))
                    Spacer(Modifier.height(2.dp))
                    Text("考试倒计时", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = { onEditExam(null) }) { Text("添加") }
            }

            PendingExamNotice(review)
            val visible = exams.take(3)
            visible.forEachIndexed { index, exam ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                val date = runCatching { LocalDate.parse(exam.date) }.getOrNull()
                val start = runCatching { LocalTime.parse(exam.startTime) }.getOrNull()
                val end = runCatching { LocalTime.parse(exam.endTime) }.getOrNull()
                val countdown = if (date != null && start != null && end != null) {
                    formatExamCountdown(date, start, end, now)
                } else {
                    exam.date
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onEditExam(exam) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(courseColor(exam.colorIndex)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(exam.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                        val meta = listOf(
                            "${date?.monthValue ?: ""}月${date?.dayOfMonth ?: ""}日 ${exam.startTime}–${exam.endTime}",
                            exam.location.ifBlank { "考场待填写" }
                        ).joinToString(" · ")
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (compact) Text(countdown, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    if (!compact) Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            countdown,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            val visiblePending = pending.take((3 - visible.size).coerceAtLeast(1))
            visiblePending.forEachIndexed { index, title ->
                if (visible.isNotEmpty() || index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                PendingExamRow(title)
            }
            val hidden = exams.size - visible.size + pending.size - visiblePending.size
            TextButton(onClick = onShowExams, modifier = Modifier.fillMaxWidth()) {
                Text(if (hidden > 0) "查看全部考试（另有 $hidden 场）" else "查看全部考试")
            }
        }
    }
}

@Composable
private fun OnlineCoursesTodayCard(
    items: List<OnlineCourseStatus>,
    currentWeek: Int,
    firstWeekMonday: LocalDate?,
    onEditCourse: (CourseEntity) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow(
                        "ONLINE COURSES · 第 $currentWeek 周",
                        "${items.size} 门"
                    )
                    Spacer(Modifier.height(2.dp))
                    Text("线上通识课提醒", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }

            var showAll by rememberSaveable { mutableStateOf(false) }
            (if (showAll) items else items.take(3)).forEachIndexed { index, status ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                val course = status.course
                val startDate = firstWeekMonday?.plusWeeks((course.startWeek - 1).toLong())
                val openStr = if (startDate != null) {
                    "开课：第${course.startWeek}周(${startDate.monthValue}/${startDate.dayOfMonth})"
                } else {
                    "开课：第${course.startWeek}周"
                }
                val endStr = if (course.deadlineDate.isNotBlank()) {
                    val suffix = when {
                        status.daysUntilDeadline == null -> ""
                        status.daysUntilDeadline < 0 -> "（已截止）"
                        status.daysUntilDeadline == 0L -> "（今天截止）"
                        status.daysUntilDeadline <= 14L -> "（剩${status.daysUntilDeadline}天）"
                        else -> ""
                    }
                    "截止：${course.deadlineDate}$suffix"
                } else {
                    val endDate = firstWeekMonday?.plusWeeks((course.endWeek - 1).toLong())?.plusDays(6)
                    if (endDate != null) {
                        "截止：第${course.endWeek}周(${endDate.monthValue}/${endDate.dayOfMonth})"
                    } else {
                        "截止：第${course.endWeek}周"
                    }
                }
                val badgeText = listOfNotNull(
                    course.platform.ifBlank { null },
                    when {
                        status.isActiveInWeek -> "进行中"
                        currentWeek in 1 until course.startWeek -> "第${course.startWeek}周开课"
                        else -> null
                    }
                ).joinToString(" · ")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onEditCourse(course) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .width(4.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(courseColor(course.colorIndex))
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                course.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            if (badgeText.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            "$openStr · $endStr",
                            style = MaterialTheme.typography.bodySmall,
                            color = if ((status.daysUntilDeadline ?: Long.MAX_VALUE) <= 3L) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
            if (items.size > 3) {
                TextButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showAll) "收起" else "展开其余 ${items.size - 3} 项")
                }
            }
        }
    }
}

@Composable
private fun TomorrowPreviewCard(
    tomorrow: LocalDate,
    tomorrowPlan: DaySchedulePlan,
    occurrences: List<ClassOccurrence>,
    extras: String,
    onCourseOccurrence: (CourseEntity, SessionEntity, LocalDate) -> Unit
) {
    val trailing = when (tomorrowPlan.dayOverride?.type) {
        DayOverrideType.SKIP -> "${tomorrow.monthValue}月${tomorrow.dayOfMonth}日 · 放假"
        DayOverrideType.MAKEUP -> "${tomorrow.monthValue}月${tomorrow.dayOfMonth}日 · 补${weekdayName(tomorrowPlan.dayOverride.targetWeekday)}"
        null -> "${tomorrow.monthValue}月${tomorrow.dayOfMonth}日"
    }
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (occurrences.isNotEmpty()) {
                        Modifier.clickable { onCourseOccurrence(occurrences.first().course, occurrences.first().session, tomorrow) }
                    } else {
                        Modifier
                    }
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Eyebrow("TOMORROW · ${weekdayName(tomorrow.dayOfWeek.value)}", trailing)
            if (tomorrowPlan.dayOverride?.type == DayOverrideType.SKIP) {
                Text("明天放假停课", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                tomorrowPlan.dayOverride.note.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (occurrences.isEmpty()) {
                Text("明天没有课", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            } else {
                val first = occurrences.first()
                val locText = if (first.hasLocationOverride) "临时·${first.effectiveLocation}" else first.effectiveLocation.ifBlank { "地点待填写" }
                Text(
                    "明天共 ${occurrences.size} 节 · 首节 ${first.start} ${first.course.name}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "${first.start}–${first.end} · $locText",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (extras.isNotEmpty()) {
                Text("明天另有 $extras", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun FocusCard(
    focus: ClassOccurrence?,
    todayPlan: DaySchedulePlan,
    now: LocalDateTime,
    todayExtras: String,
    onCourseOccurrence: (CourseEntity, SessionEntity, LocalDate) -> Unit,
    onShowWeek: () -> Unit,
    onManageOverrides: (LocalDate?) -> Unit
) {
    val total = todayPlan.occurrences.size
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (focus == null) {
            val holiday = todayPlan.dayOverride?.takeIf { it.type == DayOverrideType.SKIP }
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    when {
                        holiday != null && todayExtras.isNotEmpty() -> "今天还有 $todayExtras"
                        holiday != null -> "今天放假休息"
                        total == 0 -> "今天没有课"
                        else -> "今天的课结束了"
                    },
                    style = MaterialTheme.typography.titleLarge
                )
                if (holiday != null) {
                    val note = holiday.note.trim().takeIf { it.isNotEmpty() }?.let { "$it · " }.orEmpty()
                    Text("${note}仅暂停课程和课前提醒", style = MaterialTheme.typography.bodyMedium)
                } else if (todayExtras.isNotEmpty()) {
                    Text("今天还有 $todayExtras", style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onShowWeek) { Text("查看本周课表") }
                    if (holiday != null) {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { onManageOverrides(now.toLocalDate()) }) { Text("调整") }
                    }
                }
            }
        } else {
            val today = now.toLocalDate()
            val startAt = focus.start.atDate(today)
            val endAt = focus.end.atDate(today)
            val ongoing = now >= startAt && now < endAt
            val minutes = if (ongoing) {
                ((ChronoUnit.SECONDS.between(now, endAt) + 59) / 60).coerceAtLeast(1)
            } else {
                ((ChronoUnit.SECONDS.between(now, startAt) + 59) / 60).coerceAtLeast(1)
            }
            val locText = if (focus.hasLocationOverride) "临时·${focus.effectiveLocation}" else focus.effectiveLocation.ifBlank { "地点待填写" }
            Column(Modifier.clickable { onCourseOccurrence(focus.course, focus.session, today) }.padding(22.dp)) {
                val isActivity = focus.course.kind == CourseKind.ACTIVITY
                Text(
                    when {
                        isActivity && ongoing -> "社团活动进行中 · 还剩 $minutes 分钟"
                        isActivity -> "社团活动 · $minutes 分钟后"
                        ongoing -> "正在上课 · 还剩 $minutes 分钟"
                        else -> "下一节 · $minutes 分钟后"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(12.dp))
                Text(focus.course.name, style = if (focus.course.name.length > 10) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(10.dp))
                Text(
                    "${focus.start}–${focus.end}  ·  $locText",
                    style = MaterialTheme.typography.bodyLarge
                )
                if (focus.course.teacher.isNotBlank()) {
                    Text(focus.course.teacher, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (ongoing) {
                    val otherActive = todayPlan.occurrences.count { it.start <= now.toLocalTime() && now.toLocalTime() < it.end } - 1
                    val next = todayPlan.occurrences.firstOrNull { it.start > now.toLocalTime() }
                    if (otherActive > 0) {
                        Text("另有 $otherActive 项同时进行，见下方安排", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (next != null) {
                        val nextRoom = next.effectiveLocation.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        Text(
                            "下一节  ${next.start}  ${next.course.name}$nextRoom",
                            modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "查看下一节课") {
                                onCourseOccurrence(next.course, next.session, today)
                            }.padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayTimelineItem(
    item: ClassOccurrence,
    today: LocalDate,
    now: LocalDateTime,
    onCourseOccurrence: (CourseEntity, SessionEntity, LocalDate) -> Unit
) {
    val startAt = item.start.atDate(today)
    val endAt = item.end.atDate(today)
    val ongoing = now >= startAt && now < endAt
    val finished = now >= endAt
    val loc = if (item.hasLocationOverride) "临时·${item.effectiveLocation}" else item.effectiveLocation
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(Modifier.widthIn(min = 62.dp), horizontalAlignment = Alignment.End) {
            Text(item.start.toString(), style = MaterialTheme.typography.labelLarge)
            Text(item.end.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(5.dp))
            Text(
                "${item.session.startPeriod}–${item.session.endPeriod}节",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(10.dp).background(
                    if (ongoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    CircleShape
                )
            )
            Box(Modifier.width(1.dp).weight(1f).background(MaterialTheme.colorScheme.outlineVariant))
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            color = courseColor(item.course.colorIndex).copy(
                alpha = if (finished) 0.55f * LocalCardAlpha.current else LocalCardAlpha.current
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.weight(1f).clickable { onCourseOccurrence(item.course, item.session, today) }
        ) {
            Column(Modifier.padding(horizontal = 15.dp, vertical = 13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.course.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (ongoing) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.course.kind == CourseKind.ACTIVITY) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                "社团",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (ongoing) Spacer(Modifier.width(6.dp))
                    }
                    if (ongoing) Text("进行中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    listOf(loc, item.course.teacher).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "点击查看详情" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CourseTodosTodayCard(
    items: List<CourseTodoDisplay>,
    onToggleTodo: (CourseTodoEntity) -> Unit,
    onOpenCourse: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("课程待办与作业", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        "${items.size} 项未完成",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            var showAll by rememberSaveable { mutableStateOf(false) }
            (if (showAll) items else items.take(4)).forEach { item ->
                val todo = item.todo
                val course = item.course
                val urgent = item.daysUntilDue != null && item.daysUntilDue <= 1L
                val dueLabel = when (val d = item.daysUntilDue) {
                    null -> null
                    in Long.MIN_VALUE..-1L -> "已逾期 ${-d} 天"
                    0L -> "今天截止"
                    1L -> "明天截止"
                    else -> "${d}天后（${todo.dueDate}）"
                }
                val meta = listOfNotNull(course?.name, dueLabel).joinToString(" · ")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = course != null) { course?.let { onOpenCourse(it.id) } }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = todo.completed,
                        onCheckedChange = { onToggleTodo(todo) }
                    )
                    Box(
                        Modifier
                            .width(4.dp)
                            .height(30.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(courseColor(course?.colorIndex ?: 0))
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(todo.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                        if (meta.isNotBlank()) {
                            Text(
                                meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            if (items.size > 4) {
                TextButton(onClick = { showAll = !showAll }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (showAll) "收起" else "展开其余 ${items.size - 4} 项")
                }
            }
        }
    }
}
