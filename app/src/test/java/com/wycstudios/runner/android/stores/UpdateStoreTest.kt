package com.wycstudios.runner.android.stores

import com.wycstudios.runner.android.services.update.ApkPackageVerifier
import com.wycstudios.runner.android.services.update.ApkVerificationResult
import com.wycstudios.runner.android.services.update.InstallLaunchResult
import com.wycstudios.runner.android.services.update.NightlyVersion
import com.wycstudios.runner.android.services.update.ReleaseChannel
import com.wycstudios.runner.android.services.update.Sha256SumsParser
import com.wycstudios.runner.android.services.update.UpdateHttpClient
import com.wycstudios.runner.android.services.update.UpdateHttpResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeUpdateHttpClient : UpdateHttpClient {
        val latestCalls = AtomicInteger(0)
        val checksumsCalls = AtomicInteger(0)
        val downloadCalls = AtomicInteger(0)

        var latestHandler: suspend (String, String) -> Result<UpdateHttpResponse> = { _, _ ->
            Result.success(UpdateHttpResponse.NotFound())
        }
        var checksumsHandler: suspend (String, String, Long) -> Result<String> = { _, _, _ ->
            Result.failure(IOException("checksums handler not configured"))
        }
        var downloadHandler: suspend (String, String, File, (Long, Long?) -> Unit) -> Result<Long> = { _, _, _, _ ->
            Result.failure(IOException("download handler not configured"))
        }

        override suspend fun getLatestReleaseJson(url: String, userAgent: String): Result<UpdateHttpResponse> {
            latestCalls.incrementAndGet()
            return latestHandler(url, userAgent)
        }

        override suspend fun getTextAsset(url: String, userAgent: String, maxBytes: Long): Result<String> {
            checksumsCalls.incrementAndGet()
            return checksumsHandler(url, userAgent, maxBytes)
        }

        override suspend fun downloadFile(
            url: String,
            userAgent: String,
            destination: File,
            onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        ): Result<Long> {
            downloadCalls.incrementAndGet()
            return downloadHandler(url, userAgent, destination, onProgress)
        }
    }

    private fun releaseJson(
        version: String,
        apkSize: Long = 18_400_000L,
        unsignedOnly: Boolean = false,
    ): String {
        val apkName = if (unsignedOnly) "runner-gt-android-v$version-unsigned.apk" else "runner-gt-android-v$version.apk"
        return """
            {
              "tag_name": "v$version",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/NewNoob2002/runner-android/releases/tag/v$version",
              "assets": [
                {
                  "name": "$apkName",
                  "size": $apkSize,
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v$version/$apkName"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 96,
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/v$version/SHA256SUMS.txt"
                }
              ]
            }
        """.trimIndent()
    }

    private fun nightlyReleaseJson(
        vararg builds: Pair<String, String>,
        apkSize: Long = 19_293_798L,
    ): String {
        val apkEntries = builds.joinToString(",\n") { (sha, stamp) ->
            val apkName = "runner-gt-android-nightly.$sha.$stamp.apk"
            """
                {
                  "name": "$apkName",
                  "size": $apkSize,
                  "state": "uploaded",
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/$apkName"
                }
            """.trimIndent()
        }
        return """
            {
              "tag_name": "nightly",
              "draft": false,
              "prerelease": true,
              "html_url": "https://github.com/NewNoob2002/runner-android/releases/tag/nightly",
              "assets": [
                $apkEntries,
                {
                  "name": "SHA256SUMS.txt",
                  "size": 210,
                  "state": "uploaded",
                  "browser_download_url": "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt"
                }
              ]
            }
        """.trimIndent()
    }

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString(separator = "") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }

    private fun TestScope.newStore(
        http: FakeUpdateHttpClient,
        prefsDir: File = tempFolder.newFolder(),
        updatesDir: File = tempFolder.newFolder(),
        channel: ReleaseChannel = ReleaseChannel.Production,
        installedVersion: String = "0.1.1",
        installedVersionCode: Int = 1,
        installedBuildStamp: String = "",
        installedBuildSha: String = "",
        enabled: Boolean = true,
        clockMs: () -> Long = { 1_766_000_000_000L },
        canInstall: () -> Boolean = { true },
        apkPackageVerifier: ApkPackageVerifier = ApkPackageVerifier { ApkVerificationResult.Verified },
    ): Pair<UpdateStore, PreferencesStore> {
        val prefs = PreferencesStore(prefsDir, defaultDeviceName = "Pixel 9")
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = UpdateStore(
            preferencesStore = prefs,
            httpClient = http,
            updatesDir = updatesDir,
            scope = backgroundScope,
            enabled = enabled,
            releaseChannel = channel,
            installedVersionName = installedVersion,
            installedVersionCode = installedVersionCode,
            installedBuildStamp = installedBuildStamp,
            installedBuildSha = installedBuildSha,
            clockMs = clockMs,
            ioDispatcher = dispatcher,
            canRequestPackageInstallsProvider = canInstall,
            apkPackageVerifier = apkPackageVerifier,
        )
        return store to prefs
    }

    @Test
    fun foregroundThrottleManualBypassAndErrorSurfacing() = runTest {
        val now = AtomicLong(1_766_000_000_000L)
        val http = FakeUpdateHttpClient()
        val (store, prefs) = newStore(http, clockMs = { now.get() })

        // Background offline fails silently and does not advance lastUpdateCheckEpochMs.
        http.latestHandler = { _, _ -> Result.failure(IOException("offline")) }
        store.maybeCheckOnForeground()?.join()
        assertEquals(1, http.latestCalls.get())
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)
        assertEquals(0L, prefs.current.lastUpdateCheckEpochMs)

        // Background HTTP 403 rate-limit also fails silently.
        http.latestHandler = { _, _ -> Result.success(UpdateHttpResponse.RateLimited(403)) }
        store.maybeCheckOnForeground()?.join()
        assertEquals(2, http.latestCalls.get())
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)
        assertEquals(0L, prefs.current.lastUpdateCheckEpochMs)

        // Manual check surfaces explicit failure and retry re-checks.
        store.checkNow()?.join()
        assertEquals(3, http.latestCalls.get())
        val failed = store.state.value.stage as UpdateStage.Failed
        assertNull(failed.failedRelease)
        assertTrue(failed.message.contains("rate-limited", ignoreCase = true))

        // Recovery via retry succeeds and records timestamp.
        http.latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.1"))) }
        store.retry()?.join()
        assertEquals(4, http.latestCalls.get())
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)
        assertEquals(now.get(), prefs.current.lastUpdateCheckEpochMs)
        assertEquals(now.get(), store.state.value.lastCheckedEpochMs)

        // Within 24 hours, foreground check is throttled.
        now.addAndGet(UpdateStore.AUTO_CHECK_INTERVAL_MS - 60_000L)
        assertNull(store.maybeCheckOnForeground())
        assertEquals(4, http.latestCalls.get())

        // Manual check bypasses the 24-hour throttle immediately.
        val gate = CompletableDeferred<Unit>()
        http.latestHandler = { _, _ ->
            gate.await()
            Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2")))
        }
        val manualJob = store.checkNow()!!
        runCurrent()
        assertEquals(UpdateStage.Checking, store.state.value.stage)
        gate.complete(Unit)
        manualJob.join()
        assertEquals(5, http.latestCalls.get())
        assertTrue(store.state.value.stage is UpdateStage.Available)
        assertTrue(store.showSettingsDot)
        assertEquals("v0.1.2", store.settingsBadgeVersion)

        // After 24h, a background offline error preserves the last-known Available release silently.
        now.addAndGet(UpdateStore.AUTO_CHECK_INTERVAL_MS + 1_000L)
        http.latestHandler = { _, _ -> Result.failure(IOException("timeout")) }
        store.maybeCheckOnForeground()?.join()
        assertEquals(6, http.latestCalls.get())
        assertTrue(store.state.value.stage is UpdateStage.Available)
        assertTrue(store.showSettingsDot)
    }

    @Test
    fun downloadProgressCancelChecksumVerifyMismatchAndDiscard() = runTest {
        val updatesDir = tempFolder.newFolder("updates")
        val http = FakeUpdateHttpClient()
        val apkBytes = "valid-signed-apk-content-for-v0.1.2".toByteArray(Charsets.UTF_8)
        val validSha = sha256Of(apkBytes)
        http.latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2", apkSize = apkBytes.size.toLong()))) }

        val (store, _) = newStore(http, updatesDir = updatesDir)
        store.checkNow()?.join()
        assertTrue(store.state.value.stage is UpdateStage.Available)

        // 1. Download progress + cancel deletes .part and returns cleanly to Available.
        val pauseDownload = CompletableDeferred<Unit>()
        val startedDownload = CompletableDeferred<Unit>()
        http.downloadHandler = { _, _, dest, onProgress ->
            dest.writeBytes(apkBytes.copyOfRange(0, 10))
            onProgress(10L, apkBytes.size.toLong())
            startedDownload.complete(Unit)
            pauseDownload.await()
            Result.success(apkBytes.size.toLong())
        }
        val cancelJob = store.downloadUpdate()!!
        startedDownload.await()
        runCurrent()
        val downloading = store.state.value.stage as UpdateStage.Downloading
        assertEquals(10L, downloading.downloadedBytes)
        assertEquals(apkBytes.size.toLong(), downloading.totalBytes)
        val partFilesBeforeCancel = updatesDir.listFiles()?.filter { it.name.endsWith(".part") }.orEmpty()
        assertEquals(1, partFilesBeforeCancel.size)

        store.cancelDownload()
        cancelJob.join()
        val partFilesAfterCancel = updatesDir.listFiles()?.filter { it.name.endsWith(".part") }.orEmpty()
        assertTrue("Cancelling download must delete .part file", partFilesAfterCancel.isEmpty())
        assertTrue(store.state.value.stage is UpdateStage.Available)

        // 2. Checksum mismatch deletes downloaded APK and transitions to Failed.
        http.downloadHandler = { _, _, dest, onProgress ->
            dest.writeBytes(apkBytes)
            onProgress(apkBytes.size.toLong(), null) // also covers indeterminate totalBytes == null
            Result.success(apkBytes.size.toLong())
        }
        http.checksumsHandler = { _, _, _ ->
            Result.success("${"0".repeat(64)}  runner-gt-android-v0.1.2.apk\n")
        }
        store.downloadUpdate()?.join()
        val mismatchStage = store.state.value.stage as UpdateStage.Failed
        assertEquals("Download failed · Checksum mismatch", mismatchStage.message)
        assertNotNull(mismatchStage.failedRelease)
        val finalApk = File(updatesDir, "runner-gt-android-v0.1.2.apk")
        assertFalse("Mismatched APK must be deleted immediately", finalApk.exists())

        // 3. Retry with matching SHA-256 passes through Verifying -> ReadyToInstall and queues install request.
        val verifyGate = CompletableDeferred<Unit>()
        val enteredVerify = CompletableDeferred<Unit>()
        http.checksumsHandler = { _, _, _ ->
            enteredVerify.complete(Unit)
            verifyGate.await()
            Result.success("${validSha.uppercase()}  runner-gt-android-v0.1.2.apk\n")
        }
        val retryJob = store.retry()!!
        enteredVerify.await()
        runCurrent()
        assertTrue(store.state.value.stage is UpdateStage.Verifying)
        verifyGate.complete(Unit)
        retryJob.join()

        val ready = store.state.value.stage as UpdateStage.ReadyToInstall
        assertEquals(finalApk, ready.apkFile)
        assertTrue(finalApk.isFile)
        assertEquals(validSha, Sha256SumsParser.computeFileSha256Hex(finalApk))
        assertEquals(finalApk, store.consumeInstallRequest())
        assertNull(store.consumeInstallRequest())

        // 4. Discard deletes verified APK and returns to Available.
        store.discardDownloadedApk()
        assertFalse(finalApk.exists())
        assertTrue(store.state.value.stage is UpdateStage.Available)
    }

    @Test
    fun skipPersistsAcrossRecreationHidesChromeAndReShowsForNewerVersion() = runTest {
        val prefsDir = tempFolder.newFolder("skip-prefs")
        val updatesDir = tempFolder.newFolder("skip-updates")
        val http = FakeUpdateHttpClient()
        http.latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2"))) }

        val (firstStore, prefs) = newStore(http, prefsDir = prefsDir, updatesDir = updatesDir)
        firstStore.checkNow()?.join()
        assertTrue(firstStore.showSettingsDot)
        assertEquals("v0.1.2", firstStore.settingsBadgeVersion)

        firstStore.skipAvailableVersion()
        assertEquals("0.1.2", prefs.current.skippedUpdateVersion)
        assertTrue(firstStore.state.value.stage is UpdateStage.Skipped)
        assertFalse(firstStore.showSettingsDot)
        assertNull(firstStore.settingsBadgeVersion)

        val (restartedStore, _) = newStore(http, prefsDir = prefsDir, updatesDir = updatesDir)
        assertTrue(restartedStore.state.value.stage is UpdateStage.Skipped)
        assertFalse(restartedStore.showSettingsDot)
        assertNull(restartedStore.settingsBadgeVersion)
        assertNull(restartedStore.maybeCheckOnForeground())

        // Downloading a skipped version still works inside About; cancelling returns to Skipped.
        val hold = CompletableDeferred<Unit>()
        val began = CompletableDeferred<Unit>()
        http.downloadHandler = { _, _, dest, _ ->
            dest.writeBytes(byteArrayOf(1, 2, 3))
            began.complete(Unit)
            hold.await()
            Result.success(3L)
        }
        val dlJob = restartedStore.downloadUpdate()!!
        began.await()
        runCurrent()
        assertTrue(restartedStore.state.value.stage is UpdateStage.Downloading)
        assertFalse(restartedStore.showSettingsDot)
        assertNull(restartedStore.settingsBadgeVersion)
        restartedStore.cancelDownload()
        dlJob.join()
        assertTrue(restartedStore.state.value.stage is UpdateStage.Skipped)

        // Strictly newer v0.1.3 re-shows dot and About badge.
        http.latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.3"))) }
        restartedStore.checkNow()?.join()
        assertTrue(restartedStore.state.value.stage is UpdateStage.Available)
        assertTrue(restartedStore.showSettingsDot)
        assertEquals("v0.1.3", restartedStore.settingsBadgeVersion)
    }

    @Test
    fun startupCleansStaleFilesAndNeverInstallsUnverifiedCachedApkAfterProcessDeath() = runTest {
        val updatesDir = tempFolder.newFolder("startup-cleanup")
        val stalePart = File(updatesDir, "runner-gt-android-v0.1.2.apk.part").apply { writeText("partial") }
        val olderApk = File(updatesDir, "runner-gt-android-v0.1.0.apk").apply { writeText("old") }
        val sameApk = File(updatesDir, "runner-gt-android-v0.1.1.apk").apply { writeText("same") }
        val unsignedApk = File(updatesDir, "runner-gt-android-v0.1.2-unsigned.apk").apply { writeText("unsigned") }
        val unverifiedNewerApk = File(updatesDir, "runner-gt-android-v0.1.2.apk").apply { writeText("tampered-from-prior-process") }

        val http = FakeUpdateHttpClient()
        http.latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2"))) }
        val (store, _) = newStore(http, updatesDir = updatesDir, installedVersion = "0.1.1")

        // Startup cleanup removed .part, <= installed APKs, and non-matching APKs.
        assertFalse(stalePart.exists())
        assertFalse(olderApk.exists())
        assertFalse(sameApk.exists())
        assertFalse(unsignedApk.exists())

        // Pre-existing newer APK is NEVER promoted to ReadyToInstall or handed to installer.
        assertTrue(unverifiedNewerApk.exists())
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)
        store.installReadyApk()
        store.onActivityResumed(canRequestPackageInstalls = true)
        assertNull(store.consumeInstallRequest())

        // Discovering v0.1.2 enters Available (not ReadyToInstall), requiring fresh download + SHA-256 check.
        store.checkNow()?.join()
        assertTrue(store.state.value.stage is UpdateStage.Available)
        store.installReadyApk()
        assertNull(store.consumeInstallRequest())
    }

    @Test
    fun onResumeLaunchesVerifiedApkOnceAfterUnknownSourcesGrantWithoutRedownloading() = runTest {
        val updatesDir = tempFolder.newFolder("resume-handoff")
        val canInstall = AtomicBoolean(false)
        val apkBytes = "verified-apk-for-resume-handoff".toByteArray(Charsets.UTF_8)
        val sha = sha256Of(apkBytes)

        val http = FakeUpdateHttpClient().apply {
            latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2", apkSize = apkBytes.size.toLong()))) }
            downloadHandler = { _, _, dest, onProgress ->
                dest.writeBytes(apkBytes)
                onProgress(apkBytes.size.toLong(), apkBytes.size.toLong())
                Result.success(apkBytes.size.toLong())
            }
            checksumsHandler = { _, _, _ -> Result.success("$sha  runner-gt-android-v0.1.2.apk\n") }
        }

        val (store, _) = newStore(http, updatesDir = updatesDir, canInstall = { canInstall.get() })
        store.checkNow()?.join()
        store.downloadUpdate()?.join()
        assertEquals(1, http.downloadCalls.get())

        // Initial automatic handoff opens Unknown App Sources Settings because permission is off.
        val firstApk = store.consumeInstallRequest()
        assertNotNull(firstApk)
        store.onInstallLaunchResult(InstallLaunchResult.OpenedUnknownSourcesSettings)

        // User backs out without enabling permission -> no install request, stays ReadyToInstall.
        store.onActivityResumed()
        assertNull(store.consumeInstallRequest())
        assertTrue(store.state.value.stage is UpdateStage.ReadyToInstall)

        // User taps Install update again -> opens settings -> enables permission -> ON_RESUME fires.
        store.installReadyApk()
        assertEquals(firstApk, store.consumeInstallRequest())
        store.onInstallLaunchResult(InstallLaunchResult.OpenedUnknownSourcesSettings)

        canInstall.set(true)
        store.onActivityResumed()
        val resumedApk = store.consumeInstallRequest()
        assertEquals(firstApk, resumedApk)
        assertEquals("Resume handoff must not re-download verified APK", 1, http.downloadCalls.get())

        // Subsequent resume (e.g. user dismissed system install confirmation) does not loop.
        store.onInstallLaunchResult(InstallLaunchResult.LaunchedInstaller)
        store.onActivityResumed()
        assertNull(store.consumeInstallRequest())
    }

    @Test
    fun noArgResumeOnlyQueriesPermissionWhenEnabledAndAwaitingGrant() = runTest {
        val updatesDir = tempFolder.newFolder("resume-provider-count")
        val canInstall = AtomicBoolean(false)
        val providerCalls = AtomicInteger(0)
        val apkBytes = "verified-apk-for-provider-count".toByteArray(Charsets.UTF_8)
        val sha = sha256Of(apkBytes)
        val http = FakeUpdateHttpClient().apply {
            latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2", apkSize = apkBytes.size.toLong()))) }
            downloadHandler = { _, _, dest, onProgress ->
                dest.writeBytes(apkBytes)
                onProgress(apkBytes.size.toLong(), apkBytes.size.toLong())
                Result.success(apkBytes.size.toLong())
            }
            checksumsHandler = { _, _, _ -> Result.success("$sha  runner-gt-android-v0.1.2.apk\n") }
        }
        val (store, _) = newStore(
            http = http,
            updatesDir = updatesDir,
            canInstall = {
                providerCalls.incrementAndGet()
                canInstall.get()
            },
        )

        // Normal resumes without awaiting permission never query PackageManager.
        store.onActivityResumed()
        assertEquals(0, providerCalls.get())

        store.checkNow()?.join()
        store.downloadUpdate()?.join()
        assertNotNull(store.consumeInstallRequest())
        store.onActivityResumed()
        assertEquals(0, providerCalls.get())

        // After Opening Unknown Sources Settings, no-arg onActivityResumed queries provider exactly once.
        store.onInstallLaunchResult(InstallLaunchResult.OpenedUnknownSourcesSettings)
        canInstall.set(true)
        store.onActivityResumed()
        assertEquals(1, providerCalls.get())
        assertNotNull(store.consumeInstallRequest())

        // Subsequent resumes do not re-query provider.
        store.onActivityResumed()
        assertEquals(1, providerCalls.get())
    }

    @Test
    fun restartWithin24HoursRestoresDiscoveredAndSkippedReleaseAndKeepsRollbacksQuiet() = runTest {
        val now = AtomicLong(1_766_000_000_000L)
        val prefsDir = tempFolder.newFolder("restart-24h-prefs")
        val updatesDir = tempFolder.newFolder("restart-24h-updates")
        val apkBytes = "direct-download-after-restart".toByteArray(Charsets.UTF_8)
        val sha = sha256Of(apkBytes)

        val http = FakeUpdateHttpClient().apply {
            latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2", apkSize = apkBytes.size.toLong()))) }
            downloadHandler = { _, _, dest, onProgress ->
                dest.writeBytes(apkBytes)
                onProgress(apkBytes.size.toLong(), apkBytes.size.toLong())
                Result.success(apkBytes.size.toLong())
            }
            checksumsHandler = { _, _, _ -> Result.success("$sha  runner-gt-android-v0.1.2.apk\n") }
        }

        // 1. Foreground discovery caches release metadata.
        val (firstStore, _) = newStore(http, prefsDir = prefsDir, updatesDir = updatesDir, installedVersion = "0.1.0", clockMs = { now.get() })
        firstStore.maybeCheckOnForeground()?.join()
        assertEquals(1, http.latestCalls.get())
        assertTrue(firstStore.state.value.stage is UpdateStage.Available)

        // Leave an unverified APK on disk to confirm restart never trusts it.
        File(updatesDir, "runner-gt-android-v0.1.2.apk").writeText("unverified-pre-restart")

        // 2. Restart inside 24h: restores Available without hitting network, allows direct Download.
        now.addAndGet(5 * 60_000L)
        val (restoredAvailable, _) = newStore(http, prefsDir = prefsDir, updatesDir = updatesDir, installedVersion = "0.1.0", clockMs = { now.get() })
        assertTrue(restoredAvailable.state.value.stage is UpdateStage.Available)
        assertTrue(restoredAvailable.showSettingsDot)
        assertEquals("v0.1.2", restoredAvailable.settingsBadgeVersion)
        assertNull(restoredAvailable.consumeInstallRequest())
        assertNull(restoredAvailable.maybeCheckOnForeground())
        assertEquals(1, http.latestCalls.get())

        // 3. Skip v0.1.2, then restart inside 24h: restores Skipped with hidden chrome and working direct Download.
        restoredAvailable.skipAvailableVersion()
        now.addAndGet(5 * 60_000L)
        val (restoredSkipped, _) = newStore(http, prefsDir = prefsDir, updatesDir = updatesDir, installedVersion = "0.1.0", clockMs = { now.get() })
        assertTrue(restoredSkipped.state.value.stage is UpdateStage.Skipped)
        assertFalse(restoredSkipped.showSettingsDot)
        assertNull(restoredSkipped.settingsBadgeVersion)
        assertNull(restoredSkipped.maybeCheckOnForeground())
        assertEquals(1, http.latestCalls.get())

        val directDownload = restoredSkipped.downloadUpdate()
        assertNotNull("Direct download from restored Skipped release must work", directDownload)
        directDownload!!.join()
        assertTrue(restoredSkipped.state.value.stage is UpdateStage.ReadyToInstall)
        assertEquals(1, http.downloadCalls.get())

        // 4. Rollback below skipped version stays quiet (skipped 0.2.0, installed 0.1.0, latest 0.1.1).
        val (rollbackStore, rollbackPrefs) = newStore(http, installedVersion = "0.1.0", clockMs = { now.get() })
        rollbackPrefs.setSkippedUpdateVersion("0.2.0")
        http.latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.1"))) }
        rollbackStore.checkNow()?.join()
        assertTrue(rollbackStore.state.value.stage is UpdateStage.Skipped)
        assertFalse(rollbackStore.showSettingsDot)
        assertNull(rollbackStore.settingsBadgeVersion)

        // 5. Successful ineligible check clears cached release so subsequent restart starts UpToDate.
        http.latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2", unsignedOnly = true))) }
        restoredSkipped.checkNow()?.join()
        assertEquals(UpdateStage.UpToDate, restoredSkipped.state.value.stage)
        val (afterIneligibleRestart, _) = newStore(http, prefsDir = prefsDir, updatesDir = updatesDir, installedVersion = "0.1.0", clockMs = { now.get() })
        assertEquals(UpdateStage.UpToDate, afterIneligibleRestart.state.value.stage)
        assertFalse(afterIneligibleRestart.showSettingsDot)

        // 6. Tampered cached release in preferences.json is ignored and cleared on startup.
        val tamperedPrefsDir = tempFolder.newFolder("tampered-cache-prefs")
        PreferencesStore(tamperedPrefsDir).recordUpdateCheckResult(
            epochMs = now.get(),
            cachedRelease = CachedUpdateRelease(
                tagName = "v0.1.2",
                htmlUrl = "https://github.com/NewNoob2002/runner-android/releases/tag/v0.1.2",
                apkAssetName = "runner-gt-android-v0.1.2.apk",
                apkDownloadUrl = "https://evil.example.com/runner-gt-android-v0.1.2.apk",
                apkSizeBytes = 100L,
                checksumsDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/SHA256SUMS.txt",
            ),
        )
        val (tamperedStore, tamperedPrefs) = newStore(http, prefsDir = tamperedPrefsDir, installedVersion = "0.1.0")
        assertEquals(UpdateStage.UpToDate, tamperedStore.state.value.stage)
        assertNull(tamperedPrefs.current.cachedUpdateRelease)
    }

    @Test
    fun evictedApkDuringVerificationAndPreferencesIoErrorsFailSafelyWithoutUncaughtExceptions() = runTest {
        val updatesDir = tempFolder.newFolder("evict-verify")
        val apkBytes = "apk-to-be-evicted-mid-verify".toByteArray(Charsets.UTF_8)
        val sha = sha256Of(apkBytes)
        val finalApk = File(updatesDir, "runner-gt-android-v0.1.2.apk")
        var evictOnce = true

        val http = FakeUpdateHttpClient().apply {
            latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2", apkSize = apkBytes.size.toLong()))) }
            downloadHandler = { _, _, dest, onProgress ->
                dest.writeBytes(apkBytes)
                onProgress(apkBytes.size.toLong(), apkBytes.size.toLong())
                Result.success(apkBytes.size.toLong())
            }
            checksumsHandler = { _, _, _ ->
                if (evictOnce) {
                    evictOnce = false
                    assertTrue(finalApk.delete())
                }
                Result.success("$sha  runner-gt-android-v0.1.2.apk\n")
            }
        }

        val (store, _) = newStore(http, updatesDir = updatesDir)
        store.checkNow()?.join()

        // Eviction during verification must transition cleanly to retryable Failed with no install request.
        store.downloadUpdate()?.join()
        val failed = store.state.value.stage as UpdateStage.Failed
        assertNotNull(failed.failedRelease)
        assertNull(store.consumeInstallRequest())

        // Active job must be cleared so retry() immediately recovers and reaches ReadyToInstall.
        store.retry()?.join()
        assertTrue(store.state.value.stage is UpdateStage.ReadyToInstall)
        assertEquals(finalApk, store.consumeInstallRequest())

        // Read-only prefs directory (simulated via regular file in place of rootDir) must not crash silent check or skip.
        val blockedPrefsRoot = File(tempFolder.root, "not-a-directory").apply { writeText("occupied") }
        val (unwritableStore, _) = newStore(http, prefsDir = blockedPrefsRoot)
        unwritableStore.maybeCheckOnForeground()?.join()
        assertTrue(unwritableStore.state.value.stage is UpdateStage.Available)
        unwritableStore.skipAvailableVersion()
        assertTrue(unwritableStore.state.value.stage is UpdateStage.Skipped)
        assertFalse(unwritableStore.showSettingsDot)
        assertNull(unwritableStore.settingsBadgeVersion)
    }

    @Test
    fun disabledUpdaterFlagIsCompleteNoOp() = runTest {
        val updatesDir = tempFolder.newFolder("disabled-updates")
        val existingPart = File(updatesDir, "runner-gt-android-v0.1.2.apk.part").apply { writeText("keep") }
        val http = FakeUpdateHttpClient()
        val (store, prefs) = newStore(
            http = http,
            updatesDir = updatesDir,
            enabled = false,
            canInstall = { error("canRequestPackageInstallsProvider must never run when updater is disabled") },
        )

        assertFalse(store.state.value.enabled)
        assertFalse(store.showSettingsDot)
        assertNull(store.settingsBadgeVersion)
        assertTrue(existingPart.exists())

        assertNull(store.maybeCheckOnForeground())
        assertNull(store.checkNow())
        assertNull(store.downloadUpdate())
        assertNull(store.retry())
        store.cancelDownload()
        store.skipAvailableVersion()
        store.discardDownloadedApk()
        store.installReadyApk()
        store.onInstallLaunchResult(InstallLaunchResult.OpenedUnknownSourcesSettings)
        store.onActivityResumed()
        assertNull(store.consumeInstallRequest())

        assertEquals(0, http.latestCalls.get())
        assertEquals(0, http.checksumsCalls.get())
        assertEquals(0, http.downloadCalls.get())
        assertEquals(0L, prefs.current.lastUpdateCheckEpochMs)
        assertNull(prefs.current.skippedUpdateVersion)
    }

    @Test
    fun stableChannelIgnoresNightlyPrereleasePayloads() = runTest {
        val http = FakeUpdateHttpClient().apply {
            latestHandler = { url, _ ->
                assertEquals(UpdateHttpClient.LATEST_RELEASE_URL, url)
                Result.success(UpdateHttpResponse.Success(nightlyReleaseJson("def5678" to "20261222.1500")))
            }
        }
        val (store, _) = newStore(http, channel = ReleaseChannel.Production, installedVersion = "0.1.0")
        store.checkNow()?.join()
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)
        assertFalse(store.showSettingsDot)
        assertNull(store.settingsBadgeVersion)
    }

    @Test
    fun nightlyUsesSixHourThrottleTagsEndpointStampOrderingAnd404Safety() = runTest {
        val now = AtomicLong(1_766_000_000_000L)
        val capturedUrls = mutableListOf<String>()
        val http = FakeUpdateHttpClient().apply {
            latestHandler = { url, _ ->
                capturedUrls.add(url)
                Result.success(UpdateHttpResponse.NotFound())
            }
        }
        val (store, prefs) = newStore(
            http = http,
            channel = ReleaseChannel.Nightly,
            installedVersion = "nightly.abc1234.20261222.1400",
            installedVersionCode = 29_965_800,
            installedBuildStamp = "20261222.1400",
            installedBuildSha = "ABC1234",
            clockMs = { now.get() },
        )

        // UI state labels match Nightly spec.
        assertEquals("Runner GT Nightly (abc1234)", store.state.value.settingsAboutSubtitle)
        assertEquals("Nightly (abc1234)", store.state.value.aboutHeroInstalledPill)
        assertEquals("Nightly (abc1234)", store.state.value.detailsInstalledVersion)
        assertEquals("20261222.1400 (29965800)", store.state.value.detailsBuildValue)
        assertEquals("Nightly", store.state.value.detailsChannelValue)

        // HTTP 404 (pre-merge before nightly release exists) resolves cleanly to UpToDate with timestamp.
        store.checkNow()?.join()
        assertEquals(listOf(UpdateHttpClient.NIGHTLY_RELEASE_URL), capturedUrls)
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)
        assertEquals(now.get(), prefs.current.lastUpdateCheckEpochMs)

        // Within 6 hours, foreground check is throttled.
        now.addAndGet(UpdateStore.NIGHTLY_AUTO_CHECK_INTERVAL_MS - 60_000L)
        assertNull(store.maybeCheckOnForeground())
        assertEquals(1, http.latestCalls.get())

        // After 6 hours (well before Stable's 24h), foreground check runs.
        now.addAndGet(61_000L)
        http.latestHandler = { url, _ ->
            capturedUrls.add(url)
            // Equal stamp with different SHA -> still UpToDate.
            Result.success(UpdateHttpResponse.Success(nightlyReleaseJson("9999999" to "20261222.1400")))
        }
        store.maybeCheckOnForeground()?.join()
        assertEquals(2, http.latestCalls.get())
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)

        // Older stamp -> UpToDate.
        http.latestHandler = { _, _ ->
            Result.success(UpdateHttpResponse.Success(nightlyReleaseJson("8888888" to "20261222.1300")))
        }
        store.checkNow()?.join()
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)

        // Strictly newer stamp among multiple retained APKs -> Available with 7-char short SHA badge.
        http.latestHandler = { _, _ ->
            Result.success(
                UpdateHttpResponse.Success(
                    nightlyReleaseJson(
                        "111aaaa" to "20261222.1400",
                        "def5678" to "20261222.1500",
                    ),
                ),
            )
        }
        store.checkNow()?.join()
        val available = store.state.value.stage as UpdateStage.Available
        assertEquals(NightlyVersion("def5678", "20261222.1500"), available.release.nightlyVersion)
        assertTrue(store.showSettingsDot)
        assertEquals("def5678", store.settingsBadgeVersion)
    }

    @Test
    fun unstampedNightlyIsSafeNoOpOnAutoAndUpToDateOnManualCheck() = runTest {
        val prefsDir = tempFolder.newFolder("unstamped-nightly-prefs")
        PreferencesStore(prefsDir).recordUpdateCheckResult(
            epochMs = 1_766_000_000_000L,
            cachedRelease = CachedUpdateRelease(
                channel = "nightly",
                tagName = "nightly",
                htmlUrl = "https://github.com/NewNoob2002/runner-android/releases/tag/nightly",
                apkAssetName = "runner-gt-android-nightly.def5678.20261222.1500.apk",
                apkDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.def5678.20261222.1500.apk",
                apkSizeBytes = 100L,
                checksumsDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt",
            ),
        )
        val http = FakeUpdateHttpClient()
        val (store, prefs) = newStore(
            http = http,
            prefsDir = prefsDir,
            channel = ReleaseChannel.Nightly,
            installedVersion = "0.1.0",
            installedVersionCode = 1,
            installedBuildStamp = "",
            installedBuildSha = "",
        )

        assertEquals("Runner GT Nightly (dev)", store.state.value.settingsAboutSubtitle)
        assertEquals("Nightly (dev)", store.state.value.aboutHeroInstalledPill)
        assertEquals("Nightly (dev)", store.state.value.detailsInstalledVersion)
        assertEquals("Unstamped (1)", store.state.value.detailsBuildValue)
        assertEquals("Nightly", store.state.value.detailsChannelValue)
        assertNull(prefs.current.cachedUpdateRelease)
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)

        assertNull(store.maybeCheckOnForeground())
        assertNull(store.checkNow())
        assertEquals(UpdateStage.UpToDate, store.state.value.stage)
        assertEquals(0, http.latestCalls.get())
        assertFalse(store.showSettingsDot)
        assertNull(store.settingsBadgeVersion)
    }

    @Test
    fun nightlyDownloadMultiEntrySha256CancelMismatchAndSkipFlow() = runTest {
        val prefsDir = tempFolder.newFolder("nightly-flow-prefs")
        val updatesDir = tempFolder.newFolder("nightly-flow-updates")
        val apkBytes = "valid-signed-nightly-apk-bytes".toByteArray(Charsets.UTF_8)
        val validSha = sha256Of(apkBytes)
        val olderApkName = "runner-gt-android-nightly.abc1234.20261222.1400.apk"
        val newerApkName = "runner-gt-android-nightly.def5678.20261222.1500.apk"

        val http = FakeUpdateHttpClient().apply {
            latestHandler = { _, _ ->
                Result.success(
                    UpdateHttpResponse.Success(
                        nightlyReleaseJson(
                            "abc1234" to "20261222.1400",
                            "def5678" to "20261222.1500",
                            apkSize = apkBytes.size.toLong(),
                        ),
                    ),
                )
            }
        }
        val (store, prefs) = newStore(
            http = http,
            prefsDir = prefsDir,
            updatesDir = updatesDir,
            channel = ReleaseChannel.Nightly,
            installedVersion = "nightly.abc1234.20261222.1400",
            installedBuildStamp = "20261222.1400",
            installedBuildSha = "abc1234",
        )

        store.checkNow()?.join()
        assertTrue(store.state.value.stage is UpdateStage.Available)
        assertEquals("def5678", store.settingsBadgeVersion)

        // Cancel deletes .part and returns to Available.
        val began = CompletableDeferred<Unit>()
        val hold = CompletableDeferred<Unit>()
        http.downloadHandler = { _, _, dest, onProgress ->
            dest.writeBytes(apkBytes.copyOfRange(0, 8))
            onProgress(8L, apkBytes.size.toLong())
            began.complete(Unit)
            hold.await()
            Result.success(apkBytes.size.toLong())
        }
        val cancelJob = store.downloadUpdate()!!
        began.await()
        runCurrent()
        assertEquals(1, updatesDir.listFiles()?.count { it.name.endsWith(".part") })
        store.cancelDownload()
        cancelJob.join()
        assertEquals(0, updatesDir.listFiles()?.count { it.name.endsWith(".part") })
        assertTrue(store.state.value.stage is UpdateStage.Available)

        // Checksum mismatch deletes APK -> Failed.
        http.downloadHandler = { _, _, dest, onProgress ->
            dest.writeBytes(apkBytes)
            onProgress(apkBytes.size.toLong(), apkBytes.size.toLong())
            Result.success(apkBytes.size.toLong())
        }
        http.checksumsHandler = { _, _, _ ->
            Result.success(
                """
                ${"1".repeat(64)}  $newerApkName
                ${"2".repeat(64)}  $olderApkName
                """.trimIndent(),
            )
        }
        store.downloadUpdate()?.join()
        val failed = store.state.value.stage as UpdateStage.Failed
        assertEquals("Download failed · Checksum mismatch", failed.message)
        assertFalse(File(updatesDir, newerApkName).exists())

        // Multi-entry SHA256SUMS.txt verification succeeds -> ReadyToInstall.
        http.checksumsHandler = { _, _, _ ->
            Result.success(
                """
                ${"2".repeat(64)}  $olderApkName
                $validSha  $newerApkName
                """.trimIndent(),
            )
        }
        store.retry()?.join()
        val ready = store.state.value.stage as UpdateStage.ReadyToInstall
        assertEquals(File(updatesDir, newerApkName), ready.apkFile)
        assertEquals(File(updatesDir, newerApkName), store.consumeInstallRequest())

        // Discard returns to Available, then Skip clears dot/badge and persists full nightly key.
        store.discardDownloadedApk()
        assertFalse(File(updatesDir, newerApkName).exists())
        store.skipAvailableVersion()
        assertEquals("nightly.def5678.20261222.1500", prefs.current.skippedUpdateVersion)
        assertEquals("nightly", prefs.current.skippedUpdateChannel)
        assertTrue(store.state.value.stage is UpdateStage.Skipped)
        assertFalse(store.showSettingsDot)
        assertNull(store.settingsBadgeVersion)

        // Restart preserves Skipped state, then newer stamp re-shows dot and new short SHA badge.
        val (restarted, _) = newStore(
            http = http,
            prefsDir = prefsDir,
            updatesDir = updatesDir,
            channel = ReleaseChannel.Nightly,
            installedVersion = "nightly.abc1234.20261222.1400",
            installedBuildStamp = "20261222.1400",
            installedBuildSha = "abc1234",
        )
        assertTrue(restarted.state.value.stage is UpdateStage.Skipped)
        assertFalse(restarted.showSettingsDot)

        http.latestHandler = { _, _ ->
            Result.success(UpdateHttpResponse.Success(nightlyReleaseJson("777cafe" to "20261222.1600")))
        }
        restarted.checkNow()?.join()
        assertTrue(restarted.state.value.stage is UpdateStage.Available)
        assertTrue(restarted.showSettingsDot)
        assertEquals("777cafe", restarted.settingsBadgeVersion)
    }

    @Test
    fun channelSwitchingInvalidatesMismatchedCacheSkipsAndCleansCrossChannelApks() = runTest {
        val prefsDir = tempFolder.newFolder("switch-prefs")
        val updatesDir = tempFolder.newFolder("switch-updates")
        val http = FakeUpdateHttpClient()

        // Seed Production cache, Production skip, and mixed files on disk.
        val prefs = PreferencesStore(prefsDir, defaultDeviceName = "Pixel 9")
        prefs.recordUpdateCheckResult(
            epochMs = 1_766_000_000_000L,
            cachedRelease = CachedUpdateRelease(
                channel = "production",
                tagName = "v0.1.2",
                htmlUrl = "https://github.com/NewNoob2002/runner-android/releases/tag/v0.1.2",
                apkAssetName = "runner-gt-android-v0.1.2.apk",
                apkDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/runner-gt-android-v0.1.2.apk",
                apkSizeBytes = 100L,
                checksumsDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/v0.1.2/SHA256SUMS.txt",
            ),
        )
        prefs.setSkippedUpdateVersion("0.1.2", channel = "production")

        val partFile = File(updatesDir, "runner-gt-android-v0.1.2.apk.part").apply { writeText("part") }
        val stableApk = File(updatesDir, "runner-gt-android-v0.1.2.apk").apply { writeText("stable") }
        val olderNightlyApk = File(updatesDir, "runner-gt-android-nightly.111aaaa.20261222.1300.apk").apply { writeText("old-n") }
        val equalNightlyApk = File(updatesDir, "runner-gt-android-nightly.abc1234.20261222.1400.apk").apply { writeText("eq-n") }
        val newerNightlyApk = File(updatesDir, "runner-gt-android-nightly.def5678.20261222.1500.apk").apply { writeText("new-n") }

        // Launch on Nightly: clears Stable cache & skip, deletes .part, Stable APK, and <= nightly APKs.
        val (nightlyStore, nightlyPrefs) = newStore(
            http = http,
            prefsDir = prefsDir,
            updatesDir = updatesDir,
            channel = ReleaseChannel.Nightly,
            installedVersion = "nightly.abc1234.20261222.1400",
            installedBuildStamp = "20261222.1400",
            installedBuildSha = "abc1234",
        )
        assertEquals(UpdateStage.UpToDate, nightlyStore.state.value.stage)
        assertNull(nightlyPrefs.current.cachedUpdateRelease)
        assertNull(nightlyPrefs.current.skippedUpdateVersion)
        assertNull(nightlyPrefs.current.skippedUpdateChannel)
        assertFalse(partFile.exists())
        assertFalse(stableApk.exists())
        assertFalse(olderNightlyApk.exists())
        assertFalse(equalNightlyApk.exists())
        assertTrue(newerNightlyApk.exists())

        // Now seed Nightly cache & skip, plus newer Stable APK, and switch back to Stable.
        nightlyPrefs.recordUpdateCheckResult(
            epochMs = 1_766_000_000_000L,
            cachedRelease = CachedUpdateRelease(
                channel = "nightly",
                tagName = "nightly",
                htmlUrl = "https://github.com/NewNoob2002/runner-android/releases/tag/nightly",
                apkAssetName = "runner-gt-android-nightly.def5678.20261222.1500.apk",
                apkDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/nightly/runner-gt-android-nightly.def5678.20261222.1500.apk",
                apkSizeBytes = 100L,
                checksumsDownloadUrl = "https://github.com/NewNoob2002/runner-android/releases/download/nightly/SHA256SUMS.txt",
            ),
        )
        nightlyPrefs.setSkippedUpdateVersion("nightly.def5678.20261222.1500", channel = "nightly")
        val stableOlder = File(updatesDir, "runner-gt-android-v0.1.1.apk").apply { writeText("old-s") }
        val stableNewer = File(updatesDir, "runner-gt-android-v0.1.3.apk").apply { writeText("new-s") }

        val (stableStore, stablePrefs) = newStore(
            http = http,
            prefsDir = prefsDir,
            updatesDir = updatesDir,
            channel = ReleaseChannel.Production,
            installedVersion = "0.1.2",
            installedVersionCode = 29_966_000,
        )
        assertEquals("Runner GT v0.1.2", stableStore.state.value.settingsAboutSubtitle)
        assertEquals("v0.1.2", stableStore.state.value.aboutHeroInstalledPill)
        assertEquals("0.1.2 (29966000)", stableStore.state.value.detailsInstalledVersion)
        assertNull(stableStore.state.value.detailsBuildValue)
        assertEquals("Stable", stableStore.state.value.detailsChannelValue)

        assertEquals(UpdateStage.UpToDate, stableStore.state.value.stage)
        assertNull(stablePrefs.current.cachedUpdateRelease)
        assertNull(stablePrefs.current.skippedUpdateVersion)
        assertNull(stablePrefs.current.skippedUpdateChannel)
        assertFalse(newerNightlyApk.exists())
        assertFalse(stableOlder.exists())
        assertTrue(stableNewer.exists())
    }

    @Test
    fun preInstallPackageAndSignatureVerificationBlocksMismatchedApksAndDeletesCache() = runTest {
        val updatesDir = tempFolder.newFolder("pkg-sig-verify")
        val apkBytes = "valid-sha-apk-bytes".toByteArray(Charsets.UTF_8)
        val validSha = sha256Of(apkBytes)
        val apkFile = File(updatesDir, "runner-gt-android-v0.1.2.apk")
        val verifierCalls = AtomicInteger(0)
        var verifyResult: ApkVerificationResult = ApkVerificationResult.Verified

        val http = FakeUpdateHttpClient().apply {
            latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2", apkSize = apkBytes.size.toLong()))) }
            downloadHandler = { _, _, dest, onProgress ->
                dest.writeBytes(apkBytes)
                onProgress(apkBytes.size.toLong(), apkBytes.size.toLong())
                Result.success(apkBytes.size.toLong())
            }
            checksumsHandler = { _, _, _ -> Result.success("$validSha  runner-gt-android-v0.1.2.apk\n") }
        }
        val (store, _) = newStore(
            http = http,
            updatesDir = updatesDir,
            apkPackageVerifier = {
                verifierCalls.incrementAndGet()
                verifyResult
            },
        )
        store.checkNow()?.join()

        // 1. Checksum mismatch fails before APK package/signature verifier runs.
        http.checksumsHandler = { _, _, _ -> Result.success("${"f".repeat(64)}  runner-gt-android-v0.1.2.apk\n") }
        store.downloadUpdate()?.join()
        assertEquals("Download failed · Checksum mismatch", (store.state.value.stage as UpdateStage.Failed).message)
        assertEquals(0, verifierCalls.get())
        assertFalse(apkFile.exists())

        // Restore matching SHA-256 for package/signature checks.
        http.checksumsHandler = { _, _, _ -> Result.success("$validSha  runner-gt-android-v0.1.2.apk\n") }

        // 2. Package name mismatch deletes APK and never queues install.
        verifyResult = ApkVerificationResult.PackageNameMismatch("com.newnoob.runnergt.android", "com.wycstudios.runner.android")
        store.retry()?.join()
        assertEquals("Download failed · Package name mismatch", (store.state.value.stage as UpdateStage.Failed).message)
        assertEquals(1, verifierCalls.get())
        assertFalse(apkFile.exists())
        assertNull(store.consumeInstallRequest())

        // 3. Signing certificate mismatch deletes APK and never queues install.
        verifyResult = ApkVerificationResult.SignatureMismatch
        store.retry()?.join()
        assertEquals("Download failed · Signing certificate mismatch", (store.state.value.stage as UpdateStage.Failed).message)
        assertEquals(2, verifierCalls.get())
        assertFalse(apkFile.exists())
        assertNull(store.consumeInstallRequest())

        // 4. Invalid / unsigned APK deletes APK and never queues install.
        verifyResult = ApkVerificationResult.InvalidApk("unsigned")
        store.retry()?.join()
        assertEquals("Download failed · Invalid APK package", (store.state.value.stage as UpdateStage.Failed).message)
        assertEquals(3, verifierCalls.get())
        assertFalse(apkFile.exists())
        assertNull(store.consumeInstallRequest())

        // 5. Verified APK reaches ReadyToInstall; if installer re-check reports VerificationFailed, APK is deleted and stage fails.
        verifyResult = ApkVerificationResult.Verified
        store.retry()?.join()
        assertTrue(store.state.value.stage is UpdateStage.ReadyToInstall)
        assertTrue(apkFile.isFile)
        assertEquals(apkFile, store.consumeInstallRequest())

        store.onInstallLaunchResult(InstallLaunchResult.VerificationFailed)
        assertEquals(
            "Download failed · Package or signing verification failed",
            (store.state.value.stage as UpdateStage.Failed).message,
        )
        assertFalse(apkFile.exists())
        assertNull(store.consumeInstallRequest())
    }

    @Test
    fun cancelledPreInstallVerificationLeavesReadyToInstallRetryableOnNextTap() = runTest {
        val updatesDir = tempFolder.newFolder("cancel-reverify")
        val apkBytes = "valid-apk-for-cancel-reverify".toByteArray(Charsets.UTF_8)
        val validSha = sha256Of(apkBytes)
        val http = FakeUpdateHttpClient().apply {
            latestHandler = { _, _ -> Result.success(UpdateHttpResponse.Success(releaseJson("0.1.2", apkSize = apkBytes.size.toLong()))) }
            downloadHandler = { _, _, dest, onProgress ->
                dest.writeBytes(apkBytes)
                onProgress(apkBytes.size.toLong(), apkBytes.size.toLong())
                Result.success(apkBytes.size.toLong())
            }
            checksumsHandler = { _, _, _ -> Result.success("$validSha  runner-gt-android-v0.1.2.apk\n") }
        }
        val (store, _) = newStore(http = http, updatesDir = updatesDir)
        store.checkNow()?.join()
        store.downloadUpdate()?.join()

        val firstPending = store.state.value.pendingInstallRequest
        assertNotNull(firstPending)
        val consumedApk = store.consumeInstallRequest()
        assertEquals(firstPending!!.apkFile, consumedApk)

        // Simulate Activity leaving RESUMED while IO verification is in flight (onInstallLaunchResult is not called).
        assertTrue(store.state.value.stage is UpdateStage.ReadyToInstall)
        assertNull(store.state.value.pendingInstallRequest)

        // Tapping Install again queues a fresh PendingInstallRequest with a distinct id without re-downloading.
        store.installReadyApk()
        val secondPending = store.state.value.pendingInstallRequest
        assertNotNull(secondPending)
        assertTrue(secondPending!!.id > firstPending.id)
        assertEquals(consumedApk, secondPending.apkFile)
        assertEquals(1, http.downloadCalls.get())
    }
}
