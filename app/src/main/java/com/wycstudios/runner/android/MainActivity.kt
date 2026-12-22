package com.wycstudios.runner.android

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.wycstudios.runner.android.services.keepalive.NotificationDeepLink
import com.wycstudios.runner.android.ui.RunnerShell
import com.wycstudios.runner.android.ui.launch.LaunchCoverSpec
import com.wycstudios.runner.android.ui.launch.LaunchCoverView
import com.wycstudios.runner.android.ui.theme.RunnerTheme
import com.wycstudios.runner.android.ui.theme.RunnerThemes
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var wasStopped = false
    private var lastAppliedLightSystemBars: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        splashScreen.setOnExitAnimationListener { splashView ->
            splashView.remove()
        }

        val container = (application as RunnerApp).container
        if (savedInstanceState == null) {
            dispatchIncomingIntent(intent, container)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                container.updateStore.state
                    .map { it.pendingInstallRequest }
                    .distinctUntilChanged()
                    .collect { pending ->
                        if (pending == null) return@collect
                        val apkFile = container.updateStore.consumeInstallRequest() ?: return@collect
                        val result = container.apkInstaller.requestInstall(apkFile)
                        container.updateStore.onInstallLaunchResult(result)
                    }
            }
        }

        val initialSystemDark = isSystemInDarkMode()
        val coldLaunch = container.consumeColdLaunchCover(
            hasSavedInstanceState = savedInstanceState != null,
        )
        val showLaunchCover = LaunchCoverSpec.shouldShowCover(
            coldLaunch = coldLaunch,
            animatorsEnabled = ValueAnimator.areAnimatorsEnabled(),
        )
        applySystemBarStyle(
            isLight = LaunchCoverSpec.resolveSystemBarsLight(
                coverVisible = showLaunchCover,
                systemDark = initialSystemDark,
                resolvedAppThemeIsLight = resolveCurrentAppThemeIsLight(container, initialSystemDark),
            ),
        )

        val coverOwnsSystemBars = mutableStateOf(showLaunchCover)

        setContent {
            val prefs by container.preferencesStore.preferences.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val resolvedSpec = RunnerThemes.resolve(
                mode = prefs.appearanceMode,
                systemDark = systemDark,
                darkThemeId = prefs.darkThemeId,
                lightThemeId = prefs.lightThemeId,
            )
            val useLightSystemBars = LaunchCoverSpec.resolveSystemBarsLight(
                coverVisible = coverOwnsSystemBars.value,
                systemDark = systemDark,
                resolvedAppThemeIsLight = resolvedSpec.isLight,
            )

            LaunchedEffect(useLightSystemBars) {
                applySystemBarStyle(isLight = useLightSystemBars)
            }

            RunnerTheme(
                spec = resolvedSpec,
                uiTextSizeSp = prefs.uiTextSizeSp,
            ) {
                RunnerShell(container = container)
            }
        }

        if (showLaunchCover) {
            val coverView = LaunchCoverView(
                context = this,
                onHandOffSystemBars = {
                    coverOwnsSystemBars.value = false
                    applySystemBarStyle(
                        isLight = resolveCurrentAppThemeIsLight(container, isSystemInDarkMode()),
                    )
                },
            )
            addContentView(
                coverView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
    }

    override fun onStop() {
        wasStopped = true
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        val container = (application as RunnerApp).container
        container.accountStore.onActivityResumed(wasStopped)
        container.updateStore.onActivityResumed()
        wasStopped = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val container = (application as RunnerApp).container
        dispatchIncomingIntent(intent, container)
    }

    private fun isSystemInDarkMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun resolveCurrentAppThemeIsLight(container: RunnerContainer, systemDark: Boolean): Boolean {
        val prefs = container.preferencesStore.current
        return RunnerThemes.resolve(
            mode = prefs.appearanceMode,
            systemDark = systemDark,
            darkThemeId = prefs.darkThemeId,
            lightThemeId = prefs.lightThemeId,
        ).isLight
    }

    private fun applySystemBarStyle(isLight: Boolean) {
        if (lastAppliedLightSystemBars == isLight) return
        lastAppliedLightSystemBars = isLight
        val barStyle = if (isLight) {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        } else {
            SystemBarStyle.dark(Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle,
        )
    }

    private fun dispatchIncomingIntent(intent: Intent?, container: RunnerContainer) {
        if (intent == null || (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        if (dispatchNotificationIntent(intent, container)) return
        dispatchPairingIntent(intent, container)
    }

    private fun dispatchNotificationIntent(intent: Intent?, container: RunnerContainer): Boolean {
        val (target, intentKey) = NotificationDeepLink.fromIntent(intent) ?: return false
        val targetHostFp = when (target) {
            is NotificationDeepLink.Terminal -> target.hostFingerprint
            is NotificationDeepLink.Mission -> target.hostFingerprint
            NotificationDeepLink.Sessions -> null
        }
        if (targetHostFp != null && container.localComputerStore.get(targetHostFp) == null) {
            // Stale notification for a forgotten computer: ignore rather than pushing an unavailable screen.
            return true
        }
        val routed = container.router.handleNotificationDeepLink(target = target, intentKey = intentKey)
        if (routed && targetHostFp != null) {
            container.keepAliveController.onUserInitiatedConnect()
            container.hosts.requestOpenHost(targetHostFp)
        }
        return true
    }

    private fun dispatchPairingIntent(intent: Intent?, container: RunnerContainer) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val data = intent.data ?: return
        if (!data.scheme.equals("runner", ignoreCase = true) || !data.host.equals("pair", ignoreCase = true)) {
            return
        }
        val raw = data.toString()
        val intentKey = "${System.identityHashCode(intent)}:${raw.hashCode()}"
        container.router.handlePairingDeepLink(rawUri = raw, intentKey = intentKey)
    }
}

class HubReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null &&
            isHubReturn(intent.action, intent.dataString, intent.flags) &&
            (application as RunnerApp).container.accountStore.claimBrowserReturn()
        ) {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            )
        }
        finish()
    }
}

internal fun isHubReturn(action: String?, uri: String?, flags: Int): Boolean =
    action == Intent.ACTION_VIEW &&
        uri == "runner://hub/sign-in" &&
        flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
