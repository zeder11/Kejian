package com.zeder11.kejian.ui

import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.CourseEntity
import com.zeder11.kejian.data.CourseKind
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.GpaScale
import com.zeder11.kejian.data.GradeEntity
import com.zeder11.kejian.data.SessionEntity
import com.zeder11.kejian.data.WeekType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RootEditorsTest {
    private fun CoroutineScope.attach(store: RootEditors, draft: EditorDraft) =
        EditorActions(this, { store.close(draft) }, draft::currentInput, draft.progress)

    @Test
    fun recreatedEditorComparesWithOpeningValuesAndKeepsRemovedSessionIds() = runTest {
        val store = RootEditors()
        val initial = SessionEntity("first", "course", 3, 1, 2, WeekType.ALL, listOf(1, 3))
        val draft = CourseDraft(
            CourseEntity(id = "course", name = "示例课程"), null, CourseKind.SCHEDULED,
            listOf(initial, initial.copy(id = "second", weekday = 4)), 12, 20
        )
        store.open(draft)
        val deleted = draft.sessions.removeAt(1)
        draft.name = "修改后课程"
        draft.sessions[0] = draft.sessions[0].copy(startPeriodText = "")
        val restored = attach(store, draft)
        restored.requestDismiss()
        assertTrue(restored.confirmDiscard)
        assertSame(draft, store.active)
        assertEquals(setOf("first", "second"), draft.originalIds)
        assertEquals("", draft.sessions.single().startPeriodText)
        assertEquals("first", draft.currentInput().sessions.single().id)
        restored.keepEditing()
        draft.name = "示例课程"
        draft.sessions[0] = draft.sessions[0].copy(startPeriodText = "1")
        draft.sessions.add(deleted)
        restored.requestDismiss()
        assertNull(store.active)
    }

    @Test
    fun prefillsAndIndependentDraftsDoNotLeakIntoNextEntry() = runTest {
        val store = RootEditors()
        val slot = SessionInput("", 2, 7, 8, WeekType.ALL, "1-20")
        val course = CourseDraft(null, slot, CourseKind.SCHEDULED, emptyList(), 12, 20)
        store.open(course)
        assertEquals(listOf(slot), course.currentInput().sessions)
        attach(store, course).requestDismiss()
        assertNull(store.active)

        val exam = ExamDraft(ExamEntity("exam", "示例考试", null, "2026-12-01", "09:00", "10:00"))
        val grade = GradeDraft(GradeEntity("grade", "示例成绩", 2.5, "良", gradePoint = 3.0), GpaScale.SIT_4_0)
        val activity = ActivityDraft(CampusActivityEntity("activity", title = "示例活动"))
        exam.dateText = "2026-"
        grade.creditText = "2."
        activity.reminderEnabled = true
        for (draft in listOf(exam, grade, activity)) {
            store.open(draft)
            store.open(ExamDraft(null))
            store.close(course)
            assertSame(draft, store.active)
            assertNotEquals(draft.progress.original, draft.currentInput())
            val restored = attach(store, draft)
            restored.requestDismiss()
            assertTrue(restored.confirmDiscard)
            restored.discard()
            assertNull(store.active)
        }
        assertEquals("", ExamDraft(null).title)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun rotatingDuringWriteDoesNotUnlockOrRepeatItAndRetryKeepsDraft() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val store = RootEditors()
            val draft = ExamDraft(null)
            store.open(draft)
            draft.title = "合成考试"
            val gate = CompletableDeferred<Unit>()
            var writes = 0
            val old = launch {
                store.save(draft) {
                    writes++
                    gate.await()
                    Result.failure(IllegalArgumentException("合成写入失败"))
                }
            }
            testScheduler.runCurrent()
            old.cancel()
            val restored = attach(store, draft)
            assertTrue(restored.saving)
            restored.requestDismiss()
            assertFalse(restored.confirmDiscard)
            restored.submit(true) { error("must not resubmit") }
            assertTrue(store.save(draft) { error("must not commit twice") }.isFailure)
            gate.complete(Unit)
            testScheduler.runCurrent()
            assertEquals(1, writes)
            assertFalse(restored.saving)
            assertEquals("合成写入失败", restored.failure)
            assertEquals("合成考试", draft.title)
            assertSame(draft, store.active)
            restored.submit(true) { store.save(draft) { writes++; Result.success(Unit) } }
            testScheduler.runCurrent()
            assertEquals(2, writes)
            assertNull(store.active)
            assertTrue(store.save(draft) { error("stale edit") }.isFailure)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun confirmingAnAdjustmentOwnsTheOriginalClassUntilTheWriteFinishes() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val store = RootEditors()
            val session = SessionEntity("slot", "A", 3, 1, 2, WeekType.ALL, listOf(1))
            val a = DetailRequest(CourseEntity(id = "A", name = "合成课程甲"), session, java.time.LocalDate.of(2026, 9, 16))
            val b = a.copy(course = CourseEntity(id = "B", name = "合成课程乙"))
            assertTrue(store.changeDetail(null, a))
            val confirm = ConfirmationDraft(session, closeDetailOnSuccess = true)
            store.open(confirm)
            assertFalse(store.changeDetail(a, b))
            assertFalse(store.changeDetail(a, null))
            val gate = CompletableDeferred<Unit>()
            val uiJob = kotlinx.coroutines.Job()
            val ui = CoroutineScope(coroutineContext + uiJob).attach(store, confirm)
            var count = 0
            ui.submit(true) { store.save(confirm) { gate.await(); count++; Result.success(Unit) } }
            uiJob.cancel()
            assertTrue(confirm.progress.writing)
            assertFalse(store.changeDetail(a, b))
            assertTrue(store.save(confirm) { error("duplicate") }.isFailure)
            gate.complete(Unit)
            testScheduler.runCurrent()
            assertNull(store.detail)
            assertNull(store.active)
            assertEquals(1, count)
            assertTrue(store.changeDetail(null, b))
            assertFalse(store.changeDetail(a, null))
            assertSame(b, store.detail)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
