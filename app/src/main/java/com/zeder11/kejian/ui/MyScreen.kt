package com.zeder11.kejian.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import com.zeder11.kejian.logic.CampusLogic
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import com.zeder11.kejian.BuildConfig
import com.zeder11.kejian.data.AppUpdateChecker
import com.zeder11.kejian.data.BackgroundImageStorage
import com.zeder11.kejian.data.AppearanceSettings
import com.zeder11.kejian.data.BackgroundScope
import com.zeder11.kejian.data.CourseKind
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import com.zeder11.kejian.data.ArchivedSemesterEntity
import com.zeder11.kejian.data.ArchivedSemesterPayload
import com.zeder11.kejian.data.BackupImportPreview
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CsvImportPreview
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.ReminderSettings
import com.zeder11.kejian.data.SampleData
import com.zeder11.kejian.data.fengxianPeriodTimes
import com.zeder11.kejian.data.xuhuiPeriodTimes
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.reminder.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun MyScreen(
    state: UiState,
    viewModel: AppViewModel,
    onCourse: (CourseEntity?) -> Unit,
    onEditExam: (ExamEntity?) -> Unit,
    onManageOverrides: (LocalDate?) -> Unit,
    message: (String) -> Unit,
    openExams: Boolean = false,
    onExamsOpened: () -> Unit = {},
    tabReselect: Int = 0
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    fun openFilePicker(launch: () -> Unit): Boolean {
        val opened = ExternalAppHelper.tryLaunch(launch)
        if (!opened) message("无法打开系统文件选择器，请检查文件管理应用是否可用")
        return opened
    }
    var reminderPermissions by remember(context) { mutableStateOf(readReminderPermissions(context)) }
    DisposableEffect(lifecycleOwner, context, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = readReminderPermissions(context)
                if (updated != reminderPermissions) {
                    reminderPermissions = updated
                    viewModel.refreshReminders()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmSample by remember { mutableStateOf(false) }
    var csvPreview by remember { mutableStateOf<CsvImportPreview?>(null) }
    var startNewSemesterVisible by rememberSaveable { mutableStateOf(false) }
    var viewingArchiveId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingArchiveIcsExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingBackupPreview by remember { mutableStateOf<BackupImportPreview?>(null) }
    val selectedArchive = state.archivedSemesters.firstOrNull { it.id == viewingArchiveId }
    val decoded by produceState<Result<ArchivedSemesterPayload>?>(null, selectedArchive) {
        value = null
        if (selectedArchive != null) {
            value = withContext(Dispatchers.Default) { viewModel.decodeArchivedPayload(selectedArchive.snapshotJson) }
        }
    }
    LaunchedEffect(decoded) {
        if (decoded?.isFailure == true) {
            viewingArchiveId = null
            message("无法读取历史学期，请检查备份是否完整")
        }
    }
    val viewingArchive = selectedArchive?.let { archive ->
        decoded?.getOrNull()?.let { payload -> archive to payload }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val result = viewModel.exportBackup(uri)
            message(if (result.isSuccess) "备份已导出" else "导出失败：${result.exceptionOrNull()?.message}")
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = viewModel.previewBackupImport(uri)
            result.onSuccess { pendingBackupPreview = it }
                .onFailure { message("没有导入：${it.message}") }
        }
    }
    val icsExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        if (uri != null) scope.launch {
            val result = viewModel.exportIcs(uri)
            message(if (result.isSuccess) "日历文件已导出" else "导出失败：${result.exceptionOrNull()?.message}")
        }
    }
    val archiveIcsExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        val exportId = pendingArchiveIcsExportId
        pendingArchiveIcsExportId = null
        if (uri != null) {
            if (exportId.isNullOrBlank()) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                message("导出失败：历史学期已不存在")
            } else {
                scope.launch {
                    val result = viewModel.exportArchivedSemesterIcs(uri, exportId)
                    message(if (result.isSuccess) "历史学期日历文件已导出" else "导出失败：${result.exceptionOrNull()?.message}")
                }
            }
        }
    }
    val csvTemplateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val result = viewModel.exportCsvTemplate(uri)
            message(if (result.isSuccess) "CSV 模板已导出" else "导出失败：${result.exceptionOrNull()?.message}")
        }
    }
    val csvImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = viewModel.previewCsv(uri, replaceAll = false)
            result.onSuccess { csvPreview = it }
                .onFailure { message("无法读取 CSV：${it.message}") }
        }
    }
    val buildType = BuildConfig.BUILD_TYPE.replaceFirstChar { it.uppercaseChar() }

    val listState = rememberTabListState(tabReselect)
    var examsExpanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openExams) {
        if (openExams) {
            examsExpanded = true
            // Fixed cards preceding exams: header, semester, appearance, reminders, overrides.
            listState.scrollToItem(5)
            onExamsOpened()
        }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Eyebrow("LOCAL FIRST", "无需账号 · 离线可用")
            Spacer(Modifier.height(5.dp))
            Text("我的课间", style = MaterialTheme.typography.headlineSmall)
        }
        item {
            SemesterAndPeriodsCard(
                state = state,
                viewModel = viewModel,
                onStartNewSemester = { startNewSemesterVisible = true },
                onViewArchive = { archive -> viewingArchiveId = archive.id },
                message = message
            )
        }
        item { AppearanceCard(state, viewModel, message) }
        item {
            ReminderCard(state, viewModel, reminderPermissions, message) { granted ->
                reminderPermissions = reminderPermissions.copy(canNotify = granted)
            }
        }
        item { ScheduleOverridesCard(state, onManageOverrides) }
        item(key = "exams") {
            ExamsCard(state, onEditExam, examsExpanded) { examsExpanded = it }
        }
        item {
            SettingsCard(title = "全部课程", subtitle = "${state.courses.size} 门课 · ${state.sessions.size} 个上课时间") {
                state.courses.forEachIndexed { index, course ->
                    if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable { onCourse(course) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(course.name, style = MaterialTheme.typography.titleMedium)
                            val courseDesc = when (course.kind) {
                                CourseKind.ONLINE -> listOf(
                                    "线上通识",
                                    course.platform.ifBlank { "平台待填" },
                                    "第${course.startWeek}-${course.endWeek}周"
                                ).joinToString(" · ")
                                CourseKind.ACTIVITY -> listOf(
                                    "社团活动",
                                    course.location.ifBlank { "地点待填" },
                                    course.teacher
                                ).filter { it.isNotBlank() }.joinToString(" · ")
                                CourseKind.SCHEDULED -> listOf(course.location, course.teacher)
                                    .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "未填写地点和教师" }
                            }
                            Text(
                                courseDesc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = "编辑${course.name}")
                    }
                }
                OutlinedButton(onClick = { onCourse(null) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(5.dp))
                    Text("添加课程")
                }
            }
        }
        item {
            var showCsvTools by rememberSaveable { mutableStateOf(false) }
            SettingsCard(title = "数据与备份", subtitle = "备份、导入与导出") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { openFilePicker { exportLauncher.launch("课间备份-${LocalDate.now()}.json") } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.FileDownload, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("导出备份")
                    }
                    OutlinedButton(
                        onClick = {
                            openFilePicker { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.FileUpload, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("恢复备份")
                    }
                }
                OutlinedButton(
                    onClick = { openFilePicker { icsExportLauncher.launch("课间课表-${state.settings.firstWeekMonday}.ics") } },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("导出日历文件") }
                Text(
                    "备份恢复前会完整校验（含历史学期，兼容旧版）；导出的 .ics 日历包含调休与考试，课表改动后需重新导出。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showCsvTools = !showCsvTools }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("从 CSV 表格导入", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "支持先导出模板填写，再预览并批量导入课程",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (showCsvTools) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (showCsvTools) "收起 CSV 导入" else "展开 CSV 导入",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = showCsvTools) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { openFilePicker { csvTemplateLauncher.launch("课间课表模板.csv") } },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.TableChart, contentDescription = null)
                            Spacer(Modifier.width(5.dp))
                            Text("CSV 模板")
                        }
                        OutlinedButton(
                            onClick = {
                                openFilePicker {
                                    csvImportLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "application/octet-stream"))
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.FileUpload, contentDescription = null)
                            Spacer(Modifier.width(5.dp))
                            Text("导入 CSV")
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                if (BuildConfig.DEBUG) {
                    OutlinedButton(onClick = { confirmSample = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("恢复示例课程")
                    }
                }
                TextButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("清空全部课程", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item {
            val updatesEnabled = AppUpdateChecker.isEnabledForBuild()
            val editionSuffix = if (updatesEnabled) "" else " · 自用版"
            Column(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "课间 ${BuildConfig.VERSION_NAME} · $buildType$editionSuffix",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "原生安卓 · 无广告 · 日常数据离线保存于本机。\n支持课前与考前提醒、调休补课、桌面小组件、SIT 教务同步、成绩绩点与校园卡电费管理。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (updatesEnabled) {
                    val checkingUpdate by viewModel.checkingUpdate.collectAsState()
                    val autoCheckUpdateEnabled by viewModel.autoCheckUpdateEnabled.collectAsState()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("启动时每日自动检查更新", modifier = Modifier.weight(1f))
                        Switch(
                            checked = autoCheckUpdateEnabled,
                            onCheckedChange = { viewModel.setAutoCheckUpdateEnabled(it, message) },
                            modifier = Modifier.semantics { contentDescription = "启动时每日自动检查更新" }
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.checkForUpdates(manual = true, onMessage = message) },
                        enabled = !checkingUpdate
                    ) {
                        if (checkingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (checkingUpdate) "正在检查更新…" else "检查更新")
                    }
                    TextButton(onClick = {
                        if (!openAppUpdateUrl(context, AppUpdateChecker.GITHUB_RELEASES_PAGE)) {
                            message("无法打开浏览器，请安装或启用浏览器后重试。")
                        }
                    }) {
                        Text("前往 GitHub Releases")
                    }
                }
            }
        }
    }

    csvPreview?.let { preview ->
        CsvImportDialog(
            initialPreview = preview,
            existingCourses = state.courses,
            existingSessions = state.sessions,
            onDismiss = { csvPreview = null },
            onConfirm = { verified ->
                val result = viewModel.commitCsvImport(verified)
                result.onSuccess { count ->
                    csvPreview = null
                    message("已导入 $count 条上课时间")
                }
                result
            }
        )
    }

    if (startNewSemesterVisible) {
        StartNewSemesterDialog(
            state = state,
            viewModel = viewModel,
            onDismiss = { startNewSemesterVisible = false },
            message = message
        )
    }

    viewingArchive?.let { (archive, payload) ->
        ArchivedSemesterViewerDialog(
            archive = archive,
            payload = payload,
            onDismiss = { viewingArchiveId = null },
            onExportIcs = {
                pendingArchiveIcsExportId = archive.id
                if (!openFilePicker { archiveIcsExportLauncher.launch("课间-${archive.name}.ics") }) {
                    pendingArchiveIcsExportId = null
                }
            },
            onDelete = {
                viewModel.deleteArchivedSemester(archive.id)
                viewingArchiveId = null
                message("已删除历史学期「${archive.name}」")
            },
            message = message
        )
    }

    val restore by viewModel.backupRestore.collectAsState()
    val writing = restore as? BackupRestoreState.Writing
    LaunchedEffect(restore) {
        val done = restore as? BackupRestoreState.Finished ?: return@LaunchedEffect
        pendingBackupPreview = null
        message(done.message)
        viewModel.acknowledgeRestore(done)
    }
    (writing?.preview ?: pendingBackupPreview)?.let { preview ->
        BackupImportPreviewDialog(
            preview = preview,
            writing = writing,
            onDismiss = { pendingBackupPreview = null },
            onConfirm = { mode, secondClassMode ->
                viewModel.startBackupRestore(preview, mode, secondClassMode)
            }
        )
    }

    val reset by viewModel.scheduleReset.collectAsState()
    LaunchedEffect(reset) {
        val done = reset ?: return@LaunchedEffect
        val result = done.result ?: return@LaunchedEffect
        confirmClear = false
        confirmSample = false
        message(when {
            result.isFailure -> "操作未完整执行，请核对当前课表和提醒后再试"
            done.sample -> "已恢复示例课程"
            else -> "全部课程已清空"
        })
        viewModel.acknowledgeReset(done)
    }
    if (confirmClear || confirmSample || reset != null) {
        val sample = reset?.sample ?: confirmSample
        val busy = reset != null
        val dismiss = { if (!busy) { confirmClear = false; confirmSample = false } }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(if (sample) "恢复示例课程？" else "清空全部课程？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (sample) "示例课程将替换现有课表，学期和作息也会恢复为示例设置。"
                        else "将删除本学期全部课程、课程待办和单次调整。考试会保留并解除课程关联。学期、作息和整天调休不变。")
                    Text("此操作无法撤销，建议先导出备份。")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { viewModel.startScheduleReset(sample) }
                ) {
                    Text(
                        when {
                            busy -> "正在处理…"
                            sample -> "替换为示例"
                            else -> "确认清空"
                        },
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = dismiss) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ScheduleOverridesCard(state: UiState, onManageOverrides: (LocalDate?) -> Unit) {
    val sorted = remember(state.dayOverrides) { state.dayOverrides.sortedBy { it.date } }
    SettingsCard(
        title = "调休与放假",
        subtitle = "${state.dayOverrides.size} 条整天调休 · ${state.sessionExceptions.size} 条单次调整"
    ) {
        if (sorted.isEmpty() && state.sessionExceptions.isEmpty()) {
            Text(
                "节假日放假、周末调休补课，或单节课临时停课/换教室，都可以集中在这里设置。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            sorted.take(3).forEachIndexed { idx, ov ->
                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                val desc = when (ov.type) {
                    DayOverrideType.SKIP -> "放假停课${if (ov.note.isNotBlank()) " · ${ov.note}" else ""}"
                    DayOverrideType.MAKEUP -> "按第 ${ov.targetWeek} 周${weekdayName(ov.targetWeekday)}上课${if (ov.note.isNotBlank()) " · ${ov.note}" else ""}"
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(ov.date, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(10.dp))
                    Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
            if (sorted.size > 3) {
                Text("还有 ${sorted.size - 3} 条调休规则…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        OutlinedButton(onClick = { onManageOverrides(null) }, modifier = Modifier.fillMaxWidth()) {
            Text("管理调休与单次调整")
        }
    }
}

@Composable
private fun ExamsCard(
    state: UiState,
    onEditExam: (ExamEntity?) -> Unit,
    expanded: Boolean,
    onExpanded: (Boolean) -> Unit
) {
    val now = rememberScheduleTime()
    val (upcoming, finished) = remember(state.exams, now) { ScheduleLogic.partitionExams(state.exams, now) }
    var showFinished by rememberSaveable { mutableStateOf(false) }
    val display = remember(state.exams, state.pendingExamTitles, now) {
        CampusLogic.pendingExamDisplay(state.exams, state.pendingExamTitles, now)
    }
    val pending = display.pendingTitles
    val subtitle = examCountLabel(upcoming.size, pending.size, finished.size) +
        if (display.reviewTitles.isNotEmpty()) " · 有待核对项" else ""

    SettingsCard(
        title = "考试倒计时", subtitle = subtitle,
        expandedOverride = expanded, onExpanded = onExpanded
    ) {
        PendingExamNotice(display.reviewTitles)
        if (upcoming.isEmpty() && pending.isEmpty() && finished.isEmpty()) {
            Text(
                "记录考试日期、时间与考场座位，会在今日页显示倒计时，并在考前发送本地通知。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            upcoming.forEachIndexed { index, exam ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                val date = runCatching { LocalDate.parse(exam.date) }.getOrNull()
                val start = runCatching { LocalTime.parse(exam.startTime) }.getOrNull()
                val end = runCatching { LocalTime.parse(exam.endTime) }.getOrNull()
                val badge = if (date != null && start != null && end != null) {
                    formatExamCountdown(date, start, end, now)
                } else {
                    exam.date
                }
                Row(
                    Modifier.fillMaxWidth().clickable { onEditExam(exam) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(courseColor(exam.colorIndex)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(exam.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${exam.date} ${exam.startTime}–${exam.endTime} · ${exam.location.ifBlank { "考场待填写" }}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (pending.isNotEmpty()) {
                Text("待定 · 上次完整同步，公布时间后请重新同步", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            pending.forEachIndexed { index, title ->
                if (upcoming.isNotEmpty() || index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                PendingExamRow(title)
            }

            if (finished.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showFinished = !showFinished }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "已考完（${finished.size}）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (showFinished) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (showFinished) "收起已考完列表" else "展开已考完列表",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (showFinished) {
                    finished.forEachIndexed { index, exam ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            Modifier.fillMaxWidth().clickable { onEditExam(exam) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(exam.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "${exam.date} ${exam.startTime}–${exam.endTime} · ${exam.location.ifBlank { "考场待填写" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text("已结束", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        OutlinedButton(onClick = { onEditExam(null) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(5.dp))
            Text("添加考试")
        }
    }
}

private enum class PendingNotificationAction { ENABLE_CLASS, ENABLE_EXAM }

private data class ReminderPermissions(val canNotify: Boolean, val canUseExactAlarms: Boolean, val batteryUnrestricted: Boolean)

private fun readReminderPermissions(context: Context) = ReminderPermissions(
    canNotify = ReminderScheduler.canPostNotifications(context),
    canUseExactAlarms = ReminderScheduler.canScheduleExactAlarms(context),
    batteryUnrestricted = ReminderScheduler.isIgnoringBatteryOptimizations(context)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderCard(
    state: UiState,
    viewModel: AppViewModel,
    permissions: ReminderPermissions,
    message: (String) -> Unit,
    onNotificationPermissionChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (hasNotificationPermission, hasExactAlarm, isBatteryUnrestricted) = permissions
    var pendingAction by rememberSaveable { mutableStateOf<PendingNotificationAction?>(null) }
    fun saveReminder(success: String? = null, change: (ReminderSettings) -> ReminderSettings) {
        scope.launch {
            viewModel.updateReminderSettings(change)
                .onSuccess { if (success != null) message(success) }
                .onFailure { message("提醒设置未能保存，请重试") }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val canNotify = granted || ReminderScheduler.canPostNotifications(context)
        onNotificationPermissionChanged(canNotify)
        val action = pendingAction
        pendingAction = null
        if (canNotify) {
            when (action) {
                PendingNotificationAction.ENABLE_CLASS -> saveReminder("已开启课前提醒") { it.copy(enabled = true) }
                PendingNotificationAction.ENABLE_EXAM -> saveReminder("已开启考试提醒") { it.copy(examReminderEnabled = true) }
                null -> viewModel.refreshReminders()
            }
        } else {
            message("需要通知权限才能发送提醒")
        }
    }

    fun requestNotificationPermission(action: PendingNotificationAction) {
        pendingAction = action
        if (!ExternalAppHelper.tryLaunch { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
            pendingAction = null
            message("无法弹出通知授权，请在系统设置中允许通知")
        }
    }

    val current = state.reminderSettings
    val anyReminderEnabled = current.enabled ||
        (current.examReminderEnabled && state.exams.isNotEmpty()) ||
        current.ongoingClassNotification ||
        current.weeklyOnlineReminderEnabled ||
        state.campusActivities.any { it.reminderEnabled || it.remindEvaluate }
    val notificationsBlocked = !hasNotificationPermission && (anyReminderEnabled || current.examReminderEnabled)
    val reminderSubtitle = if (notificationsBlocked) "通知未开，无法提醒" else buildString {
        append(if (current.enabled) "课前提前${current.minutesBefore}分钟" else "课前已关")
        append(" · ")
        append(if (current.examReminderEnabled) "考试已开" else "考试已关")
        if (current.activityReminderEnabled) append(" · 含社团")
        if (anyReminderEnabled && current.alarmClockMode && hasExactAlarm) append(" · 强提醒")
    }

    SettingsCard(title = "上课与考试提醒", subtitle = reminderSubtitle) {
        val nextClassAt = state.nextReminder?.triggerAt
        val nextExamAt = state.nextExamReminder?.triggerAt
        if (hasNotificationPermission && (nextClassAt != null || nextExamAt != null)) {
            val owner = LocalLifecycleOwner.current
            LaunchedEffect(owner, viewModel, nextClassAt, nextExamAt) {
                owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    // Only the preview expires. AlarmManager already holds the following reminders.
                    while (true) {
                        val remaining = ScheduleLogic.reminderPreviewDelayMillis(
                            LocalDateTime.now(), nextClassAt, nextExamAt
                        ) ?: return@repeatOnLifecycle
                        if (remaining == 0L) break
                        delay(remaining)
                    }
                    viewModel.refreshReminderPreview()
                }
            }
        }

        if (notificationsBlocked) {
            TextButton(onClick = {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                }
                if (!ExternalAppHelper.openSettings(context, intent)) {
                    message("无法打开设置，请在系统应用设置中允许通知")
                }
            }) { Text("去系统开启通知") }
        }

        // 1. 上课提醒
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("启用课前本地通知", style = MaterialTheme.typography.titleMedium)
                val statusText = when {
                    !current.enabled -> "默认关闭，开启后仅在本地计算下一节"
                    !hasNotificationPermission -> "通知权限未开启，请先授权"
                    state.nextReminder != null -> {
                        val ev = state.nextReminder
                        val timeFmt = ev.triggerAt.format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
                        "下次上课提醒：$timeFmt · ${ev.course.name}"
                    }
                    else -> "当前学期内暂无待提醒课程"
                }
                Text(statusText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = current.enabled,
                modifier = Modifier.semantics { contentDescription = "启用课前本地通知" },
                onCheckedChange = { checked ->
                    if (!checked) {
                        saveReminder("已关闭课前提醒") { it.copy(enabled = false) }
                    } else if (ReminderScheduler.canPostNotifications(context)) {
                        onNotificationPermissionChanged(true)
                        saveReminder("已开启课前提醒") { it.copy(enabled = true) }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        requestNotificationPermission(PendingNotificationAction.ENABLE_CLASS)
                    } else {
                        message("请在系统设置中允许通知")
                    }
                }
            )
        }

        Text("课前提前时间", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(5, 10, 15, 30).forEach { mins ->
                FilterChip(
                    selected = current.minutesBefore == mins,
                    onClick = { saveReminder { it.copy(minutesBefore = mins) } },
                    label = { Text("$mins 分钟") }
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

        // 2. 考试提醒
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("启用考试提醒", style = MaterialTheme.typography.titleMedium)
                val examStatus = when {
                    !current.examReminderEnabled -> "已关闭考前通知"
                    !hasNotificationPermission && state.exams.isNotEmpty() -> "通知权限未开启，请先授权"
                    state.nextExamReminder != null -> {
                        val ev = state.nextExamReminder
                        val timeFmt = ev.triggerAt.format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
                        "下次考试提醒：$timeFmt · ${ev.exam.title}"
                    }
                    else -> "暂无待提醒考试"
                }
                Text(examStatus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = current.examReminderEnabled,
                modifier = Modifier.semantics { contentDescription = "启用考试提醒" },
                onCheckedChange = { checked ->
                    if (!checked) {
                        saveReminder("已关闭考试提醒") { it.copy(examReminderEnabled = false) }
                    } else if (ReminderScheduler.canPostNotifications(context)) {
                        onNotificationPermissionChanged(true)
                        saveReminder("已开启考试提醒") { it.copy(examReminderEnabled = true) }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        requestNotificationPermission(PendingNotificationAction.ENABLE_EXAM)
                    } else {
                        message("请在系统设置中允许通知")
                    }
                }
            )
        }

        if (current.examReminderEnabled) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = current.examDayBeforeEnabled,
                    onClick = {
                        saveReminder { it.copy(examDayBeforeEnabled = !it.examDayBeforeEnabled) }
                    },
                    label = { Text("考前1天 19:00") }
                )
                listOf(30, 60, 120).forEach { mins ->
                    FilterChip(
                        selected = current.examMinutesBefore == mins,
                        onClick = {
                            saveReminder { it.copy(examMinutesBefore = mins) }
                        },
                        label = { Text("考前 $mins 分钟") }
                    )
                }
            }
        }

        var showMoreOptions by rememberSaveable { mutableStateOf(false) }
        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showMoreOptions = !showMoreOptions }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("更多提醒选项", style = MaterialTheme.typography.titleMedium)
                Text(
                    "课中进度通知 · 线上通识提醒 · 社团提醒 · 强提醒闹钟",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (showMoreOptions) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (showMoreOptions) "收起更多提醒选项" else "展开更多提醒选项",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AnimatedVisibility(visible = showMoreOptions) {
            Column(
                modifier = Modifier.padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("课堂实时进度与下节预告", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "上课时静默显示下课倒计时、课堂进度条及下一节课预告",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = current.ongoingClassNotification,
                        modifier = Modifier.semantics { contentDescription = "课堂实时进度与下节预告" },
                        onCheckedChange = { checked ->
                            saveReminder(if (checked) "已开启课堂实时进度通知" else "已关闭课堂实时进度通知") { it.copy(ongoingClassNotification = checked) }
                        }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("线上通识课每周防忘提醒", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "每周三、周日晚 20:00 推送本周进行中线上通识课提醒",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = current.weeklyOnlineReminderEnabled,
                        modifier = Modifier.semantics { contentDescription = "线上通识课每周防忘提醒" },
                        onCheckedChange = { checked ->
                            saveReminder(if (checked) "已开启线上课每周提醒" else "已关闭线上课每周提醒") { it.copy(weeklyOnlineReminderEnabled = checked) }
                        }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("社团 / 活动课前提醒", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "关闭后仅正课触发课前震动与实况胶囊，社团活动仅在课表与今日页展示",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = current.activityReminderEnabled,
                        modifier = Modifier.semantics { contentDescription = "社团 / 活动课前提醒" },
                        onCheckedChange = { checked ->
                            saveReminder(if (checked) "已开启社团活动提醒" else "已关闭社团活动提醒") { it.copy(activityReminderEnabled = checked) }
                        }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("强提醒闹钟通道（抗省电拦截）", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "改用系统闹钟级通道触发课前与考试提醒，锁屏/后台更稳；开启后状态栏会显示系统小闹钟图标",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = current.alarmClockMode,
                        modifier = Modifier.semantics { contentDescription = "强提醒闹钟通道" },
                        onCheckedChange = { checked ->
                            saveReminder(if (checked) "已开启强提醒闹钟通道" else "已关闭强提醒闹钟通道") { it.copy(alarmClockMode = checked) }
                        }
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("HyperOS 焦点通知 / 超级岛（实验）", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "附加 miui.focus.param (param_v2) 倒计时胶囊协议；未命中官方白名单时自动回退标准实况倒计时通知",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = current.xiaomiFocusEnabled,
                        modifier = Modifier.semantics { contentDescription = "HyperOS 焦点通知" },
                        onCheckedChange = { checked ->
                            saveReminder(if (checked) "已开启 HyperOS 焦点通知协议" else "已关闭 HyperOS 焦点通知协议") { it.copy(xiaomiFocusEnabled = checked) }
                        }
                    )
                }
            }
        }

        if (anyReminderEnabled && hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasExactAlarm) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "未授予精确闹钟权限，通知时间可能略有延迟",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    if (!ExternalAppHelper.openSettings(context, intent)) {
                        message("无法打开设置，请在系统应用设置中允许精确闹钟")
                    }
                }) { Text("去授权") }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

        // 后台送达体检与 10 秒锁屏实测
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("后台送达体检（小米 / HyperOS）", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val checks = listOf(
                    "通知权限" to hasNotificationPermission,
                    "精确闹钟" to hasExactAlarm,
                    "省电无限制" to isBatteryUnrestricted,
                    "强提醒通道" to current.alarmClockMode
                )
                checks.forEach { (label, ok) ->
                    Surface(
                        color = if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${if (ok) "✓" else "·"} $label",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            Text(
                when {
                    !hasNotificationPermission -> "请先允许通知。授权后会按设置预排未来 14 天闹钟。"
                    !anyReminderEnabled -> "开启提醒后，会按设置预排未来 14 天闹钟。"
                    isBatteryUnrestricted -> "按设置预排未来 14 天闹钟，可用下方测试检查锁屏送达。"
                    else -> "按设置预排未来 14 天闹钟。如锁屏收不到提醒，请把省电策略设为「无限制」并允许自启动。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val autostartButtonLabel = if (ReminderScheduler.isXiaomiOrHyperOs()) "去开自启动" else "应用详情"
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(onClick = {
                    val ok = ReminderScheduler.scheduleDelayedTestReminder(
                        context = context,
                        delaySeconds = 10,
                        useAlarmClock = current.alarmClockMode,
                        xiaomiFocusEnabled = current.xiaomiFocusEnabled
                    )
                    if (ok) {
                        message("已预约 10 秒后后台测试，请立刻退回桌面或锁屏观察是否弹出")
                    } else {
                        message("请先开启通知权限后再测试")
                    }
                }) { Text("10 秒后台测试") }
                if (!isBatteryUnrestricted) {
                    OutlinedButton(onClick = {
                        if (!ReminderScheduler.openBatterySettings(context)) {
                            message("未能打开电池设置，请在系统设置中手动设为无限制")
                        }
                    }) { Text("去设省电无限制") }
                }
                OutlinedButton(onClick = {
                    if (!ReminderScheduler.openAutostartSettings(context)) {
                        message("未能打开自启动设置，请在系统安全中心手动开启")
                    }
                }) { Text(autostartButtonLabel) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceCard(state: UiState, viewModel: AppViewModel, message: (String) -> Unit) {
    val appearance = state.appearanceSettings
    val scope = rememberCoroutineScope()
    fun update(success: String? = null, change: (AppearanceSettings) -> AppearanceSettings) {
        scope.launch {
            viewModel.updateAppearance(change)
                .onSuccess { success?.let(message) }
                .onFailure { message("外观设置未能保存，请重试") }
        }
    }
    val pickMediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = viewModel.importCustomBackground(uri)
                message(if (res.isSuccess) "自定义背景已启用" else res.exceptionOrNull()?.message ?: "图片导入失败")
            }
        }
    }
    fun chooseBackground() {
        val opened = ExternalAppHelper.tryLaunch {
            pickMediaLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        if (!opened) message("无法打开系统照片选择器，请检查相册或文件管理应用是否可用")
    }
    val previewBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = appearance.backgroundImagePath
    ) {
        value = if (appearance.backgroundImagePath.isNotBlank()) {
            withContext(Dispatchers.IO) {
                BackgroundImageStorage.loadBackgroundBitmap(appearance.backgroundImagePath, maxDim = 400)?.asImageBitmap()
            }
        } else {
            null
        }
    }

    val scopeLabel = if (appearance.backgroundScope == BackgroundScope.ALL_TABS) "全应用四页" else "仅课表与今日"
    val appearanceSubtitle = when {
        appearance.customBackgroundEnabled && previewBitmap != null -> "已启用（$scopeLabel）"
        previewBitmap != null -> "已选图片（未启用）"
        else -> "默认纯色 · 点击选择背景图"
    }

    SettingsCard(title = "外观与背景", subtitle = appearanceSubtitle) {
        var dim by remember(appearance.backgroundDimAlpha) {
            mutableFloatStateOf(appearance.backgroundDimAlpha.coerceIn(0.15f, 0.85f))
        }
        var opacity by remember(appearance.cardAlpha) {
            mutableFloatStateOf(appearance.cardAlpha.coerceIn(0.65f, 1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("启用自定义背景", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (previewBitmap != null) "可随时切换开启或关闭，照片仅保存在本机私有目录" else "开启后可从相册选取一张照片作为背景",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = appearance.customBackgroundEnabled && previewBitmap != null,
                modifier = Modifier.semantics { contentDescription = "启用自定义背景" },
                onCheckedChange = { checked ->
                    if (checked && previewBitmap == null) {
                        chooseBackground()
                    } else {
                        update(if (checked) "已开启自定义背景" else "已切回默认纯色背景") {
                            it.copy(customBackgroundEnabled = checked)
                        }
                    }
                }
            )
        }

        val currentPreview = previewBitmap
        if (currentPreview != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                Image(
                    bitmap = currentPreview,
                    contentDescription = "背景预览",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = dim))
                )
                Text(
                    if (appearance.customBackgroundEnabled) "当前背景效果预览" else "背景图已保留（当前未启用）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.Center)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = opacity), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { chooseBackground() },
                modifier = Modifier.weight(1f)
            ) {
                Text(if (currentPreview == null) "从相册选择背景图" else "更换图片")
            }
            if (currentPreview != null) {
                TextButton(
                    onClick = {
                        scope.launch {
                            viewModel.clearCustomBackground()
                                .onSuccess { message("已清除自定义背景") }
                                .onFailure { message("未能清除背景，请重试") }
                        }
                    }
                ) {
                    Text("清除背景", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (currentPreview != null) {
            Text("生效页面", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = appearance.backgroundScope == BackgroundScope.ALL_TABS,
                    onClick = {
                        update { it.copy(backgroundScope = BackgroundScope.ALL_TABS) }
                    },
                    label = { Text("全应用四页") }
                )
                FilterChip(
                    selected = appearance.backgroundScope == BackgroundScope.SCHEDULE_AND_TODAY,
                    onClick = {
                        update { it.copy(backgroundScope = BackgroundScope.SCHEDULE_AND_TODAY) }
                    },
                    label = { Text("仅课表与今日") }
                )
            }

            Column {
                Text(
                    "背景遮罩深浅（${(dim * 100).toInt()}%）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = dim,
                    onValueChange = { dim = it },
                    onValueChangeFinished = {
                        val committed = dim
                        if (committed != appearance.backgroundDimAlpha) update { it.copy(backgroundDimAlpha = committed) }
                    },
                    valueRange = 0.15f..0.85f
                )
            }

            Column {
                Text(
                    "卡片不透明度（${(opacity * 100).toInt()}%）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = opacity,
                    onValueChange = { opacity = it },
                    onValueChangeFinished = {
                        val committed = opacity
                        if (committed != appearance.cardAlpha) update { it.copy(cardAlpha = committed) }
                    },
                    valueRange = 0.65f..1.0f
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
        Text("周课表显示选项", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("课块显示任课教师", style = MaterialTheme.typography.titleMedium)
                Text(
                    "在空间充足的周课表课块中展示教师姓名",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = appearance.showWeekTeacher,
                modifier = Modifier.semantics { contentDescription = "课块显示任课教师" },
                onCheckedChange = { checked ->
                    update { it.copy(showWeekTeacher = checked) }
                }
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("淡色显示非本周课程", style = MaterialTheme.typography.titleMedium)
                Text(
                    "在空白时段淡色标出其它教学周课程，方便对照单双周",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = appearance.showNonCurrentWeekCourses,
                modifier = Modifier.semantics { contentDescription = "淡色显示非本周课程" },
                onCheckedChange = { checked ->
                    update { it.copy(showNonCurrentWeekCourses = checked) }
                }
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
        Text(
            "桌面小组件外观（今日焦点 / 今日清单 / 本周课表）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column {
            var widgetAlphaDraft by remember(appearance.widgetBackgroundAlpha) {
                mutableFloatStateOf(appearance.widgetBackgroundAlpha)
            }
            Text(
                "小组件背景不透明度（${(widgetAlphaDraft * 100).toInt()}%）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = widgetAlphaDraft,
                onValueChange = { alpha -> widgetAlphaDraft = alpha },
                onValueChangeFinished = {
                    val committed = widgetAlphaDraft
                    if (committed != appearance.widgetBackgroundAlpha) {
                        update { it.copy(widgetBackgroundAlpha = committed) }
                    }
                },
                valueRange = 0.45f..1.0f
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("小组件跟随系统动态取色", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Android 12+ 使用壁纸 Material You 动态配色渲染小组件",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = appearance.widgetUseDynamicColor,
                    modifier = Modifier.semantics { contentDescription = "小组件跟随系统动态取色" },
                    onCheckedChange = { checked ->
                        update(if (checked) "已开启小组件系统动态取色" else "已切回课间默认小组件配色") {
                            it.copy(widgetUseDynamicColor = checked)
                        }
                    }
                )
            }
        }
    }
}

private val periodDraftSaver = listSaver<List<PeriodTime>, String>(
    save = { periods -> periods.flatMap { listOf(it.start, it.end) } },
    restore = { values -> values.chunked(2).mapIndexed { i, pair -> PeriodTime(i + 1, pair[0], pair[1]) } }
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SemesterAndPeriodsCard(
    state: UiState,
    viewModel: AppViewModel,
    onStartNewSemester: () -> Unit,
    onViewArchive: (ArchivedSemesterEntity) -> Unit,
    message: (String) -> Unit
) {
    val settings = state.settings
    var monday by key(settings.firstWeekMonday, settings.totalWeeks) { rememberSaveable { mutableStateOf(settings.firstWeekMonday) } }
    var weeks by key(settings.firstWeekMonday, settings.totalWeeks) { rememberSaveable { mutableStateOf(settings.totalWeeks.toString()) } }
    // Saving the semester's dates must not discard the independent hours draft.
    var periods by key(settings.periods) {
        rememberSaveable(stateSaver = periodDraftSaver) { mutableStateOf(settings.periods) }
    }
    var showManualAdjust by rememberSaveable { mutableStateOf(false) }
    var editPeriodsExpanded by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sitMonday = SampleData.SIT_2026_FALL_FIRST_MONDAY.toString()
    val fengxianPreset = remember { fengxianPeriodTimes() }
    val xuhuiPreset = remember { xuhuiPeriodTimes() }
    val currentStart = state.settings.periods.firstOrNull()?.start.orEmpty()

    SettingsCard(
        title = "学期与作息",
        subtitle = "第1周 ${state.settings.firstWeekMonday} · 共 ${state.settings.totalWeeks} 周 · ${state.settings.periods.size} 节(${currentStart}起)"
    ) {
        OutlinedButton(
            onClick = onStartNewSemester,
            modifier = Modifier.fillMaxWidth()
        ) { Text("开启新学期（归档旧课表并切换）") }

        if (state.archivedSemesters.isNotEmpty()) {
            HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
            Text(
                "已归档历史学期（${state.archivedSemesters.size}）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            state.archivedSemesters.forEach { archive ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(archive.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "第1周 ${archive.firstWeekMonday} · ${archive.totalWeeks}周 · ${archive.courseCount}门课",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { onViewArchive(archive) }) { Text("回看旧学期") }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showManualAdjust = !showManualAdjust }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("调整当前日期与作息", style = MaterialTheme.typography.titleMedium)
                Text(
                    "第一周周一、总周数、奉贤/徐汇作息预设与每节时间",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (showManualAdjust) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (showManualAdjust) "收起当前日期与作息" else "展开当前日期与作息",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        AnimatedVisibility(visible = showManualAdjust) {
            Column(
                modifier = Modifier.padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = editorDate(monday) == sitMonday,
                        onClick = {
                            scope.launch {
                                val safeWeeks = maxOf(weeks.trim().toIntOrNull() ?: settings.totalWeeks, 19)
                                val result = viewModel.saveSemester(sitMonday, safeWeeks)
                                message(if (result.isSuccess) "已切换为 2026秋上应大第1周（$sitMonday）" else result.exceptionOrNull()?.message ?: "切换失败")
                            }
                        },
                        label = { Text("2026秋上应大(9月14)") }
                    )
                }
                EditorScheduleField(
                    EditorField.DATE, monday, { monday = it }, "第一周周一", "2026-09-14",
                    error = null, enabled = true, modifier = Modifier.fillMaxWidth(),
                    hint = "选择校历第 1 周的周一"
                )
                OutlinedTextField(
                    value = weeks,
                    onValueChange = { weeks = normalizeEditorNumber(it) },
                    label = { Text("学期总周数") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(onClick = {
                    scope.launch {
                        val result = viewModel.saveSemester(editorDate(monday), weeks.trim().toIntOrNull() ?: 0)
                        message(if (result.isSuccess) "学期设置已保存" else result.exceptionOrNull()?.message ?: "保存失败")
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("保存学期设置") }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text(
                    "作息时间（${periods.size} 节 · 当前 $currentStart 开始）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = periods == fengxianPreset,
                        onClick = {
                            scope.launch {
                                val maxUsed = state.sessions.maxOfOrNull { it.endPeriod } ?: 0
                                val target = if (maxUsed >= 12) fengxianPreset + PeriodTime(12, "20:30", "21:15") else fengxianPreset
                                val result = viewModel.savePeriods(target)
                                message(if (result.isSuccess) "已套用奉贤校区作息（08:20起 · 第8节16:30下课）" else result.exceptionOrNull()?.message ?: "切换失败")
                            }
                        },
                        label = { Text("奉贤作息(08:20)") }
                    )
                    FilterChip(
                        selected = periods == xuhuiPreset,
                        onClick = {
                            scope.launch {
                                val maxUsed = state.sessions.maxOfOrNull { it.endPeriod } ?: 0
                                val target = if (maxUsed >= 12) xuhuiPreset + PeriodTime(12, "20:30", "21:15") else xuhuiPreset
                                val result = viewModel.savePeriods(target)
                                message(if (result.isSuccess) "已套用徐汇校区作息（08:00起 · 第8节16:30下课）" else result.exceptionOrNull()?.message ?: "切换失败")
                            }
                        },
                        label = { Text("徐汇作息(08:00)") }
                    )
                }
                TextButton(onClick = { editPeriodsExpanded = !editPeriodsExpanded }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (editPeriodsExpanded) "收起作息编辑" else "编辑每节时间")
                }
                if (editPeriodsExpanded) {
                    val normalized = remember(periods) {
                        periods.map { it.copy(start = editorTime(it.start), end = editorTime(it.end)) }
                    }
                    periods.forEachIndexed { index, period ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(22.dp))
                            OutlinedTextField(
                                value = period.start,
                                onValueChange = { raw -> periods = periods.mapIndexed { i, p -> if (i == index) p.copy(start = raw) else p } },
                                label = { Text("开始") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = period.end,
                                onValueChange = { raw -> periods = periods.mapIndexed { i, p -> if (i == index) p.copy(end = raw) else p } },
                                label = { Text("结束") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = periods.size > 1,
                            onClick = { periods = periods.dropLast(1) },
                            modifier = Modifier.weight(1f)
                        ) { Text("删最后一节") }
                        val nextSuggested = ScheduleLogic.suggestNextPeriodTime(normalized)
                        OutlinedButton(
                            enabled = periods.size < 20 && nextSuggested != null,
                            onClick = { nextSuggested?.let { periods = periods + it } },
                            modifier = Modifier.weight(1f)
                        ) { Text("加一节") }
                    }
                    Button(onClick = {
                        scope.launch {
                            val result = viewModel.savePeriods(normalized)
                            message(if (result.isSuccess) "作息时间已保存" else result.exceptionOrNull()?.message ?: "保存失败")
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("保存作息时间") }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    collapsible: Boolean = true,
    initiallyExpanded: Boolean = false,
    expandedOverride: Boolean? = null,
    onExpanded: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit
) {
    var localExpanded by rememberSaveable(title, collapsible, initiallyExpanded) {
        mutableStateOf(!collapsible || initiallyExpanded)
    }
    val expanded = expandedOverride ?: localExpanded
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(17.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (collapsible) {
                            Modifier.clickable { if (onExpanded != null) onExpanded(!expanded) else localExpanded = !expanded }
                        } else {
                            Modifier
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (collapsible) {
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "收起$title" else "展开$title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (collapsible) {
                AnimatedVisibility(visible = expanded) {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        content()
                    }
                }
            } else {
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    content()
                }
            }
        }
    }
}
