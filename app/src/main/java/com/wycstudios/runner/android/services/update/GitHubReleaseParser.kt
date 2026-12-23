package com.wycstudios.runner.android.services.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

data class ReleaseUpdate(
    val channel: ReleaseChannel = ReleaseChannel.Production,
    val version: ReleaseVersion? = null,
    val nightlyVersion: NightlyVersion? = null,
    val tagName: String,
    val htmlUrl: String,
    val apkAssetName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val checksumsDownloadUrl: String,
    val publishedAt: String? = null,
) {
    init {
        when (channel) {
            ReleaseChannel.Production -> require(version != null) { "Production release requires ReleaseVersion" }
            ReleaseChannel.Nightly -> require(nightlyVersion != null) { "Nightly release requires NightlyVersion" }
        }
    }

    val versionKey: String
        get() = when (channel) {
            ReleaseChannel.Production -> requireNotNull(version).toString()
            ReleaseChannel.Nightly -> requireNotNull(nightlyVersion).key
        }

    val badgeLabel: String
        get() = when (channel) {
            ReleaseChannel.Production -> requireNotNull(version).tagName
            ReleaseChannel.Nightly -> requireNotNull(nightlyVersion).shortSha
        }

    val displayVersion: String
        get() = when (channel) {
            ReleaseChannel.Production -> requireNotNull(version).toString()
            ReleaseChannel.Nightly -> requireNotNull(nightlyVersion).displayLabel
        }

    val downloadCtaLabel: String
        get() = when (channel) {
            ReleaseChannel.Production -> "Download update (${requireNotNull(version).tagName})"
            ReleaseChannel.Nightly -> "Download ${requireNotNull(nightlyVersion).displayLabel}"
        }

    val installCtaLabel: String
        get() = when (channel) {
            ReleaseChannel.Production -> "Install update (${requireNotNull(version).tagName})"
            ReleaseChannel.Nightly -> "Install ${requireNotNull(nightlyVersion).displayLabel}"
        }

    val skipCtaLabel: String
        get() = when (channel) {
            ReleaseChannel.Production -> "Skip ${requireNotNull(version).tagName}"
            ReleaseChannel.Nightly -> "Skip ${requireNotNull(nightlyVersion).shortSha}"
        }
}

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
    private const val FALLBACK_TAG_URL_PREFIX = "https://github.com/NewNoob2002/runner-android/releases/tag/"
    private const val NIGHTLY_TAG_NAME = "nightly"
    private const val CHECKSUMS_ASSET_NAME = "SHA256SUMS.txt"
    private const val UPLOADED_ASSET_STATE = "uploaded"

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
        val state: String = UPLOADED_ASSET_STATE,
        @SerialName("browser_download_url")
        val browserDownloadUrl: String = "",
    )

    fun parseLatestRelease(bodyJson: String): Result<ParsedGitHubRelease> =
        parseRelease(bodyJson = bodyJson, channel = ReleaseChannel.Production)

    fun parseNightlyRelease(bodyJson: String): Result<ParsedGitHubRelease> =
        parseRelease(bodyJson = bodyJson, channel = ReleaseChannel.Nightly)

    fun parseRelease(
        bodyJson: String,
        channel: ReleaseChannel,
    ): Result<ParsedGitHubRelease> {
        val wire = runCatching {
            json.decodeFromString(GitHubReleaseWire.serializer(), bodyJson)
        }.getOrElse { err ->
            return Result.failure(IllegalArgumentException("Invalid GitHub Releases JSON payload.", err))
        }

        return when (channel) {
            ReleaseChannel.Production -> Result.success(parseProductionWire(wire))
            ReleaseChannel.Nightly -> Result.success(parseNightlyWire(wire))
        }
    }

    private fun parseProductionWire(wire: GitHubReleaseWire): ParsedGitHubRelease {
        if (wire.draft || wire.prerelease) {
            return ParsedGitHubRelease.Ineligible
        }

        val version = ReleaseVersion.parse(wire.tagName)
            ?: return ParsedGitHubRelease.Ineligible

        val validApks = wire.assets.filter { asset ->
            asset.state == UPLOADED_ASSET_STATE &&
                isSignedApkAssetName(asset.name) &&
                UpdateUrlValidator.isAllowedDownloadUrl(asset.browserDownloadUrl)
        }
        val expectedApkName = "runner-gt-android-${version.tagName}.apk"
        val apkAsset = validApks.firstOrNull { it.name == expectedApkName }
            ?: validApks.firstOrNull()
            ?: return ParsedGitHubRelease.Ineligible

        val checksumsAsset = findUploadedChecksumsAsset(wire.assets)
            ?: return ParsedGitHubRelease.Ineligible

        val release = validateReleaseUpdate(
            channel = ReleaseChannel.Production,
            tagName = wire.tagName,
            htmlUrl = wire.htmlUrl,
            apkAssetName = apkAsset.name,
            apkDownloadUrl = apkAsset.browserDownloadUrl,
            apkSizeBytes = apkAsset.size,
            checksumsDownloadUrl = checksumsAsset.browserDownloadUrl,
            publishedAt = wire.publishedAt,
        ) ?: return ParsedGitHubRelease.Ineligible

        return ParsedGitHubRelease.Eligible(release)
    }

    private fun parseNightlyWire(wire: GitHubReleaseWire): ParsedGitHubRelease {
        if (wire.draft || !wire.prerelease) {
            return ParsedGitHubRelease.Ineligible
        }
        if (wire.tagName.trim() != NIGHTLY_TAG_NAME) {
            return ParsedGitHubRelease.Ineligible
        }

        val bestCandidate = wire.assets
            .mapNotNull { asset ->
                if (asset.state != UPLOADED_ASSET_STATE) return@mapNotNull null
                if (!UpdateUrlValidator.isAllowedDownloadUrl(asset.browserDownloadUrl)) return@mapNotNull null
                val nightly = NightlyVersion.parseFromApkFilename(asset.name) ?: return@mapNotNull null
                asset to nightly
            }
            .maxWithOrNull(
                compareBy<Pair<GitHubAssetWire, NightlyVersion>> { it.second.stamp }
                    .thenBy { it.first.name },
            ) ?: return ParsedGitHubRelease.Ineligible

        val checksumsAsset = findUploadedChecksumsAsset(wire.assets)
            ?: return ParsedGitHubRelease.Ineligible

        val apkAsset = bestCandidate.first
        val release = validateReleaseUpdate(
            channel = ReleaseChannel.Nightly,
            tagName = wire.tagName,
            htmlUrl = wire.htmlUrl,
            apkAssetName = apkAsset.name,
            apkDownloadUrl = apkAsset.browserDownloadUrl,
            apkSizeBytes = apkAsset.size,
            checksumsDownloadUrl = checksumsAsset.browserDownloadUrl,
            publishedAt = wire.publishedAt,
        ) ?: return ParsedGitHubRelease.Ineligible

        return ParsedGitHubRelease.Eligible(release)
    }

    private fun findUploadedChecksumsAsset(assets: List<GitHubAssetWire>): GitHubAssetWire? =
        assets.firstOrNull { asset ->
            asset.state == UPLOADED_ASSET_STATE &&
                asset.name == CHECKSUMS_ASSET_NAME &&
                UpdateUrlValidator.isAllowedDownloadUrl(asset.browserDownloadUrl)
        }

    fun validateReleaseUpdate(
        channel: ReleaseChannel = ReleaseChannel.Production,
        tagName: String,
        htmlUrl: String,
        apkAssetName: String,
        apkDownloadUrl: String,
        apkSizeBytes: Long,
        checksumsDownloadUrl: String,
        publishedAt: String? = null,
    ): ReleaseUpdate? {
        val trimmedApkName = apkAssetName.trim()
        val trimmedApkUrl = apkDownloadUrl.trim()
        if (!UpdateUrlValidator.isAllowedDownloadUrl(trimmedApkUrl)) return null
        val trimmedChecksumsUrl = checksumsDownloadUrl.trim()
        if (!UpdateUrlValidator.isAllowedDownloadUrl(trimmedChecksumsUrl)) return null

        return when (channel) {
            ReleaseChannel.Production -> {
                val version = ReleaseVersion.parse(tagName) ?: return null
                if (!isSignedApkAssetName(trimmedApkName)) return null
                val safeHtmlUrl = htmlUrl.trim().takeIf { UpdateUrlValidator.isAllowedReleasePageUrl(it) }
                    ?: "$FALLBACK_TAG_URL_PREFIX${version.tagName}"
                ReleaseUpdate(
                    channel = ReleaseChannel.Production,
                    version = version,
                    nightlyVersion = null,
                    tagName = version.tagName,
                    htmlUrl = safeHtmlUrl,
                    apkAssetName = trimmedApkName,
                    apkDownloadUrl = trimmedApkUrl,
                    apkSizeBytes = apkSizeBytes.coerceAtLeast(0L),
                    checksumsDownloadUrl = trimmedChecksumsUrl,
                    publishedAt = publishedAt?.trim()?.takeIf { it.isNotEmpty() },
                )
            }

            ReleaseChannel.Nightly -> {
                if (tagName.trim() != NIGHTLY_TAG_NAME) return null
                val nightly = NightlyVersion.parseFromApkFilename(trimmedApkName) ?: return null
                val safeHtmlUrl = htmlUrl.trim().takeIf { UpdateUrlValidator.isAllowedReleasePageUrl(it) }
                    ?: ReleaseChannel.Nightly.releasePageUrl
                ReleaseUpdate(
                    channel = ReleaseChannel.Nightly,
                    version = null,
                    nightlyVersion = nightly,
                    tagName = NIGHTLY_TAG_NAME,
                    htmlUrl = safeHtmlUrl,
                    apkAssetName = trimmedApkName,
                    apkDownloadUrl = trimmedApkUrl,
                    apkSizeBytes = apkSizeBytes.coerceAtLeast(0L),
                    checksumsDownloadUrl = trimmedChecksumsUrl,
                    publishedAt = publishedAt?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
        }
    }

    internal fun isSignedApkAssetName(rawName: String): Boolean {
        val name = rawName.trim()
        if (name.isEmpty()) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        val lower = name.lowercase(Locale.US)
        if (!name.startsWith("runner-gt-android-v") || !lower.endsWith(".apk")) return false
        if (lower.endsWith("-unsigned.apk")) return false
        return true
    }
}
