package com.zeder11.kejian.data

import com.zeder11.kejian.sit.EcardPaymentCodeClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

internal data class AppUpdateInfo(
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val apkDownloadUrl: String?,
    val publishedAt: String
)

internal sealed interface UpdateCheckOutcome {
    data object UpToDate : UpdateCheckOutcome
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckOutcome
    data class Error(val message: String) : UpdateCheckOutcome
}

internal object AppUpdateChecker {
    const val GITHUB_LATEST_RELEASE_API = "https://api.github.com/repos/zeder11/Kejian/releases/latest"
    const val GITHUB_RELEASES_PAGE = "https://github.com/zeder11/Kejian/releases"
    private const val MAX_RESPONSE_BYTES = 512 * 1024

    internal fun isEnabledForBuild(hasEcardKey: Boolean = EcardPaymentCodeClient.hasKey()): Boolean =
        !hasEcardKey

    private val json = Json { ignoreUnknownKeys = true }
    private val versionPattern = Regex("""([0-9]+(?:\.[0-9]+)*)(?:-([a-zA-Z0-9]+(?:[.-][a-zA-Z0-9]+)*))?""")
    private val numberedSuffixPattern = Regex("""([a-z]+)[.-]?([0-9]+)""")

    @Serializable
    private data class GitHubRelease(
        @SerialName("tag_name") val tagName: String = "",
        val name: String? = null,
        val body: String? = null,
        @SerialName("html_url") val htmlUrl: String = "",
        @SerialName("published_at") val publishedAt: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<GitHubAsset> = emptyList()
    )

    @Serializable
    private data class GitHubAsset(
        val name: String = "",
        @SerialName("browser_download_url") val browserDownloadUrl: String = ""
    )

    private data class Version(val segments: List<Int>, val suffix: String)

    suspend fun fetchLatestRelease(currentVersion: String): UpdateCheckOutcome = withContext(Dispatchers.IO) {
        if (!isEnabledForBuild()) return@withContext UpdateCheckOutcome.UpToDate
        var connection: HttpURLConnection? = null
        try {
            val request = URI(GITHUB_LATEST_RELEASE_API).toURL().openConnection() as HttpURLConnection
            connection = request
            request.requestMethod = "GET"
            request.instanceFollowRedirects = false
            request.connectTimeout = 6_000
            request.readTimeout = 6_000
            request.setRequestProperty("Accept", "application/vnd.github+json")
            request.setRequestProperty("User-Agent", "KeJian-Android")
            val status = request.responseCode
            if (status !in 200..299) runCatching { request.errorStream?.close() }
            when (status) {
                in 200..299 -> request.inputStream.use {
                    parseLatestReleaseJson(it.readUtf8Limited(MAX_RESPONSE_BYTES), currentVersion)
                }
                403, 429 -> UpdateCheckOutcome.Error("GitHub 限制了本次访问，请稍后再试，或前往 GitHub Releases 查看。")
                404 -> UpdateCheckOutcome.Error("GitHub 暂无可检查的正式发布，可前往 GitHub Releases 查看。")
                else -> UpdateCheckOutcome.Error("暂时无法从 GitHub 检查更新，请稍后再试。")
            }
        } catch (_: IOException) {
            UpdateCheckOutcome.Error("检查更新超时或网络不可用，可前往 GitHub Releases 查看。")
        } finally {
            connection?.disconnect()
        }
    }

    internal fun parseLatestReleaseJson(rawJson: String, currentVersion: String): UpdateCheckOutcome {
        val release = try {
            json.decodeFromString<GitHubRelease>(rawJson)
        } catch (_: IllegalArgumentException) {
            return UpdateCheckOutcome.Error("GitHub 发布信息无法读取，可前往 GitHub Releases 查看。")
        }
        if (release.draft || release.prerelease) return UpdateCheckOutcome.UpToDate
        val version = normalizeVersion(release.tagName)
        val comparison = compareVersions(version, currentVersion)
            ?: return UpdateCheckOutcome.Error("无法识别版本号，可前往 GitHub Releases 查看。")
        if (comparison <= 0) return UpdateCheckOutcome.UpToDate

        val apkUrl = release.assets.asSequence()
            .filter { it.name.endsWith(".apk", ignoreCase = true) && !it.name.contains("debug", ignoreCase = true) }
            .sortedBy { asset ->
                when {
                    asset.name.startsWith("KeJian-", ignoreCase = true) -> 0
                    asset.name.contains("release", ignoreCase = true) -> 1
                    else -> 2
                }
            }
            .mapNotNull { httpsUrl(it.browserDownloadUrl) }
            .firstOrNull()
        return UpdateCheckOutcome.UpdateAvailable(
            AppUpdateInfo(
                versionName = version,
                title = release.name.orEmpty().trim().ifBlank { "v$version" },
                releaseNotes = release.body.orEmpty().trim(),
                releasePageUrl = httpsUrl(release.htmlUrl) ?: GITHUB_RELEASES_PAGE,
                apkDownloadUrl = apkUrl,
                publishedAt = release.publishedAt.orEmpty()
            )
        )
    }

    internal fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean =
        (compareVersions(remoteVersion, currentVersion) ?: 0) > 0

    internal fun shouldPromptForUpdate(versionName: String, ignoredVersion: String, manual: Boolean): Boolean =
        manual || normalizeVersion(versionName) != normalizeVersion(ignoredVersion)

    private fun compareVersions(remoteVersion: String, currentVersion: String): Int? {
        val remote = parseVersion(remoteVersion) ?: return null
        val current = parseVersion(currentVersion) ?: return null
        for (i in 0 until maxOf(remote.segments.size, current.segments.size)) {
            val difference = remote.segments.getOrElse(i) { 0 }.compareTo(current.segments.getOrElse(i) { 0 })
            if (difference != 0) return difference
        }
        val remoteSuffix = remote.suffix
        val currentSuffix = current.suffix
        if (remoteSuffix == currentSuffix) return 0
        if (remoteSuffix.isEmpty()) return 1
        if (currentSuffix.isEmpty()) return -1

        val remoteNumbered = numberedSuffixPattern.matchEntire(remoteSuffix)
        val currentNumbered = numberedSuffixPattern.matchEntire(currentSuffix)
        if (remoteNumbered != null && currentNumbered != null && remoteNumbered.groupValues[1] == currentNumbered.groupValues[1]) {
            val remoteNumber = remoteNumbered.groupValues[2].toLongOrNull()
            val currentNumber = currentNumbered.groupValues[2].toLongOrNull()
            if (remoteNumber != null && currentNumber != null) return remoteNumber.compareTo(currentNumber)
        }
        return remoteSuffix.compareTo(currentSuffix)
    }

    private fun parseVersion(raw: String): Version? {
        val match = versionPattern.matchEntire(normalizeVersion(raw)) ?: return null
        val segments = match.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
        return Version(segments, match.groupValues[2].lowercase())
    }

    private fun normalizeVersion(raw: String): String {
        val version = raw.trim()
        return if (version.startsWith("v", ignoreCase = true)) version.drop(1).trimStart() else version
    }

    private fun httpsUrl(raw: String): String? {
        val value = raw.trim()
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        return value.takeIf { uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null }
    }
}
