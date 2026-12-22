package com.wycstudios.runner.android.ui.terminal

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.getSystemService
import com.wycstudios.runner.android.models.companion.*
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.stores.AppPreferences
import com.wycstudios.runner.android.stores.HostStore
import com.wycstudios.runner.android.stores.TerminalTypingMode
import com.wycstudios.runner.android.terminal.ALT
import com.wycstudios.runner.android.terminal.CTRL
import com.wycstudios.runner.android.terminal.SHIFT
import com.wycstudios.runner.android.terminal.TerminalEngine
import com.wycstudios.runner.android.terminal.TerminalKey
import com.wycstudios.runner.android.terminal.view.TerminalView
import com.wycstudios.runner.android.terminal.view.readText
import com.wycstudios.runner.android.ui.components.*
import com.wycstudios.runner.android.ui.navigation.AppRouter
import com.wycstudios.runner.android.ui.navigation.Destination
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
internal fun TerminalScreen(
    host: HostStore,
    onReconnect: () -> Unit,
    destination: Destination.Terminal,
    router: AppRouter,
    prefs: AppPreferences,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    val id = destination.sessionId
    val controller = remember(host, id) { host.openTerminal(id) }
    DisposableEffect(controller) {
        onDispose {
            // Navigation survives Activity recreation. Only a route change ends attachment.
            if (!destination.isSameSession(router.state.value.current)) host.releaseTerminal(id)
        }
    }
    val overview by host.overview.collectAsState()
    val state by remember(controller) {
        host.terminals.map { it[id] }.distinctUntilChanged { prior, next ->
            prior?.attached == next?.attached && prior?.controller == next?.controller &&
                prior?.closedReason == next?.closedReason && prior?.snapshotInProgress == next?.snapshotInProgress
        }
    }.collectAsState(initial = null)
    val connection by host.connectionState.collectAsState()
    val session = overview?.sessions?.get(id)
    val tab = overview?.tabs?.firstOrNull { it.id == destination.tabId && id in it.panes.sessionIds() }
        ?: overview?.tabs?.firstOrNull { id in it.panes.sessionIds() }
    var lastSession by remember { mutableStateOf<Session?>(null) }
    var lastTitle by remember { mutableStateOf<String?>(null) }
    var absent by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var panes by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }

    LaunchedEffect(session, tab) {
        if (session != null) lastSession = session
        if (!tab?.name.isNullOrBlank()) lastTitle = tab?.name
    }
    LaunchedEffect(connection is HostConnectionState.Connected) {
        if (connection is HostConnectionState.Connected && session == null && lastSession == null) {
            host.refreshOverview().onSuccess { absent = id !in it.sessions }.onFailure { failed = true }
        }
    }

    val presentation = TerminalPresentation.project(overview != null, id, session, tab, lastSession, lastTitle, absent, failed)
    val overlay = presentation.overlay(state?.closedReason)
    val online = connection is HostConnectionState.Connected
    val owner = state?.controller
    val readOnly = online && state?.attached == true && owner != Controller.You && overlay == null

    fun action(block: suspend () -> Result<Unit>) {
        if (busy) return
        busy = true
        controller.error.value = null
        scope.launch {
            try {
                block().onFailure { controller.error.value = it.message ?: "Action failed" }
                    .onSuccess { host.refreshOverview() }
            } finally {
                busy = false
            }
        }
    }

    fun switchTo(next: String) {
        panes = false
        if (next == id) return
        router.replaceTop(destination.copy(sessionId = next, tabId = tab?.id))
    }

    Column(Modifier.fillMaxSize().background(Color(colors.spec.terminal.background))) {
        Row(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { router.popBack() }) {
                Icon(RunnerIcons.ArrowLeft, "Back", Modifier.size(20.dp), tint = colors.fg)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Row(Modifier.clip(CircleShape).clickable(enabled = tab != null) { panes = true }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    TerminalMark(
                        kind = presentation.kind,
                        handle = presentation.roleHandle,
                        runtime = presentation.runtime,
                        stopped = presentation.status.effective() == Status.Stopped,
                    )
                    Text(presentation.title, Modifier.weight(1f, fill = false), color = colors.fg,
                        fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tab != null) Icon(RunnerIcons.ChevronDown, "Switch pane", Modifier.size(14.dp), tint = colors.fg2)
                    StatusGlyph(presentation.status, presentation.unread, size = 16.dp)
                }
                DropdownMenu(expanded = panes, onDismissRequest = { panes = false },
                    modifier = Modifier.width(306.dp), containerColor = colors.panel, shape = RoundedCornerShape(18.dp)) {
                    tab?.panes?.sessionIds()?.forEach { sid ->
                        val pane = overview?.sessions?.get(sid)
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(pane?.title?.ifBlank { null } ?: "Terminal", maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, color = colors.fg, fontSize = 14.sp)
                                    Text(listOfNotNull(pane?.runtime, pane?.status?.status?.wireValue).joinToString(" · "),
                                        color = colors.fg2, fontSize = 12.sp)
                                }
                            },
                            leadingIcon = {
                                TerminalMark(
                                    kind = pane?.kind,
                                    handle = pane?.roleHandle,
                                    runtime = pane?.runtime,
                                    stopped = pane?.status?.status?.effective() == Status.Stopped,
                                )
                            },
                            trailingIcon = {
                                if (sid == id) Icon(RunnerIcons.Check, "Selected", tint = colors.accent)
                                else if (pane != null) StatusGlyph(pane.status.status, pane.status.unread)
                            },
                            modifier = Modifier.background(if (sid == id) colors.raised else Color.Transparent),
                            onClick = { switchTo(sid) },
                        )
                    }
                    HorizontalDivider(color = colors.lineStrong)
                    DropdownMenuItem(text = { Text("Add pane…") }, enabled = online && !busy,
                        leadingIcon = { Icon(RunnerIcons.Plus, null) }, onClick = { panes = false; adding = true })
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(RunnerIcons.MoreVert, "Terminal menu", Modifier.size(20.dp), tint = colors.fg)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = colors.panel) {
                    if (readOnly) DropdownMenuItem(text = { Text("Take control") },
                        onClick = { menu = false; action { controller.takeControl() } })
                    DropdownMenuItem(text = { Text("Rename") }, enabled = online && session != null,
                        onClick = { menu = false; rename = presentation.title })
                    if (overlay != TerminalOverlay.Ended) {
                        DropdownMenuItem(text = { Text(if (overlay == null) "Stop" else "Resume") },
                            enabled = online && session != null && !busy, onClick = {
                                menu = false
                                action { if (overlay == null) host.stopSession(id) else controller.resume() }
                            })
                    }
                    DropdownMenuItem(text = { Text("Close", color = colors.danger) }, enabled = online && session != null,
                        onClick = {
                            menu = false
                            action { host.closeSession(id).onSuccess { router.popBack() } }
                        })
                }
            }
        }
        HorizontalDivider(color = colors.line)
        TerminalPaneBody(
            host = host,
            sessionId = id,
            controller = controller,
            presentation = presentation,
            connection = connection,
            sessionPresent = session != null,
            prefs = prefs,
            busy = busy,
            onReconnect = onReconnect,
            onAction = ::action,
            onBackFromEnded = { router.popBack() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }

    if (rename != null) {
        AlertDialog(onDismissRequest = { rename = null }, title = { Text("Rename") },
            text = { OutlinedTextField(value = rename.orEmpty(), onValueChange = { rename = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = !rename.isNullOrBlank(), onClick = {
                    val name = rename.orEmpty().trim()
                    rename = null
                    val target = if (tab == null) ActionTarget(ActionKind.Session, id) else ActionTarget(ActionKind.Tab, tab.id)
                    action { host.renameTarget(target, name) }
                }) { Text("Save") }
            }, dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancel") } })
    }
    if (adding && tab != null) {
        AlertDialog(onDismissRequest = { adding = false }, title = { Text("Add pane") },
            text = { Text("Open a new shell alongside this pane in ${tab.name.ifBlank { presentation.title }}?") },
            confirmButton = {
                TextButton(onClick = {
                    adding = false
                    action {
                        runCatching {
                            val created = host.startShell(tab.project, session?.cwd).getOrThrow().session
                            val current = host.refreshOverview().getOrThrow().tabs.firstOrNull { it.id == tab.id }
                                ?: error("Tab is no longer open")
                            check(id in current.panes.sessionIds()) { "The original pane has closed" }
                            host.updateTab(current, current.panes.splitWith(id, created)).getOrThrow()
                            host.refreshOverview().getOrThrow()
                            switchTo(created)
                        }
                    }
                }) { Text("New shell") }
            }, dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } })
    }
}

@Composable
internal fun TerminalPaneBody(
    host: HostStore,
    sessionId: String,
    controller: com.wycstudios.runner.android.terminal.TerminalController,
    presentation: TerminalPresentation,
    connection: HostConnectionState,
    sessionPresent: Boolean,
    prefs: AppPreferences,
    busy: Boolean,
    onReconnect: () -> Unit,
    onAction: (suspend () -> Result<Unit>) -> Unit,
    onBackFromEnded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    val context = LocalContext.current
    val clipboard = remember { context.getSystemService<ClipboardManager>() }
    val view = remember(controller) { TerminalView(context, controller) }
    LaunchedEffect(view) { controller.revision.collect { view.refresh() } }
    DisposableEffect(view) {
        onDispose { view.keyboard(false) }
    }
    // Output drives the View through revision. Recompose chrome only for input and lifecycle changes.
    val state by remember(controller) {
        host.terminals.map { it[sessionId] }.distinctUntilChanged { prior, next ->
            prior?.attached == next?.attached && prior?.controller == next?.controller &&
                prior?.closedReason == next?.closedReason && prior?.snapshotInProgress == next?.snapshotInProgress &&
                prior?.draftText == next?.draftText && prior?.clipboardText == next?.clipboardText
        }
    }.collectAsState(initial = null)
    val failure by controller.error.collectAsState()
    var modifiers by remember(sessionId) { mutableIntStateOf(0) }
    var draft by rememberSaveable(sessionId) { mutableStateOf(prefs.terminalTypingMode == TerminalTypingMode.Draft) }
    var opened by rememberSaveable(sessionId) { mutableStateOf(false) }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    LaunchedEffect(state?.clipboardText) {
        host.consumeClipboard(sessionId)?.let { clipboard?.setPrimaryClip(ClipData.newPlainText("Terminal", it)) }
    }

    val overlay = presentation.overlay(state?.closedReason)
    val online = connection is HostConnectionState.Connected
    val enabled = online && overlay == null && controller.interactive
    val shell = presentation.kind == SessionKind.Shell
    val owner = state?.controller
    val readOnly = online && state?.attached == true && owner != Controller.You && overlay == null

    fun takeModifiers(): Int = modifiers.also { modifiers = 0 }

    fun press(token: String) {
        when (token) {
            "ctrl" -> {
                modifiers = modifiers xor CTRL
                return
            }
            "alt" -> {
                modifiers = modifiers xor ALT
                return
            }
        }
        view.flushComposing()
        val bytes = encodeKeyBarToken(
            engine = controller.engine,
            token = token,
            mods = takeModifiers(),
            clipboardText = { clipboard?.readText(context).orEmpty() },
        )
        if (bytes.isNotEmpty()) controller.send(bytes)
    }

    LaunchedEffect(enabled, draft, overlay) {
        if (overlay != null || (!opened && !prefs.terminalKeyboardOnOpen)) view.keyboard(false)
        if (enabled && !draft) {
            view.requestFocus()
            if (!opened && prefs.terminalKeyboardOnOpen) view.post { view.keyboard(true) }
            opened = true
        }
    }

    Column(modifier = modifier.background(Color(colors.spec.terminal.background))) {
        if (!online || readOnly || failure != null) {
            Row(
                Modifier.fillMaxWidth().background(colors.panel).padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = when (owner) {
                    Controller.Desktop -> "Desktop has control"
                    is Controller.Browser -> "${owner.name} has control"
                    else -> "Read only"
                }
                val message = when {
                    connection is HostConnectionState.Connecting -> "Connecting…"
                    !online -> "Disconnected"
                    else -> failure ?: label
                }
                Text(
                    message,
                    Modifier.weight(1f).padding(vertical = 8.dp),
                    color = colors.warn,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (connection.canReconnectTerminal()) TextButton(onClick = onReconnect) { Text("Reconnect") }
                if (readOnly) TextButton(onClick = { onAction { controller.takeControl() } }) { Text("Take control") }
                if (online && failure != null) {
                    TextButton(
                        onClick = {
                            controller.error.value = null
                            if (overlay == null) controller.attach()
                        },
                    ) { Text(if (state?.attached == true) "Dismiss" else "Retry") }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            key(controller) {
                AndroidView(
                    factory = { view },
                    modifier = Modifier.fillMaxSize(),
                    update = {
                        it.canAttach = state != null && sessionPresent && online && overlay == null && failure == null
                        it.onTap = { view.keyboard(true) }
                        it.onKey = { key, mods -> controller.send(controller.engine.key(key, mods or takeModifiers())) }
                        it.onText = { text, mods -> controller.send(controller.engine.text(text, mods or takeModifiers())) }
                        it.live = enabled && !draft
                        it.configure(prefs, colors.spec)
                        it.viewport()
                    },
                )
            }
            if (!sessionPresent && overlay == null) Text(presentation.title, color = colors.fg2)
            if (overlay != null) {
                EndedCard(
                    overlay = overlay,
                    enabled = online && !busy,
                    onBack = onBackFromEnded,
                    onResume = { onAction { controller.resume() } },
                )
            }
        }
        if (draft && overlay == null) {
            val text = state?.draftText.orEmpty()
            DraftPanel(
                text = text,
                enabled = enabled,
                showKeyboard = opened || prefs.terminalKeyboardOnOpen,
                onChange = { host.updateDraft(sessionId, it) },
                onCancel = { draft = false; view.keyboard(false) },
                onSend = {
                    val paste = controller.engine.paste(text)
                    val enter = controller.engine.key(TerminalKey.Enter)
                    if (paste.isNotEmpty() && enter.isNotEmpty()) {
                        controller.send(paste + enter, text)
                        draft = false
                    } else {
                        controller.error.value = "Could not encode draft"
                    }
                },
            )
        } else {
            if (presentation.status == Status.NeedsYou && overlay == null) {
                HorizontalDivider(color = colors.line)
                Text(
                    text = "↑ ↓ choose option, return answers.",
                    color = colors.fg2,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.bg)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            KeyBar(
                keys = when {
                    presentation.status == Status.NeedsYou -> listOf("up", "down", "return", "esc")
                    shell -> prefs.shellKeyRow
                    else -> prefs.agentKeyRow
                },
                enabled = enabled,
                docked = keyboard,
                mods = modifiers,
                moreKeys = if (presentation.status == Status.NeedsYou) null else terminalMoreKeys(shell),
                onKey = ::press,
                onDraft = { modifiers = 0; opened = true; draft = true },
                onKeyboard = { view.keyboard(!keyboard) },
            )
        }
    }
}

internal fun encodeKeyBarToken(
    engine: TerminalEngine,
    token: String,
    mods: Int = 0,
    clipboardText: () -> String = { "" },
): ByteArray = when (token) {
    "ctrl", "alt" -> byteArrayOf()
    "paste" -> engine.paste(clipboardText())
    "esc" -> engine.key(TerminalKey.Escape, mods)
    "return" -> engine.key(TerminalKey.Enter, mods)
    "tab", "^I" -> engine.key(TerminalKey.Tab, mods)
    "shiftTab" -> engine.key(TerminalKey.Tab, mods or SHIFT)
    "up" -> engine.key(TerminalKey.Up, mods)
    "down" -> engine.key(TerminalKey.Down, mods)
    "left" -> engine.key(TerminalKey.Left, mods)
    "right" -> engine.key(TerminalKey.Right, mods)
    "|", "/", "@", "~" -> engine.text(token, mods)
    else -> if (token.startsWith("^") && token.length == 2) {
        engine.text(token.drop(1).lowercase(), mods or CTRL)
    } else {
        byteArrayOf()
    }
}

@Composable
private fun TerminalMark(
    kind: SessionKind?,
    handle: String?,
    runtime: String?,
    stopped: Boolean = false,
) {
    when {
        kind == SessionKind.Shell -> RuntimeMark(runtime = "shell", size = 18.dp, stopped = stopped)
        !handle.isNullOrBlank() -> RoleAvatar(handle, size = 20.dp, stopped = stopped)
        else -> RuntimeMark(runtime = runtime, size = 18.dp, stopped = stopped)
    }
}

@Composable
private fun EndedCard(overlay: TerminalOverlay, enabled: Boolean, onBack: () -> Unit, onResume: () -> Unit) {
    val colors = RunnerThemeTokens.colors
    val stopped = overlay == TerminalOverlay.Stopped
    Box(Modifier.fillMaxSize().background(colors.bg.copy(alpha = .8f)).padding(22.dp), contentAlignment = Alignment.Center) {
        Surface(color = colors.panel, shape = RoundedCornerShape(22.dp), shadowElevation = 10.dp) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(RunnerIcons.StopSquare, null, tint = colors.fg2)
                Text(if (stopped) "Chat stopped" else "Session ended", color = colors.fg, fontWeight = FontWeight.SemiBold)
                Text(if (stopped) "The conversation is preserved. Resume to pick up where you left off."
                    else "This terminal has exited.", color = colors.fg2, fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Button(onClick = if (stopped) onResume else onBack, enabled = !stopped || enabled,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.accentInk)) {
                    if (stopped) Icon(RunnerIcons.Play, null, Modifier.size(16.dp))
                    Text(if (stopped) " Resume" else "Back")
                }
            }
        }
    }
}
