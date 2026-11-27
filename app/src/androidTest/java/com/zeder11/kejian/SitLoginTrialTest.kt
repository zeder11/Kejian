package com.zeder11.kejian

import android.content.ContextWrapper
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zeder11.kejian.data.SitLoginVault
import com.zeder11.kejian.sit.SitLoginPage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class SitLoginTrialTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()

    @Test
    fun credentialVaultCanSaveReadAndDeleteOnDevice() = runBlocking {
        val folder = Files.createTempDirectory(instrument.targetContext.noBackupFilesDir.toPath(), "vault-test").toFile()
        val context = object : ContextWrapper(instrument.targetContext) {
            override fun getNoBackupFilesDir(): File = folder
        }
        val vault = SitLoginVault(context, "kejian.test.${UUID.randomUUID()}")
        try {
            vault.save("fixture-student", "fixture-password-123")
            assertTrue(vault.isConfigured())
            assertEquals("fixture-student", vault.read()?.account)
            assertEquals("fixture-password-123", vault.read()?.password)
            val stored = File(context.noBackupFilesDir, "sit-login.enc").readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(stored.contains("fixture-student"))
            assertFalse(stored.contains("fixture-password-123"))
            vault.clear()
            assertFalse(vault.isConfigured())
            assertNull(vault.read())
        } finally {
            vault.clear()
            folder.delete()
        }
    }

    @Test
    fun fillsOrSubmitsTrustedFormOnceAndSkipsUnrecognizedPages() {
        lateinit var view: WebView
        instrument.runOnMainSync {
            view = WebView(instrument.targetContext)
            view.settings.javaScriptEnabled = true
        }
        fun load(url: String, extra: String = "", action: String = "/authserver/login", buttonAttrs: String = "") {
            val loaded = CountDownLatch(1)
            instrument.runOnMainSync {
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) { loaded.countDown() }
                }
                view.loadDataWithBaseURL(url, """
                    <form method="post" action="$action" onsubmit="window.sent=(window.sent||0)+1; return false">
                    <input name="username" type="text">
                    <input name="password" type="password">$extra
                    <button type="submit" $buttonAttrs>登录</button>
                    </form>
                """.trimIndent(), "text/html", "UTF-8", null)
            }
            assertTrue("Mock form did not load", loaded.await(10, TimeUnit.SECONDS))
        }
        fun evaluate(script: String): String? {
            val done = CountDownLatch(1)
            var result: String? = null
            instrument.runOnMainSync {
                view.evaluateJavascript(script) { result = it; done.countDown() }
            }
            assertTrue("Mock script did not complete", done.await(10, TimeUnit.SECONDS))
            return result
        }
        try {
            val script = SitLoginPage.fillScript("fixture-student", "a'b\"c")
            load(SitLoginPage.URL)
            assertEquals("\"filled\"", evaluate(script))
            assertEquals("true", evaluate("document.querySelector('input[name=username]').value === 'fixture-student'"))
            assertEquals(5.toString(), evaluate("document.querySelector('input[type=password]').value.length"))
            assertEquals("0", evaluate("window.sent || 0"))
            val submit = SitLoginPage.fillScript("fixture-student", "a'b\"c", submit = true)
            assertEquals("\"submitted\"", evaluate(submit))
            assertEquals("\"already_submitted\"", evaluate(submit))
            assertEquals("1", evaluate("window.sent || 0"))

            // With captcha present: fill-only fills account & password, leaves captcha empty, never submits
            load(SitLoginPage.URL, extra = "<input name='captcha' type='text'><input type='checkbox' name='rememberMe'>")
            assertEquals("\"filled_needs_verification\"", evaluate(script))
            assertEquals("true", evaluate("document.querySelector('input[name=username]').value === 'fixture-student'"))
            assertEquals(5.toString(), evaluate("document.querySelector('input[type=password]').value.length"))
            assertEquals("\"\"", evaluate("document.querySelector('input[name=captcha]').value"))
            assertEquals("false", evaluate("document.querySelector('input[name=rememberMe]').checked"))
            assertEquals("0", evaluate("window.sent || 0"))

            // With captcha present and submit=true: still fills account & password, leaves captcha empty, blocks auto-submit
            load(SitLoginPage.URL, extra = "<input name='captcha' type='text'>")
            assertEquals("\"manual_verification\"", evaluate(submit))
            assertEquals("true", evaluate("document.querySelector('input[name=username]').value === 'fixture-student'"))
            assertEquals(5.toString(), evaluate("document.querySelector('input[type=password]').value.length"))
            assertEquals("\"\"", evaluate("document.querySelector('input[name=captcha]').value"))
            assertEquals("0", evaluate("window.sent || 0"))

            // Existing input (e.g. system password autofill) is preserved cleanly
            evaluate("document.querySelector('input[name=username]').value = 'autofill-user'; document.querySelector('input[type=password]').value = 'autofill-pass';")
            assertEquals("\"kept_existing\"", evaluate(script))
            assertEquals("\"autofill-user\"", evaluate("document.querySelector('input[name=username]').value"))
            assertEquals("\"autofill-pass\"", evaluate("document.querySelector('input[type=password]').value"))
            load(
                SitLoginPage.URL,
                extra = "<div id='captcha-slider' role='slider' style='width:120px;height:24px'>验证</div>"
            )
            assertEquals("true", evaluate("document.getElementById('captcha-slider').getBoundingClientRect().width > 0"))
            assertEquals("\"manual_verification\"", evaluate(submit))
            load(SitLoginPage.URL, action = "https://example.org/authserver/login")
            assertEquals("\"form_unavailable\"", evaluate(submit))
            for (attrs in listOf("formaction='https://example.org/authserver/login'", "formmethod='get'", "formnovalidate")) {
                load(SitLoginPage.URL, buttonAttrs = attrs)
                assertEquals("\"manual_submit\"", evaluate(submit))
                assertEquals("0", evaluate("window.sent || 0"))
            }
            load("https://example.org/authserver/login")
            assertEquals("\"different_page\"", evaluate(submit))
        } finally {
            instrument.runOnMainSync { view.destroy() }
        }
    }
}
