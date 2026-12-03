package com.zeder11.kejian.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.abs

private val WheelItemHeight = 40.dp
private val WheelViewportHeight = 196.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun WeekPickerSheet(
    selectedWeek: Int,
    actualCurrentWeek: Int,
    totalWeeks: Int,
    firstWeekMonday: LocalDate,
    onSelectWeek: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val safeTotal = totalWeeks.coerceAtLeast(1)
    var draftWeek by remember(selectedWeek, safeTotal) { mutableIntStateOf(selectedWeek.coerceIn(1, safeTotal)) }
    var inputText by remember(selectedWeek, safeTotal) { mutableStateOf(selectedWeek.coerceIn(1, safeTotal).toString()) }
    var inputError by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (draftWeek - 1).coerceIn(0, safeTotal - 1))
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
    var wheelTarget by remember { mutableStateOf<Int?>(null) }

    val centeredIndex by remember(safeTotal) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) return@derivedStateOf (draftWeek - 1).coerceIn(0, safeTotal - 1)
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            visible.minByOrNull { abs((it.offset + it.size / 2) - center) }?.index
                ?: (draftWeek - 1).coerceIn(0, safeTotal - 1)
        }
    }

    val requestedWheelIndex = wheelTarget
    LaunchedEffect(listState, requestedWheelIndex) {
        if (requestedWheelIndex != null) {
            try {
                listState.scrollToItem(requestedWheelIndex)
            } finally {
                if (wheelTarget == requestedWheelIndex) wheelTarget = null
            }
        }
    }

    LaunchedEffect(listState, safeTotal) {
        var wasScrolling = false
        snapshotFlow { Triple(centeredIndex, listState.isScrollInProgress, wheelTarget != null) }
            .collect { (idx, scrolling, programmatic) ->
                if (programmatic || wheelTarget != null) {
                    wasScrolling = false
                    return@collect
                }
                val justSettled = wasScrolling && !scrolling
                wasScrolling = scrolling
                if (scrolling || justSettled) {
                    val week = (idx + 1).coerceIn(1, safeTotal)
                    if (week != draftWeek) {
                        draftWeek = week
                        inputText = week.toString()
                        inputError = null
                    }
                }
            }
    }

    fun jumpByInput() {
        val parsed = inputText.trim().toIntOrNull()
        if (parsed == null || parsed !in 1..safeTotal) {
            inputError = "请输入 1 到 $safeTotal 之间的周数"
        } else {
            onSelectWeek(parsed)
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("快速切换周次", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (draftWeek != actualCurrentWeek && actualCurrentWeek in 1..safeTotal) {
                    TextButton(onClick = {
                        draftWeek = actualCurrentWeek
                        inputText = actualCurrentWeek.toString()
                        inputError = null
                        wheelTarget = actualCurrentWeek - 1
                    }) {
                        Text("回到第 $actualCurrentWeek 周（本周）")
                    }
                }
            }

            // Alarm-clock style snap wheel
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(WheelViewportHeight)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(WheelItemHeight)
                ) {}

                LazyColumn(
                    state = listState,
                    flingBehavior = snapFling,
                    contentPadding = PaddingValues(vertical = (WheelViewportHeight - WheelItemHeight) / 2),
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = "周次滚轮" }
                ) {
                    items(safeTotal, key = { it + 1 }) { index ->
                        val week = index + 1
                        val mon = firstWeekMonday.plusWeeks((week - 1).toLong())
                        val sun = mon.plusDays(6)
                        val isCenter = week == draftWeek
                        val distance = abs(week - draftWeek)
                        val itemAlpha = when (distance) {
                            0 -> 1f
                            1 -> 0.62f
                            else -> 0.35f
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(WheelItemHeight)
                                .clickable {
                                    draftWeek = week
                                    inputText = week.toString()
                                    inputError = null
                                    wheelTarget = index
                                }
                                .padding(horizontal = 18.dp)
                                .alpha(itemAlpha),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "第 $week 周",
                                style = if (isCenter) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCenter) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.weight(1f))
                            if (week == actualCurrentWeek) {
                                Text(
                                    "本周 · ",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                "${mon.monthValue}/${mon.dayOfMonth}–${sun.monthValue}/${sun.dayOfMonth}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isCenter) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Manual input row
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = {
                        inputText = it.filter(Char::isDigit).take(2)
                        inputError = null
                        val parsed = inputText.toIntOrNull()
                        if (parsed != null && parsed in 1..safeTotal && parsed != draftWeek) {
                            draftWeek = parsed
                            wheelTarget = parsed - 1
                        }
                    },
                    label = { Text("手动输入周数") },
                    placeholder = { Text("1–$safeTotal") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { jumpByInput() }),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { jumpByInput() }) {
                    Text("跳转")
                }
            }
            if (inputError != null) {
                Text(
                    inputError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("取消")
                }
                Button(
                    onClick = {
                        onSelectWeek(draftWeek)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("切换到第 $draftWeek 周")
                }
            }
        }
    }
}
