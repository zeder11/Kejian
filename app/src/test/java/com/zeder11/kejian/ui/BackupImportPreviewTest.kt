package com.zeder11.kejian.ui

import com.zeder11.kejian.data.BackupCodec
import com.zeder11.kejian.data.BackupData
import com.zeder11.kejian.data.BackupImportPreview
import com.zeder11.kejian.data.BackupSecondClassRestoreMode
import com.zeder11.kejian.data.CampusActivityEntity
import com.zeder11.kejian.data.SecondClassCategory
import com.zeder11.kejian.data.SecondClassConfig
import com.zeder11.kejian.data.SecondClassRecordEntity
import com.zeder11.kejian.data.SemesterSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupImportPreviewTest {
    private val base = BackupData(
        exportedAt = "2026-12-19T00:00:00Z",
        settings = SemesterSettings("2026-09-07"), courses = emptyList(), sessions = emptyList()
    )

    private fun preview(backup: BackupData) = BackupImportPreview(
        backup = BackupCodec.decodeAndValidate(BackupCodec.encode(backup)),
        localArchivedSemesters = emptyList(), localSecondClassRecordCount = 7,
        localCampusActivityCount = 3, localHasSecondClassSummary = true
    )

    @Test
    fun everyPartialCombinationKeepsLocalAndNamesOnlyMissingSections() {
        for (mask in 1..6) {
            val backup = base.copy(
                secondClassConfig = if (mask and 1 != 0) SecondClassConfig() else null,
                secondClassRecords = if (mask and 2 != 0) emptyList() else null,
                campusActivities = if (mask and 4 != 0) emptyList() else null
            )
            val decision = preview(backup).secondClassRestorePreview()
            assertEquals(BackupSecondClassRestoreMode.KEEP_LOCAL, decision.defaultMode)
            val warning = requireNotNull(decision.warning)
            assertEquals(backup.secondClassConfig == null, warning.contains("重置培养方案并清除本机学分汇总"))
            assertEquals(backup.secondClassRecords == null, warning.contains("7 条二课记录"))
            assertEquals(backup.campusActivities == null, warning.contains("3 项校园活动"))
        }
        val noLocal = preview(base.copy(secondClassConfig = SecondClassConfig()))
            .copy(localSecondClassRecordCount = 0, localCampusActivityCount = 0)
        assertTrue(noLocal.secondClassRestorePreview().warning.orEmpty().contains("无法确认"))
    }

    @Test
    fun olderAndCompleteBackupsKeepTheirOriginalDefaultsIncludingExplicitlyEmptyLists() {
        (1..7).forEach { version ->
            val decision = preview(base.copy(schemaVersion = version)).secondClassRestorePreview()
            assertEquals(BackupSecondClassRestoreMode.KEEP_LOCAL, decision.defaultMode)
            assertNull(decision.warning)
        }
        val empty = base.copy(
            secondClassConfig = SecondClassConfig(), secondClassRecords = emptyList(), campusActivities = emptyList()
        )
        val populated = empty.copy(
            secondClassRecords = listOf(
                SecondClassRecordEntity(id = "r", title = "合成项目", category = SecondClassCategory.MORAL, creditsScaled = 15)
            ),
            campusActivities = listOf(CampusActivityEntity(id = "a", title = "合成活动"))
        )
        listOf(empty, populated).forEach { backup ->
            val decision = preview(backup).secondClassRestorePreview()
            assertEquals(BackupSecondClassRestoreMode.REPLACE_WITH_BACKUP, decision.defaultMode)
            assertNull(decision.warning)
        }
    }
}
