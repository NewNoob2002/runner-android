package com.wycstudios.runner.android.services.keepalive

import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.stores.AppPreferences

data class KeepAliveSnapshot(
    val keepAliveEnabled: Boolean,
    val idleAutoSleepMinutes: Int,
    val openHostFingerprint: String?,
    val openHostName: String?,
    val openHostTurnedOff: Boolean,
    val connectionState: HostConnectionState,
    val appInForeground: Boolean,
    val userDisconnected: Boolean,
    val sleptByIdle: Boolean,
    val serviceCurrentlyRunning: Boolean,
    val lastActivityAtMs: Long,
    val nowMs: Long,
)

sealed interface KeepAliveStatus {
    data class Active(
        val hostName: String,
        val route: RouteKind?,
        val rttMs: Int?,
        val connecting: Boolean,
        val reconnecting: Boolean = false,
    ) : KeepAliveStatus

    data object IdleSlept : KeepAliveStatus
    data object DisconnectedByUser : KeepAliveStatus
    data object WaitingForHost : KeepAliveStatus
    data object Disabled : KeepAliveStatus
}

data class KeepAliveDecision(
    val shouldRunService: Boolean,
    val shouldTriggerIdleSleep: Boolean,
    val nextIdleCheckDelayMs: Long?,
    val status: KeepAliveStatus,
    val notificationTitle: String,
    val notificationBody: String,
)

/**
 * Pure state machine governing [ConnectionForegroundService] lifecycle and idle auto-sleep.
 */
object KeepAlivePolicy {

    fun evaluate(snapshot: KeepAliveSnapshot): KeepAliveDecision {
        if (!snapshot.keepAliveEnabled) {
            return stopped(KeepAliveStatus.Disabled)
        }
        val fp = snapshot.openHostFingerprint
        if (fp == null || snapshot.openHostTurnedOff) {
            return stopped(KeepAliveStatus.WaitingForHost)
        }
        if (snapshot.userDisconnected) {
            return stopped(KeepAliveStatus.DisconnectedByUser)
        }
        if (snapshot.sleptByIdle) {
            return stopped(KeepAliveStatus.IdleSlept)
        }

        val hostName = snapshot.openHostName?.ifBlank { null } ?: fp.take(9)
        val conn = snapshot.connectionState
        val isTerminalStop = conn is HostConnectionState.Revoked ||
            conn is HostConnectionState.Paused ||
            conn is HostConnectionState.RelaySignedOut ||
            conn is HostConnectionState.RouteDisabled
        if (isTerminalStop) {
            return stopped(KeepAliveStatus.WaitingForHost)
        }

        val isConnected = conn is HostConnectionState.Connected
        val isConnecting = conn is HostConnectionState.Connecting
        val canHoldAcrossBlip = snapshot.serviceCurrentlyRunning &&
            (conn is HostConnectionState.Disconnected || conn is HostConnectionState.Error)

        if (!isConnected && !isConnecting && !canHoldAcrossBlip) {
            return stopped(KeepAliveStatus.WaitingForHost)
        }

        val idleMinutes = AppPreferences.normalizeIdleAutoSleepMinutes(snapshot.idleAutoSleepMinutes)
        if (!snapshot.appInForeground && idleMinutes > 0) {
            val budgetMs = idleMinutes * 60_000L
            val elapsedMs = (snapshot.nowMs - snapshot.lastActivityAtMs).coerceAtLeast(0L)
            if (elapsedMs >= budgetMs) {
                return KeepAliveDecision(
                    shouldRunService = false,
                    shouldTriggerIdleSleep = true,
                    nextIdleCheckDelayMs = null,
                    status = KeepAliveStatus.IdleSlept,
                    notificationTitle = "",
                    notificationBody = "",
                )
            }
            val remainingMs = budgetMs - elapsedMs
            return runningDecision(
                hostName = hostName,
                conn = conn,
                nextIdleCheckDelayMs = remainingMs,
            )
        }

        return runningDecision(
            hostName = hostName,
            conn = conn,
            nextIdleCheckDelayMs = null,
        )
    }

    private fun runningDecision(
        hostName: String,
        conn: HostConnectionState,
        nextIdleCheckDelayMs: Long?,
    ): KeepAliveDecision {
        val connected = conn as? HostConnectionState.Connected
        val route = connected?.route
        val rtt = connected?.rttMs
        val connecting = conn is HostConnectionState.Connecting
        val reconnecting = connected == null && !connecting

        val title = when {
            connected != null -> "Connected to $hostName"
            connecting -> "Connecting to $hostName…"
            else -> "Reconnecting to $hostName…"
        }
        val body = buildString {
            if (route != null) {
                append(routeLabel(route))
                if (rtt != null) {
                    append(" · ").append(rtt).append(" ms")
                }
                append(" · End-to-end encrypted · Tap to open")
            } else {
                append("Keeping host channel ready · Tap to open")
            }
        }
        return KeepAliveDecision(
            shouldRunService = true,
            shouldTriggerIdleSleep = false,
            nextIdleCheckDelayMs = nextIdleCheckDelayMs,
            status = KeepAliveStatus.Active(
                hostName = hostName,
                route = route,
                rttMs = rtt,
                connecting = connecting,
                reconnecting = reconnecting,
            ),
            notificationTitle = title,
            notificationBody = body,
        )
    }

    private fun stopped(status: KeepAliveStatus): KeepAliveDecision = KeepAliveDecision(
        shouldRunService = false,
        shouldTriggerIdleSleep = false,
        nextIdleCheckDelayMs = null,
        status = status,
        notificationTitle = "",
        notificationBody = "",
    )

    fun routeLabel(route: RouteKind): String = when (route) {
        RouteKind.Lan -> "LAN"
        RouteKind.Tailscale -> "Tailscale"
        RouteKind.Relay -> "Relay"
    }
}
