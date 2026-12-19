package com.zeder11.kejian.ui

import com.zeder11.kejian.data.*
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.sit.*
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.*
import org.junit.Test

class JwxtSyncReportTest {
    @Test fun compactResultsPreserveWarningsWhileCountsStayAvailable() {
        val unchanged = JwxtSyncReport.counts(JwxtSection.GRADES, JwxtReadStats(28, 28), 0, 0, 28)
        assertEquals("28 条无变化", unchanged.overview)
        assertTrue(unchanged.detail.contains("返回 28 · 解析 28 · 跳过 0"))
        val partial = JwxtSyncReport.counts(JwxtSection.EXAMS,
            JwxtReadStats(5, 3, incomplete = true, pendingExams = 1), 1, 1, 1)
        assertEquals(SecondClassSyncStatus.PARTIAL, partial.status)
        for (warning in listOf("新增 1 场", "更新 1 场", "分页未取全", "暂未公布", "缓存", "无法识别")) {
            assertTrue(warning, partial.overview.orEmpty().contains(warning))
        }
        val failed = JwxtSyncReport.failed(JwxtSection.EXAMS, "请重试", JwxtReadStats(2))
        assertEquals("请重试", failed.overview)
        assertTrue(failed.detail.contains("返回 2"))
        val empty = JwxtSyncReport.counts(JwxtSection.GRADES, JwxtReadStats(), 0, 0, 0)
        assertEquals(SecondClassSyncStatus.EMPTY, empty.status)
        assertTrue(empty.overview.orEmpty().contains("没有返回记录"))
        val review = JwxtSyncReport.counts(JwxtSection.EXAMS, JwxtReadStats(2,1, pendingExams = 1), 0, 0, 1,
            pendingDisplay = CampusLogic.PendingExamDisplay(reviewTitles = listOf("合成课程")))
        assertTrue(review.overview.orEmpty().contains("合成课程"))
        assertTrue(review.overview.orEmpty().contains("已保留"))
    }

    @Test fun partialPendingNamesReachTheResultButNeverTheCache() {
        val exams = """{"items":[{"kcmc":"合成撤回","kssj":"未放开不可查"}],"totalResult":2}"""
        val raw = buildJsonObject { putJsonObject("exams") { put("ok", true); put("raw", exams) } }
        val read = SitPortalParser.readExams(Result.success(exams), emptyList())
        val all = SitPortalParser.parseJwxtAllJson(raw.toString(), settings, emptyList()).getOrThrow()
        assertNull(read.pendingExamSnapshot)
        assertNull(all.pendingExamSnapshot)
        assertEquals(listOf("合成撤回考试"), read.unconfirmedPendingExams)
        assertEquals(read.unconfirmedPendingExams, all.unconfirmedPendingExams)
        val row = JwxtSyncReport.counts(JwxtSection.EXAMS, all.examStats, 0, 0, 0,
            observedPending = all.unconfirmedPendingExams)
        assertEquals(SecondClassSyncStatus.PARTIAL, row.status)
        assertTrue(row.overview.orEmpty().contains("合成撤回考试"))
        assertTrue(row.detail.contains("缓存"))
        assertTrue(row.detail.contains("提醒"))
        val complete = SitPortalParser.readExams(Result.success(exams.replace("Result\":2", "Result\":1")), emptyList())
        assertTrue(complete.unconfirmedPendingExams.isEmpty())
        assertEquals(listOf("合成撤回考试"), complete.pendingExamSnapshot)
    }

    private val settings = SemesterSettings("2026-09-07")
    private val grade = GradeEntity("g", "示例课", 2.0, "80", gradePoint = 3.0, includedInGpa = false)
    private val exam = ExamEntity("e", "示例考试", date = "2026-12-02", startTime = "08:00", endTime = "09:00", location = "甲 · 1座")

    @Test fun localExamViewerOnlyContainsUnrecognizedTimeText() {
        val times = LocalExamTimes()
        val input = """{"items":[
            {"kcmc":"甲","kssj":"2026-12-20 08:00-09:00"},
            {"kcmc":"乙","kssj":"暂未开放查询"},
            {"kcmc":"合成课程","kssj":" 以现场通知为准 ","姓名":"合成姓名","学号":"9000000000","cdmc":"合成地点"},
            {"课程名称":"丙","考试时间":"以现场通知为准"},
            {"课程名称":"丁","考试时间":"非标准时段甲"},
            {"课程名称":"戊","考试时间":{}},
            {"kssj":"2026-12-20 08:00-09:00"}
        ]}"""
        val read = SitPortalParser.readExams(Result.success(input), emptyList(), times)
        assertEquals(listOf("以现场通知为准", "非标准时段甲"), times.forDisplay())
        assertEquals(1, read.result.getOrThrow().size)
        assertEquals(1, read.stats.pendingExams)
        val ordinary = SitPortalParser.readExams(Result.success(input), emptyList())
        assertEquals(ordinary.stats, read.stats)
        assertEquals(ordinary.examDiagnostic, read.examDiagnostic)
        assertFalse(read.examDiagnostic.contains("以现场通知为准"))
        assertFalse(times.toString().contains("以现场通知为准"))
    }

    @Test fun aggregateKeepsAbnormalTextOutOfSummaryLogsAndNextAttempt() {
        val marker = "合成未开放提示甲"
        val times = LocalExamTimes()
        val input = """{"items":[{"kcmc":"甲","kssj":"2026-12-20 08:00-09:00"},{"kcmc":"乙","kssj":"$marker"}]}"""
        val raw = buildJsonObject { putJsonObject("exams") { put("ok", true); put("raw", input) } }
        val bundle = SitPortalParser.parseJwxtAllJson(raw.toString(), settings, emptyList(), times).getOrThrow()
        assertEquals(listOf(marker), times.forDisplay())
        val row = JwxtSyncReport.counts(JwxtSection.EXAMS, bundle.examStats, 0, 0, 1)
            .copy(examDiagnostic = bundle.examDiagnostic, localExamTimes = times)
        val result = GuidedPortalSyncReducer.buildJwxtGuidedResult("成功", "部分", listOf(row))
        assertEquals(GuidedResultTone.PARTIAL, result.tone)
        val state = GuidedPortalSyncReducer.onSyncCompleted(GuidedSyncState(), 1L, result)
        assertTrue(state.result!!.sections.single().localExamTimes!!.hasSamples)
        for (text in listOf(bundle.toString(), row.detail, row.examDiagnostic, result.summaryMessage, state.toString())) {
            assertFalse(text.contains(marker))
        }
        val next = GuidedPortalSyncReducer.startNewAttempt(state, GuidedPortalTask.JWXT_ALL)
        assertNull(next.result)
        val fresh = LocalExamTimes()
        SitPortalParser.readExams(Result.success("""{"items":[]}"""), emptyList(), fresh)
        assertFalse(fresh.hasSamples)
    }

    @Test fun failedExamRetryKeepsTimeOffErrorAndRejectsLateResponse() {
        val times = LocalExamTimes()
        val input = """[{"kcmc":"甲","kssj":"异常格式乙"}]"""
        val raw = buildJsonObject { putJsonObject("exams") { put("ok", true); put("raw", input) } }
        val err = SitPortalParser.parseJwxtAllJson(raw.toString(), settings, emptyList(), times).exceptionOrNull()!!
        assertEquals(listOf("异常格式乙"), times.forDisplay())
        assertFalse(err.toString().contains("异常格式乙"))
        val failed = GuidedPortalSyncReducer.onSyncFailed(GuidedSyncState(), 1L, err.message!!, times)
        assertSame(times, failed.failedExamTimes)
        assertFalse(failed.toString().contains("异常格式乙"))
        val next = GuidedPortalSyncReducer.startNewAttempt(failed, GuidedPortalTask.JWXT_ALL)
        assertNull(next.failedExamTimes)
        assertSame(next, GuidedPortalSyncReducer.onSyncFailed(next, 1L, "已过期", times))
    }

    @Test fun localExamTextIsBoundedAndRejectsSensitivePayloads() {
        val blocked = listOf("https://example.invalid/secret", "学号9000000000", "ticket=private",
            "token=private", "姓名：合成姓名", "a@example.invalid", "长".repeat(257))
        val samples = (1..6).map { "未知考试时段$it" }
        val rows = (blocked + samples).joinToString { text ->
            buildJsonObject { put("kcmc", "合成课程"); put("kssj", text) }.toString()
        }
        val times = LocalExamTimes()
        SitPortalParser.readExams(Result.success("[$rows]"), emptyList(), times)
        assertEquals(samples.take(5), times.forDisplay())
    }

    @Test fun sitQueryNotOpenIsPendingOnlyForTheExactNotice() {
        val scheduled = (1..16).joinToString { """{"kcmc":"示例$it","kssj":"2026-12-20 09:00-11:00"}""" }
        val raw = """{"items":[$scheduled,{"kcmc":"实践","kssj":"未放开不可查"}],"totalResult":17,"totalPage":2,"currentPage":2}"""
        val samples = LocalExamTimes()
        val read = SitPortalParser.readExams(Result.success(raw), emptyList(), samples)
        val envelope = buildJsonObject { putJsonObject("exams") { put("ok", true); put("raw", raw) } }
        val all = SitPortalParser.parseJwxtAllJson(envelope.toString(), settings, emptyList(), samples).getOrThrow()
        assertEquals(JwxtReadStats(17, 16, pendingExams = 1), read.stats)
        assertEquals(listOf("实践考试"), read.pendingExamSnapshot)
        assertEquals(read.pendingExamSnapshot, all.pendingExamSnapshot)
        assertEquals(read.stats, all.examStats)
        assertFalse(all.examsPartial)
        assertFalse(samples.hasSamples)
        val row = JwxtSyncReport.counts(JwxtSection.EXAMS, all.examStats, 0, 0, 16)
        assertEquals(SecondClassSyncStatus.COMPLETE, row.status)
        assertTrue(row.detail.contains("已同步 16 场，1 场暂未公布考试时间"))
        val malformed = raw.replace("未放开不可查", "2026-13-32 未放开不可查")
        val bad = SitPortalParser.readExams(Result.success(malformed), emptyList())
        assertEquals(1, bad.stats.skipped)
        assertNull(bad.pendingExamSnapshot)
        assertEquals(SecondClassSyncStatus.PARTIAL, JwxtSyncReport.counts(JwxtSection.EXAMS, bad.stats, 0, 0, 16).status)
    }

    @Test fun onlyPendingExamsHaveTitlesButNoScheduledEvents() {
        val input = """{"items":[{"课程名称":"  实践考试  ","考试时间":"未放开不可查"},
            {"kcmc":"示例课","kssj":"待定","cdmc":"示例教室","zwh":"123"}]}"""
        val pending = SitPortalParser.readExams(Result.success(input), emptyList())
        assertEquals(listOf("实践考试", "示例课考试"), pending.pendingExamSnapshot)
        assertTrue(pending.result.getOrThrow().isEmpty())
        assertEquals("2 场待定", examCountLabel(0, 2))
        assertEquals("3 场待考 · 2 场待定 · 1 场已考完", examCountLabel(3, 2, 1))
        assertEquals("3 场待考", examCountLabel(3, 0))
    }

    @Test fun pendingSnapshotOnlyReplacedByCompleteExamResponses() {
        fun read(raw: String) = SitPortalParser.readExams(Result.success(raw), emptyList())
        val item = """{"kcmc":"示例课","kssj":"暂未公布"}"""
        assertNull(read("""{"items":[$item],"totalResult":2}""").pendingExamSnapshot)
        assertNull(read("""{"items":[$item],"kejianDom":true}""").pendingExamSnapshot)
        assertNull(read("""{"items":[$item,{"kcmc":"未知","kssj":"错误日期"}]}""").pendingExamSnapshot)
        assertNull(read("""{"error":"暂时无法查询"}""").pendingExamSnapshot)
        assertNull(SitPortalParser.readGrades(Result.success("""{"items":[]}""")).pendingExamSnapshot)
        assertEquals(emptyList<String>(), read("""{"items":[]}""").pendingExamSnapshot)
    }

    @Test fun unpublishedExamNoticesAreCountedWithoutCreatingAnExam() {
        for (notice in listOf("未开放", "（考试时间暂未开放查询）", "尚未公布", "未到开放查询时间",
            "该场考试尚未开放，请耐心等待！", "暂 未 发 布", "未排考", "——", "＊＊＊", "&nbsp;", "null")) {
            val payload = """{"items":[{"kcmc":"合成课程","kssj":"$notice"}]}"""
            val read = SitPortalParser.readExams(Result.success(payload), emptyList())
            assertTrue(notice, read.result.getOrThrow().isEmpty())
            assertEquals(notice, JwxtReadStats(1, 0, pendingExams = 1), read.stats)
            assertTrue(read.examDiagnostic.contains("待公布"))
            assertEquals(SecondClassSyncStatus.COMPLETE, JwxtSyncReport.counts(JwxtSection.EXAMS, read.stats, 0, 0, 0).status)
        }
    }

    @Test fun examNoticesAndDiagnosticSurviveOneClickAndResetOnFreshResponse() {
        val scheduled = (1..16).map { """{"kcmc":"合成课$it","kssj":"2026-12-20(09:00-11:00)"}""" }
        fun read(last: String): ParsedJwxtAll {
            val exams = """{"totalPage":2,"currentPage":2,"totalResult":17,"total":2,"items":[${scheduled.joinToString()},$last]}"""
            val raw = buildJsonObject { putJsonObject("exams") { put("ok", true); put("raw", exams) } }
            return SitPortalParser.parseJwxtAllJson(raw.toString(), settings, emptyList()).getOrThrow()
        }
        val first = read("""{"课程名称":"合成实践","考试时间":"暂未开放查询"}""")
        assertEquals(listOf("合成实践考试"), first.pendingExamSnapshot)
        assertEquals(JwxtReadStats(17, 16, pendingExams = 1), first.examStats)
        assertTrue(first.examDiagnostic.contains("时间（文本）"))
        val row = JwxtSyncReport.counts(JwxtSection.EXAMS, first.examStats, 0, 0, 16)
        assertEquals(SecondClassSyncStatus.COMPLETE, row.status)
        assertTrue(row.detail.contains("已同步 16 场，1 场暂未公布考试时间"))
        val announced = read("""{"课程名称":"合成实践","考试时间":"2026-12-22 08:00-09:00"}""")
        assertEquals(emptyList<String>(), announced.pendingExamSnapshot)
        assertEquals("", announced.examDiagnostic)
        assertEquals(17, announced.exams.getOrThrow().size)
        assertEquals(1, CampusLogic.mergePortalExams(first.exams.getOrThrow(), announced.exams.getOrThrow()).addedCount)
    }

    @Test fun sanitizedDiagnosticsDoNotRetainFieldValuesOrArbitraryKeys() {
        val malformed = """{"kcmc":"合成隐私课程","kssj":"异常内容9000000000","姓名":"合成姓名","合成自定义键":"https://example.invalid/?ticket=PRIVATE"}"""
        val raw = """{"items":[{"kcmc":"合成课","kssj":"2026-12-20 08:00-09:00"},$malformed,$malformed,
            {"kcmc":"合成课","kssj":{"nested":"PRIVATE"}},{"kcmc":"合成课","ks_id":"PRIVATE"},
            {"kssj":"2026-19-99 06:00-05:00"}]}"""
        val result = SitPortalParser.readExams(Result.success(raw), emptyList())
        val diag = result.examDiagnostic
        assertEquals(1, result.stats.pendingExams)
        assertEquals(4, result.stats.skipped)
        assertTrue(diag.contains("时间（文本） × 2"))
        assertTrue(diag.contains("时间（对象）"))
        assertTrue(diag.contains("时间（缺失）"))
        assertTrue(diag.contains("课程名（缺失） 时间（日期类文本）"))
        val failure = SitPortalParser.readExams(Result.success("[$malformed]"), emptyList()).result.exceptionOrNull()
        assertNotNull(failure)
        assertTrue(failure!!.message!!.contains("脱敏诊断"))
        for (text in listOf(diag, failure.message!!)) {
            for (secret in listOf("合成", "姓名", "异常内容", "9000000000", "https", "ticket", "PRIVATE", "2026", "nested")) {
                assertFalse(text.contains(secret))
            }
        }
    }

    @Test fun unknownTimeAndTruncatedPagesStillRequireReview() {
        val valid = """{"kcmc":"已安排","kssj":"2026-12-20 08:00-09:00"}"""
        for (bad in listOf("""{"kcmc":"合成","kssj":"2026-02-31 暂未开放"}""",
            """{"kcmc":"合成","kssj":"2026-12-20 10:00-09:00"}""", """{"kcmc":"合成","kssj":false}""",
            """{"kcmc":"合成","kssj":"未知字符串"}""", """{"kcmc":"合成","kssj":null,"ksrq":"2026-12-20"}""",
            """{"kcmc":"合成","kssj":[0]}""", """{"kcmc":"合成","kssj":0}""", "null")) {
            val read = SitPortalParser.readExams(Result.success("[$valid,$bad]"), emptyList())
            assertEquals(0, read.stats.pendingExams)
            assertEquals(1, read.stats.skipped)
            assertTrue(read.examDiagnostic.contains("未识别"))
            assertEquals(SecondClassSyncStatus.PARTIAL, JwxtSyncReport.counts(JwxtSection.EXAMS, read.stats, 1, 0, 0).status)
        }
        val incomplete = """{"items":[$valid,{"kcmc":"合成","kssj":"未开放"}],"totalResult":3}"""
        val partial = SitPortalParser.readExams(Result.success(incomplete), emptyList())
        assertEquals(1, partial.stats.pendingExams)
        assertEquals(SecondClassSyncStatus.PARTIAL, JwxtSyncReport.counts(JwxtSection.EXAMS, partial.stats, 1, 0, 0).status)
    }

    @Test fun fullPagesAndOneUnscheduledExamFinishWithoutRetry() {
        val times = (1..16).map { """{"kcmc":"考试$it","kssj":"2026-12-02 08:00-09:00"}""" }
        val scores = (1..28).map { """{"kcmc":"成绩$it","xf":"2","cj":"85"}""" }
        fun payload(rows: List<String>) =
            """{"currentPage":"2","totalPage":2,"total":2,"totalResult":${rows.size},"items":[${rows.joinToString()}]}"""
        val exams = payload(times + """{"kcmc":"实践","kssj":null}""")
        val grades = payload(scores)
        val raw = buildJsonObject {
            putJsonObject("exams") { put("ok", true); put("raw", exams) }
            putJsonObject("grades") { put("ok", true); put("raw", grades) }
        }
        val bundle = SitPortalParser.parseJwxtAllJson(raw.toString(), settings, emptyList()).getOrThrow()
        assertFalse(bundle.examsPartial)
        assertFalse(bundle.gradesPartial)
        assertEquals(16, bundle.exams.getOrThrow().size)
        assertEquals(28, bundle.grades.getOrThrow().size)
        assertEquals(JwxtReadStats(17, 16, pendingExams = 1), bundle.examStats)
        assertEquals(JwxtReadStats(28, 28), bundle.gradeStats)
        val e = JwxtSyncReport.counts(JwxtSection.EXAMS, bundle.examStats, 0, 0, 16)
        val g = JwxtSyncReport.counts(JwxtSection.GRADES, bundle.gradeStats, 0, 0, 28)
        assertTrue(e.detail.contains("1 场暂未公布考试时间"))
        assertFalse(e.detail.contains("异常"))
        assertTrue(g.detail.contains("未变 28"))
        assertTrue(listOf(e, g).all { it.status == SecondClassSyncStatus.COMPLETE && it.detail.contains("跳过 0") })
        assertEquals(GuidedResultTone.SUCCESS, GuidedPortalSyncReducer.buildJwxtGuidedResult("成功", "部分", listOf(e,g)).tone)
        val announced = SitPortalParser.readExams(Result.success(exams.replace("null", "\"2026-12-03 10:00-11:00\"")), emptyList())
        assertEquals(0, announced.stats.pendingExams)
        val merged = CampusLogic.mergePortalExams(bundle.exams.getOrThrow(), announced.result.getOrThrow())
        assertEquals(1, merged.addedCount)
        assertEquals(16, merged.unchangedCount)
    }

    @Test fun pendingAloneCreatesNoReminderAndNeverMasksInvalidOrMissingRows() {
        val pending = """{"kcmc":"实践","kssj":"待定"}"""
        fun read(rows: String, page: String = "") =
            SitPortalParser.readExams(Result.success("""{"items":[$rows]$page}"""), emptyList())
        for (item in listOf(pending, """{"kcmc":"甲","kssj":""}""", """{"kcmc":"乙","ksmc":"期末考试"}""",
            """{"课程名称":"丙","考试时间":"暂未公布"}""")) {
            val only = read(item)
            assertTrue(only.result.getOrThrow().isEmpty())
            assertEquals(1, only.stats.pendingExams)
            assertEquals(SecondClassSyncStatus.COMPLETE, JwxtSyncReport.counts(JwxtSection.EXAMS, only.stats, 0, 0, 0).status)
        }
        val valid = """{"kcmc":"已安排","kssj":"2026-12-03 09:00-10:00"}"""
        for (bad in listOf("""{"kcmc":"坏日期","kssj":"2026-13-99 08:00-09:00"}""",
            """{"kcmc":"异常","kssj":{}}""", """{"kssj":"待定"}""")) {
            val mixed = read("$valid,$pending,$bad")
            assertEquals(1, mixed.stats.pendingExams)
            assertEquals(1, mixed.stats.skipped)
            val row = JwxtSyncReport.counts(JwxtSection.EXAMS, mixed.stats, 1, 0, 0)
            assertEquals(SecondClassSyncStatus.PARTIAL, row.status)
            assertTrue(row.detail.contains("1 条课程名称或考试时间无法识别"))
        }
        for (metadata in listOf(""","totalPage":2,"currentPage":1""", ""","totalResult":3""", ""","kejianPartial":true""")) {
            val short = read("$valid,$pending", metadata)
            assertEquals(SecondClassSyncStatus.PARTIAL, JwxtSyncReport.counts(JwxtSection.EXAMS, short.stats, 1, 0, 0).status)
        }
    }

    @Test fun distinguishGradeConflictsFromInvalidRecordsAndRepeatedRows() {
        val rows = """{"items":[{"kcmc":"同名","kch":"X","cj":"80","xf":2},{"kcmc":"同名","kch":"Y","cj":"90","xf":3},
            {"kcmc":"有效","xf":3,"cj":"88"},{"kcmc":"异常","xf":"?","cj":"88"}],"kejianReceived":5,"kejianPartial":true}"""
        val read = SitPortalParser.readGrades(Result.success(rows))
        val row = JwxtSyncReport.counts(JwxtSection.GRADES, read.stats, 1, 0, 0)
        assertEquals(SecondClassSyncStatus.PARTIAL, row.status)
        for (label in listOf("跳过 4", "1 条分页重复", "2 条同名成绩", "1 条成绩字段无法识别")) {
            assertTrue(row.detail, row.detail.contains(label))
        }
    }

    @Test fun invalidGradesDoNotBecomeFullSuccessInEitherEntry() {
        for (value in listOf("未知", "NaN", "-2", "Infinity", "1e999")) {
            val raw = """{"data":[{"kcmc":"示例","xf":"2","cj":"85"},{"kcmc":"异常","xf":"$value","cj":"90"}],"totalResult":2}"""
            val envelope = buildJsonObject { putJsonObject("grades") { put("ok", true); put("raw", raw) } }
            val all = SitPortalParser.parseJwxtAllJson(envelope.toString(), settings, emptyList()).getOrThrow()
            assertTrue(all.gradesPartial)
            assertEquals("示例", all.grades.getOrThrow().single().name)
            val solo = SitPortalParser.readGrades(Result.success(raw))
            assertEquals(all.gradeStats, solo.stats)
            assertEquals(JwxtReadStats(2, 1), all.gradeStats)
            val row = JwxtSyncReport.counts(JwxtSection.GRADES, all.gradeStats, 1, 0, 0)
            assertEquals(SecondClassSyncStatus.PARTIAL, row.status)
            assertTrue(row.detail.contains("跳过 1"))
            assertFalse(row.detail.contains("分页"))
        }
    }

    @Test fun partialScheduleAndNonFiniteScoreAreNotReportedAsComplete() {
        val raw = """{"kbList":[null,{"kcmc":"示例","xqj":"1","jcs":"1-2","zcd":"1-4周"}],"sjkList":[{}]}"""
        val parsed = SitPortalParser.parseZhengfangScheduleJson(raw, settings).getOrThrow()
        assertEquals(3, parsed.receivedCount)
        assertEquals(2, parsed.skippedCount)
        assertEquals(SecondClassSyncStatus.PARTIAL, JwxtSyncReport.scheduleSaved(parsed, "已导入").status)
        for (fields in listOf(""""cj":"NaN"""", """"cj":"85","jd":"Infinity"""")) {
            val bad = """{"items":[{"kcmc":"示例","xf":2,$fields}]}"""
            assertTrue(SitPortalParser.readGrades(Result.success(bad)).result.isFailure)
        }
        assertTrue(SitPortalParser.hasMoreZhengfangPages("""{"items":[{}],"totalResult":1,"totalCount":"2"}"""))
    }

    @Test fun retryAuthFailureDoesNotIncludeErrorsForUnrequestedSections() {
        val raw = """{"grades":{"ok":false,"error":"JWXT_AUTH_EXPIRED:登录已失效"}}"""
        val err = SitPortalParser.parseJwxtAllJson(raw, settings, emptyList()).exceptionOrNull()
        assertEquals("JWXT_AUTH_EXPIRED:登录已失效", err?.message)
        assertTrue(GuidedPortalSyncReducer.isJwxtAllFailureAuthError(err?.message))
    }

    @Test fun emptyContradictoryAndUnparseableExamsAreDistinct() {
        fun read(raw: String) = SitPortalParser.readExams(Result.success(raw), emptyList())
        assertTrue(read("""{"items":[]}""").result.getOrThrow().isEmpty())
        assertTrue(read("""{"items":[],"totalCount":"3"}""").result.isFailure)
        val missing = read("""{"items":[{"kcmc":"待安排"}]}""")
        assertTrue(missing.result.isFailure)
        assertEquals(1, missing.stats.skipped)
        val some = read("""{"items":[{"kcmc":"示例","kssj":"2026-12-02 08:00-09:00"},{"kcmc":"待安排"}],"totalResult":2}""")
        assertEquals(JwxtReadStats(2, 1), some.stats)
        assertEquals(SecondClassSyncStatus.PARTIAL, JwxtSyncReport.counts(JwxtSection.EXAMS, some.stats, 1, 0, 0).status)
    }

    @Test fun distinctCourseCodesSharingOneGradeKeyMustNotOverwriteOneAnother() {
        val a = """{"kcmc":"同名","kch":"C1","xf":2,"cj":"80"}"""
        val b = """{"kcmc":"同名","kch":"C2","xf":3,"cj":"90"}"""
        val other = """{"kcmc":"独立","kch":"C3","xf":1,"cj":"70"}"""
        for (rows in listOf("$a,$b", "$b,$a")) {
            val conflict = SitPortalParser.readGrades(Result.success("[$rows]"))
            assertTrue(conflict.result.isFailure)
            val mixed = SitPortalParser.readGrades(Result.success("[$rows,$other]"))
            assertEquals("独立", mixed.result.getOrThrow().single().name)
            assertEquals(2, mixed.stats.skipped)
        }
    }

    @Test fun gradeMergeCountsAfterDedupAndPreservesManualGpaSelection() {
        val another = grade.copy(id = "b", name = "其他")
        val fresh = listOf(grade.copy(id = "new", includedInGpa = true), another.copy(scoreText = "86"),
            grade.copy(id = "a", name = "新增"))
        val plan = CampusLogic.planPortalGrades(listOf(grade, another), fresh + fresh.last())
        assertEquals(listOf("b", "a"), plan.toUpsert.map { it.id })
        assertEquals(listOf(1, 1, 1), listOf(plan.addedCount, plan.updatedCount, plan.unchangedCount))
        val row = JwxtSyncReport.counts(JwxtSection.GRADES, JwxtReadStats(5, 4), 1, 1, 1)
        assertTrue(row.detail.contains("跳过 2"))
        assertTrue(row.detail.contains("新增 1 · 更新 1 · 未变 1"))
    }

    @Test fun domAndDuplicateCountsAreNeverComplete() {
        val raw = """{"items":[{"kcmc":"示例","xf":"2","cj":"90"}],"kejianReceived":3,"kejianDom":true}"""
        val stats = SitPortalParser.readGrades(Result.success(raw)).stats
        assertEquals(JwxtReadStats(3, 1, true, true), stats)
        val row = JwxtSyncReport.counts(JwxtSection.GRADES, stats, 0, 0, 1)
        assertEquals(SecondClassSyncStatus.PARTIAL, row.status)
        assertTrue(row.detail.contains("网页"))
    }

    @Test fun examChangesAndPossibleRescheduleNeverOverwriteRetakeByTitle() {
        val moved = exam.copy(id = "b", endTime = "09:30", location = "乙 · 2座")
        val merged = CampusLogic.mergePortalExams(listOf(exam), listOf(moved))
        assertEquals("e", merged.toUpsert.single().id)
        val row = JwxtSyncReport.counts(JwxtSection.EXAMS, JwxtReadStats(1,1), 0, 1, 0, merged.changes)
        for (token in listOf("09:00", "09:30", "甲 · 1座", "乙 · 2座")) assertTrue(row.detail.contains(token))
        val later = moved.copy(date = "2026-12-03")
        val rescheduled = CampusLogic.mergePortalExams(listOf(exam), listOf(later))
        assertEquals("b", rescheduled.toUpsert.single().id)
        assertTrue(rescheduled.changes.single().possibleReschedule)
        val multiple = CampusLogic.mergePortalExams(listOf(exam), listOf(exam, later))
        assertEquals(1, multiple.unchangedCount)
        assertTrue(multiple.changes.isEmpty())
    }

    @Test fun retryReplacesOnlyItsOwnSectionAndPreservesPreview() {
        val pending = GuidedSectionRow("教务课表", SecondClassSyncStatus.PARTIAL, "预览", "待核对")
        val exams = GuidedSectionRow("考试安排", SecondClassSyncStatus.COMPLETE, "已导入")
        val old = listOf(pending, exams, JwxtSyncReport.failed(JwxtSection.GRADES, "超时"))
        val done = JwxtSyncReport.counts(JwxtSection.GRADES, JwxtReadStats(2,2), 1, 1, 0)
        assertEquals(listOf(pending, exams, done), JwxtSyncReport.combine(old, listOf(done), JwxtSection.GRADES))
        val single = JwxtSyncReport.combine(emptyList(), listOf(done), JwxtSection.GRADES)
        assertEquals(2, single.count { it.status == SecondClassSyncStatus.FAILED })
        assertEquals(listOf(done), JwxtSyncReport.combine(old, listOf(done), null))
    }

    @Test fun courseDiffIncludesTeacherRoomAndEffectiveWeeks() {
        val old = CourseEntity("a", "示例", teacher = "甲", location = "101", portalSectionId = "section-1")
        val session = SessionEntity("s", "a", 1, 1, 2, weeks = listOf(1, 2, 3))
        val parsed = ParsedPortalSchedule(listOf(old.copy(teacher = "乙", location = "102")),
            listOf(session.copy(weekday = 2, weekType = WeekType.ODD)))
        val diff = SitPortalParser.diffPortalSchedule(parsed, listOf(old), listOf(session), true)
        val text = JwxtSyncReport.courseChange(diff.changes.single())
        for (token in listOf("甲 → 乙", "101 → 102", "周一", "周二", "1,3周")) assertTrue(text, text.contains(token))
    }
}
