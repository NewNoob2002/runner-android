package com.wycstudios.runner.android.ui.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.PairingLink
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.models.SecretRedactor
import com.wycstudios.runner.android.ui.components.BannerTone
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerDivider
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerPrimaryButton
import com.wycstudios.runner.android.ui.components.RunnerSectionLabel
import com.wycstudios.runner.android.ui.components.RunnerStatusBanner
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.permissions.LocalNetworkPermission
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.launch

@Composable
fun ConfirmPairingScreen(
    requestId: Long,
    link: PairingLink,
    expectedFingerprint: String?,
    alreadyPaired: Boolean,
    isSignedIn: Boolean,
    onBack: () -> Unit,
    onPasteDifferentLink: () -> Unit,
    onSignIn: () -> Unit,
    onPair: suspend (PairingLink) -> Result<Computer>,
    onPairedSuccess: (Computer) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pairing by remember(requestId) { mutableStateOf(false) }
    var errorMessage by remember(requestId) { mutableStateOf<String?>(null) }
    var hasLanGrant by remember(requestId) { mutableStateOf(LocalNetworkPermission.hasGrant(context)) }
    var askedLanPermission by remember(requestId) { mutableStateOf(false) }
    var lanDenied by remember(requestId) { mutableStateOf(false) }
    var pendingPermissionRequestId by remember(requestId) { mutableStateOf<Long?>(null) }

    LifecycleResumeEffect(requestId) {
        val granted = LocalNetworkPermission.hasGrant(context)
        hasLanGrant = granted
        if (granted) lanDenied = false
        onPauseOrDispose { }
    }

    val displayName = link.name?.takeIf { it.isNotBlank() } ?: "Runner computer"
    val routes = link.routes()
    val primaryEndpointText = buildList {
        link.lanEndpoint()?.let { add(it.formatHostPort()) }
        link.tailscaleEndpoint()?.let { add(it.formatHostPort()) }
        if (link.relayHostId != null) add("Runner relay")
    }.joinToString(" · ")
    val fingerprintMismatch = expectedFingerprint != null && expectedFingerprint != link.fingerprint
    val needsHubSignIn = link.lan == null && link.tailscale == null && link.relayHostId != null && !isSignedIn
    val hasNonLanRoute = link.tailscale != null || (link.relayHostId != null && isSignedIn)
    val needsLanPermission = link.lan != null && !hasLanGrant

    fun runPairing(effectiveLink: PairingLink) {
        if (pairing) return
        val capturedRequestId = requestId
        errorMessage = null
        pairing = true
        scope.launch {
            val res = onPair(effectiveLink)
            pairing = false
            if (capturedRequestId != requestId) return@launch
            res.fold(
                onSuccess = { computer -> onPairedSuccess(computer) },
                onFailure = { err ->
                    errorMessage = SecretRedactor.redact(
                        err.message ?: "Could not complete pairing handshake.",
                    )
                },
            )
        }
    }

    val lanPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val originatedHere = pendingPermissionRequestId == requestId
        pendingPermissionRequestId = null
        askedLanPermission = true
        hasLanGrant = granted
        if (granted) {
            lanDenied = false
            if (originatedHere) {
                runPairing(link)
            }
        } else {
            lanDenied = true
        }
    }

    fun requestLanPermissionOrSettings() {
        if (pairing) return
        if (askedLanPermission && !LocalNetworkPermission.shouldShowRationale(context)) {
            LocalNetworkPermission.openAppSettings(context)
        } else {
            pendingPermissionRequestId = requestId
            lanPermissionLauncher.launch(LocalNetworkPermission.PERMISSION)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(
            title = "Pairing link",
            onBack = onBack,
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RunnerSectionLabel(text = "Destination")

            RunnerCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.raised),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Monitor,
                            contentDescription = null,
                            tint = colors.fg2,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.fg,
                            )
                            for (route in routes) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colors.accentTint)
                                        .border(1.dp, colors.accentBorder, RoundedCornerShape(999.dp))
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = routeBadgeLabel(route),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.accent,
                                    )
                                }
                            }
                        }
                        Text(
                            text = primaryEndpointText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.fg2,
                        )
                    }
                }

                RunnerDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Fingerprint",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.fg2,
                    )
                    Text(
                        text = link.fingerprint,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.fg,
                    )
                }

                RunnerDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Link validity",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.fg2,
                    )
                    Text(
                        text = "Single-use · 5 min window",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.fg,
                    )
                }
            }

            Text(
                text = if (alreadyPaired) {
                    "This computer is already paired. Re-pairing updates keys and routes in place while keeping your other saved routes."
                } else {
                    "This link works once and expires 5 minutes after it was made. Confirm the fingerprint matches $displayName."
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg2,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            if (fingerprintMismatch) {
                RunnerStatusBanner(
                    title = "Different computer fingerprint",
                    body = "This link's fingerprint does not match the computer you selected to re-pair. Verify before continuing.",
                    tone = BannerTone.Warning,
                    icon = RunnerIcons.ShieldAlert,
                )
            }

            if (needsHubSignIn) {
                RunnerStatusBanner(
                    title = "Sign in required for Relay-only link",
                    body = "This link only includes a Runner Relay route. Sign in to Runner Hub first, or generate a direct LAN/Tailscale QR code.",
                    tone = BannerTone.Warning,
                    icon = RunnerIcons.Cloud,
                    primaryActionLabel = "Sign in to Runner Hub",
                    onPrimaryAction = onSignIn,
                )
            }

            if (needsLanPermission && lanDenied && !pairing) {
                val settingsFallback = askedLanPermission && !LocalNetworkPermission.shouldShowRationale(context)
                RunnerStatusBanner(
                    title = "Local network access denied",
                    body = if (hasNonLanRoute) {
                        "Android blocked local network access for LAN pairing. Grant permission to pair over LAN, or continue via Tailscale / Relay."
                    } else {
                        "Android requires Local network permission to pair with ${link.lanEndpoint()?.formatHostPort() ?: "this computer"} over LAN."
                    },
                    tone = BannerTone.Warning,
                    icon = RunnerIcons.WifiOff,
                    primaryActionLabel = if (settingsFallback) "Open app settings" else "Allow local network",
                    onPrimaryAction = { requestLanPermissionOrSettings() },
                    secondaryActionLabel = if (hasNonLanRoute) "Use Tailscale / Relay" else null,
                    onSecondaryAction = if (hasNonLanRoute) {
                        { runPairing(link) }
                    } else null,
                )
            }

            if (pairing) {
                RunnerStatusBanner(
                    title = "Connecting & pairing…",
                    body = "Completing CPace + Noise XXpsk3 handshake and verifying $displayName's static key fingerprint.",
                    tone = BannerTone.Neutral,
                    icon = RunnerIcons.ShieldCheck,
                )
            }

            if (errorMessage != null) {
                val isLocked = errorMessage!!.contains("lock", ignoreCase = true)
                RunnerStatusBanner(
                    title = if (isLocked) "Pairing locked" else "Couldn't pair with $displayName",
                    body = errorMessage!!,
                    tone = if (isLocked) BannerTone.Danger else BannerTone.Warning,
                    icon = if (isLocked) RunnerIcons.Lock else RunnerIcons.WifiOff,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RunnerPrimaryButton(
                text = if (pairing) "Pairing…" else "Connect & pair",
                icon = RunnerIcons.ShieldCheck,
                enabled = !pairing && !needsHubSignIn,
                onClick = {
                    if (needsLanPermission) {
                        requestLanPermissionOrSettings()
                    } else {
                        runPairing(link)
                    }
                },
            )
            Text(
                text = when {
                    RouteKind.Tailscale in routes && RouteKind.Lan !in routes ->
                        "End-to-end encrypted (Noise) inside your Tailscale tailnet."
                    RouteKind.Lan in routes ->
                        "End-to-end encrypted (Noise) directly over your local network."
                    else ->
                        "End-to-end encrypted (Noise) through Runner relay."
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg3,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Paste a different link",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
                modifier = Modifier
                    .clickable(enabled = !pairing, onClick = onPasteDifferentLink)
                    .padding(vertical = 4.dp, horizontal = 8.dp),
            )
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}

private fun routeBadgeLabel(route: RouteKind): String = when (route) {
    RouteKind.Lan -> "LAN"
    RouteKind.Tailscale -> "Tailscale"
    RouteKind.Relay -> "Relay"
}
