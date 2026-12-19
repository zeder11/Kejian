package com.zeder11.kejian.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeder11.kejian.data.ArchivedSemesterEntity
import com.zeder11.kejian.data.ArchivedSemesterPayload
import com.zeder11.kejian.data.BackupArchiveRestoreMode
import com.zeder11.kejian.data.BackupCodec
import com.zeder11.kejian.data.BackupImportPreview
import com.zeder11.kejian.data.BackupSecondClassRestoreMode
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CsvImportPreview
import com.zeder11.kejian.data.CsvScheduleCodec
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.SampleData
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.fengxianPeriodTimes
import com.zeder11.kejian.data.xuhuiPeriodTimes
import com.zeder11.kejian.logic.ScheduleLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate

internal fun suggestArchiveSemesterName(firstWeekMonday: String): String {
    val date = runCatching { LocalDate.parse(firstWeekMonday.trim()) }.getOrNull() ?: return "旧学期课表"
    val year = date.year
    return when (date.monthValue) {
        in 8..12 -> "$year-${year + 1}-1 秋"
        1 -> "${year - 1}-$year-1 秋"
        else -> "${year - 1}-$year-2 春"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StartNewSemesterDialog(
    state: UiState,
    viewModel: AppViewModel,
    onDismiss: () -> Unit,
    message: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val hasActiveScheduleData = state.courses.isNotEmpty() || state.exams.isNotEmpty() ||
        state.courseTodos.isNotEmpty() || state.dayOverrides.isNotEmpty() || state.sessionExceptions.isNotEmpty()
    var archiveCurrent by remember { mutableStateOf(hasActiveScheduleData) }
    var archiveName by remember { mutableStateOf(suggestArchiveSemesterName(state.settings.firstWeekMonday)) }

    val fengxianPreset = remember { fengxianPeriodTimes() }
    val xuhuiPreset = remember { xuhuiPeriodTimes() }
    var selectedPeriodMode by remember { mutableIntStateOf(0) } // 0=keep, 1=fengxian, 2=xuhui
    val targetPeriods: List<PeriodTime> = when (selectedPeriodMode) {
        1 -> fengxianPreset
        2 -> xuhuiPreset
        else -> state.settings.periods
    }

    var newMonday by remember { mutableStateOf(state.settings.firstWeekMonday) }
    var newWeeks by remember { mutableStateOf(state.settings.totalWeeks.toString()) }
    var useCsv by remember { mutableStateOf(false) }
    var csvPreview by remember { mutableStateOf<CsvImportPreview?>(null) }
    var previewStep by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val buildCandidateSettings: () -> SemesterSettings? = {
        val parsedDate = runCatching { LocalDate.parse(newMonday.trim()) }.getOrNull()
        val parsedWeeks = newWeeks.toIntOrNull()
        when {
            parsedDate == null -> {
                errorText = "新学期第一周日期请写成 2027-02-22"
                null
            }
            parsedDate.dayOfWeek != DayOfWeek.MONDAY -> {
                errorText = "新学期第一天必须是周一"
                null
            }
            parsedWeeks == null || parsedWeeks !in 1..60 -> {
                errorText = "学期总周数请在 1 到 60 之间"
                null
            }
            else -> SemesterSettings(
                firstWeekMonday = parsedDate.toString(),
                totalWeeks = parsedWeeks,
                periods = targetPeriods
            )
        }
    }

    val csvPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        errorText = null
        val settings = buildCandidateSettings() ?: return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val result = viewModel.previewCsvForNewSemester(uri, settings)
            busy = false
            result.onSuccess { preview ->
                csvPreview = preview
                errorText = null
            }.onFailure { err ->
                csvPreview = null
                errorText = err.message ?: "无法解析所选 CSV 文件"
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (previewStep) "预览并确认换学期" else "开启新学期") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!previewStep) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !busy) { archiveCurrent = !archiveCurrent },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = archiveCurrent, onCheckedChange = { archiveCurrent = it }, enabled = !busy)
                        Column(Modifier.weight(1f)) {
                            Text("切换前自动归档当前学期", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "当前有 ${state.courses.size} 门课、${state.exams.size} 场考试、${state.courseTodos.size} 条待办、${state.dayOverrides.size} 条调休、${state.sessionExceptions.size} 条单次调整",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (archiveCurrent) {
                        OutlinedTextField(
                            value = archiveName,
                            onValueChange = { archiveName = it },
                            label = { Text("旧学期归档名称") },
                            singleLine = true,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider()
                    Text("新学期校区作息与校历", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedPeriodMode == 0,
                            onClick = { selectedPeriodMode = 0; csvPreview = null },
                            label = { Text("沿用当前(${state.settings.periods.firstOrNull()?.start.orEmpty()})") }
                        )
                        FilterChip(
                            selected = selectedPeriodMode == 1,
                            onClick = { selectedPeriodMode = 1; csvPreview = null },
                            label = { Text("奉贤作息(08:20)") }
                        )
                        FilterChip(
                            selected = selectedPeriodMode == 2,
                            onClick = { selectedPeriodMode = 2; csvPreview = null },
                            label = { Text("徐汇作息(08:00)") }
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = newMonday.trim() == SampleData.SIT_2026_FALL_FIRST_MONDAY.toString(),
                            onClick = { newMonday = SampleData.SIT_2026_FALL_FIRST_MONDAY.toString(); csvPreview = null },
                            label = { Text("2026秋(9月14)") }
                        )
                        FilterChip(
                            selected = newMonday.trim() == "2027-02-22",
                            onClick = { newMonday = "2027-02-22"; csvPreview = null },
                            label = { Text("2027春参考(2月22)") }
                        )
                    }
                    OutlinedTextField(
                        value = newMonday,
                        onValueChange = { newMonday = it; csvPreview = null },
                        label = { Text("新学期第一周周一") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newWeeks,
                        onValueChange = { newWeeks = it.filter(Char::isDigit).take(2); csvPreview = null },
                        label = { Text("新学期总周数") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()
                    Text("新学期课表初始方式", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = !useCsv,
                            onClick = { useCsv = false; errorText = null },
                            label = { Text("开启空白新学期") }
                        )
                        FilterChip(
                            selected = useCsv,
                            onClick = { useCsv = true; errorText = null },
                            label = { Text("从 CSV 导入新课表") }
                        )
                    }
                    if (useCsv) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                val opened = ExternalAppHelper.tryLaunch {
                                    csvPickerLauncher.launch(
                                        arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "application/octet-stream")
                                    )
                                }
                                if (!opened) errorText = "无法打开系统文件选择器，请检查文件管理应用是否可用"
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (csvPreview == null) "选择并预览 CSV 课表" else "重新选择 CSV 文件")
                        }
                        csvPreview?.let { p ->
                            val courseCount = p.rows.asSequence().filter { it.isValid }.map { it.courseName.trim() }.distinct().count()
                            Text(
                                "已解析：${p.validCount} 条时段（共 $courseCount 门课）" +
                                    if (p.errorCount > 0) " · 跳过 ${p.errorCount} 行" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else {
                        Text(
                            "切换为空白课表后，可去「校园 → 正方教务」直接同步新学期课表。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    val targetSettings = buildCandidateSettings()
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("1. 旧学期处理", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (archiveCurrent) {
                                    "归档保存为「${archiveName.trim()}」（${state.courses.size} 门课 · ${state.sessions.size} 个时段 · ${state.exams.size} 场考试 · ${state.courseTodos.size} 条待办 · ${state.dayOverrides.size} 条调休 · ${state.sessionExceptions.size} 条单次调整）"
                                } else {
                                    "不归档。将清空当前课表、考试、待办、${state.dayOverrides.size} 条调休和 ${state.sessionExceptions.size} 条单次调整。"
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("2. 即将开启的新学期", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                "第1周周一：${targetSettings?.firstWeekMonday.orEmpty()} · 共 ${targetSettings?.totalWeeks ?: 20} 周 · 首节 ${targetPeriods.firstOrNull()?.start.orEmpty()} 开始",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                if (useCsv && csvPreview != null) {
                                    val p = csvPreview!!
                                    val courseCount = p.rows.asSequence().filter { it.isValid }.map { it.courseName.trim() }.distinct().count()
                                    "新课表：来自 CSV（$courseCount 门课 · ${p.validCount} 个时段）"
                                } else {
                                    "新课表：空白课表（切换后可直接从教务同步或手动添加）"
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Text(
                        "你的成绩、GPA、第二课堂与校园活动、校园卡余额与流水、宿舍电费记录以及已保存的本机账号凭据会原样保留。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                errorText?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (!previewStep) {
                Button(
                    enabled = !busy,
                    onClick = {
                        errorText = null
                        val validSettings = buildCandidateSettings() ?: return@Button
                        if (archiveCurrent && archiveName.trim().isBlank()) {
                            errorText = "请填写旧学期的归档名称"
                            return@Button
                        }
                        if (!useCsv) {
                            previewStep = true
                            return@Button
                        }
                        val preview = csvPreview
                        if (preview == null) {
                            errorText = "请先选择一个有效的 CSV 课表文件并完成解析预览"
                            return@Button
                        }
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.Default) {
                                    CsvScheduleCodec.prepareNewSemesterImport(preview, validSettings)
                                }
                                if (useCsv && csvPreview === preview) previewStep = true
                            } catch (invalid: IllegalArgumentException) {
                                if (useCsv && csvPreview === preview) {
                                    errorText = invalid.message ?: "无法导入所选 CSV，请重新选择"
                                }
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("预览切换") }
            } else {
                Button(
                    enabled = !busy,
                    onClick = {
                        val settings = buildCandidateSettings() ?: return@Button
                        busy = true
                        errorText = null
                        scope.launch {
                            val res = viewModel.startNewSemester(
                                archiveCurrent = archiveCurrent,
                                archiveName = archiveName,
                                newSettings = settings,
                                csvPreview = if (useCsv) csvPreview else null
                            )
                            busy = false
                            res.onSuccess {
                                onDismiss()
                                message(if (archiveCurrent) "已归档旧学期并开启新学期" else "已开启新学期")
                            }.onFailure {
                                errorText = it.message ?: "切换新学期失败"
                            }
                        }
                    }
                ) { Text(if (busy) "切换中…" else "确认并切换") }
            }
        },
        dismissButton = {
            Row {
                if (previewStep) {
                    TextButton(enabled = !busy, onClick = { previewStep = false; errorText = null }) { Text("上一步") }
                }
                TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
internal fun ArchivedSemesterViewerDialog(
    archive: ArchivedSemesterEntity,
    payload: ArchivedSemesterPayload,
    onDismiss: () -> Unit,
    onExportIcs: () -> Unit,
    onDelete: () -> Unit,
    message: (String) -> Unit
) {
    var selectedTab by rememberSaveable(archive.id) { mutableIntStateOf(0) } // 0=周课表, 1=课程/考试/待办
    var selectedWeek by rememberSaveable(archive.id) { mutableIntStateOf(1) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showSharePreview by rememberSaveable(archive.id) { mutableStateOf(false) }

    val totalWeeks = payload.settings.totalWeeks.coerceAtLeast(1)
    val safeWeek = selectedWeek.coerceIn(1, totalWeeks)
    val firstMonday = remember(payload.settings.firstWeekMonday) {
        runCatching { LocalDate.parse(payload.settings.firstWeekMonday) }.getOrNull()
    }
    val coursesById = remember(payload.courses) { payload.courses.associateBy { it.id } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "关闭回看") }
                    Column(Modifier.weight(1f)) {
                        Text(archive.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(
                            "只读回看 · 不改动当前课表与提醒",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    TextButton(onClick = onExportIcs) { Text("导出日历") }
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text("按周回看") }
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = { Text("课程(${payload.courses.size})·考试(${payload.exams.size})·待办(${payload.courseTodos.size})") }
                    )
                }

                if (selectedTab == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(enabled = safeWeek > 1, onClick = { selectedWeek = (safeWeek - 1).coerceAtLeast(1) }) {
                            Icon(Icons.Filled.ChevronLeft, contentDescription = "上一周")
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("第 $safeWeek 周 / 共 $totalWeeks 周", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            if (firstMonday != null) {
                                val mon = firstMonday.plusWeeks((safeWeek - 1).toLong())
                                val sun = mon.plusDays(6)
                                Text(
                                    "${mon.monthValue}/${mon.dayOfMonth} – ${sun.monthValue}/${sun.dayOfMonth}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(enabled = safeWeek < totalWeeks, onClick = { selectedWeek = (safeWeek + 1).coerceAtMost(totalWeeks) }) {
                            Icon(Icons.Filled.ChevronRight, contentDescription = "下一周")
                        }
                        if (firstMonday != null) {
                            OutlinedButton(
                                onClick = { showSharePreview = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("分享图片")
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (firstMonday == null) {
                            item {
                                Text("历史学期日期无效，请在「课程·考试·待办」查看。", style = MaterialTheme.typography.bodyMedium)
                            }
                        } else {
                            val monday = firstMonday.plusWeeks((safeWeek - 1).toLong())
                            items((1..7).toList(), key = { it }) { weekday ->
                                val date = monday.plusDays((weekday - 1).toLong())
                                val plan = ScheduleLogic.planForDate(
                                    date = date,
                                    courses = payload.courses,
                                    sessions = payload.sessions,
                                    settings = payload.settings,
                                    dayOverrides = payload.dayOverrides,
                                    sessionExceptions = payload.sessionExceptions
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "${weekdayName(weekday)} · ${date.monthValue}月${date.dayOfMonth}日",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f)
                                            )
                                            when (plan.dayOverride?.type) {
                                                DayOverrideType.SKIP -> Text("放假停课", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                                DayOverrideType.MAKEUP -> Text(
                                                    "补${weekdayName(plan.dayOverride.targetWeekday)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                null -> Unit
                                            }
                                        }
                                        if (plan.occurrences.isEmpty()) {
                                            Text("无排课", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        } else {
                                            plan.occurrences.forEach { occ ->
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Box(
                                                        Modifier
                                                            .size(10.dp)
                                                            .clip(CircleShape)
                                                            .background(courseColor(occ.course.colorIndex))
                                                    )
                                                    Column(Modifier.weight(1f)) {
                                                        Text(occ.course.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                                        val loc = occ.effectiveLocation.ifBlank { "地点未填" }
                                                        val teacher = occ.course.teacher.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                                        Text(
                                                            "第${occ.session.startPeriod}-${occ.session.endPeriod}节 (${occ.start}–${occ.end}) · $loc$teacher",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Text("课程（${payload.courses.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        if (payload.courses.isEmpty()) {
                            item { Text("该学期没有保存课程记录。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(payload.courses, key = { it.id }) { course ->
                                val kindTag = when (course.kind) {
                                    CourseKind.SCHEDULED -> "定时课程"
                                    CourseKind.ONLINE -> "线上通识 · ${course.platform.ifBlank { "平台未填" }}"
                                    CourseKind.ACTIVITY -> "社团活动"
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(course.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        Text(
                                            listOf(kindTag, course.location, course.teacher).filter { it.isNotBlank() }.joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Spacer(Modifier.height(4.dp))
                            Text("考试（${payload.exams.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        if (payload.exams.isEmpty()) {
                            item { Text("暂无归档考试。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(payload.exams, key = { it.id }) { exam ->
                                Text(
                                    "• ${exam.title} · ${exam.date} ${exam.startTime}–${exam.endTime} ${exam.location.ifBlank { "" }}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        item {
                            Spacer(Modifier.height(4.dp))
                            Text("课程待办（${payload.courseTodos.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        if (payload.courseTodos.isEmpty()) {
                            item { Text("暂无归档待办。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(payload.courseTodos, key = { it.id }) { todo ->
                                val courseName = coursesById[todo.courseId]?.name ?: "课程"
                                val doneLabel = if (todo.completed) "[已完成] " else ""
                                val dueLabel = if (todo.dueDate.isNotBlank()) " · 截止 ${todo.dueDate}" else ""
                                Text(
                                    "• $doneLabel$courseName：${todo.title}$dueLabel",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这条历史学期归档？") },
            text = { Text("删除「${archive.name}」后无法恢复，但不会影响你当前的课表和成绩。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }

    if (showSharePreview && firstMonday != null) {
        val snapshot = remember(archive.id, safeWeek, payload) {
            val safeArchiveName = archive.name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim()
                .ifBlank { "历史学期" }
            WeekShareSnapshot(
                title = "${archive.name} · 第 $safeWeek 周课表",
                week = safeWeek,
                totalWeeks = totalWeeks,
                monday = firstMonday.plusWeeks((safeWeek - 1).toLong()),
                settings = payload.settings,
                courses = payload.courses,
                sessions = payload.sessions,
                dayOverrides = payload.dayOverrides,
                sessionExceptions = payload.sessionExceptions,
                exams = payload.exams,
                suggestedFileBaseName = "课间-${safeArchiveName}-第${safeWeek}周课表"
            )
        }
        WeekSharePreviewDialog(
            snapshot = snapshot,
            initialIncludeWeekend = true,
            onDismiss = { showSharePreview = false },
            message = message
        )
    }
}

/** Missing sections would be cleared together by the repository's replace operation. */
internal data class SecondClassRestorePreview(
    val defaultMode: BackupSecondClassRestoreMode,
    val warning: String? = null
)

internal fun BackupImportPreview.secondClassRestorePreview(): SecondClassRestorePreview {
    val missing = buildList {
        if (backup.secondClassConfig == null) {
            add(
                if (localHasSecondClassSummary) "缺少二课配置，覆盖会重置培养方案并清除本机学分汇总。"
                else "缺少二课配置，覆盖会重置本机培养方案。"
            )
        }
        if (backup.secondClassRecords == null) {
            add(
                if (localSecondClassRecordCount > 0) "缺少二课记录，覆盖会清空本机的 $localSecondClassRecordCount 条二课记录。"
                else "缺少二课记录，无法确认备份中的记录数量。"
            )
        }
        if (backup.campusActivities == null) {
            add(
                if (localCampusActivityCount > 0) "缺少校园活动，覆盖会清空本机的 $localCampusActivityCount 项校园活动。"
                else "缺少校园活动，无法确认备份中的活动数量。"
            )
        }
    }
    return SecondClassRestorePreview(
        BackupCodec.defaultSecondClassRestoreMode(backup),
        missing.takeIf { it.size in 1..2 }?.joinToString("\n")
    )
}

@Composable
internal fun BackupImportPreviewDialog(
    preview: BackupImportPreview,
    writing: BackupRestoreState.Writing? = null,
    onDismiss: () -> Unit,
    onConfirm: (BackupArchiveRestoreMode, BackupSecondClassRestoreMode) -> Unit
) {
    val backup = preview.backup
    val backupArchives = backup.archivedSemesters
    val localArchives = preview.localArchivedSemesters
    val backupIds = remember(backupArchives) { backupArchives.map { it.id }.toSet() }
    val localOnlyArchives = remember(localArchives, backupIds) {
        localArchives.filter { it.id !in backupIds }
    }
    var selectedMode by remember(preview) {
        mutableStateOf(
            writing?.archiveMode ?: if (backupArchives.isEmpty()) BackupArchiveRestoreMode.KEEP_LOCAL
            else BackupArchiveRestoreMode.MERGE_BY_ID
        )
    }
    val secondClassPreview = remember(preview) { preview.secondClassRestorePreview() }
    val incomplete = secondClassPreview.warning
    var selectedSecondClassMode by remember(preview) { mutableStateOf(writing?.secondClassMode ?: secondClassPreview.defaultMode) }
    var busy by remember(preview) { mutableStateOf(writing != null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("确认恢复备份？") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "备份格式 v${backup.schemaVersion} · 导出于 ${backup.exportedAt.take(16).replace('T', ' ')}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "第1周 ${backup.settings.firstWeekMonday} · ${backup.settings.totalWeeks}周 · ${backup.courses.size}门课 · ${backup.sessions.size}个时段 · ${backup.exams.size}场考试 · ${backup.courseTodos.size}条待办",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "${backup.grades.size}条成绩 · ${backup.cardRecords.size}条流水 · ${backup.electricityReadings.size}条电费读数",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    "确认后会用上述内容覆盖当前的激活课表、调休、考试、待办、成绩及一卡通记录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (incomplete != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("二课数据不完整", style = MaterialTheme.typography.titleSmall)
                            Text(incomplete, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "本次保留本机全部二课数据和校园活动，跳过备份中的二课部分。其他数据按所选方式恢复。",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                HorizontalDivider()
                Text("历史学期档案处理", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                if (backupArchives.isEmpty()) {
                    Text(
                        if (localArchives.isEmpty()) {
                            "该备份不包含历史学期档案，本机当前也无已归档学期。"
                        } else {
                            "该备份（v${backup.schemaVersion}）不含历史学期；本机现有 ${localArchives.size} 个归档（${localArchives.take(3).joinToString("、") { it.name }}${if (localArchives.size > 3) " 等" else ""}），默认将全部保留。"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (localArchives.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) {
                                    selectedMode = if (selectedMode == BackupArchiveRestoreMode.REPLACE_WITH_BACKUP) {
                                        BackupArchiveRestoreMode.KEEP_LOCAL
                                    } else {
                                        BackupArchiveRestoreMode.REPLACE_WITH_BACKUP
                                    }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = selectedMode == BackupArchiveRestoreMode.REPLACE_WITH_BACKUP,
                                onCheckedChange = { checked ->
                                    selectedMode = if (checked) {
                                        BackupArchiveRestoreMode.REPLACE_WITH_BACKUP
                                    } else {
                                        BackupArchiveRestoreMode.KEEP_LOCAL
                                    }
                                },
                                enabled = !busy
                            )
                            Text(
                                "同时清空本机现有的 ${localArchives.size} 个历史学期（谨慎）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                } else {
                    Text(
                        "备份内包含 ${backupArchives.size} 个历史学期：${backupArchives.take(3).joinToString("、") { it.name }}${if (backupArchives.size > 3) " 等" else ""}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (localOnlyArchives.isNotEmpty()) {
                        Text(
                            "注意：本机另有 ${localOnlyArchives.size} 个备份中未包含的归档（${localOnlyArchives.take(3).joinToString("、") { it.name }}${if (localOnlyArchives.size > 3) " 等" else ""}）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    val options = buildList {
                        add(
                            BackupArchiveRestoreMode.MERGE_BY_ID to
                                "合并保留（默认：保留本机全部历史，并导入/更新备份中的 ${backupArchives.size} 个档案）"
                        )
                        if (localArchives.isNotEmpty()) {
                            add(
                                BackupArchiveRestoreMode.KEEP_LOCAL to
                                    "仅保留本机现有的 ${localArchives.size} 个历史学期（忽略备份档案）"
                            )
                        }
                        add(
                            BackupArchiveRestoreMode.REPLACE_WITH_BACKUP to
                                if (localOnlyArchives.isNotEmpty()) {
                                    "用备份完全替换（将移除本机独有的 ${localOnlyArchives.size} 个档案）"
                                } else {
                                    "用备份里的历史学期替换当前归档"
                                }
                        )
                    }
                    options.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) { selectedMode = mode }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedMode == mode,
                                onClick = { if (!busy) selectedMode = mode }
                            )
                            Text(label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (incomplete == null) {
                    HorizontalDivider()
                    Text("第二课堂与校园活动", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
                if (incomplete == null && secondClassPreview.defaultMode == BackupSecondClassRestoreMode.KEEP_LOCAL) {
                    Text(
                        "该备份（v${backup.schemaVersion}）不含第二课堂数据，本机现有的二课学分、记录和校园活动将默认原样保留。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (incomplete == null) {
                    val backupRecordCount = backup.secondClassRecords?.size ?: 0
                    val backupActivityCount = backup.campusActivities?.size ?: 0
                    val backupHasSummary = backup.secondClassConfig?.summary != null
                    Text(
                        "备份内含：${if (backupHasSummary) "学分汇总快照 · " else ""}${backupRecordCount}条二课记录 · ${backupActivityCount}项校园活动" +
                            if (!backupHasSummary && backupRecordCount == 0 && backupActivityCount == 0) "（明确为空）" else "",
                        style = MaterialTheme.typography.bodySmall
                    )
                    val localSummaryText = "本机现有：${if (preview.localHasSecondClassSummary) "学分汇总快照 · " else ""}${preview.localSecondClassRecordCount}条记录 · ${preview.localCampusActivityCount}项活动"
                    Text(
                        localSummaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    listOf(
                        BackupSecondClassRestoreMode.REPLACE_WITH_BACKUP to "用备份里的第二课堂与活动替换本机数据（默认）",
                        BackupSecondClassRestoreMode.KEEP_LOCAL to "保留本机现有的第二课堂与活动（忽略备份中的二课部分）"
                    ).forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) { selectedSecondClassMode = mode }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedSecondClassMode == mode,
                                onClick = { if (!busy) selectedSecondClassMode = mode }
                            )
                            Text(label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    if (busy) return@Button
                    busy = true
                    onConfirm(selectedMode, selectedSecondClassMode)
                }
            ) { Text(when {
                busy -> "正在恢复…"
                incomplete == null -> "确认恢复"
                else -> "保留本机二课，恢复其他数据"
            }) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("取消") }
        }
    )
}
