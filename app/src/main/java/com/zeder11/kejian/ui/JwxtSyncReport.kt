package com.zeder11.kejian.ui

import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.logic.CampusLogic
import com.zeder11.kejian.logic.ScheduleLogic
import com.zeder11.kejian.sit.JwxtReadStats
import com.zeder11.kejian.sit.JwxtSection
import com.zeder11.kejian.sit.ParsedPortalSchedule
import com.zeder11.kejian.sit.PortalCourseChange
import com.zeder11.kejian.sit.SecondClassSyncStatus

/** Keep parser omissions separate from paging and database changes. A retry replaces just one row. */
internal object JwxtSyncReport {
    fun combine(previous: List<GuidedSectionRow>, fresh: List<GuidedSectionRow>, only: JwxtSection?): List<GuidedSectionRow> {
        if (only == null) return fresh
        val retry = fresh.single { it.label == only.label }
        return JwxtSection.entries.map { section ->
            if (section == only) retry else previous.find { it.label == section.label }
                ?: GuidedSectionRow(section.label, SecondClassSyncStatus.FAILED, "尚未同步，请单独重试")
        }
    }

    fun failed(section: JwxtSection, reason: String, stats: JwxtReadStats = JwxtReadStats()): GuidedSectionRow {
        val detail = if (stats.received == 0) "" else
            "返回 ${stats.received} · 解析 ${stats.parsed} · 跳过 ${stats.skipped}\n"
        val explanation = GuidedPortalSyncReducer.stripJwxtAuthPrefix(reason)
        return GuidedSectionRow(section.label, SecondClassSyncStatus.FAILED,
            detail + explanation, overview = explanation.takeIf { detail.isNotEmpty() })
    }

    fun counts(section: JwxtSection, stats: JwxtReadStats, added: Int, updated: Int, unchanged: Int,
               changes: List<CampusLogic.ExamChange> = emptyList(),
               pendingDisplay: CampusLogic.PendingExamDisplay = CampusLogic.PendingExamDisplay(),
               observedPending: List<String> = emptyList()): GuidedSectionRow {
        val duplicates = (stats.parsed - added - updated - unchanged).coerceAtLeast(0)
        val skipped = stats.skipped + duplicates
        val status = when {
            stats.incomplete || skipped > 0 || pendingDisplay.reviewTitles.isNotEmpty() -> SecondClassSyncStatus.PARTIAL
            stats.received == 0 -> SecondClassSyncStatus.EMPTY
            else -> SecondClassSyncStatus.COMPLETE
        }
        val detail = buildString {
            append(if (stats.fromDom) "网页可见" else "返回")
            append(" ${stats.received} · 解析 ${stats.parsed} · 跳过 $skipped")
            append("\n新增 $added · 更新 $updated · 未变 $unchanged")
        }
        val notes = buildString {
            when {
                stats.fromDom -> append("\n仅核对当前网页，未确认全量")
                stats.incomplete -> append("\n分页未取全或总数不一致，保留已取得的数据")
            }
            if (stats.pendingExams > 0) {
                append("\n已同步 ${added + updated + unchanged} 场，${stats.pendingExams} 场暂未公布考试时间")
            }
            if (section == JwxtSection.EXAMS && (stats.incomplete || skipped > 0)) {
                val visible = observedPending.distinct().filterNot { it in pendingDisplay.reviewTitles }
                if (visible.isNotEmpty()) {
                    append("\n本次显示待定：").append(visible.joinToString("、"))
                    append("。如本地已有同名考试，请核对时间和提醒")
                }
                append("\n待定列表沿用上次完整同步的缓存，请重新同步核对")
            }
            if (pendingDisplay.reviewTitles.isNotEmpty()) {
                append("\n待定与已排期同名，请核对教务时间和提醒。原场次及提醒已保留")
                append("\n").append(pendingDisplay.reviewTitles.joinToString("、"))
            }
            if (stats.repeatedRows > 0) append("\n${stats.repeatedRows} 条分页重复，已去重")
            if (stats.conflictingGrades > 0) append("\n${stats.conflictingGrades} 条同名成绩的课程代码冲突，未写入")
            val invalid = stats.skipped - stats.repeatedRows - stats.conflictingGrades
            if (invalid > 0) {
                val reason = if (section == JwxtSection.EXAMS) "课程名称或考试时间无法识别" else "成绩字段无法识别"
                append("\n$invalid 条$reason")
            }
            if (duplicates > 0) append("\n$duplicates 条匹配键重复，已合并")
            for (change in changes) {
                fun ExamEntity.description() = "$date $startTime–$endTime ${location.ifBlank { "地点待定" }}"
                append("\n${change.after.title}")
                if (change.possibleReschedule) append("（疑似改期，原场次已保留，请核对提醒）")
                append("\n${change.before.description()} → ${change.after.description()}")
            }
        }
        // Counts stay available on demand. Never hide incomplete data, pending times, or changed exam details.
        val received = added + updated + unchanged
        val unit = if (section == JwxtSection.EXAMS) "场" else "条"
        val overview = when {
            status == SecondClassSyncStatus.EMPTY -> "本次查询没有返回记录"
            added > 0 || updated > 0 -> listOfNotNull(
                "新增 $added $unit".takeIf { added > 0 },
                "更新 $updated $unit".takeIf { updated > 0 }
            ).joinToString(" · ")
            stats.pendingExams > 0 -> ""
            received > 0 -> "$received ${unit}无变化"
            else -> "没有可导入的记录"
        }
        return GuidedSectionRow(section.label, status, detail + notes, overview = (overview + notes).trim())
    }

    fun scheduleRead(parsed: ParsedPortalSchedule): String =
        "返回 ${parsed.receivedCount} 行 · 解析 ${(parsed.receivedCount - parsed.skippedCount).coerceAtLeast(0)} · 跳过 ${parsed.skippedCount}"

    fun scheduleSaved(parsed: ParsedPortalSchedule, message: String) = GuidedSectionRow(
        JwxtSection.SCHEDULE.label,
        if (parsed.skippedCount > 0) SecondClassSyncStatus.PARTIAL else SecondClassSyncStatus.COMPLETE,
        scheduleRead(parsed) + "\n" + message,
        overview = if (parsed.skippedCount > 0) "$message · 跳过 ${parsed.skippedCount} 行，请核对" else message
    )

    fun courseChange(change: PortalCourseChange): String {
        val old = change.before
        val next = change.after
        fun sessions(list: List<SessionEntity>) = list.map {
            val weeks = ScheduleLogic.formatWeekRanges(ScheduleLogic.effectiveWeeks(it).sorted())
            "${weeks}周 周${"一二三四五六日".getOrNull(it.weekday - 1) ?: '?'} ${it.startPeriod}–${it.endPeriod}节"
        }.sorted().joinToString("、")
        return buildString {
            append(next.name)
            fun field(label: String, before: String, after: String) {
                if (after.isNotBlank() && before.trim() != after.trim()) {
                    append("\n$label ${before.ifBlank { "未填" }} → $after")
                }
            }
            field("名称", old.name, next.name)
            field("教师", old.teacher, next.teacher)
            field("教室", old.location, next.location)
            field("代码", old.courseCode, next.courseCode)
            field("教学班", old.teachingClass, next.teachingClass)
            field("平台", old.platform, next.platform)
            if (change.newSessions.isEmpty()) {
                field("周次", "${old.startWeek}–${old.endWeek}", "${next.startWeek}–${next.endWeek}")
            }
            field("时段", sessions(change.oldSessions), sessions(change.newSessions))
        }
    }
}

internal suspend fun AppViewModel.importExamRow(
    data: Result<List<ExamEntity>>, stats: JwxtReadStats, diagnostic: String, pendingExamSnapshot: List<String>?,
    unconfirmedPendingExams: List<String>
): GuidedSectionRow {
    val section = JwxtSection.EXAMS
    val exams = data.getOrElse { return JwxtSyncReport.failed(section, it.message ?: "考试解析失败", stats) }
    val merge = importPortalExams(exams, pendingExamSnapshot).getOrElse {
        return JwxtSyncReport.failed(section, "考试写入失败，请重试", stats)
    }
    return JwxtSyncReport.counts(section, stats, merge.addedCount, merge.updatedCount, merge.unchangedCount,
        merge.changes, merge.pendingDisplay, pendingExamSnapshot ?: unconfirmedPendingExams)
        .copy(examDiagnostic = diagnostic)
}

internal suspend fun AppViewModel.importGradeRow(data: Result<List<GradeEntity>>, stats: JwxtReadStats): GuidedSectionRow {
    val section = JwxtSection.GRADES
    val grades = data.getOrElse { return JwxtSyncReport.failed(section, it.message ?: "成绩解析失败", stats) }
    if (grades.isEmpty()) return JwxtSyncReport.counts(section, stats, 0, 0, 0)
    val merge = importPortalGrades(grades).getOrElse { return JwxtSyncReport.failed(section, "成绩写入失败，请重试", stats) }
    return JwxtSyncReport.counts(section, stats, merge.addedCount, merge.updatedCount, merge.unchangedCount)
}
