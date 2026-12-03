package com.zeder11.kejian.logic

import com.zeder11.kejian.data.CampusProfile
import com.zeder11.kejian.data.CardRecordEntity
import com.zeder11.kejian.data.CardRecordType
import com.zeder11.kejian.data.ElectricityReadingEntity
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.sit.EcardFetchStatus
import com.zeder11.kejian.sit.EcardSyncSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusLogicTest {
    @Test
    fun parseScoreRejectsNonFiniteNumbers() {
        for (value in listOf("NaN", "Infinity", "-Infinity", "1e999")) {
            assertNull(value, CampusLogic.parseScoreNumeric(value))
        }
    }

    @Test
    fun electricityAnalysisUsesLatestRoomAndSkipsIntervalsEndingAtRechargeEntries() {
        val readings = listOf(
            ElectricityReadingEntity("a1", "测试宿舍A", 90.0, 54.0, "2026-11-10T08:00"),
            ElectricityReadingEntity("b1", "测试宿舍B", 300.0, 180.0, "2026-11-10T14:00"),
            ElectricityReadingEntity("a2", "测试宿舍A", 60.0, 36.0, "2026-11-11T08:00", note = "补记已缴电费"),
            ElectricityReadingEntity("b2", "测试宿舍B", 200.0, 120.0, "2026-11-11T14:00"),
            ElectricityReadingEntity("a3", "测试宿舍A", 52.0, 31.2, "2026-11-12T08:00")
        )

        val summary = CampusLogic.analyzeElectricity(readings, CampusProfile())
        assertEquals("a3", summary.latest?.id)
        assertEquals(8.0, summary.dailyKwh!!, 0.001)
        assertNull(CampusLogic.analyzeElectricity(readings.filter { it.id != "a2" && it.id != "a1" }, CampusProfile()).dailyKwh)
    }

    @Test
    fun parseScoreAndBinaryGrade_mapNumericFiveLevelAndPassFail() {
        assertEquals(92.5, CampusLogic.parseScoreNumeric("92.5")!!, 0.001)
        assertEquals(150.0, CampusLogic.parseScoreNumeric("180")!!, 0.001)
        assertEquals(95.0, CampusLogic.parseScoreNumeric("优秀")!!, 0.001)
        assertEquals(85.0, CampusLogic.parseScoreNumeric("良")!!, 0.001)
        assertEquals(75.0, CampusLogic.parseScoreNumeric("中等")!!, 0.001)
        assertEquals(65.0, CampusLogic.parseScoreNumeric("及格")!!, 0.001)
        assertEquals(0.0, CampusLogic.parseScoreNumeric("不及格")!!, 0.001)
        assertNull(CampusLogic.parseScoreNumeric("--"))

        assertTrue(CampusLogic.isBinaryPassGrade("合格"))
        assertTrue(CampusLogic.isBinaryPassGrade("通过"))
        assertTrue(CampusLogic.isBinaryPassGrade("P"))
        assertFalse(CampusLogic.isBinaryPassGrade("88"))
        assertFalse(CampusLogic.isBinaryPassGrade("良"))
    }

    @Test
    fun computeGradePoint_matchesAllFourScales() {
        // SIT official 4.0 tier
        assertEquals(4.0, CampusLogic.computeGradePoint("90", 90.0, GpaScale.SIT_4_0), 0.001)
        assertEquals(3.0, CampusLogic.computeGradePoint("89", 89.0, GpaScale.SIT_4_0), 0.001)
        assertEquals(3.0, CampusLogic.computeGradePoint("良", null, GpaScale.SIT_4_0), 0.001)
        assertEquals(2.0, CampusLogic.computeGradePoint("75", 75.0, GpaScale.SIT_4_0), 0.001)
        assertEquals(1.0, CampusLogic.computeGradePoint("60", 60.0, GpaScale.SIT_4_0), 0.001)
        assertEquals(0.0, CampusLogic.computeGradePoint("59", 59.0, GpaScale.SIT_4_0), 0.001)

        // Fine 4.0 scale
        assertEquals(3.7, CampusLogic.computeGradePoint("86", 86.0, GpaScale.FINE_4_0), 0.001)
        assertEquals(3.3, CampusLogic.computeGradePoint("83", 83.0, GpaScale.FINE_4_0), 0.001)
        assertEquals(1.5, CampusLogic.computeGradePoint("65", 65.0, GpaScale.FINE_4_0), 0.001)

        // Linear 5.0 scale
        assertEquals(4.5, CampusLogic.computeGradePoint("95", 95.0, GpaScale.LINEAR_5_0), 0.001)
        assertEquals(1.0, CampusLogic.computeGradePoint("60", 60.0, GpaScale.LINEAR_5_0), 0.001)
        assertEquals(0.0, CampusLogic.computeGradePoint("55", 55.0, GpaScale.LINEAR_5_0), 0.001)

        // Stored point preserved
        assertEquals(3.65, CampusLogic.computeGradePoint("88", 88.0, GpaScale.CUSTOM_STORED, storedPoint = 3.65), 0.001)
    }

    @Test
    fun summarizeGpa_handlesExclusionSemesterFilterAndWhatIf() {
        val grades = listOf(
            GradeEntity("g1", "高等数学", 4.0, "92", 92.0, 4.0, "2025-2026-1", includedInGpa = true),
            GradeEntity("g2", "大学英语", 2.0, "82", 82.0, 3.0, "2025-2026-1", includedInGpa = true),
            GradeEntity("g3", "军事理论", 2.0, "合格", 75.0, 2.0, "2025-2026-1", includedInGpa = false),
            GradeEntity("g4", "数据结构", 3.0, "74", 74.0, 2.0, "2025-2026-2", includedInGpa = true)
        )

        val allSummary = CampusLogic.summarizeGpa(grades, GpaScale.SIT_4_0)
        // Included credits: 4 + 2 + 3 = 9; points = 4*4 + 2*3 + 3*2 = 28 -> 28/9 = 3.11
        assertEquals(3.11, allSummary.gpa, 0.001)
        assertEquals(11.0, allSummary.totalCredits, 0.001)
        assertEquals(11.0, allSummary.passedCredits, 0.001)
        assertEquals(3, allSummary.gpaCourseCount)
        assertEquals(4, allSummary.courseCount)

        val term1 = CampusLogic.summarizeGpa(grades, GpaScale.SIT_4_0, semesterFilter = "2025-2026-1")
        // (4*4 + 2*3) / 6 = 22 / 6 = 3.67
        assertEquals(3.67, term1.gpa, 0.001)

        val simulated = CampusLogic.summarizeGpa(
            grades = grades,
            scale = GpaScale.SIT_4_0,
            hypotheticalCourse = 3.0 to 95.0
        )
        // (28 + 3*4) / 12 = 40 / 12 = 3.33
        assertEquals(3.33, simulated.gpa, 0.001)
        assertEquals(4, simulated.gpaCourseCount)
    }

    @Test
    fun summarizeGpa_handlesZeroEligibleCreditsWithoutNonFiniteValues() {
        val grades = listOf(
            GradeEntity(name = "零学分课", credit = 0.0, scoreText = "100", gradePoint = 4.0),
            GradeEntity(name = "不计入绩点", credit = 2.0, scoreText = "95", gradePoint = 4.0, includedInGpa = false)
        )

        val summary = CampusLogic.summarizeGpa(grades, GpaScale.SIT_4_0, hypotheticalCourse = 0.0 to 100.0)
        assertEquals(0.0, summary.gpa, 0.001)
        assertEquals(0, summary.gpaCourseCount)
        assertNull(summary.averageScore)
        assertEquals(2.0, summary.totalCredits, 0.001)
        assertEquals(2.0, summary.passedCredits, 0.001)
    }

    @Test
    fun analyzeElectricity_estimatesDailyRateExcludingTopUpsAndDetectsLowBalance() {
        val profile = CampusProfile(lowElectricityKwh = 20.0)
        assertNull(CampusLogic.analyzeElectricity(emptyList(), profile).latest)

        // Day 1: 50 kWh -> Day 2 (+24h): 40 kWh (-10/day) -> Top-up (+48h, +30 kWh note="校园卡充值") -> Day 4 (+72h): 60 kWh (-10/day)
        val readings = listOf(
            ElectricityReadingEntity("e1", "302", 50.0, 30.0, "2026-11-10T08:00"),
            ElectricityReadingEntity("e2", "302", 40.0, 24.0, "2026-11-11T08:00"),
            ElectricityReadingEntity("e3", "302", 70.0, 42.0, "2026-11-11T09:00", note = "校园卡充值"),
            ElectricityReadingEntity("e4", "302", 60.0, 36.0, "2026-11-12T09:00"),
            ElectricityReadingEntity("e5", "302", 18.0, 10.8, "2026-11-16T15:00")
        )
        val summary = CampusLogic.analyzeElectricity(readings, profile)
        assertEquals("e5", summary.latest?.id)
        assertTrue(summary.isLowBalance)
        // Consumed across non-topup intervals: (50-40) over 24h + (70-60) over 24h + (60-18) over 102h = 62 kWh / 150h = 9.92 kWh/day
        assertEquals(9.92, summary.dailyKwh!!, 0.01)
        // Remaining 18 / 9.92 -> floor = 1 day left
        assertEquals(1, summary.estimatedDaysLeft)
    }

    @Test
    fun summarizeCardRecords_aggregatesMonthlyAndOverallTotals() {
        val records = listOf(
            CardRecordEntity("r1", CardRecordType.EXPENSE, "一食堂", 14.5, 85.5, "2026-11-18T12:10"),
            CardRecordEntity("r2", CardRecordType.ELECTRICITY, "103402交电费", 30.0, 55.5, "2026-11-15T19:00"),
            CardRecordEntity("r3", CardRecordType.TOPUP, "支付宝充卡", 100.0, 100.0, "2026-11-01T09:00"),
            CardRecordEntity("r4", CardRecordType.EXPENSE, "超市", 20.0, 80.0, "2026-10-28T16:00")
        )

        val nov = CampusLogic.summarizeCardRecords(records, "2026-11")
        assertEquals(44.5, nov.totalExpense, 0.001)
        assertEquals(100.0, nov.totalTopUp, 0.001)
        assertEquals(30.0, nov.totalElectricity, 0.001)
        assertEquals(3, nov.recordCount)

        val all = CampusLogic.summarizeCardRecords(records)
        assertEquals(64.5, all.totalExpense, 0.001)
        assertEquals(100.0, all.totalTopUp, 0.001)
        assertEquals(4, all.recordCount)
    }

    @Test
    fun formatFengxianRoomCode_generatesExpectedRoomCodes() {
        assertEquals("103402", CampusLogic.formatFengxianRoomCode("3", "402"))
        assertEquals("103402", CampusLogic.formatFengxianRoomCode("03号楼", "402室"))
        assertEquals("1015205", CampusLogic.formatFengxianRoomCode("15", "205"))
        assertEquals("", CampusLogic.formatFengxianRoomCode("", "402"))
        assertEquals("", CampusLogic.formatFengxianRoomCode("3", ""))
    }

    @Test
    fun mergeEcardSyncProfile_keepsIndependentTimestampsAndIsolatesAccountSwitch() {
        val initial = CampusProfile(
            studentId = "2210400001",
            cardBalance = 80.0,
            cardLastUpdated = "2026-11-21T08:00",
            billsLastUpdated = "2026-11-21T08:00",
            electricityLastUpdated = "2026-11-21T08:00",
            dormRoomLabel = "3号楼402"
        )

        // 1. Only bills synced while balance & electricity failed -> balance timestamp must NOT advance
        val billsOnly = CampusLogic.mergeEcardSyncProfile(
            current = initial,
            cleanStudentId = "2210400001",
            nextBalance = null,
            uniqueNewRecordCount = 2,
            syncedAt = "2026-11-22T12:10",
            cleanRoom = "",
            syncedKwh = null,
            sections = EcardSyncSections(
                currentBills = EcardFetchStatus.COMPLETE,
                previousBills = EcardFetchStatus.COMPLETE,
                electricity = EcardFetchStatus.FAILED
            ),
            hasBoundRoomParams = true
        )
        assertFalse(billsOnly.accountSwitched)
        assertEquals(80.0, billsOnly.profile.cardBalance, 0.001)
        assertEquals("2026-11-21T08:00", billsOnly.profile.cardLastUpdated)
        assertEquals("2026-11-22T12:10", billsOnly.profile.billsLastUpdated)
        assertEquals("2026-11-21T08:00", billsOnly.profile.electricityLastUpdated)
        assertTrue(billsOnly.profile.lastSyncIncompleteHint.contains("余额未更新"))
        assertTrue(billsOnly.profile.lastSyncIncompleteHint.contains("余电未更新"))

        // 2. Full sync clears incomplete hint and advances all timestamps
        val fullSync = CampusLogic.mergeEcardSyncProfile(
            current = billsOnly.profile,
            cleanStudentId = "2210400001",
            nextBalance = 65.5,
            uniqueNewRecordCount = 0,
            syncedAt = "2026-11-22T13:00",
            cleanRoom = "",
            syncedKwh = 32.0,
            sections = EcardSyncSections(
                currentBills = EcardFetchStatus.COMPLETE,
                previousBills = EcardFetchStatus.COMPLETE,
                electricity = EcardFetchStatus.COMPLETE
            ),
            hasBoundRoomParams = true
        )
        assertEquals(65.5, fullSync.profile.cardBalance, 0.001)
        assertEquals("2026-11-22T13:00", fullSync.profile.cardLastUpdated)
        assertEquals("2026-11-22T13:00", fullSync.profile.billsLastUpdated)
        assertEquals("2026-11-22T13:00", fullSync.profile.electricityLastUpdated)
        assertEquals("", fullSync.profile.lastSyncIncompleteHint)

        // 3. Switching studentId wipes old balance, timestamps, and dorm room binding
        val switched = CampusLogic.mergeEcardSyncProfile(
            current = fullSync.profile,
            cleanStudentId = "2510724999",
            nextBalance = 42.0,
            uniqueNewRecordCount = 1,
            syncedAt = "2026-11-22T14:00",
            cleanRoom = "",
            syncedKwh = null,
            sections = EcardSyncSections(
                currentBills = EcardFetchStatus.COMPLETE,
                previousBills = EcardFetchStatus.COMPLETE,
                electricity = EcardFetchStatus.SKIPPED
            ),
            hasBoundRoomParams = false
        )
        assertTrue(switched.accountSwitched)
        assertEquals("2510724999", switched.profile.studentId)
        assertEquals(42.0, switched.profile.cardBalance, 0.001)
        assertEquals("", switched.profile.dormRoomLabel)
        assertEquals("2026-11-22T14:00", switched.profile.cardLastUpdated)
        assertEquals("", switched.profile.electricityLastUpdated)
        assertEquals("", switched.profile.lastSyncIncompleteHint)
    }
}
