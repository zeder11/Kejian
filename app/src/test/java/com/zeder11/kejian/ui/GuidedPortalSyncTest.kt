package com.zeder11.kejian.ui

import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.data.SecondClassSummarySnapshot
import com.zeder11.kejian.sit.ParsedSecondClassAll
import com.zeder11.kejian.sit.ParsedSecondClassRecords
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SectionSyncOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidedPortalSyncTest {

    @Test
    fun loggedInPathAutoTriggersOncePerAttempt() {
        var state = GuidedSyncState()
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://xg.sit.edu.cn/dektxf/xfqktj",
                isLoading = false,
                networkErrorHost = null,
                canSync = true
            )
        )

        state = GuidedPortalSyncReducer.markAutoSyncStarted(state)
        assertEquals(GuidedSyncPhase.SYNCING, state.phase)
        assertEquals(1L, state.autoTriggeredAttemptId)

        // Repeated onPageFinished on the same attempt must not re-trigger auto sync.
        assertFalse(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://xg.sit.edu.cn/dektxf/xfqktj",
                isLoading = false,
                networkErrorHost = null,
                canSync = true
            )
        )
    }

    @Test
    fun authRedirectLiftsCurtainAndRecoversAfterLogin() {
        var state = GuidedSyncState()
        state = GuidedPortalSyncReducer.onPageStarted(state, "https://authserver.sit.edu.cn/authserver/login?service=https://xg.sit.edu.cn")
        assertEquals(GuidedSyncPhase.NEEDS_LOGIN, state.phase)
        assertFalse(GuidedPortalSyncReducer.shouldShowOverlay(state))
        assertFalse(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://authserver.sit.edu.cn/authserver/login",
                isLoading = false,
                networkErrorHost = null,
                canSync = true
            )
        )

        state = GuidedPortalSyncReducer.onPageStarted(state, "https://xg.sit.edu.cn/dektxf/xfqktj")
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://xg.sit.edu.cn/dektxf/xfqktj",
                isLoading = false,
                networkErrorHost = null,
                canSync = true
            )
        )
    }

    @Test
    fun manualWebTogglePreservesAttemptAndPhase() {
        var state = GuidedPortalSyncReducer.markAutoSyncStarted(GuidedSyncState())
        state = GuidedPortalSyncReducer.toggleManualWebMode(state, showWeb = true)
        assertFalse(GuidedPortalSyncReducer.shouldShowOverlay(state))
        assertEquals(GuidedSyncPhase.SYNCING, state.phase)
        assertEquals(1L, state.attemptId)

        state = GuidedPortalSyncReducer.toggleManualWebMode(state, showWeb = false)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))
        assertEquals(GuidedSyncPhase.SYNCING, state.phase)
    }

    @Test
    fun staleAttemptCallbacksAreIgnoredAfterRetry() {
        var state = GuidedPortalSyncReducer.markAutoSyncStarted(GuidedSyncState())
        val oldAttemptId = state.attemptId
        state = GuidedPortalSyncReducer.startNewAttempt(state)
        assertEquals(oldAttemptId + 1L, state.attemptId)
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertNull(state.autoTriggeredAttemptId)

        val staleResult = GuidedSecondClassResult(
            tone = GuidedResultTone.SUCCESS,
            headline = "第二课堂同步完成",
            switchedAccount = false,
            sections = emptyList(),
            summaryMessage = "ok"
        )
        state = GuidedPortalSyncReducer.onSyncCompleted(state, oldAttemptId, staleResult)
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertNull(state.result)

        state = GuidedPortalSyncReducer.onSyncFailed(state, oldAttemptId, "stale error")
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertNull(state.failureMessage)
    }

    @Test
    fun buildResultReflectsPartialAndSwitchedAccountOutcomes() {
        val parsed = ParsedSecondClassAll(
            studentId = "20240001",
            summary = SectionSyncOutcome(
                status = SecondClassSyncStatus.COMPLETE,
                data = SecondClassSummarySnapshot(
                    ownerStudentId = "20240001",
                    effectiveCreditsScaled = 475,
                    totalScoreScaled = 535,
                    syncedAt = "2026-11-25T13:50"
                )
            ),
            records = SectionSyncOutcome(
                status = SecondClassSyncStatus.EMPTY,
                data = ParsedSecondClassRecords(studentId = "20240001", status = SecondClassSyncStatus.EMPTY, records = emptyList())
            ),
            activities = SectionSyncOutcome(
                status = SecondClassSyncStatus.FAILED,
                errorMessage = "活动列表加载超时"
            )
        )
        val batch = ScheduleRepository.SecondClassBatchSyncOutcome(
            switchedAccount = true,
            summaryApplied = true,
            recordsOutcome = ScheduleRepository.SecondClassRecordsMergeOutcome(0, 0, 0, SecondClassSyncStatus.EMPTY),
            activitiesOutcome = null
        )

        val result = GuidedPortalSyncReducer.buildSecondClassGuidedResult(parsed, batch)
        assertEquals(GuidedResultTone.PARTIAL, result.tone)
        assertEquals("已切换账号（部分同步）", result.headline)
        assertEquals(3, result.sections.size)
        assertEquals(SecondClassSyncStatus.COMPLETE, result.sections[0].status)
        assertEquals(SecondClassSyncStatus.EMPTY, result.sections[1].status)
        assertEquals(SecondClassSyncStatus.FAILED, result.sections[2].status)
        assertEquals("活动列表加载超时", result.sections[2].detail)
        assertTrue(result.summaryMessage.contains("汇总 4.75 分"))
        assertTrue(result.summaryMessage.contains("明细 0 条"))
        assertTrue(result.summaryMessage.contains("活动失败"))
    }

    @Test
    fun buildResultAllFailedMarksToneFailed() {
        val parsed = ParsedSecondClassAll(
            studentId = "",
            summary = SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = "未登录"),
            records = SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = "未登录"),
            activities = SectionSyncOutcome(SecondClassSyncStatus.FAILED, errorMessage = "未登录")
        )
        val result = GuidedPortalSyncReducer.buildSecondClassGuidedResult(
            parsed,
            ScheduleRepository.SecondClassBatchSyncOutcome()
        )
        assertEquals(GuidedResultTone.FAILED, result.tone)
        assertEquals("未能获取到第二课堂数据", result.headline)
    }

    @Test
    fun networkErrorCanRecoverWithNewAttempt() {
        var state = GuidedPortalSyncReducer.onNetworkError(GuidedSyncState(), "xg.sit.edu.cn")
        assertEquals(GuidedSyncPhase.NETWORK_ERROR, state.phase)
        assertEquals("xg.sit.edu.cn", state.errorHost)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))

        state = GuidedPortalSyncReducer.startNewAttempt(state)
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertNull(state.errorHost)
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://xg.sit.edu.cn/dektxf/xfqktj",
                isLoading = false,
                networkErrorHost = null,
                canSync = true
            )
        )
    }

    @Test
    fun secondClassAllScriptIncludesPaginationAndDedupeHelpers() {
        val js = com.zeder11.kejian.sit.SitJsScripts.fetchSecondClassAllAsync
        assertTrue(js.contains("collectAllRecords"))
        assertTrue(js.contains("findEnabledNextControl"))
        assertTrue(js.contains("isControlDisabled"))
        assertTrue(js.contains("recordItemKey"))
    }

    @Test
    fun jwxtTasksOnlyAutoTriggerOnJwxtOrigin() {
        val state = GuidedPortalSyncReducer.initialState(GuidedPortalTask.JWXT_ALL)
        assertFalse(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://xg.sit.edu.cn/dektxf/xfqktj",
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = GuidedPortalTask.JWXT_ALL
            )
        )
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu.html",
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = GuidedPortalTask.JWXT_ALL
            )
        )
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = GuidedPortalSyncReducer.initialState(GuidedPortalTask.JWXT_SCHEDULE),
                url = "https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu.html",
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = GuidedPortalTask.JWXT_SCHEDULE
            )
        )
    }

    @Test
    fun parseJwxtAllJsonSupportsPartialSectionsAndSemesterLabel() {
        val raw = """
            {
              "queriedXnm": "2026",
              "queriedXqm": "3",
              "schedule": { "ok": false, "error": "课表加载超时" },
              "exams": { "ok": true, "raw": "{\"items\":[]}" },
              "grades": {
                "ok": true,
                "raw": "{\"items\":[{\"kcmc\":\"高等数学\",\"xf\":\"5.0\",\"cj\":\"92\",\"jd\":\"4.2\",\"xnmmc\":\"2026-2027\",\"xqmmc\":\"1\"}]}"
              }
            }
        """.trimIndent()
        val parsed = com.zeder11.kejian.sit.SitPortalParser.parseJwxtAllJson(
            rawJson = raw,
            settings = com.zeder11.kejian.data.SemesterSettings(firstWeekMonday = "2026-09-14"),
            existingCourses = emptyList()
        ).getOrThrow()
        assertEquals("2026-2027 第1学期", parsed.queriedSemesterLabel)
        assertTrue(parsed.schedule.isFailure)
        assertTrue(parsed.exams.isSuccess)
        assertEquals(0, parsed.exams.getOrThrow().size)
        assertTrue(parsed.grades.isSuccess)
        assertEquals(1, parsed.grades.getOrThrow().size)
    }

    @Test
    fun parseSecondClassAllJsonCollapsesRepeatedTimeoutMessage() {
        val raw = """
            {
              "studentId": "",
              "summary": { "routePath": "/dektxf/xfqktj", "timedOut": true },
              "records": { "routePath": "/apply-manage/xsrd", "timedOut": true, "status": "FAILED", "items": [] },
              "activities": { "routePath": "/apply-manage/group/xshd", "timedOut": true, "status": "FAILED", "items": [] }
            }
        """.trimIndent()
        val res = com.zeder11.kejian.sit.SitPortalParser.parseSecondClassAllJson(raw)
        assertTrue(res.isFailure)
        assertEquals("学工系统加载超时，请确认校园网或 EasyConnect 后重试", res.exceptionOrNull()?.message)
    }

    @Test
    fun navigationInterruptDuringSyncResetsAttemptAndAllowsFreshAutoTrigger() {
        var state = GuidedPortalSyncReducer.markAutoSyncStarted(
            GuidedPortalSyncReducer.initialState(GuidedPortalTask.SECOND_CLASS_ALL),
            GuidedPortalTask.SECOND_CLASS_ALL
        )
        val interruptedAttempt = state.attemptId
        assertEquals(GuidedSyncPhase.SYNCING, state.phase)

        // Mid-sync redirect to authserver must invalidate old attempt and allow re-trigger after login
        state = GuidedPortalSyncReducer.onPageStarted(
            state,
            "https://authserver.sit.edu.cn/authserver/login",
            GuidedPortalTask.SECOND_CLASS_ALL
        )
        assertEquals(GuidedSyncPhase.NEEDS_LOGIN, state.phase)
        assertEquals(interruptedAttempt + 1L, state.attemptId)
        assertNull(state.autoTriggeredAttemptId)

        // Back on xg.sit.edu.cn after login -> auto-trigger allowed again
        state = GuidedPortalSyncReducer.onPageStarted(
            state,
            "https://xg.sit.edu.cn/dektxf/xfqktj",
            GuidedPortalTask.SECOND_CLASS_ALL
        )
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://xg.sit.edu.cn/dektxf/xfqktj",
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = GuidedPortalTask.SECOND_CLASS_ALL
            )
        )
    }

    @Test
    fun parseJwxtAllJsonRejectsHttpErrorAndDetectsPagination() {
        val raw = """
            {
              "queriedXnm": "2026",
              "queriedXqm": "3",
              "schedule": { "ok": false, "error": "课表接口返回 HTTP 403" },
              "exams": { "ok": false, "error": "考试接口返回 HTTP 403" },
              "grades": {
                "ok": true,
                "raw": "{\"totalResult\":5,\"items\":[{\"kcmc\":\"高等数学\",\"xf\":\"5.0\",\"cj\":\"92\",\"jd\":\"4.2\"}]}"
              }
            }
        """.trimIndent()
        val parsed = com.zeder11.kejian.sit.SitPortalParser.parseJwxtAllJson(
            rawJson = raw,
            settings = com.zeder11.kejian.data.SemesterSettings(firstWeekMonday = "2026-09-14"),
            existingCourses = emptyList()
        ).getOrThrow()
        assertTrue(parsed.schedule.isFailure)
        assertTrue(parsed.exams.isFailure)
        assertTrue(parsed.grades.isSuccess)
        assertTrue(parsed.gradesPartial)
    }

    @Test
    fun parseJwxtAllJsonCountsRawItemsForPaginationAndMarksMergedPagesComplete() {
        val unscheduledRaw = """
            {
              "queriedXnm": "2026",
              "queriedXqm": "3",
              "schedule": { "ok": false, "error": "跳过" },
              "exams": {
                "ok": true,
                "raw": "{\"totalResult\":3,\"totalPage\":1,\"currentPage\":1,\"items\":[{\"kcmc\":\"高等数学\",\"kssj\":\"2026-12-20(09:00-11:00)\",\"cdmc\":\"一教101\"},{\"kcmc\":\"体育\",\"kssj\":\"\"},{\"kcmc\":\"实验\",\"kssj\":\"待定\"}]}"
              },
              "grades": {
                "ok": true,
                "raw": "{\"totalResult\":2,\"totalPage\":2,\"currentPage\":2,\"items\":[{\"kcmc\":\"高等数学\",\"xf\":\"5.0\",\"cj\":\"92\",\"jd\":\"4.2\"},{\"kcmc\":\"大学英语\",\"xf\":\"3.0\",\"cj\":\"88\",\"jd\":\"3.7\"}]}"
              }
            }
        """.trimIndent()
        val complete = com.zeder11.kejian.sit.SitPortalParser.parseJwxtAllJson(
            rawJson = unscheduledRaw,
            settings = com.zeder11.kejian.data.SemesterSettings(firstWeekMonday = "2026-09-14"),
            existingCourses = emptyList()
        ).getOrThrow()
        assertEquals(1, complete.exams.getOrThrow().size)
        assertFalse(complete.examsPartial)
        assertEquals(2, complete.grades.getOrThrow().size)
        assertFalse(complete.gradesPartial)

        val partialRaw = """
            {
              "queriedXnm": "2026",
              "queriedXqm": "3",
              "schedule": { "ok": false, "error": "跳过" },
              "exams": {
                "ok": true,
                "raw": "{\"totalResult\":20,\"totalPage\":2,\"currentPage\":1,\"items\":[{\"kcmc\":\"高等数学\",\"kssj\":\"2026-12-20(09:00-11:00)\",\"cdmc\":\"一教101\"}]}"
              },
              "grades": { "ok": false, "error": "跳过" }
            }
        """.trimIndent()
        val partial = com.zeder11.kejian.sit.SitPortalParser.parseJwxtAllJson(
            rawJson = partialRaw,
            settings = com.zeder11.kejian.data.SemesterSettings(firstWeekMonday = "2026-09-14"),
            existingCourses = emptyList()
        ).getOrThrow()
        assertEquals(1, partial.exams.getOrThrow().size)
        assertTrue(partial.examsPartial)

        // P1-3 & P2-1: kejianPartial flag, totalResult=0 fallback to totalCount, data array, and contradictory empty items
        assertTrue(
            com.zeder11.kejian.sit.SitPortalParser.hasMoreZhengfangPages(
                """{"kejianPartial":true,"totalResult":2,"totalPage":2,"currentPage":2,"items":[{"kcmc":"A"},{"kcmc":"B"}]}"""
            )
        )
        assertTrue(
            com.zeder11.kejian.sit.SitPortalParser.hasMoreZhengfangPages(
                """{"totalResult":0,"totalCount":2,"items":[{"kcmc":"A"}]}"""
            )
        )
        assertTrue(
            com.zeder11.kejian.sit.SitPortalParser.hasMoreZhengfangPages(
                """{"data":[{"kcmc":"A"}],"totalResult":2,"totalPage":2,"currentPage":1}"""
            )
        )
        assertFalse(
            com.zeder11.kejian.sit.SitPortalParser.hasMoreZhengfangPages(
                """{"data":[{"kcmc":"A"},{"kcmc":"B"}],"totalResult":2,"totalPage":2,"currentPage":2}"""
            )
        )
        assertTrue(com.zeder11.kejian.sit.SitPortalParser.isExplicitEmptyItems("""{"data":[]}"""))
        assertFalse(com.zeder11.kejian.sit.SitPortalParser.isExplicitEmptyItems("""{"items":[],"totalResult":20}"""))

        val contradictoryEmptyRaw = """
            {
              "queriedXnm": "2026",
              "queriedXqm": "3",
              "schedule": { "ok": false, "error": "跳过" },
              "exams": { "ok": true, "raw": "{\"items\":[],\"totalResult\":20}" },
              "grades": { "ok": true, "raw": "{\"data\":[]}" }
            }
        """.trimIndent()
        val contradictory = com.zeder11.kejian.sit.SitPortalParser.parseJwxtAllJson(
            rawJson = contradictoryEmptyRaw,
            settings = com.zeder11.kejian.data.SemesterSettings(firstWeekMonday = "2026-09-14"),
            existingCourses = emptyList()
        ).getOrThrow()
        assertTrue(contradictory.exams.isFailure)
        assertTrue(contradictory.grades.isSuccess)
        assertTrue(contradictory.grades.getOrThrow().isEmpty())
        assertFalse(contradictory.gradesPartial)
    }

    @Test
    fun windowResyncLeadTimeSchedulesBeforeFourteenDayHorizonExpires() {
        val now = java.time.LocalDateTime.of(2026, 11, 25, 19, 0)
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val triggerMs = com.zeder11.kejian.reminder.ReminderScheduler.computeWindowResyncTriggerMillis(now, zone)
        val expectedMs = now.plusDays(11).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedMs, triggerMs)
    }

    @Test
    fun parseSecondClassRecordsPreservesEmptyPartialAndDistinctRecordIds() {
        val emptyPartialJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "PARTIAL",
              "reportedTotal": null,
              "items": []
            }
        """.trimIndent()
        val partialParsed = com.zeder11.kejian.sit.SitPortalParser
            .parseSecondClassRecordsJson(emptyPartialJson)
            .getOrThrow()
        assertEquals(SecondClassSyncStatus.PARTIAL, partialParsed.status)
        assertTrue(partialParsed.records.isEmpty())

        val duplicateTextDistinctRecordIdJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "COMPLETE",
              "reportedTotal": 2,
              "items": [
                {
                  "recordId": "rec-1001",
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                },
                {
                  "recordId": "rec-1002",
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                }
              ]
            }
        """.trimIndent()
        val parsed = com.zeder11.kejian.sit.SitPortalParser
            .parseSecondClassRecordsJson(duplicateTextDistinctRecordIdJson)
            .getOrThrow()
        assertEquals(SecondClassSyncStatus.COMPLETE, parsed.status)
        assertEquals(2, parsed.records.size)
        assertEquals(setOf("rec-1001", "rec-1002"), parsed.records.map { it.schoolRecordId }.toSet())
    }

    @Test
    fun legacyHashedSecondClassRecordUpgradesInPlaceWithoutDuplicatingAndKeepsDistinctSecondRecord() {
        val legacyJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "COMPLETE",
              "reportedTotal": 1,
              "items": [
                {
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                }
              ]
            }
        """.trimIndent()
        val legacyParsed = com.zeder11.kejian.sit.SitPortalParser
            .parseSecondClassRecordsJson(legacyJson)
            .getOrThrow()
        val existingLegacyRecord = legacyParsed.records.single()
        assertTrue(existingLegacyRecord.schoolRecordId!!.startsWith("xg_rec_"))

        val upgradedJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "COMPLETE",
              "reportedTotal": 2,
              "items": [
                {
                  "recordId": "rec-1001",
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                },
                {
                  "recordId": "rec-1002",
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                }
              ]
            }
        """.trimIndent()
        val upgradedParsed = com.zeder11.kejian.sit.SitPortalParser
            .parseSecondClassRecordsJson(upgradedJson)
            .getOrThrow()

        val mergeResult = com.zeder11.kejian.data.ScheduleRepository.mergeSecondClassRecords(
            baseRecords = listOf(existingLegacyRecord),
            recordsParsed = upgradedParsed
        )
        assertEquals(1, mergeResult.outcome.updatedCount)
        assertEquals(1, mergeResult.outcome.addedCount)
        assertEquals(2, mergeResult.recordsToUpsert.size)
        val upgradedFirst = mergeResult.recordsToUpsert.first { it.schoolRecordId == "rec-1001" }
        val addedSecond = mergeResult.recordsToUpsert.first { it.schoolRecordId == "rec-1002" }
        assertEquals(existingLegacyRecord.id, upgradedFirst.id)
        assertTrue(addedSecond.id != existingLegacyRecord.id)

        val js = com.zeder11.kejian.sit.SitJsScripts.fetchSecondClassAllAsync
        assertTrue(js.contains("item['schoolRecordId'] || item['recordId'] || item['id'] || item['记录编号'] || item['活动编号'] || item['编号']"))
    }

    @Test
    fun mixedIdAndUnidentifiedRecordsInSameBatchNeverEmitDuplicatePrimaryKeys() {
        val legacyJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "COMPLETE",
              "reportedTotal": 1,
              "items": [
                {
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                }
              ]
            }
        """.trimIndent()
        val existingLegacy = com.zeder11.kejian.sit.SitPortalParser
            .parseSecondClassRecordsJson(legacyJson)
            .getOrThrow()
            .records
            .single()

        val mixedBatchA = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "COMPLETE",
              "reportedTotal": 2,
              "items": [
                {
                  "recordId": "rec-1001",
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                },
                {
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                }
              ]
            }
        """.trimIndent()
        val parsedA = com.zeder11.kejian.sit.SitPortalParser.parseSecondClassRecordsJson(mixedBatchA).getOrThrow()
        val resA = com.zeder11.kejian.data.ScheduleRepository.mergeSecondClassRecords(listOf(existingLegacy), parsedA)
        assertEquals(2, resA.recordsToUpsert.size)
        assertEquals(2, resA.recordsToUpsert.map { it.id }.toSet().size)
        assertEquals(1, resA.outcome.updatedCount)
        assertEquals(1, resA.outcome.addedCount)

        // Reverse order (unidentified first, then real recordId) must also emit 2 distinct primary keys.
        val parsedB = parsedA.copy(records = parsedA.records.reversed())
        val resB = com.zeder11.kejian.data.ScheduleRepository.mergeSecondClassRecords(listOf(existingLegacy), parsedB)
        assertEquals(2, resB.recordsToUpsert.size)
        assertEquals(2, resB.recordsToUpsert.map { it.id }.toSet().size)
        assertEquals(1, resB.outcome.updatedCount)
        assertEquals(1, resB.outcome.addedCount)
    }

    @Test
    fun intermittentMissingRecordIdAcrossSyncsKeepsSingleRecordWhileDistinctIdsStayTwo() {
        val withIdJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "COMPLETE",
              "reportedTotal": 1,
              "items": [
                {
                  "recordId": "rec-2001",
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                }
              ]
            }
        """.trimIndent()
        val withoutIdJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "COMPLETE",
              "reportedTotal": 1,
              "items": [
                {
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                }
              ]
            }
        """.trimIndent()

        // 1) Initial sync with recordId -> 1 record
        val parsed1 = com.zeder11.kejian.sit.SitPortalParser.parseSecondClassRecordsJson(withIdJson).getOrThrow()
        val sync1 = com.zeder11.kejian.data.ScheduleRepository.mergeSecondClassRecords(emptyList(), parsed1)
        assertEquals(1, sync1.outcome.addedCount)
        val dbAfter1 = sync1.recordsToUpsert
        assertEquals(1, dbAfter1.size)
        assertEquals("rec-2001", dbAfter1.single().schoolRecordId)

        // 2) Next sync misses recordId -> reuses existing unique record & preserves its real schoolRecordId and primary key
        val parsed2 = com.zeder11.kejian.sit.SitPortalParser.parseSecondClassRecordsJson(withoutIdJson).getOrThrow()
        val sync2 = com.zeder11.kejian.data.ScheduleRepository.mergeSecondClassRecords(dbAfter1, parsed2)
        assertEquals(0, sync2.outcome.addedCount)
        assertEquals(1, sync2.outcome.updatedCount)
        val dbAfter2 = sync2.recordsToUpsert
        assertEquals(1, dbAfter2.size)
        assertEquals(dbAfter1.single().id, dbAfter2.single().id)
        assertEquals("rec-2001", dbAfter2.single().schoolRecordId)

        // 3) Third sync restores recordId -> still 1 record with same id
        val sync3 = com.zeder11.kejian.data.ScheduleRepository.mergeSecondClassRecords(dbAfter2, parsed1)
        assertEquals(0, sync3.outcome.addedCount)
        assertEquals(1, sync3.outcome.updatedCount)
        assertEquals(1, sync3.recordsToUpsert.size)
        assertEquals(dbAfter1.single().id, sync3.recordsToUpsert.single().id)

        // 4) Two real records with identical display text but distinct recordIds still stay 2
        val twoDistinctJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "20231234",
              "status": "COMPLETE",
              "reportedTotal": 2,
              "items": [
                {
                  "recordId": "rec-2001",
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                },
                {
                  "recordId": "rec-2002",
                  "活动名称": "志愿服务活动",
                  "学分大类": "社会实践与志愿服务",
                  "学分类别": "志愿服务",
                  "认定学分": "0.5",
                  "学年": "2026-2027",
                  "学期": "1",
                  "创建时间": "2026-10-01"
                }
              ]
            }
        """.trimIndent()
        val parsed4 = com.zeder11.kejian.sit.SitPortalParser.parseSecondClassRecordsJson(twoDistinctJson).getOrThrow()
        val sync4 = com.zeder11.kejian.data.ScheduleRepository.mergeSecondClassRecords(dbAfter2, parsed4)
        assertEquals(1, sync4.outcome.updatedCount)
        assertEquals(1, sync4.outcome.addedCount)
        assertEquals(2, sync4.recordsToUpsert.size)
        assertEquals(setOf("rec-2001", "rec-2002"), sync4.recordsToUpsert.map { it.schoolRecordId }.toSet())
    }

    @Test
    fun ecardGuidedTaskRequiresBusinessPageAndBuildsSectionResult() {
        assertEquals(com.zeder11.kejian.data.SitPortalUrls.EPORTAL_HOME, GuidedPortalTask.ECARD_SYNC.entryUrl)
        var state = GuidedPortalSyncReducer.initialState(GuidedPortalTask.ECARD_SYNC)
        // Login page on ecard origin must NOT auto-trigger sync
        assertFalse(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://ecard.sit.edu.cn/epeortal/pages/h5/login",
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = GuidedPortalTask.ECARD_SYNC
            )
        )
        // AuthServer login puts state into NEEDS_LOGIN so user can sign in
        state = GuidedPortalSyncReducer.onPageStarted(
            state,
            "https://authserver.sit.edu.cn/authserver/login",
            GuidedPortalTask.ECARD_SYNC
        )
        assertEquals(GuidedSyncPhase.NEEDS_LOGIN, state.phase)
        assertFalse(GuidedPortalSyncReducer.shouldShowOverlay(state))

        // Landing on my.sit.edu.cn / portal.sit.edu.cn keeps CONNECTING behind overlay for auto-hop
        state = GuidedPortalSyncReducer.onPageStarted(
            state,
            "https://my.sit.edu.cn",
            GuidedPortalTask.ECARD_SYNC
        )
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))
        state = GuidedPortalSyncReducer.onPageStarted(
            state,
            "https://portal.sit.edu.cn/r/w?cmd=test",
            GuidedPortalTask.ECARD_SYNC
        )
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))

        // Manual fallback exposes WebView for tapping 业务系统 -> 校园卡业务
        val manualState = GuidedPortalSyncReducer.fallbackToManualPortalStep(state)
        assertEquals(GuidedSyncPhase.NEEDS_LOGIN, manualState.phase)
        assertFalse(GuidedPortalSyncReducer.shouldShowOverlay(manualState))

        // After auto-recovery has run once, landing back on portal stays in NEEDS_LOGIN (no infinite loop)
        val noLoopState = GuidedPortalSyncReducer.onPageStarted(
            state = state,
            url = "https://my.sit.edu.cn",
            task = GuidedPortalTask.ECARD_SYNC,
            allowPortalAutoHop = false
        )
        assertEquals(GuidedSyncPhase.NEEDS_LOGIN, noLoopState.phase)
        assertFalse(GuidedPortalSyncReducer.shouldShowOverlay(noLoopState))

        // Entering ecard business page transitions back to CONNECTING and allows auto-trigger
        state = GuidedPortalSyncReducer.onPageStarted(
            manualState,
            "https://ecard.sit.edu.cn/epeortal/pages/h5/tabbar?type=bills",
            GuidedPortalTask.ECARD_SYNC
        )
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = "https://ecard.sit.edu.cn/epeortal/pages/h5/tabbar?type=bills",
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = GuidedPortalTask.ECARD_SYNC
            )
        )
        val patchJs = com.zeder11.kejian.sit.SitJsScripts.patchPortalWindowOpen
        assertTrue(patchJs.contains("about:blank"))
        assertTrue(patchJs.contains("javascript:"))
        assertTrue(patchJs.contains("window.top"))
        val hopJs = com.zeder11.kejian.sit.SitJsScripts.autoNavigatePortalToEcard
        assertTrue(hopJs.contains("my.sit.edu.cn"))
        assertTrue(hopJs.contains("portal.sit.edu.cn"))
        assertTrue(hopJs.contains("业务系统"))
        assertTrue(hopJs.contains("校园卡业务"))
        assertTrue(hopJs.contains("win.open = function"))
        assertTrue(hopJs.contains("if (!step())"))
        assertTrue(hopJs.contains("__kejianLastPortalClickAt_ecard"))
        assertTrue(hopJs.contains("exactIdx * 1000"))

        val summary = EcardSyncSummary(
            outcome = com.zeder11.kejian.data.ScheduleRepository.EcardSyncOutcome(
                updatedBalance = 86.5,
                addedRecords = 3,
                totalSyncedCandidates = 10,
                syncedElectricityKwh = 42.3,
                electricityRoomLabel = "25号楼 301"
            ),
            sections = com.zeder11.kejian.sit.EcardSyncSections(
                currentBills = com.zeder11.kejian.sit.EcardFetchStatus.COMPLETE,
                previousBills = com.zeder11.kejian.sit.EcardFetchStatus.COMPLETE,
                electricity = com.zeder11.kejian.sit.EcardFetchStatus.COMPLETE
            )
        )
        val result = GuidedPortalSyncReducer.buildEcardGuidedResult(summary)
        assertEquals(GuidedResultTone.SUCCESS, result.tone)
        assertEquals("校园卡同步完成", result.headline)
        assertEquals(4, result.sections.size)
        assertEquals("¥86.50", result.sections[0].detail)
    }

    @Test
    fun portalEcardOwnershipGuardRejectsUnidentifiedWriteForExistingOwnerAndScriptFlagsAuthExpired() {
        // Existing owner + missing incoming studentId + absent/different token -> REJECT
        assertFalse(
            com.zeder11.kejian.data.ScheduleRepository.isPortalEcardOwnershipConfirmed(
                existingOwner = "20231111",
                incomingStudentId = "",
                currentAccessToken = "tok-old",
                incomingAuthToken = "tok-new"
            )
        )
        assertFalse(
            com.zeder11.kejian.data.ScheduleRepository.isPortalEcardOwnershipConfirmed(
                existingOwner = "20231111",
                incomingStudentId = "",
                currentAccessToken = "",
                incomingAuthToken = ""
            )
        )
        // Same bound token or identified incoming studentId or blank existing owner -> ALLOW
        assertTrue(
            com.zeder11.kejian.data.ScheduleRepository.isPortalEcardOwnershipConfirmed(
                existingOwner = "20231111",
                incomingStudentId = "",
                currentAccessToken = "tok-old",
                incomingAuthToken = "tok-old"
            )
        )
        assertTrue(
            com.zeder11.kejian.data.ScheduleRepository.isPortalEcardOwnershipConfirmed(
                existingOwner = "20231111",
                incomingStudentId = "20232222",
                currentAccessToken = "tok-old",
                incomingAuthToken = "tok-new"
            )
        )
        assertTrue(
            com.zeder11.kejian.data.ScheduleRepository.isPortalEcardOwnershipConfirmed(
                existingOwner = "",
                incomingStudentId = "",
                currentAccessToken = "",
                incomingAuthToken = ""
            )
        )
        val ecardJs = com.zeder11.kejian.sit.SitJsScripts.fetchEcardDataAsync()
        assertTrue(ecardJs.contains("ECARD_AUTH_EXPIRED:"))
        assertTrue(ecardJs.contains("hasAuthDeniedDom"))
        assertTrue(ecardJs.contains("isAuthFailureJson"))
        assertTrue(ecardJs.contains("无访问权限"))
        assertTrue(ecardJs.contains("startWhenReady"))
        assertTrue(ecardJs.contains("/\\d/.test(cand)"))
        assertTrue(ecardJs.contains("if (hasAuthDeniedDom()) {"))
    }

    @Test
    fun jwxtTasksUsePortalHopRejectLoginPageAndAvoidRecoveryLoop() {
        listOf(
            GuidedPortalTask.JWXT_SCHEDULE,
            GuidedPortalTask.JWXT_GRADES,
            GuidedPortalTask.JWXT_ALL
        ).forEach { task ->
            assertEquals(com.zeder11.kejian.data.SitPortalUrls.EPORTAL_HOME, task.entryUrl)
            assertTrue(task.usesPortalHop)
            assertTrue(task.isJwxtTask)
        }

        val jwxtLoginUrl = "https://jwxt.sit.edu.cn/jwglxt/xtgl/login_slogin.html"
        assertTrue(com.zeder11.kejian.sit.PortalSyncOrigin.isJwxtLogin(jwxtLoginUrl))
        assertFalse(com.zeder11.kejian.sit.PortalSyncOrigin.isJwxtLogin("https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu.html"))

        var state = GuidedPortalSyncReducer.initialState(GuidedPortalTask.JWXT_ALL)
        assertFalse(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = state,
                url = jwxtLoginUrl,
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = GuidedPortalTask.JWXT_ALL
            )
        )

        state = GuidedPortalSyncReducer.onPageStarted(
            state = state,
            url = "https://my.sit.edu.cn",
            task = GuidedPortalTask.JWXT_ALL,
            allowPortalAutoHop = true
        )
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))

        state = GuidedPortalSyncReducer.onPageStarted(
            state = state,
            url = "https://portal.sit.edu.cn/r/w?cmd=test",
            task = GuidedPortalTask.JWXT_ALL,
            allowPortalAutoHop = true
        )
        assertEquals(GuidedSyncPhase.CONNECTING, state.phase)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(state))

        val noLoopState = GuidedPortalSyncReducer.onPageStarted(
            state = state,
            url = "https://my.sit.edu.cn",
            task = GuidedPortalTask.JWXT_ALL,
            allowPortalAutoHop = false
        )
        assertEquals(GuidedSyncPhase.NEEDS_LOGIN, noLoopState.phase)
        assertFalse(GuidedPortalSyncReducer.shouldShowOverlay(noLoopState))

        val jwxtMenuState = GuidedPortalSyncReducer.onPageStarted(
            state = noLoopState,
            url = "https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu.html",
            task = GuidedPortalTask.JWXT_ALL
        )
        assertEquals(GuidedSyncPhase.CONNECTING, jwxtMenuState.phase)
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = jwxtMenuState,
                url = "https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu.html",
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = GuidedPortalTask.JWXT_ALL
            )
        )

        val hopJs = com.zeder11.kejian.sit.SitJsScripts.autoNavigatePortalToJwxt
        assertTrue(hopJs.contains("my.sit.edu.cn"))
        assertTrue(hopJs.contains("portal.sit.edu.cn"))
        assertTrue(hopJs.contains("业务系统"))
        assertTrue(hopJs.contains("教务系统"))
        assertFalse(hopJs.contains("'教务'"))
        assertFalse(hopJs.contains("\"教务\""))
        assertTrue(hopJs.contains("__kejianLastBizClickAt"))
        assertTrue(hopJs.contains("[\\(（]"))
        assertTrue(hopJs.contains("if (!step())"))
        assertTrue(hopJs.contains("__kejianLastPortalClickAt_jwxt"))
        assertTrue(hopJs.contains("exactIdx * 1000"))
        assertTrue(hopJs.contains("anchor.setAttribute('target', '_top')"))
        assertFalse(hopJs.contains("window.location.href = href"))

        assertTrue(GuidedPortalSyncReducer.isPortalHop("https://my.sit.edu.cn/"))
        assertTrue(GuidedPortalSyncReducer.isPortalHop("https://portal.sit.edu.cn/r/w?cmd=test"))
        assertFalse(GuidedPortalSyncReducer.isPortalHop("https://my.sit.edu.cn.evil.test/"))
        assertFalse(GuidedPortalSyncReducer.isPortalHop("http://my.sit.edu.cn/"))
        assertFalse(GuidedPortalSyncReducer.isPortalHop("https://my.sit.edu.cn:8443/"))

        assertTrue(com.zeder11.kejian.sit.SitJsScripts.fetchScheduleAsync.contains("JWXT_AUTH_EXPIRED:"))
        assertTrue(com.zeder11.kejian.sit.SitJsScripts.fetchScheduleAsync.contains("课表接口返回 HTTP "))
        val gradesJs = com.zeder11.kejian.sit.SitJsScripts.fetchGradesAsync
        assertTrue(gradesJs.contains("JWXT_AUTH_EXPIRED:"))
        assertTrue(gradesJs.contains("接口返回 HTTP "))
        val statusCheckIdx = gradesJs.indexOf("res.httpStatus === 401 || res.httpStatus === 403")
        val braceCheckIdx = gradesJs.indexOf("txt.trim().startsWith('{')")
        assertTrue(statusCheckIdx in 0 until braceCheckIdx)
        val jwxtAllJs = com.zeder11.kejian.sit.SitJsScripts.fetchJwxtAllAsync
        assertTrue(jwxtAllJs.contains("JWXT_AUTH_EXPIRED:"))
        assertFalse(jwxtAllJs.contains("可能尚未登录教务系统"))

        assertTrue(com.zeder11.kejian.sit.SitPortalParser.isExplicitEmptyItems("""{"items":[]}"""))
        assertFalse(com.zeder11.kejian.sit.SitPortalParser.isExplicitEmptyItems("""{"items":[{"kcmc":"高数"}]}"""))
    }

    @Test
    fun jwxtAuthErrorClassifierRejectsGenericLoginHintAndDetectsAllSectionAuthFailures() {
        assertFalse(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("未能识别教务课表，请确认已登录并进入个人课表页"))
        assertFalse(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("未获取到教务数据，请确认已登录正方教务后重试"))
        assertFalse(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("网络超时"))

        assertTrue(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("课表接口返回 HTTP 401"))
        assertTrue(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("成绩接口返回 HTTP 403"))
        assertTrue(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效"))
        assertTrue(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("无访问权限"))
        assertTrue(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("未登录"))
        assertTrue(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("登录已失效"))
        assertTrue(GuidedPortalSyncReducer.isJwxtAuthErrorMessage("会话已过期"))

        assertTrue(
            GuidedPortalSyncReducer.isJwxtAllFailureAuthError(
                "课表接口返回 HTTP 401；考试接口返回 HTTP 403；成绩接口返回 HTTP 401"
            )
        )
        assertFalse(
            GuidedPortalSyncReducer.isJwxtAllFailureAuthError(
                "课表接口返回 HTTP 401；考试加载超时"
            )
        )
        assertFalse(
            GuidedPortalSyncReducer.isJwxtAllFailureAuthError(
                "未获取到教务数据，请确认已登录正方教务后重试"
            )
        )
        assertFalse(
            GuidedPortalSyncReducer.isJwxtAllFailureAuthError(
                "未获取到课表数据；考试接口返回 HTTP 401；成绩接口返回 HTTP 401"
            )
        )

        val allFailedBundle = com.zeder11.kejian.sit.ParsedJwxtAll(
            queriedXnm = "2026",
            queriedXqm = "3",
            schedule = Result.failure(IllegalStateException("课表接口返回 HTTP 401")),
            exams = Result.failure(IllegalStateException("考试接口返回 HTTP 403")),
            grades = Result.failure(IllegalStateException("JWXT_AUTH_EXPIRED:正方教务无访问权限或登录已失效"))
        )
        assertTrue(GuidedPortalSyncReducer.isAllJwxtSectionsAuthFailed(allFailedBundle))

        val partialSuccessBundle = com.zeder11.kejian.sit.ParsedJwxtAll(
            queriedXnm = "2026",
            queriedXqm = "3",
            schedule = Result.failure(IllegalStateException("课表接口返回 HTTP 401")),
            exams = Result.success(emptyList()),
            grades = Result.failure(IllegalStateException("成绩接口返回 HTTP 403"))
        )
        assertFalse(GuidedPortalSyncReducer.isAllJwxtSectionsAuthFailed(partialSuccessBundle))
    }

    @Test
    fun portalRecoveryGuardDeduplicatesSameLoginCallbacksAndFailsOnSecondAttemptAfterReentry() {
        var guard = PortalRecoveryGuardState()

        // 1) First subsystem login callback (onPageStarted) -> trigger portal recovery
        val (g1, d1) = GuidedPortalSyncReducer.decideSubsystemLoginRecovery(guard)
        assertEquals(PortalRecoveryDecision.TRIGGER_PORTAL_RECOVERY, d1)
        assertTrue(g1.recoveredInRun)
        assertTrue(g1.pendingLoginRecoveryActive)
        guard = g1

        // 2) Paired duplicate callback (doUpdateVisitedHistory) for the same login redirect -> ignore!
        val (g2, d2) = GuidedPortalSyncReducer.decideSubsystemLoginRecovery(guard)
        assertEquals(PortalRecoveryDecision.IGNORE_DUPLICATE, d2)
        assertEquals(guard, g2)

        // 3) Leaving login redirect (landing on EPORTAL_HOME or entering non-login subsystem page) clears pending flag
        val g3 = GuidedPortalSyncReducer.onLeftLoginRedirect(guard)
        assertTrue(g3.recoveredInRun)
        assertFalse(g3.pendingLoginRecoveryActive)
        guard = g3

        // 4) Genuine second login redirect after manual portal re-entry -> FAIL_ALREADY_RECOVERED
        val (g4, d4) = GuidedPortalSyncReducer.decideSubsystemLoginRecovery(guard)
        assertEquals(PortalRecoveryDecision.FAIL_ALREADY_RECOVERED, d4)
        assertTrue(g4.pendingLoginRecoveryActive)
        guard = g4

        // 5) Duplicate callback for that second failed redirect -> IGNORE_DUPLICATE
        val (_, d5) = GuidedPortalSyncReducer.decideSubsystemLoginRecovery(guard)
        assertEquals(PortalRecoveryDecision.IGNORE_DUPLICATE, d5)

        // 5b) Stale callback filtering while pendingLoginRecoveryActive = true (only aborted login/blank URLs)
        assertTrue(
            GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(
                guard,
                "https://jwxt.sit.edu.cn/jwglxt/xtgl/login_slogin.html"
            )
        )
        assertTrue(
            GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(
                guard,
                "https://ecard.sit.edu.cn/epeortal/pages/h5/login"
            )
        )
        assertTrue(GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(guard, null))
        assertTrue(GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(guard, "about:blank"))
        assertFalse(
            GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(guard, "https://my.sit.edu.cn")
        )
        assertFalse(
            GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(
                guard,
                "https://portal.sit.edu.cn/r/w?cmd=test"
            )
        )
        assertFalse(
            GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(
                guard,
                "https://authserver.sit.edu.cn/authserver/login"
            )
        )
        assertFalse(
            GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(
                guard,
                "https://xg.sit.edu.cn/dektxf/xfqktj"
            )
        )
        assertFalse(
            GuidedPortalSyncReducer.shouldIgnoreCallbackDuringLoginRecovery(
                g3,
                "https://jwxt.sit.edu.cn/jwglxt/xtgl/login_slogin.html"
            )
        )

        // 6) API auth recovery triggers once, then fails on repeat
        val freshGuard = PortalRecoveryGuardState()
        val (a1, ad1) = GuidedPortalSyncReducer.decideApiAuthRecovery(freshGuard)
        assertEquals(PortalRecoveryDecision.TRIGGER_PORTAL_RECOVERY, ad1)
        assertTrue(a1.recoveredInRun)
        val (_, ad2) = GuidedPortalSyncReducer.decideApiAuthRecovery(a1)
        assertEquals(PortalRecoveryDecision.FAIL_ALREADY_RECOVERED, ad2)
    }

    @Test
    fun manualBarActionPreservesCompletedOrConnectingStateAcrossDifferentActions() {
        val task = GuidedPortalTask.JWXT_ALL
        val completedResult = GuidedSecondClassResult(
            tone = GuidedResultTone.SUCCESS,
            headline = "教务同步完成",
            switchedAccount = false,
            sections = emptyList(),
            summaryMessage = "ok"
        )
        val resultState = GuidedSyncState(
            attemptId = 2L,
            autoTriggeredAttemptId = 2L,
            phase = GuidedSyncPhase.RESULT,
            manualWebMode = true,
            result = completedResult
        )

        val afterOtherActionFromResult = GuidedPortalSyncReducer.onManualBarAction(resultState, task, "exams")
        assertEquals(GuidedSyncPhase.RESULT, afterOtherActionFromResult.phase)
        assertEquals(2L, afterOtherActionFromResult.attemptId)
        assertEquals(completedResult, afterOtherActionFromResult.result)
        assertTrue(afterOtherActionFromResult.manualWebMode)

        val backToGuidedFromResult = GuidedPortalSyncReducer.toggleManualWebMode(afterOtherActionFromResult, showWeb = false)
        assertEquals(GuidedSyncPhase.RESULT, backToGuidedFromResult.phase)
        assertTrue(GuidedPortalSyncReducer.shouldShowOverlay(backToGuidedFromResult))

        val syncingState = GuidedPortalSyncReducer.markAutoSyncStarted(
            GuidedPortalSyncReducer.initialState(task),
            task
        )
        val afterOtherActionWhileSyncing = GuidedPortalSyncReducer.onManualBarAction(syncingState, task, "exams")
        assertEquals(GuidedSyncPhase.CONNECTING, afterOtherActionWhileSyncing.phase)
        assertEquals(2L, afterOtherActionWhileSyncing.attemptId)
        assertNull(afterOtherActionWhileSyncing.autoTriggeredAttemptId)
        assertTrue(afterOtherActionWhileSyncing.manualWebMode)

        val backToGuidedFromSyncing = GuidedPortalSyncReducer.toggleManualWebMode(afterOtherActionWhileSyncing, showWeb = false)
        assertTrue(
            GuidedPortalSyncReducer.shouldAutoTriggerSync(
                state = backToGuidedFromSyncing,
                url = "https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu.html",
                isLoading = false,
                networkErrorHost = null,
                canSync = true,
                task = task
            )
        )

        val afterSameAction = GuidedPortalSyncReducer.onManualBarAction(resultState, task, task.syncKind)
        assertEquals(GuidedSyncPhase.SYNCING, afterSameAction.phase)
        assertEquals(3L, afterSameAction.attemptId)
        assertEquals(3L, afterSameAction.autoTriggeredAttemptId)
        assertFalse(afterSameAction.manualWebMode)
    }
}
