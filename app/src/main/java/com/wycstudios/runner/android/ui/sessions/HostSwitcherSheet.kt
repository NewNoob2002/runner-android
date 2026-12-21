package com.wycstudios.runner.android.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerSecondaryButton
import com.wycstudios.runner.android.ui.components.platformIcon
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostSwitcherSheet(
    computers: List<Computer>,
    openHostFingerprint: String?,
    activeConnectionState: HostConnectionState,
    onDismiss: () -> Unit,
    onSelectComputer: (String) -> Unit,
    onOpenRoutesAndPairing: () -> Unit,
    onScanQr: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val paired = computers.filter { it.paired }
    val active = paired.firstOrNull { it.fingerprint == openHostFingerprint }
    val standby = paired.filter { it.fingerprint != openHostFingerprint && !it.isTurnedOff && it.online }
    val offline = paired.filter { it.fingerprint != openHostFingerprint && (it.isTurnedOff || !it.online) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.panel,
        contentColor = colors.fg,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Computers",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.fg,
                )
                Text(
                    text = "Routes & pairing",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                    modifier = Modifier
                        .clickable(onClick = onOpenRoutesAndPairing)
                        .padding(vertical = 4.dp, horizontal = 6.dp),
                )
            }

            if (active != null) {
                HostSwitcherRow(
                    computer = active,
                    isActive = true,
                    activeConnectionState = activeConnectionState,
                    onClick = { onSelectComputer(active.fingerprint) },
                )
            }
            for (comp in standby) {
                HostSwitcherRow(
                    computer = comp,
                    isActive = false,
                    activeConnectionState = null,
                    onClick = { onSelectComputer(comp.fingerprint) },
                )
            }
            for (comp in offline) {
                HostSwitcherRow(
                    computer = comp,
                    isActive = false,
                    activeConnectionState = null,
                    onClick = { onSelectComputer(comp.fingerprint) },
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            RunnerSecondaryButton(
                text = "Scan QR code or paste link",
                icon = RunnerIcons.QrCode,
                iconTint = colors.accent,
                onClick = onScanQr,
            )
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun HostSwitcherRow(
    computer: Computer,
    isActive: Boolean,
    activeConnectionState: HostConnectionState?,
    onClick: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val connected = activeConnectionState as? HostConnectionState.Connected
    val routeName: (RouteKind) -> String = { kind ->
        when (kind) {
            RouteKind.Lan -> "LAN"
            RouteKind.Tailscale -> "Tailscale"
            RouteKind.Relay -> "Relay"
        }
    }
    val subtitle = when {
        computer.isTurnedOff -> "Turned off"
        isActive && connected != null -> {
            val rtt = connected.rttMs
            if (rtt != null) "${routeName(connected.route)} · $rtt ms" else routeName(connected.route)
        }
        isActive && activeConnectionState is HostConnectionState.Connecting -> "Connecting…"
        isActive && activeConnectionState is HostConnectionState.Revoked -> "Access revoked"
        computer.online -> {
            val route = com.wycstudios.runner.android.ui.computers.ComputersMapProjector.verifiedStandbyRoute(computer)
            if (route != null) "${routeName(route)} · Standby" else "Standby"
        }
        else -> "Offline"
    }
    val dotColor = when {
        isActive && connected != null -> colors.accent
        !isActive && computer.online && computer.activeRoute != null && computer.activeRoute != RouteKind.Relay -> colors.accent
        computer.online -> colors.fg2
        else -> null
    }
    val isOffline = !isActive && (!computer.online || computer.isTurnedOff)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isActive) colors.raised else colors.panel)
            .border(
                width = if (isActive) 1.dp else 0.dp,
                color = if (isActive) colors.lineStrong else androidx.compose.ui.graphics.Color.Transparent,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isActive) colors.panel else colors.raised),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = platformIcon(computer.info.platform),
                contentDescription = null,
                tint = if (isOffline) colors.fg3 else colors.fg,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = computer.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (isOffline) colors.fg3 else colors.fg,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (dotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOffline) colors.fg3 else colors.fg2,
                )
            }
        }
        if (isActive) {
            Icon(
                imageVector = RunnerIcons.Check,
                contentDescription = "Active computer",
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
