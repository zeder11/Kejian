package com.zeder11.kejian.widget

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.logic.ClassOccurrence
import com.zeder11.kejian.logic.SecondClassLogic
import java.time.LocalDateTime
import java.time.LocalTime

internal fun todayWidgetBadge(classes: Int, exams: Int, activities: Int, skipped: Boolean): String = when {
    exams > 0 -> listOfNotNull(
        "$exams 场考试",
        if (classes > 0) "$classes 节课" else null,
        if (activities > 0) "$activities 活动" else null
    ).joinToString(" · ")
    classes > 0 && activities > 0 -> "今日 $classes 节 · $activities 活动"
    activities > 0 -> "$activities 项活动"
    skipped -> "放假停课"
    classes == 0 -> "今日无课"
    else -> "今日 $classes 节"
}

/** Same-day secondary line. Never show the featured item itself or an already ended overlap. */
internal fun widgetFollowUp(
    now: LocalDateTime,
    classes: List<ClassOccurrence>,
    activities: List<CampusActivityEntity>,
    exams: List<ExamEntity>,
    featuredSessionId: String? = null,
    featuredActivityId: String? = null,
    featuredExamId: String? = null
): String? {
    val time = now.toLocalTime()
    val today = now.toLocalDate()
    val dateText = today.toString()
    var first: LocalTime? = null
    var hint: String? = null
    fun consider(start: LocalTime, end: LocalTime, title: String) {
        if (end <= time || end <= start || first?.let { it <= start } == true) return
        first = start
        val whenText = if (start <= time) "同时进行" else "之后"
        hint = "$whenText $start $title"
    }
    // Prefer the exam on a tie. Activity dates include only actual scheduled events.
    for (exam in exams) {
        if (exam.id == featuredExamId || exam.date != dateText) continue
        val start = runCatching { LocalTime.parse(exam.startTime) }.getOrNull() ?: continue
        val end = runCatching { LocalTime.parse(exam.endTime) }.getOrNull() ?: continue
        consider(start, end, "考试·${exam.title}")
    }
    val remaining = classes.count { it.session.id != featuredSessionId && it.start > time }
    for (occ in classes) {
        if (occ.session.id == featuredSessionId) continue
        val suffix = if (featuredSessionId != null && occ.start > time) "（今天还剩 $remaining 节）" else ""
        consider(occ.start, occ.end, occ.course.name + suffix)
    }
    for (activity in activities) {
        if (activity.id == featuredActivityId || !SecondClassLogic.isSchedulable(activity)) continue
        val window = SecondClassLogic.parseActivityWindow(activity) ?: continue
        if (window.date == today) consider(window.start, window.end, "活动·${activity.title}")
    }
    return hint
}
