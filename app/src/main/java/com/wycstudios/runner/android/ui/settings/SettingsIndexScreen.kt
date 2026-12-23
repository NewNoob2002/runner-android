package com.wycstudios.runner.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wycstudios.runner.android.stores.AccountState
import com.wycstudios.runner.android.stores.AccountStore
import com.wycstudios.runner.android.stores.Hosts
import com.wycstudios.runner.android.stores.PreferencesStore
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerDivider
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.navigation.Destination
import com.wycstudios.runner.android.ui.theme.AppearanceMode
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import com.wycstudios.runner.android.ui.theme.RunnerThemes

internal fun privacySettingsSubtitle(
    heartbeatAvailable: Boolean,
    telemetryEnabled: Boolean,
    isDevBuild: Boolean,
): String = when {
    !heartbeatAvailable -> "Disabled in Runner GT"
    !telemetryEnabled -> "Anonymous heartbeat off"
    isDevBuild -> "Dev build · Heartbeat off"
    else -> "Anonymous heartbeat on"
}

@Composable
fun SettingsIndexScreen(
    accountStore: AccountStore,
    hosts: Hosts,
    preferencesStore: PreferencesStore,
    heartbeatAvailable: Boolean,
    isDevBuild: Boolean,
    aboutSubtitle: String,
    updateBadgeVersion: String? = null,
    onBack: () -> Unit,
    onNavigate: (Destination) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val accountState by accountStore.state.collectAsState()
    val computers by hosts.computers.collectAsState()
    val prefs by preferencesStore.preferences.collectAsState()
    val systemDark = isSystemInDarkTheme()

    val pairedCount = computers.count { it.paired }
    val unpairedCount = computers.count { !it.paired }
    val computersSubtitle = buildList {
        add("$pairedCount paired")
        if (unpairedCount > 0) add("$unpairedCount not paired")
    }.joinToString(" · ")

    val resolvedTheme = RunnerThemes.resolve(
        mode = prefs.appearanceMode,
        systemDark = systemDark,
        darkThemeId = prefs.darkThemeId,
        lightThemeId = prefs.lightThemeId,
    )
    val modeLabel = when (prefs.appearanceMode) {
        AppearanceMode.Auto -> "Auto"
        AppearanceMode.Light -> "Light"
        AppearanceMode.Dark -> "Dark"
    }
    val appearanceSubtitle = "$modeLabel · ${resolvedTheme.label} · ${prefs.uiTextSizeSp} sp"
    val terminalSubtitle = "${prefs.terminalFontName} · ${prefs.terminalFontSizeSp} sp"
    val bgSubtitle = buildString {
        append(if (prefs.keepAliveEnabled) "Keep-alive on" else "Keep-alive off")
        append(" · ")
        append(if (prefs.notifyNeedsYou) "Needs-you alerts" else "Alerts muted")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(title = "Settings", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "account_card") {
                RunnerCard {
                    val signedIn = accountState as? AccountState.SignedIn
                    val displayName = signedIn?.account?.displayName?.ifBlank { signedIn.account.username }
                        ?: "Runner Hub account"
                    val originSubtitle = signedIn?.origin?.removePrefix("https://")?.removePrefix("http://")
                        ?: "Account-free mode · Sign in for Relay"
                    val initial = (signedIn?.account?.displayName?.firstOrNull()
                        ?: signedIn?.account?.username?.firstOrNull()
                        ?: 'R').uppercaseChar().toString()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigate(Destination.SettingsAccount) }
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(colors.raised),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (signedIn != null) {
                                Text(
                                    text = initial,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.fg,
                                )
                            } else {
                                Icon(RunnerIcons.User, null, tint = colors.fg2, modifier = Modifier.size(20.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.fg,
                            )
                            Text(
                                text = originSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.fg2,
                            )
                        }
                        Icon(RunnerIcons.ChevronRight, null, tint = colors.fg3, modifier = Modifier.size(16.dp))
                    }
                }
            }

            item(key = "primary_group") {
                RunnerCard {
                    SettingsNavRow(
                        icon = RunnerIcons.Monitor,
                        title = "Computers",
                        subtitle = computersSubtitle,
                        onClick = { onNavigate(Destination.Computers) },
                    )
                    RunnerDivider()
                    SettingsNavRow(
                        icon = RunnerIcons.Sparkles,
                        title = "Appearance",
                        subtitle = appearanceSubtitle,
                        onClick = { onNavigate(Destination.SettingsAppearance) },
                    )
                    RunnerDivider()
                    SettingsNavRow(
                        icon = RunnerIcons.Terminal,
                        title = "Terminal",
                        subtitle = terminalSubtitle,
                        onClick = { onNavigate(Destination.SettingsTerminal) },
                    )
                    RunnerDivider()
                    SettingsNavRow(
                        icon = RunnerIcons.Bell,
                        title = "Background & Alerts",
                        subtitle = bgSubtitle,
                        iconBg = colors.accentTint,
                        iconTint = colors.accent,
                        onClick = { onNavigate(Destination.SettingsBackground) },
                    )
                }
            }

            item(key = "secondary_group") {
                RunnerCard {
                    SettingsNavRow(
                        icon = RunnerIcons.Shield,
                        title = "Privacy",
                        subtitle = privacySettingsSubtitle(
                            heartbeatAvailable = heartbeatAvailable,
                            telemetryEnabled = prefs.telemetryEnabled,
                            isDevBuild = isDevBuild,
                        ),
                        onClick = { onNavigate(Destination.SettingsPrivacy) },
                    )
                    RunnerDivider()
                    SettingsNavRow(
                        icon = RunnerIcons.Info,
                        title = "About",
                        subtitle = aboutSubtitle,
                        trailingBadge = updateBadgeVersion,
                        onClick = { onNavigate(Destination.SettingsAbout) },
                    )
                    RunnerDivider()
                    SettingsNavRow(
                        icon = RunnerIcons.LifeBuoy,
                        title = "Help & Feedback",
                        subtitle = null,
                        onClick = { onNavigate(Destination.SettingsHelp) },
                    )
                }
            }

            item(key = "pad") { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    iconBg: Color = RunnerThemeTokens.colors.raised,
    iconTint: Color = RunnerThemeTokens.colors.fg,
    trailingBadge: String? = null,
    onClick: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!trailingBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentTint)
                        .border(1.dp, colors.accentBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = trailingBadge,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.accentText,
                        maxLines = 1,
                    )
                }
            }
            Icon(RunnerIcons.ChevronRight, null, tint = colors.fg3, modifier = Modifier.size(16.dp))
        }
    }
}
