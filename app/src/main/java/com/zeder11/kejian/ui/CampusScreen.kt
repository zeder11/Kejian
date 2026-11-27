package com.zeder11.kejian.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CardRecordEntity
import com.zeder11.kejian.data.CardRecordType
import com.zeder11.kejian.data.ElectricityReadingEntity
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.SecondClassCategory
import com.zeder11.kejian.data.SecondClassRecordEntity
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.logic.SecondClassLogic
import com.zeder11.kejian.sit.EcardPaymentCodeClient
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun CampusScreen(
    state: UiState,
    viewModel: AppViewModel,
    onOpenPortal: (String) -> Unit,
    onOpenGuidedPortal: (GuidedPortalTask) -> Unit,
    onRecoverEcard: () -> Unit,
    onEditGrade: (GradeEntity?) -> Unit,
    message: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ecardSyncing by viewModel.ecardSyncing.collectAsState()
    val ecardSyncNotice by viewModel.ecardSyncNotice.collectAsState()
    var section by rememberSaveable { mutableIntStateOf(0) } // 0 = 一卡通与电费, 1 = 成绩与绩点, 2 = 第二课堂
    var showCardHistoryDialog by remember { mutableStateOf(false) }
    var showConfigDialog by remember { mutableStateOf(false) }
    var showLoginSettings by remember { mutableStateOf(false) }
    var showPayCodeDialog by remember { mutableStateOf(false) }
    var payCodeStartInSetup by remember { mutableStateOf(false) }
    var pendingDeleteCard by remember { mutableStateOf<CardRecordEntity?>(null) }
    var pendingDeleteReading by remember { mutableStateOf<ElectricityReadingEntity?>(null) }
    var expandedScCategories by remember {
        mutableStateOf(setOf(SecondClassCategory.MORAL, SecondClassCategory.LABOR))
    }
    var showRubricDialog by remember { mutableStateOf(false) }
    var editingScRecord by remember { mutableStateOf<SecondClassRecordEntity?>(null) }
    var scRecordDialogVisible by remember { mutableStateOf(false) }
    var editingActivity by remember { mutableStateOf<CampusActivityEntity?>(null) }
    var activityDialogVisible by remember { mutableStateOf(false) }
    val profile = state.campusProfile
    val electricitySummary = remember(state.electricityReadings, profile) {
        CampusLogic.analyzeElectricity(state.electricityReadings, profile)
    }
    val secondClassDashboard = remember(state.secondClassConfig, state.secondClassRecords) {
        SecondClassLogic.evaluate(state.secondClassConfig, state.secondClassRecords)
    }

    LaunchedEffect(section) {
        if (section == 0) {
            viewModel.syncEcardDirect(auto = true)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("CAMPUS · SIT", "一卡通 · 成绩 · 第二课堂")
                    Spacer(Modifier.height(4.dp))
                    Text("校园生活", style = MaterialTheme.typography.headlineSmall)
                }
                OutlinedButton(onClick = { onOpenPortal("https://my.sit.edu.cn") }) {
                    Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("融合门户")
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = section == 0,
                    onClick = { section = 0 },
                    label = { Text("一卡通") }
                )
                FilterChip(
                    selected = section == 1,
                    onClick = { section = 1 },
                    label = { Text("成绩") }
                )
                FilterChip(
                    selected = section == 2,
                    onClick = { section = 2 },
                    label = { Text("第二课堂") }
                )
            }
        }

        if (section == 0) {
            // 1. Campus Card Hero Card
            item {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = LocalCardAlpha.current),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "上海应用技术大学 · 一卡通",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                val cardMeta = listOf(
                                    if (profile.studentId.isNotBlank()) "学号 ${profile.studentId}" else "",
                                    if (profile.cardNumber.isNotBlank()) "卡号 ${profile.cardNumber}" else ""
                                ).filter { it.isNotBlank() }.joinToString(" · ")
                                if (cardMeta.isNotBlank()) {
                                    Text(cardMeta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            TextButton(
                                enabled = !ecardSyncing,
                                onClick = {
                                    scope.launch {
                                        when (val res = viewModel.syncEcardDirect(auto = false)) {
                                            is EcardManualSyncResult.Success -> message(res.summary.message())
                                            EcardManualSyncResult.NeedLogin -> {
                                                onRecoverEcard()
                                            }
                                            is EcardManualSyncResult.Failed -> {
                                                message("同步失败：${res.message}")
                                            }
                                        }
                                    }
                                }
                            ) {
                                if (ecardSyncing) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text("同步中…")
                                } else {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("同步")
                                }
                            }
                            IconButton(
                                onClick = { showConfigDialog = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Filled.Settings, contentDescription = "校园卡与电费配置")
                            }
                        }

                        Column {
                            Text(
                                "¥ ${CampusLogic.formatMoney(profile.cardBalance)}",
                                style = MaterialTheme.typography.displaySmall
                            )
                            Text(
                                if (profile.cardLastUpdated.isNotBlank()) {
                                    val shortTs = profile.cardLastUpdated.replace('T', ' ').let { ts ->
                                        if (ts.length >= 16) ts.substring(5, 16) else ts
                                    }
                                    "余额 · $shortTs"
                                } else {
                                    "点击右上角「同步」自动获取"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (profile.lastSyncIncompleteHint.isNotBlank() && ecardSyncNotice == null) {
                                Text(
                                    "部分未更新：${profile.lastSyncIncompleteHint}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        ecardSyncNotice?.let { notice ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                    Text(notice.text, style = MaterialTheme.typography.bodySmall)
                                    if (notice.needsLogin) {
                                        TextButton(onClick = onRecoverEcard) { Text("恢复校园卡") }
                                    }
                                }
                            }
                        }

                        val nativePayAvailable = remember { EcardPaymentCodeClient.hasKey() }
                        Button(
                            onClick = {
                                if (nativePayAvailable) {
                                    payCodeStartInSetup = false
                                    showPayCodeDialog = true
                                } else {
                                    onOpenPortal(SitPortalUrls.ECARD_QRCODE)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.QrCode2, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("出示付款码")
                        }

                        if (nativePayAvailable && showPayCodeDialog) {
                            PaymentCodeDialog(
                                onDismiss = {
                                    showPayCodeDialog = false
                                    payCodeStartInSetup = false
                                },
                                message = message,
                                defaultStudentId = profile.studentId,
                                startInSetup = payCodeStartInSetup,
                                onOpenWebPayCode = { onOpenPortal(SitPortalUrls.ECARD_QRCODE) },
                                readSessionEpoch = viewModel::readEcardSessionEpoch,
                                onTokenRefreshed = viewModel::onPaymentTokenRefreshed,
                                onCredentialsCleared = viewModel::clearEcardPaymentSession
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    val normalizedUrl = profile.campusCardPortalUrl.trim().trimEnd('/')
                                    val defaultUrls = setOf(
                                        "",
                                        SitPortalUrls.ECARD_BILLS,
                                        SitPortalUrls.EPORTAL_HOME,
                                        SitPortalUrls.ECARD_RECOVERY_PORTAL,
                                        "https://portal.sit.edu.cn",
                                        "https://myportal.sit.edu.cn"
                                    )
                                    if (normalizedUrl in defaultUrls) {
                                        onOpenGuidedPortal(GuidedPortalTask.ECARD_SYNC)
                                    } else {
                                        onOpenPortal(profile.campusCardPortalUrl.trim())
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("余额与流水") }

                            OutlinedButton(
                                onClick = {
                                    val id = profile.cardNumber.ifBlank { profile.studentId }
                                    message(ExternalAppHelper.openAlipayForTopUp(context, profile.alipayTopUpUrl, id))
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("支付宝充卡") }
                        }

                        if (state.cardRecords.isNotEmpty()) {
                            val activeMonth = remember(state.cardRecords) {
                                val current = LocalDate.now().toString().take(7)
                                if (state.cardRecords.any { it.occurredAt.startsWith(current) }) {
                                    current
                                } else {
                                    state.cardRecords.first().occurredAt.take(7)
                                }
                            }
                            val monthSummary = remember(state.cardRecords, activeMonth) {
                                CampusLogic.summarizeCardRecords(state.cardRecords, activeMonth.ifBlank { null })
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f))
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "最近校园卡记录",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (profile.billsLastUpdated.isNotBlank()) {
                                                Text(
                                                    "流水同步 · ${profile.billsLastUpdated.replace('T', ' ')}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        TextButton(onClick = { showCardHistoryDialog = true }) {
                                            Text("查看全部 (${state.cardRecords.size})")
                                        }
                                    }
                                    if (monthSummary.recordCount > 0) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            val statsText = buildString {
                                                append("${monthSummary.monthPrefix} 支出 ¥${CampusLogic.formatMoney(monthSummary.totalExpense)}")
                                                if (monthSummary.totalTopUp > 0.0) {
                                                    append(" · 充卡 ¥${CampusLogic.formatMoney(monthSummary.totalTopUp)}")
                                                }
                                                if (monthSummary.totalElectricity > 0.0) {
                                                    append(" · 含电费 ¥${CampusLogic.formatMoney(monthSummary.totalElectricity)}")
                                                }
                                            }
                                            Text(
                                                statsText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                            )
                                        }
                                    }
                                    state.cardRecords.take(4).forEachIndexed { idx, rec ->
                                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(rec.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                                Text(
                                                    rec.occurredAt.replace('T', ' '),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            val sign = if (rec.type == CardRecordType.TOPUP) "+" else "-"
                                            Text(
                                                "$sign¥${CampusLogic.formatMoney(rec.amount)}",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (rec.type == CardRecordType.TOPUP) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            IconButton(onClick = { pendingDeleteCard = rec }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Filled.DeleteOutline, contentDescription = "删除记录", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Dorm Electricity Dashboard Card
            item {
                val cardAlpha = LocalCardAlpha.current
                Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = cardAlpha), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text("宿舍电费看板", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    profile.dormRoomLabel.ifBlank { "未绑定宿舍 · 同步一卡通可自动获取，或点设置填写" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { showConfigDialog = true }) { Text("设置") }
                        }

                        val latest = electricitySummary.latest
                        if (latest == null) {
                            Text(
                                "暂无电表记录。点击上方「同步」或下方「宿舍充电费」登录后，会自动同步绑定寝室余电。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    "${CampusLogic.formatDecimal(latest.remainingKwh)} 度",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "约 ¥${CampusLogic.formatMoney(latest.remainingYuan)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val forecast = buildString {
                                append("记录于 ${latest.recordedAt.replace('T', ' ')}")
                                if (profile.electricityLastUpdated.isNotBlank() &&
                                    profile.electricityLastUpdated != latest.recordedAt
                                ) {
                                    append(" · 余电核对 ${profile.electricityLastUpdated.replace('T', ' ')}")
                                }
                                electricitySummary.dailyKwh?.let { d ->
                                    append(" · 日均约 ${CampusLogic.formatDecimal(d)} 度")
                                }
                                electricitySummary.estimatedDaysLeft?.let { days ->
                                    append(" · 预计可用约 $days 天")
                                }
                            }
                            Text(forecast, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            if (electricitySummary.isLowBalance && profile.lowElectricityAlertEnabled) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "低电费预警：上次读数低于 ${CampusLogic.formatDecimal(profile.lowElectricityKwh)} 度，请核对当前余电。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { onOpenPortal(SitPortalUrls.ECARD_ELEC) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("宿舍充电费")
                        }

                        if (state.electricityReadings.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                            state.electricityReadings.take(3).forEach { r ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${r.recordedAt.replace('T', ' ')} · ${CampusLogic.formatDecimal(r.remainingKwh)} 度${if (r.note.isNotBlank()) "（${r.note}）" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { pendingDeleteReading = r }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "删除电量记录", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. SIT Portal & VPN Access Guide Card
            item {
                Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.School, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(6.dp))
                            Text("上应大 SIT 服务入口", style = MaterialTheme.typography.titleLarge)
                        }
                        Text(
                            "校外访问教务、学工等部分校内系统时，请先连接学校 EasyConnect。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onOpenGuidedPortal(GuidedPortalTask.JWXT_ALL) }) {
                                Text("教务一键同步（课表·考试·成绩）")
                            }
                            OutlinedButton(onClick = { onOpenPortal(SitPortalUrls.EPORTAL_HOME) }) {
                                Text("融合门户 / WebVPN")
                            }
                            OutlinedButton(onClick = { onOpenPortal(SitPortalUrls.JWXT_HOME) }) {
                                Text("正方教务（网页）")
                            }
                            OutlinedButton(onClick = { onOpenPortal(SitPortalUrls.XGXT_HOME) }) {
                                Text("学工系统")
                            }
                            OutlinedButton(onClick = { onOpenPortal("https://authserver.sit.edu.cn/authserver/login") }) {
                                Text("统一身份认证")
                            }
                            if (ExternalAppHelper.isInstalled(context, ExternalAppHelper.PKG_EASYCONNECT)) {
                                OutlinedButton(onClick = {
                                    if (!ExternalAppHelper.launchPackage(context, ExternalAppHelper.PKG_EASYCONNECT)) {
                                        message("未能拉起 EasyConnect")
                                    }
                                }) {
                                    Text("启动 EasyConnect")
                                }
                            }
                        }
                        TextButton(onClick = { showLoginSettings = true }) { Text("统一认证设置") }
                    }
                }
            }
        } else if (section == 1) {
            // GPA & Grades Section
            item {
                GpaSection(
                    state = state,
                    onScaleChange = viewModel::setGpaScale,
                    onEditGrade = onEditGrade,
                    onToggleIncluded = viewModel::setGradeIncludedInGpa,
                    onOpenJwxt = { onOpenGuidedPortal(GuidedPortalTask.JWXT_GRADES) }
                )
            }
        } else {
            secondClassSection(
                state = state,
                dashboard = secondClassDashboard,
                expandedCategories = expandedScCategories,
                onToggleCategory = { cat ->
                    expandedScCategories = if (cat in expandedScCategories) {
                        expandedScCategories - cat
                    } else {
                        expandedScCategories + cat
                    }
                },
                onOpenXgSyncAll = { onOpenGuidedPortal(GuidedPortalTask.SECOND_CLASS_ALL) },
                onOpenRubricSettings = { showRubricDialog = true },
                onEditRecord = { rec ->
                    editingScRecord = rec
                    scRecordDialogVisible = true
                },
                onDeleteRecord = { rec ->
                    viewModel.deleteSecondClassRecord(rec.id)
                    message("已删除二课记录「${rec.title}」")
                },
                onEditActivity = { act ->
                    editingActivity = act
                    activityDialogVisible = true
                },
                onDeleteActivity = { act ->
                    viewModel.deleteCampusActivity(act.id)
                    message("已删除校园活动「${act.title}」")
                }
            )
        }
    }

    if (showRubricDialog) {
        SecondClassRubricDialog(
            current = state.secondClassConfig.rubric,
            onDismiss = { showRubricDialog = false },
            onSave = { rubric ->
                scope.launch {
                    viewModel.saveSecondClassRubric(rubric)
                    message("第二课堂培养方案已保存")
                }
            }
        )
    }

    if (scRecordDialogVisible) {
        SecondClassRecordEditorDialog(
            initial = editingScRecord,
            rubric = state.secondClassConfig.rubric,
            onDismiss = { scRecordDialogVisible = false },
            onDelete = editingScRecord?.let { target ->
                {
                    viewModel.deleteSecondClassRecord(target.id)
                    message("已删除二课记录「${target.title}」")
                }
            },
            onSave = { id, title, category, subCategory, creditsText, status, note ->
                viewModel.saveSecondClassRecord(
                    id = id,
                    title = title,
                    category = category,
                    subCategory = subCategory,
                    creditsText = creditsText,
                    status = status,
                    note = note
                ).also { res ->
                    if (res.isSuccess) message("二课记录已保存")
                }
            }
        )
    }

    if (activityDialogVisible) {
        CampusActivityEditorDialog(
            initial = editingActivity,
            state = state,
            onDismiss = { activityDialogVisible = false },
            onDelete = editingActivity?.let { target ->
                {
                    viewModel.deleteCampusActivity(target.id)
                    message("已删除校园活动「${target.title}」")
                }
            },
            onSave = { id, title, category, subCategory, dateText, startTimeText, endTimeText, location, expectedCreditsText, showInSchedule, reminderEnabled, remindEvaluate, schoolStatus, note ->
                viewModel.saveCampusActivity(
                    id = id,
                    title = title,
                    category = category,
                    subCategory = subCategory,
                    dateText = dateText,
                    startTimeText = startTimeText,
                    endTimeText = endTimeText,
                    location = location,
                    expectedCreditsText = expectedCreditsText,
                    showInSchedule = showInSchedule,
                    reminderEnabled = reminderEnabled,
                    remindEvaluate = remindEvaluate,
                    schoolStatus = schoolStatus,
                    note = note
                ).also { res ->
                    if (res.isSuccess) message("校园活动已保存")
                }
            }
        )
    }

    if (showCardHistoryDialog) {
        CardHistoryDialog(
            records = state.cardRecords,
            onDismiss = { showCardHistoryDialog = false },
            onDeleteRecord = viewModel::deleteCardRecord
        )
    }

    if (showConfigDialog) {
        CampusConfigDialog(
            profile = profile,
            onDismiss = { showConfigDialog = false },
            onManagePayCredentials = if (EcardPaymentCodeClient.hasKey()) {
                {
                    showConfigDialog = false
                    payCodeStartInSetup = true
                    showPayCodeDialog = true
                }
            } else null,
            onOpenWebPayCode = if (EcardPaymentCodeClient.hasKey()) {
                {
                    showConfigDialog = false
                    onOpenPortal(SitPortalUrls.ECARD_QRCODE)
                }
            } else null,
            onSave = { updated ->
                viewModel.saveCampusSettings(updated).also { res ->
                    if (res.isSuccess) message("校园卡与电费配置已保存")
                }
            }
        )
    }

    if (EcardPaymentCodeClient.hasKey() && showPayCodeDialog && section != 0) {
        PaymentCodeDialog(
            onDismiss = {
                showPayCodeDialog = false
                payCodeStartInSetup = false
            },
            message = message,
            defaultStudentId = profile.studentId,
            startInSetup = payCodeStartInSetup,
            onOpenWebPayCode = { onOpenPortal(SitPortalUrls.ECARD_QRCODE) },
            readSessionEpoch = viewModel::readEcardSessionEpoch,
            onTokenRefreshed = viewModel::onPaymentTokenRefreshed,
            onCredentialsCleared = viewModel::clearEcardPaymentSession
        )
    }

    if (showLoginSettings) {
        SitLoginSettingsDialog(onDismiss = { showLoginSettings = false }, onMessage = message)
    }

    pendingDeleteCard?.let { target ->
        val sign = if (target.type == CardRecordType.TOPUP) "+" else "-"
        AlertDialog(
            onDismissRequest = { pendingDeleteCard = null },
            title = { Text("删除这条校园卡记录？") },
            text = {
                Text("${target.title} · ${sign}¥${CampusLogic.formatMoney(target.amount)}\n${target.occurredAt.replace('T', ' ')}")
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCardRecord(target.id)
                    pendingDeleteCard = null
                    message("校园卡记录已删除")
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCard = null }) { Text("取消") }
            }
        )
    }

    pendingDeleteReading?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteReading = null },
            title = { Text("删除这条电量记录？") },
            text = {
                Text("${target.recordedAt.replace('T', ' ')} · ${CampusLogic.formatDecimal(target.remainingKwh)} 度")
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteElectricityReading(target.id)
                    pendingDeleteReading = null
                    message("电量记录已删除")
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteReading = null }) { Text("取消") }
            }
        )
    }

}

@Composable
private fun GpaSection(
    state: UiState,
    onScaleChange: (GpaScale) -> Unit,
    onEditGrade: (GradeEntity?) -> Unit,
    onToggleIncluded: (GradeEntity, Boolean) -> Unit,
    onOpenJwxt: () -> Unit
) {
    val scale = state.campusProfile.gpaScale
    val semesters = remember(state.grades) {
        state.grades.map { it.semester }.filter { it.isNotBlank() }.distinct().sortedDescending()
    }
    var selectedSemester by remember { mutableStateOf("") } // empty = all semesters
    val summary = remember(state.grades, scale, selectedSemester) {
        CampusLogic.summarizeGpa(state.grades, scale, selectedSemester.ifBlank { null })
    }

    var simulatorExpanded by remember { mutableStateOf(false) }
    var simCreditText by remember { mutableStateOf("4.0") }
    var simScoreText by remember { mutableStateOf("90") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (selectedSemester.isBlank()) "总加权平均绩点 (GPA)" else "$selectedSemester 学期 GPA",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        CampusLogic.formatMoney(summary.gpa),
                        style = MaterialTheme.typography.displaySmall
                    )
                    Column {
                        Text(
                            "已修 ${CampusLogic.formatDecimal(summary.passedCredits)} / ${CampusLogic.formatDecimal(summary.totalCredits)} 学分 · ${summary.courseCount} 门",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        summary.averageScore?.let { avg ->
                            Text(
                                "加权平均分：${CampusLogic.formatMoney(avg)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GpaScale.entries.forEach { item ->
                        FilterChip(
                            selected = scale == item,
                            onClick = { onScaleChange(item) },
                            label = { Text(item.label) }
                        )
                    }
                }
                Text(scale.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // What-If GPA Simulator
        Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { simulatorExpanded = !simulatorExpanded },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("目标绩点试算器", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("估算新课程考多少分对当前 GPA 的拉升/影响", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (simulatorExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
                }

                if (simulatorExpanded) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = simCreditText,
                            onValueChange = { simCreditText = it },
                            label = { Text("课程学分") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = simScoreText,
                            onValueChange = { simScoreText = it },
                            label = { Text("预计分数") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val c = simCreditText.trim().toDoubleOrNull()
                    val s = simScoreText.trim().toDoubleOrNull()
                    if (c != null && c > 0.0 && s != null && s in 0.0..150.0) {
                        val simulated = CampusLogic.summarizeGpa(
                            grades = state.grades,
                            scale = scale,
                            semesterFilter = selectedSemester.ifBlank { null },
                            hypotheticalCourse = c to s
                        )
                        val delta = simulated.gpa - summary.gpa
                        val deltaStr = (if (delta >= 0) "+" else "") + CampusLogic.formatMoney(delta)
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "试算后 GPA：${CampusLogic.formatMoney(simulated.gpa)}（变化 $deltaStr）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }

        // Grades list (collapsible card + per-semester accordion)
        var gradesCardExpanded by rememberSaveable { mutableStateOf(true) }
        var expandedSemesters by remember(semesters) {
            mutableStateOf(
                buildSet {
                    semesters.firstOrNull()?.let(::add)
                    if (state.grades.any { it.semester.isBlank() }) add("")
                }
            )
        }
        Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val visibleGrades = if (selectedSemester.isBlank()) state.grades else state.grades.filter { it.semester == selectedSemester }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { gradesCardExpanded = !gradesCardExpanded }
                    ) {
                        Text(
                            if (visibleGrades.isNotEmpty()) "成绩单（${visibleGrades.size}）" else "成绩单",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            if (gradesCardExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (gradesCardExpanded) "收起成绩单" else "展开成绩单",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onOpenJwxt) { Text("从教务导入") }
                    OutlinedButton(onClick = { onEditGrade(null) }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加成绩")
                    }
                }

                if (gradesCardExpanded) {
                    if (semesters.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = selectedSemester.isBlank(),
                                onClick = { selectedSemester = "" },
                                label = { Text("全部学期") }
                            )
                            semesters.forEach { sem ->
                                FilterChip(
                                    selected = selectedSemester == sem,
                                    onClick = { selectedSemester = sem },
                                    label = { Text(sem) }
                                )
                            }
                        }
                    }

                    if (visibleGrades.isEmpty()) {
                        Text(
                            "还没有录入或同步过成绩；可点击「添加成绩」手动录入核算绩点，或连校园网/VPN 后点「从教务导入」。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (selectedSemester.isBlank() && semesters.size > 1) {
                        val grouped = remember(visibleGrades) {
                            visibleGrades
                                .groupBy { it.semester }
                                .entries
                                .sortedByDescending { it.key.ifBlank { "0000" } }
                        }
                        grouped.forEachIndexed { groupIdx, (semKey, semGrades) ->
                            if (groupIdx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            val semExpanded = semKey in expandedSemesters
                            val semSummary = remember(semGrades, scale) {
                                CampusLogic.summarizeGpa(semGrades, scale, null)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        expandedSemesters = if (semExpanded) expandedSemesters - semKey else expandedSemesters + semKey
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        semKey.ifBlank { "未分学期" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "${semGrades.size} 门 · GPA ${CampusLogic.formatMoney(semSummary.gpa)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    if (semExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (semExpanded) {
                                semGrades.forEachIndexed { idx, g ->
                                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                    val numeric = g.scoreNumeric ?: CampusLogic.parseScoreNumeric(g.scoreText)
                                    val gp = CampusLogic.computeGradePoint(g.scoreText, numeric, scale, g.gradePoint)
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { onEditGrade(g) }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(g.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                            val sub = listOf(
                                                "${CampusLogic.formatDecimal(g.credit)} 学分",
                                                g.courseNature
                                            ).filter { it.isNotBlank() }.joinToString(" · ")
                                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                "${g.scoreText} · ${CampusLogic.formatDecimal(gp)} 绩点",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (g.includedInGpa) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                if (g.includedInGpa) "计入 GPA" else "未计 GPA（点按切换）",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.clickable { onToggleIncluded(g, !g.includedInGpa) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        visibleGrades.forEachIndexed { idx, g ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            val numeric = g.scoreNumeric ?: CampusLogic.parseScoreNumeric(g.scoreText)
                            val gp = CampusLogic.computeGradePoint(g.scoreText, numeric, scale, g.gradePoint)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onEditGrade(g) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(g.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                    val sub = listOf(
                                        "${CampusLogic.formatDecimal(g.credit)} 学分",
                                        g.semester,
                                        g.courseNature
                                    ).filter { it.isNotBlank() }.joinToString(" · ")
                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        "${g.scoreText} · ${CampusLogic.formatDecimal(gp)} 绩点",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (g.includedInGpa) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        if (g.includedInGpa) "计入 GPA" else "未计 GPA（点按切换）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.clickable { onToggleIncluded(g, !g.includedInGpa) }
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
