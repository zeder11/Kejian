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
    val conflictError: String? = null,
    val courseCode: String = "",
    val teachingClass: String = ""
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

    internal fun prepareNewSemesterImport(
        preview: CsvImportPreview,
        settings: SemesterSettings
    ): CsvImportPreview {
        val filtered = revalidate(
            preview.rows.filter { it.isValid },
            emptyList(),
            emptyList(),
            replaceAll = true,
            allowConflict = preview.allowConflict
        )
        require(filtered.rows.isNotEmpty()) { "该 CSV 中没有可导入的有效课程行，请检查后重新选择" }
        val invalidRow = filtered.rows.firstOrNull { !it.isValid }
        if (invalidRow != null) {
            throw IllegalArgumentException("第 ${invalidRow.lineNumber} 行${invalidRow.error}，请修改 CSV 后重新选择")
        }
        require(filtered.rows.none { (it.endPeriod ?: 0) > settings.periods.size }) {
            "所选作息节数少于 CSV 课表最大节次，请重新选择 CSV"
        }
        require(filtered.rows.none { row -> row.weeks.any { it !in 1..settings.totalWeeks } }) {
            "CSV 课表有课程超出新学期的总周数，请重新选择 CSV"
        }
        return filtered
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
        val courseByName = courseList.filter { it.kind == CourseKind.SCHEDULED }
            .associateBy { it.name.trim() }.toMutableMap()
        var nextColor = courseList.size

        for (row in validRows) {
            val trimmedName = row.courseName.trim()
            val existing = courseByName[trimmedName]
            val course = if (existing != null) {
                val merged = existing.copy(
                    teacher = existing.teacher.ifBlank { row.teacher },
                    location = existing.location.ifBlank { row.location },
                    note = existing.note.ifBlank { row.note },
                    courseCode = row.courseCode.ifBlank { existing.courseCode },
                    teachingClass = row.teachingClass.ifBlank { existing.teachingClass }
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
                    note = row.note,
                    courseCode = row.courseCode,
                    teachingClass = row.teachingClass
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
        fun cell(key: String): String = columns[key]?.let { cols.getOrNull(it) }?.trim().orEmpty()

        val name = cell("name")
        val rawWeekday = cell("weekday")
        val rawStart = cell("start")
        val rawEnd = cell("end")
        val rawWeeks = cell("weeks")
        val rawWeekType = cell("weekType")
        val location = cell("location")
        val teacher = cell("teacher")
        val note = cell("note")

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
            parseError = error,
            courseCode = cell("courseCode"),
            teachingClass = cell("teachingClass")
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
        val map = mutableMapOf<String, Int>()
        val bestPriority = mutableMapOf<String, Int>()
        fun assign(key: String, idx: Int, priority: Int) {
            if (priority > (bestPriority[key] ?: 0)) {
                map[key] = idx
                bestPriority[key] = priority
            }
        }
        header.forEachIndexed { idx, raw ->
            val col = raw.trim()
            when {
                col in setOf("星期", "星期几", "周几") -> assign("weekday", idx, 2)
                col.contains("星期") || col.contains("周几") -> assign("weekday", idx, 1)
                col in setOf("开始节", "开始节次", "起始节", "起始节次") || (col.contains("开始") && col.contains("节")) ->
                    assign("start", idx, 2)
                col.contains("开始") && !col.contains("时间") && !col.contains("日期") && !col.contains("周") ->
                    assign("start", idx, 1)
                col in setOf("结束节", "结束节次", "终止节", "终止节次") || (col.contains("结束") && col.contains("节")) ->
                    assign("end", idx, 2)
                col.contains("结束") && !col.contains("时间") && !col.contains("日期") && !col.contains("周") ->
                    assign("end", idx, 1)
                col in setOf("单双周", "单双") -> assign("weekType", idx, 2)
                col.contains("单双") -> assign("weekType", idx, 1)
                col in setOf("周次", "周数", "上课周次") -> assign("weeks", idx, 2)
                col.contains("周次") || col == "周数" -> assign("weeks", idx, 1)
                col in setOf("教室", "地点", "上课地点", "上课教室") -> assign("location", idx, 2)
                col.contains("教室") || col.contains("地点") -> assign("location", idx, 1)
                col in setOf("教师", "老师", "任课教师", "授课教师") -> assign("teacher", idx, 2)
                col.contains("教师") || col.contains("老师") -> assign("teacher", idx, 1)
                col in setOf("备注", "说明") -> assign("note", idx, 2)
                col.contains("备注") -> assign("note", idx, 1)
                col == "课程代码" -> assign("courseCode", idx, 2)
                col == "课程编号" -> assign("courseCode", idx, 1)
                col == "教学班" -> assign("teachingClass", idx, 2)
                col == "教学班名称" -> assign("teachingClass", idx, 1)
                col in setOf("课程", "课程名", "课程名称") || col.contains("课程名") -> assign("name", idx, 2)
                col.contains("课程") && !col.contains("代码") && !col.contains("编号") && !col.contains("号") &&
                    !col.contains("类型") && !col.contains("性质") && !col.contains("学分") ->
                    assign("name", idx, 1)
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
        var justClosedQuote = false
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
                        justClosedQuote = true
                    }
                } else {
                    field.append(c)
                }
            } else if (justClosedQuote) {
                when (c) {
                    ' ', '\t' -> Unit
                    ',' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                        justClosedQuote = false
                    }
                    '\r' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                        rows += currentRow
                        currentRow = mutableListOf()
                        justClosedQuote = false
                        if (i + 1 < input.length && input[i + 1] == '\n') i++
                    }
                    '\n' -> {
                        currentRow += field.toString()
                        field.setLength(0)
                        rows += currentRow
                        currentRow = mutableListOf()
                        justClosedQuote = false
                    }
                    else -> throw IllegalArgumentException("CSV 第 ${rows.size + 1} 条记录的引号格式不正确，请检查后重新导入")
                }
            } else {
                when (c) {
                    '"' -> {
                        if (field.isEmpty() || field.all { it == ' ' || it == '\t' }) {
                            field.setLength(0)
                            inQuotes = true
                        } else {
                            field.append('"')
                        }
                    }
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
        require(!inQuotes) { "CSV 第 ${rows.size + 1} 条记录的双引号未闭合，请检查后重新导入" }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow += field.toString()
            rows += currentRow
        }
        return rows
    }
}
