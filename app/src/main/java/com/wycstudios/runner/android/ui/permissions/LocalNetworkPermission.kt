package com.wycstudios.runner.android.ui.permissions

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.RouteKind

object LocalNetworkPermission {
    const val PERMISSION: String = "android.permission.ACCESS_LOCAL_NETWORK"
    const val MIN_RUNTIME_SDK: Int = 37

    fun requiresRuntimeGrant(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= MIN_RUNTIME_SDK

    fun hasGrant(context: Context): Boolean =
        !requiresRuntimeGrant() ||
            ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun shouldShowRationale(context: Context): Boolean {
        if (!requiresRuntimeGrant()) return false
        val activity = context.findActivity() ?: return false
        return ActivityCompat.shouldShowRequestPermissionRationale(activity, PERMISSION)
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            "package:${context.packageName}".toUri(),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun isLanEnabledFor(computer: Computer): Boolean {
        if (computer.isTurnedOff) return false
        if (computer.lanEndpoint == null) return false
        val disabled = computer.routeOverride?.disabled.orEmpty()
        return RouteKind.Lan !in disabled
    }

    fun hasNonLanFallback(computer: Computer, isSignedIn: Boolean): Boolean {
        if (computer.isTurnedOff) return false
        val disabled = computer.routeOverride?.disabled.orEmpty()
        val hasTs = computer.tailscaleEndpoint != null && RouteKind.Tailscale !in disabled
        val hasRelay = isSignedIn && computer.relayConfigured && RouteKind.Relay !in disabled
        return hasTs || hasRelay
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
