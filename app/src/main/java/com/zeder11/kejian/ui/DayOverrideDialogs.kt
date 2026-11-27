package com.zeder11.kejian.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.logic.ScheduleLogic
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Composable
fun ScheduleOverridesDialog(
    state: UiState,
    initialEditDate: LocalDate? = null,
    onDismiss: () -> Unit,
    onSaveOverride: suspend (DayOverrideInput) -> Result<Int>,
    onImportSit2026Fall: (suspend () -> Int)? = null,
    onDeleteOverride: (String) -> Unit,
    onDeleteSessionException: (String, String) -> Unit,
    message: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var editingTarget by remember(initialEditDate) {
        mutableStateOf(
            initialEditDate?.let { date ->
                val dateStr = date.toString()
                val existing = state.dayOverrides.firstOrNull { it.date == dateStr }
                EditorRequest(initialDate = date, existing = existing)
            }
        )
    }
    val courseMap = remember(state.courses) { state.courses.associateBy { it.id } }
    val sessionMap = remember(state.sessions) { state.sessions.associateBy { it.id } }
    val sortedOverrides = remember(state.dayOverrides) { state.dayOverrides.sortedBy { it.date } }
    val sortedExceptions = remember(state.sessionExceptions) { state.sessionExceptions.sortedBy { it.date } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "关闭") }
                    Text("调休与单次调整", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        editingTarget = EditorRequest(initialDate = LocalDate.now(), existing = null)
                    }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加调休")
                    }
                }

                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("规则说明", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "「放假停课」会清空当天所有课程和提醒；「调休补课」会替换当天原课，按目标日期/教学周的课表上课（单双周自动对齐）。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(
                                    onClick = { editingTarget = EditorRequest(initialDate = LocalDate.now(), existing = null) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("添加放假或补课")
                                }
                                if (onImportSit2026Fall != null) {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                val count = onImportSit2026Fall()
                                                message("已导入 $count 条上应大 2026 秋校历放假与调休")
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("导入 2026秋上应大校历放假调休")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            "整天放假与调休（${sortedOverrides.size}）",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    if (sortedOverrides.isEmpty()) {
                        item {
                            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "还没有设置过放假或调休；在周课表点击任意日期表头也可以快速设置。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        items(sortedOverrides, key = { it.date }) { ov ->
                            DayOverrideRow(
                                item = ov,
                                settings = state.settings,
                                onClick = {
                                    val d = runCatching { LocalDate.parse(ov.date) }.getOrElse { LocalDate.now() }
                                    editingTarget = EditorRequest(initialDate = d, existing = ov)
                                },
                                onDelete = {
                                    onDeleteOverride(ov.date)
                                    message("已取消 ${ov.date} 的调休设置")
                                }
                            )
                        }
                    }

                    if (sortedExceptions.isNotEmpty()) {
                        item {
                            Text(
                                "单次课程调整（${sortedExceptions.size}）",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        items(sortedExceptions, key = { "${it.date}_${it.sessionId}" }) { ex ->
                            SessionExceptionRow(
                                item = ex,
                                courseMap = courseMap,
                                sessionMap = sessionMap,
                                onRestore = {
                                    onDeleteSessionException(ex.date, ex.sessionId)
                                    message("已恢复原课安排")
                                }
                            )
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }

    editingTarget?.let { req ->
        DayOverrideEditorDialog(
            initialDate = req.initialDate,
            existing = req.existing,
            courses = state.courses,
            sessions = state.sessions,
            settings = state.settings,
            onDismiss = { editingTarget = null },
            onSave = { input ->
                val result = onSaveOverride(input)
                result.onSuccess { count ->
                    editingTarget = null
                    message(if (count > 1) "已添加 $count 天放假停课" else "调休规则已保存")
                }
                result
            }
        )
    }
}

private data class EditorRequest(
    val initialDate: LocalDate,
    val existing: DayOverrideEntity?
)

@Composable
private fun DayOverrideRow(
    item: DayOverrideEntity,
    settings: SemesterSettings,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val parsedDate = remember(item.date) { runCatching { LocalDate.parse(item.date) }.getOrNull() }
    val firstMonday = remember(settings.firstWeekMonday) {
        runCatching { LocalDate.parse(settings.firstWeekMonday) }
            .getOrElse { LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    }
    val weekInfo = parsedDate?.let { d ->
        val w = ScheduleLogic.teachingWeek(d, firstMonday)
        val weekStr = if (w in 1..settings.totalWeeks) "第 $w 周" else "学期外"
        "${weekdayName(d.dayOfWeek.value)} · $weekStr"
    }.orEmpty()

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = if (item.type == DayOverrideType.SKIP) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            if (item.type == DayOverrideType.SKIP) "放假" else "补第${item.targetWeek}周${weekdayName(item.targetWeekday)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.type == DayOverrideType.SKIP) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text("${item.date} $weekInfo", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                val detail = when (item.type) {
                    DayOverrideType.SKIP -> item.note.ifBlank { "全天停课，不发上课提醒" }
                    DayOverrideType.MAKEUP -> buildString {
                        append("套用第 ${item.targetWeek} 周 ${weekdayName(item.targetWeekday)} 课表")
                        if (item.targetDate.isNotBlank()) append("（补 ${item.targetDate}）")
                        if (item.note.isNotBlank()) append(" · ${item.note}")
                    }
                }
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "删除 ${item.date} 调休")
            }
        }
    }
}

@Composable
private fun SessionExceptionRow(
    item: SessionExceptionEntity,
    courseMap: Map<String, CourseEntity>,
    sessionMap: Map<String, SessionEntity>,
    onRestore: () -> Unit
) {
    val session = sessionMap[item.sessionId]
    val course = session?.let { courseMap[it.courseId] }
    val desc = buildString {
        if (item.cancelled) append("仅当日停课")
        if (item.overrideLocation.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append("临时教室：${item.overrideLocation}")
        }
    }
    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "${item.date} · ${course?.name ?: "已变动课程"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium
                )
                if (session != null) {
                    Text(
                        "${weekdayName(session.weekday)} 第 ${session.startPeriod}–${session.endPeriod} 节 · $desc",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = onRestore) { Text("恢复") }
        }
    }
}

@Composable
fun DayOverrideEditorDialog(
    initialDate: LocalDate,
    existing: DayOverrideEntity?,
    courses: List<CourseEntity>,
    sessions: List<SessionEntity>,
    settings: SemesterSettings,
    onDismiss: () -> Unit,
    onSave: suspend (DayOverrideInput) -> Result<Int>
) {
    val firstMonday = remember(settings.firstWeekMonday) {
        runCatching { LocalDate.parse(settings.firstWeekMonday) }
            .getOrElse { LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    }
    val initialWeek = ScheduleLogic.teachingWeek(initialDate, firstMonday).coerceIn(1, settings.totalWeeks)

    var type by remember { mutableStateOf(existing?.type ?: DayOverrideType.SKIP) }
    var startDateText by remember { mutableStateOf(existing?.date ?: initialDate.toString()) }
    var endDateText by remember { mutableStateOf("") }
    var targetDateText by remember { mutableStateOf(existing?.targetDate.orEmpty()) }
    var targetWeekText by remember { mutableStateOf((existing?.targetWeek ?: initialWeek).toString()) }
    var targetWeekday by remember { mutableIntStateOf(existing?.targetWeekday ?: initialDate.dayOfWeek.value) }
    var note by remember { mutableStateOf(existing?.note.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val parsedStart = runCatching { LocalDate.parse(startDateText.trim()) }.getOrNull()
    val startCaption = parsedStart?.let { d ->
        val w = ScheduleLogic.teachingWeek(d, firstMonday)
        val wText = if (w in 1..settings.totalWeeks) "第 $w 周" else "教学周范围外"
        "${weekdayName(d.dayOfWeek.value)} · $wText"
    } ?: "格式：2026-10-01"

    val targetWeekNum = targetWeekText.toIntOrNull()
    val previewCount = remember(targetWeekNum, targetWeekday, sessions, courses) {
        if (targetWeekNum != null && targetWeekNum in 1..settings.totalWeeks) {
            val validIds = courses.map { it.id }.toSet()
            sessions.count { it.courseId in validIds && it.weekday == targetWeekday && ScheduleLogic.occursInWeek(it, targetWeekNum) }
        } else 0
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "添加放假或补课" else "编辑调休规则") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == DayOverrideType.SKIP,
                        onClick = { type = DayOverrideType.SKIP; error = null },
                        label = { Text("放假停课") }
                    )
                    FilterChip(
                        selected = type == DayOverrideType.MAKEUP,
                        onClick = { type = DayOverrideType.MAKEUP; error = null },
                        label = { Text("调休补课") }
                    )
                }

                OutlinedTextField(
                    value = startDateText,
                    onValueChange = { startDateText = it; error = null },
                    label = { Text(if (type == DayOverrideType.SKIP && existing == null) "开始日期 *" else "调休日期 *") },
                    supportingText = { Text(startCaption) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (type == DayOverrideType.SKIP && existing == null) {
                    OutlinedTextField(
                        value = endDateText,
                        onValueChange = { endDateText = it; error = null },
                        label = { Text("结束日期（单天留空）") },
                        placeholder = { Text("例如 2026-10-03") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (type == DayOverrideType.MAKEUP) {
                    OutlinedTextField(
                        value = targetDateText,
                        onValueChange = { raw ->
                            targetDateText = raw
                            error = null
                            val parsed = runCatching { LocalDate.parse(raw.trim()) }.getOrNull()
                            if (parsed != null) {
                                val mappedWeek = ScheduleLogic.teachingWeek(parsed, firstMonday)
                                if (mappedWeek in 1..settings.totalWeeks) {
                                    targetWeekText = mappedWeek.toString()
                                    targetWeekday = parsed.dayOfWeek.value
                                }
                            }
                        },
                        label = { Text("补哪天的课（选填）") },
                        placeholder = { Text("填 2026-10-01 可自动带出周次和星期") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("套用目标星期与周次", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..7).forEach { day ->
                            FilterChip(
                                selected = targetWeekday == day,
                                onClick = {
                                    targetWeekday = day
                                    targetDateText = ""
                                },
                                label = { Text(weekdayName(day)) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = targetWeekText,
                        onValueChange = { raw ->
                            targetWeekText = raw.filter(Char::isDigit).take(2)
                            targetDateText = ""
                            error = null
                        },
                        label = { Text("套用第几周的课表（1–${settings.totalWeeks}）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (targetWeekNum != null && targetWeekNum in 1..settings.totalWeeks) {
                                "预览：将清空当日原课，按第 $targetWeekNum 周 ${weekdayName(targetWeekday)} 上课（共 $previewCount 节）"
                            } else {
                                "请填写 1 到 ${settings.totalWeeks} 之间的教学周"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    placeholder = { Text(if (type == DayOverrideType.SKIP) "例如：国庆放假" else "例如：国庆调休补课") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (error != null) {
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        error = null
                        val result = onSave(
                            DayOverrideInput(
                                editingOriginalDate = existing?.date,
                                startDateText = startDateText,
                                endDateText = endDateText,
                                type = type,
                                targetWeek = targetWeekText.toIntOrNull() ?: 0,
                                targetWeekday = targetWeekday,
                                targetDateText = targetDateText,
                                note = note
                            )
                        )
                        error = result.exceptionOrNull()?.message
                        saving = false
                    }
                }
            ) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
