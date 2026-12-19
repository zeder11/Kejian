package com.zeder11.kejian

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zeder11.kejian.data.BackupAppliedWithWarning
import com.zeder11.kejian.data.KeJianDatabase
import com.zeder11.kejian.data.ScheduleRepository
import kotlinx.coroutines.runBlocking
import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zeder11.kejian.data.BackupData
import com.zeder11.kejian.data.BackupImportPreview
import com.zeder11.kejian.data.BackupSecondClassRestoreMode
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.ExamEntity
import com.zeder11.kejian.data.SecondClassConfig
import com.zeder11.kejian.data.SemesterSettings
import com.zeder11.kejian.ui.BackupImportPreviewDialog
import com.zeder11.kejian.ui.WeekScheduleImageExporter
import com.zeder11.kejian.ui.WeekSharePreviewDialog
import com.zeder11.kejian.ui.WeekShareSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ShareAndBackupPreviewTest {
    @get:Rule val rule = createComposeRule()
    private val monday = LocalDate.of(2026, 9, 7)
    private val settings = SemesterSettings(monday.toString())
    private val week = WeekShareSnapshot(
        title = "示例周课表", week = 1, monday = monday, totalWeeks = 20, settings = settings,
        courses = emptyList(), sessions = emptyList(), sessionExceptions = emptyList(), dayOverrides = emptyList(),
        exams = listOf(
            ExamEntity(id = "sat", title = "周六测验", date = "2026-09-12", startTime = "09:00", endTime = "11:00")
        ),
        campusActivities = listOf(
            CampusActivityEntity(id = "sun", title = "周日活动", date = "2026-09-13", startTime = "13:00", endTime = "14:00")
        )
    )

    @Test fun committedExamFinishesRefreshEvenIfCallerLeaves() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        try {
            val caller = kotlinx.coroutines.Job()
            var refreshed = false
            val repo = ScheduleRepository(app, db.scheduleDao(), app.settingsStore) {
                caller.cancel()
                kotlinx.coroutines.yield()
                refreshed = true
            }
            assertTrue(week.exams.isNotEmpty())
            runCatching { kotlinx.coroutines.withContext(caller) { repo.importPortalExams(week.exams) } }
            assertTrue(caller.isCancelled)
            assertTrue(db.scheduleDao().getExamsOnce().isNotEmpty())
            assertTrue(refreshed)
        } finally {
            db.close()
        }
    }

    @Test fun committedRestoreIsReportedEvenWhenFollowUpFails() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<KeJianApplication>()
        val db = Room.inMemoryDatabaseBuilder(app, KeJianDatabase::class.java).build()
        var callbacks = 0
        try {
            val repo = ScheduleRepository(app, db.scheduleDao(), app.settingsStore, afterRestore = {
                callbacks++
                error("合成刷新失败")
            })
            val backup = BackupData(
                exportedAt = "2026-12-19T00:00:00Z", settings = settings, courses = emptyList(),
                sessions = emptyList(), exams = week.exams
            )
            val invalid = repo.restoreBackup(backup.copy(schemaVersion = 999))
            assertTrue(invalid.isFailure)
            assertFalse(invalid.exceptionOrNull() is BackupAppliedWithWarning)
            assertEquals(0, callbacks)
            val result = repo.restoreBackup(backup)
            assertTrue(result.exceptionOrNull() is BackupAppliedWithWarning)
            assertEquals(week.exams, db.scheduleDao().getExamsOnce())
            assertEquals(1, callbacks)
        } finally {
            db.close()
        }
    }

    @Test
    fun partialBackupKeepsLocalAndDoesNotOfferReplace() {
        val backup = BackupData(
            exportedAt = "2026-12-19T00:00:00Z", settings = settings, courses = emptyList(),
            sessions = emptyList(), secondClassConfig = SecondClassConfig()
        )
        val preview = BackupImportPreview(backup, emptyList(), localSecondClassRecordCount = 7, localCampusActivityCount = 3)
        val decisions = mutableListOf<BackupSecondClassRestoreMode>()
        rule.setContent {
            BackupImportPreviewDialog(preview, onDismiss = {}) { _, mode -> decisions.add(mode) }
        }
        rule.onNodeWithText("二课数据不完整").assertExists()
        rule.onNodeWithText("7 条二课记录", substring = true).assertExists()
        rule.onNodeWithText("3 项校园活动", substring = true).assertExists()
        rule.onNodeWithText("用备份里的第二课堂与活动替换", substring = true).assertDoesNotExist()
        rule.onNodeWithText("保留本机二课，恢复其他数据").performClick()
        rule.runOnIdle { assertEquals(listOf(BackupSecondClassRestoreMode.KEEP_LOCAL), decisions) }
    }

    @Test
    fun previewFailureDisablesPublishingUntilValidImageReturns() {
        val snapshot = mutableStateOf(week.copy(monday = LocalDate.MAX))
        rule.setContent {
            WeekSharePreviewDialog(snapshot.value, initialIncludeWeekend = false, onDismiss = {}, message = {})
        }
        rule.waitUntil(8_000) { rule.onAllNodesWithText("重新生成").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("保存 PNG").assertIsNotEnabled()
        rule.onNodeWithText("分享图片").assertIsNotEnabled()
        rule.onNodeWithText("重新生成").performClick()
        rule.runOnIdle { snapshot.value = week }
        rule.waitUntil(8_000) {
            rule.onAllNodesWithContentDescription("周课表成图预览").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("周末安排已从课表和页脚中排除").assertExists()
        rule.onNodeWithText("保存 PNG").assertIsEnabled()
        rule.onNodeWithText("分享图片").assertIsEnabled()
        rule.onNodeWithText("包含周六、周日").performClick()
        rule.waitUntil(8_000) {
            rule.onAllNodesWithContentDescription("周课表成图预览").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("导出周一至周日 7 天课表").assertExists()
        rule.onNodeWithText("周末安排已从课表和页脚中排除").assertDoesNotExist()
    }

    @Test
    fun weekendOnlyEventsLeaveNoPixelsInFiveDayExportAndFailedWritesLeaveNoFile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scratch = File(context.cacheDir, "week-preview-${UUID.randomUUID()}")
        check(scratch.mkdir())
        val isolated = object : ContextWrapper(context) {
            override fun getCacheDir(): File = scratch
        }
        val selected = File(scratch, "selected.png")
        val shareDir = File(scratch, "shared_schedules")
        val empty = WeekScheduleImageExporter.renderWeekBitmap(week.copy(exams = emptyList(), campusActivities = emptyList()), false)
        val five = WeekScheduleImageExporter.renderWeekBitmap(week, false)
        val seven = WeekScheduleImageExporter.renderWeekBitmap(week, true)
        try {
            assertTrue(empty.sameAs(five))
            assertTrue(seven.height > five.height)
            WeekScheduleImageExporter.writePngToUri(isolated, Uri.fromFile(selected), five)
            val shared = WeekScheduleImageExporter.writeShareCachePng(isolated, week, five)
            assertTrue(selected.length() > 0 && selected.readBytes().contentEquals(shared.readBytes()))
            assertTrue(shared.delete())
            assertTrue(selected.delete())
            five.recycle()
            assertTrue(runCatching { WeekScheduleImageExporter.writePngToUri(isolated, Uri.fromFile(selected), five) }.isFailure)
            assertFalse(selected.exists())
            assertTrue(runCatching { WeekScheduleImageExporter.writeShareCachePng(isolated, week, five) }.isFailure)
            assertTrue(shareDir.listFiles().orEmpty().isEmpty())
        } finally {
            empty.recycle()
            if (!five.isRecycled) five.recycle()
            seven.recycle()
            selected.delete()
            shareDir.listFiles().orEmpty().forEach { it.delete() }
            shareDir.delete()
            scratch.delete()
        }
    }
}
