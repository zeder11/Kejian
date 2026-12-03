package com.zeder11.kejian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvScheduleCodecTest {
    @Test
    fun appendCreatesAScheduledCourseInsteadOfAttachingSessionsToTheOnlineCourse() {
        val online = CourseEntity("online", "测试课程", kind = CourseKind.ONLINE, courseCode = "ONLINE-CODE")
        val existing = listOf(online)
        val preview = CsvScheduleCodec.parseCsv(
            "测试课程,星期四,3,4,1-16,全部,B202,,",
            existing,
            emptyList(),
            SemesterSettings("2026-09-07", totalWeeks = 20),
            replaceAll = false
        )

        val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, existing, emptyList())
        assertEquals(2, courses.size)
        assertEquals(online, courses.single { it.kind == CourseKind.ONLINE })
        assertEquals(courses.single { it.kind == CourseKind.SCHEDULED }.id, sessions.single().courseId)
    }

    @Test
    fun courseMetadataHeadersAreOptionalAndDoNotReplaceTheCourseName() {
        val settings = SemesterSettings("2026-09-07")
        val headerAliases = listOf("课程代码" to "教学班", "课程编号" to "教学班名称")
        for ((codeHeader, classHeader) in headerAliases) {
            val csv = "$codeHeader,课程名,星期,$classHeader,开始节,结束节,周次\n" +
                " 00123 ,专业课,周一, 教学班 A（跨专业） ,1,2,1-16"
            val preview = CsvScheduleCodec.parseCsv(csv, emptyList(), emptyList(), settings, replaceAll = true)
            val row = preview.rows.single()
            assertTrue(row.error, row.isValid)
            assertEquals("专业课", row.courseName)
            assertEquals("00123", row.courseCode)
            assertEquals("教学班 A（跨专业）", row.teachingClass)
            val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, emptyList(), emptyList())
            val course = courses.single()
            assertEquals(row.courseName, course.name)
            assertEquals(row.courseCode, course.courseCode)
            assertEquals(row.teachingClass, course.teachingClass)
            assertNull(course.portalSectionId)
            assertEquals(course.id, sessions.single().courseId)
        }
    }

    @Test
    fun csvAppendUpdatesExplicitMetadataAndPreservesMissingValuesAndLocalIdentity() {
        val settings = SemesterSettings("2026-09-07")
        val existing = CourseEntity(
            id = "local", name = "专业课", teacher = "本地教师", note = "本地备注",
            portalSectionId = "sec-id", courseCode = "OLD", teachingClass = "本地班"
        )
        val csv = "课程名,星期,开始节,结束节,周次,课程代码,教学班\n" +
            "专业课,周一,1,2,1-16,00123,\n" +
            "专业课,周三,3,4,1-16,,"
        val preview = CsvScheduleCodec.parseCsv(csv, listOf(existing), emptyList(), settings, replaceAll = false)
        val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, listOf(existing), emptyList())
        assertEquals(listOf(existing.copy(courseCode = "00123")), courses)
        assertEquals(listOf(existing.id, existing.id), sessions.map { it.courseId })
    }

    @Test
    fun templateAndHeaderlessCsvKeepTheOriginalNineColumnContract() {
        val settings = SemesterSettings("2026-09-07")
        val table = CsvScheduleCodec.parseCsvTable(CsvScheduleCodec.generateTemplateCsv().removePrefix("\uFEFF"))
        assertEquals(listOf("课程名", "星期", "开始节", "结束节", "周次", "单双周", "教室", "教师", "备注"), table.first())
        assertTrue(table.all { it.size == 9 })

        val csv = "专业课,周一,1,2,1-16,全部,A201,任课教师,备注,额外内容,额外班级"
        val preview = CsvScheduleCodec.parseCsv(csv, emptyList(), emptyList(), settings, replaceAll = true)
        val (courses, _) = CsvScheduleCodec.buildImportData(preview, emptyList(), emptyList())
        val course = courses.single()
        assertEquals("A201", course.location)
        assertEquals("任课教师", course.teacher)
        assertEquals("备注", course.note)
        assertEquals("", course.courseCode)
        assertEquals("", course.teachingClass)
    }

    @Test
    fun newSemesterImportSkipsInvalidRowsAndBuildsTheRemainingSchedule() {
        val settings = SemesterSettings("2027-02-22")
        val csv = """
            物理,周一,1,2,1-16
            不重叠周次的化学,周一,1,2,17
            冲突行,周一,1,2,1-16
            星期无效,8,3,4,1-16
        """.trimIndent()
        val preview = CsvScheduleCodec.parseCsv(csv, emptyList(), emptyList(), settings, replaceAll = true)
        assertEquals(2, preview.errorCount)

        val filtered = CsvScheduleCodec.prepareNewSemesterImport(preview, settings)
        assertEquals(listOf(1, 2), filtered.rows.map { it.lineNumber })
        val (courses, sessions) = CsvScheduleCodec.buildImportData(filtered, emptyList(), emptyList())
        assertEquals(listOf("物理", "不重叠周次的化学"), courses.map { it.name })
        assertEquals(listOf((1..16).toList(), listOf(17)), sessions.map { it.weeks })
    }

    @Test
    fun newSemesterImportReportsEmptyRowsAndRespectsConflictPolicyWhenRechecking() {
        val settings = SemesterSettings("2027-02-22")
        val invalid = CsvScheduleCodec.parseCsv(
            "星期无效,8,1,2,1-16", emptyList(), emptyList(), settings, replaceAll = true
        )
        val emptyError = assertThrows(IllegalArgumentException::class.java) {
            CsvScheduleCodec.prepareNewSemesterImport(invalid, settings)
        }
        assertTrue(emptyError.message.orEmpty().contains("没有可导入的有效课程行"))

        val overlaps = CsvScheduleCodec.parseCsv(
            "物理,周一,1,2,1-16\n化学,周一,1,2,1-16",
            emptyList(), emptyList(), settings, replaceAll = true, allowConflict = true
        )
        val allowed = CsvScheduleCodec.prepareNewSemesterImport(overlaps, settings)
        assertEquals(2, allowed.validCount)
        val conflictError = assertThrows(IllegalArgumentException::class.java) {
            CsvScheduleCodec.prepareNewSemesterImport(overlaps.copy(allowConflict = false), settings)
        }
        assertTrue(conflictError.message.orEmpty().contains("第 2 行"))
        assertTrue(conflictError.message.orEmpty().contains("冲突"))
    }

    @Test
    fun parseCsv_keepsValidRowsWhenAnotherRowHasAnOverflowingWeek() {
        val csv = "物理,周一,1,2,1-2147483648\n化学,周二,3,4,1-2"
        val preview = CsvScheduleCodec.parseCsv(
            csv, emptyList(), emptyList(), SemesterSettings("2026-09-07"), replaceAll = true
        )

        assertEquals(1, preview.errorCount)
        assertTrue(preview.rows.first().parseError.orEmpty().contains("周次"))
        assertTrue(preview.rows.last().isValid)
        assertEquals(listOf(1, 2), preview.rows.last().weeks)
    }

    @Test
    fun parseCsv_readsOnlyNamedColumnsWhenOptionalHeadersAreOmitted() {
        val csv = "教师,课程名,星期,开始节,结束节,周次,备注\n王老师,物理,周二,1,2,1-16,带书"
        val preview = CsvScheduleCodec.parseCsv(
            csv, emptyList(), emptyList(), SemesterSettings("2026-09-07"), replaceAll = true
        )

        val row = preview.rows.single()
        assertTrue(row.parseError, row.isValid)
        assertEquals(WeekType.ALL, row.weekType)
        assertEquals("王老师", row.teacher)
        assertEquals("", row.location)
        assertEquals("带书", row.note)
    }

    @Test
    fun parseCsv_keepsCommasQuotesAndLineBreaksInsideQuotedFields() {
        val csv = "\uFEFF课程名,星期,开始节,结束节,周次,单双周,教室,教师,备注\r\n" +
            "\"实验,专题\",周日,1,2,\"1,16\",全部,A201,示例教师,\"带\"\"记录本\"\"\r\n第二行\"\r\n" +
            "下一门课,周一,3,4,16,全部,B202,,"
        val preview = CsvScheduleCodec.parseCsv(
            csv, emptyList(), emptyList(), SemesterSettings("2026-09-07", totalWeeks = 16), replaceAll = true
        )

        assertEquals(2, preview.validCount)
        assertEquals(0, preview.errorCount)
        val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, emptyList(), emptyList())
        assertEquals(listOf("实验,专题", "下一门课"), courses.map { it.name })
        assertEquals("带\"记录本\"\r\n第二行", courses.first().note)
        assertEquals(7, sessions.first().weekday)
        assertEquals(listOf(1, 16), sessions.first().weeks)
    }

    @Test
    fun parseCsv_reportsUnterminatedQuotedFieldInsteadOfSwallowingTheNextCourse() {
        val csv = "物理,1,1,2,1-16,全部,A201,,\"未闭合\n化学,2,3,4,1-16,全部,B202,,"
        val error = assertThrows(IllegalArgumentException::class.java) {
            CsvScheduleCodec.parseCsv(
                csv, emptyList(), emptyList(), SemesterSettings("2026-09-07"), replaceAll = true
            )
        }
        assertTrue(error.message.orEmpty().contains("引号"))
    }

    @Test
    fun parseCsv_rejectsRowWhenParityEliminatesEveryWeek() {
        val csv = "实验,周一,1,2,\"2,4\",单周,A201,,\n" +
            "实验,周一,1,2,\"2,4\",双周,A201,,"
        val preview = CsvScheduleCodec.parseCsv(
            csv, emptyList(), emptyList(), SemesterSettings("2026-09-07"), replaceAll = true
        )

        assertEquals(1, preview.validCount)
        assertEquals(1, preview.errorCount)
        assertEquals("单双周过滤后没有有效上课周", preview.rows.first().parseError)
        assertThrows(IllegalArgumentException::class.java) {
            CsvScheduleCodec.buildImportData(preview, emptyList(), emptyList())
        }
        val corrected = CsvScheduleCodec.revalidate(
            preview.rows.filter { it.isValid }, emptyList(), emptyList(), replaceAll = true
        )
        val (_, sessions) = CsvScheduleCodec.buildImportData(corrected, emptyList(), emptyList())
        assertEquals(WeekType.EVEN, sessions.single().weekType)
    }

    @Test
    fun templateCsv_parsesAndBuildsValidSchedule() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)
        val template = CsvScheduleCodec.generateTemplateCsv()
        val preview = CsvScheduleCodec.parseCsv(
            rawText = template,
            existingCourses = emptyList(),
            existingSessions = emptyList(),
            settings = settings,
            replaceAll = true
        )
        assertEquals(2, preview.rows.size)
        assertEquals(2, preview.validCount)
        assertEquals(0, preview.errorCount)

        val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, emptyList(), emptyList())
        assertEquals(2, courses.size)
        assertEquals(2, sessions.size)
        assertEquals("高等数学", courses[0].name)
        assertEquals(WeekType.ODD, sessions[1].weekType)
    }

    @Test
    fun parseCsv_detectsInvalidRowsAndConflictsAndRevalidatesOnDelete() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)
        val existingCourse = CourseEntity("c0", "已有物理")
        val existingSession = SessionEntity("s0", "c0", weekday = 2, startPeriod = 1, endPeriod = 2, weeks = (1..16).toList())
        val csv = """
            课程名,星期,开始节,结束节,周次,单双周,教室,教师,备注
            线代,周二,1,2,1-16,全部,A101,,
            线代,周三,3,4,"1-4,7-10",双周,A102,王老师,
            空名课程,8,1,2,1-16,全部,,,
            ,周四,1,2,1-16,全部,,,
        """.trimIndent()

        val previewAppend = CsvScheduleCodec.parseCsv(csv, listOf(existingCourse), listOf(existingSession), settings, replaceAll = false)
        assertEquals(4, previewAppend.rows.size)
        assertEquals(1, previewAppend.validCount)
        assertEquals(3, previewAppend.errorCount)
        assertTrue(previewAppend.rows[0].conflictError?.contains("已有物理") == true)

        // Switching to replaceAll resolves the conflict with existingCourse, leaving only the 2 parse errors
        val previewReplace = CsvScheduleCodec.revalidate(previewAppend.rows, listOf(existingCourse), listOf(existingSession), replaceAll = true)
        assertEquals(2, previewReplace.validCount)
        assertEquals(2, previewReplace.errorCount)

        // Removing error rows leaves clean importable preview
        val cleaned = CsvScheduleCodec.revalidate(previewReplace.rows.filter { it.isValid }, listOf(existingCourse), listOf(existingSession), replaceAll = true)
        assertEquals(2, cleaned.validCount)
        assertEquals(0, cleaned.errorCount)
        val (courses, sessions) = CsvScheduleCodec.buildImportData(cleaned, listOf(existingCourse), listOf(existingSession))
        assertEquals(1, courses.size)
        assertEquals(2, sessions.size)
    }

    @Test
    fun appendMode_mergesSessionsIntoSameNamedExistingCourse() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)
        val existingCourse = CourseEntity("c1", "大学物理", teacher = "张老师")
        val existingSession = SessionEntity("s1", "c1", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = (1..16).toList())
        val csv = "大学物理,星期四,3,4,1-16,全部,B202,,"

        val preview = CsvScheduleCodec.parseCsv(csv, listOf(existingCourse), listOf(existingSession), settings, replaceAll = false)
        assertEquals(0, preview.errorCount)
        val (courses, sessions) = CsvScheduleCodec.buildImportData(preview, listOf(existingCourse), listOf(existingSession))
        assertEquals(1, courses.size)
        assertEquals("c1", courses.first().id)
        assertEquals(2, sessions.size)
    }

    @Test
    fun allowConflict_permitsOverlappingExistingAndIntraCsvCourses() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)
        val existingCourse = CourseEntity("c1", "大学物理")
        val existingSession = SessionEntity("s1", "c1", weekday = 2, startPeriod = 3, endPeriod = 4, weeks = (1..16).toList())
        val csv = """
            课程名,星期,开始节,结束节,周次,单双周,教室,教师,备注
            大学物理实验,周二,3,4,2-16,双周,实验楼301,陈老师,双周实验
            数值计算,周二,3,4,1-16,全部,A105,周老师,重修并行
        """.trimIndent()

        val blocked = CsvScheduleCodec.parseCsv(
            rawText = csv,
            existingCourses = listOf(existingCourse),
            existingSessions = listOf(existingSession),
            settings = settings,
            replaceAll = false,
            allowConflict = false
        )
        assertEquals(2, blocked.errorCount)
        assertEquals(0, blocked.validCount)

        val allowed = CsvScheduleCodec.revalidate(
            rows = blocked.rows,
            existingCourses = listOf(existingCourse),
            existingSessions = listOf(existingSession),
            replaceAll = false,
            allowConflict = true
        )
        assertEquals(0, allowed.errorCount)
        assertEquals(2, allowed.validCount)

        val (courses, sessions) = CsvScheduleCodec.buildImportData(allowed, listOf(existingCourse), listOf(existingSession))
        assertEquals(3, courses.size)
        assertEquals(3, sessions.size)
    }

    @Test
    fun parseCsv_reportsMissingRequiredColumnWhenHeaderOmitsIt() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)

        val missingWeeks = CsvScheduleCodec.parseCsv(
            "课程名,星期,开始节,结束节\n物理,周一,1,2",
            emptyList(), emptyList(), settings, replaceAll = true
        )
        assertEquals(1, missingWeeks.errorCount)
        assertEquals(0, missingWeeks.validCount)
        assertTrue(missingWeeks.rows.single().parseError.orEmpty().contains("周次"))

        val missingWeekday = CsvScheduleCodec.parseCsv(
            "课程名,周次,开始节,结束节\n物理,1-16,1,2",
            emptyList(), emptyList(), settings, replaceAll = true
        )
        assertEquals(1, missingWeekday.errorCount)
        assertEquals(0, missingWeekday.validCount)
        assertTrue(missingWeekday.rows.single().parseError.orEmpty().contains("星期"))
    }

    @Test
    fun parseCsv_rejectsUnterminatedQuoteEvenAfterEscapedQuoteAndHeader() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)

        val afterHeader = assertThrows(IllegalArgumentException::class.java) {
            CsvScheduleCodec.parseCsv(
                "课程名,星期,开始节,结束节,周次\n物理,1,1,2,\"1-16",
                emptyList(), emptyList(), settings, replaceAll = true
            )
        }
        assertTrue(afterHeader.message.orEmpty().contains("第 2 条记录"))
        assertTrue(afterHeader.message.orEmpty().contains("引号"))

        val trailingEscaped = assertThrows(IllegalArgumentException::class.java) {
            CsvScheduleCodec.parseCsv(
                "物理,1,1,2,1-16,全部,A201,,\"带\"\"",
                emptyList(), emptyList(), settings, replaceAll = true
            )
        }
        assertTrue(trailingEscaped.message.orEmpty().contains("引号"))
    }

    @Test
    fun parseCsv_handlesBomOnlyBlankInputAndTrailingEmptyColumns() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)

        val bomOnly = CsvScheduleCodec.parseCsv(
            "\uFEFF   \r\n",
            emptyList(), emptyList(), settings, replaceAll = true
        )
        assertTrue(bomOnly.rows.isEmpty())
        assertEquals(0, bomOnly.validCount)
        assertEquals(0, bomOnly.errorCount)

        val trailingEmpty = CsvScheduleCodec.parseCsv(
            "课程名,星期,开始节,结束节,周次,单双周,教室,教师,备注\r\n\r\n物理,1,1,2,1-16,全部,A201,\"\",",
            emptyList(), emptyList(), settings, replaceAll = true
        )
        assertEquals(1, trailingEmpty.validCount)
        assertEquals(0, trailingEmpty.errorCount)
        val row = trailingEmpty.rows.single()
        assertEquals("A201", row.location)
        assertEquals("", row.teacher)
        assertEquals("", row.note)
    }

    @Test
    fun parseCsv_prioritizesExactHeadersOverBroadSubstringColumns() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)

        val extraAfter = CsvScheduleCodec.parseCsv(
            "课程名,课程代码,星期,开始节,开始时间,结束节,结束时间,周次\n高等数学,MATH101,周一,1,08:00,2,09:35,1-16",
            emptyList(), emptyList(), settings, replaceAll = true
        )
        assertEquals(1, extraAfter.validCount)
        assertEquals(0, extraAfter.errorCount)
        val r1 = extraAfter.rows.single()
        assertEquals("高等数学", r1.courseName)
        assertEquals(1, r1.startPeriod)
        assertEquals(2, r1.endPeriod)

        val extraBefore = CsvScheduleCodec.parseCsv(
            "课程代码,课程名,星期,开始时间,开始节,结束时间,结束节,周次\nMATH101,高等数学,周一,08:00,1,09:35,2,1-16",
            emptyList(), emptyList(), settings, replaceAll = true
        )
        assertEquals(1, extraBefore.validCount)
        assertEquals(0, extraBefore.errorCount)
        val r2 = extraBefore.rows.single()
        assertEquals("高等数学", r2.courseName)
        assertEquals(1, r2.startPeriod)
        assertEquals(2, r2.endPeriod)
    }

    @Test
    fun parseCsv_keepsMidFieldBareQuotesAndRejectsMalformedQuotedFields() {
        val settings = SemesterSettings("2026-09-07", totalWeeks = 20)

        val bareQuotesAcrossRows = CsvScheduleCodec.parseCsv(
            "物理,1,1,2,1-16,全部,A201,,带14\"电脑\n化学,2,3,4,1-16,全部,B202,,用15\"屏幕",
            emptyList(), emptyList(), settings, replaceAll = true
        )
        assertEquals(2, bareQuotesAcrossRows.validCount)
        assertEquals(0, bareQuotesAcrossRows.errorCount)
        assertEquals(listOf("物理", "化学"), bareQuotesAcrossRows.rows.map { it.courseName })
        assertEquals(listOf("带14\"电脑", "用15\"屏幕"), bareQuotesAcrossRows.rows.map { it.note })

        val trailingAfterCloseQuote = assertThrows(IllegalArgumentException::class.java) {
            CsvScheduleCodec.parseCsv(
                "物理,1,1,2,\"1-4\"7-16,全部",
                emptyList(), emptyList(), settings, replaceAll = true
            )
        }
        assertTrue(trailingAfterCloseQuote.message.orEmpty().contains("引号"))

        val unclosedCrossingMidFieldQuote = assertThrows(IllegalArgumentException::class.java) {
            CsvScheduleCodec.parseCsv(
                "物理,1,1,2,1-16,全部,A201,,\"未闭合\n化学,2,3,4,1-16,全部,B202,,用15\"屏幕",
                emptyList(), emptyList(), settings, replaceAll = true
            )
        }
        assertTrue(unclosedCrossingMidFieldQuote.message.orEmpty().contains("引号"))
    }
}
