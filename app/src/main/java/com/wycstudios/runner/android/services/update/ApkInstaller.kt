package com.wycstudios.runner.android.services.update

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File

enum class InstallLaunchResult {
    LaunchedInstaller,
    OpenedUnknownSourcesSettings,
    Failed,
}

interface ApkInstallHandler {
    fun canRequestPackageInstalls(): Boolean
    fun requestInstall(apkFile: File): InstallLaunchResult
}

class AndroidApkInstaller(
    private val context: Context,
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
