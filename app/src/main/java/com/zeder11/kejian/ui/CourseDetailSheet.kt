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
import androidx.compose.material3.SheetValue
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import com.zeder11.kejian.logic.ClassOccurrence
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import java.time.LocalDate

private class LocationDraft(initial: String, val expected: String) : EditorDraft {
    var value by mutableStateOf(initial)
    override fun currentInput() = value.trim()
    override val progress = EditorProgress(currentInput())
}

private class TodoDraft(val original: CourseTodoEntity?) : EditorDraft {
    var title by mutableStateOf(original?.title.orEmpty())
    var due by mutableStateOf(original?.dueDate.orEmpty())
    override fun currentInput() = title.trim() to editorDate(due)
    override val progress = EditorProgress(currentInput())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseDetailSheet(
    course: CourseEntity,
    sessions: List<SessionEntity>,
    periods: List<PeriodTime>,
    selectedDate: LocalDate? = null,
    selectedSession: SessionEntity? = null,
    sessionException: SessionExceptionEntity? = null,
    courseTodos: List<CourseTodoEntity> = emptyList(),
    onSaveTodo: suspend (title: String, dueDate: String, existing: CourseTodoEntity?) -> Result<Unit> = { _, _, _ -> Result.success(Unit) },
    onToggleTodo: (CourseTodoEntity) -> Unit = {},
    onDeleteTodo: suspend (String) -> Result<Unit> = { Result.success(Unit) },
    onCancelSingleSession: suspend () -> Result<Unit> = { Result.success(Unit) },
    onChangeSingleLocation: suspend (String, String) -> Result<Unit> = { _, _ -> Result.success(Unit) },
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    editors: RootEditors = composeViewModel(),
    overlapping: List<ClassOccurrence> = emptyList(),
    onSelectOverlap: (ClassOccurrence) -> Unit = {}
) {
    val owner = editors.detail
    fun canNavigate() = editors.detail === owner && editors.active == null
    fun openHere(next: EditorDraft) {
        if (canNavigate()) editors.open(next)
    }
    val draft = editors.active
    val updatingSession = draft?.progress?.writing == true
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || editors.active == null }
    )
    val scroll = rememberScrollState()
    LaunchedEffect(selectedSession?.id) { scroll.scrollTo(0) }

    var adjustmentFeedback by remember(selectedDate, selectedSession?.id) { mutableStateOf<String?>(null) }
    ModalBottomSheet(
        onDismissRequest = { if (canNavigate()) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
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

            // A narrow overlap column is hard to hit. Any of the overlapping cards can
            // take the student to the intended course without another precision tap.
            if (overlapping.isNotEmpty()) {
                Column(Modifier.fillMaxWidth()) {
                    Text("同一时段还有", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    overlapping.forEach { other ->
                        TextButton(
                            onClick = { if (canNavigate()) onSelectOverlap(other) },
                            enabled = !updatingSession,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${other.start}–${other.end}  ${other.course.name}", modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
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
                            openHere(TodoDraft(null))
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
                                        openHere(TodoDraft(todo))
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = todo.completed,
                                    onCheckedChange = { if (canNavigate()) onToggleTodo(todo) }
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
                                TextButton(onClick = { openHere(ConfirmationDraft(todo)) }) {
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
                                enabled = !updatingSession,
                                onClick = { openHere(ConfirmationDraft(selectedSession, closeDetailOnSuccess = true)) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("仅本次停课")
                            }
                            OutlinedButton(
                                enabled = !updatingSession,
                                onClick = { openHere(LocationDraft(effectiveLoc, sessionException?.overrideLocation.orEmpty())) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (overrideLoc.isNotBlank()) "改回/换教室" else "临时改教室")
                            }
                        }
                        adjustmentFeedback?.let { text ->
                            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { if (canNavigate()) onDismiss() }, enabled = !updatingSession, modifier = Modifier.weight(1f)) {
                    Text("关闭")
                }
                Button(onClick = { if (canNavigate()) onEdit() }, enabled = !updatingSession, modifier = Modifier.weight(1f)) {
                    Text("编辑课程")
                }
            }
        }
    }

    if (draft is ConfirmationDraft<*> && draft.target is SessionEntity && selectedDate != null && selectedSession != null) {
        val action = rememberEditorActions({ editors.close(draft) }, draft.progress, draft::currentInput)
        AlertDialog(
            onDismissRequest = action::requestDismiss,
            title = { Text("仅本次停课？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("${course.name} · ${selectedDate.monthValue}月${selectedDate.dayOfMonth}日第 ${selectedSession.startPeriod}–${selectedSession.endPeriod} 节")
                    Text("本次不再显示或提醒，其他周不变。可在「调休」中恢复。")
                    if (action.failure != null) EditorErrorBanner("停课保存失败，请重试")
                }
            },
            confirmButton = {
                TextButton(enabled = !action.saving, onClick = {
                    action.submit(true) { editors.save(draft, onCancelSingleSession) }
                }) { Text("确认停课") }
            },
            dismissButton = {
                TextButton(enabled = !action.saving, onClick = action::requestDismiss) { Text("照常上课") }
            }
        )
    }

    if (draft is LocationDraft && selectedDate != null) {
        var customLocation by draft::value
        val editor = rememberEditorActions({ editors.close(draft) }, draft.progress, draft::currentInput)
        fun applyLocation(value: String) {
            val location = value.trim().takeUnless { it == course.location.trim() }.orEmpty()
            editor.submit(true) {
                editors.save(draft) { onChangeSingleLocation(draft.expected, location) }.onSuccess {
                    adjustmentFeedback = if (location.isEmpty()) "已恢复默认教室" else "当日教室已临时改至 $location"
                }
            }
        }
        AlertDialog(
            onDismissRequest = editor::requestDismiss,
            title = { Text("${selectedDate.monthValue}月${selectedDate.dayOfMonth}日 临时改教室") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = customLocation,
                        onValueChange = { customLocation = it },
                        enabled = !editor.saving,
                        label = { Text("当天上课教室") },
                        placeholder = { Text("例如：阶梯教室 102") },
                        supportingText = { Text("只改当天，留空恢复默认教室") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    EditorErrorBanner(editor.failure)
                }
            },
            confirmButton = {
                TextButton(onClick = { applyLocation(customLocation) }, enabled = !editor.saving) { Text("保存") }
            },
            dismissButton = {
                Row {
                    if (draft.expected.isNotBlank()) {
                        TextButton(onClick = { applyLocation("") }, enabled = !editor.saving) { Text("恢复默认") }
                    }
                    TextButton(onClick = editor::requestDismiss, enabled = !editor.saving) { Text("取消") }
                }
            }
        )
    }

    if (draft is ConfirmationDraft<*> && draft.target is CourseTodoEntity) {
        val todo = draft.target
        val action = rememberEditorActions({ editors.close(draft) }, draft.progress, draft::currentInput)
        AlertDialog(
            onDismissRequest = action::requestDismiss,
            title = { Text("删除这条待办？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(todo.title)
                    if (todo.dueDate.isNotBlank()) Text("截止：${todo.dueDate}")
                    if (action.failure != null) EditorErrorBanner("删除失败，请重试")
                }
            },
            confirmButton = {
                TextButton(enabled = !action.saving, onClick = {
                    action.submit(true) {
                        editors.save(draft) { onDeleteTodo(todo.id) }
                    }
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !action.saving, onClick = action::requestDismiss) { Text("保留待办") }
            }
        )
    }

    if (draft is TodoDraft) {
        val currentEditing = draft.original
        var todoTitle by draft::title
        var todoDueDate by draft::due
        val editor = rememberEditorActions({ editors.close(draft) }, draft.progress, draft::currentInput)
        val todoError = when {
            todoTitle.isBlank() -> EditorError(EditorField.NAME, "请填写作业或待办内容")
            todoDueDate.isNotBlank() && runCatching { LocalDate.parse(editorDate(todoDueDate)) }.isFailure ->
                EditorError(EditorField.DATE, "请选择截止日期，或留空")
            else -> null
        }
        val today = remember { LocalDate.now() }
        AlertDialog(
            onDismissRequest = editor::requestDismiss,
            title = { Text(if (currentEditing == null) "记一条课程待办" else "编辑课程待办") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EditorErrorBanner(editor.failure ?: todoError?.message?.takeIf { editor.attempted })
                    OutlinedTextField(
                        value = todoTitle,
                        onValueChange = { todoTitle = it },
                        enabled = !editor.saving,
                        isError = editor.attempted && todoError?.field == EditorField.NAME,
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
                                onClick = { todoDueDate = dateVal },
                                enabled = !editor.saving,
                                label = { Text(label) }
                            )
                        }
                    }
                    EditorScheduleField(
                        EditorField.DATE, todoDueDate, { todoDueDate = it },
                        "截止日期（YYYY-MM-DD，选填）", today.plusDays(3).toString(),
                        todoError?.takeIf { editor.attempted }, !editor.saving
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !editor.saving, onClick = {
                    editor.submit(todoError == null) {
                        val title = todoTitle
                        val dueDate = editorDate(todoDueDate)
                        editors.save(draft) { onSaveTodo(title, dueDate, currentEditing) }
                    }
                }) { Text("保存待办") }
            },
            dismissButton = {
                TextButton(onClick = editor::requestDismiss, enabled = !editor.saving) { Text("取消") }
            }
        )
    }
}
