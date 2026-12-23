package com.wycstudios.runner.android.ui.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wycstudios.runner.android.ui.components.BannerTone
import com.wycstudios.runner.android.ui.components.RunnerBrandMark
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerPrimaryButton
import com.wycstudios.runner.android.ui.components.RunnerSecondaryButton
import com.wycstudios.runner.android.ui.components.RunnerStatusBanner
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens

@Composable
fun FirstLaunchScreen(
    deepLinkError: String?,
    onDismissDeepLinkError: () -> Unit,
    onPairComputer: () -> Unit,
    onSkip: () -> Unit,
    onSignIn: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (deepLinkError != null) {
            RunnerStatusBanner(
                title = "Pairing link error",
                body = deepLinkError,
                tone = BannerTone.Danger,
                icon = RunnerIcons.AlertTriangle,
                secondaryActionLabel = "Dismiss",
                onSecondaryAction = onDismissDeepLinkError,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        Spacer(modifier = Modifier.weight(1f, fill = true))

        RunnerBrandMark(size = 76.dp)
        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = "Runner GT",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = colors.fg,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Check on your coding agents and reply\nfrom your phone.",
            style = MaterialTheme.typography.bodyLarge,
            color = colors.fg2,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "New to Runner?",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.fg2,
            )
            Text(
                text = "Get it for your computer",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.accent,
                modifier = Modifier.clickable {
                    ExternalLinks.openInCustomTab(context, ExternalLinks.RUNNER_DESKTOP_URL)
                },
            )
        }

        Spacer(modifier = Modifier.weight(1.2f, fill = true))

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Use your local network or Tailscale.\nNo Runner account required.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg2,
                textAlign = TextAlign.Center,
            )
            RunnerPrimaryButton(
                text = "Pair a computer",
                icon = RunnerIcons.QrCode,
                onClick = onPairComputer,
            )
            RunnerSecondaryButton(
                text = "Skip for now",
                onClick = onSkip,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clickable(onClick = onSignIn)
                    .padding(vertical = 6.dp, horizontal = 12.dp),
            ) {
                Text(
                    text = "Sign in to find your computers",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Runner relay · Invite-only beta",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg3,
                )
            }
        }
    }
}
