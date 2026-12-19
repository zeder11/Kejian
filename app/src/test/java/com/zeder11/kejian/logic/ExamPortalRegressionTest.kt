package com.zeder11.kejian.logic

import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.ReminderSettings
import com.zeder11.kejian.sit.JwxtSection
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitPortalParser
import com.zeder11.kejian.ui.JwxtSyncReport
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class ExamPortalRegressionTest {
    private val local = ExamEntity(
        id = "local", title = "示例考试", date = "2026-12-25", startTime = "08:00",
        endTime = "10:00", location = "甲", note = "带计算器 · 提前到场"
    )
    private val now = LocalDateTime.parse("2026-12-21T08:00")

    @Test fun repeatSyncProtectsPersonalNoteAndStillUpdatesTheRoom() {
        val incoming = local.copy(id = "new", location = "乙", note = "期末考试 · 闭卷")
        val first = CampusLogic.mergePortalExams(listOf(local), listOf(incoming, incoming))
        assertEquals(local.copy(location = "乙"), first.toUpsert.single())
        assertEquals(1, first.updatedCount)
        val second = CampusLogic.mergePortalExams(first.toUpsert, listOf(incoming))
        assertTrue(second.toUpsert.isEmpty())
        assertEquals(1, second.unchangedCount)
    }

    @Test fun recognizesFullWidthPunctuationWithoutChangingDateOrTime() {
        val expected = Triple("2026-12-25", "08:00", "10:00")
        for (separator in listOf("－", "～", "至", "–", "—", "~", "−")) {
            assertEquals(separator, expected, SitPortalParser.parseExamDateTime("2026-12-25（8：00 $separator 10：00）"))
        }
    }

    @Test fun rejectsPartialMatchesOfMalformedNumbersAndInvalidCalendarValues() {
        for (value in listOf(
            "2026-12-25（109:00-11:00）", "2026-12-25 09:00-11:000",
            "2026-12-25 09:00-11:00:01", "2026-12-25 07:08:00-10:00",
            "2026-12-250 08:00-10:00", "12026-12-25 08:00-10:00",
            "2026-02-29 08:00-10:00", "2026-12-25 24:00-25:00",
            "2026-12-25 08:00-08:00", "2026-12-25 10:60-11:00", ""
        )) assertNull(value, SitPortalParser.parseExamDateTime(value))
    }

    @Test fun malformedTimeDoesNotReplacePendingCacheOrBecomePending() {
        val read = SitPortalParser.readExams(Result.success("""{"items":[
            {"kcmc":"示例","kssj":"2026－12－25（8：00～10：00）"},
            {"kcmc":"未排","kssj":"未放开不可查"},
            {"kcmc":"错误","kssj":"2026-12-25 08:00-10:000"}
        ]}"""), emptyList())
        assertEquals("08:00", read.result.getOrThrow().single().startTime)
        assertEquals(1, read.stats.pendingExams)
        assertEquals(1, read.stats.skipped)
        assertNull(read.pendingExamSnapshot)
    }

    @Test fun sameTitleNeverCancelsOrMergesManualOrRetakeReminders() {
        val scheduled = listOf(local, local.copy(id = "retake", date = "2026-12-29"))
        val read = SitPortalParser.readExams(Result.success(
            """{"items":[{"kcmc":"示例","kssj":"待定"},{"kcmc":"示例","kssj":"未放开不可查"}]}"""
        ), emptyList())
        val merged = CampusLogic.mergePortalExams(scheduled, read.result.getOrThrow())
        assertTrue(merged.toUpsert.isEmpty())
        val display = CampusLogic.pendingExamDisplay(scheduled, read.pendingExamSnapshot!!, now)
        assertTrue(display.pendingTitles.isEmpty())
        assertEquals(listOf(local.title, local.title), display.reviewTitles)
        val row = JwxtSyncReport.counts(JwxtSection.EXAMS, read.stats, 0, 0, 0, pendingDisplay = display)
        assertEquals(SecondClassSyncStatus.PARTIAL, row.status)
        assertTrue(row.detail.contains("核对"))
        assertTrue(row.detail.contains("提醒已保留"))
        val events = ScheduleLogic.upcomingExamReminderEvents(now, scheduled, ReminderSettings(), horizonDays = 14)
        assertEquals(setOf("local", "retake"), events.map { it.exam.id }.toSet())
        assertEquals(4, events.size)
    }

    @Test fun partialScheduleKeepsOtherPendingTitlesAndFlagsCollisionWithoutDoubleCounting() {
        val cached = listOf("示例考试", "仍待定考试")
        val raw = """{"items":[{"kcmc":"示例","kssj":"2026-12-25（08:00-10:00）"}],"totalResult":2}"""
        val read = SitPortalParser.readExams(Result.success(raw), emptyList())
        assertNull(read.pendingExamSnapshot)
        val scheduled = read.result.getOrThrow()
        val display = CampusLogic.pendingExamDisplay(scheduled, cached, now)
        assertEquals(listOf("仍待定考试"), display.pendingTitles)
        assertEquals(listOf("示例考试"), display.reviewTitles)
        val row = JwxtSyncReport.counts(JwxtSection.EXAMS, read.stats, 1, 0, 0, pendingDisplay = display)
        assertEquals(SecondClassSyncStatus.PARTIAL, row.status)
        assertTrue(row.detail.contains("缓存"))
        assertTrue(row.detail.contains(local.title))
        val duplicate = CampusLogic.mergePortalExams(emptyList(), scheduled + scheduled)
        assertTrue(duplicate.hasDuplicateRows(2))
        assertEquals(1, duplicate.addedCount)
        val finished = CampusLogic.pendingExamDisplay(scheduled, cached, LocalDateTime.parse("2026-12-25T10:00"))
        assertEquals(cached, finished.pendingTitles)
        assertTrue(finished.reviewTitles.isEmpty())
    }

    @Test fun completePageAndTimeoutRespectSnapshotAndReminderBoundaries() {
        val pending = """{"kcmc":"待发布","kssj":"待定"}"""
        val formal = """{"kcmc":"示例","kssj":"2026-12-25 08:00-10:00"}"""
        for (rows in listOf("$pending,$formal", "$formal,$pending")) {
            val read = SitPortalParser.readExams(Result.success(
                """{"items":[$rows],"totalPage":2,"currentPage":2,"totalResult":2}"""
            ), emptyList())
            assertEquals(listOf("待发布考试"), read.pendingExamSnapshot)
            val merged = CampusLogic.mergePortalExams(listOf(local), read.result.getOrThrow())
            assertFalse(merged.hasDuplicateRows(1))
            assertEquals(1, merged.unchangedCount)
        }
        val timeout = SitPortalParser.readExams(Result.failure(IllegalStateException("加载超时")), emptyList())
        assertTrue(timeout.result.isFailure)
        assertNull(timeout.pendingExamSnapshot)
        val empty = SitPortalParser.readExams(Result.success("""{"items":[]}"""), emptyList())
        assertEquals(emptyList<String>(), empty.pendingExamSnapshot)
        assertTrue(CampusLogic.mergePortalExams(listOf(local), empty.result.getOrThrow()).toUpsert.isEmpty())
    }
}
