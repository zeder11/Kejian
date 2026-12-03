package com.zeder11.kejian.sit

import kotlinx.serialization.json.JsonPrimitive
import java.net.URI

internal object SitLoginPage {
    const val URL = "https://authserver.sit.edu.cn/authserver/login"
    private val loginPath = Regex("/authserver/login(?:;jsessionid=[A-Za-z0-9._-]+)?")

    fun matches(url: String?): Boolean {
        val uri = url?.let { runCatching { URI(it) }.getOrNull() } ?: return false
        return uri.scheme == "https" && uri.host.equals("authserver.sit.edu.cn", ignoreCase = true) &&
            uri.port in setOf(-1, 443) && uri.userInfo == null && loginPath.matches(uri.rawPath.orEmpty())
    }

    fun fillScript(account: String, password: String, submit: Boolean = false): String {
        fun literal(value: String) = JsonPrimitive(value).toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        return """
            (function () {
                const loginPath = new RegExp(${literal("^" + loginPath.pattern + "${'$'}")});
                if (window.top !== window.self || location.origin !== 'https://authserver.sit.edu.cn' ||
                    !loginPath.test(location.pathname)) return 'different_page';
                const submit = $submit;
                function visible(element) {
                    const bounds = element.getBoundingClientRect();
                    return bounds.width > 0 && bounds.height > 0 && getComputedStyle(element).visibility === 'visible' &&
                        getComputedStyle(element).opacity !== '0';
                }
                function usable(input) {
                    return !input.matches(':disabled') && !input.readOnly && visible(input);
                }
                const challengeSelector =
                    'input[autocomplete=one-time-code], input[name*=captcha i], input[id*=captcha i],' +
                    'input[name*=verifyCode i], iframe[src*=captcha i], iframe[src*=verify i],' +
                    '[id*=captcha i], [id*=slider i][role=slider], [class*=captcha i][role=dialog]';
                function challengeElements() {
                    return Array.from(document.querySelectorAll(challengeSelector))
                        .filter(element => element.type !== 'hidden' && visible(element));
                }
                function hasChallenge() {
                    return challengeElements().length > 0;
                }
                function allowedSubmission(form, button) {
                    const override = button ? button.getAttribute('formaction') : null;
                    const attr = override == null ? form.getAttribute('action') : override;
                    const rawPath = (attr || '').trim().split(/[?#]/, 1)[0];
                    if (/[\\\x00-\x20]/.test(rawPath) ||
                        /(?:^|\/)(?:\.|%2e){2}(?=\/|${'$'})/i.test(rawPath)) return false;
                    let action;
                    try { action = new URL(attr || location.href, location.href); } catch (_) { return false; }
                    const methodOverride = button ? button.getAttribute('formmethod') : null;
                    const targetOverride = button ? button.getAttribute('formtarget') : null;
                    const method = (methodOverride == null ? form.method : methodOverride).toLowerCase();
                    const target = (targetOverride == null ? form.target || '_self' : targetOverride).toLowerCase();
                    return action.origin === location.origin && loginPath.test(action.pathname) &&
                        !action.username && !action.password && method === 'post' && target === '_self';
                }
                const secret = Array.from(document.querySelectorAll('input[type=password]')).filter(usable);
                if (secret.length !== 1 || !secret[0].form) return 'form_unavailable';
                const form = secret[0].form;
                if (!allowedSubmission(form, null)) return 'form_unavailable';
                const names = Array.from(form.querySelectorAll(
                    'input[name=username], input#username, input[autocomplete=username]'
                )).filter(usable);
                if (names.length !== 1 || !['text', 'tel', 'email'].includes(names[0].type)) return 'form_unavailable';
                const set = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                function fill(input, value) {
                    set.call(input, value);
                    input.dispatchEvent(new Event('input', { bubbles: true }));
                    input.dispatchEvent(new Event('change', { bubbles: true }));
                }
                let didFill = false;
                if (!names[0].value.trim()) {
                    fill(names[0], ${literal(account)});
                    didFill = true;
                }
                if (!secret[0].value) {
                    fill(secret[0], ${literal(password)});
                    didFill = true;
                }
                const challenges = challengeElements();
                if (!submit) {
                    const challengeInput = challenges.find(el => el.tagName === 'INPUT' && usable(el) && !el.value);
                    if (challengeInput) {
                        try { challengeInput.focus(); } catch (_) {}
                    }
                    if (challenges.length > 0) {
                        return didFill ? 'filled_needs_verification' : 'kept_existing';
                    }
                    return didFill ? 'filled' : 'kept_existing';
                }
                if (challenges.length > 0) return 'manual_verification';
                if (window.__kejianSitLoginSubmitted === true) return 'already_submitted';
                const buttons = Array.from(form.elements).filter(element =>
                    (element.tagName === 'BUTTON' || element.tagName === 'INPUT') &&
                    element.type === 'submit' && visible(element));
                if (buttons.length !== 1) return 'manual_submit';
                const button = buttons[0];
                const label = (button.getAttribute('aria-label') || button.textContent || button.value || '')
                    .toLowerCase().replace(/\s+/g, '');
                if (!['登录', '登陆', 'login', 'signin'].includes(label) ||
                    !allowedSubmission(form, button) || button.formNoValidate || form.noValidate) return 'manual_submit';
                if (!button.isConnected || button.form !== form || !usable(button) ||
                    !form.checkValidity()) return 'manual_submit';
                window.__kejianSitLoginSubmitted = true;
                button.click();
                return 'submitted';
            })();
        """.trimIndent()
    }
}
