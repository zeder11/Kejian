package com.zeder11.kejian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {
    @Test
    fun updatesAreEnabledOnlyForBuildsWithoutTheEcardKey() {
        assertTrue(AppUpdateChecker.isEnabledForBuild(hasEcardKey = false))
        assertFalse(AppUpdateChecker.isEnabledForBuild(hasEcardKey = true))
    }

    @Test
    fun comparesNumericSegmentsAndFillsMissingSegmentsWithZero() {
        assertTrue(AppUpdateChecker.isNewerVersion("0.7.5", "0.7.4"))
        assertTrue(AppUpdateChecker.isNewerVersion("0.6.2.1", "0.6.2"))
        assertTrue(AppUpdateChecker.isNewerVersion("0.7.10", "0.7.9"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.7.4", "0.7.5"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.7.4.0", "0.7.4"))
        assertFalse(AppUpdateChecker.isNewerVersion("  V0.7.4  ", "0.7.4"))
    }

    @Test
    fun comparesStableAndPrereleaseVersions() {
        assertTrue(AppUpdateChecker.isNewerVersion("0.7.5", "0.7.5-beta1"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.7.5-beta1", "0.7.5"))
        assertTrue(AppUpdateChecker.isNewerVersion("0.7.5-beta10", "0.7.5-beta2"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.7.5-beta2", "0.7.5-beta10"))
        assertTrue(AppUpdateChecker.isNewerVersion("0.7.6-beta1", "0.7.5"))
        assertFalse(AppUpdateChecker.isNewerVersion("0.7.5-BETA1", "0.7.5-beta1"))
    }

    @Test
    fun invalidVersionsAreNeverNewer() {
        listOf("", "latest", "0..7", "0.7.-1", "0.7.5-", "999999999999999.1").forEach { invalid ->
            assertFalse(AppUpdateChecker.isNewerVersion(invalid, "0.7.4"))
            assertFalse(AppUpdateChecker.isNewerVersion("0.7.5", invalid))
        }
    }

    @Test
    fun parsesStableReleaseAndPrefersNamedApk() {
        val info = parseAvailable(
            """
            {
              "tag_name": " V0.7.5 ", "name": "课间 0.7.5", "body": "更新说明",
              "html_url": "https://github.com/zeder11/Kejian/releases/tag/v0.7.5",
              "published_at": "2026-11-27T10:00:00Z",
              "assets": [
                {"name":"KeJian-debug.apk","browser_download_url":"https://example.com/debug.apk"},
                {"name":"app-release.apk","browser_download_url":"https://example.com/release.apk"},
                {"name":"KeJian-0.7.5.apk","browser_download_url":"https://example.com/kejian.apk"}
              ],
              "unexpected_field": 12
            }
            """
        )
        assertEquals("0.7.5", info.versionName)
        assertEquals("课间 0.7.5", info.title)
        assertEquals("更新说明", info.releaseNotes)
        assertEquals("2026-11-27T10:00:00Z", info.publishedAt)
        assertEquals("https://github.com/zeder11/Kejian/releases/tag/v0.7.5", info.releasePageUrl)
        assertEquals("https://example.com/kejian.apk", info.apkDownloadUrl)
    }

    @Test
    fun releasePageWorksWithoutAnApk() {
        val info = parseAvailable("""{"tag_name":"v0.7.5","html_url":"https://example.com/release"}""")
        assertEquals("https://example.com/release", info.releasePageUrl)
        assertNull(info.apkDownloadUrl)
        assertEquals("v0.7.5", info.title)
    }

    @Test
    fun ignoresDraftsPrereleasesAndCurrentReleases() {
        listOf(
            """{"tag_name":"v0.7.5","draft":true}""",
            """{"tag_name":"v0.7.5-beta1","prerelease":true}""",
            """{"tag_name":"v0.7.4"}""",
            """{"tag_name":"v0.7.3"}"""
        ).forEach { payload ->
            assertEquals(UpdateCheckOutcome.UpToDate, AppUpdateChecker.parseLatestReleaseJson(payload, "0.7.4"))
        }
    }

    @Test
    fun rejectsInvalidReleaseMetadata() {
        listOf("{}", """{"tag_name":" "}""", """{"tag_name":"latest"}""", "{", "[]").forEach { invalid ->
            assertTrue(AppUpdateChecker.parseLatestReleaseJson(invalid, "0.7.4") is UpdateCheckOutcome.Error)
        }
    }

    @Test
    fun rejectsInsecureOrMalformedUrlsAndFallsBackToHttpsPage() {
        val info = parseAvailable(
            """
            {
              "tag_name":"v0.7.5", "html_url":"http://example.com/release",
              "assets":[
                {"name":"KeJian-0.7.5.apk","browser_download_url":"http://example.com/kejian.apk"},
                {"name":"other.apk","browser_download_url":"https:///other.apk"}
              ]
            }
            """
        )
        assertNull(info.apkDownloadUrl)
        assertEquals(AppUpdateChecker.GITHUB_RELEASES_PAGE, info.releasePageUrl)
    }

    @Test
    fun selectsNextValidHttpsAssetWhenPreferredDownloadIsInsecure() {
        val info = parseAvailable(
            """
            {
              "tag_name":"v0.7.5",
              "assets":[
                {"name":"KeJian-0.7.5.apk","browser_download_url":"http://example.com/kejian.apk"},
                {"name":"app-release.apk","browser_download_url":"https://example.com/release.apk"}
              ]
            }
            """
        )
        assertEquals("https://example.com/release.apk", info.apkDownloadUrl)
    }

    @Test
    fun throttlesAutomaticChecksFor24HoursAndHandlesClockChanges() {
        val day = 24L * 60 * 60 * 1_000
        val lastCheck = day * 2
        assertFalse(shouldAutoCheckUpdate(false, 0L, lastCheck))
        assertTrue(shouldAutoCheckUpdate(true, 0L, lastCheck))
        assertFalse(shouldAutoCheckUpdate(true, lastCheck, lastCheck + day - 1))
        assertTrue(shouldAutoCheckUpdate(true, lastCheck, lastCheck + day))
        assertTrue(shouldAutoCheckUpdate(true, lastCheck, lastCheck - 1))
        assertFalse(shouldAutoCheckUpdate(true, lastCheck, 0L))
    }

    @Test
    fun ignoredVersionSuppressesOnlyAutomaticPromptsForThatVersion() {
        assertFalse(AppUpdateChecker.shouldPromptForUpdate("0.7.5", " v0.7.5 ", manual = false))
        assertTrue(AppUpdateChecker.shouldPromptForUpdate("0.7.5", "0.7.5", manual = true))
        assertTrue(AppUpdateChecker.shouldPromptForUpdate("0.7.6", "0.7.5", manual = false))
        assertTrue(AppUpdateChecker.shouldPromptForUpdate("0.7.5", "", manual = false))
    }

    private fun parseAvailable(raw: String): AppUpdateInfo {
        val outcome = AppUpdateChecker.parseLatestReleaseJson(raw, "0.7.4")
        return (outcome as UpdateCheckOutcome.UpdateAvailable).info
    }
}
