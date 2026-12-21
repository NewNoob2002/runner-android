package com.wycstudios.runner.android.ui.onboarding

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.models.DEFAULT_ORIGIN
import com.wycstudios.runner.android.models.SecretRedactor
import com.wycstudios.runner.android.services.account.ClientEnrollmentInfo
import com.wycstudios.runner.android.stores.AccountState
import com.wycstudios.runner.android.stores.AccountStore
import com.wycstudios.runner.android.ui.components.BannerTone
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerPrimaryButton
import com.wycstudios.runner.android.ui.components.RunnerSecondaryButton
import com.wycstudios.runner.android.ui.components.RunnerSectionLabel
import com.wycstudios.runner.android.ui.components.RunnerStatusBanner
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.launch

@Composable
fun HubSignInScreen(
    accountStore: AccountStore,
    deviceName: String,
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountState by accountStore.state.collectAsState()
    var originInput by remember { mutableStateOf(DEFAULT_ORIGIN) }
    var starting by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var pollError by remember { mutableStateOf<String?>(null) }
    var pollAttempt by remember { mutableIntStateOf(0) }
    var copiedNotice by remember { mutableStateOf(false) }
    var handledSignedInIdentity by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Key polling strictly to enrollment identity + explicit retry attempt so unrelated updates never restart it.
    val enrollingKey = (accountState as? AccountState.Enrolling)?.let { it.origin to it.userCode }
    LaunchedEffect(enrollingKey, pollAttempt) {
        if (enrollingKey != null) {
            pollError = null
            val pollRes = accountStore.pollUntilFinished()
            pollRes.onFailure { err ->
                pollError = SecretRedactor.redact(err.message ?: "Sign-in polling failed.")
            }
        }
    }

    // Keep the lifecycle observer stable across SignedOut -> Enrolling transitions so an ON_PAUSE
    // dispatched before recomposition when launching Chrome Custom Tab still wakes polling on return.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, accountStore) {
        val waker = EnrollmentResumeWaker { accountStore.wakeEnrollmentPoll() }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> waker.onPause()
                Lifecycle.Event.ON_RESUME -> waker.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Fire approval handoff at most once per signed-in identity (unaffected by host sync updates).
    val signedInIdentity = (accountState as? AccountState.SignedIn)?.let { it.origin to it.clientId }
    LaunchedEffect(signedInIdentity) {
        if (signedInIdentity != null && handledSignedInIdentity != signedInIdentity) {
            handledSignedInIdentity = signedInIdentity
            onSignedIn()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(
            title = "Sign in to Runner Hub",
            onBack = {
                if (accountState is AccountState.Enrolling) {
                    accountStore.cancelEnrollment()
                }
                onBack()
            },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val state = accountState) {
                is AccountState.Enrolling -> {
                    RunnerCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "Approve this phone in your browser",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.fg,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "Confirm this one-time code matches the browser approval page:",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.fg2,
                                textAlign = TextAlign.Center,
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.raised)
                                    .border(1.dp, colors.accentBorder, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 24.dp, vertical = 14.dp),
                            ) {
                                Text(
                                    text = state.userCode,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = colors.accent,
                                )
                            }
                            RunnerPrimaryButton(
                                text = "Open Runner Hub",
                                icon = RunnerIcons.ExternalLink,
                                onClick = {
                                    ExternalLinks.openInCustomTab(
                                        context,
                                        state.verificationUriComplete.ifBlank { state.verificationUri },
                                    )
                                },
                            )
                            RunnerSecondaryButton(
                                text = if (copiedNotice) "Code copied" else "Copy code",
                                icon = RunnerIcons.Copy,
                                onClick = {
                                    ExternalLinks.copyToClipboard(context, "Runner Hub code", state.userCode)
                                    copiedNotice = true
                                },
                            )
                            if (pollError == null) {
                                Text(
                                    text = "Waiting for approval…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.fg3,
                                )
                            }
                        }
                    }

                    if (pollError != null) {
                        RunnerStatusBanner(
                            title = "Could not check approval status",
                            body = pollError!!,
                            tone = BannerTone.Warning,
                            icon = RunnerIcons.WifiOff,
                            primaryActionLabel = "Retry",
                            onPrimaryAction = { pollAttempt++ },
                        )
                    }

                    RunnerSecondaryButton(
                        text = "Cancel sign-in",
                        onClick = { accountStore.cancelEnrollment() },
                    )
                }

                is AccountState.SignedOut -> {
                    Text(
                        text = "Sign in to list computers on your Runner Hub account and enable encrypted Runner Relay fallback alongside direct LAN and Tailscale routes.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.fg2,
                    )

                    RunnerSectionLabel(text = "Service origin")
                    RunnerCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedTextField(
                                value = originInput,
                                onValueChange = {
                                    originInput = it
                                    localError = null
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.fg,
                                ),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = colors.accent,
                                    unfocusedBorderColor = colors.lineStrong,
                                    focusedContainerColor = colors.raised,
                                    unfocusedContainerColor = colors.raised,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            RunnerPrimaryButton(
                                text = if (starting) "Starting sign-in…" else "Continue in browser",
                                icon = RunnerIcons.ExternalLink,
                                enabled = !starting && originInput.isNotBlank(),
                                onClick = {
                                    starting = true
                                    localError = null
                                    pollError = null
                                    scope.launch {
                                        val info = ClientEnrollmentInfo(
                                            name = deviceName,
                                            osVersion = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT}",
                                            runnerVersion = BuildConfig.VERSION_NAME,
                                        )
                                        val res = accountStore.startEnrollment(info, originInput.trim())
                                        starting = false
                                        res.fold(
                                            onSuccess = { enrolling ->
                                                ExternalLinks.openInCustomTab(
                                                    context,
                                                    enrolling.verificationUriComplete.ifBlank { enrolling.verificationUri },
                                                )
                                            },
                                            onFailure = { err ->
                                                localError = SecretRedactor.redact(
                                                    err.message ?: "Unable to start sign-in.",
                                                )
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    }

                    val errText = localError ?: state.lastError
                    if (errText != null) {
                        RunnerStatusBanner(
                            title = "Sign-in error",
                            body = errText,
                            tone = BannerTone.Warning,
                            icon = RunnerIcons.AlertTriangle,
                        )
                    }
                }

                is AccountState.SignedIn -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "Signed in as ${state.account.displayName.ifBlank { state.account.username }}",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.accent,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

internal class EnrollmentResumeWaker(
    private val onWake: () -> Unit,
) {
    private var paused: Boolean = false

    fun onPause() {
        paused = true
    }

    fun onResume() {
        if (paused) {
            paused = false
            onWake()
        }
    }
}
