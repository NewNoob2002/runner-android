package com.wycstudios.runner.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import com.wycstudios.runner.android.RunnerContainer
import com.wycstudios.runner.android.stores.AccountState
import com.wycstudios.runner.android.ui.computers.ComputerDetailScreen
import com.wycstudios.runner.android.ui.computers.ComputersScreen
import com.wycstudios.runner.android.ui.missions.MissionScreen
import com.wycstudios.runner.android.ui.navigation.Destination
import com.wycstudios.runner.android.ui.onboarding.ConfirmPairingScreen
import com.wycstudios.runner.android.ui.onboarding.FirstLaunchScreen
import com.wycstudios.runner.android.ui.onboarding.HubSignInScreen
import com.wycstudios.runner.android.ui.onboarding.PairWithPinScreen
import com.wycstudios.runner.android.ui.onboarding.QrScannerScreen
import com.wycstudios.runner.android.ui.sessions.SessionsScreen
import com.wycstudios.runner.android.ui.settings.AppearanceScreen
import com.wycstudios.runner.android.ui.settings.BackgroundAlertsScreen
import com.wycstudios.runner.android.ui.settings.PrivacySettingsScreen
import com.wycstudios.runner.android.ui.settings.SettingsAboutScreen
import com.wycstudios.runner.android.ui.settings.SettingsAccountScreen
import com.wycstudios.runner.android.ui.settings.SettingsHelpScreen
import com.wycstudios.runner.android.ui.settings.SettingsIndexScreen
import com.wycstudios.runner.android.ui.settings.TerminalSettingsScreen
import com.wycstudios.runner.android.ui.terminal.TerminalScreen
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens

@Composable
fun RunnerShell(container: RunnerContainer) {
    val colors = RunnerThemeTokens.colors
    val navState by container.router.state.collectAsState()
    val accountState by container.accountStore.state.collectAsState()
    val computers by container.hosts.computers.collectAsState()
    val prefs by container.preferencesStore.preferences.collectAsState()
    val updateState by container.updateStore.state.collectAsState()

    val isSignedIn = accountState is AccountState.SignedIn
    val router = container.router

    BackHandler(enabled = navState.searchActive || navState.canGoBack) {
        if (navState.searchActive && navState.current == Destination.Sessions) {
            router.closeSearch()
        } else {
            router.popBack()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.bg,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            when (val dest = navState.current) {
                Destination.FirstLaunch -> FirstLaunchScreen(
                    deepLinkError = navState.deepLinkError,
                    onDismissDeepLinkError = { router.clearDeepLinkError() },
                    onPairComputer = { router.navigate(Destination.QrScanner()) },
                    onSkip = {
                        container.preferencesStore.setHasSkippedOnboarding(true)
                        router.skipOnboarding()
                    },
                    onSignIn = { router.navigate(Destination.HubSignIn) },
                )

                Destination.Sessions -> SessionsScreen(
                    hosts = container.hosts,
                    router = router,
                    navState = navState,
                    isSignedIn = isSignedIn,
                    showUpdateDot = updateState.showSettingsDot,
                )

                is Destination.QrScanner -> QrScannerScreen(
                    onBack = { router.popBack() },
                    onLinkParsed = { link ->
                        router.openConfirmPairingLink(
                            link = link,
                            expectedFingerprint = dest.expectedFingerprint,
                        )
                    },
                )

                is Destination.ConfirmPairingLink -> key(dest.requestId) {
                    ConfirmPairingScreen(
                        requestId = dest.requestId,
                        link = dest.link,
                        expectedFingerprint = dest.expectedFingerprint,
                        alreadyPaired = container.localComputerStore.get(dest.link.fingerprint) != null,
                        isSignedIn = isSignedIn,
                        onBack = { router.popBack() },
                        onPasteDifferentLink = {
                            router.replaceTop(Destination.QrScanner(expectedFingerprint = dest.expectedFingerprint))
                        },
                        onSignIn = { router.navigate(Destination.HubSignIn) },
                        onPair = { link -> container.hosts.pairWithLink(link) },
                        onPairedSuccess = { computer ->
                            router.onPairingCompleted(
                                fingerprint = computer.fingerprint,
                                returnToComputerDetail = dest.expectedFingerprint != null,
                                expectedRequestId = dest.requestId,
                            )
                        },
                    )
                }

                is Destination.PairWithPin -> PairWithPinScreen(
                    fingerprint = dest.fingerprint,
                    computerName = dest.computerName,
                    onClose = { router.popBack() },
                    onScanQrInstead = {
                        router.replaceTop(Destination.QrScanner(expectedFingerprint = dest.fingerprint))
                    },
                    onSubmitPin = { pin ->
                        container.hosts.pairWithRelayPin(
                            fingerprint = dest.fingerprint,
                            relayHostId = dest.relayHostId,
                            pin = pin,
                            displayName = dest.computerName,
                        )
                    },
                    onPairedSuccess = { computer ->
                        router.onPairingCompleted(
                            fingerprint = computer.fingerprint,
                            returnToComputerDetail = dest.returnToDetail,
                        )
                    },
                )

                Destination.HubSignIn -> HubSignInScreen(
                    accountStore = container.accountStore,
                    deviceName = prefs.deviceName,
                    onBack = { router.popBack() },
                    onSignedIn = {
                        container.hosts.requestSyncAccountHosts()
                        if (router.onHubSignInCompleted()) {
                            container.preferencesStore.setHasSkippedOnboarding(true)
                        }
                    },
                )

                is Destination.Terminal -> key(dest.hostFingerprint, dest.sessionId) {
                    TerminalScreen(
                        host = container.hosts.hostStoreFor(dest.hostFingerprint),
                        onReconnect = {
                            container.keepAliveController.onUserInitiatedConnect()
                            container.hosts.requestOpenHost(dest.hostFingerprint)
                        },
                        destination = dest,
                        router = router,
                        prefs = prefs,
                    )
                }

                is Destination.Mission -> key(dest.hostFingerprint, dest.missionId) {
                    val hostName = computers.firstOrNull { it.fingerprint == dest.hostFingerprint }?.name ?: "Computer"
                    MissionScreen(
                        hostName = hostName,
                        hostStore = container.hosts.hostStoreFor(dest.hostFingerprint),
                        appScope = container.appScope,
                        destination = dest,
                        router = router,
                        prefs = prefs,
                        onReconnect = {
                            container.keepAliveController.onUserInitiatedConnect()
                            container.hosts.requestOpenHost(dest.hostFingerprint)
                        },
                        onActiveAgentChanged = { sessionId ->
                            container.notificationDispatcher.setActiveMissionAgentSessionId(sessionId)
                        },
                    )
                }

                Destination.SettingsIndex -> SettingsIndexScreen(
                    accountStore = container.accountStore,
                    hosts = container.hosts,
                    preferencesStore = container.preferencesStore,
                    heartbeatAvailable = container.telemetryStore.heartbeatAvailable,
                    isDevBuild = container.telemetryStore.isDevBuild,
                    aboutSubtitle = updateState.settingsAboutSubtitle,
                    updateBadgeVersion = updateState.settingsBadgeVersion,
                    onBack = { router.popBack() },
                    onNavigate = { router.navigate(it) },
                )

                Destination.SettingsAccount -> SettingsAccountScreen(
                    accountStore = container.accountStore,
                    hosts = container.hosts,
                    onBack = { router.popBack() },
                    onSignIn = { router.navigate(Destination.HubSignIn) },
                )

                Destination.Computers -> ComputersScreen(
                    hosts = container.hosts,
                    isSignedIn = isSignedIn,
                    onBack = { router.popBack() },
                    onScanQr = { router.navigate(Destination.QrScanner()) },
                    onOpenComputerDetail = { fp -> router.navigate(Destination.ComputerDetail(fp)) },
                    onPairWithPin = { comp ->
                        val relayId = comp.relayHostId
                        if (relayId != null) {
                            router.navigate(
                                Destination.PairWithPin(
                                    fingerprint = comp.fingerprint,
                                    relayHostId = relayId,
                                    computerName = comp.name,
                                ),
                            )
                        }
                    },
                )

                is Destination.ComputerDetail -> ComputerDetailScreen(
                    fingerprint = dest.fingerprint,
                    hosts = container.hosts,
                    preferencesStore = container.preferencesStore,
                    isSignedIn = isSignedIn,
                    onBack = { router.popBack() },
                    onScanQrForComputer = {
                        router.navigate(Destination.QrScanner(expectedFingerprint = dest.fingerprint))
                    },
                    onRepairWithPin = { relayId, name ->
                        router.navigate(
                            Destination.PairWithPin(
                                fingerprint = dest.fingerprint,
                                relayHostId = relayId,
                                computerName = name,
                                returnToDetail = true,
                            ),
                        )
                    },
                    onForgotten = {
                        if (navState.activeCreateSheet?.hostFingerprint == dest.fingerprint) {
                            router.closeCreateSheet()
                        }
                        router.popBack()
                    },
                )

                Destination.SettingsAppearance -> AppearanceScreen(
                    preferencesStore = container.preferencesStore,
                    onBack = { router.popBack() },
                )

                Destination.SettingsTerminal -> TerminalSettingsScreen(
                    preferencesStore = container.preferencesStore,
                    onBack = { router.popBack() },
                )

                Destination.SettingsBackground -> BackgroundAlertsScreen(
                    preferencesStore = container.preferencesStore,
                    hosts = container.hosts,
                    keepAliveController = container.keepAliveController,
                    notificationDispatcher = container.notificationDispatcher,
                    onBack = { router.popBack() },
                )

                Destination.SettingsPrivacy -> PrivacySettingsScreen(
                    heartbeatAvailable = container.telemetryStore.heartbeatAvailable,
                    enabled = prefs.telemetryEnabled,
                    installId = prefs.telemetryInstallId,
                    isDevBuild = container.telemetryStore.isDevBuild,
                    onEnabledChange = container.telemetryStore::setEnabled,
                    onReset = container.telemetryStore::resetInstallId,
                    onBack = { router.popBack() },
                )

                Destination.SettingsAbout -> SettingsAboutScreen(
                    updateStore = container.updateStore,
                    onBack = { router.popBack() },
                )

                Destination.SettingsHelp -> SettingsHelpScreen(
                    onBack = { router.popBack() },
                )
            }
        }
    }
}
