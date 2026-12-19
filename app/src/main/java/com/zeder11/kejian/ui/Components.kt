package com.zeder11.kejian.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.logic.ScheduleLogic

/** Re-tapping the active tab returns to the top. Re-entering a tab restores its saved scroll. */
@Composable
internal fun rememberTabListState(reselect: Int): LazyListState {
    val list = rememberLazyListState()
    val onEntry = remember { reselect }
    if (reselect != onEntry) LaunchedEffect(reselect) { list.scrollToItem(0) }
    return list
}

/** Refresh immediately on unlock, then align to the next minute only while visible. */
@Composable
internal fun rememberScheduleTime(): LocalDateTime {
    val owner = LocalLifecycleOwner.current
    return produceState(remember(owner) { LocalDateTime.now() }, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = LocalDateTime.now()
                delay((60_000L - System.currentTimeMillis() % 60_000L).coerceIn(1_000L, 60_000L))
            }
        }
    }.value
}

@Composable
internal fun PendingExamNotice(titles: List<String>) {
    if (titles.isEmpty()) return
    Text(
        "待核对 · 上次完整同步中「${titles.distinct().joinToString("」「")}」还有同名待定项。已保留现有场次和提醒，请以教务安排为准。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun courseColor(index: Int): Color {
    val colors = if (isSystemInDarkTheme()) CourseDark else CourseLight
    return colors[((index % colors.size) + colors.size) % colors.size]
}

fun weekdayName(day: Int): String = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[(day - 1).coerceIn(0, 6)]

fun weekdayShort(day: Int): String = listOf("一", "二", "三", "四", "五", "六", "日")[(day - 1).coerceIn(0, 6)]

internal fun examCountLabel(upcoming: Int, pending: Int, finished: Int = 0): String =
    buildList {
        if (upcoming > 0 || pending == 0) add("$upcoming 场待考")
        if (pending > 0) add("$pending 场待定")
        if (finished > 0) add("$finished 场已考完")
    }.joinToString(" · ")

@Composable
internal fun PendingExamRow(title: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f).padding(end = 10.dp), style = MaterialTheme.typography.titleMedium)
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
            Text(
                "待定",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

fun formatExamCountdown(
    date: java.time.LocalDate,
    start: java.time.LocalTime,
    end: java.time.LocalTime,
    now: java.time.LocalDateTime
): String {
    val startAt = date.atTime(start)
    val endAt = date.atTime(end)
    val today = now.toLocalDate()
    return when {
        !now.isBefore(startAt) && now.isBefore(endAt) -> {
            val mins = ((java.time.temporal.ChronoUnit.SECONDS.between(now, endAt) + 59) / 60).coerceAtLeast(1)
            "正在考试 · 剩 $mins 分钟"
        }
        date == today && now.isBefore(startAt) -> {
            val totalMins = ((java.time.temporal.ChronoUnit.SECONDS.between(now, startAt) + 59) / 60).coerceAtLeast(1)
            if (totalMins < 120) "今天 · $totalMins 分钟后" else "今天 ${start}"
        }
        date == today.plusDays(1) -> "明天 ${start}"
        else -> {
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, date).coerceAtLeast(1)
            "还有 $days 天"
        }
    }
}

fun formatWeeks(session: SessionEntity): String {
    val body = ScheduleLogic.formatWeekRanges(session.weeks, dash = "–", separator = "、")
    if (body.isEmpty()) return "无周次"
    val suffix = when (session.weekType) {
        WeekType.ALL -> ""
        WeekType.ODD -> " · 单周"
        WeekType.EVEN -> " · 双周"
    }
    return "$body 周$suffix"
}

@Composable
fun Eyebrow(text: String, trailing: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
