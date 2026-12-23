package com.wycstudios.runner.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wycstudios.runner.android.models.SecretRedactor
import com.wycstudios.runner.android.services.update.ReleaseChannel
import com.wycstudios.runner.android.stores.AccountState
import com.wycstudios.runner.android.stores.AccountStore
import com.wycstudios.runner.android.stores.Hosts
import com.wycstudios.runner.android.stores.UpdateStage
import com.wycstudios.runner.android.stores.UpdateStore
import com.wycstudios.runner.android.stores.UpdateUiState
import com.wycstudios.runner.android.ui.components.AccentSpinner
import com.wycstudios.runner.android.ui.components.RunnerBrandMark
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerDivider
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerPrimaryButton
import com.wycstudios.runner.android.ui.components.RunnerSecondaryButton
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.onboarding.ExternalLinks
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SettingsAccountScreen(
    accountStore: AccountStore,
    hosts: Hosts,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    val accountState by accountStore.state.collectAsState()
    var syncing by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(title = "Account", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val state = accountState) {
                is AccountState.SignedIn -> {
                    item {
                        RunnerCard {
                            InfoRow("Display name", state.account.displayName.ifBlank { state.account.username.ifBlank { "Runner User" } })
                            RunnerDivider()
                            InfoRow("Username", state.account.username.ifBlank { "—" })
                            RunnerDivider()
                            InfoRow("Origin", state.origin)
                            RunnerDivider()
                            InfoRow("Account computers", state.hosts.size.toString())
                        }
                    }
                    item {
                        RunnerSecondaryButton(
                            text = if (syncing || state.syncing) "Syncing computers…" else "Sync computers",
                            icon = RunnerIcons.Refresh,
                            enabled = !syncing && !state.syncing,
                            onClick = {
                                syncing = true
                                statusMessage = null
                                scope.launch {
                                    val res = hosts.syncAccountHosts()
                                    syncing = false
                                    statusMessage = res.fold(
                                        onSuccess = { "Synced ${it.size} account computers." },
                                        onFailure = { SecretRedactor.redact(it.message ?: "Sync failed.") },
                                    )
                                }
                            },
                        )
                    }
                    item {
                        RunnerCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { confirmSignOut = true }
                                    .padding(horizontal = 16.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(RunnerIcons.MinusCircle, null, tint = colors.danger, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "Sign out of Runner Hub",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.danger,
                                )
                            }
                        }
                    }
                    item {
                        Text(
                            text = "Signing out stops Runner Relay fallback while keeping all paired direct LAN and Tailscale computers intact.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fg3,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }

                is AccountState.SignedOut, is AccountState.Enrolling -> {
                    item {
                        RunnerCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "Account-free mode",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.fg,
                                )
                                Text(
                                    text = "Direct LAN and Tailscale pairing work without an account. Sign in to Runner Hub only if you want Runner Relay fallback and 6-digit PIN pairing.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.fg2,
                                )
                                RunnerPrimaryButton(
                                    text = "Sign in to Runner Hub",
                                    icon = RunnerIcons.ExternalLink,
                                    onClick = onSignIn,
                                )
                            }
                        }
                    }
                }
            }

            if (statusMessage != null) {
                item {
                    Text(statusMessage!!, style = MaterialTheme.typography.bodySmall, color = colors.fg2)
                }
            }
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            containerColor = colors.panel,
            titleContentColor = colors.fg,
            textContentColor = colors.fg2,
            title = { Text("Sign out of Runner Hub?") },
            text = {
                Text("Relay routes will be disabled until you sign in again. Paired direct LAN and Tailscale computers are preserved.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmSignOut = false
                        scope.launch {
                            val res = accountStore.signOut()
                            statusMessage = res.exceptionOrNull()?.message?.let(SecretRedactor::redact)
                        }
                    },
                ) {
                    Text("Sign out", color = colors.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) {
                    Text("Cancel", color = colors.fg2)
                }
            },
        )
    }
}

@Composable
fun SettingsAboutScreen(
    updateStore: UpdateStore,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val updateState by updateStore.state.collectAsState()
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(updateState.stage, updateState.lastCheckedEpochMs) {
        nowEpochMs = System.currentTimeMillis()
        if (updateState.enabled &&
            updateState.stage is UpdateStage.UpToDate &&
            updateState.lastCheckedEpochMs > 0L
        ) {
            while (true) {
                delay(30_000L)
                nowEpochMs = System.currentTimeMillis()
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(title = "About", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (updateState.enabled) {
                item(key = "update_hero") {
                    val fallbackReleasesUrl = when (updateState.channel) {
                        ReleaseChannel.Production -> ExternalLinks.RUNNER_ANDROID_RELEASES_URL
                        ReleaseChannel.Nightly -> ExternalLinks.RUNNER_ANDROID_NIGHTLY_RELEASE_URL
                    }
                    AboutUpdateHeroCard(
                        state = updateState,
                        nowEpochMs = nowEpochMs,
                        onCheckForUpdates = { updateStore.checkNow() },
                        onDownloadUpdate = { updateStore.downloadUpdate() },
                        onCancelDownload = { updateStore.cancelDownload() },
                        onSkipVersion = { updateStore.skipAvailableVersion() },
                        onInstallUpdate = { updateStore.installReadyApk() },
                        onDiscardUpdate = { updateStore.discardDownloadedApk() },
                        onRetry = { updateStore.retry() },
                        onOpenReleaseNotes = { url -> ExternalLinks.openInCustomTab(context, url) },
                        onOpenReleases = {
                            ExternalLinks.openInCustomTab(context, fallbackReleasesUrl)
                        },
                    )
                }
            }
            item(key = "details_card") {
                RunnerCard {
                    if (updateState.enabled) {
                        InfoRow("Installed version", updateState.detailsInstalledVersion)
                        val buildValue = updateState.detailsBuildValue
                        if (buildValue != null) {
                            RunnerDivider()
                            InfoRow("Build", buildValue)
                        }
                        RunnerDivider()
                        InfoRow("Channel", updateState.detailsChannelValue)
                        RunnerDivider()
                        InfoRow("Distribution", "GitHub Releases")
                    } else {
                        InfoRow("Application", "Runner GT")
                        RunnerDivider()
                        InfoRow("Version", updateState.detailsInstalledVersion)
                        val buildValue = updateState.detailsBuildValue
                        if (buildValue != null) {
                            RunnerDivider()
                            InfoRow("Build", buildValue)
                        }
                        RunnerDivider()
                        InfoRow("Channel", updateState.detailsChannelValue)
                    }
                    RunnerDivider()
                    InfoRow("Companion protocol", "v1 (Noise + CPace)")
                    RunnerDivider()
                    InfoRow("License", "AGPLv3")
                }
            }
            item(key = "links_card") {
                RunnerCard {
                    if (updateState.enabled) {
                        LinkRow("All GitHub Releases") {
                            ExternalLinks.openInCustomTab(context, ExternalLinks.RUNNER_ANDROID_RELEASES_URL)
                        }
                        RunnerDivider()
                    }
                    LinkRow("Runner GT on GitHub") {
                        ExternalLinks.openInCustomTab(context, ExternalLinks.RUNNER_ANDROID_URL)
                    }
                    RunnerDivider()
                    LinkRow("Runner Desktop on GitHub") {
                        ExternalLinks.openInCustomTab(context, ExternalLinks.RUNNER_DESKTOP_URL)
                    }
                }
            }
            item(key = "bottom_pad") { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutUpdateHeroCard(
    state: UpdateUiState,
    nowEpochMs: Long,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onCancelDownload: () -> Unit,
    onSkipVersion: () -> Unit,
    onInstallUpdate: () -> Unit,
    onDiscardUpdate: () -> Unit,
    onRetry: () -> Unit,
    onOpenReleaseNotes: (String) -> Unit,
    onOpenReleases: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val stage = state.stage
    val borderColor = when (stage) {
        is UpdateStage.Available,
        is UpdateStage.Downloading,
        is UpdateStage.Verifying,
        is UpdateStage.ReadyToInstall,
        is UpdateStage.Skipped,
        -> colors.accentBorder
        is UpdateStage.Failed -> colors.dangerBorder
        is UpdateStage.UpToDate,
        is UpdateStage.Checking,
        -> colors.line
    }

    RunnerCard(borderColor = borderColor) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RunnerBrandMark(size = 44.dp, alwaysDarkTile = true)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Runner GT",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val isNightly = state.channel == ReleaseChannel.Nightly
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.raised)
                                .padding(
                                    horizontal = if (isNightly) 6.dp else 7.dp,
                                    vertical = 2.dp,
                                ),
                        ) {
                            if (isNightly) {
                                val shaText = state.installedBuildSha ?: "dev"
                                val baseStyle = MaterialTheme.typography.labelMedium
                                Text(
                                    text = buildAnnotatedString {
                                        append("Nightly (")
                                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                                            append(shaText)
                                        }
                                        append(")")
                                    },
                                    style = baseStyle.copy(
                                        fontSize = (baseStyle.fontSize.value - 0.5f).sp,
                                    ),
                                    color = colors.fg2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Text(
                                    text = state.aboutHeroInstalledPill,
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.fg2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    UpdateHeroStatusRow(
                        stage = stage,
                        lastCheckedEpochMs = state.lastCheckedEpochMs,
                        nowEpochMs = nowEpochMs,
                    )
                }
            }

            when (stage) {
                is UpdateStage.UpToDate -> {
                    UpdateActionButton(
                        text = "Check for updates",
                        leadingIcon = RunnerIcons.Refresh,
                        leadingIconTint = colors.fg,
                        height = 44.dp,
                        cornerRadius = 12.dp,
                        onClick = onCheckForUpdates,
                    )
                }

                is UpdateStage.Checking -> {
                    UpdateActionButton(
                        text = "Checking…",
                        enabled = false,
                        height = 44.dp,
                        cornerRadius = 12.dp,
                        borderColor = colors.line,
                        textColor = colors.fg3,
                        leadingContent = { AccentSpinner(size = 15.dp) },
                        onClick = {},
                    )
                }

                is UpdateStage.Available -> {
                    UpdateAccentPrimaryButton(
                        text = stage.release.downloadCtaLabel,
                        icon = RunnerIcons.Download,
                        onClick = onDownloadUpdate,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UpdateActionButton(
                            text = stage.release.skipCtaLabel,
                            leadingIcon = RunnerIcons.BellOff,
                            leadingIconTint = colors.fg2,
                            modifier = Modifier.weight(1f),
                            onClick = onSkipVersion,
                        )
                        UpdateActionButton(
                            text = "Release notes",
                            trailingIcon = RunnerIcons.ExternalLink,
                            trailingIconTint = colors.fg2,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenReleaseNotes(stage.release.htmlUrl) },
                        )
                    }
                }

                is UpdateStage.Downloading -> {
                    val total = stage.totalBytes?.takeIf { it > 0L }
                    val fraction = if (total != null) {
                        (stage.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    val leftReadout = if (total != null) {
                        "${UpdateStore.formatByteSize(stage.downloadedBytes)} of ${UpdateStore.formatByteSize(total)}"
                    } else {
                        UpdateStore.formatByteSize(stage.downloadedBytes)
                    }
                    val rightReadout = fraction?.let { "${(it * 100f).toInt()}%" }

                    UpdateProgressBlock(
                        fraction = fraction,
                        leftLabel = leftReadout,
                        rightLabel = rightReadout,
                    )
                    UpdateActionButton(
                        text = "Cancel download",
                        leadingIcon = RunnerIcons.Close,
                        leadingIconTint = colors.fg2,
                        onClick = onCancelDownload,
                    )
                }

                is UpdateStage.Verifying -> {
                    UpdateProgressBlock(
                        fraction = 1f,
                        leftLabel = "Checking SHA256SUMS.txt",
                        rightLabel = "100%",
                    )
                    UpdateActionButton(
                        text = "Verifying…",
                        enabled = false,
                        borderColor = colors.line,
                        textColor = colors.fg3,
                        onClick = {},
                    )
                }

                is UpdateStage.ReadyToInstall -> {
                    UpdateAccentPrimaryButton(
                        text = stage.release.installCtaLabel,
                        icon = RunnerIcons.PackageCheck,
                        onClick = onInstallUpdate,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UpdateActionButton(
                            text = "Discard",
                            leadingIcon = RunnerIcons.Trash2,
                            leadingIconTint = colors.fg2,
                            modifier = Modifier.weight(1f),
                            onClick = onDiscardUpdate,
                        )
                        UpdateActionButton(
                            text = "Release notes",
                            trailingIcon = RunnerIcons.ExternalLink,
                            trailingIconTint = colors.fg2,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenReleaseNotes(stage.release.htmlUrl) },
                        )
                    }
                }

                is UpdateStage.Skipped -> {
                    UpdateAccentPrimaryButton(
                        text = stage.release.downloadCtaLabel,
                        icon = RunnerIcons.Download,
                        onClick = onDownloadUpdate,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = RunnerIcons.BellOff,
                                contentDescription = null,
                                tint = colors.fg2,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Skipped · Dot hidden",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.fg2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        UpdateActionButton(
                            text = "Release notes",
                            trailingIcon = RunnerIcons.ExternalLink,
                            trailingIconTint = colors.fg2,
                            fillWidth = false,
                            horizontalPadding = 12.dp,
                            onClick = { onOpenReleaseNotes(stage.release.htmlUrl) },
                        )
                    }
                }

                is UpdateStage.Failed -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UpdateActionButton(
                            text = "Try again",
                            leadingIcon = RunnerIcons.Refresh,
                            leadingIconTint = colors.fg,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            onClick = onRetry,
                        )
                        UpdateActionButton(
                            text = "Releases",
                            trailingIcon = RunnerIcons.ExternalLink,
                            trailingIconTint = colors.fg2,
                            backgroundColor = colors.bg,
                            textColor = colors.fg2,
                            fillWidth = false,
                            horizontalPadding = 13.dp,
                            onClick = onOpenReleases,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateHeroStatusRow(
    stage: UpdateStage,
    lastCheckedEpochMs: Long,
    nowEpochMs: Long,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (stage) {
            is UpdateStage.UpToDate -> {
                val statusText = if (lastCheckedEpochMs > 0L) {
                    "You're up to date · Checked ${UpdateStore.formatRelativeCheckTime(lastCheckedEpochMs, nowEpochMs)}"
                } else {
                    "You're up to date"
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            is UpdateStage.Checking -> {
                Text(
                    text = "Checking GitHub Releases…",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            is UpdateStage.Available,
            is UpdateStage.Skipped,
            -> {
                val release = if (stage is UpdateStage.Available) stage.release else (stage as UpdateStage.Skipped).release
                val sizeSuffix = release.apkSizeBytes.takeIf { it > 0L }?.let { " · ${UpdateStore.formatByteSize(it)}" }.orEmpty()
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
                Text(
                    text = "Runner GT ${release.displayVersion} is available$sizeSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            is UpdateStage.Downloading -> {
                Text(
                    text = "Downloading Runner GT ${stage.release.displayVersion}…",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            is UpdateStage.Verifying -> {
                AccentSpinner(size = 13.dp, strokeWidth = 1.6.dp)
                Text(
                    text = "Verifying checksum and APK signature…",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            is UpdateStage.ReadyToInstall -> {
                Icon(
                    imageVector = RunnerIcons.ShieldCheck,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Runner GT ${stage.release.displayVersion} verified · Ready to install",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            is UpdateStage.Failed -> {
                Text(
                    text = stage.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.dangerText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun UpdateProgressBlock(
    fraction: Float?,
    leftLabel: String,
    rightLabel: String?,
) {
    val colors = RunnerThemeTokens.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val barShape = RoundedCornerShape(3.dp)
        if (fraction != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(barShape)
                    .background(colors.raised),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(barShape)
                        .background(colors.accent),
                )
            }
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(barShape),
                color = colors.accent,
                trackColor = colors.raised,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = leftLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Normal,
                ),
                color = colors.fg2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (!rightLabel.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = rightLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.accentText,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun UpdateAccentPrimaryButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(colors.accentButtonBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accentInk,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.accentInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun UpdateActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fillWidth: Boolean = true,
    height: Dp = 38.dp,
    cornerRadius: Dp = 10.dp,
    horizontalPadding: Dp = 10.dp,
    backgroundColor: Color = RunnerThemeTokens.colors.raised,
    borderColor: Color = RunnerThemeTokens.colors.lineStrong,
    textColor: Color = RunnerThemeTokens.colors.fg,
    fontWeight: FontWeight = FontWeight.Medium,
    leadingIcon: ImageVector? = null,
    leadingIconTint: Color = RunnerThemeTokens.colors.fg2,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingIcon: ImageVector? = null,
    trailingIconTint: Color = RunnerThemeTokens.colors.fg2,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Row(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .height(height)
            .clip(shape)
            .background(backgroundColor)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingContent != null) {
            leadingContent()
            Spacer(modifier = Modifier.width(7.dp))
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = leadingIconTint,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = fontWeight),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (trailingIcon != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = trailingIconTint,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
fun SettingsHelpScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = RunnerThemeTokens.colors
    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(title = "Help & Feedback", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                RunnerCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Pairing troubleshooting",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.fg,
                        )
                        Text(
                            text = "Make sure Remote access is enabled in Runner desktop Settings and that your phone and computer share the same LAN or Tailscale tailnet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fg2,
                        )
                    }
                }
            }
            item {
                RunnerCard {
                    LinkRow("Report an issue or send feedback") {
                        ExternalLinks.openInCustomTab(context, ExternalLinks.RUNNER_ANDROID_ISSUES_URL)
                    }
                    RunnerDivider()
                    LinkRow("Get Runner for your computer") {
                        ExternalLinks.openInCustomTab(context, ExternalLinks.RUNNER_DESKTOP_URL)
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.fg2,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun LinkRow(title: String, onClick: () -> Unit) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = colors.fg)
        Icon(RunnerIcons.ExternalLink, null, tint = colors.fg3, modifier = Modifier.size(16.dp))
    }
}
