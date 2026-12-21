package com.wycstudios.runner.android.ui.computers

import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.DirectEndpoint
import com.wycstudios.runner.android.models.DirectProbeFailureKind
import com.wycstudios.runner.android.models.DirectRouteDiagnostic
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.services.connection.HostConnectionState

enum class MapNodeRole { Active, Standby, Unpaired }

data class MapComputerNode(
    val computer: Computer,
    val role: MapNodeRole,
    val route: RouteKind?,
    val rttMs: Int?,
)

data class ComputersMapProjection(
    val reachableNodes: List<MapComputerNode>,
    val offlineComputers: List<Computer>,
    val activeNode: MapComputerNode?,
    val standbyCount: Int,
    val unpairedOnlineCount: Int,
)

object ComputersMapProjector {
    /**
     * Classifies paired and unpaired computers by actual connectivity rather than selection:
     * - Actively connected host -> [MapNodeRole.Active] with its connected route/RTT
     * - Online, non-turned-off paired hosts -> [MapNodeRole.Standby] using ONLY verified reachable
     *   route (`activeRoute`) or Relay fallback when Relay-configured (never claiming a failed LAN/TS route)
     * - Turned off or offline paired hosts -> [offlineComputers] tray
     * - Online unpaired Hub hosts -> [MapNodeRole.Unpaired]
     */
    fun project(
        computers: List<Computer>,
        openHostFingerprint: String?,
        activeConnection: HostConnectionState?,
    ): ComputersMapProjection {
        val connected = activeConnection as? HostConnectionState.Connected
        val reachable = ArrayList<MapComputerNode>()
        val offline = ArrayList<Computer>()
        var activeNode: MapComputerNode? = null
        var standbyCount = 0
        var unpairedOnline = 0

        val paired = computers.filter { it.paired }
        val unpaired = computers.filter { !it.paired }

        // Place active connected computer first when genuinely connected.
        val activeComp = paired.firstOrNull { it.fingerprint == openHostFingerprint }
        if (activeComp != null) {
            if (!activeComp.isTurnedOff && connected != null) {
                val node = MapComputerNode(
                    computer = activeComp,
                    role = MapNodeRole.Active,
                    route = connected.route,
                    rttMs = connected.rttMs,
                )
                activeNode = node
                reachable.add(node)
            } else if (!activeComp.isTurnedOff && activeComp.online) {
                val route = verifiedStandbyRoute(activeComp)
                reachable.add(
                    MapComputerNode(
                        computer = activeComp,
                        role = MapNodeRole.Standby,
                        route = route,
                        rttMs = if (route != null && route != RouteKind.Relay) activeComp.activeRttMs else null,
                    ),
                )
                standbyCount++
            } else {
                offline.add(activeComp)
            }
        }

        for (comp in paired) {
            if (comp.fingerprint == openHostFingerprint) continue
            if (!comp.isTurnedOff && comp.online) {
                val route = verifiedStandbyRoute(comp)
                reachable.add(
                    MapComputerNode(
                        computer = comp,
                        role = MapNodeRole.Standby,
                        route = route,
                        rttMs = if (route != null && route != RouteKind.Relay) comp.activeRttMs else null,
                    ),
                )
                standbyCount++
            } else {
                offline.add(comp)
            }
        }

        for (comp in unpaired) {
            if (comp.online) {
                reachable.add(
                    MapComputerNode(
                        computer = comp,
                        role = MapNodeRole.Unpaired,
                        route = if (comp.relayConfigured) RouteKind.Relay else null,
                        rttMs = null,
                    ),
                )
                unpairedOnline++
            }
        }

        return ComputersMapProjection(
            reachableNodes = reachable,
            offlineComputers = offline,
            activeNode = activeNode,
            standbyCount = standbyCount,
            unpairedOnlineCount = unpairedOnline,
        )
    }

    fun verifiedStandbyRoute(computer: Computer): RouteKind? {
        if (computer.activeRoute != null) return computer.activeRoute
        val disabled = computer.routeOverride?.disabled.orEmpty()
        return if (computer.relayConfigured && RouteKind.Relay !in disabled) RouteKind.Relay else null
    }
}

data class RouteRowModel(
    val kind: RouteKind,
    val title: String,
    val subtitle: String,
    val badgeText: String,
    val badgeActive: Boolean,
    val badgeWarning: Boolean,
    val enabled: Boolean,
    val configured: Boolean,
    val editable: Boolean,
    val endpoint: DirectEndpoint?,
)

data class RouteControlProjection(
    val orderedRoutes: List<RouteKind>,
    val rows: List<RouteRowModel>,
    val isTurnedOff: Boolean,
    val hasCustomPolicy: Boolean,
)

object RouteControlProjector {
    fun project(
        computer: Computer,
        activeConnectionState: HostConnectionState?,
        globalDefaultPriority: List<RouteKind>,
        isSignedIn: Boolean,
        hasLanPermission: Boolean = true,
    ): RouteControlProjection {
        val policy = computer.routeOverride
        val ordered = if (policy != null && !policy.useDefault && policy.order.isNotEmpty()) {
            RouteKind.normalizePriority(policy.order)
        } else {
            RouteKind.normalizePriority(globalDefaultPriority)
        }
        val disabled = policy?.disabled.orEmpty()
        val turnedOff = computer.isTurnedOff
        val connected = activeConnectionState as? HostConnectionState.Connected

        val rows = ordered.map { kind ->
            val enabled = !turnedOff && kind !in disabled
            when (kind) {
                RouteKind.Lan -> buildDirectRow(
                    kind = RouteKind.Lan,
                    title = "Local network",
                    endpoint = computer.lanEndpoint,
                    diagnostic = computer.lanDiagnostic,
                    enabled = enabled,
                    isActiveConnected = connected?.route == RouteKind.Lan,
                    activeRttMs = if (connected?.route == RouteKind.Lan) connected.rttMs
                    else if (connected == null && computer.activeRoute == RouteKind.Lan) computer.activeRttMs else null,
                    turnedOff = turnedOff,
                    permissionBlocked = !hasLanPermission,
                )
                RouteKind.Tailscale -> buildDirectRow(
                    kind = RouteKind.Tailscale,
                    title = "Tailscale",
                    endpoint = computer.tailscaleEndpoint,
                    diagnostic = computer.tailscaleDiagnostic,
                    enabled = enabled,
                    isActiveConnected = connected?.route == RouteKind.Tailscale,
                    activeRttMs = if (connected?.route == RouteKind.Tailscale) connected.rttMs
                    else if (connected == null && computer.activeRoute == RouteKind.Tailscale) computer.activeRttMs else null,
                    turnedOff = turnedOff,
                    permissionBlocked = false,
                )
                RouteKind.Relay -> {
                    val configured = computer.relayConfigured
                    val activeRelay = connected?.route == RouteKind.Relay
                    val badgeText = when {
                        turnedOff || !enabled -> "Off"
                        !isSignedIn -> "Sign in"
                        !configured -> "Not set"
                        activeRelay -> connected?.rttMs?.let { "$it ms" } ?: "Active"
                        else -> "Ready"
                    }
                    val subtitle = when {
                        !isSignedIn -> "Sign in to Runner Hub for fallback"
                        !configured -> "Not linked to Runner relay"
                        else -> "Cloud fallback"
                    }
                    RouteRowModel(
                        kind = RouteKind.Relay,
                        title = "Runner relay",
                        subtitle = subtitle,
                        badgeText = badgeText,
                        badgeActive = enabled && activeRelay,
                        badgeWarning = false,
                        enabled = enabled,
                        configured = configured && isSignedIn,
                        editable = false,
                        endpoint = null,
                    )
                }
            }
        }

        val hasCustom = policy != null && !policy.isDefault
        return RouteControlProjection(
            orderedRoutes = ordered,
            rows = rows,
            isTurnedOff = turnedOff,
            hasCustomPolicy = hasCustom,
        )
    }

    fun moveRoute(order: List<RouteKind>, fromIndex: Int, toIndex: Int): List<RouteKind> {
        val normalized = RouteKind.normalizePriority(order)
        if (fromIndex !in normalized.indices || toIndex !in normalized.indices || fromIndex == toIndex) {
            return normalized
        }
        val mutable = normalized.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun shortLabel(kind: RouteKind): String = when (kind) {
        RouteKind.Lan -> "LAN"
        RouteKind.Tailscale -> "Tailscale"
        RouteKind.Relay -> "Relay"
    }

    private fun buildDirectRow(
        kind: RouteKind,
        title: String,
        endpoint: DirectEndpoint?,
        diagnostic: DirectRouteDiagnostic?,
        enabled: Boolean,
        isActiveConnected: Boolean,
        activeRttMs: Int?,
        turnedOff: Boolean,
        permissionBlocked: Boolean,
    ): RouteRowModel {
        val configured = endpoint != null
        val diagLabel = diagnostic?.let { diagnosticText(it.kind) }
        val badgeText = when {
            turnedOff || !enabled -> "Off"
            !configured -> "Not set"
            permissionBlocked -> "Permission"
            isActiveConnected -> activeRttMs?.let { "$it ms" } ?: "Active"
            activeRttMs != null -> "$activeRttMs ms"
            diagLabel != null -> diagLabel
            else -> "Ready"
        }
        return RouteRowModel(
            kind = kind,
            title = title,
            subtitle = endpoint?.formatHostPort() ?: "Tap to add address",
            badgeText = badgeText,
            badgeActive = enabled && !permissionBlocked && (isActiveConnected || activeRttMs != null),
            badgeWarning = enabled && (permissionBlocked || (diagLabel != null && !isActiveConnected && activeRttMs == null)),
            enabled = enabled,
            configured = configured,
            editable = true,
            endpoint = endpoint,
        )
    }

    private fun diagnosticText(kind: DirectProbeFailureKind): String = when (kind) {
        DirectProbeFailureKind.TimedOut -> "Timed out"
        DirectProbeFailureKind.ConnectionRefused -> "Refused"
        DirectProbeFailureKind.HostMismatch -> "Key mismatch"
        DirectProbeFailureKind.Unreachable -> "Unreachable"
    }
}
