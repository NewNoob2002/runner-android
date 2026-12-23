package com.wycstudios.runner.android.stores

import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.services.update.ApkPackageVerifier
import com.wycstudios.runner.android.services.update.ApkVerificationResult
import com.wycstudios.runner.android.services.update.GitHubReleaseParser
import com.wycstudios.runner.android.services.update.InstallLaunchResult
import com.wycstudios.runner.android.services.update.NightlyVersion
import com.wycstudios.runner.android.services.update.ParsedGitHubRelease
import com.wycstudios.runner.android.services.update.ReleaseChannel
import com.wycstudios.runner.android.services.update.ReleaseUpdate
import com.wycstudios.runner.android.services.update.ReleaseVersion
import com.wycstudios.runner.android.services.update.Sha256SumsParser
import com.wycstudios.runner.android.services.update.UpdateHttpClient
import com.wycstudios.runner.android.services.update.UpdateHttpResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

sealed class UpdateStage {
    data object UpToDate : UpdateStage()
    data object Checking : UpdateStage()
    data class Available(val release: ReleaseUpdate) : UpdateStage()
    data class Downloading(
        val release: ReleaseUpdate,
        val downloadedBytes: Long,
        val totalBytes: Long?,
    ) : UpdateStage()
    data class Verifying(val release: ReleaseUpdate) : UpdateStage()
    data class ReadyToInstall(
        val release: ReleaseUpdate,
        val apkFile: File,
    ) : UpdateStage()
    data class Skipped(val release: ReleaseUpdate) : UpdateStage()
    data class Failed(
        val message: String,
        val failedRelease: ReleaseUpdate? = null,
    ) : UpdateStage()
}

data class PendingInstallRequest(
    val id: Long,
    val apkFile: File,
)

data class UpdateUiState(
    val enabled: Boolean = true,
    val channel: ReleaseChannel = ReleaseChannel.Production,
    val installedVersionName: String = BuildConfig.VERSION_NAME,
    val installedVersionCode: Int = BuildConfig.VERSION_CODE,
    val installedBuildStamp: String? = null,
    val installedBuildSha: String? = null,
    val stage: UpdateStage = UpdateStage.UpToDate,
    val lastCheckedEpochMs: Long = 0L,
    val showSettingsDot: Boolean = false,
    val settingsBadgeVersion: String? = null,
    val pendingInstallRequest: PendingInstallRequest? = null,
) {
    val installedNightlyTag: String
        get() = "Nightly (${installedBuildSha ?: "dev"})"

    val settingsAboutSubtitle: String
        get() = when (channel) {
            ReleaseChannel.Production -> "Runner GT v${installedVersionName.trim().removePrefix("v")}"
            ReleaseChannel.Nightly -> "Runner GT $installedNightlyTag"
        }

    val aboutHeroInstalledPill: String
        get() = when (channel) {
            ReleaseChannel.Production -> "v${installedVersionName.trim().removePrefix("v")}"
            ReleaseChannel.Nightly -> installedNightlyTag
        }

    val detailsInstalledVersion: String
        get() = when (channel) {
            ReleaseChannel.Production -> "${installedVersionName.trim().removePrefix("v")} ($installedVersionCode)"
            ReleaseChannel.Nightly -> installedNightlyTag
        }

    val detailsBuildValue: String?
        get() = when (channel) {
            ReleaseChannel.Production -> null
            ReleaseChannel.Nightly -> {
                val stamp = installedBuildStamp ?: "Unstamped"
                "$stamp ($installedVersionCode)"
            }
        }

    val detailsChannelValue: String
        get() = channel.displayName
}

/**
 * Application-scoped state owner for GitHub Releases update checks, streaming APK downloads,
 * SHA-256 verification, and Android package-installer handoff.
 */
class UpdateStore(
    private val preferencesStore: PreferencesStore,
    private val httpClient: UpdateHttpClient,
    private val updatesDir: File,
    private val scope: CoroutineScope,
    private val enabled: Boolean = BuildConfig.ENABLE_GITHUB_UPDATER,
    private val releaseChannel: ReleaseChannel = ReleaseChannel.fromRaw(BuildConfig.RELEASE_CHANNEL),
    private val installedVersionName: String = BuildConfig.VERSION_NAME,
    private val installedVersionCode: Int = BuildConfig.VERSION_CODE,
    private val installedBuildStamp: String = BuildConfig.BUILD_STAMP,
    private val installedBuildSha: String = BuildConfig.BUILD_SHA,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val canRequestPackageInstallsProvider: () -> Boolean = { false },
    private val apkPackageVerifier: ApkPackageVerifier,
    private val releaseApiUrl: String = releaseChannel.releaseApiUrl,
) {
    private val stateLock = Any()
    private val installedVersion: ReleaseVersion? = ReleaseVersion.parse(installedVersionName)
    private val normalizedBuildStamp: String? = installedBuildStamp.trim().takeIf { NightlyVersion.isValidStamp(it) }
    private val normalizedBuildSha: String? =
        if (releaseChannel == ReleaseChannel.Nightly && normalizedBuildStamp == null) {
            null
        } else {
            NightlyVersion.normalizeShortSha(installedBuildSha)
        }
    private val isUnstampedNightly: Boolean =
        releaseChannel == ReleaseChannel.Nightly && normalizedBuildStamp == null
    private val autoCheckIntervalMs: Long = releaseChannel.autoCheckIntervalMs
    private val userAgent: String = "runner-gt-android/${installedVersionName.trim().ifEmpty { "0.1.0" }}"

    private var activeJob: Job? = null
    private var activeCheckIsManual: Boolean = false
    private var activeGeneration: Long = 0L
    private var activePartFile: File? = null
    private var apkOwnerGeneration: Long = 0L
    // Only an APK whose SHA-256 succeeded in this process run may be handed to Android's installer.
    private var verifiedApkFile: File? = null
    private var awaitingInstallPermission: Boolean = false
    private var nextInstallRequestId: Long = 1L
    private var inMemorySkippedStable: ReleaseVersion? = null
    private var inMemorySkippedNightly: NightlyVersion? = null

    private val _state = MutableStateFlow(
        UpdateUiState(
            enabled = enabled,
            channel = releaseChannel,
            installedVersionName = installedVersionName,
            installedVersionCode = installedVersionCode,
            installedBuildStamp = normalizedBuildStamp,
            installedBuildSha = normalizedBuildSha,
            stage = UpdateStage.UpToDate,
            lastCheckedEpochMs = if (enabled) preferencesStore.current.lastUpdateCheckEpochMs else 0L,
        ),
    )
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    val showSettingsDot: Boolean
        get() = _state.value.showSettingsDot

    val settingsBadgeVersion: String?
        get() = _state.value.settingsBadgeVersion

    init {
        if (enabled) {
            cleanupMismatchedChannelPreferences()
            cleanupStaleFiles()
            restoreCachedRelease()
        }
    }

    fun maybeCheckOnForeground(): Job? {
        if (!enabled || isUnstampedNightly) return null
        val generation: Long
        synchronized(stateLock) {
            if (activeJob?.isActive == true) return null
            val currentStage = _state.value.stage
            if (currentStage is UpdateStage.Downloading ||
                currentStage is UpdateStage.Verifying ||
                currentStage is UpdateStage.ReadyToInstall
            ) {
                return null
            }
            val now = clockMs()
            val lastCheck = _state.value.lastCheckedEpochMs
                .coerceAtLeast(preferencesStore.current.lastUpdateCheckEpochMs)
            if (lastCheck > 0L && now >= lastCheck && now - lastCheck < autoCheckIntervalMs) {
                return null
            }
            generation = ++activeGeneration
            activeCheckIsManual = false
        }
        val job = scope.launch {
            runCheck(manual = false, generation = generation)
        }
        synchronized(stateLock) {
            if (activeGeneration == generation) {
                activeJob = job
            }
        }
        return job
    }

    fun checkNow(): Job? {
        if (!enabled) return null
        if (isUnstampedNightly) {
            synchronized(stateLock) {
                activeGeneration++
                activeJob = null
                activeCheckIsManual = false
                awaitingInstallPermission = false
                verifiedApkFile = null
                publishStageLocked(UpdateStage.UpToDate, clearPendingInstall = true)
            }
            return null
        }
        val generation: Long
        val supersededJob: Job?
        synchronized(stateLock) {
            val currentStage = _state.value.stage
            if (currentStage is UpdateStage.Downloading || currentStage is UpdateStage.Verifying) {
                return null
            }
            if (activeJob?.isActive == true && activeCheckIsManual) {
                return activeJob
            }
            supersededJob = activeJob
            generation = ++activeGeneration
            activeCheckIsManual = true
            awaitingInstallPermission = false
            verifiedApkFile = null
            publishStageLocked(UpdateStage.Checking, clearPendingInstall = true)
        }
        supersededJob?.cancel()
        val job = scope.launch {
            runCheck(manual = true, generation = generation)
        }
        synchronized(stateLock) {
            if (activeGeneration == generation) {
                activeJob = job
            }
        }
        return job
    }

    fun downloadUpdate(): Job? {
        if (!enabled) return null
        val release: ReleaseUpdate
        val generation: Long
        val supersededJob: Job?
        val partFile: File
        val apkFile: File
        synchronized(stateLock) {
            val currentStage = _state.value.stage
            if (currentStage is UpdateStage.Downloading || currentStage is UpdateStage.Verifying) {
                return activeJob
            }
            release = when (currentStage) {
                is UpdateStage.Available -> currentStage.release
                is UpdateStage.Skipped -> currentStage.release
                is UpdateStage.Failed -> currentStage.failedRelease ?: return null
                else -> return null
            }
            supersededJob = activeJob
            generation = ++activeGeneration
            activeCheckIsManual = false
            awaitingInstallPermission = false
            verifiedApkFile = null
            apkFile = File(updatesDir, release.apkAssetName)
            partFile = File(updatesDir, "${release.apkAssetName}.$generation$PART_SUFFIX")
            activePartFile = partFile
            publishStageLocked(
                UpdateStage.Downloading(
                    release = release,
                    downloadedBytes = 0L,
                    totalBytes = release.apkSizeBytes.takeIf { it > 0L },
                ),
                clearPendingInstall = true,
            )
        }
        supersededJob?.cancel()
        val job = scope.launch {
            runDownloadAndVerify(
                release = release,
                partFile = partFile,
                apkFile = apkFile,
                generation = generation,
            )
        }
        synchronized(stateLock) {
            if (activeGeneration == generation) {
                activeJob = job
            }
        }
        return job
    }

    fun retry(): Job? {
        if (!enabled) return null
        val failed = _state.value.stage as? UpdateStage.Failed ?: return checkNow()
        return if (failed.failedRelease != null) downloadUpdate() else checkNow()
    }

    fun cancelDownload() {
        if (!enabled) return
        val jobToCancel: Job?
        val partToDelete: File?
        synchronized(stateLock) {
            val currentStage = _state.value.stage
            val release = when (currentStage) {
                is UpdateStage.Downloading -> currentStage.release
                is UpdateStage.Verifying -> currentStage.release
                else -> return
            }
            jobToCancel = activeJob
            activeJob = null
            activeGeneration++
            partToDelete = activePartFile
            activePartFile = null
            verifiedApkFile = null
            awaitingInstallPermission = false
            publishStageLocked(stageForRelease(release), clearPendingInstall = true)
        }
        jobToCancel?.cancel()
        runCatching { partToDelete?.delete() }
    }

    fun skipAvailableVersion() {
        if (!enabled) return
        val release: ReleaseUpdate
        synchronized(stateLock) {
            val available = _state.value.stage as? UpdateStage.Available ?: return
            release = available.release
            when (release.channel) {
                ReleaseChannel.Production -> {
                    val ver = release.version ?: return
                    inMemorySkippedStable = inMemorySkippedStable?.let { maxOf(it, ver) } ?: ver
                }
                ReleaseChannel.Nightly -> {
                    val ver = release.nightlyVersion ?: return
                    inMemorySkippedNightly = inMemorySkippedNightly?.let { maxOf(it, ver) } ?: ver
                }
            }
            runCatching {
                preferencesStore.setSkippedUpdateVersion(
                    version = release.versionKey,
                    channel = release.channel.wireValue,
                )
            }
            publishStageLocked(UpdateStage.Skipped(release))
        }
    }

    fun discardDownloadedApk() {
        if (!enabled) return
        val fileToDelete: File
        synchronized(stateLock) {
            val ready = _state.value.stage as? UpdateStage.ReadyToInstall ?: return
            fileToDelete = ready.apkFile
            verifiedApkFile = null
            apkOwnerGeneration = 0L
            awaitingInstallPermission = false
            publishStageLocked(stageForRelease(ready.release), clearPendingInstall = true)
        }
        runCatching { fileToDelete.delete() }
    }

    fun installReadyApk() {
        if (!enabled) return
        synchronized(stateLock) {
            val ready = _state.value.stage as? UpdateStage.ReadyToInstall ?: return
            if (ready.apkFile != verifiedApkFile || !ready.apkFile.isFile) {
                verifiedApkFile = null
                apkOwnerGeneration = 0L
                awaitingInstallPermission = false
                publishStageLocked(
                    UpdateStage.Failed(
                        message = "Downloaded update is no longer cached",
                        failedRelease = ready.release,
                    ),
                    clearPendingInstall = true,
                )
                return
            }
            queueInstallRequestLocked(ready.apkFile)
        }
    }

    fun consumeInstallRequest(): File? {
        if (!enabled) return null
        synchronized(stateLock) {
            val pending = _state.value.pendingInstallRequest ?: return null
            _state.value = _state.value.copy(pendingInstallRequest = null)
            return pending.apkFile
        }
    }

    fun onInstallLaunchResult(result: InstallLaunchResult) {
        if (!enabled) return
        synchronized(stateLock) {
            when (result) {
                InstallLaunchResult.LaunchedInstaller -> {
                    awaitingInstallPermission = false
                }
                InstallLaunchResult.OpenedUnknownSourcesSettings -> {
                    if (_state.value.stage is UpdateStage.ReadyToInstall) {
                        awaitingInstallPermission = true
                    }
                }
                InstallLaunchResult.VerificationFailed -> {
                    awaitingInstallPermission = false
                    val ready = _state.value.stage as? UpdateStage.ReadyToInstall
                    if (ready != null) {
                        runCatching { ready.apkFile.delete() }
                        verifiedApkFile = null
                        apkOwnerGeneration = 0L
                        publishStageLocked(
                            UpdateStage.Failed(
                                message = "Download failed · Package or signing verification failed",
                                failedRelease = ready.release,
                            ),
                            clearPendingInstall = true,
                        )
                    }
                }
                InstallLaunchResult.Failed -> {
                    awaitingInstallPermission = false
                    val ready = _state.value.stage as? UpdateStage.ReadyToInstall
                    if (ready != null) {
                        publishStageLocked(
                            UpdateStage.Failed(
                                message = "Couldn't open Android package installer",
                                failedRelease = ready.release,
                            ),
                            clearPendingInstall = true,
                        )
                    }
                }
            }
        }
    }

    fun onActivityResumed(canRequestPackageInstalls: Boolean? = null) {
        if (!enabled) return
        val shouldCheck = synchronized(stateLock) {
            if (!awaitingInstallPermission) {
                false
            } else {
                awaitingInstallPermission = false
                true
            }
        }
        if (!shouldCheck) return
        val granted = canRequestPackageInstalls ?: runCatching { canRequestPackageInstallsProvider() }.getOrDefault(false)
        if (!granted) return
        synchronized(stateLock) {
            val ready = _state.value.stage as? UpdateStage.ReadyToInstall ?: return
            if (ready.apkFile != verifiedApkFile || !ready.apkFile.isFile) return
            queueInstallRequestLocked(ready.apkFile)
        }
    }

    private suspend fun runCheck(manual: Boolean, generation: Long) {
        try {
            val responseResult = httpClient.getLatestReleaseJson(url = releaseApiUrl, userAgent = userAgent)
            val response = responseResult.getOrElse { err ->
                handleCheckFailure(manual = manual, generation = generation, message = checkFailureMessage(err))
                return
            }

            when (response) {
                is UpdateHttpResponse.NotFound -> {
                    recordSuccessfulCheck(generation = generation, eligibleNewer = null)
                }
                is UpdateHttpResponse.RateLimited -> {
                    handleCheckFailure(
                        manual = manual,
                        generation = generation,
                        message = "Couldn't reach GitHub · Offline or rate-limited",
                    )
                }
                is UpdateHttpResponse.HttpError -> {
                    handleCheckFailure(
                        manual = manual,
                        generation = generation,
                        message = "Couldn't reach GitHub · HTTP ${response.statusCode}",
                    )
                }
                is UpdateHttpResponse.Success -> {
                    val parsed = GitHubReleaseParser.parseRelease(
                        bodyJson = response.body,
                        channel = releaseChannel,
                    ).getOrElse {
                        handleCheckFailure(
                            manual = manual,
                            generation = generation,
                            message = "Couldn't read GitHub release metadata",
                        )
                        return
                    }

                    val eligibleNewer = when (parsed) {
                        ParsedGitHubRelease.Ineligible -> null
                        is ParsedGitHubRelease.Eligible -> {
                            if (isNewerThanInstalled(parsed.release)) parsed.release else null
                        }
                    }
                    recordSuccessfulCheck(generation = generation, eligibleNewer = eligibleNewer)
                }
            }
        } catch (err: CancellationException) {
            clearActiveJobIfCurrent(generation)
            throw err
        } catch (err: Throwable) {
            handleCheckFailure(manual = manual, generation = generation, message = checkFailureMessage(err))
        }
    }

    private fun recordSuccessfulCheck(generation: Long, eligibleNewer: ReleaseUpdate?) {
        val now = clockMs()
        val cached = eligibleNewer?.toCachedMetadata()
        synchronized(stateLock) {
            if (activeGeneration != generation) return
            activeJob = null
            activeCheckIsManual = false
            runCatching { preferencesStore.recordUpdateCheckResult(epochMs = now, cachedRelease = cached) }
            val nextStage = if (eligibleNewer != null) stageForRelease(eligibleNewer) else UpdateStage.UpToDate
            publishStageLocked(nextStage, lastCheckedEpochMs = now)
        }
    }

    private fun handleCheckFailure(manual: Boolean, generation: Long, message: String) {
        if (manual) {
            synchronized(stateLock) {
                if (activeGeneration != generation) return
                activeJob = null
                activeCheckIsManual = false
                publishStageLocked(
                    UpdateStage.Failed(message = message, failedRelease = null),
                    clearPendingInstall = true,
                )
            }
        } else {
            clearActiveJobIfCurrent(generation)
        }
    }

    private suspend fun runDownloadAndVerify(
        release: ReleaseUpdate,
        partFile: File,
        apkFile: File,
        generation: Long,
    ) {
        var finalizedApkCreated = false
        try {
            withContext(ioDispatcher) {
                updatesDir.mkdirs()
                if (partFile.exists()) {
                    partFile.delete()
                }
            }

            val downloadResult = httpClient.downloadFile(
                url = release.apkDownloadUrl,
                userAgent = userAgent,
                destination = partFile,
            ) { downloaded, total ->
                synchronized(stateLock) {
                    if (activeGeneration != generation) return@synchronized
                    publishStageLocked(
                        UpdateStage.Downloading(
                            release = release,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                        ),
                    )
                }
            }

            downloadResult.getOrElse { err ->
                failDownload(
                    generation = generation,
                    release = release,
                    partFile = partFile,
                    apkFile = apkFile,
                    message = downloadFailureMessage(err),
                )
                return
            }

            val stillCurrent = synchronized(stateLock) {
                if (activeGeneration != generation) {
                    false
                } else {
                    apkOwnerGeneration = generation
                    true
                }
            }
            if (!stillCurrent) {
                runCatching { partFile.delete() }
                return
            }

            withContext(ioDispatcher) {
                moveAtomicOrReplace(partFile, apkFile)
            }
            finalizedApkCreated = true

            synchronized(stateLock) {
                if (activeGeneration != generation) {
                    if (apkOwnerGeneration == generation) {
                        runCatching { apkFile.delete() }
                        apkOwnerGeneration = 0L
                    }
                    return
                }
                activePartFile = null
                publishStageLocked(UpdateStage.Verifying(release))
            }

            val checksumsText = httpClient.getTextAsset(
                url = release.checksumsDownloadUrl,
                userAgent = userAgent,
                maxBytes = UpdateHttpClient.MAX_CHECKSUMS_BYTES,
            ).getOrElse { err ->
                failDownload(
                    generation = generation,
                    release = release,
                    partFile = partFile,
                    apkFile = apkFile,
                    message = downloadFailureMessage(err),
                )
                return
            }

            val expectedSha = Sha256SumsParser.findExpectedSha256(checksumsText, release.apkAssetName)
            val actualSha = withContext(ioDispatcher) {
                Sha256SumsParser.computeFileSha256Hex(apkFile)
            }
            val matches = expectedSha != null &&
                Sha256SumsParser.constantTimeHexEquals(expectedSha, actualSha)

            if (!matches) {
                failDownload(
                    generation = generation,
                    release = release,
                    partFile = partFile,
                    apkFile = apkFile,
                    message = "Download failed · Checksum mismatch",
                )
                return
            }

            val packageVerification = withContext(ioDispatcher) {
                apkPackageVerifier.verify(apkFile)
            }
            if (packageVerification != ApkVerificationResult.Verified) {
                failDownload(
                    generation = generation,
                    release = release,
                    partFile = partFile,
                    apkFile = apkFile,
                    message = packageVerificationFailureMessage(packageVerification),
                )
                return
            }

            synchronized(stateLock) {
                if (activeGeneration != generation) {
                    if (apkOwnerGeneration == generation) {
                        runCatching { apkFile.delete() }
                        apkOwnerGeneration = 0L
                    }
                    return
                }
                activeJob = null
                verifiedApkFile = apkFile
                publishStageLocked(UpdateStage.ReadyToInstall(release, apkFile))
                queueInstallRequestLocked(apkFile)
            }
        } catch (err: CancellationException) {
            runCatching { partFile.delete() }
            if (finalizedApkCreated) {
                synchronized(stateLock) {
                    if (apkOwnerGeneration == generation && verifiedApkFile != apkFile) {
                        runCatching { apkFile.delete() }
                        apkOwnerGeneration = 0L
                    }
                }
            }
            clearActiveJobIfCurrent(generation)
            throw err
        } catch (err: Throwable) {
            failDownload(
                generation = generation,
                release = release,
                partFile = partFile,
                apkFile = apkFile,
                message = downloadFailureMessage(err),
            )
        }
    }

    private fun failDownload(
        generation: Long,
        release: ReleaseUpdate,
        partFile: File,
        apkFile: File,
        message: String,
    ) {
        runCatching { partFile.delete() }
        synchronized(stateLock) {
            if (apkOwnerGeneration == generation) {
                runCatching { apkFile.delete() }
                apkOwnerGeneration = 0L
            }
            if (activeGeneration != generation) return
            activeJob = null
            activePartFile = null
            publishStageLocked(
                UpdateStage.Failed(
                    message = message,
                    failedRelease = release,
                ),
                clearPendingInstall = true,
            )
        }
    }

    private fun cleanupMismatchedChannelPreferences() {
        val prefs = preferencesStore.current
        val cached = prefs.cachedUpdateRelease
        if (cached != null) {
            val cachedChannel = ReleaseChannel.parseStrict(cached.channel)
            if (cachedChannel != releaseChannel || isUnstampedNightly) {
                runCatching { preferencesStore.clearCachedUpdateRelease() }
            }
        }
        if (prefs.skippedUpdateVersion != null) {
            val skippedChannel = resolvePersistedSkipChannel(prefs.skippedUpdateChannel)
            if (skippedChannel != releaseChannel) {
                runCatching { preferencesStore.setSkippedUpdateVersion(null) }
            }
        }
    }

    private fun restoreCachedRelease() {
        if (isUnstampedNightly) return
        val cached = preferencesStore.current.cachedUpdateRelease ?: return
        if (ReleaseChannel.parseStrict(cached.channel) != releaseChannel) {
            runCatching { preferencesStore.clearCachedUpdateRelease() }
            return
        }
        val restored = GitHubReleaseParser.validateReleaseUpdate(
            channel = releaseChannel,
            tagName = cached.tagName,
            htmlUrl = cached.htmlUrl,
            apkAssetName = cached.apkAssetName,
            apkDownloadUrl = cached.apkDownloadUrl,
            apkSizeBytes = cached.apkSizeBytes,
            checksumsDownloadUrl = cached.checksumsDownloadUrl,
            publishedAt = cached.publishedAt,
        )
        if (restored == null || !isNewerThanInstalled(restored)) {
            runCatching { preferencesStore.clearCachedUpdateRelease() }
            return
        }
        synchronized(stateLock) {
            publishStageLocked(stageForRelease(restored))
        }
    }

    private fun cleanupStaleFiles() {
        runCatching {
            if (!updatesDir.isDirectory) return
            val files = updatesDir.listFiles() ?: return
            for (file in files) {
                if (!file.isFile) continue
                val name = file.name
                if (name.endsWith(PART_SUFFIX)) {
                    file.delete()
                    continue
                }
                if (name.lowercase(Locale.US).endsWith(".apk")) {
                    val keep = when (releaseChannel) {
                        ReleaseChannel.Production -> {
                            val fileVersion = ReleaseVersion.parseFromApkFilename(name)
                            fileVersion != null && (installedVersion == null || fileVersion > installedVersion)
                        }
                        ReleaseChannel.Nightly -> {
                            val fileNightly = NightlyVersion.parseFromApkFilename(name)
                            val currentStamp = normalizedBuildStamp
                            fileNightly != null && currentStamp != null && fileNightly.stamp > currentStamp
                        }
                    }
                    if (!keep) {
                        file.delete()
                    }
                }
            }
        }
    }

    private fun moveAtomicOrReplace(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun isNewerThanInstalled(release: ReleaseUpdate): Boolean {
        if (release.channel != releaseChannel) return false
        return when (releaseChannel) {
            ReleaseChannel.Production -> {
                val current = installedVersion ?: return false
                val remote = release.version ?: return false
                remote > current
            }
            ReleaseChannel.Nightly -> {
                val currentStamp = normalizedBuildStamp ?: return false
                val remoteStamp = release.nightlyVersion?.stamp ?: return false
                remoteStamp > currentStamp
            }
        }
    }

    private fun stageForRelease(release: ReleaseUpdate): UpdateStage =
        if (isReleaseSkipped(release)) UpdateStage.Skipped(release) else UpdateStage.Available(release)

    private fun isReleaseSkipped(release: ReleaseUpdate): Boolean {
        if (release.channel != releaseChannel) return false
        val persistedKey = persistedSkipKeyForRunningChannel()
        return when (releaseChannel) {
            ReleaseChannel.Production -> {
                val remote = release.version ?: return false
                val persisted = ReleaseVersion.parse(persistedKey)
                val effective = when {
                    persisted != null && inMemorySkippedStable != null -> maxOf(persisted, inMemorySkippedStable!!)
                    persisted != null -> persisted
                    else -> inMemorySkippedStable
                }
                effective != null && effective >= remote
            }
            ReleaseChannel.Nightly -> {
                val remote = release.nightlyVersion ?: return false
                val persisted = NightlyVersion.parse(persistedKey)
                val effective = when {
                    persisted != null && inMemorySkippedNightly != null -> maxOf(persisted, inMemorySkippedNightly!!)
                    persisted != null -> persisted
                    else -> inMemorySkippedNightly
                }
                effective != null && effective.stamp >= remote.stamp
            }
        }
    }

    private fun persistedSkipKeyForRunningChannel(): String? {
        val prefs = preferencesStore.current
        val rawVersion = prefs.skippedUpdateVersion ?: return null
        val channel = resolvePersistedSkipChannel(prefs.skippedUpdateChannel)
        return if (channel == releaseChannel) rawVersion else null
    }

    private fun resolvePersistedSkipChannel(rawChannel: String?): ReleaseChannel? =
        if (rawChannel == null) ReleaseChannel.Production else ReleaseChannel.parseStrict(rawChannel)

    private fun clearActiveJobIfCurrent(generation: Long) {
        synchronized(stateLock) {
            if (activeGeneration == generation) {
                activeJob = null
                activeCheckIsManual = false
                activePartFile = null
            }
        }
    }

    private fun publishStageLocked(
        stage: UpdateStage,
        lastCheckedEpochMs: Long = _state.value.lastCheckedEpochMs,
        clearPendingInstall: Boolean = false,
    ) {
        val (showDot, badgeVersion) = computeIndicatorsLocked(stage)
        _state.value = _state.value.copy(
            stage = stage,
            lastCheckedEpochMs = lastCheckedEpochMs,
            showSettingsDot = showDot,
            settingsBadgeVersion = badgeVersion,
            pendingInstallRequest = if (clearPendingInstall) null else _state.value.pendingInstallRequest,
        )
    }

    private fun queueInstallRequestLocked(apkFile: File) {
        val request = PendingInstallRequest(id = nextInstallRequestId++, apkFile = apkFile)
        _state.value = _state.value.copy(pendingInstallRequest = request)
    }

    private fun computeIndicatorsLocked(stage: UpdateStage): Pair<Boolean, String?> {
        if (!enabled) return false to null
        val release = when (stage) {
            is UpdateStage.Available -> stage.release
            is UpdateStage.Downloading -> stage.release
            is UpdateStage.Verifying -> stage.release
            is UpdateStage.ReadyToInstall -> stage.release
            is UpdateStage.UpToDate,
            is UpdateStage.Checking,
            is UpdateStage.Skipped,
            is UpdateStage.Failed,
            -> null
        } ?: return false to null

        if (isReleaseSkipped(release)) {
            return false to null
        }
        return true to release.badgeLabel
    }

    private fun ReleaseUpdate.toCachedMetadata(): CachedUpdateRelease = CachedUpdateRelease(
        channel = channel.wireValue,
        tagName = tagName,
        htmlUrl = htmlUrl,
        apkAssetName = apkAssetName,
        apkDownloadUrl = apkDownloadUrl,
        apkSizeBytes = apkSizeBytes,
        checksumsDownloadUrl = checksumsDownloadUrl,
        publishedAt = publishedAt,
    )

    private fun packageVerificationFailureMessage(result: ApkVerificationResult): String = when (result) {
        ApkVerificationResult.Verified -> ""
        is ApkVerificationResult.PackageNameMismatch -> "Download failed · Package name mismatch"
        ApkVerificationResult.SignatureMismatch -> "Download failed · Signing certificate mismatch"
        is ApkVerificationResult.InvalidApk -> "Download failed · Invalid APK package"
    }

    private fun checkFailureMessage(err: Throwable): String = when (err) {
        is SecurityException -> "Couldn't reach GitHub · Untrusted redirect"
        else -> "Couldn't reach GitHub · Offline or rate-limited"
    }

    private fun downloadFailureMessage(err: Throwable): String = when (err) {
        is SecurityException -> "Download failed · Untrusted redirect"
        is FileNotFoundException -> "Download failed · Cached file unavailable"
        else -> "Download failed · Network lost or interrupted"
    }

    companion object {
        const val AUTO_CHECK_INTERVAL_MS: Long = ReleaseChannel.PRODUCTION_AUTO_CHECK_INTERVAL_MS
        const val NIGHTLY_AUTO_CHECK_INTERVAL_MS: Long = ReleaseChannel.NIGHTLY_AUTO_CHECK_INTERVAL_MS
        private const val PART_SUFFIX: String = ".part"

        fun formatByteSize(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1024L -> "$safe B"
                safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
                else -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            }
        }

        fun formatRelativeCheckTime(checkedEpochMs: Long, nowEpochMs: Long): String {
            val elapsedSec = ((nowEpochMs - checkedEpochMs) / 1_000L).coerceAtLeast(0L)
            return when {
                elapsedSec < 60L -> "just now"
                elapsedSec < 3_600L -> "${elapsedSec / 60L}m ago"
                elapsedSec < 86_400L -> "${elapsedSec / 3_600L}h ago"
                else -> "${elapsedSec / 86_400L}d ago"
            }
        }
    }
}
