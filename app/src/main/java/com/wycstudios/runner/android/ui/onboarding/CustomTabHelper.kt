package com.wycstudios.runner.android.ui.onboarding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

object ExternalLinks {
    const val PRIVACY_GUIDE_URL: String = "https://runnersh.dev/docs/guides/privacy/"
    const val RUNNER_DESKTOP_URL: String = "https://github.com/yicheng47/runner"
    const val RUNNER_ANDROID_URL: String = "https://github.com/NewNoob2002/runner-android"
    const val RUNNER_ANDROID_RELEASES_URL: String = "https://github.com/NewNoob2002/runner-android/releases"
    const val RUNNER_ANDROID_NIGHTLY_RELEASE_URL: String =
        "https://github.com/NewNoob2002/runner-android/releases/tag/nightly"
    const val RUNNER_ANDROID_ISSUES_URL: String = "https://github.com/NewNoob2002/runner-android/issues"

    fun openInCustomTab(context: Context, url: String) {
        val uri = runCatching { url.toUri() }.getOrNull() ?: return
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") return
        val launched = runCatching {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            customTabsIntent.launchUrl(context, uri)
        }.isSuccess
        if (!launched) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        manager.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun readClipboardText(context: Context): String? {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }
}
