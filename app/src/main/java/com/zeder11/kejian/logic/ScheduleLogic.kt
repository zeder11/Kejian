package com.zeder11.kejian.logic

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.PeriodTime
import com.zeder11.kejian.data.ReminderSettings
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.data.WeekType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

object ScheduleLogic {
    fun teachingWeek(date: LocalDate, firstWeekMonday: LocalDate): Int =
        Math.floorDiv(ChronoUnit.DAYS.between(firstWeekMonday, date), 7L).toInt() + 1

    fun effectiveWeeks(session: SessionEntity): Set<Int> = session.weeks.filter { week ->
        when (session.weekType) {
            WeekType.ALL -> true
            WeekType.ODD -> week % 2 == 1
            WeekType.EVEN -> week % 2 == 0
        }
    }.toSet()

    fun occursInWeek(session: SessionEntity, week: Int): Boolean = week in effectiveWeeks(session)

    fun hasConflict(a: SessionEntity, b: SessionEntity): Boolean {
        if (a.weekday != b.weekday) return false
        val periodsOverlap = a.startPeriod <= b.endPeriod && b.startPeriod <= a.endPeriod
        if (!periodsOverlap) return false
        val sharedWeeks = effectiveWeeks(a).intersect(effectiveWeeks(b))
        return sharedWeeks.isNotEmpty()
    }

    fun parseWeeks(input: String, totalWeeks: Int): Result<List<Int>> {
        val parts = input.trim().replace('–', '-').replace('—', '-').replace('~', '-').replace('～', '-')
            .split(Regex("[,，、;；\\n]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return Result.failure(IllegalArgumentException("请填写上课周次，例如 1-16"))
        val weekPattern = Regex("""(\d+)(?:\s*(?:-|至)\s*(\d+))?""")
        val result = linkedSetOf<Int>()
        for (part in parts) {
            val match = weekPattern.matchEntire(part)
                ?: return Result.failure(IllegalArgumentException("“$part”看不懂，请写成 1-16、3-10 或 1,3,5"))
            val start = match.groupValues[1].toIntOrNull()
            val end = (match.groups[2]?.value ?: match.groupValues[1]).toIntOrNull()
            if (start == null || end == null || start < 1 || end > totalWeeks || start > end) {
                return Result.failure(IllegalArgumentException("周次“$part”超出 1-$totalWeeks 或顺序反了"))
            }
            result += start..end
        }
        return Result.success(result.sorted())
    }

    fun validatePeriodTimes(periods: List<PeriodTime>) {
        require(periods.size in 1..20) { "每天节次数请在 1 到 20 之间" }
        var previousEnd = LocalTime.MIN
        periods.forEachIndexed { index, period ->
            val start = runCatching { LocalTime.parse(period.start.trim()) }
                .getOrElse { throw IllegalArgumentException("第 ${index + 1} 节开始时间请写成 08:00") }
            val end = runCatching { LocalTime.parse(period.end.trim()) }
                .getOrElse { throw IllegalArgumentException("第 ${index + 1} 节结束时间请写成 08:45") }
            require(end > start) { "第 ${index + 1} 节结束时间必须晚于开始时间" }
            require(start >= previousEnd) { "第 ${index + 1} 节开始时间不能早于第 $index 节结束时间" }
            previousEnd = end
        }
    }

    /** Suggests the next non-overlapping period after the last period, or null when >= 20 or at 23:59. */
    fun suggestNextPeriodTime(periods: List<PeriodTime>): PeriodTime? {
        val nextIndex = periods.size + 1
        if (nextIndex > 20) return null
        if (periods.isEmpty()) return PeriodTime(1, "08:00", "08:45")
        val lastEnd = runCatching { LocalTime.parse(periods.last().end.trim()) }.getOrNull()
            ?: return PeriodTime(nextIndex, "23:00", "23:45")
        val maxEndMin = 23 * 60 + 59
        val minStartMin = lastEnd.hour * 60 + lastEnd.minute + if (lastEnd.second > 0 || lastEnd.nano > 0) 1 else 0
        if (minStartMin >= maxEndMin) return null
        val startMin = if (minStartMin + 10 < maxEndMin) minStartMin + 10 else minStartMin
        val endMin = minOf(startMin + 45, maxEndMin)
        val startStr = LocalTime.of(startMin / 60, startMin % 60).toString().take(5)
        val endStr = LocalTime.of(endMin / 60, endMin % 60).toString().take(5)
        return PeriodTime(nextIndex, startStr, endStr)
    }

    /** Formats sorted distinct week numbers into compact ranges (e.g. "1-4,7-10"). */
    fun formatWeekRanges(weeks: List<Int>, dash: String = "-", separator: String = ","): String {
        val sorted = weeks.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var start = sorted.first()
        var previous = start
        for (week in sorted.drop(1)) {
            if (week == previous + 1) {
                previous = week
            } else {
                parts += if (start == previous) "$start" else "$start$dash$previous"
                start = week
                previous = week
            }
        }
        parts += if (start == previous) "$start" else "$start$dash$previous"
        return parts.joinToString(separator)
    }

    fun planForDate(
        date: LocalDate,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList()
    ): DaySchedulePlan {
        val dateStr = date.toString()
        val override = dayOverrides.firstOrNull { it.date == dateStr }
        if (override?.type == DayOverrideType.SKIP) {
            return DaySchedulePlan(date, override, null, null, emptyList())
        }

        val effectiveWeek: Int
        val effectiveWeekday: Int
        if (override?.type == DayOverrideType.MAKEUP) {
            effectiveWeek = override.targetWeek
            effectiveWeekday = override.targetWeekday
            if (effectiveWeek !in 1..settings.totalWeeks || effectiveWeekday !in 1..7) {
                return DaySchedulePlan(date, override, null, null, emptyList())
            }
        } else {
            val firstMonday = runCatching { LocalDate.parse(settings.firstWeekMonday) }.getOrNull()
                ?: return DaySchedulePlan(date, null, null, null, emptyList())
            val week = teachingWeek(date, firstMonday)
            if (week !in 1..settings.totalWeeks) {
                return DaySchedulePlan(date, null, null, null, emptyList())
            }
            effectiveWeek = week
            effectiveWeekday = date.dayOfWeek.value
        }

        val courseMap = courses.associateBy { it.id }
        val exceptionMap = sessionExceptions.filter { it.date == dateStr }.associateBy { it.sessionId }
        val occurrences = sessions
            .filter { it.weekday == effectiveWeekday && occursInWeek(it, effectiveWeek) }
            .mapNotNull { session ->
                val ex = exceptionMap[session.id]
                if (ex?.cancelled == true) return@mapNotNull null
                val course = courseMap[session.courseId] ?: return@mapNotNull null
                val first = settings.periods.getOrNull(session.startPeriod - 1) ?: return@mapNotNull null
                val last = settings.periods.getOrNull(session.endPeriod - 1) ?: return@mapNotNull null
                val start = runCatching { LocalTime.parse(first.start) }.getOrElse { return@mapNotNull null }
                val end = runCatching { LocalTime.parse(last.end) }.getOrElse { return@mapNotNull null }
                if (end <= start) return@mapNotNull null
                val customLocation = ex?.overrideLocation?.trim().orEmpty()
                ClassOccurrence(
                    course = course,
                    session = session,
                    start = start,
                    end = end,
                    effectiveLocation = customLocation.ifBlank { course.location },
                    hasLocationOverride = customLocation.isNotBlank()
                )
            }
            .sortedWith(compareBy({ it.start }, { it.course.name }))

        return DaySchedulePlan(date, override, effectiveWeek, effectiveWeekday, occurrences)
    }

    fun occurrencesForDate(
        date: LocalDate,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList()
    ): List<ClassOccurrence> =
        planForDate(date, courses, sessions, settings, dayOverrides, sessionExceptions).occurrences

    fun focusOccurrence(items: List<ClassOccurrence>, now: LocalDateTime): ClassOccurrence? =
        items.firstOrNull { now >= it.start.atDate(now.toLocalDate()) && now < it.end.atDate(now.toLocalDate()) }
            ?: items.firstOrNull { now < it.start.atDate(now.toLocalDate()) }

    fun suggestPeriodRange(
        clickedPeriod: Int,
        weekday: Int,
        week: Int,
        sessions: List<SessionEntity>,
        periodCount: Int
    ): Pair<Int, Int> {
        val start = clickedPeriod.coerceIn(1, periodCount.coerceAtLeast(1))
        val next = start + 1
        if (next > periodCount) return start to start
        val nextOccupied = sessions.any {
            it.weekday == weekday && occursInWeek(it, week) && next in it.startPeriod..it.endPeriod
        }
        return if (nextOccupied) start to start else start to next
    }

    /** Null when there is nothing to watch, zero when a visible reminder preview is stale. */
    internal fun reminderPreviewDelayMillis(
        now: LocalDateTime, nextClassAt: LocalDateTime?, nextExamAt: LocalDateTime?
    ): Long? {
        val first = listOfNotNull(nextClassAt, nextExamAt).minOrNull() ?: return null
        if (first <= now) return 0L
        return ChronoUnit.MILLIS.between(now, first).coerceAtLeast(1L)
    }

    /** Finds the next upcoming class whose reminder trigger time is strictly after [now]. */
    fun nextReminderEvent(
        now: LocalDateTime,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        minutesBefore: Int,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList(),
        includeActivities: Boolean = true
    ): ReminderEvent? = upcomingReminderEvents(
        now = now,
        courses = courses,
        sessions = sessions,
        settings = settings,
        minutesBefore = minutesBefore,
        dayOverrides = dayOverrides,
        sessionExceptions = sessionExceptions,
        includeActivities = includeActivities,
        horizonDays = 7L,
        maxCount = 1
    ).firstOrNull()

    /**
     * Collects upcoming class reminder triggers within [horizonDays] (capped at [maxCount]).
     * Falls back to the earliest future reminder if none fall inside the horizon window.
     */
    fun upcomingReminderEvents(
        now: LocalDateTime,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        minutesBefore: Int,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList(),
        includeActivities: Boolean = true,
        horizonDays: Long = 7L,
        maxCount: Int = 32
    ): List<ReminderEvent> {
        if (courses.isEmpty() || sessions.isEmpty()) return emptyList()
        val firstMonday = runCatching { LocalDate.parse(settings.firstWeekMonday) }.getOrNull() ?: return emptyList()
        val semesterEnd = firstMonday.plusWeeks(settings.totalWeeks.toLong()).minusDays(1)
        val makeupDates = dayOverrides
            .filter { it.type == DayOverrideType.MAKEUP }
            .mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }
        // Only explicit makeup days can produce classes outside the term.
        val today = now.toLocalDate()
        val outside = makeupDates.filter { it >= today && it !in firstMonday..semesterEnd }.distinct().sorted()
        val dates = sequence {
            yieldAll(outside.takeWhile { it < firstMonday })
            var day = maxOf(firstMonday, today)
            while (day <= semesterEnd) {
                yield(day)
                day = day.plusDays(1)
            }
            yieldAll(outside.dropWhile { it < firstMonday })
        }

        val lead = minutesBefore.coerceIn(0, 60).toLong()
        val horizonEnd = now.plusDays(horizonDays.coerceAtLeast(1L))
        val safeMax = maxCount.coerceAtLeast(1)
        val results = mutableListOf<ReminderEvent>()
        val lastStartDate = horizonEnd.plusMinutes(lead).toLocalDate()
        for (date in dates) {
            if (date.isAfter(lastStartDate) && results.isNotEmpty()) break
            val occurrences = occurrencesForDate(date, courses, sessions, settings, dayOverrides, sessionExceptions)
            var foundBeyondHorizonOnDay = false
            for (occ in occurrences) {
                if (!includeActivities && occ.course.kind == CourseKind.ACTIVITY) continue
                val startAt = occ.start.atDate(date)
                val endAt = occ.end.atDate(date)
                val triggerAt = startAt.minusMinutes(lead)
                if (triggerAt.isAfter(now) && startAt.isAfter(now)) {
                    val event = ReminderEvent(occ.course, occ.session, startAt, endAt, triggerAt, occ.effectiveLocation)
                    if (!triggerAt.isAfter(horizonEnd)) {
                        results += event
                        if (results.size >= safeMax) {
                            return results.sortedWith(compareBy({ it.triggerAt }, { it.startAt }, { it.course.name }))
                        }
                    } else if (results.isEmpty() || foundBeyondHorizonOnDay) {
                        if (!foundBeyondHorizonOnDay || event.triggerAt == results.first().triggerAt) {
                            results += event
                            foundBeyondHorizonOnDay = true
                        }
                    }
                }
            }
            if (foundBeyondHorizonOnDay) break
        }
        return results.sortedWith(compareBy({ it.triggerAt }, { it.startAt }, { it.course.name })).take(safeMax)
    }

    /** Splits exams into upcoming (end strictly after [now]) and finished, both sorted chronologically. */
    fun partitionExams(exams: List<ExamEntity>, now: LocalDateTime): Pair<List<ExamEntity>, List<ExamEntity>> {
        val upcoming = mutableListOf<Pair<LocalDateTime, ExamEntity>>()
        val finished = mutableListOf<Pair<LocalDateTime, ExamEntity>>()
        for (exam in exams) {
            val date = runCatching { LocalDate.parse(exam.date) }.getOrNull() ?: continue
            val start = runCatching { LocalTime.parse(exam.startTime) }.getOrNull() ?: continue
            val end = runCatching { LocalTime.parse(exam.endTime) }.getOrNull() ?: continue
            val startAt = date.atTime(start)
            val endAt = date.atTime(end)
            if (endAt.isAfter(now)) {
                upcoming += startAt to exam
            } else {
                finished += startAt to exam
            }
        }
        val upcomingSorted = upcoming.sortedWith(compareBy({ it.first }, { it.second.title })).map { it.second }
        val finishedSorted = finished.sortedWith(compareByDescending<Pair<LocalDateTime, ExamEntity>> { it.first }.thenBy { it.second.title }).map { it.second }
        return upcomingSorted to finishedSorted
    }

    /** Finds the earliest exam reminder trigger strictly after [now]. */
    fun nextExamReminderEvent(
        now: LocalDateTime,
        exams: List<ExamEntity>,
        settings: ReminderSettings
    ): ExamReminderEvent? = allUpcomingExamReminderEvents(now, exams, settings).firstOrNull()

    /**
     * Finds exam reminder triggers within [horizonDays] (capped at [maxCount]),
     * falling back to reminders at the earliest future trigger if the horizon window is empty.
     */
    fun upcomingExamReminderEvents(
        now: LocalDateTime,
        exams: List<ExamEntity>,
        settings: ReminderSettings,
        horizonDays: Long = 7L,
        maxCount: Int = 16
    ): List<ExamReminderEvent> {
        val all = allUpcomingExamReminderEvents(now, exams, settings)
        if (all.isEmpty()) return emptyList()
        val safeMax = maxCount.coerceAtLeast(1)
        val horizonEnd = now.plusDays(horizonDays.coerceAtLeast(1L))
        val withinHorizon = all.filter { !it.triggerAt.isAfter(horizonEnd) }.take(safeMax)
        return withinHorizon.ifEmpty {
            val firstTrigger = all.first().triggerAt
            all.take(safeMax).takeWhile { it.triggerAt == firstTrigger }
        }
    }

    private fun allUpcomingExamReminderEvents(
        now: LocalDateTime,
        exams: List<ExamEntity>,
        settings: ReminderSettings
    ): List<ExamReminderEvent> {
        if (!settings.examReminderEnabled || exams.isEmpty()) return emptyList()
        if (!settings.examDayBeforeEnabled && settings.examMinutesBefore <= 0) return emptyList()

        val lead = settings.examMinutesBefore.coerceIn(0, 240).toLong()
        val candidates = mutableListOf<ExamReminderEvent>()
        for (exam in exams) {
            val date = runCatching { LocalDate.parse(exam.date) }.getOrNull() ?: continue
            val start = runCatching { LocalTime.parse(exam.startTime) }.getOrNull() ?: continue
            val end = runCatching { LocalTime.parse(exam.endTime) }.getOrNull() ?: continue
            val startAt = date.atTime(start)
            val endAt = date.atTime(end)
            if (!endAt.isAfter(now)) continue

            if (settings.examDayBeforeEnabled) {
                val dayBeforeTrigger = date.minusDays(1).atTime(19, 0)
                val leadTrigger = if (lead > 0) startAt.minusMinutes(lead) else startAt
                if (dayBeforeTrigger.isAfter(now) && dayBeforeTrigger.isBefore(leadTrigger)) {
                    candidates += ExamReminderEvent(
                        exam = exam,
                        stage = ExamReminderStage.DAY_BEFORE,
                        minutesBefore = 0,
                        startAt = startAt,
                        endAt = endAt,
                        triggerAt = dayBeforeTrigger
                    )
                }
            }

            if (settings.examMinutesBefore > 0) {
                val leadTrigger = startAt.minusMinutes(lead)
                if (leadTrigger.isAfter(now) && startAt.isAfter(now)) {
                    candidates += ExamReminderEvent(
                        exam = exam,
                        stage = ExamReminderStage.MINUTES_BEFORE,
                        minutesBefore = lead.toInt(),
                        startAt = startAt,
                        endAt = endAt,
                        triggerAt = leadTrigger
                    )
                }
            }
        }
        return candidates.sortedWith(compareBy({ it.triggerAt }, { it.startAt }, { it.exam.title }))
    }

    /**
     * Groups overlapping occurrences within the same day into connected clusters and assigns
     * horizontal column indices so concurrent courses render side-by-side cleanly on [WeekScreen].
     */
    fun assignOverlapColumns(occurrences: List<ClassOccurrence>): List<PlacedOccurrence> {
        if (occurrences.isEmpty()) return emptyList()
        val sorted = occurrences.sortedWith(
            compareBy({ it.session.startPeriod }, { -it.session.endPeriod }, { it.course.name })
        )
        val result = mutableListOf<PlacedOccurrence>()
        var cluster = mutableListOf<ClassOccurrence>()
        var clusterMaxEnd = -1

        fun flushCluster() {
            if (cluster.isEmpty()) return
            val colEnds = mutableListOf<Int>()
            val assigned = mutableListOf<Pair<ClassOccurrence, Int>>()
            for (occ in cluster) {
                val col = colEnds.indexOfFirst { it < occ.session.startPeriod }
                val targetCol = if (col >= 0) {
                    colEnds[col] = occ.session.endPeriod
                    col
                } else {
                    colEnds += occ.session.endPeriod
                    colEnds.lastIndex
                }
                assigned += occ to targetCol
            }
            val totalCols = colEnds.size.coerceAtLeast(1)
            for ((occ, col) in assigned) {
                result += PlacedOccurrence(occ, col, totalCols)
            }
            cluster = mutableListOf()
            clusterMaxEnd = -1
        }

        for (occ in sorted) {
            if (cluster.isEmpty()) {
                cluster += occ
                clusterMaxEnd = occ.session.endPeriod
            } else if (occ.session.startPeriod <= clusterMaxEnd) {
                cluster += occ
                if (occ.session.endPeriod > clusterMaxEnd) {
                    clusterMaxEnd = occ.session.endPeriod
                }
            } else {
                flushCluster()
                cluster += occ
                clusterMaxEnd = occ.session.endPeriod
            }
        }
        flushCluster()
        return result
    }

    /** Returns active status & deadline proximity for all [CourseKind.ONLINE] courses. */
    fun onlineCourseStatuses(
        courses: List<CourseEntity>,
        currentWeek: Int,
        today: LocalDate
    ): List<OnlineCourseStatus> {
        return courses
            .filter { it.kind == com.zeder11.kejian.data.CourseKind.ONLINE }
            .map { course ->
                val deadline = course.deadlineDate.takeIf { it.isNotBlank() }?.let { raw ->
                    runCatching { LocalDate.parse(raw) }.getOrNull()
                }
                val daysLeft = deadline?.let { java.time.temporal.ChronoUnit.DAYS.between(today, it) }
                val active = currentWeek in course.startWeek..course.endWeek
                val checked = currentWeek > 0 && course.lastCheckedWeek == currentWeek
                OnlineCourseStatus(
                    course = course,
                    isActiveInWeek = active,
                    checkedThisWeek = checked,
                    daysUntilDeadline = daysLeft
                )
            }
            .sortedWith(
                compareBy<OnlineCourseStatus>(
                    { it.checkedThisWeek },
                    { !(it.isActiveInWeek || (it.daysUntilDeadline != null && it.daysUntilDeadline <= 14L)) },
                    { it.daysUntilDeadline ?: Long.MAX_VALUE },
                    { !it.isActiveInWeek },
                    { it.course.name }
                )
            )
    }

    /** Filters online courses that need visibility on Today screen (active in week, upcoming in semester, or deadline within 14 days). */
    fun focusOnlineCoursesForToday(
        courses: List<CourseEntity>,
        currentWeek: Int,
        today: LocalDate
    ): List<OnlineCourseStatus> =
        onlineCourseStatuses(courses, currentWeek, today).filter { status ->
            status.isActiveInWeek ||
                (currentWeek > 0 && status.course.endWeek >= currentWeek) ||
                (status.daysUntilDeadline != null && status.daysUntilDeadline in -1L..14L)
        }

    /** Finds the next scheduled class later on the same day, if any. */
    fun nextClassAfter(current: ClassOccurrence, plan: DaySchedulePlan): ClassOccurrence? =
        plan.occurrences.firstOrNull {
            it.session.id != current.session.id && !it.start.isBefore(current.end)
        } ?: plan.occurrences.firstOrNull {
            it.session.id != current.session.id && it.start.isAfter(current.start)
        }

    /** Returns incomplete course todos sorted by due-date urgency (earliest / overdue first, undated last). */
    fun activeCourseTodosForToday(
        todos: List<CourseTodoEntity>,
        courses: List<CourseEntity>,
        today: LocalDate
    ): List<CourseTodoDisplay> {
        val courseMap = courses.associateBy { it.id }
        return todos
            .filter { !it.completed }
            .map { todo ->
                val due = todo.dueDate.trim().takeIf { it.isNotBlank() }?.let {
                    runCatching { LocalDate.parse(it) }.getOrNull()
                }
                val days = due?.let { ChronoUnit.DAYS.between(today, it) }
                CourseTodoDisplay(
                    todo = todo,
                    course = courseMap[todo.courseId],
                    daysUntilDue = days
                )
            }
            .sortedWith(
                compareBy<CourseTodoDisplay>(
                    { it.daysUntilDue == null },
                    { it.daysUntilDue ?: Long.MAX_VALUE },
                    { it.todo.createdAt },
                    { it.todo.title }
                )
            )
    }

    fun semesterProgress(teachingWeek: Int, totalWeeks: Int): SemesterProgressSummary {
        val safeTotal = totalWeeks.coerceAtLeast(1)
        return when {
            teachingWeek < 1 -> SemesterProgressSummary(
                fraction = 0f,
                statusLabel = "尚未开学",
                detailLabel = "距第 1 周开课还有 ${1 - teachingWeek} 周"
            )
            teachingWeek > safeTotal -> SemesterProgressSummary(
                fraction = 1f,
                statusLabel = "学期已结束",
                detailLabel = "已完成全部 $safeTotal 周"
            )
            teachingWeek == safeTotal -> SemesterProgressSummary(
                fraction = 1f,
                statusLabel = "第 $teachingWeek / $safeTotal 周",
                detailLabel = "最后 1 周 · 注意考试"
            )
            else -> {
                val remaining = safeTotal - teachingWeek
                SemesterProgressSummary(
                    fraction = (teachingWeek.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f),
                    statusLabel = "第 $teachingWeek / $safeTotal 周",
                    detailLabel = "距学期末还剩 $remaining 周"
                )
            }
        }
    }

    fun currentPeriodTimelineFraction(
        now: LocalTime,
        periods: List<PeriodTime>
    ): Float? {
        if (periods.isEmpty()) return null
        val parsed = periods.mapNotNull { p ->
            val start = runCatching { LocalTime.parse(p.start) }.getOrNull() ?: return@mapNotNull null
            val end = runCatching { LocalTime.parse(p.end) }.getOrNull() ?: return@mapNotNull null
            start to end
        }
        if (parsed.isEmpty()) return null
        val firstStart = parsed.first().first
        val lastEnd = parsed.last().second
        if (now.isBefore(firstStart) || !now.isBefore(lastEnd)) return null

        for (idx in parsed.indices) {
            val (start, end) = parsed[idx]
            if (!now.isBefore(start) && now.isBefore(end)) {
                val totalSec = ChronoUnit.SECONDS.between(start, end).coerceAtLeast(1L)
                val elapsedSec = ChronoUnit.SECONDS.between(start, now).coerceIn(0L, totalSec)
                return idx + (elapsedSec.toFloat() / totalSec.toFloat())
            }
            if (idx + 1 < parsed.size) {
                val nextStart = parsed[idx + 1].first
                if (!now.isBefore(end) && now.isBefore(nextStart)) {
                    return (idx + 1).toFloat()
                }
            }
        }
        return null
    }

    fun nonCurrentWeekSessionsForDay(
        date: LocalDate,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        activeOccurrences: List<ClassOccurrence>
    ): List<NonCurrentWeekSession> {
        val dateStr = date.toString()
        val override = dayOverrides.firstOrNull { it.date == dateStr }
        if (override?.type == DayOverrideType.SKIP) return emptyList()

        val effectiveWeek: Int
        val effectiveWeekday: Int
        if (override?.type == DayOverrideType.MAKEUP) {
            effectiveWeek = override.targetWeek
            effectiveWeekday = override.targetWeekday
            if (effectiveWeek !in 1..settings.totalWeeks || effectiveWeekday !in 1..7) return emptyList()
        } else {
            val firstMonday = runCatching { LocalDate.parse(settings.firstWeekMonday) }.getOrNull()
                ?: return emptyList()
            val week = teachingWeek(date, firstMonday)
            if (week !in 1..settings.totalWeeks) return emptyList()
            effectiveWeek = week
            effectiveWeekday = date.dayOfWeek.value
        }

        val courseMap = courses.associateBy { it.id }
        val busyIntervals = activeOccurrences.map { it.session.startPeriod..it.session.endPeriod }.toMutableList()
        val candidates = sessions
            .filter {
                it.weekday == effectiveWeekday &&
                    !occursInWeek(it, effectiveWeek) &&
                    courseMap[it.courseId] != null &&
                    it.startPeriod >= 1 &&
                    it.endPeriod <= settings.periods.size
            }
            .sortedWith(compareBy({ it.startPeriod }, { it.endPeriod }, { it.courseId }))

        val picked = mutableListOf<NonCurrentWeekSession>()
        for (session in candidates) {
            val overlapsExisting = busyIntervals.any { range ->
                session.startPeriod <= range.last && range.first <= session.endPeriod
            }
            if (overlapsExisting) continue
            val course = courseMap.getValue(session.courseId)
            picked += NonCurrentWeekSession(course = course, session = session)
            busyIntervals += (session.startPeriod..session.endPeriod)
        }
        return picked
    }

    /**
     * Returns the next boundary timestamp when home-screen widget status or day highlight changes:
     * earliest future start/end of today's scheduled classes or exams, or next midnight (00:00:00).
     */
    fun nextWidgetRefreshAt(
        now: LocalDateTime,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList(),
        exams: List<ExamEntity> = emptyList(),
        campusActivities: List<CampusActivityEntity> = emptyList()
    ): LocalDateTime {
        val today = now.toLocalDate()
        val nextMidnight = today.plusDays(1).atStartOfDay()
        val plan = planForDate(
            date = today,
            courses = courses,
            sessions = sessions,
            settings = settings,
            dayOverrides = dayOverrides,
            sessionExceptions = sessionExceptions
        )
        val candidates = mutableListOf(nextMidnight)
        for (occ in plan.occurrences) {
            candidates += occ.start.atDate(today)
            candidates += occ.end.atDate(today)
        }
        val todayIso = today.toString()
        for (exam in exams) {
            if (exam.date != todayIso) continue
            runCatching { LocalTime.parse(exam.startTime) }.getOrNull()?.let { candidates += it.atDate(today) }
            runCatching { LocalTime.parse(exam.endTime) }.getOrNull()?.let { candidates += it.atDate(today) }
        }
        for (act in scheduledActivitiesForDate(today, campusActivities)) {
            val win = SecondClassLogic.parseActivityWindow(act) ?: continue
            candidates += win.start.atDate(today)
            candidates += win.end.atDate(today)
        }
        return candidates.filter { it.isAfter(now) }.min()
    }

    /** Returns single-date campus activities scheduled to show on [date], sorted by start time. */
    fun scheduledActivitiesForDate(
        date: LocalDate,
        activities: List<CampusActivityEntity>
    ): List<CampusActivityEntity> {
        val dateStr = date.toString()
        return activities
            .filter { SecondClassLogic.isSchedulable(it) && it.date?.trim() == dateStr }
            .sortedWith(compareBy({ it.startTime.orEmpty() }, { it.endTime.orEmpty() }, { it.title }))
    }

    /** Keep ongoing and forthcoming activities visible even after a busy morning. */
    internal fun todayActivityPreview(
        sorted: List<CampusActivityEntity>,
        now: LocalDateTime
    ): List<CampusActivityEntity> {
        if (sorted.size <= 3) return sorted
        val remaining = sorted.asSequence().filter { activity ->
            SecondClassLogic.parseActivityWindow(activity)?.let { it.end.atDate(it.date) > now } == true
        }.take(3).toList()
        return remaining.ifEmpty { sorted.takeLast(3) }
    }

    /** Returns the ongoing or earliest upcoming scheduled campus activity on [today] relative to [now]. */
    fun focusCampusActivity(
        activitiesForDay: List<CampusActivityEntity>,
        today: LocalDate,
        now: LocalDateTime
    ): CampusActivityEntity? {
        for (act in activitiesForDay) {
            if (!SecondClassLogic.isSchedulable(act)) continue
            val win = SecondClassLogic.parseActivityWindow(act) ?: continue
            if (win.date != today) continue
            if (win.end.atDate(today).isAfter(now)) return act
        }
        return null
    }

    /**
     * Returns true when [activityFocus] should be surfaced ahead of [classFocus] on Focus widget/cards
     * (either there is no remaining class, or the activity has already started / starts strictly before
     * an upcoming class that has not started yet).
     */
    fun shouldPreferCampusActivityOverClass(
        classFocus: ClassOccurrence?,
        activityFocus: CampusActivityEntity?,
        today: LocalDate,
        now: LocalDateTime
    ): Boolean {
        val act = activityFocus ?: return false
        val win = SecondClassLogic.parseActivityWindow(act) ?: return false
        if (win.date != today || !win.end.atDate(today).isAfter(now)) return false
        val cls = classFocus ?: return true
        val classStart = cls.start.atDate(today)
        if (!now.isBefore(classStart)) return false
        val actStart = win.start.atDate(today)
        return !now.isBefore(actStart) || actStart.isBefore(classStart)
    }

    /**
     * Checks time conflicts for a single-date [activity] against actual post-override classes,
     * exams, and other scheduled activities on the same date.
     * Adjacent intervals (endA == startB or endB == startA) are allowed and NOT conflicts.
     */
    fun activityConflictsOnDate(
        activity: CampusActivityEntity,
        courses: List<CourseEntity>,
        sessions: List<SessionEntity>,
        settings: SemesterSettings,
        dayOverrides: List<DayOverrideEntity> = emptyList(),
        sessionExceptions: List<SessionExceptionEntity> = emptyList(),
        exams: List<ExamEntity> = emptyList(),
        otherActivities: List<CampusActivityEntity> = emptyList()
    ): List<ActivityConflict> {
        val window = SecondClassLogic.parseActivityWindow(activity) ?: return emptyList()
        val conflicts = mutableListOf<ActivityConflict>()
        val plan = planForDate(window.date, courses, sessions, settings, dayOverrides, sessionExceptions)
        for (occ in plan.occurrences) {
            if (window.start < occ.end && occ.start < window.end) {
                conflicts += ActivityConflict(
                    label = occ.course.name,
                    start = occ.start,
                    end = occ.end,
                    kind = "课程"
                )
            }
        }
        val dateStr = window.date.toString()
        for (exam in exams) {
            if (exam.date != dateStr) continue
            val exStart = runCatching { LocalTime.parse(exam.startTime) }.getOrNull() ?: continue
            val exEnd = runCatching { LocalTime.parse(exam.endTime) }.getOrNull() ?: continue
            if (window.start < exEnd && exStart < window.end) {
                conflicts += ActivityConflict(
                    label = exam.title,
                    start = exStart,
                    end = exEnd,
                    kind = "考试"
                )
            }
        }
        for (other in otherActivities) {
            if (other.id == activity.id || !SecondClassLogic.isSchedulable(other)) continue
            val otherWin = SecondClassLogic.parseActivityWindow(other) ?: continue
            if (otherWin.date != window.date) continue
            if (window.start < otherWin.end && otherWin.start < window.end) {
                conflicts += ActivityConflict(
                    label = other.title,
                    start = otherWin.start,
                    end = otherWin.end,
                    kind = "活动"
                )
            }
        }
        return conflicts.sortedBy { it.start }
    }

    /**
     * Collects upcoming single-date campus activity reminders (pre-start + post-activity evaluation)
     * within [horizonDays] (capped at [maxCount]). Falls back to the first group of future reminders beyond
     * [horizonDays] when none fall inside the window so activities >7 days away still schedule cleanly.
     */
    fun upcomingCampusActivityReminderEvents(
        now: LocalDateTime,
        activities: List<CampusActivityEntity>,
        minutesBefore: Int = 30,
        horizonDays: Long = 7L,
        maxCount: Int = 16
    ): List<CampusActivityReminderEvent> {
        if (activities.isEmpty()) return emptyList()
        val lead = minutesBefore.coerceIn(0, 120).toLong()
        val horizonEnd = now.plusDays(horizonDays.coerceAtLeast(1L))
        val safeMax = maxCount.coerceAtLeast(1)
        val allFuture = mutableListOf<CampusActivityReminderEvent>()

        for (act in activities) {
            if (act.schoolStatus == com.zeder11.kejian.data.CampusActivityStatus.CANCELLED) continue
            val window = SecondClassLogic.parseActivityWindow(act) ?: continue
            val startAt = window.start.atDate(window.date)
            val endAt = window.end.atDate(window.date)
            if (act.reminderEnabled) {
                val triggerAt = startAt.minusMinutes(lead)
                if (triggerAt.isAfter(now) && startAt.isAfter(now)) {
                    allFuture += CampusActivityReminderEvent(
                        activity = act,
                        stage = CampusActivityReminderStage.BEFORE_START,
                        minutesBefore = lead.toInt(),
                        startAt = startAt,
                        endAt = endAt,
                        triggerAt = triggerAt
                    )
                }
            }
            if (act.remindEvaluate) {
                val evalTrigger = endAt.plusMinutes(5)
                if (evalTrigger.isAfter(now)) {
                    allFuture += CampusActivityReminderEvent(
                        activity = act,
                        stage = CampusActivityReminderStage.POST_EVALUATE,
                        minutesBefore = 0,
                        startAt = startAt,
                        endAt = endAt,
                        triggerAt = evalTrigger
                    )
                }
            }
        }
        val sorted = allFuture.sortedWith(compareBy({ it.triggerAt }, { it.startAt }, { it.activity.id }))
        val inHorizon = sorted.filter { !it.triggerAt.isAfter(horizonEnd) }.take(safeMax)
        if (inHorizon.isNotEmpty()) return inHorizon
        val firstTrigger = sorted.firstOrNull()?.triggerAt ?: return emptyList()
        return sorted.take(safeMax).takeWhile { it.triggerAt == firstTrigger }
    }
}

enum class CampusActivityReminderStage { BEFORE_START, POST_EVALUATE }

data class CampusActivityReminderEvent(
    val activity: CampusActivityEntity,
    val stage: CampusActivityReminderStage,
    val minutesBefore: Int,
    val startAt: LocalDateTime,
    val endAt: LocalDateTime,
    val triggerAt: LocalDateTime
)

data class ActivityConflict(
    val label: String,
    val start: LocalTime,
    val end: LocalTime,
    val kind: String
)

data class SemesterProgressSummary(
    val fraction: Float,
    val statusLabel: String,
    val detailLabel: String
)

data class NonCurrentWeekSession(
    val course: CourseEntity,
    val session: SessionEntity
)

data class CourseTodoDisplay(
    val todo: CourseTodoEntity,
    val course: CourseEntity?,
    val daysUntilDue: Long?
)

data class OnlineCourseStatus(
    val course: CourseEntity,
    val isActiveInWeek: Boolean,
    val checkedThisWeek: Boolean,
    val daysUntilDeadline: Long?
)

data class PlacedOccurrence(
    val occurrence: ClassOccurrence,
    val columnIndex: Int,
    val columnCount: Int
)

data class ClassOccurrence(
    val course: CourseEntity,
    val session: SessionEntity,
    val start: LocalTime,
    val end: LocalTime,
    val effectiveLocation: String = course.location,
    val hasLocationOverride: Boolean = false
)

data class DaySchedulePlan(
    val date: LocalDate,
    val dayOverride: DayOverrideEntity?,
    val effectiveWeek: Int?,
    val effectiveWeekday: Int?,
    val occurrences: List<ClassOccurrence>
)

data class ReminderEvent(
    val course: CourseEntity,
    val session: SessionEntity,
    val startAt: LocalDateTime,
    val endAt: LocalDateTime,
    val triggerAt: LocalDateTime,
    val effectiveLocation: String = course.location
)

enum class ExamReminderStage { DAY_BEFORE, MINUTES_BEFORE }

data class ExamReminderEvent(
    val exam: ExamEntity,
    val stage: ExamReminderStage,
    val minutesBefore: Int,
    val startAt: LocalDateTime,
    val endAt: LocalDateTime,
    val triggerAt: LocalDateTime
)
