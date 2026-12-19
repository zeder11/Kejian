package com.zeder11.kejian.logic

import com.zeder11.kejian.data.DayOverrideEntity
import com.zeder11.kejian.data.DayOverrideType
import com.zeder11.kejian.data.SemesterSettings

/** Local edit plan only. Compare the affected rows, not a stale copy of the entire calendar. */
internal class DayOverrideChange(
    val rows: List<DayOverrideEntity>,
    val original: DayOverrideEntity?,
    private val settings: SemesterSettings,
    visible: List<DayOverrideEntity>
) {
    private val dates = rows.mapTo(mutableSetOf()) { it.date }.apply { original?.let { add(it.date) } }
    private val before = visible.filter { it.date in dates }.associateBy { it.date }
    val replacements = rows.filter { it.date != original?.date && it.date in before && before[it.date] != it }
    val movedFrom = original?.date?.takeIf { day -> rows.none { it.date == day } }

    init {
        require(rows.isNotEmpty() || original != null)
        require(rows.distinctBy { it.date }.size == rows.size)
        require(rows.all { it.type != DayOverrideType.MAKEUP ||
            (it.targetWeek in 1..settings.totalWeeks && it.targetWeekday in 1..7)
        }) { "补课周次超出了本学期，请核对学期设置" }
    }

    fun checkCurrent(latest: SemesterSettings, stored: List<DayOverrideEntity>) {
        require(latest.firstWeekMonday == settings.firstWeekMonday && latest.totalWeeks == settings.totalWeeks) {
            "学期设置已变化，请重新打开调休"
        }
        require((original == null || before[original.date] == original) &&
            stored.filter { it.date in dates }.associateBy { it.date } == before) {
            "这些日期的安排已变化，请返回核对后再保存"
        }
    }
}
