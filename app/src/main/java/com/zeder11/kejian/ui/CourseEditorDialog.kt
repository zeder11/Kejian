package com.zeder11.kejian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.logic.ScheduleLogic
import kotlinx.coroutines.launch
import java.util.UUID

private data class SessionEditorState(
    val localKey: String = UUID.randomUUID().toString(),
    val id: String = "",
    val weekday: Int = 1,
    val startPeriodText: String = "1",
    val endPeriodText: String = "2",
    val weekType: WeekType = WeekType.ALL,
    val weekText: String = "1-16"
)

@Composable
fun CourseEditorDialog(
    course: CourseEntity?,
    initialSession: SessionInput? = null,
    initialKind: CourseKind = course?.kind ?: CourseKind.SCHEDULED,
    allSessions: List<SessionEntity>,
    periodCount: Int,
    totalWeeks: Int,
    onDismiss: () -> Unit,
    onSave: suspend (CourseInput) -> Result<Unit>,
    onDelete: () -> Unit
) {
    var kind by remember(course?.id, initialKind) { mutableStateOf(course?.kind ?: initialKind) }
    var name by remember { mutableStateOf(course?.name.orEmpty()) }
    var teacher by remember { mutableStateOf(course?.teacher.orEmpty()) }
    var location by remember { mutableStateOf(course?.location.orEmpty()) }
    var courseCode by remember(course?.id) { mutableStateOf(course?.courseCode.orEmpty()) }
    var teachingClass by remember(course?.id) { mutableStateOf(course?.teachingClass.orEmpty()) }
    var platform by remember { mutableStateOf(course?.platform.orEmpty()) }
    var startWeekText by remember { mutableStateOf((course?.startWeek ?: 1).toString()) }
    var endWeekText by remember { mutableStateOf((course?.endWeek ?: totalWeeks.coerceAtMost(16)).toString()) }
    var deadlineDate by remember { mutableStateOf(course?.deadlineDate.orEmpty()) }
    var note by remember { mutableStateOf(course?.note.orEmpty()) }
    var colorIndex by remember { mutableIntStateOf(course?.colorIndex ?: 0) }
    val initialOverlap = remember(course?.id, allSessions) {
        if (course == null) {
            false
        } else {
            val own = allSessions.filter { it.courseId == course.id }
            val others = allSessions.filter { it.courseId != course.id }
            own.any { o -> others.any { ScheduleLogic.hasConflict(o, it) } }
        }
    }
    var allowConflict by remember { mutableStateOf(initialOverlap) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val defaultEnd = 2.coerceAtMost(periodCount).toString()
    val sessions = remember {
        mutableStateListOf<SessionEditorState>().also { list ->
            val old = allSessions.filter { it.courseId == course?.id }.map {
                SessionEditorState(
                    localKey = it.id,
                    id = it.id,
                    weekday = it.weekday,
                    startPeriodText = it.startPeriod.toString(),
                    endPeriodText = it.endPeriod.toString(),
                    weekType = it.weekType,
                    weekText = ScheduleLogic.formatWeekRanges(it.weeks)
                )
            }
            list += old.ifEmpty {
                listOf(
                    if (initialSession != null) {
                        SessionEditorState(
                            weekday = initialSession.weekday,
                            startPeriodText = initialSession.startPeriod.toString(),
                            endPeriodText = initialSession.endPeriod.toString(),
                            weekType = initialSession.weekType,
                            weekText = initialSession.weekText.ifBlank { "1-$totalWeeks" }
                        )
                    } else {
                        SessionEditorState(weekText = "1-$totalWeeks", endPeriodText = defaultEnd)
                    }
                )
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "关闭") }
                    Text(
                        when {
                            course == null && kind == CourseKind.ACTIVITY -> "添加社团 / 活动"
                            course != null && kind == CourseKind.ACTIVITY -> "编辑社团 / 活动"
                            course == null -> "添加课程"
                            else -> "编辑课程"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = !saving,
                        onClick = {
                            scope.launch {
                                saving = true
                                error = null
                                val input = CourseInput(
                                    id = course?.id,
                                    name = name,
                                    teacher = teacher,
                                    location = if (kind == CourseKind.ONLINE) "" else location,
                                    colorIndex = colorIndex,
                                    note = note,
                                    sessions = if (kind == CourseKind.ONLINE) {
                                        emptyList()
                                    } else {
                                        sessions.map {
                                            SessionInput(
                                                id = it.id,
                                                weekday = it.weekday,
                                                startPeriod = it.startPeriodText.toIntOrNull() ?: 0,
                                                endPeriod = it.endPeriodText.toIntOrNull() ?: 0,
                                                weekType = it.weekType,
                                                weekText = it.weekText
                                            )
                                        }
                                    },
                                    allowConflict = allowConflict,
                                    kind = kind,
                                    platform = platform,
                                    startWeek = startWeekText.toIntOrNull() ?: 0,
                                    endWeek = endWeekText.toIntOrNull() ?: 0,
                                    deadlineDate = deadlineDate,
                                    completedTasks = course?.completedTasks ?: 0,
                                    totalTasks = course?.totalTasks ?: 0,
                                    lastCheckedWeek = course?.lastCheckedWeek ?: 0,
                                    courseCode = if (kind == CourseKind.ACTIVITY) course?.courseCode.orEmpty() else courseCode,
                                    teachingClass = if (kind == CourseKind.ACTIVITY) course?.teachingClass.orEmpty() else teachingClass
                                )
                                val result = onSave(input)
                                error = result.exceptionOrNull()?.message
                                saving = false
                            }
                        }
                    ) { Text(if (saving) "保存中…" else if (kind == CourseKind.ACTIVITY) "保存活动" else "保存课程") }
                }

                if (error != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                    ) {
                        Text(error.orEmpty(), color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(14.dp))
                    }
                }

                LazyColumn(
                    Modifier.weight(1f).navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = kind == CourseKind.SCHEDULED,
                                onClick = { kind = CourseKind.SCHEDULED },
                                label = { Text("固定节次课程") }
                            )
                            FilterChip(
                                selected = kind == CourseKind.ACTIVITY,
                                onClick = {
                                    kind = CourseKind.ACTIVITY
                                    if (course == null && initialSession == null && sessions.size == 1) {
                                        val first = sessions[0]
                                        if (first.startPeriodText == "1" && first.endPeriodText == defaultEnd && periodCount >= 9) {
                                            sessions[0] = first.copy(
                                                startPeriodText = "9",
                                                endPeriodText = 11.coerceAtMost(periodCount).toString()
                                            )
                                        }
                                    }
                                },
                                label = { Text("社团 / 活动") }
                            )
                            FilterChip(
                                selected = kind == CourseKind.ONLINE,
                                onClick = { kind = CourseKind.ONLINE },
                                label = { Text("线上通识课（无固定节次）") }
                            )
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text(if (kind == CourseKind.ACTIVITY) "社团 / 活动名称 *" else "课程名 *") },
                            placeholder = {
                                Text(
                                    when (kind) {
                                        CourseKind.ONLINE -> "例如：现代礼仪（尔雅）"
                                        CourseKind.ACTIVITY -> "例如：吉他社排练 / 摄影社例会"
                                        CourseKind.SCHEDULED -> "例如：大学物理"
                                    }
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = teacher,
                                onValueChange = { teacher = it },
                                label = { Text(if (kind == CourseKind.ACTIVITY) "负责人 / 社团" else "教师") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            if (kind != CourseKind.ONLINE) {
                                OutlinedTextField(
                                    value = location,
                                    onValueChange = { location = it },
                                    label = { Text(if (kind == CourseKind.ACTIVITY) "活动地点" else "教室") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                OutlinedTextField(
                                    value = platform,
                                    onValueChange = { platform = it },
                                    label = { Text("学习平台") },
                                    placeholder = { Text("超星学习通") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    if (kind != CourseKind.ACTIVITY) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = courseCode,
                                    onValueChange = { courseCode = it },
                                    label = { Text("课程代码（选填）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = teachingClass,
                                    onValueChange = { teachingClass = it },
                                    label = { Text("教学班（选填）") },
                                    supportingText = { Text("教务导入会自动填入，手动建课可留空") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    item {
                        Text("课程颜色", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(6) { index ->
                                val chosen = colorIndex == index
                                Box(
                                    Modifier.size(42.dp).clip(CircleShape).background(courseColor(index))
                                        .border(
                                            width = if (chosen) 3.dp else 1.dp,
                                            color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .semantics {
                                            contentDescription = "课程颜色 ${index + 1}"
                                            selected = chosen
                                        }
                                        .clickable(role = Role.RadioButton) { colorIndex = index }
                                )
                            }
                        }
                    }
                    if (kind == CourseKind.ONLINE) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("线上学习计划", style = MaterialTheme.typography.titleMedium)
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("超星学习通", "智慧树", "中国大学MOOC", "雨课堂").forEach { preset ->
                                            FilterChip(
                                                selected = platform == preset,
                                                onClick = { platform = preset },
                                                label = { Text(preset) }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedTextField(
                                            value = startWeekText,
                                            onValueChange = { startWeekText = it.filter(Char::isDigit).take(2) },
                                            label = { Text("开始周") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = endWeekText,
                                            onValueChange = { endWeekText = it.filter(Char::isDigit).take(2) },
                                            label = { Text("结束周") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    OutlinedTextField(
                                        value = deadlineDate,
                                        onValueChange = { deadlineDate = it },
                                        label = { Text("结课 / 考试截止日期（选填）") },
                                        placeholder = { Text("2026-12-20") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    } else {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        if (kind == CourseKind.ACTIVITY) "活动时段" else "上课时间",
                                        style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (kind == CourseKind.ACTIVITY && periodCount >= 9) {
                                        TextButton(onClick = {
                                            if (sessions.isNotEmpty()) {
                                                sessions[0] = sessions[0].copy(
                                                    startPeriodText = "9",
                                                    endPeriodText = 11.coerceAtMost(periodCount).toString()
                                                )
                                            }
                                        }) {
                                            Text("设为晚间 9–11 节")
                                        }
                                    }
                                    OutlinedButton(onClick = {
                                        val addStart = if (kind == CourseKind.ACTIVITY && periodCount >= 9) "9" else "1"
                                        val addEnd = if (kind == CourseKind.ACTIVITY && periodCount >= 9) {
                                            11.coerceAtMost(periodCount).toString()
                                        } else {
                                            defaultEnd
                                        }
                                        sessions += SessionEditorState(
                                            weekText = "1-$totalWeeks",
                                            startPeriodText = addStart,
                                            endPeriodText = addEnd
                                        )
                                    }) {
                                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("加一段")
                                    }
                                }
                                if (kind == CourseKind.ACTIVITY) {
                                    Text(
                                        "社团活动在教务覆盖导入时会自动保留；课前提醒开关位于「我的 → 提醒」。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        itemsIndexed(sessions, key = { _, item -> item.localKey }) { index, session ->
                            SessionEditorCard(
                                index = index,
                                state = session,
                                totalWeeks = totalWeeks,
                                canRemove = sessions.size > 1,
                                onChange = { sessions[index] = it },
                                onRemove = { sessions.removeAt(index) }
                            )
                        }
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("允许与已有课程时间重叠", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "适合重修、实验分班或双选并行课，周视图自动并排显示",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(checked = allowConflict, onCheckedChange = { allowConflict = it })
                                }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("备注") },
                            placeholder = { Text("教材、作业或其他提醒") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (course != null) {
                        item {
                            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(6.dp))
                                Text("删除这门课", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除“${course?.name.orEmpty()}”？") },
            text = { Text("这门课的全部上课时间都会删除，此操作不能撤销。") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("保留课程") } }
        )
    }
}

@Composable
private fun SessionEditorCard(
    index: Int,
    state: SessionEditorState,
    totalWeeks: Int,
    canRemove: Boolean,
    onChange: (SessionEditorState) -> Unit,
    onRemove: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("时间 ${index + 1}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (canRemove) {
                    IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "移除这个上课时间")
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..7).forEach { day ->
                    FilterChip(selected = state.weekday == day, onClick = { onChange(state.copy(weekday = day)) }, label = { Text(weekdayName(day)) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.startPeriodText,
                    onValueChange = { raw -> onChange(state.copy(startPeriodText = raw.filter(Char::isDigit).take(2))) },
                    label = { Text("开始节") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                Text("到")
                OutlinedTextField(
                    value = state.endPeriodText,
                    onValueChange = { raw -> onChange(state.copy(endPeriodText = raw.filter(Char::isDigit).take(2))) },
                    label = { Text("结束节") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(WeekType.ALL to "每周", WeekType.ODD to "单周", WeekType.EVEN to "双周").forEach { (type, label) ->
                    FilterChip(selected = state.weekType == type, onClick = { onChange(state.copy(weekType = type)) }, label = { Text(label) })
                }
            }
            OutlinedTextField(
                value = state.weekText,
                onValueChange = { onChange(state.copy(weekText = it)) },
                label = { Text("上课周次") },
                supportingText = { Text("例如 1-16，或 1-4,7-10；单双周在上方选择") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            val weekPresets = remember(totalWeeks) {
                buildList {
                    add("1-$totalWeeks" to "全学期")
                    if (totalWeeks >= 8) add("1-8" to "前8周")
                    if (totalWeeks >= 16) {
                        add("9-16" to "9-16周")
                        if (totalWeeks != 16) add("1-16" to "1-16周")
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                weekPresets.forEach { (preset, label) ->
                    FilterChip(
                        selected = state.weekText.trim() == preset,
                        onClick = { onChange(state.copy(weekText = preset)) },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}
