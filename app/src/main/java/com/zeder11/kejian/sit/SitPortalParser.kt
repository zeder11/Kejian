package com.zeder11.kejian.sit

import com.zeder11.kejian.BuildConfig
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.CardRecordEntity
import com.zeder11.kejian.data.CardRecordType
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.SecondClassCategory
import com.zeder11.kejian.data.SecondClassRecordEntity
import com.zeder11.kejian.data.SecondClassRecordStatus
import com.zeder11.kejian.data.SecondClassSummarySnapshot
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.data.WeekType
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.logic.SecondClassLogic
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs

data class ParsedPortalSchedule(
    val courses: List<CourseEntity>,
    val sessions: List<SessionEntity>,
    val skippedCount: Int = 0,
    val skippedReasons: List<String> = emptyList(),
    val practiceNotes: List<String> = emptyList(),
    val onlineCandidates: List<CourseEntity> = emptyList(),
    val requiredTotalWeeks: Int = 20,
    val receivedCount: Int = 0
)

data class PortalScheduleDiff(
    val addedCourses: List<CourseEntity>,
    val updatedCourses: List<CourseEntity>,
    val unchangedCourses: List<CourseEntity>,
    val removedScheduledCourses: List<CourseEntity>,
    val changes: List<PortalCourseChange> = emptyList()
) {
    val hasChanges: Boolean
        get() = addedCourses.isNotEmpty() || updatedCourses.isNotEmpty() || removedScheduledCourses.isNotEmpty()
}

data class MergedPortalSchedule(
    val scheduledCourses: List<CourseEntity>,
    val sessions: List<SessionEntity>,
    val onlineCourses: List<CourseEntity>,
    val activityCourses: List<CourseEntity> = emptyList(),
    val ambiguousCourseIds: Set<String> = emptySet()
)

internal data class PortalScheduleAppend(
    val courses: List<CourseEntity>,
    val sessions: List<SessionEntity>,
    val itemCount: Int
)

data class PortalImportImpact(
    val ambiguousCourseIds: Set<String>,
    val adjustments: List<SessionExceptionEntity>,
    val todos: List<CourseTodoEntity>,
    val exams: List<ExamEntity>
) {
    val hasImpact: Boolean
        get() = ambiguousCourseIds.isNotEmpty() || adjustments.isNotEmpty() || todos.isNotEmpty() || exams.isNotEmpty()
}

data class ParsedEcardSync(
    val balanceYuan: Double?,
    val studentId: String?,
    val username: String?,
    val records: List<CardRecordEntity>,
    val electricityRoomLabel: String? = null,
    val electricityRemainingKwh: Double? = null,
    val authToken: String? = null,
    val boundRoomParamsJson: String? = null,
    val sections: EcardSyncSections,
    internal val visibleRoomMatches: Boolean = false
)

enum class SecondClassSyncStatus { COMPLETE, PARTIAL, EMPTY, FAILED }

data class SectionSyncOutcome<T>(
    val status: SecondClassSyncStatus,
    val data: T? = null,
    val errorMessage: String? = null
)

data class ParsedSecondClassRecords(
    val status: SecondClassSyncStatus,
    val studentId: String,
    val records: List<SecondClassRecordEntity>,
    val reportedTotal: Int? = null
)

data class ParsedAppliedActivities(
    val status: SecondClassSyncStatus,
    val studentId: String,
    val activities: List<CampusActivityEntity>,
    val detailMatchedCount: Int = 0
)

data class ParsedSecondClassAll(
    val studentId: String = "",
    val summary: SectionSyncOutcome<SecondClassSummarySnapshot>,
    val records: SectionSyncOutcome<ParsedSecondClassRecords>,
    val activities: SectionSyncOutcome<ParsedAppliedActivities>
)

data class ParsedJwxtAll(
    val queriedXnm: String = "",
    val queriedXqm: String = "",
    val schedule: Result<ParsedPortalSchedule>,
    val exams: Result<List<ExamEntity>>,
    val grades: Result<List<GradeEntity>>,
    val examsPartial: Boolean = false,
    val gradesPartial: Boolean = false,
    val examStats: JwxtReadStats = JwxtReadStats(),
    val gradeStats: JwxtReadStats = JwxtReadStats(),
    val examDiagnostic: String = "",
    val pendingExamSnapshot: List<String>? = null,
    // Visible in this result only. Partial pages must never replace the last complete cache.
    val unconfirmedPendingExams: List<String> = emptyList()
) {
    val queriedSemesterLabel: String
        get() {
            val year = queriedXnm.toIntOrNull()
            val term = when (queriedXqm) {
                "3" -> "第1学期"
                "12" -> "第2学期"
                "16" -> "短学期"
                else -> ""
            }
            return if (year != null && term.isNotBlank()) "${year}-${year + 1} $term" else ""
        }
}

private data class ParsedActivityTimeRange(
    val date: String,
    val startTime: String,
    val endTime: String
)

object SitPortalParser {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parses Zhengfang `zcd` strings such as "1-16周", "1-15周(单)", "2-16（双周）",
     * "第2-16周(双)", "2-4,6-16周(双)" or mixed "1-4周(单),6-12周(双)" into (WeekType, weeks).
     */
    fun parseZhengfangWeeks(rawZcd: String, totalWeeks: Int): Pair<WeekType, List<Int>>? {
        val cleaned = rawZcd.trim()
            .replace('（', '(')
            .replace('）', ')')
            .replace('–', '-')
            .replace('—', '-')
            .replace('~', '-')
            .replace('～', '-')
        if (cleaned.isBlank()) return null
        val effectiveLimit = maxOf(totalWeeks, 30)
        if (cleaned == "全周" || cleaned == "整学期") {
            return WeekType.ALL to (1..totalWeeks.coerceAtLeast(1)).toList()
        }

        val parts = cleaned.split(Regex("[,，、;；]+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null

        val explicitTypes = parts.map { part ->
            when {
                part.contains("(单)") || part.contains("单周") || part.endsWith("单") -> WeekType.ODD
                part.contains("(双)") || part.contains("双周") || part.endsWith("双") -> WeekType.EVEN
                else -> null
            }
        }
        // Propagate a trailing suffix like "2-4,6-16周(双)" backward to earlier bare numeric parts lacking "周"
        val resolvedTypes = explicitTypes.toMutableList()
        for (i in parts.indices.reversed()) {
            if (resolvedTypes[i] == null && !parts[i].contains("周") && i + 1 < resolvedTypes.size) {
                val nextExplicit = resolvedTypes[i + 1]
                if (nextExplicit != null) {
                    resolvedTypes[i] = nextExplicit
                }
            }
        }
        val finalTypes = resolvedTypes.map { it ?: WeekType.ALL }

        val uniformType = finalTypes.distinct().singleOrNull()
        if (uniformType != null) {
            val numericText = parts.joinToString(",") { stripWeekMarkers(it) }
            val weeks = ScheduleLogic.parseWeeks(numericText, effectiveLimit).getOrNull()?.takeIf { it.isNotEmpty() }
                ?: return null
            val probe = SessionEntity("", "", 1, 1, 2, uniformType, weeks)
            if (ScheduleLogic.effectiveWeeks(probe).isEmpty()) return null
            return uniformType to weeks
        }

        // Mixed intervals with differing odd/even tags -> expand exact effective weeks under WeekType.ALL
        val expanded = linkedSetOf<Int>()
        for (i in parts.indices) {
            val nums = ScheduleLogic.parseWeeks(stripWeekMarkers(parts[i]), effectiveLimit).getOrNull() ?: continue
            val t = finalTypes[i]
            for (w in nums) {
                val keep = when (t) {
                    WeekType.ALL -> true
                    WeekType.ODD -> w % 2 == 1
                    WeekType.EVEN -> w % 2 == 0
                }
                if (keep) expanded += w
            }
        }
        if (expanded.isEmpty()) return null
        return WeekType.ALL to expanded.sorted()
    }

    private fun stripWeekMarkers(part: String): String =
        part.replace(Regex("[第全周单双()（）\\[\\]【】\\s]"), "").trim()

    fun parseWeekday(obj: JsonObject): Int? {
        obj.str("xqj").trim().toIntOrNull()?.takeIf { it in 1..7 }?.let { return it }
        val text = obj.str("xqjmc").ifBlank { obj.str("xqj") }.trim()
        return when {
            text.endsWith("一") || text == "1" || text == "01" -> 1
            text.endsWith("二") || text == "2" || text == "02" -> 2
            text.endsWith("三") || text == "3" || text == "03" -> 3
            text.endsWith("四") || text == "4" || text == "04" -> 4
            text.endsWith("五") || text == "5" || text == "05" -> 5
            text.endsWith("六") || text == "6" || text == "06" -> 6
            text.endsWith("日") || text.endsWith("天") || text == "7" || text == "07" -> 7
            else -> null
        }
    }

    fun parsePeriods(rawJcs: String, maxPeriod: Int): Pair<Int, Int>? {
        val matches = Regex("\\d+").findAll(rawJcs).mapNotNull { it.value.toIntOrNull() }.toList()
        if (matches.isEmpty()) return null
        val start = matches.first().coerceIn(1, maxPeriod)
        val end = matches.last().coerceIn(start, maxPeriod)
        return start to end
    }

    /** Parses Zhengfang `xskbcx_cxXsgrkb` JSON (`kbList` + `sjkList`) into KeJian courses & sessions. */
    fun parseZhengfangScheduleJson(rawJson: String, settings: SemesterSettings): Result<ParsedPortalSchedule> = runCatching {
        val root = json.parseToJsonElement(rawJson)
        val practice = (root as? JsonObject)?.get("sjkList") as? JsonArray
        val array = when {
            root is JsonObject && root["kbList"] is JsonArray -> root["kbList"]!!.jsonArray
            root is JsonObject && root["items"] is JsonArray -> root["items"]!!.jsonArray
            root is JsonArray -> root
            !practice.isNullOrEmpty() -> emptyList()
            else -> error("未在返回数据中找到课表列表 (kbList)")
        }
        if (array.isEmpty() && practice.isNullOrEmpty()) error("当前学期课表为空")

        val coursesByKey = linkedMapOf<String, CourseEntity>()
        val sessions = mutableListOf<SessionEntity>()
        val seenSessions = mutableSetOf<String>()
        val skippedReasons = mutableListOf<String>()
        val onlineCandidatesBySection = linkedMapOf<String, CourseEntity>()
        var skipped = 0
        var nextColor = 0
        var maxParsedWeek = settings.totalWeeks

        fun addOnlineCandidate(candidate: CourseEntity) {
            val key = candidate.portalSectionId ?: "${candidate.name}|${candidate.teacher}"
            val current = onlineCandidatesBySection[key]
            onlineCandidatesBySection[key] = current?.copy(
                courseCode = current.courseCode.ifBlank { candidate.courseCode },
                teachingClass = current.teachingClass.ifBlank { candidate.teachingClass }
            ) ?: candidate
        }

        for (el in array) {
            if (el !is JsonObject) {
                skipped++
                continue
            }
            val obj = el
            val name = obj.str("kcmc").trim()
            val teacher = obj.str("xm").ifBlank { obj.str("jsxm") }.trim()
            val sectionId = obj.str("jxb_id").trim().ifBlank { null }
            val courseCode = obj.zhengfangCourseCode()
            val teachingClass = obj.zhengfangTeachingClass()
            val location = obj.str("cdmc").ifBlank { obj.str("jxdd") }.ifBlank { obj.str("skdd") }.trim()
            val weekday = parseWeekday(obj)
            val jcs = obj.str("jcs").ifBlank { obj.str("jc") }.ifBlank { obj.str("jcor") }
            val zcd = obj.str("zcd")
            val weekParsed = parseZhengfangWeeks(zcd, settings.totalWeeks)
            if (name.isBlank() || weekday == null) {
                if (name.isNotBlank() && (isLikelyOnlineCourse(name, location, zcd) || zcd.isNotBlank())) {
                    addOnlineCandidate(
                        buildOnlineCourseCandidate(
                            name, teacher, location, weekParsed?.second, settings.totalWeeks, nextColor++,
                            sectionId, courseCode, teachingClass
                        )
                    )
                } else {
                    skipped++
                    if (name.isNotBlank()) skippedReasons += "$name（缺少星期信息）"
                }
                continue
            }
            val periods = parsePeriods(jcs, settings.periods.size)
            if (periods == null || weekParsed == null) {
                if (isLikelyOnlineCourse(name, location, zcd)) {
                    addOnlineCandidate(
                        buildOnlineCourseCandidate(
                            name, teacher, location, weekParsed?.second, settings.totalWeeks, nextColor++,
                            sectionId, courseCode, teachingClass
                        )
                    )
                } else {
                    skipped++
                    skippedReasons += "$name（周次“$zcd”或节次“$jcs”未识别）"
                }
                continue
            }
            weekParsed.second.maxOrNull()?.let { if (it > maxParsedWeek) maxParsedWeek = it }

            val courseKey = listOf(name, teacher, location, sectionId.orEmpty()).joinToString("|")
            val current = coursesByKey[courseKey]
            val course = current?.copy(
                courseCode = current.courseCode.ifBlank { courseCode },
                teachingClass = current.teachingClass.ifBlank { teachingClass }
            ) ?: CourseEntity(
                name = name,
                teacher = teacher,
                location = location,
                colorIndex = nextColor++ % 6,
                portalSectionId = sectionId,
                courseCode = courseCode,
                teachingClass = teachingClass
            )
            coursesByKey[courseKey] = course
            val session = SessionEntity(
                id = UUID.randomUUID().toString(),
                courseId = course.id,
                weekday = weekday,
                startPeriod = periods.first,
                endPeriod = periods.second,
                weekType = weekParsed.first,
                weeks = weekParsed.second
            )
            val effectiveSorted = ScheduleLogic.effectiveWeeks(session).sorted().joinToString(",")
            val dedupKey = "${course.id}_${session.weekday}_${session.startPeriod}_${session.endPeriod}_$effectiveSorted"
            if (dedupKey !in seenSessions) {
                seenSessions += dedupKey
                sessions += session
            } else {
                skipped++
            }
        }

        val practiceNotes = practice.orEmpty().mapNotNull { el ->
            val obj = el as? JsonObject
            val name = obj?.str("kcmc").orEmpty().ifBlank { obj?.str("sjkcgs").orEmpty() }.trim()
            if (obj == null || name.isBlank()) {
                skipped++
                return@mapNotNull null
            }
            val teacher = obj.str("jsxm").ifBlank { obj.str("xm") }.trim()
            val weeks = obj.str("qsjsz").ifBlank { obj.str("zcd") }.trim()
            val extraHint = listOf(obj.str("cdmc"), obj.str("xkbz"), obj.str("kcxzmc"), obj.str("sjkcgs"))
                .filter { it.isNotBlank() }.joinToString(" ")
            val parsedWeeks = parseZhengfangWeeks(weeks, settings.totalWeeks)?.second
            parsedWeeks?.maxOrNull()?.let { if (it > maxParsedWeek) maxParsedWeek = it }
            val sectionId = obj.str("jxb_id").trim().ifBlank { null }
            val cand = buildOnlineCourseCandidate(
                name, teacher, extraHint, parsedWeeks, settings.totalWeeks, nextColor++,
                sectionId, obj.zhengfangCourseCode(), obj.zhengfangTeachingClass()
            )
            val inferred = if (isLikelyOnlineCourse(name, extraHint, weeks)) {
                cand
            } else {
                val label = if (listOf("实习", "实训", "课程设计", "毕业设计", "论文").any { "$name $extraHint".contains(it) }) {
                    "实践环节"
                } else {
                    "无固定时段/网课"
                }
                cand.copy(platform = label)
            }
            addOnlineCandidate(inferred)
            listOf(name, teacher, weeks).filter { it.isNotBlank() }.joinToString(" · ")
        }.distinct()

        val usedCourseIds = sessions.map { it.courseId }.toSet()
        val finalCourses = coursesByKey.values.filter { it.id in usedCourseIds }.map { course ->
            val candidate = course.portalSectionId?.let(onlineCandidatesBySection::get)
            candidate?.let {
                course.copy(
                    courseCode = course.courseCode.ifBlank { it.courseCode },
                    teachingClass = course.teachingClass.ifBlank { it.teachingClass }
                )
            } ?: course
        }
        val onlineCandidates = onlineCandidatesBySection.values.filter { cand ->
            finalCourses.none {
                if (cand.portalSectionId != null && it.portalSectionId != null) {
                    cand.portalSectionId == it.portalSectionId
                } else {
                    it.name.trim() == cand.name.trim() &&
                        (it.teacher.isBlank() || cand.teacher.isBlank() || it.teacher.trim() == cand.teacher.trim())
                }
            }
        }
        require((finalCourses.isNotEmpty() && sessions.isNotEmpty()) || onlineCandidates.isNotEmpty()) {
            "未能解析出有效的课程时间"
        }
        ParsedPortalSchedule(
            courses = finalCourses,
            sessions = sessions,
            receivedCount = array.size + practice.orEmpty().size,
            skippedCount = skipped,
            skippedReasons = skippedReasons.distinct(),
            practiceNotes = practiceNotes,
            onlineCandidates = onlineCandidates,
            requiredTotalWeeks = maxParsedWeek
        )
    }

    private val examDate = Regex("""(?<!\p{Nd})(\d{4})[-年/](\d{1,2})[-月/](\d{1,2})(?!\p{Nd})""")
    private val examTimeRange = Regex(
        """(?<!\p{Nd})(?<!\p{Nd}:)(\d{1,2}:\d{2})[\s　]*[-~至–—～−‐‑﹣][\s　]*(\d{1,2}:\d{2})(?![\p{Nd}:])"""
    )

    /** Parses Zhengfang exam datetime string like "2026-12-28(09:00-11:00)" into (date, start, end). */
    fun parseExamDateTime(raw: String): Triple<String, String, String>? {
        val text = raw.replace('：', ':').replace('－', '-')
        val dateMatch = examDate.find(text) ?: return null
        val y = dateMatch.groupValues[1].toInt()
        val m = dateMatch.groupValues[2].toInt()
        val d = dateMatch.groupValues[3].toInt()
        val date = runCatching { LocalDate.of(y, m, d) }.getOrNull() ?: return null

        val timeMatch = examTimeRange.find(text) ?: return null
        val start = parseClock(timeMatch.groupValues[1]) ?: return null
        val end = parseClock(timeMatch.groupValues[2]) ?: return null
        if (!end.isAfter(start)) return null
        return Triple(date.toString(), start.toString().take(5), end.toString().take(5))
    }

    private fun parseClock(raw: String): LocalTime? {
        val parts = raw.trim().split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val min = parts[1].toIntOrNull() ?: return null
        return runCatching { LocalTime.of(h, min) }.getOrNull()
    }

    /** Parses Zhengfang exam JSON (`items` / array) into [ExamEntity] list. */
    fun parseZhengfangExamsJson(rawJson: String, existingCourses: List<CourseEntity> = emptyList()): Result<List<ExamEntity>> =
        runCatching { parseExamRows(extractItemsArray(json.parseToJsonElement(rawJson)), existingCourses) }

    private class JwxtOmissions {
        val pendingTitles = mutableListOf<String>()
        var conflictingGrades = 0
        val examDiagnostics = if (BuildConfig.DEBUG) ExamRowDiagnostics() else null
    }

    private fun parseExamRows(
        array: JsonArray,
        existingCourses: List<CourseEntity>,
        omissions: JwxtOmissions = JwxtOmissions(),
        localTimes: LocalExamTimes? = null
    ): List<ExamEntity> {
        val courseByName = existingCourses.associateBy { it.name.trim() }
        val result = mutableListOf<ExamEntity>()
        var colorCounter = 0

        for (el in array) {
            if (el !is JsonObject) {
                omissions.examDiagnostics?.add(el)
                continue
            }
            val obj = el
            val name = obj.str("kcmc").ifBlank { obj.str("课程名称") }.trim()
            val title = if (name.endsWith("考试")) name else "${name}考试"
            val rawTime = obj.str("kssj").ifBlank { obj.str("考试时间") }
            val parsed = parseExamDateTime(rawTime)
            if (name.isBlank() || parsed == null) {
                val timePending = obj.hasPendingExamTime()
                val pending = name.isNotBlank() && timePending
                if (pending) omissions.pendingTitles.add(title)
                if (parsed == null && !timePending) localTimes?.capture(obj)
                omissions.examDiagnostics?.add(obj, pending)
                continue
            }
            val room = obj.str("cdmc").ifBlank { obj.str("考试地点") }.trim()
            val seat = obj.str("zwh").ifBlank { obj.str("座位号") }.trim()
            val location = listOf(room, if (seat.isNotBlank()) "${seat}座" else "").filter { it.isNotBlank() }.joinToString(" · ")
            val note = listOf(obj.str("ksmc"), obj.str("ksfs")).filter { it.isNotBlank() }.joinToString(" · ")
            val matchedCourse = courseByName[name]
            result += ExamEntity(
                id = UUID.randomUUID().toString(),
                title = title,
                courseId = matchedCourse?.id,
                date = parsed.first,
                startTime = parsed.second,
                endTime = parsed.third,
                location = location,
                note = note,
                colorIndex = matchedCourse?.colorIndex ?: (colorCounter++ % 6)
            )
        }
        require(result.isNotEmpty() || (array.isNotEmpty() && omissions.pendingTitles.size == array.size)) {
            val message = "未解析到包含有效日期和时间的考试记录"
            if (BuildConfig.DEBUG) {
                message + omissions.examDiagnostics?.summary()?.takeIf { it.isNotBlank() }?.let { "\n脱敏诊断\n$it" }.orEmpty()
            } else message
        }
        return result
    }

    /** Parses Zhengfang grades JSON (`items` / array) into [GradeEntity] list. */
    fun parseZhengfangGradesJson(rawJson: String): Result<List<GradeEntity>> = runCatching {
        parseGradeRows(extractItemsArray(json.parseToJsonElement(rawJson)))
    }

    private fun parseGradeRows(array: JsonArray, omissions: JwxtOmissions = JwxtOmissions()): List<GradeEntity> {
        val result = mutableListOf<GradeEntity>()
        // GradeEntity has no persisted course code. Never pick a winner for distinct codes in one batch.
        val codes = mutableMapOf<Triple<String, String, String>, String>()
        val ambiguous = mutableSetOf<Triple<String, String, String>>()

        for (el in array) {
            val obj = el as? JsonObject ?: continue
            val name = obj.str("kcmc").ifBlank { obj.str("课程名称") }.trim()
            val credit = obj.str("xf").ifBlank { obj.str("学分") }.toDoubleOrNull()
            val scoreText = obj.str("cj").ifBlank { obj.str("成绩") }.trim()
            if (name.isBlank() || credit == null || !credit.isFinite() || credit < 0 || scoreText.isBlank()) continue

            if (scoreText.toDoubleOrNull()?.isFinite() == false) continue
            val numeric = CampusLogic.parseScoreNumeric(scoreText)
            val rawJd = obj.str("jd").ifBlank { obj.str("绩点") }.toDoubleOrNull()
            if (rawJd != null && (!rawJd.isFinite() || rawJd < 0)) continue
            val computedJd = rawJd ?: CampusLogic.computeGradePoint(scoreText, numeric, GpaScale.SIT_4_0)
            val xnm = obj.str("xnm")
            val xqmmc = obj.str("xqmmc").trim()
            val xqm = obj.str("xqm").trim()
            val semester = when {
                obj.str("semester").isNotBlank() -> obj.str("semester")
                xnm.isNotBlank() -> {
                    val term = when {
                        xqmmc in setOf("1", "2", "3") -> xqmmc
                        xqm == "3" -> "1"
                        xqm == "12" -> "2"
                        xqm == "16" -> "3"
                        else -> xqmmc.ifBlank { xqm }
                    }
                    val startYear = xnm.toIntOrNull()
                    if (startYear != null && term.isNotBlank()) "$startYear-${startYear + 1}-$term" else xnm
                }
                else -> ""
            }
            val nature = obj.str("kcxzmc").ifBlank { obj.str("课程性质") }.trim()
            val examType = obj.str("ksxz").ifBlank { obj.str("考试性质") }.ifBlank { "正常考试" }.trim()
            val binary = CampusLogic.isBinaryPassGrade(scoreText)

            val grade = GradeEntity(
                id = UUID.randomUUID().toString(),
                name = name,
                credit = credit,
                scoreText = scoreText,
                scoreNumeric = numeric,
                gradePoint = computedJd,
                semester = semester,
                courseNature = nature,
                examType = examType,
                includedInGpa = !binary,
                source = "jwxt"
            )
            val code = obj.zhengfangCourseCode().ifBlank { obj.str("课程代码").trim() }
            if (code.isNotBlank()) {
                val key = CampusLogic.portalGradeKey(grade)
                if (codes.getOrPut(key) { code } != code) ambiguous += key
            }
            result += grade
        }
        if (ambiguous.isNotEmpty()) {
            val before = result.size
            result.removeAll { CampusLogic.portalGradeKey(it) in ambiguous }
            omissions.conflictingGrades = before - result.size
            require(result.isNotEmpty()) { "同名成绩对应不同课程代码，未写入，请核对教务原表" }
        }
        require(result.isNotEmpty()) { "未解析到有效的成绩记录" }
        return result
    }

    internal fun roomIdentity(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val params = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        return listOf("elcsysid", "areaid", "buildid", "roomid").map { params.str(it).trim() }
    }

    /** Parses aggregated JSON produced by [SitJsScripts.fetchEcardDataAsync] into balance and deduplicated bills. */
    fun parseEcardSyncJson(rawJson: String): Result<ParsedEcardSync> = runCatching {
        val root = json.parseToJsonElement(rawJson) as? JsonObject ?: error("电子校园卡返回格式异常")
        // Some failed account responses carry a stale data object. Its owner cannot authorize a switch.
        val account = (root["account"] as? JsonObject)?.takeIf { envelope ->
            when {
                "retcode" in envelope -> envelope.str("retcode").trim() == "0"
                "code" in envelope -> envelope.str("code").trim() in setOf("0", "200")
                else -> true // Legacy responses have no status field.
            }
        }
        val accountObj = unwrapEcardPayload(account)

        val apiBalanceYuan = accountObj?.get("balance")?.let { el ->
            val rawStr = (el as? JsonPrimitive)?.contentOrNull?.trim()
            val num = rawStr?.toDoubleOrNull()?.takeIf { it.isFinite() }
            when {
                num == null -> null
                rawStr.contains('.') -> round2(num)
                else -> round2(num / 100.0)
            }
        }
        val domObj = root["dom"] as? JsonObject
        // The bridge reads the page before fetching accountinfo. A matching session can
        // authorize other sections, but cannot establish the freshness of that snapshot.
        val legacyPageOnly = account == null && "sections" !in root &&
            "authToken" !in root && "fallbackToken" !in root
        val balanceYuan = apiBalanceYuan ?: if (legacyPageOnly) {
            domObj?.str("domBalanceText")?.let(::parseEcardDisplayNumber)
        } else null

        val studentId = accountObj?.str("stuempno")?.trim()?.ifBlank { null }
        val username = accountObj?.str("username")?.trim()?.ifBlank { null }

        val sections = root["sections"] as? JsonObject
        fun reported(section: String): EcardFetchStatus? = sections?.str(section)?.let { value ->
            EcardFetchStatus.entries.firstOrNull { it.name == value }
        }
        val billsById = linkedMapOf<String, CardRecordEntity>()
        fun readBills(billContainerKey: String, section: String): EcardFetchStatus {
            val status = reported(section)
            if (status == EcardFetchStatus.FAILED || status == EcardFetchStatus.SKIPPED) return status
            val listArray = ecardBillRows(root[billContainerKey]) ?: return EcardFetchStatus.FAILED
            var recognized = 0
            for (el in listArray) {
                val item = el as? JsonObject
                val rawAmount = item?.str("amount")?.toDoubleOrNull()?.takeIf { it.isFinite() }
                val rawTime = item?.str("paytime")?.ifBlank { item.str("transtime") }.orEmpty()
                val occurredAt = normalizeEcardDateTime(rawTime)
                if (item == null || rawAmount == null || occurredAt == null) continue
                recognized++
                val amount = round2(abs(rawAmount))
                if (amount == 0.0) continue
                val record = parseEcardBillItem(item, amount, occurredAt)
                billsById.putIfAbsent(record.id, record)
            }
            return when {
                listArray.isEmpty() && status == EcardFetchStatus.COMPLETE -> EcardFetchStatus.COMPLETE
                recognized == 0 -> EcardFetchStatus.FAILED
                recognized < listArray.size -> EcardFetchStatus.PARTIAL
                else -> status ?: EcardFetchStatus.PARTIAL
            }
        }
        val currentBills = readBills("billsCurrent", "currentBills")
        val previousBills = readBills("billsPrev", "previousBills")

        val electricityResponse = root["elecRoom"] as? JsonObject
        val elecPayload = unwrapEcardPayload(electricityResponse?.takeIf {
            ecardResponseCode(it)?.let { code -> code == "0" } ?: true
        })
        val apiKwh = elecPayload?.str("restElecDegree")?.let(::parseEcardDisplayNumber)
        val domKwh = domObj?.str("domElecDegree")?.let(::parseEcardDisplayNumber)
        // The DOM snapshot predates the network request. Never promote it over an explicit failure.
        val electricityKwh = when (reported("electricity")) {
            EcardFetchStatus.FAILED, EcardFetchStatus.SKIPPED, EcardFetchStatus.PARTIAL -> null
            EcardFetchStatus.COMPLETE -> apiKwh
            null -> if ("elecRoom" in root) apiKwh else domKwh
        }
        val roomLabel = listOf(
            root.str("boundRoomName"),
            domObj?.str("domRoomName").orEmpty(),
            listOf(elecPayload?.str("buiName").orEmpty(), elecPayload?.str("roomName").orEmpty())
                .filter { it.isNotBlank() }.joinToString("")
        ).firstOrNull { it.isNotBlank() }

        val authToken = if (root["account"] == kotlinx.serialization.json.JsonNull) {
            root.str("fallbackToken").trim().ifBlank { null }
        } else {
            root.str("authToken").trim().takeIf { account != null && it.isNotBlank() }
        }
        val boundRoomParamsJson = (root["boundRoomParams"] as? JsonObject)?.toString()
        val records = billsById.values.sortedByDescending { it.occurredAt }
        require(balanceYuan != null || records.isNotEmpty() || electricityKwh != null ||
            currentBills == EcardFetchStatus.COMPLETE || previousBills == EcardFetchStatus.COMPLETE) {
            "未获取到校园卡余额、账单流水或宿舍余电，请确认已在电子校园卡首页登录后重试"
        }
        ParsedEcardSync(
            balanceYuan = balanceYuan,
            studentId = studentId,
            username = username,
            records = records,
            electricityRoomLabel = roomLabel,
            electricityRemainingKwh = electricityKwh,
            authToken = authToken,
            boundRoomParamsJson = boundRoomParamsJson,
            // Only the electricity page supplies these visible form fields. A cached room alone is not proof.
            visibleRoomMatches = studentId != null && !roomLabel.isNullOrBlank() &&
                domObj?.str("domRoomName")?.trim() == roomLabel.trim() && apiKwh != null && apiKwh == domKwh,
            sections = EcardSyncSections(
                currentBills,
                previousBills,
                when {
                    electricityKwh != null -> EcardFetchStatus.COMPLETE
                    reported("electricity") == EcardFetchStatus.SKIPPED -> EcardFetchStatus.SKIPPED
                    else -> EcardFetchStatus.FAILED
                }
            )
        )
    }

    private fun unwrapEcardPayload(element: JsonElement?): JsonObject? {
        val obj = element as? JsonObject ?: return null
        val innerData = obj["data"] as? JsonObject
        return if (innerData != null && (
                "balance" in innerData || "list" in innerData || "data" in innerData ||
                    "stuempno" in innerData || "restElecDegree" in innerData
                )
        ) {
            innerData
        } else {
            obj
        }
    }

    private val ecardDisplayNumber = Regex("-?\\d+(?:\\.\\d+)?")

    private fun parseEcardDisplayNumber(raw: String): Double? =
        ecardDisplayNumber.find(raw)?.value?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(::round2)

    private fun parseEcardBillItem(item: JsonObject, amount: Double, occurredAt: String): CardRecordEntity {
        val tradeType = item.str("tradetype").trim()
        val shopName = item.str("shopname").trim()
        val billName = item.str("billname").trim()
        val routeInfo = item.str("routeinfo").trim()

        val combinedText = "$shopName $billName $routeInfo"
        val type = when {
            tradeType == "1" -> CardRecordType.TOPUP
            combinedText.contains("电费") || combinedText.contains("控电") || combinedText.contains("购电") ->
                CardRecordType.ELECTRICITY
            else -> CardRecordType.EXPENSE
        }

        val title = when (type) {
            CardRecordType.TOPUP -> listOf(billName.ifBlank { "校园卡充值" }, routeInfo)
                .filter { it.isNotBlank() }.distinct().joinToString(" · ")
            CardRecordType.ELECTRICITY, CardRecordType.EXPENSE ->
                listOf(shopName, billName).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    .ifBlank { if (type == CardRecordType.ELECTRICITY) "电费支出" else "校园卡消费" }
        }
        val txNo = listOf(
            "billno",
            "tradeno",
            "orderno",
            "refno",
            "serialno",
            "flowno",
            "jnno",
            "billid",
            "id"
        ).firstNotNullOfOrNull { key ->
            item.str(key).trim().takeIf { it.isNotBlank() }
        }
        val seed = if (txNo != null) {
            "ecard|tx|$txNo|${type.name}|$occurredAt|$amount"
        } else {
            "ecard|${type.name}|$occurredAt|$amount|$title"
        }
        val prefix = if (txNo != null) "ecard-tx-" else "ecard-"
        val id = prefix + UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
        return CardRecordEntity(
            id = id,
            type = type,
            title = title,
            amount = amount,
            balanceAfter = null,
            occurredAt = occurredAt
        )
    }

    private fun normalizeEcardDateTime(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val digits = trimmed.filter(Char::isDigit)
        if (digits.length >= 12) {
            val y = digits.substring(0, 4).toIntOrNull() ?: return null
            val m = digits.substring(4, 6).toIntOrNull() ?: return null
            val d = digits.substring(6, 8).toIntOrNull() ?: return null
            val hh = digits.substring(8, 10).toIntOrNull() ?: return null
            val mm = digits.substring(10, 12).toIntOrNull() ?: return null
            val ss = if (digits.length >= 14) digits.substring(12, 14).toIntOrNull() ?: 0 else 0
            return runCatching {
                LocalDateTime.of(y, m, d, hh, mm, ss).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            }.getOrNull()
        }
        return runCatching {
            LocalDateTime.parse(trimmed.replace(' ', 'T')).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        }.getOrNull()
    }

    private fun isLikelyOnlineCourse(name: String, location: String, zcd: String): Boolean {
        val hay = "$name $location $zcd"
        return listOf("线上", "慕课", "MOOC", "mooc", "尔雅", "超星", "学习通", "智慧树", "网课", "在线", "雨课堂")
            .any { hay.contains(it) }
    }

    private fun inferOnlinePlatform(name: String, location: String): String {
        val hay = "$name $location"
        return when {
            hay.contains("尔雅") || hay.contains("超星") || hay.contains("学习通") -> "超星学习通"
            hay.contains("智慧树") -> "智慧树"
            hay.contains("雨课堂") -> "雨课堂"
            hay.contains("MOOC", ignoreCase = true) || hay.contains("慕课") -> "中国大学MOOC"
            else -> "线上平台"
        }
    }

    private fun buildOnlineCourseCandidate(
        name: String,
        teacher: String,
        location: String,
        weeks: List<Int>?,
        defaultTotalWeeks: Int,
        colorIndex: Int,
        sectionId: String?,
        courseCode: String,
        teachingClass: String
    ): CourseEntity {
        val startW = (weeks?.minOrNull() ?: 1).coerceAtLeast(1)
        val endW = (weeks?.maxOrNull() ?: defaultTotalWeeks).coerceAtLeast(startW)
        return CourseEntity(
            id = UUID.randomUUID().toString(),
            name = name,
            teacher = teacher,
            location = location,
            colorIndex = colorIndex % 6,
            kind = CourseKind.ONLINE,
            platform = inferOnlinePlatform(name, location),
            startWeek = startW,
            endWeek = endW,
            portalSectionId = sectionId,
            courseCode = courseCode,
            teachingClass = teachingClass
        )
    }

    private fun JsonObject.zhengfangCourseCode(): String =
        str("kch").ifBlank { str("kch_id") }.ifBlank { str("kcbh") }.trim()

    private fun JsonObject.zhengfangTeachingClass(): String =
        str("jxbmc").ifBlank { str("jxb") }.trim()

    private fun sessionSignature(s: SessionEntity): String =
        "${s.weekday}_${s.startPeriod}_${s.endPeriod}_${ScheduleLogic.effectiveWeeks(s).sorted().joinToString(",")}"

    private fun compatibleSection(first: CourseEntity, second: CourseEntity): Boolean =
        first.portalSectionId == null || second.portalSectionId == null || first.portalSectionId == second.portalSectionId

    internal fun matchPortalCourses(
        incoming: List<CourseEntity>,
        existing: List<CourseEntity>,
        incomingSessions: List<SessionEntity> = emptyList(),
        existingSessions: List<SessionEntity> = emptyList()
    ): Map<String, CourseEntity> {
        val matches = linkedMapOf<String, CourseEntity>()
        val used = mutableSetOf<String>()
        val newSlots = incomingSessions.groupBy { it.courseId }.mapValues { (_, sessions) ->
            sessions.map(::sessionSignature).toSet()
        }
        val oldSlots = existingSessions.groupBy { it.courseId }.mapValues { (_, sessions) ->
            sessions.map(::sessionSignature).toSet()
        }
        fun matchUnique(criterion: (CourseEntity, CourseEntity) -> Boolean) {
            val remainingNew = incoming.filterNot { it.id in matches }
            val remainingOld = existing.filterNot { it.id in used }
            val choices = remainingNew.associateWith { entry ->
                remainingOld.filter { compatibleSection(entry, it) && criterion(entry, it) }
            }
            val reverseCounts = choices.values.flatten().groupingBy { it.id }.eachCount()
            for ((entry, candidates) in choices) {
                val candidate = candidates.singleOrNull() ?: continue
                if (reverseCounts[candidate.id] == 1) {
                    matches[entry.id] = candidate
                    used += candidate.id
                }
            }
        }
        fun sameSection(new: CourseEntity, old: CourseEntity) =
            new.portalSectionId != null && new.portalSectionId == old.portalSectionId
        fun sameName(new: CourseEntity, old: CourseEntity) = new.name.trim() == old.name.trim()
        fun sameTeacher(new: CourseEntity, old: CourseEntity) =
            new.teacher.isNotBlank() && new.teacher.trim() == old.teacher.trim()
        fun sameRoom(new: CourseEntity, old: CourseEntity) =
            new.location.isNotBlank() && new.location.trim() == old.location.trim()
        fun compatibleTeacher(new: CourseEntity, old: CourseEntity) =
            new.teacher.isBlank() || old.teacher.isBlank() || sameTeacher(new, old)

        matchUnique { new, old -> sameSection(new, old) && sameRoom(new, old) }
        matchUnique(::sameSection)
        matchUnique { new, old -> sameName(new, old) && sameTeacher(new, old) && sameRoom(new, old) }
        matchUnique { new, old -> sameName(new, old) && sameTeacher(new, old) }
        matchUnique { new, old ->
            sameName(new, old) && compatibleTeacher(new, old) &&
                newSlots[new.id]?.intersect(oldSlots[old.id].orEmpty())?.isNotEmpty() == true
        }
        matchUnique { new, old -> sameName(new, old) && compatibleTeacher(new, old) && sameRoom(new, old) }
        val newNameCount = incoming.groupingBy { it.name.trim() }.eachCount()
        val oldNameCount = existing.groupingBy { it.name.trim() }.eachCount()
        matchUnique { new, old ->
            sameName(new, old) && compatibleTeacher(new, old) &&
                newNameCount[new.name.trim()] == 1 && oldNameCount[old.name.trim()] == 1
        }
        return matches
    }

    fun diffPortalSchedule(
        parsed: ParsedPortalSchedule,
        existingCourses: List<CourseEntity>,
        existingSessions: List<SessionEntity>,
        includeOnlineCandidates: Boolean = true
    ): PortalScheduleDiff {
        val existingScheduled = existingCourses.filter { it.kind == CourseKind.SCHEDULED }
        val existingOnline = existingCourses.filter { it.kind == CourseKind.ONLINE }
        val parsedSessionsByCourse = parsed.sessions.groupBy { it.courseId }
        val existingSessionsByCourse = existingSessions.groupBy { it.courseId }

        val scheduledMatches = matchPortalCourses(parsed.courses, existingScheduled, parsed.sessions, existingSessions)
        val added = mutableListOf<CourseEntity>()
        val updated = mutableListOf<CourseEntity>()
        val changes = mutableListOf<PortalCourseChange>()
        val unchanged = mutableListOf<CourseEntity>()
        fun sameCourseInfo(incoming: CourseEntity, existing: CourseEntity): Boolean =
            incoming.courseCode.ifBlank { existing.courseCode } == existing.courseCode &&
                incoming.teachingClass.ifBlank { existing.teachingClass } == existing.teachingClass

        for (incoming in parsed.courses) {
            val matched = scheduledMatches[incoming.id]
            if (matched == null) {
                added += incoming
            } else {
                val incomingSigs = parsedSessionsByCourse[incoming.id].orEmpty().map(::sessionSignature).sorted()
                val existingSigs = existingSessionsByCourse[matched.id].orEmpty().map(::sessionSignature).sorted()
                val sameMeta = incoming.name.trim() == matched.name.trim() &&
                    incoming.teacher.trim().ifBlank { matched.teacher.trim() } == matched.teacher.trim() &&
                    incoming.location.trim().ifBlank { matched.location.trim() } == matched.location.trim() &&
                    sameCourseInfo(incoming, matched)
                if (sameMeta && incomingSigs == existingSigs) {
                    unchanged += matched
                } else {
                    updated += incoming
                    changes += PortalCourseChange(
                        matched, incoming,
                        existingSessionsByCourse[matched.id].orEmpty(),
                        parsedSessionsByCourse[incoming.id].orEmpty()
                    )
                }
            }
        }

        val claimedScheduled = scheduledMatches.values.mapTo(mutableSetOf()) { it.id }
        val removedScheduled = if (parsed.courses.isEmpty()) emptyList()
            else existingScheduled.filter { it.id !in claimedScheduled }

        if (includeOnlineCandidates && parsed.onlineCandidates.isNotEmpty()) {
            val onlineMatches = matchPortalCourses(parsed.onlineCandidates, existingOnline)
            for (incoming in parsed.onlineCandidates) {
                val matched = onlineMatches[incoming.id]
                if (matched == null) {
                    added += incoming
                } else {
                    val sameOnline = incoming.teacher.trim().ifBlank { matched.teacher.trim() } == matched.teacher.trim() &&
                        incoming.platform.trim().ifBlank { matched.platform.trim() } == matched.platform.trim() &&
                        incoming.startWeek == matched.startWeek &&
                        incoming.endWeek == matched.endWeek &&
                        sameCourseInfo(incoming, matched)
                    if (sameOnline) {
                        unchanged += matched
                    } else {
                        updated += incoming
                        changes += PortalCourseChange(matched, incoming)
                    }
                }
            }
        }

        return PortalScheduleDiff(
            addedCourses = added,
            updatedCourses = updated,
            unchangedCourses = unchanged,
            removedScheduledCourses = removedScheduled,
            changes = changes
        )
    }

    internal fun mergePortalScheduleForAppend(
        parsed: ParsedPortalSchedule,
        existingCourses: List<CourseEntity>,
        existingSessions: List<SessionEntity>,
        includeOnline: Boolean
    ): PortalScheduleAppend {
        val matches = matchPortalCourses(
            parsed.courses, existingCourses.filter { it.kind == CourseKind.SCHEDULED },
            parsed.sessions, existingSessions
        )
        val courseIdMap = mutableMapOf<String, String>()
        val coursesToSave = mutableListOf<CourseEntity>()
        var updatedCourseCount = 0
        for (incoming in parsed.courses) {
            val existing = matches[incoming.id]?.takeIf {
                it.location.trim() == incoming.location.trim() || incoming.location.isBlank()
            }
            if (existing == null) {
                courseIdMap[incoming.id] = incoming.id
                coursesToSave += incoming
            } else {
                courseIdMap[incoming.id] = existing.id
                val updated = existing.copy(
                    courseCode = incoming.courseCode.ifBlank { existing.courseCode },
                    teachingClass = incoming.teachingClass.ifBlank { existing.teachingClass }
                )
                if (updated != existing) {
                    coursesToSave += updated
                    updatedCourseCount++
                }
            }
        }

        fun sessionKey(session: SessionEntity) = "${session.courseId}|${sessionSignature(session)}"
        val existingKeys = existingSessions.mapTo(mutableSetOf(), ::sessionKey)
        val sessionsToSave = parsed.sessions.mapNotNull { incoming ->
            val candidate = incoming.copy(courseId = courseIdMap[incoming.courseId] ?: incoming.courseId)
            candidate.takeIf { existingKeys.add(sessionKey(it)) }
        }
        val onlineToSave = if (includeOnline) {
            mergeOnlineCourseCandidates(parsed.onlineCandidates, existingCourses)
        } else {
            emptyList()
        }
        return PortalScheduleAppend(
            courses = coursesToSave + onlineToSave,
            sessions = sessionsToSave,
            itemCount = sessionsToSave.size + updatedCourseCount + onlineToSave.size
        )
    }

    internal fun mergeOnlineCourseCandidates(
        candidates: List<CourseEntity>,
        existingCourses: List<CourseEntity>
    ): List<CourseEntity> {
        val matches = matchPortalCourses(candidates, existingCourses.filter { it.kind == CourseKind.ONLINE })
        return candidates.filter { it.name.isNotBlank() }.map { incoming ->
            val existing = matches[incoming.id]
            existing?.copy(
                teacher = incoming.teacher.ifBlank { existing.teacher },
                platform = incoming.platform.ifBlank { existing.platform },
                startWeek = incoming.startWeek,
                endWeek = incoming.endWeek,
                note = incoming.note.ifBlank { existing.note },
                portalSectionId = incoming.portalSectionId ?: existing.portalSectionId,
                courseCode = incoming.courseCode.ifBlank { existing.courseCode },
                teachingClass = incoming.teachingClass.ifBlank { existing.teachingClass }
            ) ?: incoming
        }
    }

    fun mergePortalScheduleForReplace(
        parsed: ParsedPortalSchedule,
        existingCourses: List<CourseEntity>,
        existingSessions: List<SessionEntity>,
        includeOnlineCandidates: Boolean
    ): MergedPortalSchedule {
        val existingScheduled = existingCourses.filter { it.kind == CourseKind.SCHEDULED }
        val existingOnline = existingCourses.filter { it.kind == CourseKind.ONLINE }
        val existingActivities = existingCourses.filter { it.kind == CourseKind.ACTIVITY }
        val activityIds = existingActivities.map { it.id }.toSet()
        val preservedActivitySessions = existingSessions.filter { it.courseId in activityIds }
        val scheduledMatches = matchPortalCourses(parsed.courses, existingScheduled, parsed.sessions, existingSessions)
        val courseIdMap = mutableMapOf<String, String>()

        val scheduledCourses = parsed.courses.map { incoming ->
            val matched = scheduledMatches[incoming.id]
            if (matched != null) {
                courseIdMap[incoming.id] = matched.id
                incoming.copy(
                    id = matched.id,
                    teacher = incoming.teacher.ifBlank { matched.teacher },
                    location = incoming.location.ifBlank { matched.location },
                    colorIndex = matched.colorIndex,
                    note = matched.note,
                    portalSectionId = incoming.portalSectionId ?: matched.portalSectionId,
                    courseCode = incoming.courseCode.ifBlank { matched.courseCode },
                    teachingClass = incoming.teachingClass.ifBlank { matched.teachingClass }
                )
            } else {
                courseIdMap[incoming.id] = incoming.id
                incoming
            }
        }

        val claimedSessions = mutableSetOf<String>()
        val existingBySig = existingSessions.groupBy { "${it.courseId}|${sessionSignature(it)}" }
        val exactSessions = parsed.sessions.map { s ->
            val mappedCourseId = courseIdMap[s.courseId] ?: s.courseId
            val key = "$mappedCourseId|${sessionSignature(s)}"
            val matchedSession = existingBySig[key].orEmpty().firstOrNull { claimedSessions.add(it.id) }
            if (matchedSession != null) {
                s.copy(id = matchedSession.id, courseId = mappedCourseId)
            } else {
                s.copy(courseId = mappedCourseId)
            }
        }
        val unmatchedIncoming = exactSessions.filterNot { it.id in claimedSessions }
        val oldByCourse = existingSessions.filterNot { it.id in claimedSessions }.groupBy { it.courseId }
        val remappedSessions = exactSessions.map { incoming ->
            if (incoming.id in claimedSessions) return@map incoming
            fun sameSlot(session: SessionEntity) = session.courseId == incoming.courseId &&
                session.weekday == incoming.weekday && session.startPeriod == incoming.startPeriod &&
                session.endPeriod == incoming.endPeriod
            val old = oldByCourse[incoming.courseId].orEmpty().filter(::sameSlot).singleOrNull()
            if (old != null && unmatchedIncoming.count(::sameSlot) == 1) incoming.copy(id = old.id) else incoming
        }

        val onlineCourses = if (includeOnlineCandidates && parsed.onlineCandidates.isNotEmpty()) {
            val onlineMatches = matchPortalCourses(parsed.onlineCandidates, existingOnline)
            val claimedOnline = onlineMatches.values.mapTo(mutableSetOf()) { it.id }
            val mergedCandidates = parsed.onlineCandidates.map { incoming ->
                val matched = onlineMatches[incoming.id]
                if (matched != null) {
                    incoming.copy(
                        id = matched.id,
                        teacher = incoming.teacher.ifBlank { matched.teacher },
                        location = incoming.location.ifBlank { matched.location },
                        colorIndex = matched.colorIndex,
                        note = matched.note,
                        platform = incoming.platform.ifBlank { matched.platform },
                        deadlineDate = matched.deadlineDate,
                        completedTasks = matched.completedTasks,
                        totalTasks = matched.totalTasks,
                        lastCheckedWeek = matched.lastCheckedWeek,
                        portalSectionId = incoming.portalSectionId ?: matched.portalSectionId,
                        courseCode = incoming.courseCode.ifBlank { matched.courseCode },
                        teachingClass = incoming.teachingClass.ifBlank { matched.teachingClass }
                    )
                } else {
                    incoming
                }
            }
            existingOnline.filter { it.id !in claimedOnline } + mergedCandidates
        } else {
            existingOnline
        }

        val claimedScheduled = scheduledMatches.values.mapTo(mutableSetOf()) { it.id }
        val unmatchedCourses = parsed.courses.filterNot { it.id in scheduledMatches }
        val ambiguous = existingScheduled.filter { old ->
            old.id !in claimedScheduled && unmatchedCourses.any { incoming ->
                incoming.name.trim() == old.name.trim() && compatibleSection(incoming, old)
            }
        }.mapTo(mutableSetOf()) { it.id }
        return MergedPortalSchedule(
            scheduledCourses = if (parsed.courses.isEmpty()) existingScheduled else scheduledCourses,
            sessions = if (parsed.courses.isEmpty()) existingSessions else remappedSessions + preservedActivitySessions,
            onlineCourses = onlineCourses,
            activityCourses = existingActivities,
            ambiguousCourseIds = ambiguous
        )
    }

    fun portalImportImpact(
        merged: MergedPortalSchedule,
        adjustments: List<SessionExceptionEntity>,
        todos: List<CourseTodoEntity>,
        exams: List<ExamEntity>
    ): PortalImportImpact {
        val courseIds = (merged.scheduledCourses + merged.onlineCourses + merged.activityCourses).mapTo(mutableSetOf()) { it.id }
        val sessionIds = merged.sessions.mapTo(mutableSetOf()) { it.id }
        return PortalImportImpact(
            ambiguousCourseIds = merged.ambiguousCourseIds,
            adjustments = adjustments.filter { it.sessionId !in sessionIds },
            todos = todos.filter { it.courseId !in courseIds },
            exams = exams.filter { it.courseId != null && it.courseId !in courseIds }
        )
    }

    private const val SECOND_CLASS_WHITESPACE = """[\t-\r \u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF]"""
    private val secondClassZeroWidth = Regex("[\u200B-\u200D\uFEFF]")
    private val secondClassStudentId = Regex("[0-9]{8,12}")
    internal fun isSecondClassStudentId(value: String) = secondClassStudentId.matches(value)
    private val secondClassIdOnly = Regex("""[（(]?([0-9]{8,12})[）)]?""")
    private val secondClassLabeledId =
        Regex("""(?:^|$SECOND_CLASS_WHITESPACE|[，,;；|])学号$SECOND_CLASS_WHITESPACE*[:：]?$SECOND_CLASS_WHITESPACE*([0-9]{8,12})(?![0-9])""")
    private val secondClassIdLabel = Regex("""学号$SECOND_CLASS_WHITESPACE*[:：]?""")
    private val secondClassProfileHeader = Regex("""([^0-9:：]{2,24}?)$SECOND_CLASS_WHITESPACE*[（(]?([0-9]{8,12})[）)]?""")
    private val secondClassProfileName = Regex("[^0-9:：]{2,24}")
    private val secondClassProfileField =
        Regex("""^(年$SECOND_CLASS_WHITESPACE*级|学$SECOND_CLASS_WHITESPACE*院|专$SECOND_CLASS_WHITESPACE*业|班$SECOND_CLASS_WHITESPACE*级)$SECOND_CLASS_WHITESPACE*(?:[:：]|$)""")
    private val secondClassProfileWhitespace = Regex("$SECOND_CLASS_WHITESPACE+")
    private val secondClassProfileControls = setOf(
        "全选", "导出", "重置条件", "第二课堂学分情况",
        "班级", "年级", "学院", "专业",
        "活动编号", "项目编号", "记录编号", "编号", "创建时间",
        "活动名称", "项目名称", "主办方", "活动时间", "活动地点", "审核状态",
        "联系电话", "手机号", "电话", "群号", "QQ群", "QQ"
    )
    private val secondClassForbiddenPrefix =
        Regex("班级|年级|学院|专业|编号|创建时间|活动|项目|主办方|审核|群号|电话|手机|qq|微信", RegexOption.IGNORE_CASE)

    private fun isValidSecondClassProfilePrefix(label: String): Boolean {
        val compact = secondClassProfileWhitespace.replace(label, "")
        return compact.length >= 2 &&
            compact !in secondClassProfileControls &&
            !secondClassForbiddenPrefix.containsMatchIn(compact)
    }

    private fun extractSecondClassStudentId(lines: List<String>): String {
        val cleaned = lines.mapNotNull { raw ->
            secondClassZeroWidth.replace(raw, "").trim().takeIf(String::isNotEmpty)
        }
        for ((index, line) in cleaned.withIndex()) {
            secondClassLabeledId.find(line)?.let { return it.groupValues[1] }
            if (secondClassIdLabel.matches(line)) {
                val next = cleaned.getOrNull(index + 1).orEmpty()
                secondClassIdOnly.matchEntire(next)?.let { return it.groupValues[1] }
            }
        }

        val weakCandidates = linkedSetOf<String>()
        for ((index, line) in cleaned.withIndex()) {
            val previous = cleaned.getOrNull(index - 1).orEmpty()
            val headerMatch = secondClassProfileHeader.matchEntire(line)
            val candidate = headerMatch?.takeIf { isValidSecondClassProfilePrefix(it.groupValues[1]) }?.groupValues?.get(2)
                ?: secondClassIdOnly.matchEntire(line)?.takeIf {
                    secondClassProfileName.matches(previous) && isValidSecondClassProfilePrefix(previous)
                }?.groupValues?.get(1)
                ?: continue
            val fields = (index + 1..minOf(cleaned.lastIndex, index + 12)).mapNotNullTo(mutableSetOf()) {
                secondClassProfileField.find(cleaned[it])?.groupValues?.get(1)?.let { label ->
                    secondClassProfileWhitespace.replace(label, "")
                }
            }
            if (fields.size >= 2 && fields.any { it != "学院" }) {
                weakCandidates += candidate
            }
        }
        return weakCandidates.singleOrNull().orEmpty()
    }

    /** Parses second-class summary JSON extracted from `https://xg.sit.edu.cn/dektxf/xfqktj`. */
    fun parseSecondClassSummaryJson(
        rawJson: String,
        syncedAt: String = LocalDateTime.now().withNano(0).toString()
    ): Result<SecondClassSummarySnapshot> = runCatching {
        val root = json.parseToJsonElement(rawJson) as? JsonObject
            ?: error("学工系统汇总页返回格式异常")
        if ((root["timedOut"] as? JsonPrimitive)?.booleanOrNull == true) {
            error("学工汇总页加载超时，请重试")
        }
        require(root.str("status").trim() in setOf("", "COMPLETE")) { "学工汇总页未完整加载，请重试" }
        val routePath = root.str("routePath").trim().trimEnd('/')
        if (routePath.isNotBlank() && routePath != "/dektxf/xfqktj" && !routePath.startsWith("/dektxf/xfqktj/")) {
            error("当前页面不是「第二课堂学分情况」汇总页")
        }

        val fieldMap = linkedMapOf<String, String>()
        (root["fields"] as? JsonObject)?.forEach { (k, v) ->
            val key = k.trim().trimEnd('：', ':')
            val value = (v as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (key.isNotBlank() && value.isNotBlank()) {
                fieldMap[key] = value
            }
        }
        val lines = (root["lines"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
        for (line in lines) {
            val sepIdx = line.indexOf('：').takeIf { it > 0 } ?: line.indexOf(':').takeIf { it > 0 } ?: -1
            if (sepIdx > 0) {
                val key = line.substring(0, sepIdx).trim()
                val value = line.substring(sepIdx + 1).trim()
                if (key.isNotBlank() && value.isNotBlank()) {
                    fieldMap.putIfAbsent(key, value)
                }
            }
        }

        fun pickScaled(vararg keys: String): Int? {
            for (key in keys) {
                val raw = fieldMap[key] ?: continue
                SecondClassLogic.parseCreditsScaled(raw)?.let { return it }
            }
            return null
        }

        val totalScoreScaled = pickScaled("第二课堂得分", "总得分")
        val effectiveCreditsScaled = pickScaled("学分", "有效学分", "累计学分", "第二课堂学分")
        val moralTotalScaled = pickScaled("德育合计", "德育")
        val moralLectureScaled = pickScaled("讲座报告、主题教育", "讲座报告", "主题教育")
        val moralSafetyScaled = pickScaled("安全教育")
        val moralVolunteerScaled = pickScaled("志愿公益")
        val laborTotalScaled = pickScaled("劳育合计", "劳育")
        val laborInnovationScaled = pickScaled("三创活动", "三创")
        val laborPracticeScaled = pickScaled("社会实践")
        val laborCivilizationScaled = pickScaled("校园文明")
        val laborExperienceScaled = pickScaled("劳动教育实践")
        val aestheticTotalScaled = pickScaled("美育合计", "美育")
        val healthTotalScaled = pickScaled("健康教育合计", "健康教育")

        require(
            effectiveCreditsScaled != null ||
                totalScoreScaled != null ||
                moralTotalScaled != null ||
                laborTotalScaled != null ||
                aestheticTotalScaled != null ||
                healthTotalScaled != null
        ) {
            "未识别到第二课堂学分汇总，请确认已在「第二课堂学分情况」页加载完成后再同步"
        }

        val ownerStudentId = root.str("studentId").trim()
            .ifBlank { fieldMap["学号"]?.takeIf(secondClassStudentId::matches).orEmpty() }
            .ifBlank { extractSecondClassStudentId(lines) }

        SecondClassSummarySnapshot(
            syncedAt = syncedAt,
            ownerStudentId = ownerStudentId,
            totalScoreScaled = totalScoreScaled,
            effectiveCreditsScaled = effectiveCreditsScaled,
            moralTotalScaled = moralTotalScaled,
            moralLectureScaled = moralLectureScaled,
            moralSafetyScaled = moralSafetyScaled,
            moralVolunteerScaled = moralVolunteerScaled,
            laborTotalScaled = laborTotalScaled,
            laborInnovationScaled = laborInnovationScaled,
            laborPracticeScaled = laborPracticeScaled,
            laborCivilizationScaled = laborCivilizationScaled,
            laborExperienceScaled = laborExperienceScaled,
            aestheticTotalScaled = aestheticTotalScaled,
            healthTotalScaled = healthTotalScaled
        )
    }

    internal fun fallbackSecondClassRecordSchoolId(
        title: String,
        category: SecondClassCategory,
        subCategory: String,
        creditsScaled: Int,
        createdAt: String,
        schoolYear: String,
        semester: String
    ): String =
        "xg_rec_${stableHash("$title|${category.name}|$subCategory|$creditsScaled|$createdAt|$schoolYear|$semester")}"

    private fun JsonObject.secondClassListStatus(): SecondClassSyncStatus {
        val raw = str("status").trim()
        if (raw.isEmpty()) return SecondClassSyncStatus.COMPLETE
        return SecondClassSyncStatus.entries.firstOrNull { it.name == raw && it != SecondClassSyncStatus.FAILED }
            ?: error("二课列表状态异常，请重新同步")
    }

    /** Parses certified second-class records from `https://xg.sit.edu.cn/apply-manage/xsrd`. */
    fun parseSecondClassRecordsJson(rawJson: String): Result<ParsedSecondClassRecords> = runCatching {
        val root = json.parseToJsonElement(rawJson) as? JsonObject
            ?: error("认定明细返回格式异常")
        if ((root["timedOut"] as? JsonPrimitive)?.booleanOrNull == true || root.str("status") == "FAILED") {
            error("认定明细加载超时或失败，请重试")
        }
        val routePath = root.str("routePath").trim().trimEnd('/')
        if (routePath.isNotBlank() && routePath != "/apply-manage/xsrd" && !routePath.startsWith("/apply-manage/xsrd/")) {
            error("当前页面不是「第二课堂认定明细」页")
        }
        val arr = root["items"] as? JsonArray ?: error("未找到认定明细列表")
        val reportedStatus = root.secondClassListStatus()
        val reportedTotal = root.str("reportedTotal").toIntOrNull()
        val studentId = root.str("studentId").trim()

        val dedup = linkedMapOf<String, SecondClassRecordEntity>()
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val title = obj.str("活动名称").trim().ifBlank { obj.str("项目名称").trim() }
            if (title.isBlank()) continue
            val creditsScaled = SecondClassLogic.parseCreditsScaled(obj.str("认定学分")) ?: continue
            val category = mapSecondClassCategory(obj.str("学分大类"), obj.str("学分类别"))
            val subCategory = obj.str("学分类别").trim().ifBlank { obj.str("项目名称").trim() }
            val schoolYear = obj.str("学年").trim()
            val semester = obj.str("学期").trim()
            val createdAt = obj.str("创建时间").trim()
            val rawId = listOf("schoolRecordId", "recordId", "id", "记录编号", "活动编号", "编号")
                .firstNotNullOfOrNull { key -> obj.str(key).trim().takeIf { it.isNotBlank() } }
                .orEmpty()
            val stableSchoolId = rawId.ifBlank {
                fallbackSecondClassRecordSchoolId(
                    title = title,
                    category = category,
                    subCategory = subCategory,
                    creditsScaled = creditsScaled,
                    createdAt = createdAt,
                    schoolYear = schoolYear,
                    semester = semester
                )
            }
            val note = buildList {
                obj.str("学分来源").trim().takeIf { it.isNotBlank() }?.let { add("来源：$it") }
                obj.str("项目名称").trim().takeIf { it.isNotBlank() && it != subCategory }?.let { add(it) }
            }.joinToString(" · ")
            dedup.putIfAbsent(
                stableSchoolId,
                SecondClassRecordEntity(
                    id = "xg_$stableSchoolId",
                    schoolRecordId = stableSchoolId,
                    title = title,
                    category = category,
                    subCategory = subCategory,
                    creditsScaled = creditsScaled,
                    status = SecondClassRecordStatus.CERTIFIED,
                    source = "xg",
                    schoolYear = schoolYear,
                    semester = semester,
                    createdAt = createdAt,
                    note = note
                )
            )
        }
        if (dedup.isEmpty()) {
            if (arr.isNotEmpty() || (reportedTotal != null && reportedTotal > 0)) {
                error("未能识别认定明细条目，请刷新后重试")
            }
            if (reportedStatus == SecondClassSyncStatus.PARTIAL) {
                return@runCatching ParsedSecondClassRecords(
                    status = SecondClassSyncStatus.PARTIAL,
                    studentId = studentId,
                    records = emptyList(),
                    reportedTotal = reportedTotal
                )
            }
            return@runCatching ParsedSecondClassRecords(
                status = SecondClassSyncStatus.EMPTY,
                studentId = studentId,
                records = emptyList(),
                reportedTotal = reportedTotal ?: 0
            )
        }
        val finalStatus = if (reportedStatus != SecondClassSyncStatus.COMPLETE || dedup.size != arr.size ||
            (reportedTotal != null && dedup.size != reportedTotal)
        ) {
            SecondClassSyncStatus.PARTIAL
        } else {
            SecondClassSyncStatus.COMPLETE
        }
        ParsedSecondClassRecords(
            status = finalStatus,
            studentId = studentId,
            records = dedup.values.toList(),
            reportedTotal = reportedTotal
        )
    }

    /** Parses applied campus activities (and optional "查看" detail popup) from `https://xg.sit.edu.cn/apply-manage/group/xshd`. */
    fun parseAppliedActivitiesJson(rawJson: String): Result<ParsedAppliedActivities> = runCatching {
        val root = json.parseToJsonElement(rawJson) as? JsonObject
            ?: error("报名结果返回格式异常")
        if ((root["timedOut"] as? JsonPrimitive)?.booleanOrNull == true || root.str("status") == "FAILED") {
            error("报名列表加载超时或失败，请重试")
        }
        val routePath = root.str("routePath").trim().trimEnd('/')
        if (routePath.isNotBlank() && routePath != "/apply-manage/group/xshd" && !routePath.startsWith("/apply-manage/group/xshd/")) {
            error("当前页面不是「报名结果查询」页")
        }
        val arr = root["items"] as? JsonArray ?: error("未找到报名活动列表")
        val reportedStatus = root.secondClassListStatus()
        val studentId = root.str("studentId").trim()

        val dedup = linkedMapOf<String, CampusActivityEntity>()
        var detailMatched = 0
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val title = obj.str("活动名称").trim()
            if (title.isBlank()) continue
            val category = mapSecondClassCategory(obj.str("学分大类"), obj.str("学分类别"))
            val subCategory = obj.str("学分类别").trim()
            val registeredAt = obj.str("创建时间").trim()
            val rawId = listOf("schoolEventId", "eventId", "activityId", "id", "活动编号", "编号")
                .firstNotNullOfOrNull { key -> obj.str(key).trim().takeIf { it.isNotBlank() } }
                .orEmpty()
            val stableEventId = rawId.ifBlank {
                "xg_act_${stableHash("$title|${category.name}|$subCategory|$registeredAt")}"
            }
            val rawActivityTime = obj.str("活动时间").trim()
            val parsedTime = parseXgActivityTimeRange(rawActivityTime)
            if (parsedTime != null) detailMatched++
            val location = obj.str("活动地点").trim()
            val reviewStatus = obj.str("审核状态").trim()
            val (schoolStatus, eligibleForSchedule) = mapCampusActivityStatus(reviewStatus)
            val note = buildList {
                obj.str("主办方").trim().takeIf { it.isNotBlank() }?.let { add("主办：$it") }
                obj.str("所属项目").trim().takeIf { it.isNotBlank() }?.let { add("项目：$it") }
                if (reviewStatus.isNotBlank()) add("审核：$reviewStatus")
                if (rawActivityTime.isNotBlank() && parsedTime == null) add("活动时间：$rawActivityTime")
            }.joinToString(" · ")
            dedup.putIfAbsent(
                stableEventId,
                CampusActivityEntity(
                    id = "xg_$stableEventId",
                    schoolEventId = stableEventId,
                    title = title,
                    category = category,
                    subCategory = subCategory,
                    registeredAt = registeredAt,
                    date = parsedTime?.date,
                    startTime = parsedTime?.startTime,
                    endTime = parsedTime?.endTime,
                    location = location,
                    expectedCreditsScaled = 0,
                    schoolStatus = schoolStatus,
                    showInSchedule = eligibleForSchedule && parsedTime != null,
                    reminderEnabled = false,
                    remindEvaluate = false,
                    source = "xg",
                    note = note
                )
            )
        }
        if (dedup.isEmpty()) {
            if (arr.isNotEmpty()) {
                error("未能识别已报名活动条目，请刷新后重试")
            }
            return@runCatching ParsedAppliedActivities(
                status = if (reportedStatus == SecondClassSyncStatus.PARTIAL) reportedStatus else SecondClassSyncStatus.EMPTY,
                studentId = studentId,
                activities = emptyList(),
                detailMatchedCount = 0
            )
        }
        val finalStatus = if (reportedStatus != SecondClassSyncStatus.COMPLETE || dedup.size != arr.size) {
            SecondClassSyncStatus.PARTIAL
        } else {
            SecondClassSyncStatus.COMPLETE
        }
        ParsedAppliedActivities(
            status = finalStatus,
            studentId = studentId,
            activities = dedup.values.toList(),
            detailMatchedCount = detailMatched
        )
    }

    /** Parses the combined JSON payload from [SitJsScripts.fetchSecondClassAllAsync]. */
    fun parseSecondClassAllJson(
        rawJson: String,
        syncedAt: String = LocalDateTime.now().withNano(0).toString()
    ): Result<ParsedSecondClassAll> = runCatching {
        val root = json.parseToJsonElement(rawJson) as? JsonObject
            ?: error("学工一键同步返回格式异常")
        val studentId = root.str("studentId").trim()

        val summaryOutcome = root["summary"]?.takeIf { it is JsonObject }?.let { el ->
            parseSecondClassSummaryJson(el.toString(), syncedAt).fold(
                onSuccess = { SectionSyncOutcome(SecondClassSyncStatus.COMPLETE, data = it) },
                onFailure = { SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = it.message ?: "学分汇总读取失败") }
            )
        } ?: SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = "未能加载学分汇总")

        val recordsOutcome = root["records"]?.takeIf { it is JsonObject }?.let { el ->
            parseSecondClassRecordsJson(el.toString()).fold(
                onSuccess = { SectionSyncOutcome(it.status, data = it) },
                onFailure = { SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = it.message ?: "认定明细读取失败") }
            )
        } ?: SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = "未能加载认定明细")

        val activitiesOutcome = root["activities"]?.takeIf { it is JsonObject }?.let { el ->
            parseAppliedActivitiesJson(el.toString()).fold(
                onSuccess = { SectionSyncOutcome(it.status, data = it) },
                onFailure = { SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = it.message ?: "报名活动读取失败") }
            )
        } ?: SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = "未能加载报名活动")

        // A failed section loses its parsed data, but its account still constrains the whole reply.
        // The repository also checks all successfully parsed owners before writing.
        if (summaryOutcome.data == null || recordsOutcome.data == null || activitiesOutcome.data == null) {
            val owners = listOfNotNull(
                studentId, summaryOutcome.data?.ownerStudentId,
                (root["summary"] as? JsonObject)?.str("studentId"),
                (root["records"] as? JsonObject)?.str("studentId"),
                (root["activities"] as? JsonObject)?.str("studentId")
            ).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            require(owners.size <= 1) { "本次二课数据包含不同学号，已停止同步，请确认登录账号后重试" }
        }

        require(
            summaryOutcome.status != SecondClassSyncStatus.FAILED ||
                recordsOutcome.status != SecondClassSyncStatus.FAILED ||
                activitiesOutcome.status != SecondClassSyncStatus.FAILED
        ) {
            val errs = listOfNotNull(
                summaryOutcome.errorMessage,
                recordsOutcome.errorMessage,
                activitiesOutcome.errorMessage
            ).distinct()
            if (errs.size == 3 && errs.all { it.contains("超时") }) {
                "学工系统加载超时，请确认校园网或 EasyConnect 后重试"
            } else {
                errs.joinToString("；").ifBlank { "未获取到第二课堂数据，请确认已在学工系统登录后重试" }
            }
        }
        ParsedSecondClassAll(
            studentId = studentId,
            summary = summaryOutcome,
            records = recordsOutcome,
            activities = activitiesOutcome
        )
    }

    private fun <T> readJwxtList(
        source: Result<String>,
        label: String,
        capturePendingExams: Boolean = false,
        parse: (JsonArray, JwxtOmissions) -> List<T>
    ): JwxtRead<T> {
        val raw = source.getOrElse { return JwxtRead(Result.failure(it), JwxtReadStats()) }
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull()
            ?: return JwxtRead(Result.failure(IllegalArgumentException("${label}返回格式异常")), JwxtReadStats())
        val obj = root as? JsonObject
        val items = runCatching { extractItemsArray(root) }.getOrElse { return JwxtRead(Result.failure(it), JwxtReadStats()) }
        val size = items.size
        val received = maxOf(size, obj?.str("kejianReceived")?.toIntOrNull() ?: 0)
        val fromDom = obj?.str("kejianDom") == "true"
        val partial = fromDom || (obj != null && hasMoreZhengfangPages(obj, size))
        val omissions = JwxtOmissions()
        val result = when {
            size == 0 && partial -> Result.failure(IllegalStateException("${label}数据未完整返回（接口存在后续页），请重试"))
            size == 0 && obj != null -> Result.success(emptyList())
            else -> runCatching { parse(items, omissions) }
        }
        val stats = JwxtReadStats(received, result.getOrNull()?.size ?: 0, partial, fromDom,
            pendingExams = omissions.pendingTitles.size, repeatedRows = if (fromDom) 0 else received - size,
            conflictingGrades = omissions.conflictingGrades)
        val pendingSnapshot = if (capturePendingExams && result.isSuccess && !partial && stats.skipped == 0) {
            omissions.pendingTitles.toList()
        } else null
        val unconfirmed = if (capturePendingExams && pendingSnapshot == null && result.isSuccess) {
            omissions.pendingTitles.distinct()
        } else emptyList()
        return JwxtRead(result, stats, omissions.examDiagnostics?.summary().orEmpty(), pendingSnapshot, unconfirmed)
    }

    internal fun readExams(source: Result<String>, courses: List<CourseEntity>, localTimes: LocalExamTimes? = null) =
        readJwxtList(source, "考试", capturePendingExams = true) { rows, omissions ->
            parseExamRows(rows, courses, omissions, localTimes)
        }

    internal fun readGrades(source: Result<String>) =
        readJwxtList(source, "成绩", parse = ::parseGradeRows)

    /** Parses the combined JSON payload from [SitJsScripts.fetchJwxtAllAsync]. */
    fun parseJwxtAllJson(
        rawJson: String,
        settings: SemesterSettings,
        existingCourses: List<CourseEntity>,
        localTimes: LocalExamTimes? = null
    ): Result<ParsedJwxtAll> = runCatching {
        val root = json.parseToJsonElement(rawJson) as? JsonObject
            ?: error("教务一键同步返回格式异常")
        val queriedXnm = root.str("queriedXnm").trim()
        val queriedXqm = root.str("queriedXqm").trim()

        fun unwrapSection(key: String, defaultErr: String): Result<String> = runCatching {
            val obj = root[key] as? JsonObject ?: error(defaultErr)
            val ok = obj["ok"]?.jsonPrimitive?.content?.equals("true", ignoreCase = true) == true
            val raw = obj.str("raw")
            if (ok && raw.isNotBlank()) raw else error(obj.str("error").ifBlank { defaultErr })
        }

        val scheduleResult = unwrapSection("schedule", "未能获取课表数据").fold(
            onSuccess = { parseZhengfangScheduleJson(it, settings) },
            onFailure = { Result.failure(it) }
        )
        val exams = readExams(unwrapSection("exams", "未能获取考试数据"), existingCourses, localTimes)
        val grades = readGrades(unwrapSection("grades", "未能获取成绩数据"))
        val examsResult = exams.result
        val gradesResult = grades.result

        require(scheduleResult.isSuccess || examsResult.isSuccess || gradesResult.isSuccess) {
            val errs = listOfNotNull(
                scheduleResult.exceptionOrNull()?.message?.takeIf { "schedule" in root },
                examsResult.exceptionOrNull()?.message?.takeIf { "exams" in root },
                gradesResult.exceptionOrNull()?.message?.takeIf { "grades" in root }
            ).distinct()
            if (errs.isNotEmpty() && errs.all { it.contains("超时") }) {
                "正方教务加载超时，请确认校园网或 EasyConnect 后重试"
            } else {
                errs.joinToString("；").ifBlank { "未获取到教务数据，请确认已登录正方教务后重试" }
            }
        }
        ParsedJwxtAll(
            queriedXnm = queriedXnm,
            queriedXqm = queriedXqm,
            schedule = scheduleResult,
            exams = examsResult,
            grades = gradesResult,
            examsPartial = exams.stats.incomplete || exams.stats.skipped > 0,
            gradesPartial = grades.stats.incomplete || grades.stats.skipped > 0,
            examStats = exams.stats,
            gradeStats = grades.stats,
            examDiagnostic = exams.examDiagnostic,
            pendingExamSnapshot = exams.pendingExamSnapshot,
            unconfirmedPendingExams = exams.unconfirmedPendingExams
        )
    }

    private fun parseXgActivityTimeRange(raw: String): ParsedActivityTimeRange? {
        val text = raw.trim()
        if (text.isBlank()) return null
        // Matches e.g. "2026-11-30 18:00:00-2026-11-30 19:00:00" or "2026-11-30 18:00 - 2026-11-30 19:00"
        val full = Regex(
            """(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2})(?::\d{2})?\s*[-~至–—]\s*(?:(\d{4}-\d{2}-\d{2})\s+)?(\d{2}:\d{2})(?::\d{2})?"""
        ).find(text) ?: return null
        val startDate = runCatching { LocalDate.parse(full.groupValues[1]) }.getOrNull() ?: return null
        val endDateRaw = full.groupValues[3].trim()
        if (endDateRaw.isNotBlank()) {
            val endDate = runCatching { LocalDate.parse(endDateRaw) }.getOrNull() ?: return null
            // Multi-day activities are not squashed onto the start date; keep in pending list with raw time in note.
            if (endDate != startDate) return null
        }
        val start = runCatching { LocalTime.parse(full.groupValues[2]) }.getOrNull() ?: return null
        val end = runCatching { LocalTime.parse(full.groupValues[4]) }.getOrNull() ?: return null
        if (!end.isAfter(start)) return null
        return ParsedActivityTimeRange(
            date = startDate.toString(),
            startTime = full.groupValues[2],
            endTime = full.groupValues[4]
        )
    }

    private fun mapSecondClassCategory(rawCategory: String, rawSub: String): SecondClassCategory {
        val combined = "$rawCategory $rawSub"
        return when {
            combined.contains("劳育") || combined.contains("三创") || combined.contains("实践") || combined.contains("文明") ->
                SecondClassCategory.LABOR
            combined.contains("美育") || combined.contains("文艺") || combined.contains("艺术") ->
                SecondClassCategory.AESTHETIC
            combined.contains("健康") || combined.contains("体育") || combined.contains("心理") ->
                SecondClassCategory.HEALTH
            else -> SecondClassCategory.MORAL
        }
    }

    /** Returns (schoolStatus, eligibleForSchedule): only explicitly confirmed/approved active registrations enter schedule. */
    private fun mapCampusActivityStatus(reviewStatus: String): Pair<CampusActivityStatus, Boolean> = when {
        reviewStatus.contains("不通过") || reviewStatus.contains("驳回") || reviewStatus.contains("取消") || reviewStatus.contains("退报") ->
            CampusActivityStatus.CANCELLED to false
        reviewStatus.contains("结束") || reviewStatus.contains("完成") ->
            CampusActivityStatus.COMPLETED to false
        SecondClassLogic.isConfirmedRegistration(reviewStatus) ->
            CampusActivityStatus.REGISTERED to true
        // 待审核 / 审核中 / 未识别状态 / 缺失审核状态：保留在活动列表，但不自动加入课表
        else -> CampusActivityStatus.REGISTERED to false
    }

    private fun stableHash(input: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    internal fun hasMoreZhengfangPages(raw: String, fallbackCount: Int = 0): Boolean {
        val el = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return false
        val obj = el as? JsonObject ?: return false
        return hasMoreZhengfangPages(obj, fallbackCount)
    }

    private fun hasMoreZhengfangPages(obj: JsonObject, fallbackCount: Int): Boolean {
        if ((obj["kejianPartial"] as? JsonPrimitive)?.booleanOrNull == true) return true
        val rawItemCount = (obj["items"] as? JsonArray)?.size
            ?: (obj["data"] as? JsonArray)?.size
            ?: fallbackCount
        fun positive(key: String) = obj.str(key).trim().toIntOrNull()?.takeIf { it > 0 }
        val totalPage = positive("totalPage")
        val currentPage = positive("currentPage") ?: 1
        // Mirror fetchPagedJwxt. The jqGrid alias total may describe pages instead of rows.
        val result = positive("totalResult")
        val count = positive("totalCount")
        if (result != null && count != null && count > result && count != totalPage) return true
        val expected = result ?: count ?: positive("total")?.takeUnless { it == totalPage }
        if (expected != null && expected != rawItemCount) return true
        return totalPage != null && totalPage > currentPage
    }

    internal fun isRawItemArrayEmpty(raw: String): Boolean {
        val el = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return false
        val obj = el as? JsonObject ?: return false
        val items = (obj["items"] as? JsonArray) ?: (obj["data"] as? JsonArray) ?: return false
        return items.isEmpty()
    }

    internal fun isExplicitEmptyItems(raw: String): Boolean {
        if (!isRawItemArrayEmpty(raw)) return false
        return !hasMoreZhengfangPages(raw)
    }

    private fun extractItemsArray(root: JsonElement): JsonArray = when {
        root is JsonObject && root["items"] is JsonArray -> root["items"]!!.jsonArray
        root is JsonObject && root["data"] is JsonArray -> root["data"]!!.jsonArray
        root is JsonArray -> root
        else -> error("返回数据不是有效的列表格式")
    }

    private fun JsonObject.str(key: String): String {
        val primitive = this[key] as? JsonPrimitive ?: return ""
        return primitive.contentOrNull.orEmpty()
    }
}
