package com.zeder11.kejian.sit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SitLoginPageTest {
    @Test
    fun sessionSuffixIsAllowedOnlyOnTheExactLoginPath() {
        assertTrue(SitLoginPage.matches("${SitLoginPage.URL};jsessionid=ABC_123.-node?service=test"))
        assertFalse(SitLoginPage.matches("${SitLoginPage.URL};jsessionid="))
        assertFalse(SitLoginPage.matches("${SitLoginPage.URL};jsessionid=abc%2Fxyz"))
        assertFalse(SitLoginPage.matches("${SitLoginPage.URL};jsessionid=abc/next"))
        assertFalse(SitLoginPage.matches("${SitLoginPage.URL}2;jsessionid=abc"))
        assertFalse(SitLoginPage.matches("https://authserver.sit.edu.cn/authserver/other/../login;jsessionid=abc"))
        assertFalse(SitLoginPage.matches("https://authserver.sit.edu.cn/authserver/other/%2e%2e/login"))
    }

    @Test
    fun credentialFillingRequiresTheExactOfficialLoginPage() {
        assertTrue(SitLoginPage.matches(SitLoginPage.URL))
        assertTrue(SitLoginPage.matches("https://authserver.sit.edu.cn:443/authserver/login?service=example"))
        assertFalse(SitLoginPage.matches("https://authserver.sit.edu.cn.example.org/authserver/login"))
        assertFalse(SitLoginPage.matches("https://authserver.sit.edu.cn@other.example/authserver/login"))
        assertFalse(SitLoginPage.matches("http://authserver.sit.edu.cn/authserver/login"))
        assertFalse(SitLoginPage.matches("https://authserver.sit.edu.cn:8443/authserver/login"))
        assertFalse(SitLoginPage.matches("https://authserver.sit.edu.cn/authserver/login2"))
        assertFalse(SitLoginPage.matches(null))
    }

    @Test
    fun fillScriptPreservesExistingInputDoesNotForceRememberMeAndKeepsOriginGuard() {
        val script = SitLoginPage.fillScript("2010000001", "secret-pass", submit = false)
        assertTrue(script.contains("https://authserver.sit.edu.cn"))
        assertTrue(script.contains("/authserver/login"))
        assertTrue(script.contains("kept_existing"))
        assertTrue(script.contains("filled_needs_verification"))
        assertFalse(script.contains(".checked = true"))
    }
}
