package com.wycstudios.runner.android.stores

import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.services.keystore.LocalComputer
import com.wycstudios.runner.android.services.keystore.LocalComputerStore
import com.wycstudios.runner.android.services.telemetry.HeartbeatMeta
import com.wycstudios.runner.android.services.telemetry.HeartbeatPayload
import com.wycstudios.runner.android.services.telemetry.TelemetryBuild
import com.wycstudios.runner.android.services.telemetry.TelemetryHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset.UTC

class TelemetryStore(
    scope: CoroutineScope,
    private val preferences: PreferencesStore,
    private val computers: LocalComputerStore,
    private val account: StateFlow<AccountState>,
    private val foreground: StateFlow<Boolean>,
    private val activeConnection: StateFlow<Pair<String?, HostConnectionState>>,
    private val build: TelemetryBuild,
    private val httpClient: TelemetryHttpClient,
    private val now: () -> Instant = Instant::now,
    val heartbeatAvailable: Boolean = BuildConfig.ENABLE_HEARTBEAT,
) {
    val isDevBuild = build.isDevBuild
    private var retryAfter = Instant.MIN
    private var lastSuccess = preferences.current.telemetryLastSentAtIso?.let {
        runCatching { Instant.parse(it).atZone(UTC).toLocalDate() }.getOrNull()
    }

    init {
        if (heartbeatAvailable) {
            scope.launch {
                activeConnection.map { (fingerprint, state) ->
                    val connected = state as? HostConnectionState.Connected
                    if (fingerprint != null && connected != null) fingerprint to connected.route else null
                }.distinctUntilChanged().collect { active ->
                    if (active != null) {
                        try {
                            preferences.recordTelemetryRoute(active.second, now().toEpochMilli())
                        } catch (_: IOException) {
                            // A missed sample must not stop observing future connections.
                        }
                    }
                }
            }
            scope.launch {
                preferences.preferences.map { it.telemetryEnabled }.distinctUntilChanged().collectLatest { enabled ->
                    if (!enabled) return@collectLatest
                    while (currentCoroutineContext().isActive) {
                        foreground.first { it }
                        checkHeartbeat()
                        val instant = now()
                        val midnight = instant.atZone(UTC).toLocalDate().plusDays(1).atStartOfDay(UTC).toInstant()
                        withTimeoutOrNull(midnight.toEpochMilli() - instant.toEpochMilli()) {
                            foreground.first { !it }
                        }
                    }
                }
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        if (!heartbeatAvailable) return
        preferences.setTelemetryEnabled(enabled)
    }

    fun resetInstallId() {
        if (!heartbeatAvailable) return
        preferences.resetTelemetryInstallId()
    }

    private suspend fun checkHeartbeat() {
        if (!heartbeatAvailable || !foreground.value || !preferences.current.telemetryEnabled) return
        try {
            val instant = now()
            val (host, state) = activeConnection.value
            val route = if (host != null) (state as? HostConnectionState.Connected)?.route else null
            preferences.prepareHeartbeat(instant.toEpochMilli(), route)
            val prefs = preferences.current
            val id = prefs.telemetryInstallId ?: return
            if (isDevBuild || instant < retryAfter || lastSuccess == instant.atZone(UTC).toLocalDate()) return
            val paired = computers.current.computers
            val payload = HeartbeatPayload(
                installId = id,
                version = build.version,
                buildStamp = build.stamp,
                channel = build.channel,
                arch = build.arch ?: return,
                remoteEnabled = paired.isNotEmpty(),
                meta = routeMeta(prefs, paired),
            )
            if (preferences.current.telemetryInstallId != id) return
            if (withTimeoutOrNull(5_000L) { httpClient.post(payload) } == true) {
                val sent = now()
                lastSuccess = sent.atZone(UTC).toLocalDate()
                preferences.recordHeartbeatSuccess(sent)
                return
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Telemetry failure is deliberately invisible to the rest of the app.
        }
        retryAfter = now().plusSeconds(3600)
    }

    private fun routeMeta(prefs: AppPreferences, paired: Map<String, LocalComputer>): HeartbeatMeta {
        val signedIn = account.value as? AccountState.SignedIn
        val enabled = paired.flatMap { (fingerprint, computer) ->
            computer.effectiveRoutes(
                globalPriority = prefs.defaultRoutePriority,
                signedIn = signedIn != null,
                relayHostIdOverride = signedIn?.hosts?.firstOrNull { it.fingerprint == fingerprint }?.relayHostId,
                accountOrigin = signedIn?.origin,
            )
        }
        return HeartbeatMeta(
            remoteRoutesEnabled = enabled.map(RouteKind::wireName).distinct().sorted(),
            remoteRoutesUsed7d = prefs.telemetryRouteLastUsedMs.keys.sorted(),
        )
    }
}
