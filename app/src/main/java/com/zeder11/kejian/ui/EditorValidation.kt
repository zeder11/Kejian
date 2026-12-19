package com.zeder11.kejian.ui

import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.logic.DaySchedulePlan
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassLogic
import java.time.LocalDate
import java.time.LocalTime

internal enum class EditorField {
    NAME, DATE, START, END, CREDITS, SCORE, POINT, START_WEEK, END_WEEK, START_PERIOD, END_PERIOD, WEEKS
}

internal data class EditorError(val field: EditorField, val message: String, val session: Int? = null)

// Preserve malformed input for correction. Dropping non-digits can turn e.g. "-1" into a valid period.
internal fun normalizeEditorNumber(raw: String): String = buildString(raw.length) {
    for (c in raw) append(
        when (c) {
            in '０'..'９' -> '0' + (c - '０')
            '．' -> '.'
            '－' -> '-'
            '：' -> ':'
            else -> c
        }
    )
}

private val shortDate = Regex("""(\d{4})([-/])(\d{1,2})\2(\d{1,2})""")
private val writtenDate = Regex("""(\d{4})年(\d{1,2})月(\d{1,2})日""")
private val shortTime = Regex("""(\d{1,2}):?(\d{2})""")

// Accept common keyboard shortcuts only at validation/save. Never silently roll an invalid day forward.
internal fun editorDate(raw: String): String {
    val text = normalizeEditorNumber(raw.trim())
    if (text.length == 10 && text[4] == '-' && text[7] == '-') return text
    val parts = when {
        text.length == 8 && text.all { it in '0'..'9' } -> listOf(text.take(4), text.substring(4, 6), text.takeLast(2))
        else -> shortDate.matchEntire(text)?.groupValues?.let { listOf(it[1], it[3], it[4]) }
            ?: writtenDate.matchEntire(text)?.groupValues?.drop(1) ?: return text
    }
    return runCatching { LocalDate.of(parts[0].toInt(), parts[1].toInt(), parts[2].toInt()).toString() }
        .getOrDefault(text)
}

internal fun editorTime(raw: String): String {
    val text = normalizeEditorNumber(raw.trim())
    val (hours, minutes) = shortTime.matchEntire(text)?.destructured ?: return text
    return runCatching { LocalTime.of(hours.toInt(), minutes.toInt()).toString() }.getOrDefault(text)
}

// ExamEntity is written at minute precision, even if a pasted value contains seconds.
internal fun examMinute(raw: String): LocalTime = LocalTime.parse(editorTime(raw)).withSecond(0).withNano(0)

internal fun CourseInput.editorError(periodCount: Int, totalWeeks: Int): EditorError? {
    if (name.isBlank()) {
        return EditorError(EditorField.NAME, if (kind == CourseKind.ACTIVITY) "请填写活动名称" else "请填写课程名")
    }
    if (kind == CourseKind.ONLINE) {
        if (startWeek !in 1..totalWeeks) return EditorError(EditorField.START_WEEK, "起始周请在 1 到 $totalWeeks 之间")
        if (endWeek !in startWeek..totalWeeks) {
            return EditorError(EditorField.END_WEEK, "结束周必须不早于起始周且不超过 $totalWeeks")
        }
        if (deadlineDate.isNotBlank() && runCatching { LocalDate.parse(deadlineDate.trim()) }.isFailure) {
            return EditorError(EditorField.DATE, "截止日期请写成 2026-12-20")
        }
        return null
    }
    sessions.forEachIndexed { index, item ->
        val label = "第 ${index + 1} 个上课时间的"
        if (item.startPeriod !in 1..periodCount) {
            return EditorError(EditorField.START_PERIOD, "${label}开始节次必须在 1 到 $periodCount 之间", index)
        }
        if (item.endPeriod !in 1..periodCount) {
            return EditorError(EditorField.END_PERIOD, "${label}结束节次必须在 1 到 $periodCount 之间", index)
        }
        if (item.endPeriod < item.startPeriod) {
            return EditorError(EditorField.END_PERIOD, "${label}结束节次不能小于开始节次", index)
        }
        val weeks = ScheduleLogic.parseWeeks(item.weekText, totalWeeks).getOrElse {
            return EditorError(EditorField.WEEKS, it.message ?: "请检查上课周次", index)
        }
        val session = SessionEntity(item.id, id.orEmpty(), item.weekday, item.startPeriod, item.endPeriod, item.weekType, weeks)
        if (ScheduleLogic.effectiveWeeks(session).isEmpty()) {
            return EditorError(EditorField.WEEKS, "单双周规则过滤后没有任何上课周", index)
        }
    }
    return null
}

internal fun GradeInput.editorError(): EditorError? {
    if (name.isBlank()) return EditorError(EditorField.NAME, "请填写课程名称")
    val credit = creditText.trim().toDoubleOrNull()
    if (credit == null || !credit.isFinite() || credit <= 0 || credit > 30) {
        return EditorError(EditorField.CREDITS, "学分须大于 0 且不超过 30，例如 3.0")
    }
    if (scoreText.isBlank()) return EditorError(EditorField.SCORE, "请填写成绩，例如 88 或 良")
    val point = customPointText.trim().toDoubleOrNull()
    if (customPointText.isNotBlank() && (point == null || !point.isFinite() || point !in 0.0..6.0)) {
        return EditorError(EditorField.POINT, "绩点请填 0 到 6 之间的数字")
    }
    return null
}

internal fun scheduleEditorError(
    date: String, start: String, end: String, optional: Boolean
): EditorError? {
    if (optional && date.isBlank() && start.isBlank() && end.isBlank()) return null
    val hint = if (optional) "，待安排可将日期和时间全部留空" else ""
    if (date.isBlank()) return EditorError(EditorField.DATE, "请选择日期$hint")
    if (start.isBlank()) return EditorError(EditorField.START, "请选择开始时间$hint")
    if (end.isBlank()) return EditorError(EditorField.END, "请选择结束时间$hint")
    val result = SecondClassLogic.validateCampusActivityScheduleInput(editorDate(date), editorTime(start), editorTime(end))
    val failure = result.exceptionOrNull() ?: run {
        if (!optional && !examMinute(end).isAfter(examMinute(start))) {
            return EditorError(EditorField.END, "考试按分钟保存，结束时间须晚于开始时间")
        }
        return null
    }
    val field = when {
        runCatching { LocalDate.parse(editorDate(date)) }.isFailure -> EditorField.DATE
        runCatching { LocalTime.parse(editorTime(start)) }.isFailure -> EditorField.START
        else -> EditorField.END
    }
    return EditorError(field, failure.message ?: "请检查日期和时间")
}

internal fun secondClassCreditsError(raw: String, optional: Boolean): EditorError? {
    if (optional && raw.isBlank()) return null
    if (SecondClassLogic.parseCreditsScaled(raw) != null) return null
    return EditorError(EditorField.CREDITS, "学分请填 0 到 1000 之间的数字，例如 0.15")
}

internal fun CourseInput.replacementWarning(course: CourseEntity?, originalIds: Set<String>): String? {
    if (course == null) return null
    if (course.kind == CourseKind.ONLINE && kind != CourseKind.ONLINE) {
        return "改为固定时段后，原来的线上学习计划和进度将被移除。"
    }
    val removed = (originalIds - sessions.map { it.id }.toSet()).size
    if (removed == 0) return null
    return "保存后将删除 $removed 个原有时段及其单次调课设置，操作不可撤销。"
}

// A makeup column displays the source day's timetable, not the weekday in its heading.
internal fun DaySchedulePlan.emptySlot(
    clickedPeriod: Int,
    sessions: List<SessionEntity>,
    periodCount: Int,
    totalWeeks: Int
): SessionInput? {
    val week = effectiveWeek ?: return null
    val weekday = effectiveWeekday ?: return null
    if (week !in 1..totalWeeks || weekday !in 1..7 || clickedPeriod !in 1..periodCount ||
        dayOverride?.type == DayOverrideType.SKIP
    ) return null
    val (start, end) = ScheduleLogic.suggestPeriodRange(clickedPeriod, weekday, week, sessions, periodCount)
    return SessionInput(
        weekday = weekday, startPeriod = start, endPeriod = end,
        weekType = WeekType.ALL, weekText = "1-$totalWeeks"
    )
}

internal fun DaySchedulePlan.makeupHint(): String? {
    if (dayOverride?.type != DayOverrideType.MAKEUP || effectiveWeek == null || effectiveWeekday == null) return null
    return "${date.monthValue}/${date.dayOfMonth} 补第 $effectiveWeek 周${weekdayName(effectiveWeekday)}的课，新增课程按常规课表排入所选周次。"
}

internal fun SessionInput.prefillCaption(totalWeeks: Int): String {
    val periods = if (startPeriod == endPeriod) "$startPeriod" else "$startPeriod–$endPeriod"
    val weeks = ScheduleLogic.parseWeeks(weekText.ifBlank { "1-$totalWeeks" }, totalWeeks).getOrDefault(emptyList())
    val session = SessionEntity(id, "", weekday, startPeriod, endPeriod, weekType, weeks)
    return "初始预填 · ${weekdayName(weekday)}第 $periods 节 · ${formatWeeks(session)}"
}

/** Resolve one-day edits and new ranges before asking about replacing any local rules. */
internal fun DayOverrideInput.rowsFor(settings: SemesterSettings, original: DayOverrideEntity?): List<DayOverrideEntity> {
    require(editingOriginalDate == original?.date) { "编辑对象已变化，请重新打开调休" }
    fun date(text: String, field: String): LocalDate = runCatching { LocalDate.parse(editorDate(text)) }
        .getOrElse { error("请检查$field，例如 2026-10-01") }
    val start = date(startDateText, "调休日期")
    if (type == DayOverrideType.SKIP) {
        val end = if (original == null && endDateText.isNotBlank()) date(endDateText, "结束日期") else start
        val span = end.toEpochDay() - start.toEpochDay()
        require(span >= 0) { "结束日期不能早于开始日期" }
        require(span < 31) { "单次连续放假最多支持 31 天，请分段添加" }
        return List(span.toInt() + 1) { offset ->
            DayOverrideEntity(start.plusDays(offset.toLong()).toString(), type, note = note.trim())
        }
    }
    require(targetWeek in 1..settings.totalWeeks) { "目标周次请在 1 到 ${settings.totalWeeks} 之间" }
    require(targetWeekday in 1..7) { "请选择要补的星期" }
    val target = targetDateText.takeIf { it.isNotBlank() }?.let { date(it, "被补课日期") }
    // Keep legacy manual mappings intact when only changing their notes.
    if (target != null && (original == null || target.toString() != original.targetDate ||
            targetWeek != original.targetWeek || targetWeekday != original.targetWeekday)) {
        val mapped = ScheduleLogic.teachingWeek(target, LocalDate.parse(settings.firstWeekMonday))
        require(mapped in 1..settings.totalWeeks && mapped == targetWeek && target.dayOfWeek.value == targetWeekday) {
            "被补课日期与本学期的周次不符，请重新选日期，或留空并指定周次和星期"
        }
    }
    return listOf(DayOverrideEntity(start.toString(), type, targetWeek, targetWeekday, target?.toString().orEmpty(), note.trim()))
}
