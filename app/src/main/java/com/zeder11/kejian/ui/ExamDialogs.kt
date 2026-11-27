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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.logic.ScheduleLogic
import kotlinx.coroutines.launch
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
    onDelete: () -> Unit
) {
    val firstMonday = remember(settings.firstWeekMonday) {
        runCatching { LocalDate.parse(settings.firstWeekMonday) }
            .getOrElse { LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    }
    var courseId by remember { mutableStateOf(exam?.courseId) }
    var autoFilledTitle by remember { mutableStateOf("") }
    var title by remember { mutableStateOf(exam?.title.orEmpty()) }
    var dateText by remember { mutableStateOf(exam?.date ?: LocalDate.now().plusDays(7).toString()) }
    var startTimeText by remember { mutableStateOf(exam?.startTime ?: "09:00") }
    var endTimeText by remember { mutableStateOf(exam?.endTime ?: "11:00") }
    var location by remember { mutableStateOf(exam?.location.orEmpty()) }
    var note by remember { mutableStateOf(exam?.note.orEmpty()) }
    var colorIndex by remember { mutableIntStateOf(exam?.colorIndex ?: 0) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val parsedDate = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
    val dateCaption = parsedDate?.let { d ->
        val w = ScheduleLogic.teachingWeek(d, firstMonday)
        val wText = if (w in 1..settings.totalWeeks) "第 $w 周" else "教学周范围外"
        "${weekdayName(d.dayOfWeek.value)} · $wText"
    } ?: "格式：2026-12-20"

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "关闭") }
                    Text(if (exam == null) "添加考试" else "编辑考试", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(
                        enabled = !saving,
                        onClick = {
                            scope.launch {
                                saving = true
                                error = null
                                val result = onSave(
                                    ExamInput(
                                        id = exam?.id,
                                        title = title,
                                        courseId = courseId,
                                        dateText = dateText,
                                        startTimeText = startTimeText,
                                        endTimeText = endTimeText,
                                        location = location,
                                        note = note,
                                        colorIndex = colorIndex
                                    )
                                )
                                error = result.exceptionOrNull()?.message
                                saving = false
                            }
                        }
                    ) { Text(if (saving) "保存中…" else "保存考试") }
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
                    if (courses.isNotEmpty()) {
                        item {
                            Text("关联课程（可选）", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = courseId == null,
                                    onClick = { courseId = null },
                                    label = { Text("独立考试") }
                                )
                                courses.forEach { course ->
                                    FilterChip(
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
                            value = title,
                            onValueChange = { title = it; error = null },
                            label = { Text("考试名称 *") },
                            placeholder = { Text("例如：大学物理期末") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = dateText,
                            onValueChange = { dateText = it; error = null },
                            label = { Text("考试日期 *") },
                            supportingText = { Text(dateCaption) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = startTimeText,
                                onValueChange = { startTimeText = it; error = null },
                                label = { Text("开始时间 *") },
                                placeholder = { Text("09:00") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = endTimeText,
                                onValueChange = { endTimeText = it; error = null },
                                label = { Text("结束时间 *") },
                                placeholder = { Text("11:00") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = location,
                            onValueChange = { location = it },
                            label = { Text("考场 / 座位") },
                            placeholder = { Text("例如：A301 · 18座") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        OutlinedTextField(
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
                                            contentDescription = "考试颜色 ${index + 1}"
                                            selected = chosen
                                        }
                                        .clickable(role = Role.RadioButton) { colorIndex = index }
                                )
                            }
                        }
                    }

                    if (exam != null) {
                        item {
                            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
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
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("保留") }
            }
        )
    }
}
