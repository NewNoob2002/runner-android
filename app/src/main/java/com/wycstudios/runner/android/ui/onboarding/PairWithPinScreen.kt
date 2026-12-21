package com.wycstudios.runner.android.ui.onboarding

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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.SecretRedactor
import com.wycstudios.runner.android.ui.components.BannerTone
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerStatusBanner
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.launch

@Composable
fun PairWithPinScreen(
    fingerprint: String,
    computerName: String,
    onClose: () -> Unit,
    onScanQrInstead: () -> Unit,
    onSubmitPin: suspend (String) -> Result<Computer>,
    onPairedSuccess: (Computer) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun appendDigit(digit: Char) {
        if (checking || pin.length >= 6) return
        errorMessage = null
        val next = pin + digit
        pin = next
        if (next.length == 6) {
            checking = true
            scope.launch {
                val res = onSubmitPin(next)
                checking = false
                res.fold(
                    onSuccess = { computer -> onPairedSuccess(computer) },
                    onFailure = { err ->
                        pin = ""
                        errorMessage = SecretRedactor.redact(err.message ?: "Incorrect PIN or pairing failed.")
                    },
                )
            }
        }
    }

    fun backspace() {
        if (checking || pin.isEmpty()) return
        pin = pin.dropLast(1)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(
            title = "Pair with PIN",
            onBack = onClose,
            backIcon = RunnerIcons.Close,
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.panel)
                    .border(1.dp, colors.lineStrong, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RunnerIcons.Laptop,
                    contentDescription = null,
                    tint = colors.fg,
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = computerName,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.fg,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Online · Runner relay",
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg2,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Enter the six-digit PIN set on $computerName. Once paired, this phone can open terminals and run agents there.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg2,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(22.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (i in 0 until 6) {
                    val filled = i < pin.length
                    val active = i == pin.length && !checking
                    Box(
                        modifier = Modifier
                            .size(width = 48.dp, height = 56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.panel)
                            .border(
                                width = if (active) 2.dp else 1.dp,
                                color = if (active) colors.accent else colors.lineStrong,
                                shape = RoundedCornerShape(12.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (filled) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(colors.fg),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "$computerName's fingerprint",
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg3,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = fingerprint,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = colors.fg2,
            )

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !checking, onClick = onScanQrInstead)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = RunnerIcons.QrCode,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Scan QR code or paste link",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                )
            }

            if (checking) {
                Spacer(modifier = Modifier.height(12.dp))
                RunnerStatusBanner(
                    title = "Checking 6-digit PIN…",
                    body = "Completing CPace + Noise XXpsk3 handshake and verifying $computerName's static key fingerprint.",
                    tone = BannerTone.Neutral,
                    icon = RunnerIcons.ShieldCheck,
                )
            } else if (errorMessage != null) {
                Spacer(modifier = Modifier.height(12.dp))
                val isLocked = errorMessage!!.contains("lock", ignoreCase = true)
                RunnerStatusBanner(
                    title = if (isLocked) "Pairing locked" else "PIN verification failed",
                    body = errorMessage!!,
                    tone = if (isLocked) BannerTone.Danger else BannerTone.Warning,
                    icon = if (isLocked) RunnerIcons.Lock else RunnerIcons.AlertTriangle,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.sidebar)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("", "0", "BACK"),
            )
            for (row in rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (key in row) {
                        when (key) {
                            "" -> Spacer(modifier = Modifier.weight(1f))
                            "BACK" -> Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.raised)
                                    .clickable(enabled = !checking, onClick = { backspace() }),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.Backspace,
                                    contentDescription = "Backspace",
                                    tint = colors.fg,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            else -> Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.raised)
                                    .clickable(enabled = !checking, onClick = { appendDigit(key[0]) }),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.fg,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
