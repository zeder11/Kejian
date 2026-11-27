package com.zeder11.kejian.sit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortalSyncOriginTest {
    @Test
    fun originsMatchTheSelectedServiceAndRequireHttps() {
        assertEquals(PortalSyncOrigin.forKind("schedule"), PortalSyncOrigin.of("https://jwxt.sit.edu.cn/jwglxt"))
        assertEquals(PortalSyncOrigin.forKind("ecard_auto"), PortalSyncOrigin.of("https://ecard.sit.edu.cn:443/epeortal/"))
        assertEquals(PortalSyncOrigin.forKind("second_class_summary"), PortalSyncOrigin.of("https://xg.sit.edu.cn/dektxf/xfqktj"))
        assertNotEquals(PortalSyncOrigin.forKind("ecard"), PortalSyncOrigin.forKind("grades"))
        assertNotEquals(PortalSyncOrigin.forKind("second_class_summary"), PortalSyncOrigin.forKind("schedule"))
        assertNull(PortalSyncOrigin.of("http://jwxt.sit.edu.cn/"))
        assertNull(PortalSyncOrigin.of("http://xg.sit.edu.cn/dektxf/xfqktj"))
        assertNull(PortalSyncOrigin.of("https://jwxt.sit.edu.cn:8443/"))
        assertNull(PortalSyncOrigin.of("https://xg.sit.edu.cn:8443/dektxf/xfqktj"))
        assertNull(PortalSyncOrigin.of("https://jwxt.sit.edu.cn.example.test/"))
        assertNull(PortalSyncOrigin.of("https://xg.sit.edu.cn.example.test/dektxf/xfqktj"))
        assertNull(PortalSyncOrigin.of("https://my.sit.edu.cn/"))
    }

    @Test
    fun xgSecondClassSummaryRequiresExactHttpsOriginAndRoutePath() {
        assertTrue(
            PortalSyncOrigin.isXgSecondClassSummaryPage(
                "https://xg.sit.edu.cn/dektxf/xfqktj?fwid=1FB1007C735D4516E06590EA73144BDF&redirect=%2F"
            )
        )
        assertFalse(PortalSyncOrigin.isXgSecondClassSummaryPage("https://xg.sit.edu.cn/apply-manage/xsrd?fwid=1FB1007C735D4516E06590EA73144BDF"))
        assertFalse(PortalSyncOrigin.isXgSecondClassSummaryPage("https://xg.sit.edu.cn/"))
        assertFalse(PortalSyncOrigin.isXgSecondClassSummaryPage("http://xg.sit.edu.cn/dektxf/xfqktj"))
        assertFalse(PortalSyncOrigin.isXgSecondClassSummaryPage("https://jwxt.sit.edu.cn/dektxf/xfqktj"))

        assertTrue(
            PortalSyncOrigin.isXgSecondClassRecordsPage(
                "https://xg.sit.edu.cn/apply-manage/xsrd?fwid=1FA2516EEB3F5AD2E06590EA73144BDF&redirect=%2F"
            )
        )
        assertFalse(PortalSyncOrigin.isXgSecondClassRecordsPage("https://xg.sit.edu.cn/dektxf/xfqktj"))
        assertFalse(PortalSyncOrigin.isXgSecondClassRecordsPage("http://xg.sit.edu.cn/apply-manage/xsrd"))

        assertTrue(
            PortalSyncOrigin.isXgAppliedActivitiesPage(
                "https://xg.sit.edu.cn/apply-manage/group/xshd?fwid=E1AAF038A14D1B3AE0534B1D470A5CF2&redirect=%2F"
            )
        )
        assertFalse(PortalSyncOrigin.isXgAppliedActivitiesPage("https://xg.sit.edu.cn/apply-manage/xsrd"))
        assertFalse(PortalSyncOrigin.isXgAppliedActivitiesPage("http://xg.sit.edu.cn/apply-manage/group/xshd"))
    }

    @Test
    fun jwxtLoginHandlesMatrixParamsAndTrailingSlash() {
        assertTrue(PortalSyncOrigin.isJwxtLogin("https://jwxt.sit.edu.cn/jwglxt/xtgl/login_slogin.html;jsessionid=ABC123"))
        assertTrue(PortalSyncOrigin.isJwxtLogin("https://jwxt.sit.edu.cn/jwglxt/login;jsessionid=ABC123"))
        assertTrue(PortalSyncOrigin.isJwxtLogin("https://jwxt.sit.edu.cn/jwglxt/login/"))
        assertFalse(PortalSyncOrigin.isJwxtLogin("https://jwxt.sit.edu.cn/jwglxt/xtgl/index_initMenu.html"))
    }
}
