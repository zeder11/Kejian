package com.zeder11.kejian.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CsvImportPreview
import com.zeder11.kejian.data.CsvPreviewRow
import com.zeder11.kejian.data.CsvScheduleCodec
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.WeekType
import kotlinx.coroutines.launch

@Composable
fun CsvImportDialog(
    initialPreview: CsvImportPreview,
    existingCourses: List<CourseEntity>,
    existingSessions: List<SessionEntity>,
    onDismiss: () -> Unit,
    onConfirm: suspend (CsvImportPreview) -> Result<Int>
) {
    var preview by remember { mutableStateOf(initialPreview) }
    var saving by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun updatePreview(
        rows: List<CsvPreviewRow>,
        replaceAll: Boolean,
        allowConflict: Boolean = preview.allowConflict
    ) {
        submitError = null
        preview = CsvScheduleCodec.revalidate(rows, existingCourses, existingSessions, replaceAll, allowConflict)
    }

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
                    Text("CSV 导入预览", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(
                        enabled = !saving && preview.validCount > 0 && preview.errorCount == 0,
                        onClick = {
                            scope.launch {
                                saving = true
                                submitError = null
                                val result = onConfirm(preview)
                                submitError = result.exceptionOrNull()?.message
                                saving = false
                            }
                        }
                    ) { Text(if (saving) "导入中…" else "确认导入 (${preview.validCount})") }
                }

                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !preview.replaceAll,
                            onClick = { updatePreview(preview.rows, replaceAll = false) },
                            label = { Text("追加到现有课表") }
                        )
                        FilterChip(
                            selected = preview.replaceAll,
                            onClick = { updatePreview(preview.rows, replaceAll = true) },
                            label = { Text("替换全部课程") }
                        )
                        FilterChip(
                            selected = preview.allowConflict,
                            onClick = {
                                updatePreview(
                                    rows = preview.rows,
                                    replaceAll = preview.replaceAll,
                                    allowConflict = !preview.allowConflict
                                )
                            },
                            label = { Text("允许时间重叠") }
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "共 ${preview.rows.size} 行 · 正常 ${preview.validCount} · 问题 ${preview.errorCount}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (preview.errorCount > 0) {
                            TextButton(onClick = {
                                updatePreview(preview.rows.filter { it.isValid }, preview.replaceAll)
                            }) { Text("移除问题行") }
                        }
                    }

                    if (submitError != null) {
                        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(submitError.orEmpty(), color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(12.dp))
                        }
                    }
                }

                if (preview.rows.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("文件里没有可读取的课程行", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "请先导出 CSV 模板按列名填写后重试。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(preview.rows, key = { it.rowKey }) { row ->
                            val hasError = !row.isValid
                            Surface(
                                color = if (hasError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            "第 ${row.lineNumber} 行 · ${row.courseName.ifBlank { "未填写课程名" }}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val timeDesc = buildString {
                                            row.weekday?.let { append(weekdayName(it)) }
                                            if (row.startPeriod != null && row.endPeriod != null) {
                                                if (isNotEmpty()) append(" ")
                                                append("第 ${row.startPeriod}–${row.endPeriod} 节")
                                            }
                                            if (row.weekText.isNotBlank()) {
                                                if (isNotEmpty()) append(" · ")
                                                append("${row.weekText} 周")
                                            }
                                            when (row.weekType) {
                                                WeekType.ODD -> append(" · 单周")
                                                WeekType.EVEN -> append(" · 双周")
                                                WeekType.ALL -> Unit
                                            }
                                        }
                                        if (timeDesc.isNotBlank()) {
                                            Text(timeDesc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (hasError) {
                                            Text(row.error.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                                        } else {
                                            val extra = listOf(row.location, row.teacher).filter { it.isNotBlank() }.joinToString(" · ")
                                            if (extra.isNotBlank()) {
                                                Text(extra, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            updatePreview(preview.rows.filterNot { it.rowKey == row.rowKey }, preview.replaceAll)
                                        },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "移除第 ${row.lineNumber} 行")
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier) }
                    }
                }
            }
        }
    }
}
