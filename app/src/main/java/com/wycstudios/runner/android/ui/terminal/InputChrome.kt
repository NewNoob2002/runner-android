package com.wycstudios.runner.android.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wycstudios.runner.android.stores.AppPreferences
import com.wycstudios.runner.android.terminal.ALT
import com.wycstudios.runner.android.terminal.CTRL
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens

@Composable
internal fun DraftPanel(
    text: String,
    enabled: Boolean,
    showKeyboard: Boolean,
    onChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val focus = remember { FocusRequester() }
    val ime = LocalSoftwareKeyboardController.current
    BoxWithConstraints(Modifier.fillMaxWidth().background(colors.panel)) {
        LaunchedEffect(showKeyboard) {
            if (showKeyboard) {
                focus.requestFocus()
                ime?.show()
            }
        }
        val compact = maxHeight < 164.dp
        val actions: @Composable RowScope.() -> Unit = {
            Text("Cancel", color = colors.fg2, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onCancel)
                .padding(horizontal = if (compact) 12.dp else 0.dp, vertical = 10.dp))
            if (!compact) Text("Pastes as one block, then Return", color = colors.fg3, fontSize = 11.sp,
                lineHeight = 13.sp, modifier = Modifier.weight(1f).padding(horizontal = 9.dp))
            Button(onClick = onSend, enabled = enabled && text.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.accentInk)) {
                Text("Send")
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = text, onValueChange = onChange, minLines = 2, maxLines = if (compact) 2 else 4,
                    textStyle = TextStyle(color = colors.fg, fontSize = 15.sp, lineHeight = 20.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.weight(1f).focusRequester(focus)
                        .background(colors.raised, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = if (compact) 3.dp else 12.dp),
                    decorationBox = { inner ->
                        Box {
                            if (text.isEmpty()) Text("Draft", fontSize = 15.sp, color = colors.fg3)
                            inner()
                        }
                    },
                )
                if (compact) actions()
            }
            if (!compact) Row(Modifier.fillMaxWidth().height(48.dp),
                verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

private data class KeyIconSpec(
    val icon: ImageVector,
    val contentDescription: String,
)

private val KEY_BAR_ICONS: Map<String, KeyIconSpec> = mapOf(
    "tab" to KeyIconSpec(RunnerIcons.Tab, "Tab"),
    "shiftTab" to KeyIconSpec(RunnerIcons.ShiftTab, "Shift+Tab"),
    "return" to KeyIconSpec(RunnerIcons.Return, "Return"),
    "paste" to KeyIconSpec(RunnerIcons.Clipboard, "Paste"),
    "up" to KeyIconSpec(RunnerIcons.ArrowUp, "Up"),
    "down" to KeyIconSpec(RunnerIcons.ArrowDown, "Down"),
    "left" to KeyIconSpec(RunnerIcons.ArrowLeft, "Left"),
    "right" to KeyIconSpec(RunnerIcons.ArrowRight, "Right"),
)

private val MORE_MENU_TOKENS: List<String> =
    AppPreferences.ALL_KEY_BAR_TOKENS.filterNot { it == "ctrl" || it == "alt" }

private fun keyBarMenuLabel(token: String): String = when (token) {
    "esc" -> "Esc"
    "tab" -> "Tab"
    "shiftTab" -> "Shift+Tab"
    "return" -> "Return"
    "paste" -> "Paste"
    "up" -> "Up"
    "down" -> "Down"
    "left" -> "Left"
    "right" -> "Right"
    else -> token
}

@Composable
internal fun KeyBar(
    keys: List<String>,
    enabled: Boolean,
    docked: Boolean,
    mods: Int,
    onToggle: (Int) -> Unit,
    onKey: (String) -> Unit,
    onDraft: () -> Unit,
    onKeyboard: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val shape = if (docked) RectangleShape else CircleShape
    var more by remember { mutableStateOf(false) }
    val keyTextStyle = remember {
        TextStyle(
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        )
    }
    val modBadgeStyle = remember {
        TextStyle(
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        )
    }
    val hiddenMods = mods and
        (if ("ctrl" in keys) CTRL.inv() else -1) and
        (if ("alt" in keys) ALT.inv() else -1)

    Row(
        Modifier
            .fillMaxWidth()
            .padding(if (docked) 0.dp else 10.dp)
            .height(if (docked) 44.dp else 50.dp)
            .alpha(if (enabled) 1f else .45f)
            .clip(shape)
            .background(colors.panel)
            .border(1.dp, colors.lineStrong, shape)
            .padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onDraft,
            enabled = enabled,
            modifier = Modifier
                .size(38.dp)
                .background(colors.raised, CircleShape),
        ) {
            Icon(RunnerIcons.Edit, "Draft", Modifier.size(18.dp), tint = colors.fg)
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .widthIn(min = maxWidth),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                keys.forEach { token ->
                    val modifierFlag = when (token) {
                        "ctrl" -> CTRL
                        "alt" -> ALT
                        else -> 0
                    }
                    val armed = modifierFlag != 0 && (mods and modifierFlag) != 0
                    val iconSpec = KEY_BAR_ICONS[token]
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .defaultMinSize(minWidth = 36.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(if (armed) colors.accentTint else Color.Transparent)
                            .clickable(enabled = enabled) {
                                if (modifierFlag != 0) onToggle(modifierFlag) else onKey(token)
                            }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (iconSpec != null) {
                            Icon(iconSpec.icon, iconSpec.contentDescription, Modifier.size(18.dp), tint = colors.fg)
                        } else {
                            Text(
                                text = token,
                                color = if (armed) colors.accent else colors.fg,
                                style = keyTextStyle,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
        Box {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (hiddenMods == 0) Color.Transparent else colors.accentTint)
                    .clickable(enabled = enabled) { more = true },
                contentAlignment = Alignment.Center,
            ) {
                if (hiddenMods == 0) {
                    Icon(RunnerIcons.MoreHoriz, "More keys", Modifier.size(18.dp), tint = colors.fg)
                } else {
                    Text(
                        text = when (hiddenMods) {
                            CTRL -> "Ctrl"
                            ALT -> "Alt"
                            else -> "^⌥"
                        },
                        color = colors.accent,
                        style = modBadgeStyle,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }, containerColor = colors.panel) {
                for ((name, flag) in listOf("Ctrl" to CTRL, "Alt" to ALT)) {
                    DropdownMenuItem(
                        text = { Text(name, color = colors.fg) },
                        trailingIcon = {
                            if (mods and flag != 0) Icon(RunnerIcons.Check, "Active", Modifier.size(16.dp), tint = colors.accent)
                        },
                        onClick = { onToggle(flag); more = false },
                    )
                }
                for (token in MORE_MENU_TOKENS - keys.toSet()) {
                    val iconSpec = KEY_BAR_ICONS[token]
                    DropdownMenuItem(
                        text = { Text(keyBarMenuLabel(token), color = colors.fg) },
                        leadingIcon = iconSpec?.let { spec ->
                            { Icon(spec.icon, null, Modifier.size(16.dp), tint = colors.fg2) }
                        },
                        onClick = { onKey(token); more = false },
                    )
                }
            }
        }
        IconButton(
            onClick = onKeyboard,
            enabled = enabled,
            modifier = Modifier
                .size(38.dp)
                .background(if (docked) colors.raised else colors.accentTint, CircleShape),
        ) {
            Icon(
                RunnerIcons.Keyboard,
                if (docked) "Hide keyboard" else "Show keyboard",
                Modifier.size(18.dp),
                tint = if (docked) colors.fg else colors.accent,
            )
        }
    }
}
