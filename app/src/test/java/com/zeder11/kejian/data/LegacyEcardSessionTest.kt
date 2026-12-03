package com.zeder11.kejian.data

import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyEcardSessionTest {
    @Test
    fun replacingAccountInOneSessionUpdateClearsTheOldBindingAndInvalidatesOldEpochs() {
        val oldSession = EcardSessionCache(
            accessToken = "old-fixture",
            studentId = "2000000001",
            boundRoomJson = """{"roomid":"old"}""",
            boundRoomName = "测试旧宿舍",
            roomStudentId = "2000000001",
            sessionEpoch = 7L,
            roomEpoch = 3L,
            autoSyncPaused = true
        )
        val cleared = SettingsStore.computeUpdatedEcardSession(
            current = oldSession,
            studentId = "2000000002",
            preserveRoomBinding = true,
            resetAccount = true
        )
        assertTrue(cleared.accessToken.isEmpty())
        assertTrue(cleared.boundRoomJson.isEmpty())
        assertTrue(cleared.boundRoomName.isEmpty())
        assertTrue(cleared.roomStudentId.isEmpty())
        assertTrue(cleared.autoSyncPaused)
        assertTrue(cleared.sessionEpoch > oldSession.sessionEpoch)
        assertTrue(cleared.roomEpoch > oldSession.roomEpoch)

        val replaced = SettingsStore.computeUpdatedEcardSession(
            current = oldSession,
            accessToken = "new-fixture",
            studentId = "2000000002",
            boundRoomJson = """{"roomid":"new"}""",
            boundRoomName = "测试新宿舍",
            autoSyncPaused = false,
            resetAccount = true
        )
        assertEquals("new-fixture", replaced.accessToken)
        assertEquals("2000000002", replaced.studentId)
        assertEquals("2000000002", replaced.roomStudentId)
        assertEquals("测试新宿舍", replaced.boundRoomName)
        assertFalse(replaced.autoSyncPaused)
    }

    @Test
    fun restoredOldSettingsKeepScheduleButDiscardSession() = runTest {
        val firstMonday = stringPreferencesKey("first_monday")
        val oldToken = stringPreferencesKey("ecard_access_token")
        val oldRoom = stringPreferencesKey("ecard_bound_room_json")
        val oldName = stringPreferencesKey("ecard_bound_room_name")
        val restored = preferencesOf(
            firstMonday to "2026-09-14",
            oldToken to "test-session",
            oldRoom to "{}",
            oldName to "测试宿舍"
        )
        assertTrue(ClearLegacyEcardSession.shouldMigrate(restored))
        val migrated = ClearLegacyEcardSession.migrate(restored)
        assertEquals("2026-09-14", migrated[firstMonday])
        assertFalse(ClearLegacyEcardSession.shouldMigrate(migrated))
    }

    @Test
    fun saveEcardSessionOnlyInheritsRoomBindingWhenSameOwnerConfirmed() {
        val base = EcardSessionCache(
            accessToken = "tok-a",
            boundRoomJson = """{"elcsysid":"1"}""",
            boundRoomName = "3号楼402",
            studentId = "2510724109",
            sessionEpoch = 3L
        )

        // 1. Confirmed same student replacing token with preserveRoomBinding=true keeps dorm binding and bumps epoch.
        val sameOwner = SettingsStore.computeUpdatedEcardSession(
            current = base,
            accessToken = "tok-a-renewed",
            preserveRoomBinding = true,
            studentId = "2510724109"
        )
        assertEquals("""{"elcsysid":"1"}""", sameOwner.boundRoomJson)
        assertEquals("3号楼402", sameOwner.boundRoomName)
        assertEquals("2510724109", sameOwner.studentId)
        assertEquals(4L, sameOwner.sessionEpoch)

        // 2. Unknown-owner replacement (studentId = null) EVEN WITH preserveRoomBinding=true drops studentId AND dorm binding.
        val unknownOwner = SettingsStore.computeUpdatedEcardSession(
            current = base,
            accessToken = "tok-unknown",
            preserveRoomBinding = true,
            studentId = null
        )
        assertEquals("tok-unknown", unknownOwner.accessToken)
        assertEquals("", unknownOwner.studentId)
        assertEquals("", unknownOwner.boundRoomJson)
        assertEquals("", unknownOwner.boundRoomName)
        assertEquals(4L, unknownOwner.sessionEpoch)

        // 3. Previously unknown-owner session (e.g. legacy cache or post-401 empty token/id) drops leftover dorm when new token arrives.
        val legacyUnknown = base.copy(accessToken = "", studentId = "")
        val newAfterUnknown = SettingsStore.computeUpdatedEcardSession(
            current = legacyUnknown,
            accessToken = "tok-b",
            preserveRoomBinding = true,
            studentId = "2510999999"
        )
        assertEquals("tok-b", newAfterUnknown.accessToken)
        assertEquals("2510999999", newAfterUnknown.studentId)
        assertEquals("", newAfterUnknown.boundRoomJson)
        assertEquals("", newAfterUnknown.boundRoomName)

        // 4. Explicit different owner clears old dorm binding even if accessToken omitted or updated.
        val switchedOwner = SettingsStore.computeUpdatedEcardSession(
            current = base,
            accessToken = "tok-b",
            preserveRoomBinding = true,
            studentId = "2510999999"
        )
        assertEquals("", switchedOwner.boundRoomJson)
        assertEquals("2510999999", switchedOwner.studentId)
        assertEquals(4L, switchedOwner.sessionEpoch)

        // 5. Direct sync backfilling studentId onto unchanged token keeps dorm binding without bumping epoch.
        val backfill = SettingsStore.computeUpdatedEcardSession(
            current = base.copy(studentId = ""),
            preserveRoomBinding = true,
            studentId = "2510724109"
        )
        assertEquals("tok-a", backfill.accessToken)
        assertEquals("2510724109", backfill.studentId)
        assertEquals("""{"elcsysid":"1"}""", backfill.boundRoomJson)
        assertEquals("2510724109", backfill.roomStudentId)
        assertEquals(3L, backfill.sessionEpoch)
    }

    @Test
    fun post401ExpiryKeepsSameAccountDormButDropsForDifferentOrUnknownUserAndBumpsRoomEpochOnDormChange() {
        val post401SameAccount = EcardSessionCache(
            accessToken = "",
            boundRoomJson = """{"elcsysid":"1"}""",
            boundRoomName = "3号楼402",
            studentId = "",
            sessionEpoch = 5L,
            roomStudentId = "2510724109",
            roomEpoch = 2L
        )

        // Same student re-logging in after 401 without dorm params keeps bound dorm and bumps sessionEpoch only.
        val sameStudentRelogin = SettingsStore.computeUpdatedEcardSession(
            current = post401SameAccount,
            accessToken = "tok-a-2",
            preserveRoomBinding = true,
            studentId = "2510724109"
        )
        assertEquals("""{"elcsysid":"1"}""", sameStudentRelogin.boundRoomJson)
        assertEquals("3号楼402", sameStudentRelogin.boundRoomName)
        assertEquals("2510724109", sameStudentRelogin.roomStudentId)
        assertEquals(6L, sameStudentRelogin.sessionEpoch)
        assertEquals(2L, sameStudentRelogin.roomEpoch)

        // Different student logging in after 401 drops old dorm binding and bumps roomEpoch.
        val otherStudentLogin = SettingsStore.computeUpdatedEcardSession(
            current = post401SameAccount,
            accessToken = "tok-b",
            preserveRoomBinding = true,
            studentId = "2510999999"
        )
        assertEquals("", otherStudentLogin.boundRoomJson)
        assertEquals("", otherStudentLogin.boundRoomName)
        assertEquals("", otherStudentLogin.roomStudentId)
        assertEquals(3L, otherStudentLogin.roomEpoch)

        // Unknown-owner token logging in after 401 also drops old dorm binding.
        val unknownLogin = SettingsStore.computeUpdatedEcardSession(
            current = post401SameAccount,
            accessToken = "tok-unknown",
            preserveRoomBinding = true,
            studentId = null
        )
        assertEquals("", unknownLogin.boundRoomJson)
        assertEquals("", unknownLogin.roomStudentId)
        assertEquals(3L, unknownLogin.roomEpoch)

        // Switching dorm within the same session bumps roomEpoch while keeping sessionEpoch intact.
        val switchedDorm = SettingsStore.computeUpdatedEcardSession(
            current = sameStudentRelogin,
            boundRoomJson = """{"elcsysid":"2"}""",
            boundRoomName = "5号楼108",
            preserveRoomBinding = true,
            studentId = "2510724109"
        )
        assertEquals("""{"elcsysid":"2"}""", switchedDorm.boundRoomJson)
        assertEquals("5号楼108", switchedDorm.boundRoomName)
        assertEquals("2510724109", switchedDorm.roomStudentId)
        assertEquals(6L, switchedDorm.sessionEpoch)
        assertEquals(3L, switchedDorm.roomEpoch)
    }
}
