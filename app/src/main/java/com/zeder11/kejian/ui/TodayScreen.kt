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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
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
import kotlinx.coroutines.delay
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
    onEditActivity: (CampusActivityEntity) -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = LocalDateTime.now()
                val millisToNextMinute = (60_000L - (System.currentTimeMillis() % 60_000L)).coerceIn(1_000L, 60_000L)
                delay(millisToNextMinute)
            }
        }
    }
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
    val todayActivities = remember(state.campusActivities, today) {
        ScheduleLogic.scheduledActivitiesForDate(today, state.campusActivities)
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
    val overrideLabel = when (todayPlan.dayOverride?.type) {
        DayOverrideType.SKIP -> "$weekLabel · 放假"
        DayOverrideType.MAKEUP -> "$weekLabel · 补${weekdayName(todayPlan.dayOverride.targetWeekday)}"
        null -> weekLabel
    }
    val headlineText = when (todayPlan.dayOverride?.type) {
        DayOverrideType.SKIP -> "${today.monthValue}月${today.dayOfMonth}日，放假停课"
        DayOverrideType.MAKEUP -> "${today.monthValue}月${today.dayOfMonth}日，调休补${weekdayName(todayPlan.dayOverride.targetWeekday)} · ${
            if (occurrences.isEmpty()) "无课" else "${occurrences.size} 节"
        }"
        null -> "${today.monthValue}月${today.dayOfMonth}日，${if (occurrences.isEmpty()) "留一点空白" else "有 ${occurrences.size} 节课"}"
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("TODAY · ${weekdayName(today.dayOfWeek.value)}", overrideLabel)
                    Spacer(Modifier.height(5.dp))
                    Text(headlineText, style = MaterialTheme.typography.headlineSmall)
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
        todayPlan.dayOverride?.let { ov ->
            item {
                TodayOverrideBanner(ov, today, onManageOverrides)
            }
        }
        if (!state.loading && state.courses.isEmpty()) {
            item {
                FirstLaunchEmptyScheduleCard(
                    onImportPortal = onImportScheduleGuided,
                    onAddManual = { onEditCourse(null) }
                )
            }
        } else {
            item {
                FocusCard(focus, todayPlan, now, onCourseOccurrence, onShowWeek)
            }
        }
        if (upcomingExams.isNotEmpty()) {
            item {
                UpcomingExamsCard(
                    exams = upcomingExams,
                    now = now,
                    onEditExam = onEditExam
                )
            }
        }
        if (todayActivities.isNotEmpty()) {
            item {
                TodayCampusActivitiesCard(
                    activities = todayActivities,
                    state = state,
                    onEditActivity = onEditActivity
                )
            }
        }
        if (onlineStatuses.isNotEmpty()) {
            item {
                OnlineCoursesTodayCard(
                    items = onlineStatuses,
                    currentWeek = liveCurrentWeek.coerceAtLeast(1),
                    firstWeekMonday = firstMonday,
                    onEditCourse = { course -> onEditCourse(course) }
                )
            }
        }
        if (activeTodos.isNotEmpty()) {
            item {
                CourseTodosTodayCard(
                    items = activeTodos,
                    onToggleTodo = onToggleCourseTodo,
                    onOpenCourse = onOpenCourseById
                )
            }
        }
        if (occurrences.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("今日时间线", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onShowWeek) { Text("看本周") }
                }
            }
            items(occurrences, key = { it.session.id }) { item ->
                TodayTimelineItem(item, today, now, onCourseOccurrence)
            }
        }
        if (state.courses.isNotEmpty() || state.exams.isNotEmpty()) {
            item {
                TomorrowPreviewCard(tomorrow, tomorrowPlan, tomorrowOccurrences, onCourseOccurrence)
            }
        }
        item {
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
            activities.forEachIndexed { idx, act ->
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

@Composable
private fun TodayOverrideBanner(
    override: DayOverrideEntity,
    today: LocalDate,
    onManage: (LocalDate?) -> Unit
) {
    val text = when (override.type) {
        DayOverrideType.SKIP -> buildString {
            append("今日已设为放假停课")
            if (override.note.isNotBlank()) append("（${override.note}）")
        }
        DayOverrideType.MAKEUP -> buildString {
            append("今日按第 ${override.targetWeek} 周 ${weekdayName(override.targetWeekday)} 课表上课")
            if (override.note.isNotBlank()) append(" · ${override.note}")
        }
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
    now: LocalDateTime,
    onEditExam: (ExamEntity?) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("EXAMS · ${exams.size} 场待考")
                    Spacer(Modifier.height(2.dp))
                    Text("考试倒计时", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = { onEditExam(null) }) { Text("添加") }
            }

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
                    }
                    Surface(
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

            if (exams.size > 3) {
                Text(
                    "还有 ${exams.size - 3} 场后续考试，可在「我的 → 考试倒计时」查看全部",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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

            items.forEachIndexed { index, status ->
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
        }
    }
}

@Composable
private fun TomorrowPreviewCard(
    tomorrow: LocalDate,
    tomorrowPlan: DaySchedulePlan,
    occurrences: List<ClassOccurrence>,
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
                Text(
                    tomorrowPlan.dayOverride.note.ifBlank { "可以放心安排自由时间。" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (occurrences.isEmpty()) {
                Text("明天没有课", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("可以放心安排自由时间。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        }
    }
}

@Composable
private fun FocusCard(
    focus: ClassOccurrence?,
    todayPlan: DaySchedulePlan,
    now: LocalDateTime,
    onCourseOccurrence: (CourseEntity, SessionEntity, LocalDate) -> Unit,
    onShowWeek: () -> Unit
) {
    val total = todayPlan.occurrences.size
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (focus == null) {
            val isSkipped = todayPlan.dayOverride?.type == DayOverrideType.SKIP
            Column(Modifier.padding(22.dp)) {
                Text(
                    when {
                        isSkipped -> "今天放假休息"
                        total == 0 -> "今天没有课"
                        else -> "今天的课结束了"
                    },
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        isSkipped -> todayPlan.dayOverride?.note?.takeIf { it.isNotBlank() } ?: "今日已设为放假停课，不会发送上课提醒。"
                        total == 0 -> "可以去周课表看看后面的安排。"
                        else -> "今天共 $total 节，下一次打开时会自动更新。"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = onShowWeek, modifier = Modifier.padding(top = 8.dp)) { Text("查看本周课表") }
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
                Text(focus.course.name, style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(10.dp))
                Text(
                    "${focus.start}–${focus.end}  ·  $locText",
                    style = MaterialTheme.typography.bodyLarge
                )
                if (focus.course.teacher.isNotBlank()) {
                    Text(focus.course.teacher, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            items.forEach { item ->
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
        }
    }
}
