package com.zeder11.kejian.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeder11.kejian.data.CampusProfile
import com.zeder11.kejian.data.CardRecordEntity
import com.zeder11.kejian.data.CardRecordType
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.logic.CampusLogic
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun CampusConfigDialog(
    profile: CampusProfile,
    onDismiss: () -> Unit,
    onManagePayCredentials: (() -> Unit)? = null,
    onOpenWebPayCode: (() -> Unit)? = null,
    onSave: suspend (CampusProfile) -> Result<Unit>
) {
    var studentId by remember { mutableStateOf(profile.studentId) }
    var dorm by remember { mutableStateOf(profile.dormRoomLabel) }
    var price by remember { mutableStateOf(CampusLogic.formatDecimal(profile.pricePerKwh)) }
    var threshold by remember { mutableStateOf(CampusLogic.formatDecimal(profile.lowElectricityKwh)) }
    var alertEnabled by remember { mutableStateOf(profile.lowElectricityAlertEnabled) }
    var alipayUrl by remember { mutableStateOf(profile.alipayTopUpUrl) }
    val editor = rememberEditorActions(onDismiss) {
        listOf(studentId.trim(), dorm.trim(), price.trim(), threshold.trim(), alertEnabled, alipayUrl.trim())
    }
    val parsedPrice = price.trim().toDoubleOrNull()
    val parsedThreshold = threshold.trim().toDoubleOrNull()
    val warning = when {
        parsedPrice == null || !parsedPrice.isFinite() || parsedPrice <= 0.0 || parsedPrice > 10.0 ->
            "电费单价需大于 0 且不超过 10 元/度"
        parsedThreshold == null || parsedThreshold !in 0.0..500.0 -> "预警阈值请填 0 到 500 度"
        else -> null
    }
    val changingOwner = studentId.trim() != profile.studentId.trim()
    var confirmAccount by remember { mutableStateOf(false) }
    fun submit() {
        editor.submit(warning == null) {
            onSave(profile.copy(
                studentId = studentId.trim(),
                dormRoomLabel = dorm.trim(),
                pricePerKwh = requireNotNull(parsedPrice),
                lowElectricityKwh = requireNotNull(parsedThreshold),
                lowElectricityAlertEnabled = alertEnabled,
                campusCardPortalUrl = profile.campusCardPortalUrl.ifBlank { com.zeder11.kejian.data.SitPortalUrls.ECARD_BILLS },
                alipayTopUpUrl = alipayUrl.trim()
            )).onSuccess { onDismiss() }
        }
    }
    if (confirmAccount) {
        AlertDialog(
            onDismissRequest = { confirmAccount = false },
            title = { Text("确认变更校园卡学号？") },
            text = { Text("清空或切换到不同学号会清除原账号的本地余额、流水和余电记录，并需要重新登录。") },
            confirmButton = {
                TextButton(onClick = { confirmAccount = false; submit() }) {
                    Text("确认变更", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmAccount = false }) { Text("取消") } }
        )
    }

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
                    IconButton(onClick = editor::requestDismiss, enabled = !editor.saving) { Icon(Icons.Filled.Close, contentDescription = "关闭") }
                    Text("校园卡与电费配置", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(enabled = !editor.saving, onClick = {
                        if (changingOwner && warning == null) confirmAccount = true else submit()
                    }) { Text(if (editor.saving) "保存中…" else "保存设置") }
                }
                EditorErrorBanner(editor.failure ?: warning?.takeIf { editor.attempted })
                LazyColumn(
                    Modifier.weight(1f).navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        val accountWillReset = changingOwner
                        OutlinedTextField(
                            value = studentId,
                            onValueChange = { studentId = it },
                            label = { Text("学号（用于一键复制充值）") },
                            supportingText = if (accountWillReset) {
                                { Text("切换账号或清空原学号将清除原账号的余额、流水与余电") }
                            } else null,
                            enabled = !editor.saving, singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = dorm,
                                onValueChange = { dorm = it },
                                label = { Text("宿舍房间号") },
                                placeholder = { Text("例如：103402（10+楼号+寝室）或 3号楼402") },
                                enabled = !editor.saving, singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            FengxianDormRoomHelper(onGenerated = { if (!editor.saving) dorm = it })
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = price,
                                onValueChange = { price = normalizeEditorNumber(it) },
                                label = { Text("电费单价（元/度）") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                enabled = !editor.saving, singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = threshold,
                                onValueChange = { threshold = normalizeEditorNumber(it) },
                                label = { Text("低额提醒阈值（度）") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                enabled = !editor.saving, singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text("启用低电费本地预警通知", style = MaterialTheme.typography.titleMedium)
                                Text("记录或同步电费低于阈值时推送提醒", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(enabled = !editor.saving, checked = alertEnabled, onCheckedChange = { alertEnabled = it })
                        }
                    }
                    item {
                        OutlinedTextField(
                            value = alipayUrl,
                            onValueChange = { alipayUrl = it },
                            label = { Text("自定义支付宝充值链接（选填）") },
                            placeholder = { Text("留空默认跳转支付宝一卡通") },
                            enabled = !editor.saving, singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (onManagePayCredentials != null) {
                        item {
                            OutlinedButton(
                                onClick = { editor.requestExit(onManagePayCredentials) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("管理付款码凭据")
                            }
                        }
                    }
                    if (onOpenWebPayCode != null) {
                        item {
                            OutlinedButton(
                                onClick = { editor.requestExit(onOpenWebPayCode) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("用网页版付款码")
                            }
                        }
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                }
            }
        }
    }
}

@Composable
fun GradeEditorDialog(
    grade: GradeEntity?,
    gpaScale: GpaScale,
    onDismiss: () -> Unit,
    onSave: suspend (GradeInput) -> Result<Unit>,
    onDelete: suspend () -> Result<Unit>
) {
    val draft = remember(grade?.id) { GradeDraft(grade, gpaScale) }
    GradeEditorDialog(draft, gpaScale, onDismiss, onSave, onDelete)
}

internal class GradeDraft(val grade: GradeEntity?, gpaScale: GpaScale) : EditorDraft {
    var name by mutableStateOf(grade?.name.orEmpty())
    var creditText by mutableStateOf(grade?.let { CampusLogic.formatDecimal(it.credit) }.orEmpty())
    var scoreText by mutableStateOf(grade?.scoreText.orEmpty())
    var customPointText by mutableStateOf(
        if (grade != null && (gpaScale == GpaScale.CUSTOM_STORED || grade.source == "jwxt")) {
            CampusLogic.formatDecimal(grade.gradePoint)
        } else ""
    )
    var semester by mutableStateOf(grade?.semester.orEmpty())
    var nature by mutableStateOf(grade?.courseNature.orEmpty())
    var examType by mutableStateOf(grade?.examType ?: "正常考试")
    var includedInGpa by mutableStateOf(grade?.includedInGpa ?: true)
    override fun currentInput() = GradeInput(
        id = grade?.id,
        name = name,
        creditText = creditText,
        scoreText = scoreText,
        customPointText = customPointText,
        semester = semester,
        courseNature = nature,
        examType = examType,
        includedInGpa = includedInGpa
    )
    override val progress = EditorProgress(currentInput())
}

@Composable
internal fun GradeEditorDialog(
    draft: GradeDraft,
    gpaScale: GpaScale,
    onDismiss: () -> Unit,
    onSave: suspend (GradeInput) -> Result<Unit>,
    onDelete: suspend () -> Result<Unit>
) = with(draft) {
    var confirmDelete by remember { mutableStateOf(false) }
    val editor = rememberEditorActions(onDismiss, progress, ::currentInput)
    val fieldError = if (editor.attempted) currentInput().editorError() else null

    val previewScoreNum = CampusLogic.parseScoreNumeric(scoreText)
    val previewGp = CampusLogic.computeGradePoint(
        scoreText, previewScoreNum, if (gpaScale == GpaScale.CUSTOM_STORED) GpaScale.SIT_4_0 else gpaScale
    )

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
                    Text(if (grade == null) "添加成绩" else "编辑成绩", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(
                        enabled = !editor.saving,
                        onClick = {
                            val input = currentInput()
                            editor.submit(input.editorError() == null) { onSave(input) }
                        }
                    ) { Text(if (editor.saving) "保存中…" else "保存成绩") }
                }

                EditorErrorBanner(editor.failure ?: fieldError?.message)

                LazyColumn(
                    Modifier.weight(1f).navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        OutlinedTextField(
                            enabled = !editor.saving,
                            value = name,
                            isError = fieldError?.field == EditorField.NAME,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            onValueChange = { name = it },
                            label = { Text("课程名称 *") },
                            placeholder = { Text("例如：高等数学") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        EditorFieldPair(
                            first = { modifier ->
                                OutlinedTextField(
                                    value = creditText,
                                    enabled = !editor.saving,
                                    isError = fieldError?.field == EditorField.CREDITS,
                                    onValueChange = { creditText = normalizeEditorNumber(it) },
                                    label = { Text("学分 *") },
                                    placeholder = { Text("3.0") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                    singleLine = true,
                                    modifier = modifier
                                )
                            },
                            second = { modifier ->
                                OutlinedTextField(
                                    value = scoreText,
                                    enabled = !editor.saving,
                                    isError = fieldError?.field == EditorField.SCORE,
                                    onValueChange = { scoreText = normalizeEditorNumber(it) },
                                    label = { Text("成绩 *") },
                                    placeholder = { Text("88 或 良") },
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    singleLine = true,
                                    modifier = modifier
                                )
                            }
                        )
                    }
                    item {
                        OutlinedTextField(
                            enabled = !editor.saving,
                            value = customPointText,
                            onValueChange = { customPointText = normalizeEditorNumber(it) },
                            isError = fieldError?.field == EditorField.POINT,
                            label = { Text("指定绩点（选填）") },
                            supportingText = { Text("留空时自动计算为 ${CampusLogic.formatDecimal(previewGp)}") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        OutlinedTextField(
                            enabled = !editor.saving,
                            value = semester,
                            onValueChange = { semester = it },
                            label = { Text("学年学期（选填）") },
                            placeholder = { Text("例如：2026-2027-1") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        Text("课程性质", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("必修", "选修", "公选", "实践").forEach { item ->
                                FilterChip(
                                    enabled = !editor.saving,
                                    selected = nature == item,
                                    onClick = { nature = if (nature == item) "" else item },
                                    label = { Text(item) }
                                )
                            }
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text("计入 GPA 计算", style = MaterialTheme.typography.titleMedium)
                                Text("通过/合格制课程可关闭此项以免拉低平均绩点", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(enabled = !editor.saving, checked = includedInGpa, onCheckedChange = { includedInGpa = it })
                        }
                    }
                    if (grade != null) {
                        item {
                            TextButton(enabled = !editor.saving, onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(6.dp))
                                Text("删除这条成绩", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除“${grade?.name.orEmpty()}”成绩？") },
            text = { Text("这条成绩将从本地记录中移除，操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; editor.submit(true, onDelete) }) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
    }
}

@Composable
fun FengxianDormRoomHelper(
    onGenerated: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var building by remember { mutableStateOf("") }
    var roomNo by remember { mutableStateOf("") }
    val generated = CampusLogic.formatFengxianRoomCode(building, roomNo)

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (generated.isNotBlank()) "奉贤拼码助手 · 已填入房间号：$generated" else "奉贤拼码助手：填楼号与寝室号自动生成 10+楼+室",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = building,
                    onValueChange = { raw ->
                        building = raw.filter(Char::isDigit).take(2)
                        val code = CampusLogic.formatFengxianRoomCode(building, roomNo)
                        if (code.isNotBlank()) onGenerated(code)
                    },
                    label = { Text("楼号") },
                    placeholder = { Text("如 3") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = roomNo,
                    onValueChange = { raw ->
                        roomNo = raw.filter(Char::isDigit).take(4)
                        val code = CampusLogic.formatFengxianRoomCode(building, roomNo)
                        if (code.isNotBlank()) onGenerated(code)
                    },
                    label = { Text("寝室号") },
                    placeholder = { Text("如 402") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun CardHistoryDialog(
    records: List<CardRecordEntity>,
    onDismiss: () -> Unit,
    onDeleteRecord: (String) -> Unit
) {
    val months = remember(records) {
        records.map { it.occurredAt.take(7) }
            .filter { it.length == 7 && it[4] == '-' }
            .distinct()
            .sortedDescending()
    }
    val currentMonth = remember { LocalDate.now().toString().take(7) }
    var selectedMonth by remember(months) {
        mutableStateOf(
            when {
                currentMonth in months -> currentMonth
                months.isNotEmpty() -> months.first()
                else -> ""
            }
        )
    }
    var selectedType by remember { mutableStateOf<CardRecordType?>(null) }
    var pendingDeleteRecord by remember { mutableStateOf<CardRecordEntity?>(null) }

    val monthRecords = remember(records, selectedMonth) {
        if (selectedMonth.isBlank()) records else records.filter { it.occurredAt.startsWith(selectedMonth) }
    }
    val monthSummary = remember(records, selectedMonth) {
        CampusLogic.summarizeCardRecords(records, selectedMonth.ifBlank { null })
    }
    val filteredRecords = remember(monthRecords, selectedType) {
        if (selectedType == null) monthRecords else monthRecords.filter { it.type == selectedType }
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
                    Text("一卡通全部流水与月账单", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }

                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                if (selectedMonth.isBlank()) "全部记录合计（${monthSummary.recordCount} 笔）"
                                else "$selectedMonth 月度汇总（${monthSummary.recordCount} 笔）",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text("卡消费+电费", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f))
                                    Text(
                                        "¥${CampusLogic.formatMoney(monthSummary.totalExpense)}",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("充值/补助", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f))
                                    Text(
                                        "¥${CampusLogic.formatMoney(monthSummary.totalTopUp)}",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (monthSummary.totalElectricity > 0.0) {
                                    Column(Modifier.weight(1f)) {
                                        Text("其中电费", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f))
                                        Text(
                                            "¥${CampusLogic.formatMoney(monthSummary.totalElectricity)}",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (months.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = selectedMonth.isBlank(),
                                onClick = { selectedMonth = "" },
                                label = { Text("全部月份") }
                            )
                            months.forEach { month ->
                                FilterChip(
                                    selected = selectedMonth == month,
                                    onClick = { selectedMonth = month },
                                    label = { Text(month) }
                                )
                            }
                        }
                    }

                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = selectedType == null,
                            onClick = { selectedType = null },
                            label = { Text("全部类型 (${monthRecords.size})") }
                        )
                        FilterChip(
                            selected = selectedType == CardRecordType.EXPENSE,
                            onClick = { selectedType = CardRecordType.EXPENSE },
                            label = { Text("餐饮/消费") }
                        )
                        FilterChip(
                            selected = selectedType == CardRecordType.TOPUP,
                            onClick = { selectedType = CardRecordType.TOPUP },
                            label = { Text("充卡/补助") }
                        )
                        FilterChip(
                            selected = selectedType == CardRecordType.ELECTRICITY,
                            onClick = { selectedType = CardRecordType.ELECTRICITY },
                            label = { Text("交电费") }
                        )
                    }
                }

                if (filteredRecords.isEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("当前筛选条件下没有一卡通流水", style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredRecords, key = { it.id }) { rec ->
                            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(rec.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                        val meta = buildString {
                                            append(rec.occurredAt.replace('T', ' '))
                                            rec.balanceAfter?.let { bal ->
                                                append(" · 余额 ¥${CampusLogic.formatMoney(bal)}")
                                            }
                                        }
                                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    val sign = if (rec.type == CardRecordType.TOPUP) "+" else "-"
                                    Text(
                                        "$sign¥${CampusLogic.formatMoney(rec.amount)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (rec.type == CardRecordType.TOPUP) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    IconButton(onClick = { pendingDeleteRecord = rec }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "删除流水记录", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteRecord?.let { target ->
        val sign = if (target.type == CardRecordType.TOPUP) "+" else "-"
        AlertDialog(
            onDismissRequest = { pendingDeleteRecord = null },
            title = { Text("删除这条校园卡记录？") },
            text = {
                Text("${target.title} · ${sign}¥${CampusLogic.formatMoney(target.amount)}\n${target.occurredAt.replace('T', ' ')}")
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteRecord(target.id)
                    pendingDeleteRecord = null
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRecord = null }) { Text("取消") }
            }
        )
    }
}
