package com.zeder11.kejian.ui

import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.sit.EcardFetchStatus
import com.zeder11.kejian.sit.EcardSyncSections
import com.zeder11.kejian.sit.SecondClassSyncStatus
import org.junit.Assert.*
import org.junit.Test

class CampusResultPresentationTest {
    private val ok = EcardFetchStatus.COMPLETE
    private val sections = EcardSyncSections(ok, ok, ok)

    @Test
    fun discardedElectricityNeverClaimsZeroOrFullSuccess() {
        val outcome = ScheduleRepository.EcardSyncOutcome(12.0, 0, 0, electricityWriteRejected = true)
        for (reported in listOf(sections, outcome.appliedSections(sections))) {
            val summary = EcardSyncSummary(outcome, reported)
            val guided = GuidedPortalSyncReducer.buildEcardGuidedResult(summary)
            assertEquals(GuidedResultTone.PARTIAL, guided.tone)
            assertEquals(SecondClassSyncStatus.FAILED, guided.sections.last().status)
            assertTrue(guided.sections.last().detail.contains("绑定已变更"))
            assertTrue(summary.message().contains("绑定已变更"))
            assertFalse(summary.message().contains("0 度"))
        }
    }

    @Test
    fun zeroIsRealDataButAMissingReadingIsNot() {
        val outcome = ScheduleRepository.EcardSyncOutcome(0.0, 0, 0, syncedElectricityKwh = 0.0)
        val valid = EcardSyncSummary(outcome, sections)
        val missing = EcardSyncSummary(outcome.copy(syncedElectricityKwh = null), sections)
        assertEquals(GuidedResultTone.SUCCESS, GuidedPortalSyncReducer.buildEcardGuidedResult(valid).tone)
        assertTrue(valid.message().contains("余电 0 度"))
        assertEquals(GuidedResultTone.PARTIAL, GuidedPortalSyncReducer.buildEcardGuidedResult(missing).tone)
        assertTrue(missing.message().contains("未更新"))
    }
}
