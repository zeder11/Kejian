package com.zeder11.kejian.data

import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassLogic
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Exports a semester schedule (classes, makeup/skip day overrides, single-session adjustments, and exams)
 * into a standard RFC 5545 `.ics` calendar string in the `Asia/Shanghai` timezone.
 */
object IcsScheduleExporter {
    const val TIMEZONE_ID = "Asia/Shanghai"

    private val dateCompactFmt = DateTimeFormatter.BASIC_ISO_DATE
    private val utcStampFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US)

    fun export(
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList(),
        exams: List<ExamEntity> = emptyList(),
        campusActivities: List<CampusActivityEntity> = emptyList(),
        calendarName: String = "课间课表",
        exportedAtUtc: Instant = Instant.now()
    ): String {
        val dtStamp = utcStampFmt.format(exportedAtUtc.atOffset(ZoneOffset.UTC))
        val firstMonday = runCatching { LocalDate.parse(settings.firstWeekMonday) }.getOrNull()

        val candidateDates = linkedSetOf<LocalDate>()
        if (firstMonday != null) {
            val totalDays = settings.totalWeeks.coerceIn(1, 60) * 7
            for (dayOffset in 0 until totalDays) {
                candidateDates += firstMonday.plusDays(dayOffset.toLong())
            }
        }
        dayOverrides.forEach { ov ->
            runCatching { LocalDate.parse(ov.date) }.getOrNull()?.let { candidateDates += it }
        }
        val sortedDates = candidateDates.sorted()

        val lines = mutableListOf<String>()
        lines += "BEGIN:VCALENDAR"
        lines += "VERSION:2.0"
        lines += "PRODID:-//KeJian//SIT Schedule 0.6.0//ZH"
        lines += "CALSCALE:GREGORIAN"
        lines += "METHOD:PUBLISH"
        lines += "X-WR-CALNAME:${escapeText(calendarName)}"
        lines += "X-WR-TIMEZONE:$TIMEZONE_ID"
        lines += "BEGIN:VTIMEZONE"
        lines += "TZID:$TIMEZONE_ID"
        lines += "BEGIN:STANDARD"
        lines += "TZOFFSETFROM:+0800"
        lines += "TZOFFSETTO:+0800"
        lines += "TZNAME:CST"
        lines += "DTSTART:19700101T000000"
        lines += "END:STANDARD"
        lines += "END:VTIMEZONE"

        for (date in sortedDates) {
            val plan = ScheduleLogic.planForDate(
                date = date,
                courses = courses,
                sessions = sessions,
                settings = settings,
                dayOverrides = dayOverrides,
                sessionExceptions = sessionExceptions
            )
            if (plan.occurrences.isEmpty()) continue
            val compactDate = date.format(dateCompactFmt)
            for (occ in plan.occurrences) {
                lines += "BEGIN:VEVENT"
                lines += "UID:kejian-class-${sanitizeUidPart(occ.session.id)}-$compactDate@kejian.sit"
                lines += "DTSTAMP:$dtStamp"
                lines += "DTSTART;TZID=$TIMEZONE_ID:${compactDate}T${formatHhMmSs(occ.start)}"
                lines += "DTEND;TZID=$TIMEZONE_ID:${compactDate}T${formatHhMmSs(occ.end)}"
                lines += "SUMMARY:${escapeText(occ.course.name)}"
                if (occ.effectiveLocation.isNotBlank()) {
                    lines += "LOCATION:${escapeText(occ.effectiveLocation)}"
                }
                val descParts = buildList {
                    val weekStr = plan.effectiveWeek?.let { "第 $it 周" } ?: ""
                    val periodStr = "第 ${occ.session.startPeriod}-${occ.session.endPeriod} 节"
                    add(listOf(weekStr, periodStr).filter { it.isNotBlank() }.joinToString(" · "))
                    if (occ.course.teacher.isNotBlank()) add("教师：${occ.course.teacher}")
                    if (plan.dayOverride?.type == DayOverrideType.MAKEUP) {
                        val note = plan.dayOverride.note.trim()
                        add(if (note.isNotBlank()) "调休补课（$note）" else "调休补课")
                    }
                    if (occ.hasLocationOverride) add("当日临时更换教室")
                    if (occ.course.note.isNotBlank()) add("备注：${occ.course.note}")
                }
                if (descParts.isNotEmpty()) {
                    lines += "DESCRIPTION:${escapeText(descParts.joinToString("\n"))}"
                }
                lines += "END:VEVENT"
            }
        }

        val coursesById = courses.associateBy { it.id }
        val sortedExams = exams.sortedWith(compareBy({ it.date }, { it.startTime }, { it.title }))
        for (exam in sortedExams) {
            val examDate = runCatching { LocalDate.parse(exam.date) }.getOrNull() ?: continue
            val startTime = runCatching { LocalTime.parse(exam.startTime) }.getOrNull() ?: continue
            val endTime = runCatching { LocalTime.parse(exam.endTime) }.getOrNull() ?: continue
            if (!endTime.isAfter(startTime)) continue

            val compactDate = examDate.format(dateCompactFmt)
            lines += "BEGIN:VEVENT"
            lines += "UID:kejian-exam-${sanitizeUidPart(exam.id)}@kejian.sit"
            lines += "DTSTAMP:$dtStamp"
            lines += "DTSTART;TZID=$TIMEZONE_ID:${compactDate}T${formatHhMmSs(startTime)}"
            lines += "DTEND;TZID=$TIMEZONE_ID:${compactDate}T${formatHhMmSs(endTime)}"
            lines += "SUMMARY:${escapeText("【考试】${exam.title}")}"
            if (exam.location.isNotBlank()) {
                lines += "LOCATION:${escapeText(exam.location)}"
            }
            val examDesc = buildList {
                coursesById[exam.courseId]?.name?.takeIf { it.isNotBlank() }?.let { add("关联课程：$it") }
                if (exam.note.isNotBlank()) add(exam.note)
            }
            if (examDesc.isNotEmpty()) {
                lines += "DESCRIPTION:${escapeText(examDesc.joinToString("\n"))}"
            }
            lines += "END:VEVENT"
        }

        val sortedActivities = campusActivities
            .filter { SecondClassLogic.isSchedulable(it) }
            .sortedWith(compareBy({ it.date.orEmpty() }, { it.startTime.orEmpty() }, { it.title }))
        for (act in sortedActivities) {
            val window = SecondClassLogic.parseActivityWindow(act) ?: continue
            val compactDate = window.date.format(dateCompactFmt)
            lines += "BEGIN:VEVENT"
            lines += "UID:kejian-activity-${sanitizeUidPart(act.id)}@kejian.sit"
            lines += "DTSTAMP:$dtStamp"
            lines += "DTSTART;TZID=$TIMEZONE_ID:${compactDate}T${formatHhMmSs(window.start)}"
            lines += "DTEND;TZID=$TIMEZONE_ID:${compactDate}T${formatHhMmSs(window.end)}"
            lines += "SUMMARY:${escapeText("【二课活动】${act.title}")}"
            if (act.location.isNotBlank()) {
                lines += "LOCATION:${escapeText(act.location)}"
            }
            val actDesc = buildList {
                val catText = listOf(act.category.label, act.subCategory).filter { it.isNotBlank() }.joinToString(" · ")
                if (catText.isNotBlank()) add("分类：$catText")
                if (act.expectedCreditsScaled > 0) add("预计学分：${SecondClassLogic.formatCredits(act.expectedCreditsScaled)}")
                if (act.note.isNotBlank()) add(act.note)
            }
            if (actDesc.isNotEmpty()) {
                lines += "DESCRIPTION:${escapeText(actDesc.joinToString("\n"))}"
            }
            lines += "END:VEVENT"
        }

        lines += "END:VCALENDAR"
        return lines.joinToString(separator = "\r\n", postfix = "\r\n") { foldIcsLine(it) }
    }

    private fun formatHhMmSs(time: LocalTime): String =
        String.format(Locale.US, "%02d%02d%02d", time.hour, time.minute, time.second)

    private fun sanitizeUidPart(raw: String): String =
        raw.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "item" }

    internal fun escapeText(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\n", "\\n")

    /** Folds a content line cleanly at <= 75 UTF-8 octets per RFC 5545 §3.1 without splitting Unicode code points. */
    internal fun foldIcsLine(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val out = StringBuilder()
        var currentBytes = 0
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val charCount = Character.charCount(cp)
            val bytes = utf8ByteLength(cp)
            if (currentBytes + bytes > 75 && currentBytes > 0) {
                out.append("\r\n ")
                currentBytes = 1 // account for leading continuation space
            }
            out.append(line, i, i + charCount)
            currentBytes += bytes
            i += charCount
        }
        return out.toString()
    }

    private fun utf8ByteLength(codePoint: Int): Int = when {
        codePoint <= 0x7F -> 1
        codePoint <= 0x7FF -> 2
        codePoint in 0xD800..0xDFFF -> 1
        codePoint <= 0xFFFF -> 3
        else -> 4
    }
}
