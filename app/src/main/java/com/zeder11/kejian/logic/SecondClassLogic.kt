package com.zeder11.kejian.logic

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CampusActivityStatus
import com.zeder11.kejian.data.SecondClassCategory
import com.zeder11.kejian.data.SecondClassCategoryRule
import com.zeder11.kejian.data.SecondClassConfig
import com.zeder11.kejian.data.SecondClassRecordEntity
import com.zeder11.kejian.data.SecondClassRecordStatus
import com.zeder11.kejian.data.SecondClassRubric
import com.zeder11.kejian.data.SecondClassSubItemRule
import com.zeder11.kejian.data.SecondClassSummarySnapshot
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalTime

data class ActivityTimeWindow(
    val date: LocalDate,
    val start: LocalTime,
    val end: LocalTime
)

data class ValidatedActivityScheduleInput(
    val date: String?,
    val startTime: String?,
    val endTime: String?
)

data class SecondClassSubItemProgress(
    val rule: SecondClassSubItemRule,
    val schoolScaled: Int?,
    val estimatedScaled: Int,
    val floorGapScaled: Int,
    val meetsFloor: Boolean
)

data class SecondClassCategoryProgress(
    val rule: SecondClassCategoryRule,
    val schoolScaled: Int?,
    val estimatedScaled: Int,
    val certifiedRecordsScaled: Int,
    val categoryGapScaled: Int,
    val subItems: List<SecondClassSubItemProgress>,
    val unmetSubItems: List<SecondClassSubItemProgress>,
    val meetsCategory: Boolean
)

data class SecondClassDashboardState(
    val rubric: SecondClassRubric,
    val hasSchoolSummary: Boolean,
    val syncedAt: String,
    val ownerStudentId: String,
    val schoolEffectiveCreditsScaled: Int?,
    val schoolRawScoreScaled: Int?,
    val totalEstimatedScaled: Int,
    val totalTargetScaled: Int,
    val remainingTargetScaled: Int?,
    val categories: List<SecondClassCategoryProgress>,
    val allFloorGaps: List<SecondClassSubItemProgress>,
    val allRequirementsMet: Boolean
)

object SecondClassLogic {
    private val HUNDRED = BigDecimal(100)

    /** Parses a non-negative decimal credit string into fixed-point hundredths (e.g. "4.75" -> 475). */
    fun parseCreditsScaled(raw: String?): Int? {
        val cleaned = raw?.trim().orEmpty()
            .replace("学分", "")
            .replace("分", "")
            .trim()
        if (cleaned.isBlank()) return null
        val decimal = runCatching { BigDecimal(cleaned) }.getOrNull() ?: return null
        if (decimal < BigDecimal.ZERO || decimal > BigDecimal(1000)) return null
        return decimal.multiply(HUNDRED).setScale(0, RoundingMode.HALF_UP).toInt()
    }

    /** Formats fixed-point hundredths with 2 decimals, or "待同步" when absent. */
    fun formatCredits(scaled: Int?): String {
        if (scaled == null) return "待同步"
        val negative = scaled < 0
        val absValue = kotlin.math.abs(scaled)
        val whole = absValue / 100
        val frac = absValue % 100
        return "${if (negative) "-" else ""}$whole.${frac.toString().padStart(2, '0')}"
    }

    /** Formats fixed-point hundredths compactly for targets (e.g. 300 -> "3", 180 -> "1.8", 15 -> "0.15"). */
    fun formatCreditsCompact(scaled: Int): String {
        val full = formatCredits(scaled)
        return when {
            full.endsWith(".00") -> full.removeSuffix(".00")
            full.endsWith("0") -> full.dropLast(1)
            else -> full
        }
    }

    fun subItemScoreFromSummary(summary: SecondClassSummarySnapshot?, key: String): Int? {
        if (summary == null) return null
        return when (key) {
            "moral_lecture" -> summary.moralLectureScaled
            "moral_safety" -> summary.moralSafetyScaled
            "moral_volunteer" -> summary.moralVolunteerScaled
            "labor_innovation" -> summary.laborInnovationScaled
            "labor_practice" -> summary.laborPracticeScaled
            "labor_civilization" -> summary.laborCivilizationScaled
            "labor_experience" -> summary.laborExperienceScaled
            else -> null
        }
    }

    fun categoryScoreFromSummary(summary: SecondClassSummarySnapshot?, category: SecondClassCategory): Int? {
        if (summary == null) return null
        return when (category) {
            SecondClassCategory.MORAL -> summary.moralTotalScaled
            SecondClassCategory.LABOR -> summary.laborTotalScaled
            SecondClassCategory.AESTHETIC -> summary.aestheticTotalScaled
            SecondClassCategory.HEALTH -> summary.healthTotalScaled
        }
    }

    fun subItemOptionsForCategory(category: SecondClassCategory, rubric: SecondClassRubric): List<SecondClassSubItemRule> =
        rubric.categories.firstOrNull { it.category == category }?.subItems.orEmpty()

    /**
     * Evaluates dashboard progress while keeping school-certified summary fields verbatim
     * and strictly separating manual local estimates (never double-counting).
     */
    fun evaluate(
        config: SecondClassConfig,
        records: List<SecondClassRecordEntity>
    ): SecondClassDashboardState {
        val summary = config.summary
        val rubric = config.rubric
        val certifiedRecords = records.filter { it.status == SecondClassRecordStatus.CERTIFIED }
        val certifiedIds = certifiedRecords.mapTo(mutableSetOf()) { it.id }
        val estimatedRecords = records.filter {
            it.status == SecondClassRecordStatus.ESTIMATED &&
                (it.linkedRecordId.isNullOrBlank() || it.linkedRecordId !in certifiedIds)
        }

        val categories = rubric.categories.map { catRule ->
            val schoolCategoryScaled = categoryScoreFromSummary(summary, catRule.category)
            val catEstimated = estimatedRecords
                .filter { it.category == catRule.category }
                .sumOf { it.creditsScaled }
            val catCertified = certifiedRecords
                .filter { it.category == catRule.category }
                .sumOf { it.creditsScaled }

            val subItems = catRule.subItems.map { subRule ->
                val schoolSubScaled = subItemScoreFromSummary(summary, subRule.key)
                val subEstimated = estimatedRecords
                    .filter {
                        it.category == catRule.category &&
                            (it.subCategory == subRule.key || it.subCategory == subRule.label)
                    }
                    .sumOf { it.creditsScaled }
                val floorGap = when {
                    subRule.floorScaled <= 0 -> 0
                    schoolSubScaled == null -> subRule.floorScaled
                    else -> (subRule.floorScaled - schoolSubScaled).coerceAtLeast(0)
                }
                val meetsFloor = subRule.floorScaled <= 0 || (schoolSubScaled != null && schoolSubScaled >= subRule.floorScaled)
                SecondClassSubItemProgress(
                    rule = subRule,
                    schoolScaled = schoolSubScaled,
                    estimatedScaled = subEstimated,
                    floorGapScaled = floorGap,
                    meetsFloor = meetsFloor
                )
            }

            val unmetSubItems = subItems.filter { !it.meetsFloor }
            val categoryGap = if (schoolCategoryScaled == null) {
                catRule.targetScaled.coerceAtLeast(0)
            } else {
                (catRule.targetScaled - schoolCategoryScaled).coerceAtLeast(0)
            }
            val meetsCategory = schoolCategoryScaled != null &&
                schoolCategoryScaled >= catRule.targetScaled &&
                unmetSubItems.isEmpty()

            SecondClassCategoryProgress(
                rule = catRule,
                schoolScaled = schoolCategoryScaled,
                estimatedScaled = catEstimated,
                certifiedRecordsScaled = catCertified,
                categoryGapScaled = categoryGap,
                subItems = subItems,
                unmetSubItems = unmetSubItems,
                meetsCategory = meetsCategory
            )
        }

        val effectiveScaled = summary?.effectiveCreditsScaled
        val remainingTarget = effectiveScaled?.let { (rubric.totalTargetScaled - it).coerceAtLeast(0) }
        val allFloorGaps = categories.flatMap { it.unmetSubItems }
        val allRequirementsMet = effectiveScaled != null &&
            effectiveScaled >= rubric.totalTargetScaled &&
            categories.all { it.meetsCategory }

        return SecondClassDashboardState(
            rubric = rubric,
            hasSchoolSummary = summary != null,
            syncedAt = summary?.syncedAt.orEmpty(),
            ownerStudentId = summary?.ownerStudentId.orEmpty(),
            schoolEffectiveCreditsScaled = effectiveScaled,
            schoolRawScoreScaled = summary?.totalScoreScaled,
            totalEstimatedScaled = estimatedRecords.sumOf { it.creditsScaled },
            totalTargetScaled = rubric.totalTargetScaled,
            remainingTargetScaled = remainingTarget,
            categories = categories,
            allFloorGaps = allFloorGaps,
            allRequirementsMet = allRequirementsMet
        )
    }

    fun parseActivityWindow(activity: CampusActivityEntity): ActivityTimeWindow? {
        val dateStr = activity.date?.trim().orEmpty()
        val startStr = activity.startTime?.trim().orEmpty()
        val endStr = activity.endTime?.trim().orEmpty()
        if (dateStr.isBlank() || startStr.isBlank() || endStr.isBlank()) return null
        val date = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: return null
        val start = runCatching { LocalTime.parse(startStr) }.getOrNull() ?: return null
        val end = runCatching { LocalTime.parse(endStr) }.getOrNull() ?: return null
        if (!end.isAfter(start)) return null
        return ActivityTimeWindow(date = date, start = start, end = end)
    }

    fun isSchedulable(activity: CampusActivityEntity): Boolean =
        activity.showInSchedule &&
            activity.schoolStatus != CampusActivityStatus.CANCELLED &&
            parseActivityWindow(activity) != null

    internal fun isConfirmedRegistration(reviewStatus: String): Boolean =
        reviewStatus == "通过" || reviewStatus.contains("已通过") ||
            reviewStatus.contains("审核通过") || reviewStatus.contains("报名成功") || reviewStatus.contains("已报名")

    internal data class SyncedActivityUpdate(
        val activity: CampusActivityEntity,
        val timeAdded: Boolean,
        val timeChanged: Boolean
    )

    internal fun mergeSyncedActivity(
        existing: CampusActivityEntity,
        incoming: CampusActivityEntity
    ): SyncedActivityUpdate {
        fun reviewNote(note: String): String =
            note.split(" · ").firstOrNull { it.startsWith("审核：") }.orEmpty()

        val previousReview = reviewNote(existing.note)
        val mergedNote = when {
            incoming.note.isBlank() -> existing.note
            previousReview.isNotBlank() && reviewNote(incoming.note).isBlank() -> "${incoming.note} · $previousReview"
            else -> incoming.note
        }
        val previousWindow = parseActivityWindow(existing)
        val incomingWindow = parseActivityWindow(incoming)
        val timeChanged = incomingWindow != null && previousWindow != null && incomingWindow != previousWindow
        val restored = existing.schoolStatus == CampusActivityStatus.CANCELLED &&
            incoming.schoolStatus == CampusActivityStatus.REGISTERED &&
            incomingWindow != null && incoming.showInSchedule
        val nextStatus = when {
            incoming.schoolStatus == CampusActivityStatus.CANCELLED -> CampusActivityStatus.CANCELLED
            restored -> CampusActivityStatus.REGISTERED
            existing.schoolStatus == CampusActivityStatus.CANCELLED -> CampusActivityStatus.CANCELLED
            timeChanged -> CampusActivityStatus.RESCHEDULED
            incoming.schoolStatus == CampusActivityStatus.COMPLETED -> CampusActivityStatus.COMPLETED
            else -> existing.schoolStatus
        }
        val cancelled = nextStatus == CampusActivityStatus.CANCELLED
        val newlyEligible = incoming.showInSchedule && incomingWindow != null &&
            (previousWindow == null || restored || !isConfirmedRegistration(previousReview.removePrefix("审核：")))
        return SyncedActivityUpdate(
            activity = existing.copy(
                schoolEventId = existing.schoolEventId ?: incoming.schoolEventId,
                title = incoming.title,
                category = incoming.category,
                subCategory = incoming.subCategory.ifBlank { existing.subCategory },
                registeredAt = incoming.registeredAt.ifBlank { existing.registeredAt },
                date = if (incomingWindow != null) incoming.date else existing.date,
                startTime = if (incomingWindow != null) incoming.startTime else existing.startTime,
                endTime = if (incomingWindow != null) incoming.endTime else existing.endTime,
                location = incoming.location.ifBlank { existing.location },
                schoolStatus = nextStatus,
                showInSchedule = !cancelled && (existing.showInSchedule || newlyEligible),
                reminderEnabled = !cancelled && existing.reminderEnabled,
                remindEvaluate = !cancelled && existing.remindEvaluate,
                note = mergedNote
            ),
            timeAdded = incomingWindow != null && previousWindow == null,
            timeChanged = timeChanged
        )
    }

    /** Splits activities into (pendingArrangement / 待安排, scheduled / 已排期). */
    fun partitionActivities(
        activities: List<CampusActivityEntity>
    ): Pair<List<CampusActivityEntity>, List<CampusActivityEntity>> {
        val pending = mutableListOf<CampusActivityEntity>()
        val scheduled = mutableListOf<CampusActivityEntity>()
        for (activity in activities) {
            if (parseActivityWindow(activity) == null) {
                pending += activity
            } else {
                scheduled += activity
            }
        }
        return pending to scheduled
    }

    fun validateCampusActivityScheduleInput(
        dateText: String,
        startTimeText: String,
        endTimeText: String
    ): Result<ValidatedActivityScheduleInput> {
        val cleanDate = dateText.trim().ifBlank { null }
        val cleanStart = startTimeText.trim().ifBlank { null }
        val cleanEnd = endTimeText.trim().ifBlank { null }
        if (cleanDate != null) {
            runCatching { LocalDate.parse(cleanDate) }.getOrElse {
                return Result.failure(IllegalArgumentException("日期格式应为 YYYY-MM-DD，例如 2026-11-26"))
            }
        }
        val parsedStart = cleanStart?.let {
            runCatching { LocalTime.parse(it) }.getOrElse {
                return Result.failure(IllegalArgumentException("开始时间格式应为 HH:mm，例如 14:00"))
            }
        }
        val parsedEnd = cleanEnd?.let {
            runCatching { LocalTime.parse(it) }.getOrElse {
                return Result.failure(IllegalArgumentException("结束时间格式应为 HH:mm，例如 16:00"))
            }
        }
        if ((cleanDate != null || cleanStart != null || cleanEnd != null) &&
            (cleanDate == null || parsedStart == null || parsedEnd == null)
        ) {
            return Result.failure(
                IllegalArgumentException("如果要排入课表，请同时填写完整的日期、开始时间和结束时间；或全部留空先放入「待安排」")
            )
        }
        if (parsedStart != null && parsedEnd != null && !parsedEnd.isAfter(parsedStart)) {
            return Result.failure(IllegalArgumentException("结束时间必须晚于开始时间"))
        }
        return Result.success(
            ValidatedActivityScheduleInput(
                date = cleanDate,
                startTime = cleanStart,
                endTime = cleanEnd
            )
        )
    }
}
