package com.wycstudios.runner.android.services.update

import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.models.DEFAULT_ORIGIN
import com.wycstudios.runner.android.services.keepalive.ConnectionForegroundService
import com.wycstudios.runner.android.services.keepalive.NotificationActionReceiver
import com.wycstudios.runner.android.services.keepalive.NotificationDeepLink
import com.wycstudios.runner.android.ui.onboarding.ExternalLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class UpdateVersionAndParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun semverParsingAndOrderingRejectsPrereleasesAndNonSemver() {
        val v011 = ReleaseVersion.parse("0.1.1")!!
        val v012 = ReleaseVersion.parse("v0.1.2")!!
        val v020 = ReleaseVersion.parse("0.2.0")!!
        val v0100 = ReleaseVersion.parse("v0.10.0")!!
        val v100 = ReleaseVersion.parse("1.0.0")!!

        assertEquals(ReleaseVersion(0, 1, 2), v012)
        assertEquals("0.1.2", v012.toString())
        assertEquals("v0.1.2", v012.tagName)
        assertTrue(v011 < v012)
        assertTrue(v012 < v020)
        assertTrue(v020 < v0100)
        assertTrue(v0100 < v100)
        assertEquals(0, v012.compareTo(ReleaseVersion.parse("0.1.2")!!))
        assertFalse(v011 > v012)

        val rejected = listOf(
            null,
            "",
            "   ",
            "0.1",
            "v0.1",
            "0.1.2.3",
            "v0.1.2-rc.1",
            "0.1.2-beta.1",
            "v0.1.2+build.4",
            "v0.1.0-manual",
            "V0.1.2",
            "01.2.3",
            "0.01.2",
            "0.1.a",
        )
        for (raw in rejected) {
            assertNull("Expected '$raw' to be rejected", ReleaseVersion.parse(raw))
        }

        assertEquals(v012, ReleaseVersion.parseFromApkFilename("runner-gt-android-v0.1.2.apk"))
        assertNull(ReleaseVersion.parseFromApkFilename("runner-gt-android-v0.1.2-unsigned.apk"))
        assertNull(ReleaseVersion.parseFromApkFilename("runner-gt-android-v0.1.2-rc.1.apk"))
        assertNull(ReleaseVersion.parseFromApkFilename("runner-android-v0.1.2.apk"))
        assertNull(ReleaseVersion.parseFromApkFilename("other-v0.1.2.apk"))
    }

    @Test
    fun githubReleaseParserAcceptsSignedReleaseAndRejectsIneligiblePayloads() {
        val validJson = """
            {
              "tag_name": "v0.1.2",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/NewNoob2002/runner-android/releases/tag/v0.1.2",
              "published_at": "2026-12-22T01:00:00Z",
              "assets": [
                {
                  "name": "runner-gt-android-v0.1.2-unsigned.apk",
                  "size": 19000000,
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2-unsigned.apk"
                },
                {
                  "name": "runner-gt-android-v0.1.2.apk",
                  "size": 19293798,
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 95,
                  "browser_download_url": "https://objects.githubusercontent.com/github-production-release-asset/SHA256SUMS.txt"
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubReleaseParser.parseLatestRelease(validJson).getOrThrow()
        assertTrue(parsed is ParsedGitHubRelease.Eligible)
        val release = (parsed as ParsedGitHubRelease.Eligible).release
        assertEquals(ReleaseChannel.Production, release.channel)
        assertEquals(ReleaseVersion(0, 1, 2), release.version)
        assertNull(release.nightlyVersion)
        assertEquals("v0.1.2", release.tagName)
        assertEquals("v0.1.2", release.badgeLabel)
        assertEquals("0.1.2", release.displayVersion)
        assertEquals("0.1.2", release.versionKey)
        assertEquals("Download update (v0.1.2)", release.downloadCtaLabel)
        assertEquals("Install update (v0.1.2)", release.installCtaLabel)
        assertEquals("Skip v0.1.2", release.skipCtaLabel)
        assertEquals("runner-gt-android-v0.1.2.apk", release.apkAssetName)
        assertEquals(19293798L, release.apkSizeBytes)
        assertEquals("https://github.com/NewNoob2002/runner-android/releases/tag/v0.1.2", release.htmlUrl)

        // release-assets.githubusercontent.com is also allowed.
        val releaseAssetsHostJson = validJson.replace(
            "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
            "https://release-assets.githubusercontent.com/github-production-release-asset/runner-gt-android-v0.1.2.apk",
        )
        assertTrue(GitHubReleaseParser.parseLatestRelease(releaseAssetsHostJson).getOrThrow() is ParsedGitHubRelease.Eligible)

        // Non-GitHub html_url falls back safely to the canonical GitHub tag URL.
        val badHtmlUrlJson = validJson.replace(
            "https://github.com/NewNoob2002/runner-android/releases/tag/v0.1.2",
            "https://evil.example.com/phish",
        )
        val fallbackRelease = (GitHubReleaseParser.parseLatestRelease(badHtmlUrlJson).getOrThrow() as ParsedGitHubRelease.Eligible).release
        assertEquals("https://github.com/NewNoob2002/runner-android/releases/tag/v0.1.2", fallbackRelease.htmlUrl)

        val ineligibleCases = listOf(
            "draft" to validJson.replace("\"draft\": false", "\"draft\": true"),
            "prerelease" to validJson.replace("\"prerelease\": false", "\"prerelease\": true"),
            "prerelease-tag" to validJson.replace("\"tag_name\": \"v0.1.2\"", "\"tag_name\": \"v0.1.2-rc.1\""),
            "upstream-apk-name" to """
                {
                  "tag_name": "v0.1.2",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {"name": "runner-android-v0.1.2.apk", "size": 100, "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
            "only-unsigned" to """
                {
                  "tag_name": "v0.1.2",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {"name": "runner-gt-android-v0.1.2-unsigned.apk", "size": 100, "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2-unsigned.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
            "missing-checksums" to """
                {
                  "tag_name": "v0.1.2",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {"name": "runner-gt-android-v0.1.2.apk", "size": 100, "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk"}
                  ]
                }
            """.trimIndent(),
            "http-apk-url" to validJson.replace(
                "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
                "http://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
            ),
            "disallowed-apk-host" to validJson.replace(
                "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
                "https://github.com.evil.example/runner-gt-android-v0.1.2.apk",
            ),
            "disallowed-checksums-host" to validJson.replace(
                "https://objects.githubusercontent.com/github-production-release-asset/SHA256SUMS.txt",
                "https://evil.example.com/SHA256SUMS.txt",
            ),
            "custom-port-url" to validJson.replace(
                "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
                "https://github.com:8443/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
            ),
            "userinfo-url" to validJson.replace(
                "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
                "https://user:pass@github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
            ),
            "path-traversal-name" to validJson.replace(
                "\"name\": \"runner-gt-android-v0.1.2.apk\"",
                "\"name\": \"../runner-gt-android-v0.1.2.apk\"",
            ),
            "apk-state-not-uploaded" to validJson.replace(
                "\"name\": \"runner-gt-android-v0.1.2.apk\",",
                "\"name\": \"runner-gt-android-v0.1.2.apk\", \"state\": \"starter\",",
            ),
            "checksums-state-not-uploaded" to validJson.replace(
                "\"name\": \"SHA256SUMS.txt\",",
                "\"name\": \"SHA256SUMS.txt\", \"state\": \"open\",",
            ),
            "nightly-prerelease-on-stable" to """
                {
                  "tag_name": "nightly",
                  "draft": false,
                  "prerelease": true,
                  "assets": [
                    {"name": "runner-gt-android-nightly.abc1234.20261222.1400.apk", "size": 100, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.abc1234.20261222.1400.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
            "nightly-assets-on-non-prerelease-stable" to """
                {
                  "tag_name": "v0.1.2",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {"name": "runner-gt-android-nightly.abc1234.20261222.1400.apk", "size": 100, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.abc1234.20261222.1400.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
        )
        for ((label, payload) in ineligibleCases) {
            assertEquals("Expected Ineligible for $label", ParsedGitHubRelease.Ineligible, GitHubReleaseParser.parseLatestRelease(payload).getOrThrow())
        }

        assertTrue(GitHubReleaseParser.parseLatestRelease("{not valid json").isFailure)
    }

    @Test
    fun releaseChannelAndNightlyVersionParsingOrderingAndFilenameMatching() {
        assertEquals(ReleaseChannel.Production, ReleaseChannel.fromRaw(null))
        assertEquals(ReleaseChannel.Production, ReleaseChannel.fromRaw(""))
        assertEquals(ReleaseChannel.Production, ReleaseChannel.fromRaw("production"))
        assertEquals(ReleaseChannel.Production, ReleaseChannel.fromRaw("unknown"))
        assertEquals(ReleaseChannel.Nightly, ReleaseChannel.fromRaw("nightly"))
        assertEquals(ReleaseChannel.Nightly, ReleaseChannel.fromRaw(" NIGHTLY "))
        assertNull(ReleaseChannel.parseStrict("beta"))
        assertEquals("Stable", ReleaseChannel.Production.displayName)
        assertEquals("Nightly", ReleaseChannel.Nightly.displayName)
        assertEquals(UpdateHttpClient.LATEST_RELEASE_URL, ReleaseChannel.Production.releaseApiUrl)
        assertEquals(UpdateHttpClient.NIGHTLY_RELEASE_URL, ReleaseChannel.Nightly.releaseApiUrl)
        assertEquals("https://github.com/NewNoob2002/runner-android/releases/latest", ReleaseChannel.Production.releasePageUrl)
        assertEquals("https://github.com/NewNoob2002/runner-android/releases/tag/nightly", ReleaseChannel.Nightly.releasePageUrl)
        assertEquals(24L * 60L * 60L * 1_000L, ReleaseChannel.Production.autoCheckIntervalMs)
        assertEquals(6L * 60L * 60L * 1_000L, ReleaseChannel.Nightly.autoCheckIntervalMs)

        val older = NightlyVersion.parse("nightly.ABC1234.20261221.2359")!!
        val sameStampDifferentSha = NightlyVersion.parse("nightly.9999999.20261221.2359")!!
        val newer = NightlyVersion.parse("nightly.def5678.20261222.0001")!!

        assertEquals("abc1234", older.shortSha)
        assertEquals("20261221.2359", older.stamp)
        assertEquals("nightly.abc1234.20261221.2359", older.key)
        assertEquals("Nightly (abc1234)", older.displayLabel)
        assertEquals(0, older.compareTo(sameStampDifferentSha))
        assertTrue(older < newer)
        assertFalse(newer < older)

        val invalidKeys = listOf(
            null,
            "",
            "0.1.2",
            "v0.1.2",
            "nightly.abc123.20261222.1400",
            "nightly.abc12345.20261222.1400",
            "nightly.zzzzzzz.20261222.1400",
            "nightly.abc1234.2026122.1400",
            "nightly.abc1234.20261222.140",
            "nightly.abc1234.20261222-1400",
            "preview-nightly.abc1234.20261222.1400",
        )
        for (raw in invalidKeys) {
            assertNull("Expected '$raw' to be rejected", NightlyVersion.parse(raw))
        }

        assertEquals(
            newer,
            NightlyVersion.parseFromApkFilename("runner-gt-android-nightly.DEF5678.20261222.0001.apk"),
        )
        assertNull(NightlyVersion.parseFromApkFilename("runner-gt-android-nightly.def5678.20261222.0001-unsigned.apk"))
        assertNull(NightlyVersion.parseFromApkFilename("runner-android-nightly.def5678.20261222.0001.apk"))
        assertNull(NightlyVersion.parseFromApkFilename("runner-gt-android-v0.1.2.apk"))
        assertNull(NightlyVersion.parseFromApkFilename("../runner-gt-android-nightly.def5678.20261222.0001.apk"))
        assertNull(NightlyVersion.parseFromApkFilename("other-nightly.def5678.20261222.0001.apk"))
    }

    @Test
    fun githubReleaseParserSelectsHighestUploadedNightlyAndRejectsInvalidNightlyPayloads() {
        val validNightlyJson = """
            {
              "tag_name": "nightly",
              "draft": false,
              "prerelease": true,
              "html_url": "https://github.com/NewNoob2002/runner-android/releases/tag/nightly",
              "published_at": "2026-12-22T15:00:00Z",
              "assets": [
                {
                  "name": "runner-gt-android-nightly.111aaaa.20261221.0900.apk",
                  "size": 19100000,
                  "state": "uploaded",
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.111aaaa.20261221.0900.apk"
                },
                {
                  "name": "runner-gt-android-nightly.fff9999.20261223.0100.apk",
                  "size": 19900000,
                  "state": "starter",
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.fff9999.20261223.0100.apk"
                },
                {
                  "name": "runner-gt-android-nightly.eee8888.20261223.0200-unsigned.apk",
                  "size": 19900000,
                  "state": "uploaded",
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.eee8888.20261223.0200-unsigned.apk"
                },
                {
                  "name": "runner-gt-android-nightly.DEF5678.20261222.1500.apk",
                  "size": 19293798,
                  "state": "uploaded",
                  "browser_download_url": "https://release-assets.githubusercontent.com/github-production-release-asset/runner-gt-android-nightly.DEF5678.20261222.1500.apk"
                },
                {
                  "name": "runner-gt-android-nightly.222bbbb.20261220.0800.apk",
                  "size": 19000000,
                  "state": "uploaded",
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.222bbbb.20261220.0800.apk"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 210,
                  "state": "uploaded",
                  "browser_download_url": "https://objects.githubusercontent.com/github-production-release-asset/SHA256SUMS.txt"
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubReleaseParser.parseNightlyRelease(validNightlyJson).getOrThrow()
        assertTrue(parsed is ParsedGitHubRelease.Eligible)
        val release = (parsed as ParsedGitHubRelease.Eligible).release
        assertEquals(ReleaseChannel.Nightly, release.channel)
        assertNull(release.version)
        assertEquals(NightlyVersion("def5678", "20261222.1500"), release.nightlyVersion)
        assertEquals("nightly", release.tagName)
        assertEquals("nightly.def5678.20261222.1500", release.versionKey)
        assertEquals("def5678", release.badgeLabel)
        assertEquals("Nightly (def5678)", release.displayVersion)
        assertEquals("Download Nightly (def5678)", release.downloadCtaLabel)
        assertEquals("Install Nightly (def5678)", release.installCtaLabel)
        assertEquals("Skip def5678", release.skipCtaLabel)
        assertEquals("runner-gt-android-nightly.DEF5678.20261222.1500.apk", release.apkAssetName)
        assertEquals("https://github.com/NewNoob2002/runner-android/releases/tag/nightly", release.htmlUrl)

        // Bad html_url falls back to canonical nightly release tag URL.
        val badHtml = validNightlyJson.replace(
            "https://github.com/NewNoob2002/runner-android/releases/tag/nightly",
            "https://evil.example.com/nightly",
        )
        val fallback = (GitHubReleaseParser.parseNightlyRelease(badHtml).getOrThrow() as ParsedGitHubRelease.Eligible).release
        assertEquals("https://github.com/NewNoob2002/runner-android/releases/tag/nightly", fallback.htmlUrl)

        val ineligibleCases = listOf(
            "draft" to validNightlyJson.replace("\"draft\": false", "\"draft\": true"),
            "non-prerelease" to validNightlyJson.replace("\"prerelease\": true", "\"prerelease\": false"),
            "wrong-tag" to validNightlyJson.replace("\"tag_name\": \"nightly\"", "\"tag_name\": \"v0.1.2\""),
            "preview-nightly-tag" to validNightlyJson.replace("\"tag_name\": \"nightly\"", "\"tag_name\": \"preview-nightly\""),
            "upstream-apk-only" to """
                {
                  "tag_name": "nightly",
                  "draft": false,
                  "prerelease": true,
                  "assets": [
                    {"name": "runner-android-nightly.def5678.20261222.1500.apk", "size": 100, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-android-nightly.def5678.20261222.1500.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
            "unsigned-only" to """
                {
                  "tag_name": "nightly",
                  "draft": false,
                  "prerelease": true,
                  "assets": [
                    {"name": "runner-gt-android-nightly.def5678.20261222.1500-unsigned.apk", "size": 100, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.def5678.20261222.1500-unsigned.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
            "non-uploaded-apk" to """
                {
                  "tag_name": "nightly",
                  "draft": false,
                  "prerelease": true,
                  "assets": [
                    {"name": "runner-gt-android-nightly.def5678.20261222.1500.apk", "size": 100, "state": "starter", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.def5678.20261222.1500.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
            "non-uploaded-checksums" to validNightlyJson.replace(
                "\"name\": \"SHA256SUMS.txt\",\n      \"size\": 210,\n      \"state\": \"uploaded\",",
                "\"name\": \"SHA256SUMS.txt\",\n      \"size\": 210,\n      \"state\": \"starter\",",
            ),
            "missing-checksums" to """
                {
                  "tag_name": "nightly",
                  "draft": false,
                  "prerelease": true,
                  "assets": [
                    {"name": "runner-gt-android-nightly.def5678.20261222.1500.apk", "size": 100, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.def5678.20261222.1500.apk"}
                  ]
                }
            """.trimIndent(),
            "disallowed-apk-host" to """
                {
                  "tag_name": "nightly",
                  "draft": false,
                  "prerelease": true,
                  "assets": [
                    {"name": "runner-gt-android-nightly.def5678.20261222.1500.apk", "size": 100, "state": "uploaded", "browser_download_url": "https://evil.example.com/runner-gt-android-nightly.def5678.20261222.1500.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "state": "uploaded", "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
            "http-checksums" to validNightlyJson.replace(
                "https://objects.githubusercontent.com/github-production-release-asset/SHA256SUMS.txt",
                "http://objects.githubusercontent.com/github-production-release-asset/SHA256SUMS.txt",
            ),
        )
        for ((label, payload) in ineligibleCases) {
            assertEquals("Expected Ineligible for $label", ParsedGitHubRelease.Ineligible, GitHubReleaseParser.parseNightlyRelease(payload).getOrThrow())
        }
    }

    @Test
    fun workflowContractsAndReleaseNotesMatchSpec() {
        val repoRoot = sequenceOf(File("."), File(".."))
            .map { it.canonicalFile }
            .firstOrNull { File(it, ".github/workflows/release.yml").isFile }
        assertNotNull("Expected repository root containing .github/workflows/release.yml", repoRoot)

        val nightlyYml = File(repoRoot!!, ".github/workflows/nightly.yml").readText()
        val nightlyOnMergeYml = File(repoRoot, ".github/workflows/nightly-on-merge.yml").readText()
        val releaseYml = File(repoRoot, ".github/workflows/release.yml").readText()
        val releaseNotes = File(repoRoot, "scripts/nightly-release-notes.md").readText()

        // nightly.yml contract: dispatch, main guard, required signing + always cleanup, ordering, verify before prune-to-2.
        assertTrue(nightlyYml.contains("workflow_dispatch:"))
        assertTrue(nightlyYml.contains("contents: write"))
        assertTrue(nightlyYml.contains("group: nightly"))
        assertTrue(nightlyYml.contains("cancel-in-progress: true"))
        assertTrue(nightlyYml.contains("refs/heads/main"))
        assertTrue(nightlyYml.contains("RUNNER_KEYSTORE_BASE64"))
        assertTrue(nightlyYml.contains("RUNNER_KEYSTORE_PASSWORD"))
        assertTrue(nightlyYml.contains("RUNNER_KEY_ALIAS"))
        assertTrue(nightlyYml.contains("RUNNER_KEY_PASSWORD"))
        assertTrue(nightlyYml.contains("if: always()"))
        assertTrue(nightlyYml.contains("rm -f \"\${RUNNER_TEMP}/runner-release.keystore\""))
        assertTrue(nightlyYml.contains("RUNNER_RELEASE_CHANNEL=nightly"))
        assertTrue(nightlyYml.contains("version_code=$(( $(date -u +%s) / 60 ))"))
        assertTrue(nightlyYml.contains("runner-gt-android-nightly.\${short_sha}.\${stamp}.apk"))
        assertTrue(nightlyYml.contains("make test"))
        assertTrue(nightlyYml.contains("make release"))
        assertTrue(nightlyYml.contains("apksigner\" verify"))
        assertTrue(nightlyYml.contains("scripts/verify-16k-apk.sh"))
        assertTrue(nightlyYml.contains("--prerelease"))
        assertTrue(nightlyYml.contains("--draft=false"))
        assertTrue(nightlyYml.contains("--latest=false"))
        assertTrue(nightlyYml.contains(".prerelease == true and (.draft | not)"))
        assertTrue(nightlyYml.contains("select(.state == \"uploaded\")"))
        assertTrue(nightlyYml.contains("HTTP 404"))
        assertTrue(nightlyYml.contains("releases/latest"))
        assertTrue(nightlyYml.contains("sed -n '3,\$p'"))
        assertTrue(nightlyYml.contains("if: failure() || cancelled()"))
        assertTrue(nightlyYml.contains("GITHUB_STEP_SUMMARY"))

        val uploadApkIdx = nightlyYml.indexOf("gh release upload nightly \"dist/\${APK_NAME}\" --clobber")
        val uploadSumsIdx = nightlyYml.indexOf("gh release upload nightly \"dist/SHA256SUMS.txt\" --clobber")
        val verifyIdx = nightlyYml.indexOf("Verify published nightly release before pruning")
        val pruneIdx = nightlyYml.indexOf("Prune older nightly APKs to newest two builds")
        assertTrue("APK upload must precede SHA256SUMS.txt upload", uploadApkIdx in 0 until uploadSumsIdx)
        assertTrue("SHA256SUMS.txt upload must precede verification", uploadSumsIdx < verifyIdx)
        assertTrue("Verification must precede pruning", verifyIdx < pruneIdx)

        // nightly-on-merge.yml contract: skips cleanly when signing secrets missing in fork, merge-only, docs ignore, 10-min quiet window.
        assertTrue(nightlyOnMergeYml.contains("paths-ignore:"))
        assertTrue(nightlyOnMergeYml.contains("'docs/**'"))
        assertTrue(nightlyOnMergeYml.contains("'**/*.md'"))
        assertTrue(nightlyOnMergeYml.contains("actions: write"))
        assertTrue(nightlyOnMergeYml.contains("contents: read"))
        assertTrue(nightlyOnMergeYml.contains("github.run_attempt == 1"))
        assertTrue(nightlyOnMergeYml.contains("secrets.RUNNER_KEYSTORE_BASE64"))
        assertTrue(nightlyOnMergeYml.contains("secrets.RUNNER_KEYSTORE_PASSWORD"))
        assertTrue(nightlyOnMergeYml.contains("secrets.RUNNER_KEY_ALIAS"))
        assertTrue(nightlyOnMergeYml.contains("secrets.RUNNER_KEY_PASSWORD"))
        assertTrue(nightlyOnMergeYml.contains("configured=false"))
        assertTrue(nightlyOnMergeYml.contains("steps.signing.outputs.configured == 'true'"))
        assertTrue(nightlyOnMergeYml.contains("-lt 2"))
        assertTrue(nightlyOnMergeYml.contains("for status in queued in_progress;"))
        assertTrue(nightlyOnMergeYml.contains("sleep 600"))
        assertTrue(nightlyOnMergeYml.contains("git log -1 --format=%H --first-parent --merges"))
        assertTrue(nightlyOnMergeYml.contains("gh workflow run nightly.yml --repo \"\${GITHUB_REPOSITORY}\" --ref main"))

        // release.yml contract: signing strictly required from secrets (no unsigned fallback), apksigner + 16k verify, runner-gt-android naming.
        assertTrue(releaseYml.contains("Require release signing secrets"))
        assertTrue(releaseYml.contains("secrets.RUNNER_KEYSTORE_BASE64"))
        assertTrue(releaseYml.contains("secrets.RUNNER_KEYSTORE_PASSWORD"))
        assertTrue(releaseYml.contains("secrets.RUNNER_KEY_ALIAS"))
        assertTrue(releaseYml.contains("secrets.RUNNER_KEY_PASSWORD"))
        assertFalse("release.yml must not silently fall back to unsigned APKs", releaseYml.contains("-unsigned.apk"))
        assertTrue(releaseYml.contains("if: always()"))
        assertTrue(releaseYml.contains("rm -f \"\${RUNNER_TEMP}/runner-release.keystore\""))
        assertTrue(releaseYml.contains("version_code=$(( $(date -u +%s) / 60 ))"))
        assertTrue(releaseYml.contains("RUNNER_RELEASE_CHANNEL=production"))
        assertTrue(releaseYml.contains("RUNNER_BUILD_STAMP="))
        assertTrue(releaseYml.contains("RUNNER_BUILD_SHA="))
        assertTrue(releaseYml.contains("apksigner\" verify"))
        assertTrue(releaseYml.contains("runner-gt-android-\${{ steps.version.outputs.tag }}.apk"))

        // scripts/nightly-release-notes.md contract.
        assertTrue(releaseNotes.contains("com.newnoob.runnergt.android"))
        assertTrue(releaseNotes.contains("runner-gt-android-nightly."))
        assertTrue(releaseNotes.contains("https://github.com/NewNoob2002/runner-android/releases"))
        assertTrue(releaseNotes.contains("SHA256SUMS.txt"))
        assertTrue(releaseNotes.contains("Settings → About"))
        assertTrue(releaseNotes.contains("versionCode"))
    }

    @Test
    fun runnerGtIdentityLinksAndCoexistenceConstantsAreConsistent() {
        assertEquals("com.newnoob.runnergt.android", BuildConfig.APPLICATION_ID)
        assertFalse(BuildConfig.ENABLE_HEARTBEAT)
        assertEquals("https://runner.yeelinks.com.cn", DEFAULT_ORIGIN)

        assertEquals("https://api.github.com/repos/NewNoob2002/runner-android/releases/latest", UpdateHttpClient.LATEST_RELEASE_URL)
        assertEquals("https://api.github.com/repos/NewNoob2002/runner-android/releases/tags/nightly", UpdateHttpClient.NIGHTLY_RELEASE_URL)
        assertEquals("https://github.com/NewNoob2002/runner-android", ExternalLinks.RUNNER_ANDROID_URL)
        assertEquals("https://github.com/NewNoob2002/runner-android/releases", ExternalLinks.RUNNER_ANDROID_RELEASES_URL)
        assertEquals("https://github.com/NewNoob2002/runner-android/releases/tag/nightly", ExternalLinks.RUNNER_ANDROID_NIGHTLY_RELEASE_URL)
        assertEquals("https://github.com/NewNoob2002/runner-android/issues", ExternalLinks.RUNNER_ANDROID_ISSUES_URL)

        val scopedActions = listOf(
            ConnectionForegroundService.ACTION_START_OR_UPDATE,
            ConnectionForegroundService.ACTION_DISCONNECT,
            ConnectionForegroundService.ACTION_STOP,
            NotificationActionReceiver.ACTION_MUTE_HOST,
            NotificationActionReceiver.ACTION_DISCONNECT,
            NotificationDeepLink.ACTION_OPEN_DEEP_LINK,
        )
        for (action in scopedActions) {
            assertTrue("Expected action '$action' to be scoped to Runner GT applicationId", action.startsWith("com.newnoob.runnergt.android."))
            assertFalse("Action '$action' must not use upstream package prefix", action.contains("com.wycstudios.runner.android"))
        }
    }

    @Test
    fun apkPackageIdentityVerifiesPackageNameAndSigningCertificates() {
        val certA = "runner-gt-release-cert-a".toByteArray(Charsets.UTF_8)
        val certB = "runner-gt-release-cert-b".toByteArray(Charsets.UTF_8)
        val certOther = "official-runner-cert".toByteArray(Charsets.UTF_8)
        val digestA = ApkPackageIdentity.sha256Hex(certA)
        val digestB = ApkPackageIdentity.sha256Hex(certB)
        val digestOther = ApkPackageIdentity.sha256Hex(certOther)
        assertEquals(64, digestA.length)

        val installed = ApkPackageIdentity(
            packageName = "com.newnoob.runnergt.android",
            signerSha256Digests = setOf(digestA),
            hasMultipleSigners = false,
        )

        // Exact package name + case-insensitive matching certificate succeeds.
        assertEquals(
            ApkVerificationResult.Verified,
            ApkPackageIdentity.verifyMatch(
                installed = installed,
                candidate = ApkPackageIdentity(
                    packageName = "com.newnoob.runnergt.android",
                    signerSha256Digests = setOf(digestA.uppercase()),
                    hasMultipleSigners = false,
                ),
            ),
        )

        // Multi-signer exact set match succeeds regardless of iteration order.
        val installedMulti = ApkPackageIdentity(
            packageName = "com.newnoob.runnergt.android",
            signerSha256Digests = linkedSetOf(digestA, digestB),
            hasMultipleSigners = true,
        )
        assertEquals(
            ApkVerificationResult.Verified,
            ApkPackageIdentity.verifyMatch(
                installed = installedMulti,
                candidate = ApkPackageIdentity(
                    packageName = "com.newnoob.runnergt.android",
                    signerSha256Digests = linkedSetOf(digestB.uppercase(), digestA),
                    hasMultipleSigners = true,
                ),
            ),
        )

        // Package name mismatch (e.g., official Runner APK) is rejected explicitly.
        assertEquals(
            ApkVerificationResult.PackageNameMismatch(
                expected = "com.newnoob.runnergt.android",
                actual = "com.wycstudios.runner.android",
            ),
            ApkPackageIdentity.verifyMatch(
                installed = installed,
                candidate = ApkPackageIdentity(
                    packageName = "com.wycstudios.runner.android",
                    signerSha256Digests = setOf(digestA),
                    hasMultipleSigners = false,
                ),
            ),
        )

        // Signing certificate mismatch (e.g., debug key vs release key) is rejected explicitly.
        assertEquals(
            ApkVerificationResult.SignatureMismatch,
            ApkPackageIdentity.verifyMatch(
                installed = installed,
                candidate = ApkPackageIdentity(
                    packageName = "com.newnoob.runnergt.android",
                    signerSha256Digests = setOf(digestOther),
                    hasMultipleSigners = false,
                ),
            ),
        )

        // Multiple-signer flag or count mismatch is rejected.
        assertEquals(
            ApkVerificationResult.SignatureMismatch,
            ApkPackageIdentity.verifyMatch(
                installed = installed,
                candidate = installedMulti,
            ),
        )
        assertEquals(
            ApkVerificationResult.SignatureMismatch,
            ApkPackageIdentity.verifyMatch(
                installed = installedMulti,
                candidate = ApkPackageIdentity(
                    packageName = "com.newnoob.runnergt.android",
                    signerSha256Digests = setOf(digestA, digestA.uppercase()),
                    hasMultipleSigners = true,
                ),
            ),
        )

        // Unsigned, malformed, or unreadable APKs and unavailable installed identity are rejected.
        assertTrue(
            ApkPackageIdentity.verifyMatch(
                installed = installed,
                candidate = ApkPackageIdentity("com.newnoob.runnergt.android", emptySet()),
            ) is ApkVerificationResult.InvalidApk,
        )
        assertTrue(ApkPackageIdentity.verifyMatch(installed = installed, candidate = null) is ApkVerificationResult.InvalidApk)
        assertTrue(ApkPackageIdentity.verifyMatch(installed = null, candidate = installed) is ApkVerificationResult.InvalidApk)
        assertTrue(
            ApkPackageIdentity.verifyMatch(
                installed = installed,
                candidate = ApkPackageIdentity("com.newnoob.runnergt.android", setOf("not-hex")),
            ) is ApkVerificationResult.InvalidApk,
        )
    }

    @Test
    fun preInstallHandoffVerifiesOffMainThreadAndBlocksSettingsOrInstallerOnFailure() = runBlocking {
        val updatesRoot = tempFolder.newFolder("handoff-updates")
        val apkFile = File(updatesRoot, "runner-gt-android-v0.1.2.apk").apply { writeText("apk") }
        val outsideApk = File(tempFolder.root, "outside.apk").apply { writeText("outside") }
        val callerThread = Thread.currentThread()

        // 1. Package/signature mismatch returns VerificationFailed and never checks permission, opens Settings, or launches installer.
        for (failure in listOf(
            ApkVerificationResult.PackageNameMismatch("com.newnoob.runnergt.android", "com.wycstudios.runner.android"),
            ApkVerificationResult.SignatureMismatch,
            ApkVerificationResult.InvalidApk("corrupt"),
        )) {
            var verifyCalls = 0
            var verifyThread: Thread? = null
            var canInstallCalls = 0
            var settingsCalls = 0
            var installerCalls = 0
            val result = verifyAndLaunchInstall(
                updatesRoot = updatesRoot,
                apkFile = apkFile,
                apkPackageVerifier = {
                    verifyCalls++
                    verifyThread = Thread.currentThread()
                    failure
                },
                ioDispatcher = Dispatchers.IO,
                canRequestPackageInstalls = {
                    canInstallCalls++
                    true
                },
                openUnknownSourcesSettings = {
                    settingsCalls++
                    true
                },
                launchInstaller = {
                    installerCalls++
                    true
                },
            )
            assertEquals("Expected VerificationFailed for $failure", InstallLaunchResult.VerificationFailed, result)
            assertEquals(1, verifyCalls)
            assertTrue("Expected verifier to run off caller thread", verifyThread != null && verifyThread != callerThread)
            assertEquals(0, canInstallCalls)
            assertEquals(0, settingsCalls)
            assertEquals(0, installerCalls)
        }

        // 2. APK outside updatesRoot fails before running verifier or opening Settings/installer.
        var outsideVerifyCalls = 0
        var outsideSettingsCalls = 0
        var outsideInstallerCalls = 0
        val outsideResult = verifyAndLaunchInstall(
            updatesRoot = updatesRoot,
            apkFile = outsideApk,
            apkPackageVerifier = {
                outsideVerifyCalls++
                ApkVerificationResult.Verified
            },
            ioDispatcher = Dispatchers.IO,
            canRequestPackageInstalls = { true },
            openUnknownSourcesSettings = {
                outsideSettingsCalls++
                true
            },
            launchInstaller = {
                outsideInstallerCalls++
                true
            },
        )
        assertEquals(InstallLaunchResult.Failed, outsideResult)
        assertEquals(0, outsideVerifyCalls)
        assertEquals(0, outsideSettingsCalls)
        assertEquals(0, outsideInstallerCalls)

        // 3. Verified APK runs verify on IO and returns to caller thread for permission/settings/installer launch.
        var settingsOpened = 0
        var settingsThread: Thread? = null
        var launchedFile: File? = null
        var installerThread: Thread? = null
        val settingsResult = verifyAndLaunchInstall(
            updatesRoot = updatesRoot,
            apkFile = apkFile,
            apkPackageVerifier = { ApkVerificationResult.Verified },
            ioDispatcher = Dispatchers.IO,
            canRequestPackageInstalls = { false },
            openUnknownSourcesSettings = {
                settingsOpened++
                settingsThread = Thread.currentThread()
                true
            },
            launchInstaller = {
                launchedFile = it
                true
            },
        )
        assertEquals(InstallLaunchResult.OpenedUnknownSourcesSettings, settingsResult)
        assertEquals(1, settingsOpened)
        assertEquals(callerThread, settingsThread)
        assertNull(launchedFile)

        val launchResult = verifyAndLaunchInstall(
            updatesRoot = updatesRoot,
            apkFile = apkFile,
            apkPackageVerifier = { ApkVerificationResult.Verified },
            ioDispatcher = Dispatchers.IO,
            canRequestPackageInstalls = { true },
            openUnknownSourcesSettings = {
                settingsOpened++
                true
            },
            launchInstaller = {
                launchedFile = it
                installerThread = Thread.currentThread()
                true
            },
        )
        assertEquals(InstallLaunchResult.LaunchedInstaller, launchResult)
        assertEquals(1, settingsOpened)
        assertEquals(apkFile.canonicalFile, launchedFile)
        assertEquals(callerThread, installerThread)
    }

    @Test
    fun sha256SumsParsingConstantTimeCompareAndSizeLimit() {
        val sampleFile = File(tempFolder.root, "runner-gt-android-v0.1.2.apk")
        sampleFile.writeBytes("runner-signed-apk-bytes".toByteArray(Charsets.UTF_8))
        val digest = Sha256SumsParser.computeFileSha256Hex(sampleFile)
        assertEquals(64, digest.length)

        val sums = """
            # Release checksums
            ${"a".repeat(64)}  other-file.txt
            ${digest.uppercase()}  runner-gt-android-v0.1.2.apk
        """.trimIndent()
        val parsed = Sha256SumsParser.findExpectedSha256(sums, "runner-gt-android-v0.1.2.apk")
        assertEquals(digest, parsed)

        // Binary-mode *filename and ./filename also parse cleanly.
        assertEquals(digest, Sha256SumsParser.findExpectedSha256("$digest *runner-gt-android-v0.1.2.apk\r\n", "runner-gt-android-v0.1.2.apk"))
        assertEquals(digest, Sha256SumsParser.findExpectedSha256("$digest  ./runner-gt-android-v0.1.2.apk", "runner-gt-android-v0.1.2.apk"))

        // Subdirectory traversal, missing entry, malformed hex, and >64 KiB rejected.
        assertNull(Sha256SumsParser.findExpectedSha256("$digest  sub/runner-gt-android-v0.1.2.apk", "runner-gt-android-v0.1.2.apk"))
        assertNull(Sha256SumsParser.findExpectedSha256(sums, "missing.apk"))
        assertNull(Sha256SumsParser.findExpectedSha256("not-a-hash  runner-gt-android-v0.1.2.apk", "runner-gt-android-v0.1.2.apk"))
        val oversized = "$digest  runner-gt-android-v0.1.2.apk\n" + " ".repeat(Sha256SumsParser.MAX_CHECKSUMS_BYTES + 1)
        assertNull(Sha256SumsParser.findExpectedSha256(oversized, "runner-gt-android-v0.1.2.apk"))

        assertTrue(Sha256SumsParser.constantTimeHexEquals(digest.uppercase(), digest.lowercase()))
        val flipped = (if (digest.last() == '0') "1" else "0")
        assertFalse(Sha256SumsParser.constantTimeHexEquals(digest, digest.dropLast(1) + flipped))
        assertFalse(Sha256SumsParser.constantTimeHexEquals("short", digest))
        assertFalse(Sha256SumsParser.constantTimeHexEquals("z".repeat(64), digest))
    }

    @Test
    fun okHttpUpdateClientEnforcesApiHeadersAndRedirectAllowlist() = runTest {
        val requestedUrls = CopyOnWriteArrayList<String>()
        var capturedApiHeaders: Map<String, String>? = null

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            requestedUrls.add(url)
            when (url) {
                UpdateHttpClient.LATEST_RELEASE_URL -> {
                    capturedApiHeaders = mapOf(
                        "Accept" to (req.header("Accept") ?: ""),
                        "X-GitHub-Api-Version" to (req.header("X-GitHub-Api-Version") ?: ""),
                        "User-Agent" to (req.header("User-Agent") ?: ""),
                    )
                    response(req, 200, """{"tag_name":"v0.1.2"}""", "application/json")
                }
                "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk" -> {
                    redirect(req, 302, "https://release-assets.githubusercontent.com/asset/123.apk")
                }
                "https://release-assets.githubusercontent.com/asset/123.apk" -> {
                    response(req, 200, "apk-payload-bytes", "application/octet-stream")
                }
                "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/SHA256SUMS.txt" -> {
                    redirect(req, 302, "https://objects.githubusercontent.com/asset/SHA256SUMS.txt")
                }
                "https://objects.githubusercontent.com/asset/SHA256SUMS.txt" -> {
                    response(req, 200, "${"a".repeat(64)}  runner-gt-android-v0.1.2.apk\n", "text/plain")
                }
                "https://github.com/redirect-http" -> {
                    redirect(req, 302, "http://objects.githubusercontent.com/asset/123.apk")
                }
                "https://github.com/redirect-evil" -> {
                    redirect(req, 302, "https://evil.example.com/123.apk")
                }
                "https://github.com/redirect-spoof" -> {
                    redirect(req, 302, "https://github.com.evil.example/123.apk")
                }
                "https://github.com/redirect-proto-rel" -> {
                    redirect(req, 302, "//evil.example.com/123.apk")
                }
                "https://github.com/redirect-loop" -> {
                    redirect(req, 302, "https://github.com/redirect-loop")
                }
                "https://github.com/oversized-sums" -> {
                    response(req, 200, "a".repeat(Sha256SumsParser.MAX_CHECKSUMS_BYTES + 128), "text/plain")
                }
                else -> error("Disallowed host/URL should never have been dialed: $url")
            }
        }

        // Pass followRedirects(true) to confirm OkHttpUpdateHttpClient overrides it and enforces manual validation.
        val baseClient = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(interceptor)
            .build()
        val http = OkHttpUpdateHttpClient(baseClient = baseClient)

        val apiResp = http.getLatestReleaseJson(userAgent = "runner-gt-android/0.1.1").getOrThrow()
        assertTrue(apiResp is UpdateHttpResponse.Success)
        assertNotNull(capturedApiHeaders)
        assertEquals("application/vnd.github+json", capturedApiHeaders!!["Accept"])
        assertEquals("2022-11-28", capturedApiHeaders!!["X-GitHub-Api-Version"])
        assertEquals("runner-gt-android/0.1.1", capturedApiHeaders!!["User-Agent"])

        val apkOut = File(tempFolder.root, "out.apk")
        val progressEvents = mutableListOf<Pair<Long, Long?>>()
        val written = http.downloadFile(
            url = "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
            userAgent = "runner-gt-android/0.1.1",
            destination = apkOut,
            onProgress = { d, t -> progressEvents.add(d to t) },
        ).getOrThrow()
        assertEquals("apk-payload-bytes".length.toLong(), written)
        assertEquals("apk-payload-bytes", apkOut.readText())
        assertTrue(progressEvents.isNotEmpty())
        assertEquals(written, progressEvents.last().first)

        val sums = http.getTextAsset(
            url = "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/SHA256SUMS.txt",
            userAgent = "runner-gt-android/0.1.1",
        ).getOrThrow()
        assertTrue(sums.contains("runner-gt-android-v0.1.2.apk"))

        // All disallowed redirects must fail with SecurityException and never dial the forbidden target.
        for (badRedirect in listOf(
            "https://github.com/redirect-http",
            "https://github.com/redirect-evil",
            "https://github.com/redirect-spoof",
            "https://github.com/redirect-proto-rel",
        )) {
            val err = http.downloadFile(
                url = badRedirect,
                userAgent = "runner-gt-android/0.1.1",
                destination = File(tempFolder.root, "blocked.apk"),
                onProgress = { _, _ -> },
            ).exceptionOrNull()
            assertTrue("Expected SecurityException for $badRedirect, got $err", err is SecurityException)
        }
        assertFalse(requestedUrls.any { it.contains("evil.example") || it.startsWith("http://") })

        // Redirect loop and oversized SHA256SUMS rejected.
        assertTrue(
            http.getTextAsset("https://github.com/redirect-loop", "runner-gt-android/0.1.1").isFailure,
        )
        assertTrue(
            http.getTextAsset("https://github.com/oversized-sums", "runner-gt-android/0.1.1").isFailure,
        )
        // Non-GitHub initial URL rejected before dialing.
        assertTrue(
            http.getLatestReleaseJson(url = "https://evil.example.com/releases/latest", userAgent = "runner-gt-android/0.1.1")
                .exceptionOrNull() is SecurityException,
        )
    }

    @Test
    fun okHttpUpdateClientCancelsBlockedExecuteAndBlockedStreamImmediatelyOnJobCancel() = runBlocking {
        // 1. Blocked inside call.execute()
        val enteredExecute = CountDownLatch(1)
        val releaseExecute = CountDownLatch(1)
        val executeCallRef = AtomicReference<Call?>(null)
        val executeClient = OkHttpUpdateHttpClient(
            baseClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    executeCallRef.set(chain.call())
                    enteredExecute.countDown()
                    releaseExecute.await(5, TimeUnit.SECONDS)
                    if (chain.call().isCanceled()) {
                        throw IOException("Canceled")
                    }
                    response(chain.request(), 200, "late", "application/octet-stream")
                }
                .build(),
            ioDispatcher = Dispatchers.IO,
        )

        val executeJob = launch(Dispatchers.Default) {
            executeClient.downloadFile(
                url = "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
                userAgent = "runner-gt-android/0.1.1",
                destination = File(tempFolder.root, "blocked-execute.apk"),
                onProgress = { _, _ -> },
            )
        }
        assertTrue("Interceptor should start", enteredExecute.await(5, TimeUnit.SECONDS))
        val activeExecuteCall = executeCallRef.get()!!
        assertFalse(activeExecuteCall.isCanceled())

        executeJob.cancel()
        assertTrue(
            "call.cancel() must run immediately while execute() is blocked",
            activeExecuteCall.isCanceled(),
        )
        releaseExecute.countDown()
        executeJob.join()
        assertTrue(executeJob.isCancelled)

        // 2. Blocked inside streaming response body read()
        val firstChunkRead = CountDownLatch(1)
        val releaseStream = CountDownLatch(1)
        val streamCallRef = AtomicReference<Call?>(null)
        val streamClient = OkHttpUpdateHttpClient(
            baseClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val call = chain.call()
                    streamCallRef.set(call)
                    val firstChunk = Buffer().writeUtf8("chunk-1")
                    val blockingSource = object : ForwardingSource(firstChunk) {
                        private var servedFirst = false
                        override fun read(sink: Buffer, byteCount: Long): Long {
                            if (!servedFirst) {
                                servedFirst = true
                                return super.read(sink, byteCount)
                            }
                            firstChunkRead.countDown()
                            releaseStream.await(5, TimeUnit.SECONDS)
                            if (call.isCanceled()) {
                                throw IOException("Canceled")
                            }
                            return -1L
                        }
                    }.buffer()
                    val body = object : ResponseBody() {
                        override fun contentType() = "application/octet-stream".toMediaType()
                        override fun contentLength(): Long = -1L
                        override fun source(): BufferedSource = blockingSource
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body)
                        .build()
                }
                .build(),
            ioDispatcher = Dispatchers.IO,
        )

        val streamJob = launch(Dispatchers.Default) {
            streamClient.downloadFile(
                url = "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
                userAgent = "runner-gt-android/0.1.1",
                destination = File(tempFolder.root, "blocked-stream.apk"),
                onProgress = { _, _ -> },
            )
        }
        assertTrue("Stream should block on second read", firstChunkRead.await(5, TimeUnit.SECONDS))
        val activeStreamCall = streamCallRef.get()!!
        assertFalse(activeStreamCall.isCanceled())

        streamJob.cancel()
        assertTrue(
            "call.cancel() must run immediately while response body read() is blocked",
            activeStreamCall.isCanceled(),
        )
        releaseStream.countDown()
        streamJob.join()
        assertTrue(streamJob.isCancelled)
    }

    private fun response(
        request: okhttp3.Request,
        code: Int,
        body: String,
        contentType: String,
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("OK")
        .body(body.toResponseBody(contentType.toMediaType()))
        .build()

    private fun redirect(
        request: okhttp3.Request,
        code: Int,
        location: String,
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("Found")
        .header("Location", location)
        .body("".toResponseBody("text/plain".toMediaType()))
        .build()
}
