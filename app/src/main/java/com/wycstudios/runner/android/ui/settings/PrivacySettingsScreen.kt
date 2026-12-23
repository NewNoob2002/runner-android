package com.wycstudios.runner.android.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerDivider
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerSwitch
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.onboarding.ExternalLinks
import com.wycstudios.runner.android.ui.theme.RunnerContrast
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens

@Composable
fun PrivacySettingsScreen(
    enabled: Boolean,
    installId: String?,
    isDevBuild: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(title = "Privacy", onBack = onBack)
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RunnerCard {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = enabled, role = Role.Switch, onValueChange = onEnabledChange),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "Anonymous daily heartbeat",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.fg,
                            )
                            Text(
                                "Counts active installs once per UTC day using version, arch, and route types.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.fg2,
                            )
                        }
                        RunnerSwitch(checked = enabled, onCheckedChange = null)
                    }
                    if (isDevBuild) DevBuildNotice()
                }
                RunnerDivider()
                InstallIdRow(enabled, installId, onReset)
                RunnerDivider()
                LinkRow("Privacy guide") {
                    ExternalLinks.openInCustomTab(context, ExternalLinks.PRIVACY_GUIDE_URL)
                }
            }
            Text(
                "Prompts, terminal output, paths, paired fingerprints, accounts, and IP addresses are never collected. " +
                    "Turning this off clears your Install ID immediately.",
                style = MaterialTheme.typography.bodySmall,
                color = RunnerContrast.ensureContrast(colors.fg3, colors.bg),
            )
        }
    }
}

@Composable
private fun DevBuildNotice() {
    val colors = RunnerThemeTokens.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.raised, shape)
            .border(1.dp, colors.lineStrong, shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(RunnerIcons.Info, null, Modifier.size(13.dp), tint = colors.fg2)
        Text(
            "Unstamped development builds never send heartbeats.",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
            color = RunnerContrast.ensureContrast(colors.fg2, colors.raised),
        )
    }
}

@Composable
private fun InstallIdRow(enabled: Boolean, installId: String?, onReset: () -> Unit) {
    val colors = RunnerThemeTokens.colors
    val shape = RoundedCornerShape(9.dp)
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Install ID",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.fg,
            )
            Row(
                modifier = Modifier
                    .heightIn(min = 30.dp)
                    .alpha(if (enabled) 1f else 0.4f)
                    .clip(shape)
                    .background(colors.raised)
                    .border(1.dp, colors.lineStrong, shape)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onReset)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(RunnerIcons.RotateCcw, null, Modifier.size(12.dp), tint = colors.fg)
                Text("Reset", style = MaterialTheme.typography.labelMedium, color = colors.fg)
            }
        }
        if (enabled) {
            Text(
                installId.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp),
                color = colors.fg2,
            )
        } else {
            Text("Cleared while heartbeat is off.", style = MaterialTheme.typography.bodySmall, color = colors.fg2)
        }
    }
}
