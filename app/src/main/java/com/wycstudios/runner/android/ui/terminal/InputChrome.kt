package com.wycstudios.runner.android.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wycstudios.runner.android.terminal.ALT
import com.wycstudios.runner.android.terminal.CTRL
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

private val AGENT_MORE_KEYS = listOf("/", "@", "shiftTab", "left", "up", "down", "right")
private val SHELL_MORE_KEYS = listOf("^R", "~", "shiftTab", "left", "up", "down", "right")

internal fun terminalMoreKeys(shell: Boolean) = if (shell) SHELL_MORE_KEYS else AGENT_MORE_KEYS

@Composable
private fun Modifier.repeatingArrow(token: String, onKey: (String) -> Unit): Modifier {
    val send by rememberUpdatedState(onKey)
    return semantics { onClick { send(token); true } }
        .pointerInput(token) {
            detectTapGestures(onPress = {
                send(token)
                coroutineScope {
                    val repeat = launch {
                        delay(450)
                        while (true) {
                            send(token)
                            delay(70)
                        }
                    }
                    tryAwaitRelease()
                    repeat.cancel()
                }
            })
        }
}

@Composable
internal fun KeyBar(
    keys: List<String>,
    enabled: Boolean,
    docked: Boolean,
    mods: Int,
    moreKeys: List<String>?,
    onKey: (String) -> Unit,
    onDraft: () -> Unit,
    onKeyboard: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val shape = if (docked) RectangleShape else CircleShape
    var more by remember(moreKeys, enabled) { mutableStateOf(false) }
    LaunchedEffect(docked) { if (!docked) more = false }
    val visibleKeys = if (more && moreKeys != null) moreKeys else keys
    val keyTextStyle = remember {
        TextStyle(
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        )
    }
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
                if (more) Modifier.fillMaxWidth()
                else Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visibleKeys.forEach { token ->
                    val modifierFlag = when (token) {
                        "ctrl" -> CTRL
                        "alt" -> ALT
                        else -> 0
                    }
                    val armed = modifierFlag != 0 && (mods and modifierFlag) != 0
                    val iconSpec = KEY_BAR_ICONS[token]
                    val keySize = if (more) Modifier.weight(1f) else Modifier.defaultMinSize(minWidth = 36.dp)
                    val repeat = more && enabled && token in listOf("left", "up", "down", "right")
                    Box(
                        modifier = keySize
                            .height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(if (armed) colors.accentTint else Color.Transparent)
                            .then(
                                if (repeat) Modifier.repeatingArrow(token, onKey)
                                else Modifier.clickable(enabled = enabled) { onKey(token) }
                            )
                            .padding(horizontal = if (more) 0.dp else 6.dp),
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
        if (moreKeys != null) {
            Box(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (more) colors.accentTint else Color.Transparent)
                    .toggleable(value = more, enabled = enabled, role = Role.Button) { more = it },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    RunnerIcons.MoreHoriz,
                    "More keys",
                    Modifier.size(18.dp),
                    tint = if (more) colors.accent else colors.fg,
                )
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
