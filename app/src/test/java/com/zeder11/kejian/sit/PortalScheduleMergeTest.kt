package com.zeder11.kejian.sit

import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseTodoEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.SessionExceptionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PortalScheduleMergeTest {
    @Test
    fun sameNameRoomChangeDoesNotSwapOldCourseIds() {
        val a = CourseEntity(id = "a", name = "工图", teacher = "甲", location = "101", note = "A")
        val b = CourseEntity(id = "b", name = "工图", teacher = "乙", location = "102", note = "B")
        val parsed = ParsedPortalSchedule(listOf(a.copy(id = "new-a", location = "103"), b.copy(id = "new-b")), emptyList())
        val merged = SitPortalParser.mergePortalScheduleForReplace(parsed, listOf(b, a), emptyList(), true)
        assertEquals(listOf("a", "b"), merged.scheduledCourses.map { it.id })
        assertEquals(listOf("A", "B"), merged.scheduledCourses.map { it.note })
    }

    @Test
    fun stableSectionMatchesAcrossChangesAndDifferentSectionStaysSeparate() {
        val local = CourseEntity(id = "local", name = "工图", teacher = "甲", portalSectionId = "section-1")
        val moved = local.copy(id = "new", name = "工程制图", teacher = "乙")
        val other = local.copy(id = "other", portalSectionId = "section-2")
        val matches = SitPortalParser.matchPortalCourses(listOf(other, moved), listOf(local))
        assertEquals(local, matches[moved.id])
        assertNull(matches[other.id])
    }

    @Test
    fun uncertainOldSlotsAndCoursesAreListedBeforeReplacement() {
        val first = CourseEntity(id = "first", name = "工图")
        val second = CourseEntity(id = "second", name = "工图")
        val old = SessionEntity(id = "old", courseId = first.id, weekday = 1, startPeriod = 1, endPeriod = 2, weeks = listOf(1))
        val next = old.copy(id = "new-slot", courseId = "new-course", weekday = 2)
        val pending = ParsedPortalSchedule(listOf(first.copy(id = next.courseId)), listOf(next))
        val plan = SitPortalParser.mergePortalScheduleForReplace(pending, listOf(first, second), listOf(old), true)
        val adjustment = SessionExceptionEntity(date = "2026-09-14", sessionId = old.id, cancelled = true)
        val todo = CourseTodoEntity(courseId = second.id, title = "交图", dueDate = "2026-09-18")
        val impact = SitPortalParser.portalImportImpact(plan, listOf(adjustment), listOf(todo), emptyList())
        assertEquals(setOf(first.id, second.id), impact.ambiguousCourseIds)
        assertEquals(listOf(adjustment), impact.adjustments)
        assertEquals(listOf(todo), impact.todos)
        assertNotNull(plan.scheduledCourses.single().takeIf { it.id == next.courseId })
    }
}
