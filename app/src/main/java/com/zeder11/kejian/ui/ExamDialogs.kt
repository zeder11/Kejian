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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.logic.ScheduleLogic
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Composable
fun ExamEditorDialog(
    exam: ExamEntity?,
    courses: List<CourseEntity>,
    settings: SemesterSettings,
    onDismiss: () -> Unit,
    onSave: suspend (ExamInput) -> Result<Unit>,
    onDelete: suspend () -> Result<Unit>
) {
    val draft = remember(exam?.id) { ExamDraft(exam) }
    ExamEditorDialog(draft, courses, settings, onDismiss, onSave, onDelete)
}

internal class ExamDraft(val exam: ExamEntity?) : EditorDraft {
    var courseId by mutableStateOf(exam?.courseId)
    var autoFilledTitle by mutableStateOf("")
    var title by mutableStateOf(exam?.title.orEmpty())
    var dateText by mutableStateOf(exam?.date ?: LocalDate.now().plusDays(7).toString())
    var startTimeText by mutableStateOf(exam?.startTime ?: "09:00")
    var endTimeText by mutableStateOf(exam?.endTime ?: "11:00")
    var location by mutableStateOf(exam?.location.orEmpty())
    var note by mutableStateOf(exam?.note.orEmpty())
    var colorIndex by mutableIntStateOf(exam?.colorIndex ?: 0)
    override fun currentInput() = ExamInput(
        id = exam?.id,
        title = title,
        courseId = courseId,
        dateText = editorDate(dateText),
        startTimeText = editorTime(startTimeText),
        endTimeText = editorTime(endTimeText),
        location = location,
        note = note,
        colorIndex = colorIndex
    )
    override val progress = EditorProgress(currentInput())
}

@Composable
internal fun ExamEditorDialog(
    draft: ExamDraft,
    courses: List<CourseEntity>,
    settings: SemesterSettings,
    onDismiss: () -> Unit,
    onSave: suspend (ExamInput) -> Result<Unit>,
    onDelete: suspend () -> Result<Unit>
) = with(draft) {
    val firstMonday = remember(settings.firstWeekMonday) {
        runCatching { LocalDate.parse(settings.firstWeekMonday) }
            .getOrElse { LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    }
    var confirmDelete by remember { mutableStateOf(false) }
    fun validate(): EditorError? = if (title.isBlank()) {
        EditorError(EditorField.NAME, "请填写考试名称")
    } else {
        scheduleEditorError(dateText, startTimeText, endTimeText, optional = false)
    }
    val editor = rememberEditorActions(onDismiss, progress, ::currentInput)
    val fieldError = if (editor.attempted) validate() else null

    val parsedDate = runCatching { LocalDate.parse(editorDate(dateText)) }.getOrNull()
    val dateCaption = parsedDate?.let { d ->
        val w = ScheduleLogic.teachingWeek(d, firstMonday)
        val wText = if (w in 1..settings.totalWeeks) "第 $w 周" else "教学周范围外"
        "${weekdayName(d.dayOfWeek.value)} · $wText"
    } ?: "格式：2026-12-20"

    Dialog(
        onDismissRequest = editor::requestDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(enabled = !editor.saving, onClick = editor::requestDismiss) { Icon(Icons.Filled.Close, contentDescription = "关闭") }
                    Text(if (exam == null) "添加考试" else "编辑考试", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(
                        enabled = !editor.saving,
                        onClick = {
                            val input = currentInput()
                            editor.submit(validate() == null) { onSave(input) }
                        }
                    ) { Text(if (editor.saving) "保存中…" else "保存考试") }
                }

                EditorErrorBanner(editor.failure ?: fieldError?.message)

                LazyColumn(
                    Modifier.weight(1f).navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (courses.isNotEmpty()) {
                        item {
                            Text("关联课程（可选）", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    enabled = !editor.saving,
                                    selected = courseId == null,
                                    onClick = { courseId = null },
                                    label = { Text("独立考试") }
                                )
                                courses.forEach { course ->
                                    FilterChip(
                                        enabled = !editor.saving,
                                        selected = courseId == course.id,
                                        onClick = {
                                            courseId = course.id
                                            colorIndex = course.colorIndex
                                            if (title.isBlank() || title == autoFilledTitle) {
                                                val suggested = "${course.name}期末"
                                                title = suggested
                                                autoFilledTitle = suggested
                                            }
                                        },
                                        label = { Text(course.name) }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            enabled = !editor.saving,
                            value = title,
                            isError = fieldError?.field == EditorField.NAME,
                            onValueChange = { title = it },
                            label = { Text("考试名称 *") },
                            placeholder = { Text("例如：大学物理期末") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        EditorScheduleField(
                            EditorField.DATE, dateText, { dateText = it }, "考试日期 *", "2026-12-20",
                            fieldError, !editor.saving, hint = dateCaption
                        )
                    }

                    item {
                        EditorFieldPair(
                            first = { modifier ->
                                EditorScheduleField(
                                    EditorField.START, startTimeText, { startTimeText = it }, "开始时间 *", "09:00",
                                    fieldError, !editor.saving, modifier
                                )
                            },
                            second = { modifier ->
                                EditorScheduleField(
                                    EditorField.END, endTimeText, { endTimeText = it }, "结束时间 *", "11:00",
                                    fieldError, !editor.saving, modifier
                                )
                            }
                        )
                    }

                    item {
                        OutlinedTextField(
                            enabled = !editor.saving,
                            value = location,
                            onValueChange = { location = it },
                            label = { Text("考场 / 座位") },
                            placeholder = { Text("例如：A301 · 18座") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        OutlinedTextField(
                            enabled = !editor.saving,
                            value = note,
                            onValueChange = { note = it },
                            label = { Text("备注") },
                            placeholder = { Text("例如：闭卷 · 带学生证和计算器") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        Text("卡片颜色", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                            contentDescription = "考试颜色 ${index + 1}"
                                            selected = chosen
                                        }
                                        .clickable(enabled = !editor.saving, role = Role.RadioButton) { colorIndex = index }
                                )
                            }
                        }
                    }

                    if (exam != null) {
                        item {
                            TextButton(enabled = !editor.saving, onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(6.dp))
                                Text("删除这场考试", color = MaterialTheme.colorScheme.error)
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
            title = { Text("删除“${exam?.title.orEmpty()}”？") },
            text = { Text("删除后将同时取消该考试的本地提醒。") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; editor.submit(true, onDelete) }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("保留") }
            }
        )
    }
}
