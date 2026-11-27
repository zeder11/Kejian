package com.zeder11.kejian.data

import com.zeder11.kejian.logic.ScheduleLogic
import java.util.UUID

data class CsvPreviewRow(
    val rowKey: String = UUID.randomUUID().toString(),
    val lineNumber: Int,
    val courseName: String,
    val weekday: Int?,
    val startPeriod: Int?,
    val endPeriod: Int?,
    val weekType: WeekType,
    val weeks: List<Int>,
    val weekText: String,
    val location: String,
    val teacher: String,
    val note: String,
    val parseError: String? = null,
    val conflictError: String? = null
) {
    val error: String? get() = parseError ?: conflictError
    val isValid: Boolean get() = error == null
}

data class CsvImportPreview(
    val rows: List<CsvPreviewRow>,
    val replaceAll: Boolean,
    val allowConflict: Boolean = false
) {
    val validCount: Int get() = rows.count { it.isValid }
    val errorCount: Int get() = rows.count { !it.isValid }
}

object CsvScheduleCodec {
    private const val UTF8_BOM = "\uFEFF"

    fun generateTemplateCsv(): String = buildString {
        append(UTF8_BOM)
        append("课程名,星期,开始节,结束节,周次,单双周,教室,教师,备注\r\n")
        append("高等数学,1,1,2,1-16,全部,A201,张老师,示例行可替换\r\n")
        append("大学物理,3,3,4,\"1-4,7-16\",单周,B105,李老师,实验课提前5分钟\r\n")
    }

    fun parseCsv(
        rawText: String,
        existingCourses: List<CourseEntity>,
        existingSessions: List<SessionEntity>,
        settings: SemesterSettings,
        replaceAll: Boolean,
        allowConflict: Boolean = false
    ): CsvImportPreview {
        val cleaned = rawText.removePrefix(UTF8_BOM)
        val table = parseCsvTable(cleaned)
        if (table.isEmpty()) {
            return CsvImportPreview(emptyList(), replaceAll, allowConflict)
        }
        val firstRow = table.first()
        val hasHeader = isHeaderRow(firstRow)
        val columnMap = if (hasHeader) mapHeaderColumns(firstRow) else defaultColumnMap()
        val startIdx = if (hasHeader) 1 else 0

        val parsed = mutableListOf<CsvPreviewRow>()
        for (i in startIdx until table.size) {
            val cols = table[i]
            if (cols.all { it.isBlank() }) continue
            parsed += parseRow(lineNumber = i + 1, cols = cols, columns = columnMap, settings = settings)
        }
        return revalidate(parsed, existingCourses, existingSessions, replaceAll, allowConflict)
    }

    fun revalidate(
        rows: List<CsvPreviewRow>,
        existingCourses: List<CourseEntity>,
        existingSessions: List<SessionEntity>,
        replaceAll: Boolean,
        allowConflict: Boolean = false
    ): CsvImportPreview {
        val existingCourseNames = existingCourses.associate { it.id to it.name }
        val accepted = mutableListOf<Pair<CsvPreviewRow, SessionEntity>>()
        val updated = rows.map { row ->
            if (row.parseError != null) return@map row.copy(conflictError = null)
            val candidate = SessionEntity(
                id = row.rowKey,
                courseId = row.courseName,
                weekday = row.weekday ?: 1,
                startPeriod = row.startPeriod ?: 1,
                endPeriod = row.endPeriod ?: 1,
                weekType = row.weekType,
                weeks = row.weeks
            )
            var conflict: String? = null
            if (!allowConflict) {
                if (!replaceAll) {
                    val hitExisting = existingSessions.firstOrNull { ScheduleLogic.hasConflict(candidate, it) }
                    if (hitExisting != null) {
                        val otherName = existingCourseNames[hitExisting.courseId] ?: "已有课程"
                        conflict = "与现有课程“$otherName”时间冲突"
                    }
                }
                if (conflict == null) {
                    val hitCsv = accepted.firstOrNull { (_, s) -> ScheduleLogic.hasConflict(candidate, s) }
                    if (hitCsv != null) {
                        conflict = "与第 ${hitCsv.first.lineNumber} 行“${hitCsv.first.courseName}”冲突"
                    }
                }
            }
            if (conflict == null) {
                accepted += row to candidate
            }
            row.copy(conflictError = conflict)
        }
        return CsvImportPreview(updated, replaceAll, allowConflict)
    }

    fun buildImportData(
        preview: CsvImportPreview,
        existingCourses: List<CourseEntity>,
        existingSessions: List<SessionEntity>
    ): Pair<List<CourseEntity>, List<SessionEntity>> {
        val validRows = preview.rows.filter { it.isValid }
        require(validRows.isNotEmpty()) { "没有可导入的有效课程" }
        require(preview.errorCount == 0) { "请先移除或修正问题行" }

        val courseList = if (preview.replaceAll) mutableListOf() else existingCourses.toMutableList()
        val sessionList = if (preview.replaceAll) mutableListOf() else existingSessions.toMutableList()
        val courseByName = courseList.associateBy { it.name.trim() }.toMutableMap()
        var nextColor = courseList.size

        for (row in validRows) {
            val trimmedName = row.courseName.trim()
            val existing = courseByName[trimmedName]
            val course = if (existing != null) {
                val merged = existing.copy(
                    teacher = existing.teacher.ifBlank { row.teacher },
                    location = existing.location.ifBlank { row.location },
                    note = existing.note.ifBlank { row.note }
                )
                if (merged != existing) {
                    val idx = courseList.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) courseList[idx] = merged
                    courseByName[trimmedName] = merged
                }
                merged
            } else {
                CourseEntity(
                    name = trimmedName,
                    teacher = row.teacher,
                    location = row.location,
                    colorIndex = nextColor++ % 6,
                    note = row.note
                ).also {
                    courseList += it
                    courseByName[trimmedName] = it
                }
            }
            sessionList += SessionEntity(
                courseId = course.id,
                weekday = row.weekday!!,
                startPeriod = row.startPeriod!!,
                endPeriod = row.endPeriod!!,
                weekType = row.weekType,
                weeks = row.weeks
            )
        }
        return courseList to sessionList
    }

    private fun parseRow(
        lineNumber: Int,
        cols: List<String>,
        columns: Map<String, Int>,
        settings: SemesterSettings
    ): CsvPreviewRow {
        fun cell(key: String, fallbackIdx: Int): String =
            cols.getOrNull(columns[key] ?: fallbackIdx)?.trim().orEmpty()

        val name = cell("name", 0)
        val rawWeekday = cell("weekday", 1)
        val rawStart = cell("start", 2)
        val rawEnd = cell("end", 3)
        val rawWeeks = cell("weeks", 4)
        val rawWeekType = cell("weekType", 5)
        val location = cell("location", 6)
        val teacher = cell("teacher", 7)
        val note = cell("note", 8)

        val weekday = parseWeekday(rawWeekday)
        val startPeriod = rawStart.toIntOrNull()
        val endPeriod = rawEnd.toIntOrNull()
        val weekType = parseWeekType(rawWeekType)
        val parsedWeeks = ScheduleLogic.parseWeeks(rawWeeks, settings.totalWeeks)

        val error = when {
            name.isBlank() -> "课程名为空"
            weekday == null -> "星期“$rawWeekday”无效（请填 1-7 或 周一至周日）"
            startPeriod == null || startPeriod !in 1..settings.periods.size ->
                "开始节次“$rawStart”不在 1-${settings.periods.size} 之间"
            endPeriod == null || endPeriod !in 1..settings.periods.size ->
                "结束节次“$rawEnd”不在 1-${settings.periods.size} 之间"
            endPeriod < startPeriod -> "结束节次不能小于开始节次"
            weekType == null -> "单双周“$rawWeekType”无效（请填 全部/单周/双周）"
            parsedWeeks.isFailure -> parsedWeeks.exceptionOrNull()?.message ?: "周次格式不正确"
            ScheduleLogic.effectiveWeeks(
                SessionEntity("", "", weekday, startPeriod, endPeriod, weekType, parsedWeeks.getOrThrow())
            ).isEmpty() -> "单双周过滤后没有有效上课周"
            else -> null
        }

        return CsvPreviewRow(
            lineNumber = lineNumber,
            courseName = name,
            weekday = weekday,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            weekType = weekType ?: WeekType.ALL,
            weeks = parsedWeeks.getOrDefault(emptyList()),
            weekText = rawWeeks,
            location = location,
            teacher = teacher,
            note = note,
            parseError = error
        )
    }

    private fun parseWeekday(raw: String): Int? {
        val text = raw.trim()
        text.toIntOrNull()?.let { return if (it in 1..7) it else null }
        val normalized = text.removePrefix("星期").removePrefix("周")
        return when (normalized) {
            "一", "1" -> 1
            "二", "2" -> 2
            "三", "3" -> 3
            "四", "4" -> 4
            "五", "5" -> 5
            "六", "6" -> 6
            "日", "天", "7" -> 7
            else -> null
        }
    }

    private fun parseWeekType(raw: String): WeekType? = when (raw.trim().lowercase()) {
        "", "全部", "每周", "全周", "all" -> WeekType.ALL
        "单", "单周", "odd" -> WeekType.ODD
        "双", "双周", "even" -> WeekType.EVEN
        else -> null
    }

    private fun isHeaderRow(firstRow: List<String>): Boolean {
        val tokens = firstRow.map { it.trim() }
        val hasHeaderToken = tokens.any {
            it in setOf("课程", "课程名", "课程名称", "星期", "周几", "开始节", "开始节次", "结束节", "结束节次", "周次", "单双周")
        }
        val thirdCellLooksNumeric = tokens.getOrNull(2)?.toIntOrNull() != null
        return hasHeaderToken && !thirdCellLooksNumeric
    }

    private fun defaultColumnMap(): Map<String, Int> = mapOf(
        "name" to 0, "weekday" to 1, "start" to 2, "end" to 3,
        "weeks" to 4, "weekType" to 5, "location" to 6, "teacher" to 7, "note" to 8
    )

    private fun mapHeaderColumns(header: List<String>): Map<String, Int> {
        val map = defaultColumnMap().toMutableMap()
        header.forEachIndexed { idx, raw ->
            val col = raw.trim()
            when {
                col.contains("课程") -> map["name"] = idx
                col.contains("星期") || col == "周几" -> map["weekday"] = idx
                col.contains("开始") -> map["start"] = idx
                col.contains("结束") -> map["end"] = idx
                col.contains("单双") -> map["weekType"] = idx
                col.contains("周次") || col == "周数" -> map["weeks"] = idx
                col.contains("教室") || col.contains("地点") -> map["location"] = idx
                col.contains("教师") || col.contains("老师") -> map["teacher"] = idx
                col.contains("备注") -> map["note"] = idx
            }
        }
        return map
    }

    internal fun parseCsvTable(input: String): List<List<String>> {
        if (input.isBlank()) return emptyList()
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                    }
                    '\r' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                        rows += currentRow
                        currentRow = mutableListOf()
                        if (i + 1 < input.length && input[i + 1] == '\n') i++
                    }
                    '\n' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                        rows += currentRow
                        currentRow = mutableListOf()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow += field.toString()
            rows += currentRow
        }
        return rows
    }
}
