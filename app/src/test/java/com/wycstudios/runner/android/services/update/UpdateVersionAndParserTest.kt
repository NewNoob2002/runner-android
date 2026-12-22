package com.wycstudios.runner.android.services.update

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

        assertEquals(v012, ReleaseVersion.parseFromApkFilename("runner-android-v0.1.2.apk"))
        assertNull(ReleaseVersion.parseFromApkFilename("runner-android-v0.1.2-unsigned.apk"))
        assertNull(ReleaseVersion.parseFromApkFilename("runner-android-v0.1.2-rc.1.apk"))
        assertNull(ReleaseVersion.parseFromApkFilename("other-v0.1.2.apk"))
    }

    @Test
    fun githubReleaseParserAcceptsSignedReleaseAndRejectsIneligiblePayloads() {
        val validJson = """
            {
              "tag_name": "v0.1.2",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/yicheng47/runner-android/releases/tag/v0.1.2",
              "published_at": "2026-12-22T01:00:00Z",
              "assets": [
                {
                  "name": "runner-android-v0.1.2-unsigned.apk",
                  "size": 19000000,
                  "browser_download_url": "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2-unsigned.apk"
                },
                {
                  "name": "runner-android-v0.1.2.apk",
                  "size": 19293798,
                  "browser_download_url": "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk"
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
        assertEquals(ReleaseVersion(0, 1, 2), release.version)
        assertEquals("v0.1.2", release.tagName)
        assertEquals("runner-android-v0.1.2.apk", release.apkAssetName)
        assertEquals(19293798L, release.apkSizeBytes)
        assertEquals("https://github.com/yicheng47/runner-android/releases/tag/v0.1.2", release.htmlUrl)

        // release-assets.githubusercontent.com is also allowed.
        val releaseAssetsHostJson = validJson.replace(
            "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
            "https://release-assets.githubusercontent.com/github-production-release-asset/runner-android-v0.1.2.apk",
        )
        assertTrue(GitHubReleaseParser.parseLatestRelease(releaseAssetsHostJson).getOrThrow() is ParsedGitHubRelease.Eligible)

        // Non-GitHub html_url falls back safely to the canonical GitHub tag URL.
        val badHtmlUrlJson = validJson.replace(
            "https://github.com/yicheng47/runner-android/releases/tag/v0.1.2",
            "https://evil.example.com/phish",
        )
        val fallbackRelease = (GitHubReleaseParser.parseLatestRelease(badHtmlUrlJson).getOrThrow() as ParsedGitHubRelease.Eligible).release
        assertEquals("https://github.com/yicheng47/runner-android/releases/tag/v0.1.2", fallbackRelease.htmlUrl)

        val ineligibleCases = listOf(
            "draft" to validJson.replace("\"draft\": false", "\"draft\": true"),
            "prerelease" to validJson.replace("\"prerelease\": false", "\"prerelease\": true"),
            "prerelease-tag" to validJson.replace("\"tag_name\": \"v0.1.2\"", "\"tag_name\": \"v0.1.2-rc.1\""),
            "only-unsigned" to """
                {
                  "tag_name": "v0.1.2",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {"name": "runner-android-v0.1.2-unsigned.apk", "size": 100, "browser_download_url": "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2-unsigned.apk"},
                    {"name": "SHA256SUMS.txt", "size": 95, "browser_download_url": "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/SHA256SUMS.txt"}
                  ]
                }
            """.trimIndent(),
            "missing-checksums" to """
                {
                  "tag_name": "v0.1.2",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {"name": "runner-android-v0.1.2.apk", "size": 100, "browser_download_url": "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk"}
                  ]
                }
            """.trimIndent(),
            "http-apk-url" to validJson.replace(
                "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
                "http://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
            ),
            "disallowed-apk-host" to validJson.replace(
                "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
                "https://github.com.evil.example/runner-android-v0.1.2.apk",
            ),
            "disallowed-checksums-host" to validJson.replace(
                "https://objects.githubusercontent.com/github-production-release-asset/SHA256SUMS.txt",
                "https://evil.example.com/SHA256SUMS.txt",
            ),
            "custom-port-url" to validJson.replace(
                "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
                "https://github.com:8443/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
            ),
            "userinfo-url" to validJson.replace(
                "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
                "https://user:pass@github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
            ),
            "path-traversal-name" to validJson.replace(
                "\"name\": \"runner-android-v0.1.2.apk\"",
                "\"name\": \"../runner-android-v0.1.2.apk\"",
            ),
        )
        for ((label, payload) in ineligibleCases) {
            assertEquals("Expected Ineligible for $label", ParsedGitHubRelease.Ineligible, GitHubReleaseParser.parseLatestRelease(payload).getOrThrow())
        }

        assertTrue(GitHubReleaseParser.parseLatestRelease("{not valid json").isFailure)
    }

    @Test
    fun sha256SumsParsingConstantTimeCompareAndSizeLimit() {
        val sampleFile = File(tempFolder.root, "runner-android-v0.1.2.apk")
        sampleFile.writeBytes("runner-signed-apk-bytes".toByteArray(Charsets.UTF_8))
        val digest = Sha256SumsParser.computeFileSha256Hex(sampleFile)
        assertEquals(64, digest.length)

        val sums = """
            # Release checksums
            ${"a".repeat(64)}  other-file.txt
            ${digest.uppercase()}  runner-android-v0.1.2.apk
        """.trimIndent()
        val parsed = Sha256SumsParser.findExpectedSha256(sums, "runner-android-v0.1.2.apk")
        assertEquals(digest, parsed)

        // Binary-mode *filename and ./filename also parse cleanly.
        assertEquals(digest, Sha256SumsParser.findExpectedSha256("$digest *runner-android-v0.1.2.apk\r\n", "runner-android-v0.1.2.apk"))
        assertEquals(digest, Sha256SumsParser.findExpectedSha256("$digest  ./runner-android-v0.1.2.apk", "runner-android-v0.1.2.apk"))

        // Subdirectory traversal, missing entry, malformed hex, and >64 KiB rejected.
        assertNull(Sha256SumsParser.findExpectedSha256("$digest  sub/runner-android-v0.1.2.apk", "runner-android-v0.1.2.apk"))
        assertNull(Sha256SumsParser.findExpectedSha256(sums, "missing.apk"))
        assertNull(Sha256SumsParser.findExpectedSha256("not-a-hash  runner-android-v0.1.2.apk", "runner-android-v0.1.2.apk"))
        val oversized = "$digest  runner-android-v0.1.2.apk\n" + " ".repeat(Sha256SumsParser.MAX_CHECKSUMS_BYTES + 1)
        assertNull(Sha256SumsParser.findExpectedSha256(oversized, "runner-android-v0.1.2.apk"))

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
                "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk" -> {
                    redirect(req, 302, "https://release-assets.githubusercontent.com/asset/123.apk")
                }
                "https://release-assets.githubusercontent.com/asset/123.apk" -> {
                    response(req, 200, "apk-payload-bytes", "application/octet-stream")
                }
                "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/SHA256SUMS.txt" -> {
                    redirect(req, 302, "https://objects.githubusercontent.com/asset/SHA256SUMS.txt")
                }
                "https://objects.githubusercontent.com/asset/SHA256SUMS.txt" -> {
                    response(req, 200, "${"a".repeat(64)}  runner-android-v0.1.2.apk\n", "text/plain")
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

        val apiResp = http.getLatestReleaseJson(userAgent = "runner-android/0.1.1").getOrThrow()
        assertTrue(apiResp is UpdateHttpResponse.Success)
        assertNotNull(capturedApiHeaders)
        assertEquals("application/vnd.github+json", capturedApiHeaders!!["Accept"])
        assertEquals("2022-11-28", capturedApiHeaders!!["X-GitHub-Api-Version"])
        assertEquals("runner-android/0.1.1", capturedApiHeaders!!["User-Agent"])

        val apkOut = File(tempFolder.root, "out.apk")
        val progressEvents = mutableListOf<Pair<Long, Long?>>()
        val written = http.downloadFile(
            url = "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
            userAgent = "runner-android/0.1.1",
            destination = apkOut,
            onProgress = { d, t -> progressEvents.add(d to t) },
        ).getOrThrow()
        assertEquals("apk-payload-bytes".length.toLong(), written)
        assertEquals("apk-payload-bytes", apkOut.readText())
        assertTrue(progressEvents.isNotEmpty())
        assertEquals(written, progressEvents.last().first)

        val sums = http.getTextAsset(
            url = "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/SHA256SUMS.txt",
            userAgent = "runner-android/0.1.1",
        ).getOrThrow()
        assertTrue(sums.contains("runner-android-v0.1.2.apk"))

        // All disallowed redirects must fail with SecurityException and never dial the forbidden target.
        for (badRedirect in listOf(
            "https://github.com/redirect-http",
            "https://github.com/redirect-evil",
            "https://github.com/redirect-spoof",
            "https://github.com/redirect-proto-rel",
        )) {
            val err = http.downloadFile(
                url = badRedirect,
                userAgent = "runner-android/0.1.1",
                destination = File(tempFolder.root, "blocked.apk"),
                onProgress = { _, _ -> },
            ).exceptionOrNull()
            assertTrue("Expected SecurityException for $badRedirect, got $err", err is SecurityException)
        }
        assertFalse(requestedUrls.any { it.contains("evil.example") || it.startsWith("http://") })

        // Redirect loop and oversized SHA256SUMS rejected.
        assertTrue(
            http.getTextAsset("https://github.com/redirect-loop", "runner-android/0.1.1").isFailure,
        )
        assertTrue(
            http.getTextAsset("https://github.com/oversized-sums", "runner-android/0.1.1").isFailure,
        )
        // Non-GitHub initial URL rejected before dialing.
        assertTrue(
            http.getLatestReleaseJson(url = "https://evil.example.com/releases/latest", userAgent = "runner-android/0.1.1")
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
                url = "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
                userAgent = "runner-android/0.1.1",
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
                url = "https://github.com/yicheng47/runner-android/releases/download/v0.1.2/runner-android-v0.1.2.apk",
                userAgent = "runner-android/0.1.1",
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
