package com.zeder11.kejian.logic

import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import org.junit.Assert.*
import org.junit.Test

class GpaTargetTest {
    private val grades = listOf(
        GradeEntity("1", "示例甲", 4.0, "80", gradePoint = 3.0, semester = "A"),
        GradeEntity("2", "示例乙", 2.0, "90", gradePoint = 4.0, semester = "B"),
        GradeEntity("3", "示例丙", 9.0, "60", gradePoint = 1.0, semester = "A", includedInGpa = false)
    )
    private fun solve(credit: Double, target: Double, term: String = "", scale: GpaScale = GpaScale.SIT_4_0) =
        CampusLogic.gpaTarget(grades, scale, term, credit, target)

    @Test fun usesUnroundedWeightedSumAndExcludesOptedOutCourses() {
        assertEquals(3.75, solve(4.0, 3.5)!!.required, 0.0001)
        assertEquals(4.0, solve(4.0, 3.5, "A")!!.required, 0.0001)
        assertEquals(3.36, solve(3.0, 3.34)!!.required, 0.0001)
        assertEquals(0.0, solve(1.0, 1.5)!!.required, 0.0001)
    }

    @Test fun respectsScaleBoundariesAndRejectsUndefinedTargets() {
        assertFalse(solve(1.0, 3.9)!!.reachable)
        assertTrue(solve(4.0, 3.5, "A")!!.reachable)
        assertTrue(solve(4.0, 4.5, "B", GpaScale.LINEAR_5_0)!!.reachable)
        assertNull(solve(0.0, 3.0))
        assertNull(solve(Double.POSITIVE_INFINITY, 3.0))
        assertNull(solve(4.0, Double.NaN))
        assertNull(solve(4.0, 4.1))
        assertNull(solve(4.0, 3.0, scale = GpaScale.CUSTOM_STORED))
    }
}
