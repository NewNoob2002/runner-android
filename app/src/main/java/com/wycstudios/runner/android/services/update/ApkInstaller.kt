package com.wycstudios.runner.android.services.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File
import java.security.MessageDigest
import java.util.Locale

enum class InstallLaunchResult {
    LaunchedInstaller,
    OpenedUnknownSourcesSettings,
    VerificationFailed,
    Failed,
}

data class ApkPackageIdentity(
    val packageName: String,
    val signerSha256Digests: Set<String>,
    val hasMultipleSigners: Boolean = false,
) {
    companion object {
        private val HEX_64 = Regex("^[0-9a-fA-F]{64}$")

        fun sha256Hex(certBytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256")
                .digest(certBytes)
                .joinToString(separator = "") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }

        fun verifyMatch(
            installed: ApkPackageIdentity?,
            candidate: ApkPackageIdentity?,
        ): ApkVerificationResult {
            if (installed == null || installed.packageName.isBlank()) {
                return ApkVerificationResult.InvalidApk("Installed app identity unavailable")
            }
            val installedDigests = normalizeDigests(installed.signerSha256Digests)
                ?: return ApkVerificationResult.InvalidApk("Installed app signing certificates unavailable")
            if (candidate == null || candidate.packageName.isBlank()) {
                return ApkVerificationResult.InvalidApk("Downloaded APK metadata unreadable")
            }
            if (candidate.packageName != installed.packageName) {
                return ApkVerificationResult.PackageNameMismatch(
                    expected = installed.packageName,
                    actual = candidate.packageName,
                )
            }
            val candidateDigests = normalizeDigests(candidate.signerSha256Digests)
                ?: return ApkVerificationResult.InvalidApk("Downloaded APK is unsigned or has invalid signatures")
            if (candidate.hasMultipleSigners != installed.hasMultipleSigners ||
                candidateDigests.size != installedDigests.size
            ) {
                return ApkVerificationResult.SignatureMismatch
            }
            val allMatched = installedDigests.all { expected ->
                candidateDigests.any { actual ->
                    Sha256SumsParser.constantTimeHexEquals(expected, actual)
                }
            }
            return if (allMatched) {
                ApkVerificationResult.Verified
            } else {
                ApkVerificationResult.SignatureMismatch
            }
        }

        private fun normalizeDigests(raw: Set<String>): List<String>? {
            if (raw.isEmpty()) return null
            val normalized = raw.map { it.trim().lowercase(Locale.US) }.distinct()
            if (normalized.any { !HEX_64.matches(it) }) return null
            return normalized
        }
    }
}

sealed class ApkVerificationResult {
    data object Verified : ApkVerificationResult()
    data class InvalidApk(val reason: String) : ApkVerificationResult()
    data class PackageNameMismatch(val expected: String, val actual: String) : ApkVerificationResult()
    data object SignatureMismatch : ApkVerificationResult()
}

fun interface ApkPackageVerifier {
    fun verify(apkFile: File): ApkVerificationResult
}

class AndroidApkPackageVerifier(
    private val context: Context,
) : ApkPackageVerifier {
    override fun verify(apkFile: File): ApkVerificationResult {
        if (!apkFile.isFile) {
            return ApkVerificationResult.InvalidApk("Downloaded APK file is missing")
        }
        val pm = context.packageManager
        val installedInfo = runCatching { getInstalledPackageInfo(pm, context.packageName) }.getOrNull()
        val archiveInfo = runCatching { getArchivePackageInfo(pm, apkFile.absolutePath) }.getOrNull()
        return ApkPackageIdentity.verifyMatch(
            installed = extractIdentity(installedInfo),
            candidate = extractIdentity(archiveInfo),
        )
    }

    private fun getInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    private fun getArchivePackageInfo(pm: PackageManager, archivePath: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                archivePath,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    private fun extractIdentity(info: PackageInfo?): ApkPackageIdentity? {
        if (info == null) return null
        val pkg = info.packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val signingInfo = info.signingInfo
        val signers = signingInfo?.apkContentsSigners.orEmpty()
        val digests = signers.map { sig -> ApkPackageIdentity.sha256Hex(sig.toByteArray()) }.toSet()
        return ApkPackageIdentity(
            packageName = pkg,
            signerSha256Digests = digests,
            hasMultipleSigners = signingInfo?.hasMultipleSigners() == true,
        )
    }
}

interface ApkInstallHandler {
    fun canRequestPackageInstalls(): Boolean
    fun requestInstall(apkFile: File): InstallLaunchResult
}

class AndroidApkInstaller(
    private val context: Context,
    private val apkPackageVerifier: ApkPackageVerifier = AndroidApkPackageVerifier(context),
) : ApkInstallHandler {
    override fun canRequestPackageInstalls(): Boolean =
        context.packageManager.canRequestPackageInstalls()

    override fun requestInstall(apkFile: File): InstallLaunchResult {
        val updatesRoot = runCatching { File(context.cacheDir, UPDATES_CACHE_DIR).canonicalFile }.getOrNull()
            ?: return InstallLaunchResult.Failed
        val canonicalApk = runCatching { apkFile.canonicalFile }.getOrNull()
            ?: return InstallLaunchResult.Failed
        if (!canonicalApk.isFile || canonicalApk.parentFile != updatesRoot) {
            return InstallLaunchResult.Failed
        }
        // Re-verify package name and signing certificates right before install handoff.
        if (apkPackageVerifier.verify(canonicalApk) != ApkVerificationResult.Verified) {
            return InstallLaunchResult.VerificationFailed
        }

        if (!canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri(),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (runCatching { context.startActivity(settingsIntent) }.isSuccess) {
                InstallLaunchResult.OpenedUnknownSourcesSettings
            } else {
                InstallLaunchResult.Failed
            }
        }

        val authority = "${context.packageName}.fileprovider"
        val contentUri = runCatching {
            FileProvider.getUriForFile(context, authority, canonicalApk)
        }.getOrNull() ?: return InstallLaunchResult.Failed

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (runCatching { context.startActivity(installIntent) }.isSuccess) {
            InstallLaunchResult.LaunchedInstaller
        } else {
            InstallLaunchResult.Failed
        }
    }

    companion object {
        const val UPDATES_CACHE_DIR: String = "updates"
        private const val APK_MIME_TYPE: String = "application/vnd.android.package-archive"
    }
}
