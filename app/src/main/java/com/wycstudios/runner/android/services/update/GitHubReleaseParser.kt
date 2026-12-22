package com.wycstudios.runner.android.services.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

data class ReleaseUpdate(
    val version: ReleaseVersion,
    val tagName: String,
    val htmlUrl: String,
    val apkAssetName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val checksumsDownloadUrl: String,
    val publishedAt: String? = null,
)

sealed class ParsedGitHubRelease {
    data class Eligible(val release: ReleaseUpdate) : ParsedGitHubRelease()
    data object Ineligible : ParsedGitHubRelease()
}

object UpdateUrlValidator {
    private val ALLOWED_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    fun isAllowedApiUrl(rawUrl: String): Boolean =
        isAllowedHttpsHost(rawUrl) { host -> host == "api.github.com" }

    fun isAllowedDownloadUrl(rawUrl: String): Boolean =
        isAllowedHttpsHost(rawUrl) { host -> host in ALLOWED_DOWNLOAD_HOSTS }

    fun isAllowedReleasePageUrl(rawUrl: String): Boolean =
        isAllowedHttpsHost(rawUrl) { host -> host == "github.com" }

    private inline fun isAllowedHttpsHost(
        rawUrl: String,
        hostPredicate: (String) -> Boolean,
    ): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val url = trimmed.toHttpUrlOrNull() ?: return false
        if (url.scheme != "https") return false
        if (url.port != 443) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        return hostPredicate(url.host)
    }
}

object GitHubReleaseParser {
    private const val FALLBACK_TAG_URL_PREFIX = "https://github.com/yicheng47/runner-android/releases/tag/"
    private const val CHECKSUMS_ASSET_NAME = "SHA256SUMS.txt"

    private val json = Json {
        ignoreUnknownKeys = true
    }

    @Serializable
    private data class GitHubReleaseWire(
        @SerialName("tag_name")
        val tagName: String = "",
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        @SerialName("html_url")
        val htmlUrl: String = "",
        @SerialName("published_at")
        val publishedAt: String? = null,
        val assets: List<GitHubAssetWire> = emptyList(),
    )

    @Serializable
    private data class GitHubAssetWire(
        val name: String = "",
        val size: Long = 0L,
        @SerialName("browser_download_url")
        val browserDownloadUrl: String = "",
    )

    fun parseLatestRelease(bodyJson: String): Result<ParsedGitHubRelease> {
        val wire = runCatching {
            json.decodeFromString(GitHubReleaseWire.serializer(), bodyJson)
        }.getOrElse { err ->
            return Result.failure(IllegalArgumentException("Invalid GitHub Releases JSON payload.", err))
        }

        if (wire.draft || wire.prerelease) {
            return Result.success(ParsedGitHubRelease.Ineligible)
        }

        val version = ReleaseVersion.parse(wire.tagName)
            ?: return Result.success(ParsedGitHubRelease.Ineligible)

        val validApks = wire.assets.filter { asset ->
            isSignedApkAssetName(asset.name) && UpdateUrlValidator.isAllowedDownloadUrl(asset.browserDownloadUrl)
        }
        val expectedApkName = "runner-android-${version.tagName}.apk"
        val apkAsset = validApks.firstOrNull { it.name == expectedApkName }
            ?: validApks.firstOrNull()
            ?: return Result.success(ParsedGitHubRelease.Ineligible)

        val checksumsAsset = wire.assets.firstOrNull { asset ->
            asset.name == CHECKSUMS_ASSET_NAME && UpdateUrlValidator.isAllowedDownloadUrl(asset.browserDownloadUrl)
        } ?: return Result.success(ParsedGitHubRelease.Ineligible)

        val release = validateReleaseUpdate(
            tagName = wire.tagName,
            htmlUrl = wire.htmlUrl,
            apkAssetName = apkAsset.name,
            apkDownloadUrl = apkAsset.browserDownloadUrl,
            apkSizeBytes = apkAsset.size,
            checksumsDownloadUrl = checksumsAsset.browserDownloadUrl,
            publishedAt = wire.publishedAt,
        ) ?: return Result.success(ParsedGitHubRelease.Ineligible)

        return Result.success(ParsedGitHubRelease.Eligible(release))
    }

    fun validateReleaseUpdate(
        tagName: String,
        htmlUrl: String,
        apkAssetName: String,
        apkDownloadUrl: String,
        apkSizeBytes: Long,
        checksumsDownloadUrl: String,
        publishedAt: String? = null,
    ): ReleaseUpdate? {
        val version = ReleaseVersion.parse(tagName) ?: return null
        val trimmedApkName = apkAssetName.trim()
        if (!isSignedApkAssetName(trimmedApkName)) return null
        val trimmedApkUrl = apkDownloadUrl.trim()
        if (!UpdateUrlValidator.isAllowedDownloadUrl(trimmedApkUrl)) return null
        val trimmedChecksumsUrl = checksumsDownloadUrl.trim()
        if (!UpdateUrlValidator.isAllowedDownloadUrl(trimmedChecksumsUrl)) return null
        val safeHtmlUrl = htmlUrl.trim().takeIf { UpdateUrlValidator.isAllowedReleasePageUrl(it) }
            ?: "$FALLBACK_TAG_URL_PREFIX${version.tagName}"
        return ReleaseUpdate(
            version = version,
            tagName = version.tagName,
            htmlUrl = safeHtmlUrl,
            apkAssetName = trimmedApkName,
            apkDownloadUrl = trimmedApkUrl,
            apkSizeBytes = apkSizeBytes.coerceAtLeast(0L),
            checksumsDownloadUrl = trimmedChecksumsUrl,
            publishedAt = publishedAt?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    internal fun isSignedApkAssetName(rawName: String): Boolean {
        val name = rawName.trim()
        if (name.isEmpty()) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        val lower = name.lowercase(Locale.US)
        if (!name.startsWith("runner-android-v") || !lower.endsWith(".apk")) return false
        if (lower.endsWith("-unsigned.apk")) return false
        return true
    }
}
