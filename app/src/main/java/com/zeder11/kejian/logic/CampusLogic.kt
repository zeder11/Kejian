package com.zeder11.kejian.logic

import com.zeder11.kejian.data.CampusProfile
import com.zeder11.kejian.data.CardRecordEntity
import com.zeder11.kejian.data.CardRecordType
import com.zeder11.kejian.data.ElectricityReadingEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.sit.EcardFetchStatus
import com.zeder11.kejian.sit.EcardSyncSections
import java.time.Duration
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.floor

data class GpaSummary(
    val gpa: Double,
    val totalCredits: Double,
    val passedCredits: Double,
    val courseCount: Int,
    val gpaCourseCount: Int,
    val averageScore: Double?
)

data class ElectricitySummary(
    val latest: ElectricityReadingEntity?,
    val dailyKwh: Double?,
    val estimatedDaysLeft: Int?,
    val isLowBalance: Boolean
)

data class CardLedgerSummary(
    val monthPrefix: String,
    val totalExpense: Double,
    val totalTopUp: Double,
    val totalElectricity: Double,
    val recordCount: Int
)

object CampusLogic {
    fun parseScoreNumeric(scoreText: String): Double? {
        val trimmed = scoreText.trim()
        if (trimmed.isBlank()) return null
        trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { return it.coerceIn(0.0, 150.0) }
        return when {
            trimmed in setOf("优秀", "优", "A+", "A") -> 95.0
            trimmed in setOf("A-", "B+") -> 87.0
            trimmed in setOf("良好", "良", "B") -> 85.0
            trimmed in setOf("B-", "C+") -> 78.0
            trimmed in setOf("中等", "中", "C", "合格", "通过", "免修") -> 75.0
            trimmed in setOf("及格", "C-", "D", "P") -> 65.0
            trimmed in setOf("不及格", "不合格", "未通过", "缺考", "缓考", "作弊", "F") -> 0.0
            else -> null
        }
    }

    fun isBinaryPassGrade(scoreText: String): Boolean =
        scoreText.trim() in setOf("合格", "通过", "不合格", "未通过", "P", "F")

    fun computeGradePoint(
        scoreText: String,
        scoreNumeric: Double?,
        scale: GpaScale,
        storedPoint: Double = 0.0
    ): Double {
        if (scale == GpaScale.CUSTOM_STORED) {
            return round2(storedPoint.coerceAtLeast(0.0))
        }
        val score = scoreNumeric ?: parseScoreNumeric(scoreText) ?: return round2(storedPoint.coerceAtLeast(0.0))
        return when (scale) {
            GpaScale.SIT_4_0 -> when {
                score >= 90.0 -> 4.0
                score >= 80.0 -> 3.0
                score >= 70.0 -> 2.0
                score >= 60.0 -> 1.0
                else -> 0.0
            }
            GpaScale.FINE_4_0 -> when {
                score >= 90.0 -> 4.0
                score >= 85.0 -> 3.7
                score >= 82.0 -> 3.3
                score >= 78.0 -> 3.0
                score >= 75.0 -> 2.7
                score >= 72.0 -> 2.3
                score >= 68.0 -> 2.0
                score >= 64.0 -> 1.5
                score >= 60.0 -> 1.0
                else -> 0.0
            }
            GpaScale.LINEAR_5_0 -> {
                if (score < 60.0) 0.0 else round2(((score - 50.0) / 10.0).coerceIn(1.0, 5.0))
            }
            GpaScale.CUSTOM_STORED -> round2(storedPoint.coerceAtLeast(0.0))
        }
    }

    fun summarizeGpa(
        grades: List<GradeEntity>,
        scale: GpaScale,
        semesterFilter: String? = null,
        hypotheticalCourse: Pair<Double, Double>? = null
    ): GpaSummary {
        val filtered = if (semesterFilter.isNullOrBlank()) {
            grades
        } else {
            grades.filter { it.semester == semesterFilter }
        }

        var gpaCreditSum = 0.0
        var gpaWeightedSum = 0.0
        var totalCredits = 0.0
        var passedCredits = 0.0
        var scoreWeightedSum = 0.0
        var scoreCreditSum = 0.0
        var gpaCount = 0

        for (item in filtered) {
            totalCredits += item.credit
            val numeric = item.scoreNumeric ?: parseScoreNumeric(item.scoreText)
            val gp = computeGradePoint(item.scoreText, numeric, scale, item.gradePoint)
            val passed = (numeric != null && numeric >= 60.0) || gp > 0.0 ||
                item.scoreText.trim() in setOf("合格", "通过", "及格", "中", "中等", "良", "良好", "优", "优秀")
            if (passed) {
                passedCredits += item.credit
            }
            if (item.includedInGpa && item.credit > 0.0) {
                gpaCreditSum += item.credit
                gpaWeightedSum += item.credit * gp
                gpaCount++
                if (numeric != null) {
                    scoreWeightedSum += item.credit * numeric
                    scoreCreditSum += item.credit
                }
            }
        }

        if (hypotheticalCourse != null && hypotheticalCourse.first > 0.0) {
            val (credit, score) = hypotheticalCourse
            val effectiveScale = if (scale == GpaScale.CUSTOM_STORED) GpaScale.SIT_4_0 else scale
            val gp = computeGradePoint(score.toString(), score, effectiveScale, 0.0)
            gpaCreditSum += credit
            gpaWeightedSum += credit * gp
            scoreWeightedSum += credit * score
            scoreCreditSum += credit
            gpaCount++
        }

        val gpa = if (gpaCreditSum > 0.0) round2(gpaWeightedSum / gpaCreditSum) else 0.0
        val avgScore = if (scoreCreditSum > 0.0) round2(scoreWeightedSum / scoreCreditSum) else null
        return GpaSummary(
            gpa = gpa,
            totalCredits = round2(totalCredits),
            passedCredits = round2(passedCredits),
            courseCount = filtered.size,
            gpaCourseCount = gpaCount,
            averageScore = avgScore
        )
    }

    fun analyzeElectricity(
        readings: List<ElectricityReadingEntity>,
        profile: CampusProfile
    ): ElectricitySummary {
        if (readings.isEmpty()) {
            return ElectricitySummary(latest = null, dailyKwh = null, estimatedDaysLeft = null, isLowBalance = false)
        }
        val chronological = readings.mapNotNull { r ->
            runCatching { LocalDateTime.parse(r.recordedAt) }.getOrNull()?.let { it to r }
        }.sortedBy { it.first }
        if (chronological.isEmpty()) {
            val latest = readings.first()
            return ElectricitySummary(
                latest = latest,
                dailyKwh = null,
                estimatedDaysLeft = null,
                isLowBalance = latest.remainingKwh <= profile.lowElectricityKwh
            )
        }

        val latest = chronological.last().second
        var consumedSum = 0.0
        var hoursSum = 0.0
        val roomReadings = chronological.filter { it.second.roomLabel.trim() == latest.roomLabel.trim() }
        for (i in 1 until roomReadings.size) {
            val (tPrev, prev) = roomReadings[i - 1]
            val (tCurr, curr) = roomReadings[i]
            val deltaKwh = prev.remainingKwh - curr.remainingKwh
            val minutes = Duration.between(tPrev, tCurr).toMinutes()
            val paidElectricity = curr.note.contains("充值") || curr.note.contains("缴电费") || curr.note.contains("交电费")
            if (deltaKwh > 0.0 && minutes >= 60 && !paidElectricity) {
                consumedSum += deltaKwh
                hoursSum += minutes / 60.0
            }
        }

        val dailyKwh = if (hoursSum >= 6.0 && consumedSum > 0.0) {
            round2(consumedSum / (hoursSum / 24.0))
        } else {
            null
        }
        val daysLeft = if (dailyKwh != null && dailyKwh > 0.05) {
            floor(latest.remainingKwh / dailyKwh).toInt().coerceAtLeast(0)
        } else {
            null
        }
        val low = latest.remainingKwh <= profile.lowElectricityKwh
        return ElectricitySummary(
            latest = latest,
            dailyKwh = dailyKwh,
            estimatedDaysLeft = daysLeft,
            isLowBalance = low
        )
    }

    fun summarizeCardRecords(
        records: List<CardRecordEntity>,
        monthPrefix: String? = null
    ): CardLedgerSummary {
        val normalizedPrefix = monthPrefix?.trim().orEmpty()
        val filtered = if (normalizedPrefix.isBlank()) {
            records
        } else {
            records.filter { it.occurredAt.startsWith(normalizedPrefix) }
        }
        var expense = 0.0
        var topUp = 0.0
        var electricity = 0.0
        for (record in filtered) {
            when (record.type) {
                CardRecordType.TOPUP -> topUp += record.amount
                CardRecordType.ELECTRICITY -> {
                    electricity += record.amount
                    expense += record.amount
                }
                CardRecordType.EXPENSE -> expense += record.amount
            }
        }
        return CardLedgerSummary(
            monthPrefix = normalizedPrefix,
            totalExpense = round2(expense),
            totalTopUp = round2(topUp),
            totalElectricity = round2(electricity),
            recordCount = filtered.size
        )
    }

    fun formatFengxianRoomCode(buildingText: String, roomText: String): String {
        val building = buildingText.filter(Char::isDigit).trimStart('0')
        val room = roomText.filter(Char::isDigit)
        if (building.isBlank() || room.isBlank()) return ""
        return "10$building$room"
    }

    fun formatMoney(value: Double): String = String.format(Locale.US, "%.2f", value)

    fun formatDecimal(value: Double): String {
        val text = String.format(Locale.US, "%.2f", value)
        return text.trimEnd('0').trimEnd('.')
    }

    data class EcardProfileMergeResult(
        val profile: CampusProfile,
        val accountSwitched: Boolean
    )

    data class ManualCampusProfileResolution(
        val profile: CampusProfile,
        val clearEcardAccountData: Boolean,
        val clearEcardSession: Boolean
    )

    data class PortalExamMergeResult(
        val toUpsert: List<ExamEntity>,
        val addedCount: Int,
        val updatedCount: Int
    )

    internal fun resetEcardProfile(profile: CampusProfile, studentId: String): CampusProfile = profile.copy(
        studentId = studentId,
        cardNumber = "",
        cardBalance = 0.0,
        cardLastUpdated = "",
        billsLastUpdated = "",
        electricityLastUpdated = "",
        lastSyncIncompleteHint = "",
        dormRoomLabel = ""
    )

    fun resolveManualProfileSave(
        stored: CampusProfile,
        incoming: CampusProfile,
        sessionStudentId: String,
        sessionRoomStudentId: String
    ): ManualCampusProfileResolution {
        val cleanIncomingDorm = incoming.dormRoomLabel.trim()
        val normalized = incoming.copy(
            studentId = incoming.studentId.trim(),
            dormRoomLabel = cleanIncomingDorm,
            alipayTopUpUrl = incoming.alipayTopUpUrl.trim()
        )
        val oldId = stored.studentId.trim()
        val newId = normalized.studentId
        val sessionOwner = sessionStudentId.trim().ifBlank { sessionRoomStudentId.trim() }
        val switchedNonBlank = newId.isNotBlank() &&
            ((oldId.isNotBlank() && oldId != newId) || (sessionOwner.isNotBlank() && sessionOwner != newId))
        val clearedExisting = newId.isBlank() && (oldId.isNotBlank() || sessionOwner.isNotBlank())
        if (switchedNonBlank || clearedExisting) {
            val keptDorm = if (cleanIncomingDorm != stored.dormRoomLabel.trim()) cleanIncomingDorm else ""
            return ManualCampusProfileResolution(
                profile = resetEcardProfile(normalized, newId).copy(dormRoomLabel = keptDorm),
                clearEcardAccountData = true,
                clearEcardSession = true
            )
        }
        return ManualCampusProfileResolution(
            profile = normalized,
            clearEcardAccountData = false,
            clearEcardSession = false
        )
    }

    fun mergeEcardSyncProfile(
        current: CampusProfile,
        cleanStudentId: String,
        nextBalance: Double?,
        uniqueNewRecordCount: Int,
        syncedAt: String,
        cleanRoom: String,
        syncedKwh: Double?,
        sections: EcardSyncSections?,
        hasBoundRoomParams: Boolean = false,
        roomBindingChanged: Boolean = false,
        previousBoundRoomName: String = ""
    ): EcardProfileMergeResult {
        val accountSwitched = cleanStudentId.isNotBlank() &&
            current.studentId.isNotBlank() &&
            current.studentId != cleanStudentId
        val base = if (accountSwitched) {
            resetEcardProfile(current, cleanStudentId)
        } else {
            current
        }
        val balanceSynced = nextBalance != null
        val billsSynced = uniqueNewRecordCount > 0 || sections?.let {
            it.currentBills in setOf(EcardFetchStatus.COMPLETE, EcardFetchStatus.PARTIAL) ||
                it.previousBills in setOf(EcardFetchStatus.COMPLETE, EcardFetchStatus.PARTIAL)
        } == true
        val electricitySynced = syncedKwh != null

        val nextCardUpdated = if (balanceSynced) syncedAt else base.cardLastUpdated
        val nextBillsUpdated = if (billsSynced) syncedAt else base.billsLastUpdated
        val nextElectricityUpdated = if (electricitySynced) syncedAt else base.electricityLastUpdated

        val incompleteHint = if (sections != null) {
            val missing = buildList {
                if (!balanceSynced) add("余额未更新")
                when {
                    sections.currentBills == EcardFetchStatus.FAILED && sections.previousBills == EcardFetchStatus.FAILED ->
                        add("流水未更新")
                    sections.currentBills == EcardFetchStatus.FAILED -> add("本月流水未更新")
                    sections.currentBills == EcardFetchStatus.PARTIAL -> add("本月流水仅同步部分")
                    sections.previousBills == EcardFetchStatus.FAILED -> add("上月流水未更新")
                    sections.previousBills == EcardFetchStatus.PARTIAL -> add("上月流水仅同步部分")
                }
                if (sections.electricity == EcardFetchStatus.FAILED ||
                    (hasBoundRoomParams && sections.electricity == EcardFetchStatus.SKIPPED && !electricitySynced)
                ) {
                    add("余电未更新")
                }
            }
            missing.joinToString(" · ")
        } else {
            if (!balanceSynced && uniqueNewRecordCount > 0) "余额未更新" else ""
        }

        val currentDorm = base.dormRoomLabel.trim()
        val prevBound = previousBoundRoomName.trim()
        val resolvedDorm = if (cleanRoom.isNotBlank()) {
            if (currentDorm.isBlank() || roomBindingChanged || (prevBound.isNotBlank() && currentDorm == prevBound)) {
                cleanRoom
            } else {
                base.dormRoomLabel
            }
        } else {
            base.dormRoomLabel
        }

        val updatedProfile = base.copy(
            studentId = base.studentId.ifBlank { cleanStudentId },
            cardBalance = nextBalance ?: base.cardBalance,
            cardLastUpdated = nextCardUpdated,
            billsLastUpdated = nextBillsUpdated,
            electricityLastUpdated = nextElectricityUpdated,
            lastSyncIncompleteHint = incompleteHint,
            dormRoomLabel = resolvedDorm
        )
        return EcardProfileMergeResult(updatedProfile, accountSwitched)
    }

    fun mergePortalGrades(
        existing: List<GradeEntity>,
        imported: List<GradeEntity>
    ): List<GradeEntity> {
        fun keyOf(grade: GradeEntity): String =
            "${grade.name.trim()}|${grade.semester.trim()}|${grade.examType.trim().ifBlank { "正常考试" }}"

        val dedupedIncoming = linkedMapOf<String, GradeEntity>()
        for (item in imported) {
            dedupedIncoming[keyOf(item)] = item
        }
        val pool = existing.groupBy { keyOf(it) }
            .mapValues { ArrayDeque(it.value) }
        return dedupedIncoming.entries.map { (key, incoming) ->
            val prev = pool[key]?.removeFirstOrNull()
            if (prev != null) incoming.copy(id = prev.id, includedInGpa = prev.includedInGpa) else incoming
        }
    }

    fun mergePortalExams(
        existing: List<ExamEntity>,
        imported: List<ExamEntity>
    ): PortalExamMergeResult {
        fun keyOf(exam: ExamEntity): String =
            "${exam.title.trim()}|${exam.date.trim()}|${exam.startTime.trim()}"

        val dedupedIncoming = linkedMapOf<String, ExamEntity>()
        for (item in imported) {
            val key = keyOf(item)
            val prev = dedupedIncoming[key]
            dedupedIncoming[key] = if (prev == null) {
                item
            } else {
                prev.copy(
                    courseId = item.courseId ?: prev.courseId,
                    endTime = item.endTime.ifBlank { prev.endTime },
                    location = item.location.ifBlank { prev.location },
                    note = item.note.ifBlank { prev.note }
                )
            }
        }
        val existingByKey = existing.associateBy { keyOf(it) }
        val toUpsert = mutableListOf<ExamEntity>()
        var addedCount = 0
        var updatedCount = 0
        for ((key, incoming) in dedupedIncoming) {
            val prev = existingByKey[key]
            if (prev == null) {
                toUpsert += incoming
                addedCount++
            } else {
                val merged = prev.copy(
                    courseId = incoming.courseId ?: prev.courseId,
                    endTime = incoming.endTime.ifBlank { prev.endTime },
                    location = incoming.location.ifBlank { prev.location },
                    note = incoming.note.ifBlank { prev.note }
                )
                if (merged != prev) {
                    toUpsert += merged
                    updatedCount++
                }
            }
        }
        return PortalExamMergeResult(
            toUpsert = toUpsert,
            addedCount = addedCount,
            updatedCount = updatedCount
        )
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
}
