package com.zeder11.kejian.data

import com.zeder11.kejian.logic.SecondClassLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SecondClassRecordDeletionTest {
    @Test
    fun deletingCertifiedRecordUnlinksEveryDependentAndMakesEstimatesAvailableAgain() {
        val deleted = SecondClassRecordEntity(
            id = "deleted",
            linkedRecordId = "deleted",
            title = "示例讲座",
            category = SecondClassCategory.MORAL,
            creditsScaled = 15,
            status = SecondClassRecordStatus.CERTIFIED
        )
        val remainingCertified = deleted.copy(id = "retained", linkedRecordId = null)
        val first = deleted.copy(id = "first-estimate", status = SecondClassRecordStatus.ESTIMATED)
        val second = first.copy(id = "second-estimate", creditsScaled = 20)
        val unrelated = first.copy(id = "unrelated", linkedRecordId = remainingCertified.id)
        val before = listOf(deleted, remainingCertified, first, second, unrelated)
        assertEquals(0, SecondClassLogic.evaluate(SecondClassConfig(), before).totalEstimatedScaled)

        val updates = secondClassRecordsToUnlink(before, deleted.id).associateBy { it.id }
        assertEquals(setOf(first.id, second.id), updates.keys)
        assertEquals(first.copy(linkedRecordId = null), updates[first.id])
        assertEquals(second.copy(linkedRecordId = null), updates[second.id])

        val after = before.filter { it.id != deleted.id }.map { updates[it.id] ?: it }
        assertNull(after.single { it.id == first.id }.linkedRecordId)
        assertEquals(remainingCertified.id, after.single { it.id == unrelated.id }.linkedRecordId)
        assertEquals(35, SecondClassLogic.evaluate(SecondClassConfig(), after).totalEstimatedScaled)
    }
}
