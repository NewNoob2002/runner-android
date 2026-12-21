package com.wycstudios.runner.android.ui.settings

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wycstudios.runner.android.stores.AppPreferences
import com.wycstudios.runner.android.stores.PreferencesStore
import com.wycstudios.runner.android.stores.TerminalCursorStyle
import com.wycstudios.runner.android.stores.TerminalTypingMode
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerDivider
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerSectionLabel
import com.wycstudios.runner.android.ui.components.RunnerSwitch
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalSettingsScreen(
    preferencesStore: PreferencesStore,
    onBack: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val prefs by preferencesStore.preferences.collectAsState()
    var fontMenuOpen by remember { mutableStateOf(false) }
    var keyRowSheetOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(title = "Terminal", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "preview") {
                TerminalLivePreview(prefs = prefs)
            }

            item(key = "look_section") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RunnerSectionLabel(text = "Look")
                    RunnerCard {
                        Box {
                            TerminalPrefRow(
                                icon = RunnerIcons.TypeIcon,
                                title = "Font",
                                onClick = { fontMenuOpen = true },
                                trailing = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = prefs.terminalFontName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.fg2,
                                        )
                                        Icon(RunnerIcons.ChevronRight, null, tint = colors.fg3, modifier = Modifier.size(15.dp))
                                    }
                                },
                            )
                            DropdownMenu(
                                expanded = fontMenuOpen,
                                onDismissRequest = { fontMenuOpen = false },
                                containerColor = colors.panel,
                            ) {
                                for (font in AppPreferences.SUPPORTED_TERMINAL_FONTS) {
                                    DropdownMenuItem(
                                        text = { Text(font, color = colors.fg) },
                                        trailingIcon = {
                                            if (font == prefs.terminalFontName) {
                                                Icon(RunnerIcons.Check, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                            }
                                        },
                                        onClick = {
                                            preferencesStore.setTerminalFontName(font)
                                            fontMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }

                        RunnerDivider()

                        TerminalPrefRow(
                            icon = RunnerIcons.TypeIcon,
                            title = "Text size",
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "${prefs.terminalFontSizeSp} sp",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.fg2,
                                    )
                                    PillStepper(
                                        onMinus = { preferencesStore.setTerminalFontSizeSp(prefs.terminalFontSizeSp - 1) },
                                        onPlus = { preferencesStore.setTerminalFontSizeSp(prefs.terminalFontSizeSp + 1) },
                                        minusEnabled = prefs.terminalFontSizeSp > AppPreferences.MIN_TERMINAL_FONT_SIZE_SP,
                                        plusEnabled = prefs.terminalFontSizeSp < AppPreferences.MAX_TERMINAL_FONT_SIZE_SP,
                                    )
                                }
                            },
                        )

                        RunnerDivider()

                        TerminalPrefRow(
                            icon = RunnerIcons.LineHeight,
                            title = "Line height",
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "%.1f", prefs.terminalLineHeight),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.fg2,
                                    )
                                    PillStepper(
                                        onMinus = { preferencesStore.setTerminalLineHeight(prefs.terminalLineHeight - 0.1f) },
                                        onPlus = { preferencesStore.setTerminalLineHeight(prefs.terminalLineHeight + 0.1f) },
                                        minusEnabled = prefs.terminalLineHeight > AppPreferences.MIN_TERMINAL_LINE_HEIGHT + 0.01f,
                                        plusEnabled = prefs.terminalLineHeight < AppPreferences.MAX_TERMINAL_LINE_HEIGHT - 0.01f,
                                    )
                                }
                            },
                        )

                        RunnerDivider()

                        TerminalPrefRow(
                            icon = RunnerIcons.Terminal,
                            title = "Cursor",
                            trailing = {
                                InlineSegment(
                                    options = listOf(
                                        TerminalCursorStyle.Block to "Block",
                                        TerminalCursorStyle.Bar to "Bar",
                                        TerminalCursorStyle.Line to "Line",
                                    ),
                                    selected = prefs.terminalCursorStyle,
                                    onSelect = { preferencesStore.setTerminalCursorStyle(it) },
                                )
                            },
                        )

                        RunnerDivider()

                        TerminalPrefRow(
                            icon = RunnerIcons.Sparkles,
                            title = "Blinking cursor",
                            trailing = {
                                RunnerSwitch(
                                    checked = prefs.terminalCursorBlink,
                                    onCheckedChange = { preferencesStore.setTerminalCursorBlink(it) },
                                )
                            },
                        )
                    }
                }
            }

            item(key = "keyboard_section") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RunnerSectionLabel(text = "Keyboard")
                    RunnerCard {
                        TerminalPrefRow(
                            icon = RunnerIcons.Keyboard,
                            title = "Key row",
                            onClick = { keyRowSheetOpen = true },
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Agent · Shell",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.fg2,
                                    )
                                    Icon(RunnerIcons.ChevronRight, null, tint = colors.fg3, modifier = Modifier.size(15.dp))
                                }
                            },
                        )

                        RunnerDivider()

                        TerminalPrefRow(
                            icon = RunnerIcons.Edit,
                            title = "Typing",
                            subtitle = "Draft holds keys until Send",
                            trailing = {
                                InlineSegment(
                                    options = listOf(
                                        TerminalTypingMode.Live to "Live",
                                        TerminalTypingMode.Draft to "Draft",
                                    ),
                                    selected = prefs.terminalTypingMode,
                                    onSelect = { preferencesStore.setTerminalTypingMode(it) },
                                )
                            },
                        )

                        RunnerDivider()

                        TerminalPrefRow(
                            icon = RunnerIcons.Keyboard,
                            title = "Keyboard on open",
                            subtitle = "Show when a session opens",
                            trailing = {
                                RunnerSwitch(
                                    checked = prefs.terminalKeyboardOnOpen,
                                    onCheckedChange = { preferencesStore.setTerminalKeyboardOnOpen(it) },
                                )
                            },
                        )
                    }
                }
            }

            item(key = "behavior_section") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RunnerSectionLabel(text = "Behavior")
                    RunnerCard {
                        TerminalPrefRow(
                            icon = RunnerIcons.Sun,
                            title = "Keep awake",
                            subtitle = "While a session is open",
                            trailing = {
                                RunnerSwitch(
                                    checked = prefs.terminalKeepAwake,
                                    onCheckedChange = { preferencesStore.setTerminalKeepAwake(it) },
                                )
                            },
                        )
                    }
                }
            }

            item(key = "pad") { Spacer(modifier = Modifier.height(14.dp)) }
        }
    }

    if (keyRowSheetOpen) {
        KeyRowEditorSheet(
            agentKeys = prefs.agentKeyRow,
            shellKeys = prefs.shellKeyRow,
            onUpdateAgentKeys = { preferencesStore.setAgentKeyRow(it) },
            onUpdateShellKeys = { preferencesStore.setShellKeyRow(it) },
            onReset = { preferencesStore.resetKeyRows() },
            onDismiss = { keyRowSheetOpen = false },
        )
    }
}

@Composable
private fun TerminalLivePreview(prefs: AppPreferences) {
    val colors = RunnerThemeTokens.colors
    val term = colors.spec.terminal
    val lineHeightSp = (prefs.terminalFontSizeSp * prefs.terminalLineHeight).sp

    val blinkAlpha = if (prefs.terminalCursorBlink) {
        val transition = rememberInfiniteTransition(label = "cursorBlink")
        val a by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.15f,
            animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
            label = "blinkAlpha",
        )
        a
    } else {
        1f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(term.background))
            .border(1.dp, colors.lineStrong, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "runner main λ cargo test",
            fontFamily = FontFamily.Monospace,
            fontSize = prefs.terminalFontSizeSp.sp,
            lineHeight = lineHeightSp,
            color = Color(term.foreground),
        )
        Text(
            text = "   Compiling runner-app",
            fontFamily = FontFamily.Monospace,
            fontSize = prefs.terminalFontSizeSp.sp,
            lineHeight = lineHeightSp,
            color = Color(term.green),
        )
        Text(
            text = "warning: unused variable `n`",
            fontFamily = FontFamily.Monospace,
            fontSize = prefs.terminalFontSizeSp.sp,
            lineHeight = lineHeightSp,
            color = Color(term.yellow),
        )
        Text(
            text = "   Finished test in 1.42s",
            fontFamily = FontFamily.Monospace,
            fontSize = prefs.terminalFontSizeSp.sp,
            lineHeight = lineHeightSp,
            color = Color(term.dim),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "runner main λ ",
                fontFamily = FontFamily.Monospace,
                fontSize = prefs.terminalFontSizeSp.sp,
                lineHeight = lineHeightSp,
                color = Color(term.green),
            )
            when (prefs.terminalCursorStyle) {
                TerminalCursorStyle.Block -> Box(
                    modifier = Modifier
                        .size(width = 8.dp, height = (prefs.terminalFontSizeSp + 3).dp)
                        .alpha(blinkAlpha)
                        .background(Color(term.cursor)),
                )
                TerminalCursorStyle.Bar -> Box(
                    modifier = Modifier
                        .size(width = 2.dp, height = (prefs.terminalFontSizeSp + 3).dp)
                        .alpha(blinkAlpha)
                        .background(Color(term.cursor)),
                )
                TerminalCursorStyle.Line -> Box(
                    modifier = Modifier
                        .padding(top = (prefs.terminalFontSizeSp - 1).dp)
                        .size(width = 9.dp, height = 2.dp)
                        .alpha(blinkAlpha)
                        .background(Color(term.cursor)),
                )
            }
        }
    }
}

@Composable
private fun TerminalPrefRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = colors.fg2, modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.fg,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg3,
                )
            }
        }
        trailing()
    }
}

@Composable
private fun PillStepper(
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusEnabled: Boolean,
    plusEnabled: Boolean,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(colors.raised)
            .border(1.dp, colors.lineStrong, RoundedCornerShape(999.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clickable(enabled = minusEnabled, onClick = onMinus)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                RunnerIcons.Minus,
                contentDescription = "Decrease",
                tint = if (minusEnabled) colors.fg else colors.fg3,
                modifier = Modifier.size(14.dp),
            )
        }
        Box(
            modifier = Modifier
                .clickable(enabled = plusEnabled, onClick = onPlus)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                RunnerIcons.Plus,
                contentDescription = "Increase",
                tint = if (plusEnabled) colors.fg else colors.fg3,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun <T> InlineSegment(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.bg)
            .border(1.dp, colors.line, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((value, label) in options) {
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) colors.segSelected else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (isSelected) colors.fg else colors.fg2,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun KeyRowEditorSheet(
    agentKeys: List<String>,
    shellKeys: List<String>,
    onUpdateAgentKeys: (List<String>) -> Unit,
    onUpdateShellKeys: (List<String>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    var editingAgent by remember { mutableStateOf(true) }
    val activeKeys = if (editingAgent) agentKeys else shellKeys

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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Terminal key rows", style = MaterialTheme.typography.titleLarge, color = colors.fg)
                TextButton(onClick = onReset) {
                    Text("Reset defaults", color = colors.accent)
                }
            }

            InlineSegment(
                options = listOf(true to "Agent row", false to "Shell row"),
                selected = editingAgent,
                onSelect = { editingAgent = it },
            )

            Text(
                text = "Tap keys to include or remove them from the ${if (editingAgent) "Agent" else "Shell"} keyboard bar.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg2,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (token in AppPreferences.ALL_KEY_BAR_TOKENS) {
                    val included = token in activeKeys
                    val label = if (token == "shiftTab") "shift+tab" else token
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (included) colors.accentTint else colors.raised)
                            .border(
                                1.dp,
                                if (included) colors.accentBorder else colors.line,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable {
                                val next = if (included) {
                                    if (activeKeys.size > 1) activeKeys - token else activeKeys
                                } else {
                                    activeKeys + token
                                }
                                if (editingAgent) onUpdateAgentKeys(next) else onUpdateShellKeys(next)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                            color = if (included) colors.accent else colors.fg2,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}
