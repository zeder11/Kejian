package com.zeder11.kejian.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Checkbox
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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CampusScreen(
    state: UiState,
    viewModel: AppViewModel,
    onOpenPortal: (String) -> Unit,
    onOpenGuidedPortal: (GuidedPortalTask) -> Unit,
    onRecoverEcard: () -> Unit,
    onEditGrade: (GradeEntity?) -> Unit,
    onEditActivity: (CampusActivityEntity?) -> Unit,
    onEditRecord: (SecondClassRecordEntity?) -> Unit,
    message: (String) -> Unit,
    onEditing: (Boolean) -> Unit = {},
    tabReselect: Int = 0
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ecardSyncing by viewModel.ecardSyncing.collectAsState()
    val ecardSyncNotice by viewModel.ecardSyncNotice.collectAsState()
    var selectedSection by rememberSaveable { mutableIntStateOf(0) }
    // The outgoing LazyColumn can still be measured while a tab click is being processed.
    // Capture the section with its data so it cannot read a new index with the old dashboard.
    val section = selectedSection
    val narrowHeader = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 340
    var showCardHistoryDialog by remember { mutableStateOf(false) }
    var showConfigDialog by remember { mutableStateOf(false) }
    var showLoginSettings by remember { mutableStateOf(false) }
    var showPayCodeDialog by remember { mutableStateOf(false) }
    var payCodeStartInSetup by remember { mutableStateOf(false) }
    var pendingDeleteCard by remember { mutableStateOf<CardRecordEntity?>(null) }
    var pendingDeleteReading by remember { mutableStateOf<ElectricityReadingEntity?>(null) }
    var expandedScCategories by rememberSaveable {
        mutableStateOf(listOf(SecondClassCategory.MORAL, SecondClassCategory.LABOR))
    }
    var showingRecords by rememberSaveable { mutableStateOf(false) }
    var showRubricDialog by remember { mutableStateOf(false) }
    val profile = state.campusProfile
    val editing = showConfigDialog || showRubricDialog || showLoginSettings
    DisposableEffect(editing) {
        if (editing) onEditing(true)
        onDispose { if (editing) onEditing(false) }
    }
    val campusSections = rememberSaveableStateHolder()
    val secondClassDashboard = if (section == 2) remember(state.secondClassConfig, state.secondClassRecords) {
        SecondClassLogic.evaluate(state.secondClassConfig, state.secondClassRecords)
    } else null

    LaunchedEffect(section) {
        if (section == 0) {
            viewModel.syncEcardDirect(auto = true)
        }
    }

    campusSections.SaveableStateProvider(section) {
        val list = rememberTabListState(tabReselect)
        val grouped = remember(section, state.grades) {
            if (section == 1) state.grades.groupBy { it.semester }.toSortedMap(reverseOrder()) else emptyMap()
        }
        val semesters = remember(grouped) { grouped.keys.filter(String::isNotBlank) }
        var semester by rememberSaveable { mutableStateOf("") }
        val selected = semester.takeIf { it in semesters }.orEmpty()
        var transcriptOpen by rememberSaveable { mutableStateOf(true) }
        var expandedTerms by rememberSaveable(semesters) {
            mutableStateOf(listOfNotNull(semesters.firstOrNull(), ""))
        }

        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "campus-title") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Eyebrow("CAMPUS · SIT")
                        Spacer(Modifier.height(4.dp))
                        Text("校园生活", style = MaterialTheme.typography.headlineSmall)
                    }
                    OutlinedButton(onClick = { onOpenPortal("https://my.sit.edu.cn") }) {
                        Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("融合门户")
                    }
                }
            }
            stickyHeader(key = "campus-tabs") {
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, RoundedCornerShape(12.dp))
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("一卡通", "成绩", "第二课堂").forEachIndexed { index, title ->
                        FilterChip(
                            selected = section == index,
                            onClick = {
                                if (section == index) scope.launch { list.scrollToItem(0) }
                                else selectedSection = index
                            },
                            label = { Text(title) }
                        )
                    }
                }
            }

            if (section == 0) {
                // 1. Campus Card Hero Card
                item(key = "card") {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = LocalCardAlpha.current),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (narrowHeader) "一卡通余额" else "上海应用技术大学 · 一卡通",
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
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Filled.Settings, contentDescription = "校园卡与电费配置")
                                }
                            }

                            Column {
                                Text(
                                    if (profile.cardLastUpdated.isBlank() && profile.cardBalance == 0.0) "余额待同步"
                                else "¥ ${CampusLogic.formatMoney(profile.cardBalance)}",
                                    style = MaterialTheme.typography.displaySmall
                                )
                                Text(
                                    if (profile.cardLastUpdated.isNotBlank()) {
                                        val shortTs = profile.cardLastUpdated.replace('T', ' ').let { ts ->
                                            if (ts.length >= 16) ts.substring(5, 16) else ts
                                        }
                                        "上次余额记录 · $shortTs"
                                    } else {
                                        if (profile.cardBalance != 0.0) "本地余额 · 更新时间未知" else "点「同步」获取余额与流水"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (profile.lastSyncIncompleteHint.isNotBlank() && ecardSyncNotice?.needsLogin != true) {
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
                item(key = "electricity") {
                    val electricitySummary = remember(state.electricityReadings, profile) {
                        CampusLogic.analyzeElectricity(state.electricityReadings, profile)
                    }
                    val cardAlpha = LocalCardAlpha.current
                    Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = cardAlpha), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val latest = electricitySummary.latest
                            val syncedRoomLabel = latest?.roomLabel?.trim().orEmpty()
                            val configuredRoomLabel = profile.dormRoomLabel.trim()
                            val dormHeadline = when {
                                configuredRoomLabel.isBlank() && syncedRoomLabel.isBlank() ->
                                    "未绑定宿舍 · 同步一卡通可自动获取，或点设置填写"
                                configuredRoomLabel.isBlank() -> syncedRoomLabel
                                syncedRoomLabel.isNotBlank() && latest?.note == "电子校园卡同步" && syncedRoomLabel != configuredRoomLabel ->
                                    "$syncedRoomLabel · 配置：$configuredRoomLabel"
                                else -> configuredRoomLabel
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("宿舍电费看板", style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        dormHeadline,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { showConfigDialog = true }) { Text("设置") }
                            }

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
                item(key = "gpa-summary") {
                    GpaSection(state, selected, viewModel::setGpaScale)
                }
                item(key = "transcript-head") {
                    TranscriptHeader(
                        count = if (selected.isEmpty()) state.grades.size else grouped[selected].orEmpty().size,
                        expanded = transcriptOpen,
                        onToggle = { transcriptOpen = !transcriptOpen },
                        semesters = semesters,
                        selection = selected,
                        onSelect = { semester = it },
                        onEditGrade = onEditGrade,
                        onOpenJwxt = { onOpenGuidedPortal(GuidedPortalTask.JWXT_GRADES) }
                    )
                }
                if (transcriptOpen) {
                    val groupByTerm = selected.isEmpty() && grouped.size > 1
                    grouped.forEach { (term, grades) ->
                        if (selected.isNotEmpty() && term != selected) return@forEach
                        val open = term in expandedTerms
                        if (groupByTerm) {
                            item(key = "term:$term", contentType = "term") {
                                SemesterHeading(term, grades, profile.gpaScale, open) {
                                    expandedTerms = if (open) expandedTerms - term else expandedTerms + term
                                }
                            }
                        }
                        if (!groupByTerm || open) {
                            items(grades, key = { "grade:${it.id}" }, contentType = { "grade" }) { grade ->
                                GradeRow(grade, profile.gpaScale, onEditGrade, viewModel::setGradeIncludedInGpa)
                            }
                        }
                    }
                }
            } else {
                secondClassSection(
                    state = state,
                    dashboard = requireNotNull(secondClassDashboard),
                    showingRecords = showingRecords,
                    onShowRecords = { showingRecords = it },
                    expandedCategories = expandedScCategories.toSet(),
                    onToggleCategory = { cat ->
                        expandedScCategories = if (cat in expandedScCategories) {
                            expandedScCategories - cat
                        } else {
                            expandedScCategories + cat
                        }
                    },
                    onOpenXgSyncAll = { onOpenGuidedPortal(GuidedPortalTask.SECOND_CLASS_ALL) },
                    onOpenRubricSettings = { showRubricDialog = true },
                    onEditRecord = onEditRecord,
                    onEditActivity = onEditActivity,
                )
            }
        }
    }

    if (showRubricDialog) {
        SecondClassRubricDialog(
            current = state.secondClassConfig.rubric,
            onDismiss = { showRubricDialog = false },
            onSave = { rubric ->
                scope.launch {
                    viewModel.saveSecondClassRubric(rubric)
                        .onSuccess { message("第二课堂培养方案已保存") }
                        .onFailure { message("培养方案未能保存，请重试") }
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
        val original = remember { profile }
        CampusConfigDialog(
            profile = original,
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
                viewModel.saveCampusSettings(updated, original).also { res ->
                    if (res.isSuccess) message("校园卡与电费配置已保存")
                }
            }
        )
    }

    if (EcardPaymentCodeClient.hasKey() && showPayCodeDialog) {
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
private fun GpaSection(state: UiState, effectiveSemester: String, onScaleChange: (GpaScale) -> Unit) {
    val scale = state.campusProfile.gpaScale
    val narrow = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 380
    val summary = remember(state.grades, scale, effectiveSemester) {
        CampusLogic.summarizeGpa(state.grades, scale, effectiveSemester.ifBlank { null })
    }

    var simulatorExpanded by rememberSaveable { mutableStateOf(false) }
    var simCreditText by rememberSaveable { mutableStateOf("4.0") }
    var simScoreText by rememberSaveable { mutableStateOf("90") }
    var goalText by rememberSaveable { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = LocalCardAlpha.current),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (effectiveSemester.isBlank()) "总加权平均绩点 (GPA)" else "$effectiveSemester 学期 GPA",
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
                            "已修 ${CampusLogic.formatDecimal(summary.passedCredits)} / ${CampusLogic.formatDecimal(summary.totalCredits)} 学分" +
                                (if (narrow) "\n" else " · ") + "${summary.courseCount} 门",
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
                        Text(if (scale == GpaScale.CUSTOM_STORED) "新课按上应大 4.0 估算，已修课用原绩点" else "试算成绩或反推目标绩点", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (simulatorExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
                }

                if (simulatorExpanded) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = simCreditText,
                            onValueChange = { simCreditText = normalizeEditorNumber(it) },
                            label = { Text("课程学分") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = simScoreText,
                            onValueChange = { simScoreText = normalizeEditorNumber(it) },
                            label = { Text("预计分数") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val c = simCreditText.trim().toDoubleOrNull()
                    val s = simScoreText.trim().toDoubleOrNull()
                    if (c != null && c.isFinite() && c > 0.0 && s != null && s in 0.0..150.0) {
                        val simulated = remember(state.grades, scale, effectiveSemester, c, s) {
                            CampusLogic.summarizeGpa(
                                grades = state.grades, scale = scale,
                                semesterFilter = effectiveSemester.ifBlank { null },
                                hypotheticalCourse = c to s
                            )
                        }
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
                    } else {
                        Text(
                            if (c == null || !c.isFinite() || c <= 0.0) "课程学分需大于 0" else "预计分数请填 0 到 150",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (scale != GpaScale.CUSTOM_STORED) {
                        OutlinedTextField(
                            value = goalText,
                            onValueChange = { goalText = normalizeEditorNumber(it) },
                            label = { Text("目标 GPA（选填）") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (goalText.isNotBlank()) {
                            val result = remember(state.grades, scale, effectiveSemester, c, goalText) {
                                CampusLogic.gpaTarget(state.grades, scale, effectiveSemester,
                                    c ?: 0.0, goalText.trim().toDoubleOrNull() ?: Double.NaN)
                            }
                            val scope = effectiveSemester.ifBlank { "全部学期" }
                            val hint = when {
                                result == null -> "请输入正学分和当前绩点制范围内的目标"
                                !result.reachable -> "$scope · 新增 $simCreditText 学分即使拿满绩点也达不到目标"
                                result.required == 0.0 -> "$scope · 新增 $simCreditText 学分按零绩点计也能达到目标"
                                else -> "$scope · 新增 $simCreditText 学分需平均至少 ${CampusLogic.formatMoney(result.required)} 绩点"
                            }
                            Text(hint, style = MaterialTheme.typography.bodyMedium)
                            Text("反推只使用上方学分和目标，不计入预计分数。结果按计入 GPA 的课程估算。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    semesters: List<String>,
    selection: String,
    onSelect: (String) -> Unit,
    onEditGrade: (GradeEntity?) -> Unit,
    onOpenJwxt: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            val compact = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 400
            val actions: @Composable () -> Unit = {
                TextButton(onClick = onOpenJwxt) { Text("从教务导入") }
                OutlinedButton(onClick = { onEditGrade(null) }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加成绩")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(onClick = onToggle).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (count > 0) "成绩单（$count）" else "成绩单", style = MaterialTheme.typography.titleLarge)
                    Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "收起成绩单" else "展开成绩单")
                }
                if (!compact) actions()
            }
            if (compact) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
            if (expanded && semesters.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = selection.isEmpty(), onClick = { onSelect("") }, label = { Text("全部学期") })
                    semesters.forEach { term ->
                        FilterChip(selected = selection == term, onClick = { onSelect(term) }, label = { Text(term) })
                    }
                }
            }
            if (expanded && count == 0) {
                Text("暂无成绩。可以从教务导入，或手动添加成绩。", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SemesterHeading(term: String, grades: List<GradeEntity>, scale: GpaScale, open: Boolean, onToggle: () -> Unit) {
    val summary = remember(grades, scale) { CampusLogic.summarizeGpa(grades, scale, null) }
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(term.ifBlank { "未分学期" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("${grades.size} 门 · GPA ${CampusLogic.formatMoney(summary.gpa)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (open) "收起学期" else "展开学期")
        }
    }
}

@Composable
private fun GradeRow(
    grade: GradeEntity,
    scale: GpaScale,
    onEdit: (GradeEntity) -> Unit,
    onToggle: (GradeEntity, Boolean) -> Unit
) {
    val numeric = grade.scoreNumeric ?: CampusLogic.parseScoreNumeric(grade.scoreText)
    val gp = CampusLogic.computeGradePoint(grade.scoreText, numeric, scale, grade.gradePoint)
    val sub = listOf("${CampusLogic.formatDecimal(grade.credit)} 学分", grade.semester, grade.courseNature)
        .filter(String::isNotBlank).joinToString(" · ")
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = LocalCardAlpha.current),
        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable { onEdit(grade) }
    ) {
        Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1.25f)) {
                Text(grade.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text("${grade.scoreText} · ${CampusLogic.formatDecimal(gp)} 绩点", style = MaterialTheme.typography.labelLarge,
                    color = if (grade.includedInGpa) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.toggleable(
                        value = grade.includedInGpa,
                        role = Role.Checkbox,
                        onValueChange = { onToggle(grade, it) }
                    ).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = grade.includedInGpa, onCheckedChange = null)
                    Spacer(Modifier.width(4.dp))
                    Text("计入 GPA", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
