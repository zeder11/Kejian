package com.zeder11.kejian.data

import java.time.LocalDate

object SampleData {
    val SIT_2026_FALL_FIRST_MONDAY: LocalDate = LocalDate.of(2026, 9, 14)

    data class Bundle(
        val settings: SemesterSettings,
        val courses: List<CourseEntity>,
        val sessions: List<SessionEntity>
    )

    fun sit2026FallOverrides(): List<DayOverrideEntity> = listOf(
        DayOverrideEntity("2026-09-20", DayOverrideType.MAKEUP, targetWeek = 4, targetWeekday = 3, targetDate = "2026-10-07", note = "国庆调休（补10月7日周三）"),
        DayOverrideEntity("2026-09-25", DayOverrideType.SKIP, note = "中秋节放假"),
        DayOverrideEntity("2026-09-26", DayOverrideType.SKIP, note = "中秋节放假"),
        DayOverrideEntity("2026-09-27", DayOverrideType.SKIP, note = "中秋节放假"),
        DayOverrideEntity("2026-10-01", DayOverrideType.SKIP, note = "国庆节放假"),
        DayOverrideEntity("2026-10-02", DayOverrideType.SKIP, note = "国庆节放假"),
        DayOverrideEntity("2026-10-03", DayOverrideType.SKIP, note = "国庆节放假"),
        DayOverrideEntity("2026-10-04", DayOverrideType.SKIP, note = "国庆节放假"),
        DayOverrideEntity("2026-10-05", DayOverrideType.SKIP, note = "国庆节放假"),
        DayOverrideEntity("2026-10-06", DayOverrideType.SKIP, note = "国庆节放假"),
        DayOverrideEntity("2026-10-07", DayOverrideType.SKIP, note = "国庆节放假"),
        DayOverrideEntity("2026-10-09", DayOverrideType.MAKEUP, targetWeek = 4, targetWeekday = 1, targetDate = "2026-10-05", note = "国庆调休（补10月5日周一）"),
        DayOverrideEntity("2026-10-10", DayOverrideType.MAKEUP, targetWeek = 4, targetWeekday = 5, targetDate = "2026-10-09", note = "国庆调休（补10月9日周五）"),
        DayOverrideEntity("2027-01-01", DayOverrideType.SKIP, note = "元旦休假")
    )

    fun create(): Bundle {
        val monday = SIT_2026_FALL_FIRST_MONDAY
        val settings = SemesterSettings(firstWeekMonday = monday.toString(), totalWeeks = 20)
        val courses = listOf(
            CourseEntity("sample-physics", "大学物理", "示例教师", "A203 · 教学楼", 0, "示例课程，可修改或清空"),
            CourseEntity("sample-chemistry", "有机化学", "示例教师", "B106 · 实验楼", 1, "示例课程，可修改或清空"),
            CourseEntity("sample-probability", "概率论", "示例教师", "C302 · 教学楼", 2, "示例课程，可修改或清空"),
            CourseEntity("sample-drawing", "工程制图", "示例教师", "制图室 2", 3, "示例课程，可修改或清空"),
            CourseEntity("sample-pe", "大学体育", "示例教师", "东区操场", 4, "示例课程，可修改或清空")
        )
        fun session(id: String, course: String, day: Int, start: Int, end: Int, weeks: List<Int>, type: WeekType = WeekType.ALL) =
            SessionEntity(id, course, day, start, end, type, weeks)
        val sessions = listOf(
            session("s-physics-1", "sample-physics", 2, 1, 2, (1..16).toList()),
            session("s-physics-2", "sample-physics", 4, 3, 4, (1..15).toList(), WeekType.ODD),
            session("s-chemistry-1", "sample-chemistry", 1, 3, 4, (1..16).toList()),
            session("s-chemistry-2", "sample-chemistry", 3, 7, 8, (3..12).toList()),
            session("s-probability-1", "sample-probability", 5, 5, 6, (1..16).toList()),
            session("s-drawing-1", "sample-drawing", 1, 7, 8, (1..12).toList()),
            session("s-pe-1", "sample-pe", 3, 3, 4, (1..16).toList())
        )
        return Bundle(settings, courses, sessions)
    }
}
