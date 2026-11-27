package com.zeder11.kejian.sit

import java.net.URI

internal object PortalSyncOrigin {
    private const val ECARD = "https://ecard.sit.edu.cn"
    private const val TEACHING = "https://jwxt.sit.edu.cn"
    private const val XG = "https://xg.sit.edu.cn"
    val allowed = setOf(ECARD, TEACHING, XG)

    fun of(url: String?): String? {
        val uri = url?.let { runCatching { URI(it) }.getOrNull() } ?: return null
        if (uri.scheme != "https" || uri.userInfo != null || uri.port !in setOf(-1, 443)) return null
        return uri.host?.lowercase()?.let { "https://$it" }?.takeIf { it in allowed }
    }

    fun forKind(kind: String): String? = when (kind) {
        "ecard", "ecard_auto" -> ECARD
        "schedule", "exams", "grades", "jwxt_all" -> TEACHING
        "second_class_all", "second_class_summary", "second_class_records", "campus_activities" -> XG
        else -> null
    }

    fun isEcardLogin(url: String?): Boolean =
        of(url) == ECARD && URI(url).path.orEmpty().trimEnd('/') == "/epeortal/pages/h5/login"

    fun isEcardBusinessPage(url: String?): Boolean {
        if (of(url) != ECARD || isEcardLogin(url)) return false
        val path = URI(url).path.orEmpty().trimEnd('/')
        return path == "/epeortal/pages/h5" || path.startsWith("/epeortal/pages/h5/")
    }

    fun isJwxtLogin(url: String?): Boolean {
        if (of(url) != TEACHING) return false
        val path = runCatching { URI(url).path.orEmpty().lowercase() }
            .getOrNull()
            .orEmpty()
            .substringBefore(';')
            .trimEnd('/')
        return path.contains("/login_slogin") || path.endsWith("/login") || path.endsWith("/login.html")
    }

    fun isXgSecondClassSummaryPage(url: String?): Boolean {
        if (of(url) != XG) return false
        val path = runCatching { URI(url).path.orEmpty().trimEnd('/') }.getOrNull().orEmpty()
        return path == "/dektxf/xfqktj" || path.startsWith("/dektxf/xfqktj/")
    }

    fun isXgSecondClassRecordsPage(url: String?): Boolean {
        if (of(url) != XG) return false
        val path = runCatching { URI(url).path.orEmpty().trimEnd('/') }.getOrNull().orEmpty()
        return path == "/apply-manage/xsrd" || path.startsWith("/apply-manage/xsrd/")
    }

    fun isXgAppliedActivitiesPage(url: String?): Boolean {
        if (of(url) != XG) return false
        val path = runCatching { URI(url).path.orEmpty().trimEnd('/') }.getOrNull().orEmpty()
        return path == "/apply-manage/group/xshd" || path.startsWith("/apply-manage/group/xshd/")
    }
}
