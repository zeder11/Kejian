package com.zeder11.kejian.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.SecondClassCategory
import com.zeder11.kejian.data.SecondClassRecordEntity
import com.zeder11.kejian.data.SecondClassRecordStatus
import com.zeder11.kejian.data.SecondClassRubric
import com.zeder11.kejian.data.SecondClassTemplateId
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.data.defaultSecondClassRubric
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassCategoryProgress
import com.zeder11.kejian.logic.SecondClassDashboardState
import com.zeder11.kejian.logic.SecondClassLogic

internal fun LazyListScope.secondClassSection(
    state: UiState,
    dashboard: SecondClassDashboardState,
    showingRecords: Boolean,
    onShowRecords: (Boolean) -> Unit,
    expandedCategories: Set<SecondClassCategory>,
    onToggleCategory: (SecondClassCategory) -> Unit,
    onOpenXgSyncAll: () -> Unit,
    onOpenRubricSettings: () -> Unit,
    onEditRecord: (SecondClassRecordEntity?) -> Unit,
    onEditActivity: (CampusActivityEntity?) -> Unit
) {
    // 1. Hero Summary Card
    item(key = "sc_hero") {
        val cardAlpha = LocalCardAlpha.current
        val totalProgress = if (dashboard.totalTargetScaled > 0 && dashboard.schoolEffectiveCreditsScaled != null) {
            (dashboard.schoolEffectiveCreditsScaled.toFloat() / dashboard.totalTargetScaled.toFloat()).coerceIn(0f, 1f)
        } else 0f
        val shortTemplateLabel = when (dashboard.rubric.templateId) {
            SecondClassTemplateId.SIT_2024_FOUR_CATEGORIES -> "2024级方案"
            SecondClassTemplateId.SIT_2019_FLEXIBLE -> "2019级方案"
            SecondClassTemplateId.CUSTOM -> "自定义方案"
        }
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = cardAlpha),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "第二课堂",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            shortTemplateLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                        )
                    }
                    IconButton(onClick = onOpenRubricSettings) {
                        Icon(
                            Icons.Filled.Tune,
                            contentDescription = "培养方案设置",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        SecondClassLogic.formatCredits(dashboard.schoolEffectiveCreditsScaled),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        "/ ${SecondClassLogic.formatCredits(dashboard.totalTargetScaled)} 学分",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
                LinearProgressIndicator(
                    progress = { totalProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f)
                )
                val metaParts = buildList {
                    add("原始 ${SecondClassLogic.formatCredits(dashboard.schoolRawScoreScaled)}")
                    if (dashboard.totalEstimatedScaled > 0) {
                        add("估算 +${SecondClassLogic.formatCredits(dashboard.totalEstimatedScaled)}")
                    }
                    if (dashboard.hasSchoolSummary && dashboard.syncedAt.length >= 16) {
                        add(dashboard.syncedAt.substring(5, 16).replace('T', ' '))
                    }
                }.joinToString(" · ")
                Text(
                    metaParts,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
                Button(
                    onClick = onOpenXgSyncAll,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("一键同步")
                }
            }
        }
    }

    // 2. Cohesive Four-Category Progress Card (all 4 categories inside one clean Surface, zero red clutter)
    item(key = "sc_categories") {
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(
                    "四育学分进度",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                dashboard.categories.forEachIndexed { idx, cat ->
                    if (idx > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        )
                    }
                    SecondClassCategoryRow(
                        progress = cat,
                        expanded = cat.rule.category in expandedCategories,
                        onToggle = { onToggleCategory(cat.rule.category) }
                    )
                }
            }
        }
    }

    item(key = "sc_bottom_tabs") {
        SecondClassListHeader(state, showingRecords, onShowRecords) {
            if (showingRecords) onEditRecord(null) else onEditActivity(null)
        }
    }
    if (showingRecords) {
        val (estimated, certified) = state.secondClassRecords.partition { it.status == SecondClassRecordStatus.ESTIMATED }
        val certifiedIds = certified.mapTo(hashSetOf()) { it.id }
        if (estimated.isNotEmpty()) {
            item(key = "sc_estimates") {
                SectionCaption("本地估算（${estimated.size}） · 未关联 +${SecondClassLogic.formatCredits(dashboard.totalEstimatedScaled)}")
            }
        }
        fun addRecords(records: List<SecondClassRecordEntity>) {
            items(records, key = { "record:${it.id}" }, contentType = { "record" }) { rec ->
                SecondClassRecordRow(
                    record = rec,
                    linked = rec.status == SecondClassRecordStatus.ESTIMATED && rec.linkedRecordId in certifiedIds,
                    onEdit = { onEditRecord(rec) }
                )
            }
        }
        addRecords(estimated)
        if (certified.isNotEmpty()) {
            item(key = "sc_certified") { SectionCaption("学校认定（${certified.size}）") }
            addRecords(certified)
        }
    } else {
        val (pending, scheduled) = SecondClassLogic.partitionActivities(state.campusActivities)
        if (scheduled.isNotEmpty()) {
            item(key = "sc_scheduled") { SectionCaption("已排期（${scheduled.size}）") }
            items(scheduled, key = { "activity:${it.id}" }, contentType = { "activity" }) { act ->
                val conflicts = remember(
                    act, state.courses, state.sessions, state.settings, state.dayOverrides,
                    state.sessionExceptions, state.exams, state.campusActivities
                ) {
                    ScheduleLogic.activityConflictsOnDate(
                        activity = act, courses = state.courses, sessions = state.sessions,
                        settings = state.settings, dayOverrides = state.dayOverrides,
                        sessionExceptions = state.sessionExceptions, exams = state.exams,
                        otherActivities = state.campusActivities
                    )
                }
                val hint = conflicts.firstOrNull()?.let { c ->
                    "与${c.kind}「${c.label}」(${c.start}-${c.end})冲突" +
                        if (conflicts.size > 1) " 等${conflicts.size}项" else ""
                }
                CampusActivityRow(act, hint) { onEditActivity(act) }
            }
        }
        if (pending.isNotEmpty()) {
            item(key = "sc_pending") { SectionCaption("待安排（${pending.size}）") }
            items(pending, key = { "activity:${it.id}" }, contentType = { "activity" }) { act ->
                CampusActivityRow(act, null) { onEditActivity(act) }
            }
        }
    }
}

@Composable
private fun SecondClassCategoryRow(
    progress: SecondClassCategoryProgress,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val hasDetails = progress.subItems.isNotEmpty() || progress.estimatedScaled > 0
    val scoreText = SecondClassLogic.formatCredits(progress.schoolScaled)
    val targetText = SecondClassLogic.formatCreditsCompact(progress.rule.targetScaled)
    val ratio = if (progress.rule.targetScaled > 0 && progress.schoolScaled != null) {
        (progress.schoolScaled.toFloat() / progress.rule.targetScaled.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val pillBg = if (progress.meetsCategory) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
    }
    val pillFg = if (progress.meetsCategory) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusText = when {
        progress.schoolScaled == null -> "待同步"
        progress.meetsCategory -> "已达标"
        progress.categoryGapScaled > 0 -> "差 ${SecondClassLogic.formatCredits(progress.categoryGapScaled)}"
        progress.unmetSubItems.isNotEmpty() -> "子项待补"
        else -> "进行中"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = hasDetails) { onToggle() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        progress.rule.category.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "$scoreText / $targetText",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (progress.meetsCategory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
            Surface(color = pillBg, shape = RoundedCornerShape(10.dp)) {
                Text(
                    statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = pillFg,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            if (hasDetails) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (expanded && hasDetails) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, start = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                progress.subItems.forEach { sub ->
                    val rangeLabel = if (sub.rule.floorScaled == sub.rule.capScaled) {
                        SecondClassLogic.formatCreditsCompact(sub.rule.floorScaled)
                    } else {
                        "${SecondClassLogic.formatCreditsCompact(sub.rule.floorScaled)}~${SecondClassLogic.formatCreditsCompact(sub.rule.capScaled)}"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(sub.rule.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            val meta = buildList {
                                if (sub.rule.unitHint.isNotBlank()) add(sub.rule.unitHint)
                                if (sub.schoolScaled != null && !sub.meetsFloor) {
                                    add("还差 ${SecondClassLogic.formatCredits(sub.floorGapScaled)}")
                                }
                                if (sub.estimatedScaled > 0) {
                                    add("估算 +${SecondClassLogic.formatCredits(sub.estimatedScaled)}")
                                }
                            }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            "${SecondClassLogic.formatCredits(sub.schoolScaled)} / $rangeLabel",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (sub.schoolScaled != null && sub.meetsFloor) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
                if (progress.estimatedScaled > 0) {
                    Text(
                        "本大类另有本地估算 +${SecondClassLogic.formatCredits(progress.estimatedScaled)}（不计入学校认定）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionCaption(label: String) {
    Text(label, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SecondClassListHeader(
    state: UiState,
    records: Boolean,
    onShowRecords: (Boolean) -> Unit,
    onAdd: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !records, onClick = { onShowRecords(false) },
                    label = { Text("校园活动 (${state.campusActivities.size})") })
                FilterChip(selected = records, onClick = { onShowRecords(true) },
                    label = { Text("学分明细 (${state.secondClassRecords.size})") })
                TextButton(onClick = onAdd) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(if (records) "补录" else "添加")
                }
            }
            if (if (records) state.secondClassRecords.isEmpty() else state.campusActivities.isEmpty()) {
                Text(
                    if (records) "暂无明细，点「一键同步」或「补录」。" else "暂无活动，点「一键同步」或「添加」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CampusActivityRow(
    activity: CampusActivityEntity,
    conflictHint: String?,
    onEdit: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(activity.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            val timePart = if (!activity.date.isNullOrBlank() && !activity.startTime.isNullOrBlank() && !activity.endTime.isNullOrBlank()) {
                "${activity.date} ${activity.startTime}-${activity.endTime}"
            } else {
                "待补填时间"
            }
            val meta = listOf(
                activity.category.label,
                timePart,
                activity.location,
                if (activity.expectedCreditsScaled > 0) "预计 +${SecondClassLogic.formatCredits(activity.expectedCreditsScaled)}" else "",
                if (SecondClassLogic.isSchedulable(activity)) "已入课表" else if (activity.schoolStatus == CampusActivityStatus.CANCELLED) "已取消" else "未入课表"
            ).filter { it.isNotBlank() }.joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!conflictHint.isNullOrBlank()) {
                Text(
                    "⚠ $conflictHint",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun SecondClassRecordRow(
    record: SecondClassRecordEntity,
    linked: Boolean,
    onEdit: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onEdit() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(record.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                val meta = listOf(
                    if (linked) "已关联认定，不重复累计" else record.status.label,
                    record.category.label,
                    record.subCategory,
                    record.note
                ).filter { it.isNotBlank() }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                (if (linked) "" else "+") + SecondClassLogic.formatCredits(record.creditsScaled),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

internal class SecondClassRecordDraft(val initial: SecondClassRecordEntity?) : EditorDraft {
    var title by mutableStateOf(initial?.title.orEmpty())
    var category by mutableStateOf(initial?.category ?: SecondClassCategory.MORAL)
    var subCategory by mutableStateOf(initial?.subCategory.orEmpty())
    var creditsText by mutableStateOf(initial?.let { SecondClassLogic.formatCredits(it.creditsScaled) } ?: "0.15")
    var status by mutableStateOf(initial?.status ?: SecondClassRecordStatus.ESTIMATED)
    var note by mutableStateOf(initial?.note.orEmpty())

    override fun currentInput() = listOf(title, category, subCategory, creditsText, status, note)
    override val progress = EditorProgress(currentInput())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SecondClassRecordEditorDialog(
    initial: SecondClassRecordEntity?,
    rubric: SecondClassRubric,
    draft: SecondClassRecordDraft = remember(initial?.id) { SecondClassRecordDraft(initial) },
    onDismiss: () -> Unit,
    onDelete: (suspend () -> Result<Unit>)? = null,
    onSave: suspend (
        id: String?,
        title: String,
        category: SecondClassCategory,
        subCategory: String,
        creditsText: String,
        status: SecondClassRecordStatus,
        note: String
    ) -> Result<Unit>
) = with(draft) {
    var confirmDelete by remember { mutableStateOf(false) }
    val editor = rememberEditorActions(onDismiss, progress, ::currentInput)
    fun validate(): EditorError? {
        if (title.isBlank()) return EditorError(EditorField.NAME, "请填写活动或项目名称")
        return secondClassCreditsError(creditsText, optional = false)
    }
    val fieldError = if (editor.attempted) validate() else null

    val subOptions = remember(category, rubric) {
        SecondClassLogic.subItemOptionsForCategory(category, rubric)
    }

    AlertDialog(
        onDismissRequest = editor::requestDismiss,
        modifier = Modifier.imePadding(),
        title = {
            Column {
                Text(if (initial == null) "手动补录二课学分" else "编辑二课记录")
                (editor.failure ?: fieldError?.message)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    enabled = !editor.saving,
                    value = title,
                    isError = fieldError?.field == EditorField.NAME,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    onValueChange = { title = it },
                    label = { Text("活动/项目名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("学分大类", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SecondClassCategory.entries.forEach { item ->
                        FilterChip(
                            enabled = !editor.saving,
                            selected = category == item,
                            onClick = {
                                if (category != item) {
                                    category = item
                                    subCategory = ""
                                }
                            },
                            label = { Text(item.label) }
                        )
                    }
                }
                if (subOptions.isNotEmpty()) {
                    Text("细分板块（可选）", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        subOptions.forEach { sub ->
                            FilterChip(
                                enabled = !editor.saving,
                                selected = subCategory == sub.label || subCategory == sub.key,
                                onClick = { subCategory = if (subCategory == sub.label || subCategory == sub.key) "" else sub.label },
                                label = { Text(sub.label) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    enabled = !editor.saving,
                    value = creditsText,
                    onValueChange = { creditsText = normalizeEditorNumber(it) },
                    isError = fieldError?.field == EditorField.CREDITS,
                    label = { Text("学分数值（例如 0.15）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("统计口径", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondClassRecordStatus.entries.forEach { st ->
                        FilterChip(
                            enabled = !editor.saving,
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.label) }
                        )
                    }
                }
                OutlinedTextField(
                    enabled = !editor.saving,
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(enabled = !editor.saving, onClick = {
                editor.submit(validate() == null) {
                    onSave(initial?.id, title, category, subCategory, creditsText, status, note)
                        .onSuccess { onDismiss() }
                }
            }) { Text(if (editor.saving) "保存中…" else "保存") }
        },
        dismissButton = {
            Row {
                if (initial != null && onDelete != null) {
                    TextButton(enabled = !editor.saving, onClick = { confirmDelete = true }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(enabled = !editor.saving, onClick = editor::requestDismiss) { Text("取消") }
            }
        }
    )

    if (confirmDelete && initial != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这条学分记录？") },
            text = { Text("将删除「${initial.title}」，操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    editor.submit(true, onDelete)
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}

internal class ActivityDraft(val initial: CampusActivityEntity?) : EditorDraft {
    var title by mutableStateOf(initial?.title.orEmpty())
    var category by mutableStateOf(initial?.category ?: SecondClassCategory.MORAL)
    var subCategory by mutableStateOf(initial?.subCategory.orEmpty())
    var dateText by mutableStateOf(initial?.date.orEmpty())
    var startTimeText by mutableStateOf(initial?.startTime.orEmpty())
    var endTimeText by mutableStateOf(initial?.endTime.orEmpty())
    var location by mutableStateOf(initial?.location.orEmpty())
    var expectedCreditsText by mutableStateOf(
        if (initial != null && initial.expectedCreditsScaled > 0) {
            SecondClassLogic.formatCredits(initial.expectedCreditsScaled)
        } else ""
    )
    var showInSchedule by mutableStateOf(initial?.showInSchedule ?: true)
    var reminderEnabled by mutableStateOf(initial?.reminderEnabled ?: false)
    var remindEvaluate by mutableStateOf(initial?.remindEvaluate ?: false)
    var schoolStatus by mutableStateOf(initial?.schoolStatus ?: CampusActivityStatus.REGISTERED)
    var note by mutableStateOf(initial?.note.orEmpty())

    override fun currentInput() = listOf(
        title, category, subCategory, dateText, startTimeText, endTimeText, location,
        expectedCreditsText, showInSchedule, reminderEnabled, remindEvaluate, schoolStatus, note
    )
    override val progress = EditorProgress(currentInput())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CampusActivityEditorDialog(
    initial: CampusActivityEntity?,
    state: UiState,
    draft: ActivityDraft = remember(initial?.id) { ActivityDraft(initial) },
    onDismiss: () -> Unit,
    onDelete: (suspend () -> Result<Unit>)? = null,
    onSave: suspend (
        id: String?,
        title: String,
        category: SecondClassCategory,
        subCategory: String,
        dateText: String,
        startTimeText: String,
        endTimeText: String,
        location: String,
        expectedCreditsText: String,
        showInSchedule: Boolean,
        reminderEnabled: Boolean,
        remindEvaluate: Boolean,
        schoolStatus: CampusActivityStatus,
        note: String
    ) -> Result<Unit>
) = with(draft) {
    var confirmDelete by remember { mutableStateOf(false) }
    val editor = rememberEditorActions(onDismiss, progress, ::currentInput)
    fun validate(): EditorError? {
        if (title.isBlank()) return EditorError(EditorField.NAME, "请填写活动名称")
        return scheduleEditorError(dateText, startTimeText, endTimeText, optional = true)
            ?: secondClassCreditsError(expectedCreditsText, optional = true)
    }
    val fieldError = if (editor.attempted) validate() else null

    val previewConflicts = remember(
        dateText, startTimeText, endTimeText, showInSchedule, schoolStatus,
        state.courses, state.sessions, state.settings, state.dayOverrides,
        state.sessionExceptions, state.exams, state.campusActivities
    ) {
        val candidate = CampusActivityEntity(
            id = initial?.id ?: "preview",
            title = title.ifBlank { "活动" },
            category = category,
            date = editorDate(dateText).ifBlank { null },
            startTime = editorTime(startTimeText).ifBlank { null },
            endTime = editorTime(endTimeText).ifBlank { null },
            showInSchedule = showInSchedule,
            schoolStatus = schoolStatus
        )
        ScheduleLogic.activityConflictsOnDate(
            activity = candidate,
            courses = state.courses,
            sessions = state.sessions,
            settings = state.settings,
            dayOverrides = state.dayOverrides,
            sessionExceptions = state.sessionExceptions,
            exams = state.exams,
            otherActivities = state.campusActivities
        )
    }

    AlertDialog(
        onDismissRequest = editor::requestDismiss,
        modifier = Modifier.imePadding(),
        title = {
            Column {
                Text(if (initial == null) "添加校园活动" else "编辑校园活动")
                (editor.failure ?: fieldError?.message)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    enabled = !editor.saving,
                    value = title,
                    isError = fieldError?.field == EditorField.NAME,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    onValueChange = { title = it },
                    label = { Text("活动名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("所属二课大类", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SecondClassCategory.entries.forEach { item ->
                        FilterChip(
                            enabled = !editor.saving,
                            selected = category == item,
                            onClick = { category = item },
                            label = { Text(item.label) }
                        )
                    }
                }
                EditorScheduleField(
                    EditorField.DATE, dateText, { dateText = it }, "活动日期", "2026-11-28",
                    fieldError, !editor.saving, hint = "日期和起止时间全部留空即为待安排"
                )
                EditorFieldPair(
                    first = { modifier ->
                        EditorScheduleField(
                            EditorField.START, startTimeText, { startTimeText = it }, "开始时间", "14:00",
                            fieldError, !editor.saving, modifier
                        )
                    },
                    second = { modifier ->
                        EditorScheduleField(
                            EditorField.END, endTimeText, { endTimeText = it }, "结束时间", "15:30",
                            fieldError, !editor.saving, modifier
                        )
                    }
                )
                if (previewConflicts.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val text = previewConflicts.joinToString("；") { "${it.kind}「${it.label}」(${it.start}-${it.end})" }
                        Text(
                            "时间冲突提示：$text",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                OutlinedTextField(
                    enabled = !editor.saving,
                    value = location,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    onValueChange = { location = it },
                    label = { Text("地点（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    enabled = !editor.saving,
                    value = expectedCreditsText,
                    onValueChange = { expectedCreditsText = normalizeEditorNumber(it) },
                    isError = fieldError?.field == EditorField.CREDITS,
                    label = { Text("预计二课学分（可选，如 0.15）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("显示在今日与周课表", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "关闭后仅保留在第二课堂活动清单",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(enabled = !editor.saving, checked = showInSchedule, onCheckedChange = { showInSchedule = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("活动开始前提醒", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "独立提醒渠道，改期/取消后自动撤回旧提醒",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(enabled = !editor.saving, checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("会后评价提醒", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "结束后 5 分钟提醒去学工评价（+0.1 诚信积分）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(enabled = !editor.saving, checked = remindEvaluate, onCheckedChange = { remindEvaluate = it })
                }
                OutlinedTextField(
                    enabled = !editor.saving,
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(enabled = !editor.saving, onClick = {
                editor.submit(validate() == null) {
                    onSave(
                        initial?.id,
                        title,
                        category,
                        subCategory,
                        editorDate(dateText),
                        editorTime(startTimeText),
                        editorTime(endTimeText),
                        location,
                        expectedCreditsText,
                        showInSchedule,
                        reminderEnabled,
                        remindEvaluate,
                        schoolStatus,
                        note
                    ).onSuccess { onDismiss() }
                }
            }) { Text(if (editor.saving) "保存中…" else "保存") }
        },
        dismissButton = {
            Row {
                if (initial != null && onDelete != null) {
                    TextButton(enabled = !editor.saving, onClick = { confirmDelete = true }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(enabled = !editor.saving, onClick = editor::requestDismiss) { Text("取消") }
            }
        }
    )

    if (confirmDelete && initial != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这项校园活动？") },
            text = { Text("将从本地删除「${initial.title}」及其提醒，不会取消学校报名。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    editor.submit(true, onDelete)
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SecondClassRubricDialog(
    current: SecondClassRubric,
    onDismiss: () -> Unit,
    onSave: (SecondClassRubric) -> Unit
) {
    var selectedTemplate by remember { mutableStateOf(current.templateId) }
    var totalTargetText by remember { mutableStateOf(SecondClassLogic.formatCreditsCompact(current.totalTargetScaled)) }
    var moralTargetText by remember {
        mutableStateOf(
            SecondClassLogic.formatCreditsCompact(
                current.categories.firstOrNull { it.category == SecondClassCategory.MORAL }?.targetScaled ?: 300
            )
        )
    }
    var laborTargetText by remember {
        mutableStateOf(
            SecondClassLogic.formatCreditsCompact(
                current.categories.firstOrNull { it.category == SecondClassCategory.LABOR }?.targetScaled ?: 300
            )
        )
    }
    var aestheticTargetText by remember {
        mutableStateOf(
            SecondClassLogic.formatCreditsCompact(
                current.categories.firstOrNull { it.category == SecondClassCategory.AESTHETIC }?.targetScaled ?: 100
            )
        )
    }
    var healthTargetText by remember {
        mutableStateOf(
            SecondClassLogic.formatCreditsCompact(
                current.categories.firstOrNull { it.category == SecondClassCategory.HEALTH }?.targetScaled ?: 100
            )
        )
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("第二课堂培养方案") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("选择适用方案模板", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SecondClassTemplateId.entries.forEach { tmpl ->
                        FilterChip(
                            selected = selectedTemplate == tmpl,
                            onClick = {
                                selectedTemplate = tmpl
                                if (tmpl != SecondClassTemplateId.CUSTOM) {
                                    val preset = defaultSecondClassRubric(tmpl)
                                    totalTargetText = SecondClassLogic.formatCreditsCompact(preset.totalTargetScaled)
                                    moralTargetText = SecondClassLogic.formatCreditsCompact(
                                        preset.categories.first { it.category == SecondClassCategory.MORAL }.targetScaled
                                    )
                                    laborTargetText = SecondClassLogic.formatCreditsCompact(
                                        preset.categories.first { it.category == SecondClassCategory.LABOR }.targetScaled
                                    )
                                    aestheticTargetText = SecondClassLogic.formatCreditsCompact(
                                        preset.categories.first { it.category == SecondClassCategory.AESTHETIC }.targetScaled
                                    )
                                    healthTargetText = SecondClassLogic.formatCreditsCompact(
                                        preset.categories.first { it.category == SecondClassCategory.HEALTH }.targetScaled
                                    )
                                }
                            },
                            label = { Text(tmpl.label) }
                        )
                    }
                }
                Text(
                    selectedTemplate.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider()
                OutlinedTextField(
                    value = totalTargetText,
                    onValueChange = { totalTargetText = it; errorText = null },
                    label = { Text("毕业总目标学分（如 8）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = moralTargetText,
                        onValueChange = { moralTargetText = it; errorText = null },
                        label = { Text("德育目标") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = laborTargetText,
                        onValueChange = { laborTargetText = it; errorText = null },
                        label = { Text("劳育目标") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = aestheticTargetText,
                        onValueChange = { aestheticTargetText = it; errorText = null },
                        label = { Text("美育目标") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = healthTargetText,
                        onValueChange = { healthTargetText = it; errorText = null },
                        label = { Text("健康教育目标") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                errorText?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val total = SecondClassLogic.parseCreditsScaled(totalTargetText)
                val moral = SecondClassLogic.parseCreditsScaled(moralTargetText)
                val labor = SecondClassLogic.parseCreditsScaled(laborTargetText)
                val aesthetic = SecondClassLogic.parseCreditsScaled(aestheticTargetText)
                val health = SecondClassLogic.parseCreditsScaled(healthTargetText)
                if (total == null || moral == null || labor == null || aesthetic == null || health == null) {
                    errorText = "请填写有效的非负学分数字"
                    return@Button
                }
                val base = defaultSecondClassRubric(selectedTemplate)
                val updatedCategories = base.categories.map { cat ->
                    val target = when (cat.category) {
                        SecondClassCategory.MORAL -> moral
                        SecondClassCategory.LABOR -> labor
                        SecondClassCategory.AESTHETIC -> aesthetic
                        SecondClassCategory.HEALTH -> health
                    }
                    cat.copy(targetScaled = target, capScaled = maxOf(target, cat.capScaled))
                }
                onSave(
                    SecondClassRubric(
                        templateId = selectedTemplate,
                        totalTargetScaled = total,
                        categories = updatedCategories
                    )
                )
                onDismiss()
            }) { Text("保存方案") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
