package com.zeder11.kejian.logic

import com.zeder11.kejian.data.BackupCodec
import com.zeder11.kejian.data.BackupData
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.IcsScheduleExporter
import com.zeder11.kejian.data.SecondClassCategory
import com.zeder11.kejian.data.SecondClassConfig
import com.zeder11.kejian.data.SecondClassRecordEntity
import com.zeder11.kejian.data.SecondClassRecordStatus
import com.zeder11.kejian.data.SecondClassSummarySnapshot
import com.zeder11.kejian.data.SecondClassTemplateId
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import com.zeder11.kejian.data.defaultSecondClassRubric
import com.zeder11.kejian.sit.SecondClassSyncStatus
import com.zeder11.kejian.sit.SitPortalParser
import com.zeder11.kejian.ui.WeekScheduleImageExporter
import com.zeder11.kejian.ui.WeekShareSnapshot
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class SecondClassLogicTest {

    private fun summaryStudentId(vararg lines: String): String {
        val payload = buildJsonObject {
            put("routePath", "/dektxf/xfqktj")
            putJsonArray("lines") {
                lines.forEach { add(JsonPrimitive(it)) }
                add(JsonPrimitive("第二课堂得分：6.15"))
            }
        }
        return SitPortalParser.parseSecondClassSummaryJson(payload.toString()).getOrThrow().ownerStudentId
    }

    @Test
    fun summaryIdentifiesStudentInInlineOrSplitProfileHeader() {
        assertEquals(
            "2500000109",
            summaryStudentId("全选", "测试同学 2500000109", "年级：2025", "学院：示例学部", "专业：示例专业", "班级：25000001")
        )
        assertEquals(
            "2500000109",
            summaryStudentId("全选", "测试同学2500000109", "年级：2025", "学院：示例学部", "专业：示例专业", "班级：25000001")
        )
        assertEquals(
            "2500000109",
            summaryStudentId("测试同学\u200B2500000109", "年级 ： 2025", "学院 ： 示例学部")
        )
        assertEquals(
            "2500000109",
            summaryStudentId("测试同学(2500000109)", "年 级：", "2025", "学 院：", "示例学部")
        )
        assertEquals(
            "2500000109",
            summaryStudentId("测试同学", "2500000109", "年级", "2025", "专业", "示例专业")
        )
        assertEquals(
            "2500000109",
            summaryStudentId("测试同学", "(2500000109)", "学院：示例学部", "a", "b", "c", "d", "e", "f", "g", "h", "专业：示例专业")
        )
        assertEquals(
            "2500000109",
            summaryStudentId("班级", "25000001", "测试同学 2500000109", "年级：2025", "学院：示例学部", "专业：示例专业", "班级：25000001")
        )
        assertEquals(
            "2500000109",
            summaryStudentId("班级 25000001", "活动编号 202612030001", "测试同学 2500000109", "年级：2025", "学院：示例学部", "专业：示例专业")
        )
        assertEquals(
            "2500000109",
            summaryStudentId("测试同学 2500000109", "年级：2025", "学院：示例学部", "测试同学 2500000109", "年级：2025", "专业：示例专业")
        )
        assertEquals("2500000109", summaryStudentId("测试同学\u30002500000109", "学院:示例学部", "专业:示例专业"))
    }

    @Test
    fun summaryPrefersExplicitStudentLabelEvenWithOtherFieldsOrOnSeparateLines() {
        assertEquals("2500000109", summaryStudentId("姓名：测试 学号：2500000109 班级：25000001 年级：2025"))
        assertEquals("2500000109", summaryStudentId("学号：", "2500000109"))
        assertEquals(
            "2500000109",
            summaryStudentId("测试同学 2500000198", "学院：示例学部", "年级：2025", "姓名：测试；学号：2500000109")
        )
    }

    @Test
    fun summaryDoesNotUseUnrelatedNumbersOrAnUnanchoredProfileHeader() {
        val rejected = listOf(
            listOf("班级：25000001"),
            listOf("活动名称：QQ 群 000000001"),
            listOf("活动介绍：00000000001；活动编号 202612030001"),
            listOf("创建时间：20261203"),
            listOf("学号：0000000000001"),
            listOf("学号：", "0000000000001"),
            listOf("测试同学0000000000001", "年级：2025", "学院：示例学部", "专业：示例专业"),
            listOf("测试活动 2500000109", "学院：示例学部", "活动名称：示例活动"),
            listOf("测试活动 2500000109", "年级：2025", "年级：2025"),
            listOf("班级", "25000001", "年级：2025", "学院：示例学部", "专业：示例专业"),
            listOf("班级 25000001", "年级：2025", "学院：示例学部", "专业：示例专业"),
            listOf("活动编号 202612030001", "年级：2025", "学院：示例学部", "专业：示例专业"),
            listOf("测试甲 2500000109", "年级：2025", "学院：示例学部", "测试乙 2500000110", "年级：2025", "专业：示例专业"),
            listOf(
                "测试同学 2500000109",
                "学院：示例学部",
                "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k",
                "专业：示例专业"
            )
        ) + listOf("全选", "导出", "重置条件", "第二课堂学分情况").flatMap { control ->
            listOf(
                listOf(control, "2500000109", "学院：示例学部", "年级：2025"),
                listOf("$control 2500000109", "学院：示例学部", "年级：2025")
            )
        }
        for (lines in rejected) assertEquals(lines.joinToString(" / "), "", summaryStudentId(*lines.toTypedArray()))
    }

    @Test
    fun syncAddsNewlyScheduledOrApprovedActivitiesWithoutOverridingManuallyHiddenOnes() {
        val approved = CampusActivityEntity(
            id = "incoming",
            schoolEventId = "test-event",
            title = "测试活动",
            date = "2026-12-20",
            startTime = "14:00",
            endTime = "15:00",
            showInSchedule = true,
            source = "xg",
            note = "主办：测试 · 审核：审核通过"
        )
        val noTime = approved.copy(
            id = "local-event",
            date = null,
            startTime = null,
            endTime = null,
            showInSchedule = false,
            reminderEnabled = true,
            remindEvaluate = true
        )
        val scheduled = SecondClassLogic.mergeSyncedActivity(noTime, approved)
        assertTrue(scheduled.timeAdded)
        assertEquals("local-event", scheduled.activity.id)
        assertTrue(SecondClassLogic.isSchedulable(scheduled.activity))
        assertTrue(scheduled.activity.reminderEnabled)
        assertTrue(scheduled.activity.remindEvaluate)

        val pending = approved.copy(showInSchedule = false, note = "审核：待审核")
        assertTrue(SecondClassLogic.mergeSyncedActivity(pending, approved).activity.showInSchedule)
        val hidden = approved.copy(showInSchedule = false)
        assertFalse(SecondClassLogic.mergeSyncedActivity(hidden, approved).activity.showInSchedule)
        val partial = approved.copy(showInSchedule = false, note = "主办：测试更新")
        val hiddenAfterPartial = SecondClassLogic.mergeSyncedActivity(hidden, partial).activity
        assertFalse(SecondClassLogic.mergeSyncedActivity(hiddenAfterPartial, approved).activity.showInSchedule)
    }

    @Test
    fun cancelledActivityCanReturnToScheduleAfterTheSchoolRestoresRegistration() {
        val cancelled = CampusActivityEntity(
            id = "local-event",
            schoolEventId = "test-event",
            title = "测试活动",
            date = "2026-12-20",
            startTime = "14:00",
            endTime = "15:00",
            schoolStatus = CampusActivityStatus.CANCELLED,
            showInSchedule = false,
            reminderEnabled = false,
            source = "xg",
            note = "审核：已取消"
        )
        val pending = cancelled.copy(schoolStatus = CampusActivityStatus.REGISTERED, note = "审核：待审核")
        assertEquals(CampusActivityStatus.CANCELLED, SecondClassLogic.mergeSyncedActivity(cancelled, pending).activity.schoolStatus)
        val approved = pending.copy(showInSchedule = true, note = "审核：报名成功")
        val restored = SecondClassLogic.mergeSyncedActivity(cancelled, approved).activity
        assertEquals(CampusActivityStatus.REGISTERED, restored.schoolStatus)
        assertTrue(SecondClassLogic.isSchedulable(restored))
        assertFalse(restored.reminderEnabled)
    }

    @Test
    fun fixedPointParsingAndFormattingAvoidFloatDrift() {
        assertEquals(475, SecondClassLogic.parseCreditsScaled("4.75"))
        assertEquals(535, SecondClassLogic.parseCreditsScaled("5.35"))
        assertEquals(200, SecondClassLogic.parseCreditsScaled("2.0"))
        assertEquals(15, SecondClassLogic.parseCreditsScaled("0.15 分"))
        assertEquals(0, SecondClassLogic.parseCreditsScaled("0.00"))
        assertNull(SecondClassLogic.parseCreditsScaled("-0.1"))
        assertNull(SecondClassLogic.parseCreditsScaled("abc"))

        assertEquals("4.75", SecondClassLogic.formatCredits(475))
        assertEquals("2.00", SecondClassLogic.formatCredits(200))
        assertEquals("0.15", SecondClassLogic.formatCredits(15))
        assertEquals("待同步", SecondClassLogic.formatCredits(null))
        assertEquals("3", SecondClassLogic.formatCreditsCompact(300))
        assertEquals("1.8", SecondClassLogic.formatCreditsCompact(180))
        assertEquals("0.15", SecondClassLogic.formatCreditsCompact(15))
    }

    @Test
    fun realDeviceSample535vs475_displaysVerbatimAndDoesNotDoubleCountManualEstimates() {
        val rawJson = """
            {
              "routePath": "/dektxf/xfqktj",
              "pageTitle": "第二课堂学分情况",
              "studentId": "",
              "fields": {
                "第二课堂得分": "5.35",
                "讲座报告、主题教育": "0.90",
                "安全教育": "0.20",
                "志愿公益": "0.20",
                "德育合计": "1.30",
                "三创活动": "2.0",
                "社会实践": "0.10",
                "校园文明": "0.20",
                "劳动教育实践": "0.00",
                "劳育合计": "2.30",
                "美育合计": "1.00",
                "健康教育合计": "0.15",
                "学分": "4.75"
              }
            }
        """.trimIndent()

        val snapshot = SitPortalParser.parseSecondClassSummaryJson(rawJson, syncedAt = "2026-11-24T13:07:00").getOrThrow()
        assertEquals(535, snapshot.totalScoreScaled)
        assertEquals(475, snapshot.effectiveCreditsScaled)
        assertEquals(130, snapshot.moralTotalScaled)
        assertEquals(90, snapshot.moralLectureScaled)
        assertEquals(20, snapshot.moralSafetyScaled)
        assertEquals(20, snapshot.moralVolunteerScaled)
        assertEquals(230, snapshot.laborTotalScaled)
        assertEquals(200, snapshot.laborInnovationScaled)
        assertEquals(10, snapshot.laborPracticeScaled)
        assertEquals(20, snapshot.laborCivilizationScaled)
        assertEquals(0, snapshot.laborExperienceScaled)
        assertEquals(100, snapshot.aestheticTotalScaled)
        assertEquals(15, snapshot.healthTotalScaled)

        val manualEstimate = SecondClassRecordEntity(
            title = "刚参加完的学术讲座（待出分）",
            category = SecondClassCategory.MORAL,
            subCategory = "讲座报告、主题教育",
            creditsScaled = 15,
            status = SecondClassRecordStatus.ESTIMATED
        )
        val dashboard = SecondClassLogic.evaluate(
            config = SecondClassConfig(summary = snapshot),
            records = listOf(manualEstimate)
        )

        // School-certified totals stay verbatim and NEVER add manual estimates on top.
        assertEquals(475, dashboard.schoolEffectiveCreditsScaled)
        assertEquals(535, dashboard.schoolRawScoreScaled)
        assertEquals(15, dashboard.totalEstimatedScaled)
        assertEquals(325, dashboard.remainingTargetScaled)

        val moral = dashboard.categories.first { it.rule.category == SecondClassCategory.MORAL }
        assertEquals(130, moral.schoolScaled)
        assertEquals(15, moral.estimatedScaled)
        assertFalse(moral.meetsCategory)

        val aesthetic = dashboard.categories.first { it.rule.category == SecondClassCategory.AESTHETIC }
        assertTrue(aesthetic.meetsCategory)
    }

    @Test
    fun estimatesLinkedToExistingCertifiedRecordsAreExcludedAtEveryLevel() {
        val estimate = SecondClassRecordEntity(
            id = "estimate",
            title = "示例讲座",
            category = SecondClassCategory.MORAL,
            subCategory = "moral_lecture",
            creditsScaled = 15
        )
        val certified = estimate.copy(
            id = "certified",
            status = SecondClassRecordStatus.CERTIFIED,
            source = "xg"
        )
        val config = SecondClassConfig(summary = SecondClassSummarySnapshot(effectiveCreditsScaled = 15))
        val dashboard = SecondClassLogic.evaluate(
            config,
            listOf(
                certified,
                estimate.copy(linkedRecordId = certified.id),
                estimate.copy(id = "unlinked"),
                estimate.copy(id = "blank-link", linkedRecordId = " "),
                estimate.copy(id = "missing-link", linkedRecordId = "missing"),
                estimate.copy(id = "linked-to-estimate", linkedRecordId = "unlinked")
            )
        )

        assertEquals(15, dashboard.schoolEffectiveCreditsScaled)
        assertEquals(60, dashboard.totalEstimatedScaled)
        val moral = dashboard.categories.single { it.rule.category == SecondClassCategory.MORAL }
        assertEquals(15, moral.certifiedRecordsScaled)
        assertEquals(60, moral.estimatedScaled)
        assertEquals(60, moral.subItems.single { it.rule.key == "moral_lecture" }.estimatedScaled)
    }

    @Test
    fun laborTotalMetButInnovationBelowFloor_explicitlyFlagsSubItemGapOf010() {
        val snapshot = SecondClassSummarySnapshot(
            syncedAt = "2026-11-24T14:00:00",
            totalScoreScaled = 300,
            effectiveCreditsScaled = 300,
            laborTotalScaled = 300,
            laborInnovationScaled = 140,
            laborPracticeScaled = 160,
            laborCivilizationScaled = 0,
            laborExperienceScaled = 0
        )
        val dashboard = SecondClassLogic.evaluate(SecondClassConfig(summary = snapshot), emptyList())
        val labor = dashboard.categories.first { it.rule.category == SecondClassCategory.LABOR }
        assertEquals(300, labor.schoolScaled)
        assertEquals(0, labor.categoryGapScaled)
        assertFalse("劳育总分虽满 3.00，但三创不足 1.50 不能算达标", labor.meetsCategory)
        val innovation = labor.subItems.first { it.rule.key == "labor_innovation" }
        assertFalse(innovation.meetsFloor)
        assertEquals(10, innovation.floorGapScaled)
        assertEquals("0.10", SecondClassLogic.formatCredits(innovation.floorGapScaled))

        // Under 2019 flexible template (floor = 0), same score meets category.
        val flexDashboard = SecondClassLogic.evaluate(
            SecondClassConfig(
                rubric = defaultSecondClassRubric(SecondClassTemplateId.SIT_2019_FLEXIBLE),
                summary = snapshot
            ),
            emptyList()
        )
        assertTrue(flexDashboard.categories.first { it.rule.category == SecondClassCategory.LABOR }.meetsCategory)
    }

    @Test
    fun parserRejectsWrongRouteAndPreservesNullForMissingFields() {
        val wrongRoute = """{"routePath":"/apply-manage/xsrd","fields":{"学分":"4.75"}}"""
        assertTrue(SitPortalParser.parseSecondClassSummaryJson(wrongRoute).isFailure)

        val partial = """{"routePath":"/dektxf/xfqktj","fields":{"学分":"2.50"}}"""
        val parsed = SitPortalParser.parseSecondClassSummaryJson(partial).getOrThrow()
        assertEquals(250, parsed.effectiveCreditsScaled)
        assertNull(parsed.totalScoreScaled)
        assertNull(parsed.moralTotalScaled)
        assertEquals("待同步", SecondClassLogic.formatCredits(parsed.moralTotalScaled))
    }

    @Test
    fun singleDateActivityConflictRespectsOverridesAndAllowsAdjacentBoundaries() {
        val settings = SemesterSettings(firstWeekMonday = "2026-09-14", totalWeeks = 18)
        val course = CourseEntity(id = "c1", name = "高等数学")
        // Monday periods 1-2: 08:20 - 09:55 (Fengxian default)
        val session = SessionEntity(id = "s1", courseId = "c1", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = (1..16).toList())

        val monday = LocalDate.of(2026, 9, 14) // Week 1 Monday
        val overlapping = CampusActivityEntity(
            id = "a1",
            title = "开幕式",
            date = monday.toString(),
            startTime = "09:00",
            endTime = "10:30"
        )
        val conflicts = ScheduleLogic.activityConflictsOnDate(
            activity = overlapping,
            courses = listOf(course),
            sessions = listOf(session),
            settings = settings
        )
        assertEquals(1, conflicts.size)
        assertEquals("高等数学", conflicts.first().label)

        // Adjacent boundary: class ends at 09:55, activity starts at 09:55 => NOT a conflict!
        val adjacent = overlapping.copy(id = "a2", startTime = "09:55", endTime = "11:00")
        assertTrue(
            ScheduleLogic.activityConflictsOnDate(
                activity = adjacent,
                courses = listOf(course),
                sessions = listOf(session),
                settings = settings
            ).isEmpty()
        )

        // Holiday SKIP override on Monday => no class, so no conflict!
        val skipOverride = DayOverrideEntity(date = monday.toString(), type = DayOverrideType.SKIP, note = "放假")
        assertTrue(
            ScheduleLogic.activityConflictsOnDate(
                activity = overlapping,
                courses = listOf(course),
                sessions = listOf(session),
                settings = settings,
                dayOverrides = listOf(skipOverride)
            ).isEmpty()
        )

        // Per-date cancelled session => no conflict!
        val cancelledEx = SessionExceptionEntity(date = monday.toString(), sessionId = "s1", cancelled = true)
        assertTrue(
            ScheduleLogic.activityConflictsOnDate(
                activity = overlapping,
                courses = listOf(course),
                sessions = listOf(session),
                settings = settings,
                sessionExceptions = listOf(cancelledEx)
            ).isEmpty()
        )

        // Saturday MAKEUP for Week 1 Monday => detects conflict on Saturday!
        val saturday = LocalDate.of(2026, 9, 19)
        val makeupOverride = DayOverrideEntity(
            date = saturday.toString(),
            type = DayOverrideType.MAKEUP,
            targetWeek = 1,
            targetWeekday = 1
        )
        val saturdayActivity = overlapping.copy(id = "a3", date = saturday.toString())
        val makeupConflicts = ScheduleLogic.activityConflictsOnDate(
            activity = saturdayActivity,
            courses = listOf(course),
            sessions = listOf(session),
            settings = settings,
            dayOverrides = listOf(makeupOverride)
        )
        assertEquals(1, makeupConflicts.size)
        assertEquals("高等数学", makeupConflicts.first().label)
    }

    @Test
    fun backupV6LeavesSecondClassNullAndV7RoundTrips() {
        val settings = SemesterSettings(firstWeekMonday = "2026-09-14", totalWeeks = 18)
        val v6Json = BackupCodec.encode(
            BackupData(
                schemaVersion = 6,
                exportedAt = "2026-11-24T00:00:00Z",
                settings = settings,
                courses = emptyList(),
                sessions = emptyList()
            )
        )
        val decodedV6 = BackupCodec.decodeAndValidate(v6Json)
        assertEquals(6, decodedV6.schemaVersion)
        assertNull(decodedV6.secondClassConfig)
        assertNull(decodedV6.secondClassRecords)
        assertNull(decodedV6.campusActivities)

        val v7Backup = BackupData(
            schemaVersion = 7,
            exportedAt = "2026-11-24T00:00:00Z",
            settings = settings,
            courses = emptyList(),
            sessions = emptyList(),
            secondClassConfig = SecondClassConfig(
                summary = SecondClassSummarySnapshot(effectiveCreditsScaled = 475, totalScoreScaled = 535),
                syncEpoch = 2L
            ),
            secondClassRecords = listOf(
                SecondClassRecordEntity(
                    title = "志愿服务",
                    category = SecondClassCategory.MORAL,
                    creditsScaled = 20
                )
            ),
            campusActivities = listOf(
                CampusActivityEntity(
                    title = "安全讲座",
                    date = "2026-11-28",
                    startTime = "14:00",
                    endTime = "15:30",
                    schoolStatus = CampusActivityStatus.REGISTERED
                )
            )
        )
        val decodedV7 = BackupCodec.decodeAndValidate(BackupCodec.encode(v7Backup))
        assertEquals(7, decodedV7.schemaVersion)
        assertEquals(475, decodedV7.secondClassConfig?.summary?.effectiveCreditsScaled)
        assertEquals(1, decodedV7.secondClassRecords?.size)
        assertEquals(1, decodedV7.campusActivities?.size)
    }

    @Test
    fun m2_parseCertifiedRecordsKeepsSameTitleDifferentTimestampsDistinctAndReportsPartial() {
        val rawJson = """
            {
              "routePath": "/apply-manage/xsrd",
              "studentId": "",
              "status": "PARTIAL",
              "reportedTotal": 25,
              "items": [
                {
                  "项目名称": "校园文明",
                  "学分大类": "劳育",
                  "学分类别": "校园文明",
                  "活动名称": "2025-2026第二学期校园文明分",
                  "学年": "2026-2027",
                  "学期": "第一学期",
                  "学分来源": "活动",
                  "认定学分": "0.1",
                  "创建时间": "2026-09-22 08:32:49"
                },
                {
                  "项目名称": "校园文明",
                  "学分大类": "劳育",
                  "学分类别": "校园文明",
                  "活动名称": "2025-2026第二学期校园文明分",
                  "学年": "2026-2027",
                  "学期": "第一学期",
                  "学分来源": "活动",
                  "认定学分": "0.1",
                  "创建时间": "2026-10-15 09:00:00"
                }
              ]
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseSecondClassRecordsJson(rawJson).getOrThrow()
        assertEquals(SecondClassSyncStatus.PARTIAL, parsed.status)
        assertEquals(25, parsed.reportedTotal)
        assertEquals(2, parsed.records.size)
        assertTrue(parsed.records[0].schoolRecordId != parsed.records[1].schoolRecordId)
        assertEquals(SecondClassCategory.LABOR, parsed.records[0].category)
        assertEquals(10, parsed.records[0].creditsScaled)
        assertEquals(SecondClassRecordStatus.CERTIFIED, parsed.records[0].status)
    }

    @Test
    fun m2_parseAppliedActivitiesExtractsDetailTimeLocationAndHandlesPendingOrCancelled() {
        val rawJson = """
            {
              "routePath": "/apply-manage/group/xshd",
              "studentId": "",
              "status": "COMPLETE",
              "hasDetailPopup": true,
              "items": [
                {
                  "活动名称": "寒假社会实践宣讲会",
                  "主办方": "化工与能源技术学部",
                  "活动时间": "2026-11-30 18:00:00-2026-11-30 19:00:00",
                  "活动地点": "一教A105",
                  "学分大类": "德育",
                  "学分类别": "讲座报告",
                  "所属项目": "学长讲坛",
                  "审核状态": "通过",
                  "创建时间": "2026-11-24 11:52:48"
                },
                {
                  "活动名称": "待公布时间讲座",
                  "学分大类": "美育",
                  "学分类别": "校园文化活动",
                  "创建时间": "2026-11-24 12:00:00"
                },
                {
                  "活动名称": "已退报活动",
                  "学分大类": "健康教育",
                  "学分类别": "体育",
                  "审核状态": "不通过",
                  "创建时间": "2026-11-24 12:10:00"
                }
              ]
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseAppliedActivitiesJson(rawJson).getOrThrow()
        assertEquals(3, parsed.activities.size)
        assertEquals(1, parsed.detailMatchedCount)

        val detailed = parsed.activities[0]
        assertEquals("2026-11-30", detailed.date)
        assertEquals("18:00", detailed.startTime)
        assertEquals("19:00", detailed.endTime)
        assertEquals("一教A105", detailed.location)
        assertEquals(CampusActivityStatus.REGISTERED, detailed.schoolStatus)
        assertTrue(SecondClassLogic.isSchedulable(detailed))

        val pending = parsed.activities[1]
        assertNull(pending.date)
        assertFalse(SecondClassLogic.isSchedulable(pending))

        val cancelled = parsed.activities[2]
        assertEquals(CampusActivityStatus.CANCELLED, cancelled.schoolStatus)
        assertFalse(cancelled.showInSchedule)
    }

    @Test
    fun m3_campusActivityRemindersHandleBeyond7DaysRescheduleCancelAndEvaluation() {
        val now = LocalDateTime.of(2026, 11, 24, 14, 0)
        // Activity 12 days in the future (>7-day horizon) should still be scheduled as fallback
        val farActivity = CampusActivityEntity(
            id = "act-far",
            title = "两周后讲座",
            date = "2026-12-06",
            startTime = "18:00",
            endTime = "19:00",
            reminderEnabled = true,
            remindEvaluate = true
        )
        val farEvents = ScheduleLogic.upcomingCampusActivityReminderEvents(
            now = now,
            activities = listOf(farActivity),
            minutesBefore = 30,
            horizonDays = 7L
        )
        assertEquals(1, farEvents.size)
        assertEquals(CampusActivityReminderStage.BEFORE_START, farEvents.first().stage)
        assertEquals(LocalDateTime.of(2026, 12, 6, 17, 30), farEvents.first().triggerAt)

        // Activity within 7 days schedules both BEFORE_START and POST_EVALUATE (+5 min after end)
        val nearActivity = CampusActivityEntity(
            id = "act-near",
            title = "宣讲会",
            date = "2026-11-26",
            startTime = "18:00",
            endTime = "19:00",
            reminderEnabled = true,
            remindEvaluate = true
        )
        val nearEvents = ScheduleLogic.upcomingCampusActivityReminderEvents(
            now = now,
            activities = listOf(nearActivity),
            minutesBefore = 30,
            horizonDays = 7L
        )
        assertEquals(2, nearEvents.size)
        assertEquals(LocalDateTime.of(2026, 11, 26, 17, 30), nearEvents[0].triggerAt)
        assertEquals(CampusActivityReminderStage.POST_EVALUATE, nearEvents[1].stage)
        assertEquals(LocalDateTime.of(2026, 11, 26, 19, 5), nearEvents[1].triggerAt)

        // Rescheduled activity schedules only new time
        val rescheduled = nearActivity.copy(date = "2026-11-27", startTime = "15:00", endTime = "16:30")
        val rescheduledEvents = ScheduleLogic.upcomingCampusActivityReminderEvents(
            now = now,
            activities = listOf(rescheduled),
            minutesBefore = 30,
            horizonDays = 7L
        )
        assertEquals(LocalDateTime.of(2026, 11, 27, 14, 30), rescheduledEvents[0].triggerAt)
        assertEquals(LocalDateTime.of(2026, 11, 27, 16, 35), rescheduledEvents[1].triggerAt)

        // Cancelled activity schedules zero reminders
        val cancelled = rescheduled.copy(schoolStatus = CampusActivityStatus.CANCELLED)
        assertTrue(
            ScheduleLogic.upcomingCampusActivityReminderEvents(
                now = now,
                activities = listOf(cancelled),
                minutesBefore = 30,
                horizonDays = 7L
            ).isEmpty()
        )
    }

    @Test
    fun m3_icsExportPreservesStableActivityUidAcrossRescheduleAndExcludesCancelled() {
        val settings = SemesterSettings(firstWeekMonday = "2026-09-14", totalWeeks = 18)
        val original = CampusActivityEntity(
            id = "stable-act-42",
            title = "寒假社会实践宣讲会",
            category = SecondClassCategory.MORAL,
            date = "2026-11-30",
            startTime = "18:00",
            endTime = "19:00",
            location = "一教A105",
            showInSchedule = true
        )
        val cancelled = CampusActivityEntity(
            id = "cancelled-act",
            title = "已取消活动",
            date = "2026-11-30",
            startTime = "14:00",
            endTime = "15:00",
            schoolStatus = CampusActivityStatus.CANCELLED
        )
        val ics1 = IcsScheduleExporter.export(
            courses = emptyList(),
            sessions = emptyList(),
            settings = settings,
            campusActivities = listOf(original, cancelled)
        )
        assertTrue(ics1.contains("UID:kejian-activity-stable-act-42@kejian.sit"))
        assertTrue(ics1.contains("DTSTART;TZID=Asia/Shanghai:20261130T180000"))
        assertTrue(ics1.contains("LOCATION:一教A105"))
        assertFalse(ics1.contains("cancelled-act"))

        val rescheduled = original.copy(date = "2026-12-01", startTime = "19:00", endTime = "20:30")
        val ics2 = IcsScheduleExporter.export(
            courses = emptyList(),
            sessions = emptyList(),
            settings = settings,
            campusActivities = listOf(rescheduled)
        )
        assertTrue("改期后活动 UID 必须保持稳定", ics2.contains("UID:kejian-activity-stable-act-42@kejian.sit"))
        assertTrue(ics2.contains("DTSTART;TZID=Asia/Shanghai:20261201T190000"))
        assertTrue(ics2.contains("DTEND;TZID=Asia/Shanghai:20261201T203000"))
    }

    @Test
    fun parseSecondClassAllJson_combinesSummaryRecordsAndDetailedActivities() {
        val raw = """
            {
              "studentId": "",
              "summary": {
                "routePath": "/dektxf/xfqktj",
                "fields": { "第二课堂得分": "5.35", "学分": "4.75", "德育合计": "1.30" }
              },
              "records": {
                "routePath": "/apply-manage/xsrd",
                "status": "COMPLETE",
                "items": [
                  { "活动名称": "校园文明分", "学分大类": "劳育", "学分类别": "校园文明", "认定学分": "0.10", "创建时间": "2026-09-22 08:32:49" }
                ]
              },
              "activities": {
                "routePath": "/apply-manage/group/xshd",
                "status": "COMPLETE",
                "items": [
                  {
                    "活动名称": "寒假社会实践宣讲会",
                    "活动时间": "2026-11-30 18:00:00-2026-11-30 19:00:00",
                    "活动地点": "一教A105",
                    "学分大类": "德育",
                    "学分类别": "讲座报告",
                    "审核状态": "通过",
                    "创建时间": "2026-11-24 11:52:48"
                  }
                ]
              }
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseSecondClassAllJson(raw, syncedAt = "2026-11-24T15:40:00").getOrThrow()
        assertEquals(SecondClassSyncStatus.COMPLETE, parsed.summary.status)
        assertEquals(475, parsed.summary.data?.effectiveCreditsScaled)
        assertEquals(SecondClassSyncStatus.COMPLETE, parsed.records.status)
        assertEquals(1, parsed.records.data?.records?.size)
        assertEquals(SecondClassSyncStatus.COMPLETE, parsed.activities.status)
        assertEquals(1, parsed.activities.data?.activities?.size)
        assertEquals("2026-11-30", parsed.activities.data?.activities?.first()?.date)
        assertEquals("一教A105", parsed.activities.data?.activities?.first()?.location)
    }

    @Test
    fun parseSecondClassAllJson_preservesEmptyPartialAndFailedPerSectionOutcomes() {
        val raw = """
            {
              "studentId": "2510724109",
              "summary": {
                "routePath": "/dektxf/xfqktj",
                "fields": { "第二课堂得分": "5.35", "学分": "4.75" }
              },
              "records": {
                "routePath": "/apply-manage/xsrd",
                "status": "COMPLETE",
                "reportedTotal": 0,
                "items": []
              },
              "activities": {
                "routePath": "/apply-manage/group/xshd",
                "timedOut": true,
                "status": "FAILED",
                "items": []
              }
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseSecondClassAllJson(raw, syncedAt = "2026-11-24T16:30:00").getOrThrow()
        assertEquals(SecondClassSyncStatus.COMPLETE, parsed.summary.status)
        assertEquals(475, parsed.summary.data?.effectiveCreditsScaled)
        assertEquals(SecondClassSyncStatus.EMPTY, parsed.records.status)
        assertTrue(parsed.records.data?.records?.isEmpty() == true)
        assertEquals(SecondClassSyncStatus.FAILED, parsed.activities.status)
        assertNull(parsed.activities.data)
    }

    @Test
    fun appliedActivities_pendingOrMultiDayStayOffScheduleWhileConfirmedSingleDayEntersSchedule() {
        val raw = """
            {
              "routePath": "/apply-manage/group/xshd",
              "studentId": "2510724109",
              "status": "COMPLETE",
              "items": [
                {
                  "schoolEventId": "ev-pending",
                  "活动名称": "待审核讲座",
                  "活动时间": "2026-11-30 18:00:00-2026-11-30 19:00:00",
                  "活动地点": "一教A105",
                  "学分大类": "德育",
                  "审核状态": "待审核",
                  "创建时间": "2026-11-24 10:00:00"
                },
                {
                  "schoolEventId": "ev-multiday",
                  "活动名称": "跨日社会实践",
                  "活动时间": "2026-12-01 09:00:00-2026-12-03 17:00:00",
                  "活动地点": "奉贤校外",
                  "学分大类": "劳育",
                  "审核状态": "通过",
                  "创建时间": "2026-11-24 10:05:00"
                },
                {
                  "schoolEventId": "ev-ok",
                  "活动名称": "确认单日讲座",
                  "活动时间": "2026-11-30 18:00:00-2026-11-30 19:00:00",
                  "活动地点": "图信报告厅",
                  "学分大类": "德育",
                  "审核状态": "通过",
                  "创建时间": "2026-11-24 10:10:00"
                }
              ]
            }
        """.trimIndent()
        val parsed = SitPortalParser.parseAppliedActivitiesJson(raw).getOrThrow()
        assertEquals(3, parsed.activities.size)

        val pending = parsed.activities[0]
        assertEquals("2026-11-30", pending.date)
        assertFalse("待审核活动不应自动入课表", pending.showInSchedule)
        assertFalse(SecondClassLogic.isSchedulable(pending))

        val multiday = parsed.activities[1]
        assertNull("跨日活动不应压到当天", multiday.date)
        assertFalse(multiday.showInSchedule)
        assertTrue(multiday.note.contains("2026-12-01 09:00:00-2026-12-03 17:00:00"))

        val confirmed = parsed.activities[2]
        assertEquals("2026-11-30", confirmed.date)
        assertTrue(confirmed.showInSchedule)
        assertTrue(SecondClassLogic.isSchedulable(confirmed))
    }

    @Test
    fun widgetBoundaryAndWeekShareIncludeScheduledCampusActivities() {
        val monday = LocalDate.of(2026, 11, 23)
        val settings = SemesterSettings(firstWeekMonday = monday.toString(), totalWeeks = 18)
        val activity = CampusActivityEntity(
            id = "act-w1",
            title = "寒假宣讲会",
            category = SecondClassCategory.MORAL,
            date = monday.toString(),
            startTime = "18:00",
            endTime = "19:00",
            location = "一教A105",
            showInSchedule = true
        )

        val beforeStart = ScheduleLogic.nextWidgetRefreshAt(
            now = monday.atTime(17, 30),
            courses = emptyList(),
            sessions = emptyList(),
            settings = settings,
            campusActivities = listOf(activity)
        )
        assertEquals(monday.atTime(18, 0), beforeStart)

        val duringAct = ScheduleLogic.nextWidgetRefreshAt(
            now = monday.atTime(18, 15),
            courses = emptyList(),
            sessions = emptyList(),
            settings = settings,
            campusActivities = listOf(activity)
        )
        assertEquals(monday.atTime(19, 0), duringAct)

        val grid = WeekScheduleImageExporter.computeWeekGridData(
            snapshot = WeekShareSnapshot(
                title = "第 1 周课表",
                week = 1,
                totalWeeks = 18,
                monday = monday,
                settings = settings,
                courses = emptyList(),
                sessions = emptyList(),
                dayOverrides = emptyList(),
                sessionExceptions = emptyList(),
                exams = emptyList(),
                campusActivities = listOf(activity)
            ),
            includeWeekend = false
        )
        assertEquals(1, grid.weekActivities.size)
        assertTrue(grid.hasAnyTags)
    }

    @Test
    fun validateCampusActivityScheduleInput_rejectsPartialDateOrTimeCombinations() {
        val blank = SecondClassLogic.validateCampusActivityScheduleInput("", " ", "").getOrThrow()
        assertNull(blank.date)
        assertNull(blank.startTime)
        assertNull(blank.endTime)

        val dateOnly = SecondClassLogic.validateCampusActivityScheduleInput("2026-12-10", "", "")
        assertTrue(dateOnly.isFailure)
        assertTrue(dateOnly.exceptionOrNull()?.message.orEmpty().contains("同时填写完整的日期、开始时间和结束时间"))

        val timeOnly = SecondClassLogic.validateCampusActivityScheduleInput("", "14:00", "16:00")
        assertTrue(timeOnly.isFailure)

        val badOrder = SecondClassLogic.validateCampusActivityScheduleInput("2026-12-10", "16:00", "14:00")
        assertTrue(badOrder.isFailure)
        assertTrue(badOrder.exceptionOrNull()?.message.orEmpty().contains("结束时间必须晚于开始时间"))

        val badDate = SecondClassLogic.validateCampusActivityScheduleInput("2026/12/10", "14:00", "16:00")
        assertTrue(badDate.isFailure)

        val full = SecondClassLogic.validateCampusActivityScheduleInput(" 2026-12-10 ", "14:00", "16:00").getOrThrow()
        assertEquals("2026-12-10", full.date)
        assertEquals("14:00", full.startTime)
        assertEquals("16:00", full.endTime)
    }
}
