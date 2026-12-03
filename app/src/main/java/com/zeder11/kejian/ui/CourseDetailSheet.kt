package com.zeder11.kejian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailSheet(
    course: CourseEntity,
    sessions: List<SessionEntity>,
    periods: List<PeriodTime>,
    selectedDate: LocalDate? = null,
    selectedSession: SessionEntity? = null,
    sessionException: SessionExceptionEntity? = null,
    courseTodos: List<CourseTodoEntity> = emptyList(),
    onSaveTodo: suspend (title: String, dueDate: String, existing: CourseTodoEntity?) -> Result<Unit> = { _, _, _ -> Result.success(Unit) },
    onToggleTodo: (CourseTodoEntity) -> Unit = {},
    onDeleteTodo: (String) -> Unit = {},
    onCancelSingleSession: () -> Unit = {},
    onChangeSingleLocation: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onEdit: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showLocationDialog by remember { mutableStateOf(false) }
    var showTodoDialog by remember { mutableStateOf(false) }
    var editingTodo by remember { mutableStateOf<CourseTodoEntity?>(null) }
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(courseColor(course.colorIndex))
                )
                Spacer(Modifier.width(10.dp))
                Text(course.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (course.kind == CourseKind.ACTIVITY) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            "社团",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            val overrideLoc = sessionException?.overrideLocation?.trim().orEmpty()
            val effectiveLoc = overrideLoc.ifBlank { course.location }
            val locText = if (overrideLoc.isNotBlank()) "临时教室：$effectiveLoc" else effectiveLoc
            val meta = listOf(locText, course.teacher).filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (course.courseCode.isNotBlank() || course.teachingClass.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("课程代码" to course.courseCode, "教学班" to course.teachingClass)
                            .filter { (_, value) -> value.isNotBlank() }
                            .forEach { (label, value) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                }
                            }
                    }
                }
            }

            if (sessions.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        sessions.forEach { s ->
                            val startTime = periods.getOrNull(s.startPeriod - 1)?.start.orEmpty()
                            val endTime = periods.getOrNull(s.endPeriod - 1)?.end.orEmpty()
                            val timeStr = if (startTime.isNotBlank() && endTime.isNotBlank()) "（$startTime–$endTime）" else ""
                            Column {
                                Text(
                                    "${weekdayName(s.weekday)} 第 ${s.startPeriod}–${s.endPeriod} 节$timeStr",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    formatWeeks(s),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (course.note.isNotBlank()) {
                Text("备注：${course.note}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val openCount = courseTodos.count { !it.completed }
                        Text(
                            if (courseTodos.isEmpty()) "课程作业 / 待办" else "课程作业 / 待办（待完成 $openCount）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            editingTodo = null
                            showTodoDialog = true
                        }) {
                            Text("记一条待办")
                        }
                    }
                    if (courseTodos.isEmpty()) {
                        Text(
                            "暂无作业或待办，点击右上角即可记录并显示在「今日」页。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val today = remember { LocalDate.now() }
                        courseTodos.forEach { todo ->
                            val overdueOrToday = !todo.completed && todo.dueDate.isNotBlank() && runCatching {
                                !LocalDate.parse(todo.dueDate).isAfter(today)
                            }.getOrDefault(false)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        editingTodo = todo
                                        showTodoDialog = true
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = todo.completed,
                                    onCheckedChange = { onToggleTodo(todo) }
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        todo.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        textDecoration = if (todo.completed) TextDecoration.LineThrough else TextDecoration.None,
                                        color = if (todo.completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (todo.dueDate.isNotBlank()) {
                                        Text(
                                            "截止：${todo.dueDate}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (overdueOrToday) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton(onClick = { onDeleteTodo(todo.id) }) {
                                    Text("删除")
                                }
                            }
                        }
                    }
                }
            }

            if (selectedDate != null && selectedSession != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "仅 ${selectedDate.monthValue}月${selectedDate.dayOfMonth}日（当日单次调整）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = onCancelSingleSession,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("仅本次停课")
                            }
                            OutlinedButton(
                                onClick = { showLocationDialog = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (overrideLoc.isNotBlank()) "改回/换教室" else "临时改教室")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("关闭")
                }
                Button(onClick = onEdit, modifier = Modifier.weight(1f)) {
                    Text("编辑课程")
                }
            }
        }
    }

    if (showLocationDialog && selectedDate != null) {
        var customLocation by remember {
            mutableStateOf(sessionException?.overrideLocation?.ifBlank { course.location } ?: course.location)
        }
        AlertDialog(
            onDismissRequest = { showLocationDialog = false },
            title = { Text("${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 临时改教室") },
            text = {
                OutlinedTextField(
                    value = customLocation,
                    onValueChange = { customLocation = it },
                    label = { Text("当天上课教室") },
                    placeholder = { Text("例如：阶梯教室 102") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLocationDialog = false
                    onChangeSingleLocation(customLocation)
                }) { Text("保存") }
            },
            dismissButton = {
                Row {
                    if (!sessionException?.overrideLocation.isNullOrBlank()) {
                        TextButton(onClick = {
                            showLocationDialog = false
                            onChangeSingleLocation("")
                        }) { Text("恢复默认") }
                    }
                    TextButton(onClick = { showLocationDialog = false }) { Text("取消") }
                }
            }
        )
    }

    if (showTodoDialog) {
        val currentEditing = editingTodo
        var todoTitle by remember(currentEditing?.id) { mutableStateOf(currentEditing?.title.orEmpty()) }
        var todoDueDate by remember(currentEditing?.id) { mutableStateOf(currentEditing?.dueDate.orEmpty()) }
        var todoError by remember(currentEditing?.id) { mutableStateOf<String?>(null) }
        val today = remember { LocalDate.now() }
        AlertDialog(
            onDismissRequest = { showTodoDialog = false },
            title = { Text(if (currentEditing == null) "记一条课程待办" else "编辑课程待办") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = todoTitle,
                        onValueChange = { todoTitle = it; todoError = null },
                        label = { Text("作业或待办内容") },
                        placeholder = { Text("例如：实验报告 1 / 预习第三章") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "无截止" to "",
                            "明天" to today.plusDays(1).toString(),
                            "3天后" to today.plusDays(3).toString(),
                            "7天后" to today.plusDays(7).toString()
                        ).forEach { (label, dateVal) ->
                            FilterChip(
                                selected = todoDueDate.trim() == dateVal,
                                onClick = { todoDueDate = dateVal; todoError = null },
                                label = { Text(label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = todoDueDate,
                        onValueChange = { todoDueDate = it; todoError = null },
                        label = { Text("截止日期（YYYY-MM-DD，选填）") },
                        placeholder = { Text(today.plusDays(3).toString()) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (todoError != null) {
                        Text(
                            todoError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val res = onSaveTodo(todoTitle, todoDueDate, currentEditing)
                        if (res.isSuccess) {
                            showTodoDialog = false
                        } else {
                            todoError = res.exceptionOrNull()?.message ?: "保存失败"
                        }
                    }
                }) { Text("保存待办") }
            },
            dismissButton = {
                TextButton(onClick = { showTodoDialog = false }) { Text("取消") }
            }
        )
    }
}
