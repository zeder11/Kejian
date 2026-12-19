package com.zeder11.kejian.sit

import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.SessionEntity

data class PortalCourseChange(
    val before: CourseEntity,
    val after: CourseEntity,
    val oldSessions: List<SessionEntity> = emptyList(),
    val newSessions: List<SessionEntity> = emptyList()
)

internal enum class JwxtSection(val key: String, val label: String) {
    SCHEDULE("schedule", "教务课表"),
    EXAMS("exams", "考试安排"),
    GRADES("grades", "教务成绩")
}

/** received counts rows from accepted pages, including rows filtered as duplicates in JS. */
data class JwxtReadStats(
    val received: Int = 0,
    val parsed: Int = 0,
    val incomplete: Boolean = false,
    val fromDom: Boolean = false,
    val pendingExams: Int = 0,
    val repeatedRows: Int = 0,
    val conflictingGrades: Int = 0
) {
    val skipped get() = (received - parsed - pendingExams).coerceAtLeast(0)
}

internal data class JwxtRead<T>(
    val result: Result<List<T>>,
    val stats: JwxtReadStats,
    val examDiagnostic: String = "",
    // null leaves the last complete snapshot intact. An empty list explicitly clears it.
    val pendingExamSnapshot: List<String>? = null,
    // Visible in this result only. Partial pages must never replace the last complete cache.
    val unconfirmedPendingExams: List<String> = emptyList()
)
