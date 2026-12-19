package com.zeder11.kejian.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.zeder11.kejian.data.SampleData
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.logic.DayOverrideChange
import com.zeder11.kejian.logic.ScheduleLogic
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Composable
internal fun ScheduleOverridesDialog(
    state: UiState,
    editors: RootEditors,
    onDismiss: () -> Unit,
    onSaveOverride: suspend (DayOverrideChange) -> Result<Unit>,
    onRestoreSession: suspend (SessionExceptionEntity) -> Result<Unit>
) {
    val scope = rememberCoroutineScope()
    val feedback = remember { SnackbarHostState() }
    fun message(text: String) {
        feedback.currentSnackbarData?.dismiss()
        scope.launch { feedback.showSnackbar(text) }
    }
    val confirmation = editors.active as? ConfirmationDraft<*>
    val busy = editors.active?.progress?.writing == true
    fun canAct() = editors.showOverrides && editors.active == null
    fun dismiss() {
        if (canAct()) onDismiss()
    }
    fun open(day: LocalDate = LocalDate.now(), existing: DayOverrideEntity? = null) {
        if (canAct()) editors.open(OverrideDraft(day, existing, state.settings))
    }
    fun confirm(plan: DayOverrideChange) {
        if (canAct()) editors.open(ConfirmationDraft(plan))
    }
    fun restore(ex: SessionExceptionEntity) {
        if (!canAct()) return
        val request = ConfirmationDraft(ex)
        editors.open(request)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            editors.save(request) { onRestoreSession(ex) }.onSuccess { message("已恢复原课安排") }
        }
    }
    if (confirmation?.target is SessionExceptionEntity && !busy && confirmation.progress.failedDraft != null) {
        LaunchedEffect(confirmation) {
            editors.close(confirmation)
            message("恢复未完成，请核对当前调整后重试")
        }
    }
    val courseMap = remember(state.courses) { state.courses.associateBy { it.id } }
    val sessionMap = remember(state.sessions) { state.sessions.associateBy { it.id } }
    val sortedOverrides = remember(state.dayOverrides) { state.dayOverrides.sortedBy { it.date } }
    val sortedExceptions = remember(state.sessionExceptions) { state.sessionExceptions.sortedBy { it.date } }

    Dialog(
        onDismissRequest = ::dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = ::dismiss, enabled = !busy) { Icon(Icons.Filled.Close, contentDescription = "关闭") }
                    Text("调休与单次调整", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        open()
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
                                    "放假只停当天的课和课前提醒，原课表保留。补课按指定周次和星期排课。考试和单次活动不变。",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(
                                    onClick = { open() },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("添加放假或补课")
                                }
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        runCatching {
                                            DayOverrideChange(SampleData.sit2026FallOverrides(), null, state.settings, sortedOverrides)
                                        }.onSuccess(::confirm).onFailure {
                                            message("校历的补课周次超出本学期，请先核对学期设置")
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("导入 2026秋上应大校历放假调休")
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
                                    open(d, ov)
                                },
                                onDelete = {
                                    confirm(DayOverrideChange(emptyList(), ov, state.settings, sortedOverrides))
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
                                    restore(ex)
                                }
                            )
                        }
                    }

                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
            SnackbarHost(feedback, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }

    if (confirmation != null && confirmation.target is DayOverrideChange) {
        val plan = confirmation.target
        val action = rememberEditorActions({ editors.close(confirmation) }, confirmation.progress, confirmation::currentInput)
        val deleting = plan.rows.isEmpty()
        val whenText = plan.original?.date.orEmpty()
        AlertDialog(
            onDismissRequest = action::requestDismiss,
            title = { Text(if (deleting) "删除 ${whenText} 的调休？" else "导入 2026 秋校历？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (deleting) {
                        Text("删除后当天按原课表安排，保留已有的单次课程调整。")
                    } else {
                        Text("共 ${plan.rows.size} 天放假与调休，按校历教学周补课。")
                        if (state.settings.firstWeekMonday != SampleData.SIT_2026_FALL_FIRST_MONDAY.toString()) {
                            Text("当前学期起始日与该校历不同，请先核对补课周次。", color = MaterialTheme.colorScheme.error)
                        }
                        ReplacementDates(plan)
                    }
                    if (action.failure != null) EditorErrorBanner("未保存，请取消后重新核对日期和当前安排")
                }
            },
            confirmButton = {
                TextButton(enabled = !action.saving, onClick = {
                    action.submit(true) {
                        editors.save(confirmation) { onSaveOverride(plan) }.onSuccess {
                            message(if (deleting) "已取消该日调休" else "已导入 ${plan.rows.size} 条校历安排")
                        }
                    }
                }) { Text(if (deleting) "确认删除" else if (plan.replacements.isEmpty()) "确认导入" else "覆盖并导入") }
            },
            dismissButton = { TextButton(enabled = !action.saving, onClick = action::requestDismiss) { Text("取消") } }
        )
    }

    val draft = editors.active as? OverrideDraft
    if (draft != null) {
        DayOverrideEditorDialog(
            draft = draft,
            courses = state.courses,
            sessions = state.sessions,
            visible = state.dayOverrides,
            onDismiss = { editors.close(draft) },
            onSave = { plan ->
                editors.save(draft) { onSaveOverride(plan) }.onSuccess { message("调休规则已保存") }
            }
        )
    }
}

@Composable
private fun ReplacementDates(plan: DayOverrideChange) {
    if (plan.replacements.isNotEmpty()) {
        Text("以下 ${plan.replacements.size} 天已有安排，继续会替换这些日期的规则和备注。",
            color = MaterialTheme.colorScheme.error)
        Text(plan.replacements.joinToString("、") { it.date })
    }
}

internal class OverrideDraft(
    initialDate: LocalDate,
    val existing: DayOverrideEntity?,
    val settings: SemesterSettings
) : EditorDraft {
    val firstMonday = runCatching { LocalDate.parse(settings.firstWeekMonday) }
        .getOrElse { LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    private val week = ScheduleLogic.teachingWeek(initialDate, firstMonday).coerceIn(1, settings.totalWeeks)
    var type by mutableStateOf(existing?.type ?: DayOverrideType.SKIP)
    var start by mutableStateOf(existing?.date ?: initialDate.toString())
    var end by mutableStateOf("")
    var targetWeek by mutableStateOf((existing?.targetWeek ?: week).toString())
    var targetDay by mutableIntStateOf(existing?.targetWeekday ?: initialDate.dayOfWeek.value)
    var note by mutableStateOf(existing?.note.orEmpty())
    private var linkedDate by mutableStateOf(existing?.targetDate.orEmpty())
    private var linkedWeek by mutableIntStateOf(existing?.targetWeek ?: week)
    // Re-entering the same week (including empty or one-digit intermediate input)
    // must keep the date the user picked, even for historical calendar entries.
    val targetDate: String
        get() {
            val entered = targetWeek.trim().toIntOrNull()
            return if (entered == null || entered == linkedWeek) linkedDate else ""
        }

    fun changeTargetDate(raw: String) {
        linkedDate = raw
        val date = runCatching { LocalDate.parse(editorDate(raw)) }.getOrNull()
        val mapped = date?.let { ScheduleLogic.teachingWeek(it, firstMonday) }
        if (date != null && mapped != null && mapped in 1..settings.totalWeeks) {
            targetWeek = mapped.toString()
            targetDay = date.dayOfWeek.value
        }
        linkedWeek = targetWeek.trim().toIntOrNull() ?: 0
    }

    fun chooseTargetDay(day: Int) {
        if (day != targetDay) {
            targetDay = day
            linkedDate = ""
        }
    }

    override fun currentInput() = DayOverrideInput(
        editingOriginalDate = existing?.date, startDateText = editorDate(start), endDateText = editorDate(end),
        type = type, targetWeek = targetWeek.trim().toIntOrNull() ?: 0, targetWeekday = targetDay,
        targetDateText = editorDate(targetDate), note = note.trim()
    )
    override val progress = EditorProgress(currentInput())
}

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
private fun DayOverrideEditorDialog(
    draft: OverrideDraft,
    courses: List<CourseEntity>,
    sessions: List<SessionEntity>,
    visible: List<DayOverrideEntity>,
    onDismiss: () -> Unit,
    onSave: suspend (DayOverrideChange) -> Result<Unit>
) {
    val settings = draft.settings
    val firstMonday = draft.firstMonday
    val existing = draft.existing
    var type by draft::type
    var startDateText by draft::start
    var endDateText by draft::end
    val targetDateText = draft.targetDate
    var targetWeekText by draft::targetWeek
    val targetWeekday = draft.targetDay
    var note by draft::note
    val editor = rememberEditorActions(onDismiss, draft.progress, draft::currentInput)
    var pending by remember { mutableStateOf<DayOverrideChange?>(null) }
    val saving = editor.saving
    val input = draft.currentInput()
    val resolved = remember(input, settings) { runCatching { input.rowsFor(settings, existing) } }
    val error = editor.failure ?: resolved.exceptionOrNull()?.message?.takeIf { editor.attempted }
    fun commit(plan: DayOverrideChange) {
        editor.submit(true) { onSave(plan) }
    }
    val parsedStart = runCatching { LocalDate.parse(editorDate(startDateText)) }.getOrNull()
    val startCaption = parsedStart?.let { d ->
        val w = ScheduleLogic.teachingWeek(d, firstMonday)
        val wText = if (w in 1..settings.totalWeeks) "第 $w 周" else "教学周范围外"
        "${weekdayName(d.dayOfWeek.value)} · $wText"
    } ?: "格式：2026-10-01"

    val targetWeekNum = targetWeekText.trim().toIntOrNull()
    val previewCount = remember(targetWeekNum, targetWeekday, sessions, courses, settings.totalWeeks) {
        if (targetWeekNum != null && targetWeekNum in 1..settings.totalWeeks) {
            val validIds = courses.map { it.id }.toSet()
            sessions.count { it.courseId in validIds && it.weekday == targetWeekday && ScheduleLogic.occursInWeek(it, targetWeekNum) }
        } else 0
    }

    AlertDialog(
        onDismissRequest = editor::requestDismiss,
        title = { Text(if (existing == null) "添加放假或补课" else "编辑调休规则") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == DayOverrideType.SKIP,
                        enabled = !saving,
                    onClick = { type = DayOverrideType.SKIP },
                        label = { Text("放假停课") }
                    )
                    FilterChip(
                        selected = type == DayOverrideType.MAKEUP,
                        enabled = !saving,
                    onClick = { type = DayOverrideType.MAKEUP },
                        label = { Text("调休补课") }
                    )
                }

                EditorScheduleField(
                    EditorField.DATE, startDateText, { startDateText = it },
                    if (type == DayOverrideType.SKIP && existing == null) "开始日期 *" else "调休日期 *",
                    "2026-10-01", null, !saving, Modifier.fillMaxWidth(), hint = startCaption
                )
                if (type == DayOverrideType.SKIP && existing == null) {
                    EditorScheduleField(
                        EditorField.DATE, endDateText, { endDateText = it },
                        "结束日期（单天留空）", "2026-10-03", null, !saving, Modifier.fillMaxWidth()
                    )
                }
                if (type == DayOverrideType.MAKEUP) {
                    EditorScheduleField(
                        EditorField.DATE, targetDateText, { raw ->
                            draft.changeTargetDate(raw)
                        }, "补哪天的课（选填）", "2026-10-01", null, !saving, Modifier.fillMaxWidth(),
                        hint = "选日期会带出周次和星期，也可在下方直接指定"
                    )

                    Text("套用目标星期与周次", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..7).forEach { day ->
                            FilterChip(
                                selected = targetWeekday == day,
                                enabled = !saving,
                                onClick = { draft.chooseTargetDay(day) },
                                label = { Text(weekdayName(day)) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = targetWeekText,
                        enabled = !saving,
                        onValueChange = { raw -> targetWeekText = normalizeEditorNumber(raw) },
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
                                "仅当天改按第 $targetWeekNum 周 ${weekdayName(targetWeekday)} 上课（共 $previewCount 节）"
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
                    enabled = !saving,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    placeholder = { Text(if (type == DayOverrideType.SKIP) "例如：国庆放假" else "例如：国庆调休补课") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                val rows = resolved.getOrNull()
                if (rows == null) {
                    draft.progress.attempted = true
                } else {
                    val plan = DayOverrideChange(rows, existing, settings, visible)
                    if (plan.replacements.isEmpty()) commit(plan) else pending = plan
                }
            }) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = {
            TextButton(onClick = editor::requestDismiss, enabled = !saving) { Text("取消") }
        }
    )

    pending?.let { plan ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("替换已有调休？") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { ReplacementDates(plan) } },
            confirmButton = {
                TextButton(onClick = {
                    if (pending === plan) {
                        pending = null
                        commit(plan)
                    }
                }) { Text("确认替换") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("返回修改") } }
        )
    }
}
