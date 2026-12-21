package com.wycstudios.runner.android.ui.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wycstudios.runner.android.models.companion.ActionKind
import com.wycstudios.runner.android.models.companion.ActionTarget
import com.wycstudios.runner.android.models.companion.Controller
import com.wycstudios.runner.android.models.companion.Mission
import com.wycstudios.runner.android.models.companion.Session
import com.wycstudios.runner.android.models.companion.Status
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.stores.AppPreferences
import com.wycstudios.runner.android.stores.HostStore
import com.wycstudios.runner.android.stores.MissionComposeDraft
import com.wycstudios.runner.android.ui.components.PixelAvatarSpec
import com.wycstudios.runner.android.ui.components.RoleAvatar
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerSecondaryButton
import com.wycstudios.runner.android.ui.components.StatusGlyph
import com.wycstudios.runner.android.ui.navigation.AppRouter
import com.wycstudios.runner.android.ui.navigation.Destination
import com.wycstudios.runner.android.ui.terminal.TerminalPaneBody
import com.wycstudios.runner.android.ui.terminal.TerminalPresentation
import com.wycstudios.runner.android.ui.terminal.canReconnectTerminal
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private class MissionMetadataCache {
    var mission: Mission? = null
}

@Composable
internal fun MissionScreen(
    hostName: String,
    hostStore: HostStore,
    appScope: CoroutineScope,
    destination: Destination.Mission,
    router: AppRouter,
    prefs: AppPreferences,
    onReconnect: () -> Unit,
    onActiveAgentChanged: (String?) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    val missionId = destination.missionId

    val overview by hostStore.overview.collectAsState()
    val feeds by hostStore.feeds.collectAsState()
    val drafts by hostStore.missionDrafts.collectAsState()
    val connection by hostStore.connectionState.collectAsState()

    val mission = overview?.missions?.firstOrNull { it.id == missionId }
    val feedState = feeds[missionId]
    val composeDraft = drafts[missionId] ?: MissionComposeDraft()
    val online = connection is HostConnectionState.Connected

    val cache = remember(missionId) { MissionMetadataCache() }
    if (mission != null) {
        cache.mission = mission
    }

    var confirmedAbsent by remember(missionId) { mutableStateOf(false) }
    var refreshFailed by remember(missionId) { mutableStateOf(false) }
    var actionBusy by remember(missionId) { mutableStateOf(false) }
    var actionError by remember(missionId) { mutableStateOf<String?>(null) }
    var loadingOlder by remember(missionId) { mutableStateOf(false) }
    var sendingMessage by remember(missionId) { mutableStateOf(false) }
    var answeringAsk by remember(missionId) { mutableStateOf(false) }
    var optimisticallyAnswered by remember(missionId) { mutableStateOf(emptySet<String>()) }
    var switcherOpen by remember(missionId) { mutableStateOf(false) }
    var overflowOpen by remember(missionId) { mutableStateOf(false) }

    // Retain selected sub-view, feed scroll flag, and visited agent terminals across switches and recreation.
    var selectedAgentSessionId by rememberSaveable(missionId) {
        mutableStateOf(destination.initialAgentSessionId)
    }
    var lastAppliedRequestId by rememberSaveable(missionId) {
        mutableLongStateOf(destination.requestId)
    }
    var visitedAgentIds by rememberSaveable(missionId) {
        mutableStateOf(
            listOfNotNull(destination.initialAgentSessionId),
        )
    }
    var didInitialFeedScroll by rememberSaveable(missionId) { mutableStateOf(false) }
    val feedListState = rememberLazyListState()

    LaunchedEffect(destination.requestId, destination.initialAgentSessionId) {
        if (destination.requestId != 0L && destination.requestId != lastAppliedRequestId) {
            lastAppliedRequestId = destination.requestId
            selectedAgentSessionId = destination.initialAgentSessionId
            val targetSid = destination.initialAgentSessionId
            if (targetSid != null && targetSid !in visitedAgentIds) {
                visitedAgentIds = visitedAgentIds + targetSid
            }
        }
    }

    // Track visited agent sessions for cleanup only when genuinely exiting this mission.
    val latestVisited = remember { mutableStateOf(visitedAgentIds) }
    latestVisited.value = visitedAgentIds

    LaunchedEffect(selectedAgentSessionId) {
        onActiveAgentChanged(selectedAgentSessionId)
    }

    DisposableEffect(hostStore, missionId) {
        onDispose {
            onActiveAgentChanged(null)
            if (!destination.isSameMission(router.state.value.current)) {
                val toRelease = latestVisited.value
                toRelease.forEach { hostStore.releaseTerminal(it) }
                appScope.launch { hostStore.unfollowMission(missionId) }
            }
        }
    }

    LaunchedEffect(hostStore, missionId, online) {
        if (!online) return@LaunchedEffect
        val present = hostStore.overview.value?.missions?.any { it.id == missionId } == true
        if (!present && cache.mission == null) {
            hostStore.refreshOverview()
                .onSuccess { ov ->
                    if (ov.missions.none { it.id == missionId }) {
                        confirmedAbsent = true
                    }
                }
                .onFailure { refreshFailed = true }
        }
        // Subscribe first so live events aren't missed during page load, then unconditionally refresh
        // the latest page to backfill messages/asks posted while this screen was closed or offline.
        if (hostStore.feeds.value[missionId]?.following != true) {
            hostStore.followMission(missionId)
        }
        hostStore.loadFeedPage(missionId)
    }

    val presentation = MissionPresentation.project(
        overviewLoaded = overview != null,
        missionId = missionId,
        mission = mission,
        sessions = overview?.sessions,
        lastKnownMission = cache.mission,
        confirmedAbsent = confirmedAbsent,
        refreshFailed = refreshFailed,
    )

    val feedProjection = remember(mission, overview?.sessions, feedState, optimisticallyAnswered) {
        MissionProjector.projectFeed(
            mission = mission,
            feedState = feedState,
            sessions = overview?.sessions,
            optimisticallyAnsweredIds = optimisticallyAnswered,
        )
    }

    val activeView: MissionViewMode = remember(selectedAgentSessionId) {
        selectedAgentSessionId?.let { MissionViewMode.Agent(it) } ?: MissionViewMode.Feed
    }

    val switcher = remember(mission, overview, presentation, activeView, feedProjection.dockedAsks) {
        MissionProjector.projectSwitcher(
            mission = mission,
            overview = overview,
            presentation = presentation,
            selectedView = activeView,
            dockedAsks = feedProjection.dockedAsks,
        )
    }

    fun selectView(mode: MissionViewMode) {
        switcherOpen = false
        when (mode) {
            MissionViewMode.Feed -> selectedAgentSessionId = null
            is MissionViewMode.Agent -> {
                if (mode.sessionId !in visitedAgentIds) {
                    visitedAgentIds = visitedAgentIds + mode.sessionId
                }
                selectedAgentSessionId = mode.sessionId
            }
        }
    }

    fun runMissionAction(block: suspend () -> Result<Unit>) {
        if (actionBusy) return
        actionBusy = true
        actionError = null
        scope.launch {
            try {
                block()
                    .onFailure { actionError = it.message ?: "Action failed." }
                    .onSuccess { hostStore.refreshOverview() }
            } finally {
                actionBusy = false
            }
        }
    }

    val activeAgentId = selectedAgentSessionId
    val activeAgentController = activeAgentId?.let { sid ->
        remember(hostStore, sid) { hostStore.openTerminal(sid) }
    }
    val activeAgentReadOnly by remember(hostStore, activeAgentId, online) {
        hostStore.terminals
            .map { map ->
                val st = activeAgentId?.let { map[it] }
                activeAgentId != null && online && st?.attached == true && st.controller != Controller.You
            }
            .distinctUntilChanged()
    }.collectAsState(initial = false)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        // Compact 50 dp header with Back, Mission View Switcher, and Overflow actions.
        MissionHeaderBar(
            switcher = switcher,
            switcherOpen = switcherOpen,
            overflowOpen = overflowOpen,
            presentation = presentation,
            online = online,
            actionBusy = actionBusy,
            activeAgentReadOnly = activeAgentReadOnly,
            onBack = { router.popBack() },
            onToggleSwitcher = { switcherOpen = !switcherOpen },
            onDismissSwitcher = { switcherOpen = false },
            onSelectView = ::selectView,
            onToggleOverflow = { overflowOpen = !overflowOpen },
            onDismissOverflow = { overflowOpen = false },
            onTakeAgentControl = {
                overflowOpen = false
                val ctrl = activeAgentController ?: return@MissionHeaderBar
                runMissionAction { ctrl.takeControl() }
            },
            onToggleMissionRunning = {
                overflowOpen = false
                runMissionAction {
                    if (presentation.isRunning) {
                        hostStore.stopMission(missionId)
                    } else {
                        hostStore.resumeMission(missionId).map { }
                    }
                }
            },
            onArchiveMission = {
                overflowOpen = false
                runMissionAction {
                    hostStore.archiveTarget(ActionTarget(ActionKind.Mission, missionId))
                        .onSuccess { router.popBack() }
                }
            },
        )
        HorizontalDivider(thickness = 1.dp, color = colors.line)

        if (activeView is MissionViewMode.Feed) {
            MissionFeedBody(
                hostName = hostName,
                mission = mission,
                presentation = presentation,
                projection = feedProjection,
                switcher = switcher,
                connection = connection,
                online = online,
                listState = feedListState,
                didInitialScroll = didInitialFeedScroll,
                onInitialScrollDone = { didInitialFeedScroll = true },
                loadingOlder = loadingOlder,
                actionError = actionError,
                composeDraft = composeDraft,
                sendingMessage = sendingMessage,
                answeringAsk = answeringAsk,
                onDismissError = { actionError = null },
                onReconnect = onReconnect,
                onBack = { router.popBack() },
                onLoadOlder = {
                    if (loadingOlder || !online) return@MissionFeedBody
                    loadingOlder = true
                    scope.launch {
                        try {
                            hostStore.loadOlderFeed(missionId)
                                .onFailure { actionError = it.message ?: "Failed to load earlier messages." }
                        } finally {
                            loadingOlder = false
                        }
                    }
                },
                onAnswerAsk = { questionId, answerText ->
                    if (answeringAsk || !online) return@MissionFeedBody
                    val trimmed = answerText.trim()
                    if (trimmed.isEmpty()) return@MissionFeedBody
                    answeringAsk = true
                    actionError = null
                    optimisticallyAnswered = optimisticallyAnswered + questionId
                    scope.launch {
                        try {
                            hostStore.answerMission(missionId, questionId, trimmed)
                                .onFailure { err ->
                                    optimisticallyAnswered = optimisticallyAnswered - questionId
                                    actionError = err.message ?: "Failed to answer ask."
                                }
                                .onSuccess {
                                    hostStore.refreshOverview()
                                }
                        } finally {
                            answeringAsk = false
                        }
                    }
                },
                onUpdateDraft = { text, recipients ->
                    hostStore.updateMissionDraft(missionId, text, recipients)
                },
                onSendMessage = {
                    if (sendingMessage || !online) return@MissionFeedBody
                    val trimmed = composeDraft.text.trim()
                    if (trimmed.isEmpty()) return@MissionFeedBody
                    sendingMessage = true
                    actionError = null
                    val targets = composeDraft.recipients
                    scope.launch {
                        try {
                            hostStore.postMissionMessage(missionId, targets, trimmed)
                                .onFailure { actionError = it.message ?: "Failed to send message." }
                                .onSuccess { hostStore.clearMissionDraftText(missionId) }
                        } finally {
                            sendingMessage = false
                        }
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            val agentSid = (activeView as MissionViewMode.Agent).sessionId
            key(agentSid) {
                val controller = activeAgentController ?: remember(hostStore, agentSid) { hostStore.openTerminal(agentSid) }
                val session = overview?.sessions?.get(agentSid)
                var lastAgentSession by remember(agentSid) { mutableStateOf<Session?>(null) }
                LaunchedEffect(session) {
                    if (session != null) lastAgentSession = session
                }
                val member = mission?.members?.firstOrNull { it.session == agentSid }
                val termPresentation = TerminalPresentation.project(
                    overviewLoaded = overview != null,
                    sessionId = agentSid,
                    session = session,
                    tab = null,
                    lastKnownSession = lastAgentSession,
                    lastKnownTabName = member?.let { "@${it.handle}" },
                    confirmedAbsent = presentation.isEnded,
                    refreshFailed = refreshFailed,
                )

                TerminalPaneBody(
                    host = hostStore,
                    sessionId = agentSid,
                    controller = controller,
                    presentation = termPresentation,
                    connection = connection,
                    sessionPresent = session != null,
                    prefs = prefs,
                    busy = actionBusy,
                    onReconnect = onReconnect,
                    onAction = ::runMissionAction,
                    onBackFromEnded = { selectView(MissionViewMode.Feed) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun MissionHeaderBar(
    switcher: MissionSwitcherProjection,
    switcherOpen: Boolean,
    overflowOpen: Boolean,
    presentation: MissionPresentation,
    online: Boolean,
    actionBusy: Boolean,
    activeAgentReadOnly: Boolean,
    onBack: () -> Unit,
    onToggleSwitcher: () -> Unit,
    onDismissSwitcher: () -> Unit,
    onSelectView: (MissionViewMode) -> Unit,
    onToggleOverflow: () -> Unit,
    onDismissOverflow: () -> Unit,
    onTakeAgentControl: () -> Unit,
    onToggleMissionRunning: () -> Unit,
    onArchiveMission: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(RunnerIcons.ArrowLeft, "Back", Modifier.size(20.dp), tint = colors.fg)
        }

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onToggleSwitcher)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val activeMember = switcher.activeMember
                if (activeMember != null) {
                    val memberTint = Color(PixelAvatarSpec.resolveColorHex(activeMember.handle, colors.spec.avatar))
                    RoleAvatar(seed = activeMember.handle, size = 20.dp)
                    Text(
                        text = "@${activeMember.handle}",
                        color = memberTint,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                } else {
                    Icon(
                        imageVector = RunnerIcons.Flag,
                        contentDescription = "Mission",
                        tint = if (presentation.isEnded) colors.fg3 else colors.accent,
                        modifier = Modifier.size(17.dp),
                    )
                    Text(
                        text = switcher.missionTitle,
                        color = colors.fg,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Icon(
                    imageVector = RunnerIcons.ChevronDown,
                    contentDescription = "Switch mission view",
                    tint = colors.fg2,
                    modifier = Modifier.size(14.dp),
                )
                if (switcher.otherViewNeedsYou) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.warn),
                    )
                }
                StatusGlyph(
                    status = switcher.headerStatus,
                    unread = switcher.headerUnread,
                    size = 16.dp,
                )
            }

            DropdownMenu(
                expanded = switcherOpen,
                onDismissRequest = onDismissSwitcher,
                modifier = Modifier
                    .width(304.dp)
                    .border(1.dp, colors.lineStrong, RoundedCornerShape(18.dp)),
                containerColor = colors.panel,
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "MISSION",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.fg3,
                    )
                    Text(
                        text = switcher.missionTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Feed entry
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (switcher.feedSelected) colors.raised else Color.Transparent)
                        .clickable { onSelectView(MissionViewMode.Feed) }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.accentTint),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Flag,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Feed",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.fg,
                        )
                        Text(
                            text = switcher.feedSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fg2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (switcher.feedSelected) {
                        Icon(RunnerIcons.Check, "Selected", tint = colors.accent, modifier = Modifier.size(17.dp))
                    } else if (switcher.feedHasPendingAsk) {
                        Icon(RunnerIcons.Hand, "Ask waiting", tint = colors.warn, modifier = Modifier.size(17.dp))
                    }
                }

                if (switcher.members.isNotEmpty()) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.line,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                    Text(
                        text = "Agents",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.fg3,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    for (member in switcher.members) {
                        val memberColor = Color(PixelAvatarSpec.resolveColorHex(member.handle, colors.spec.avatar))
                        val subtitle = listOfNotNull(member.runtimeLabel, member.statusLabel).joinToString(" · ")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (member.selected) colors.raised else Color.Transparent)
                                .clickable { onSelectView(MissionViewMode.Agent(member.sessionId)) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RoleAvatar(seed = member.handle, size = 28.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "@${member.handle}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = memberColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.fg2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (member.selected) {
                                Icon(RunnerIcons.Check, "Selected", tint = colors.accent, modifier = Modifier.size(17.dp))
                            } else {
                                StatusGlyph(status = member.status, unread = member.unread, size = 17.dp)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
        }

        Box {
            IconButton(onClick = onToggleOverflow) {
                Icon(RunnerIcons.MoreVert, "Mission menu", Modifier.size(20.dp), tint = colors.fg)
            }
            DropdownMenu(
                expanded = overflowOpen,
                onDismissRequest = onDismissOverflow,
                containerColor = colors.panel,
            ) {
                if (activeAgentReadOnly) {
                    DropdownMenuItem(
                        text = { Text("Take control") },
                        enabled = online && !actionBusy,
                        onClick = onTakeAgentControl,
                    )
                }
                if (presentation.canToggleRunning) {
                    DropdownMenuItem(
                        text = {
                            Text(if (presentation.isRunning) "Stop mission" else "Resume mission")
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (presentation.isRunning) RunnerIcons.StopSquare else RunnerIcons.Play,
                                contentDescription = null,
                                tint = if (presentation.isRunning) colors.fg2 else colors.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        enabled = online && !actionBusy,
                        onClick = onToggleMissionRunning,
                    )
                }
                DropdownMenuItem(
                    text = { Text("Archive", color = colors.danger) },
                    leadingIcon = {
                        Icon(
                            imageVector = RunnerIcons.Archive,
                            contentDescription = null,
                            tint = colors.danger,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    enabled = online && !actionBusy && !presentation.isEnded,
                    onClick = onArchiveMission,
                )
            }
        }
    }
}

@Composable
private fun MissionFeedBody(
    hostName: String,
    mission: Mission?,
    presentation: MissionPresentation,
    projection: MissionFeedProjection,
    switcher: MissionSwitcherProjection,
    connection: HostConnectionState,
    online: Boolean,
    listState: LazyListState,
    didInitialScroll: Boolean,
    onInitialScrollDone: () -> Unit,
    loadingOlder: Boolean,
    actionError: String?,
    composeDraft: MissionComposeDraft,
    sendingMessage: Boolean,
    answeringAsk: Boolean,
    onDismissError: () -> Unit,
    onReconnect: () -> Unit,
    onBack: () -> Unit,
    onLoadOlder: () -> Unit,
    onAnswerAsk: (String, String) -> Unit,
    onUpdateDraft: (String, List<String>) -> Unit,
    onSendMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    val leadingItems = (if (presentation.isEnded) 1 else 0) + (if (projection.hasOlderHistory) 1 else 0)
    val lastRowKey = projection.rows.lastOrNull()?.key

    LaunchedEffect(lastRowKey, leadingItems) {
        if (projection.rows.isEmpty()) return@LaunchedEffect
        val targetIndex = leadingItems + projection.rows.lastIndex
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        val nearBottom = !didInitialScroll || lastVisible >= targetIndex - 2
        if (nearBottom) {
            listState.scrollToItem(targetIndex)
            if (!didInitialScroll) onInitialScrollDone()
        }
    }

    Column(modifier = modifier) {
        if (!online || actionError != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.panel)
                    .padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val msg = when {
                    connection is HostConnectionState.Connecting -> "Connecting to $hostName…"
                    !online -> "Disconnected from $hostName"
                    else -> actionError.orEmpty()
                }
                Text(
                    text = msg,
                    color = if (!online) colors.warn else colors.danger,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                )
                if (connection.canReconnectTerminal()) {
                    TextButton(onClick = onReconnect) { Text("Reconnect") }
                } else if (actionError != null) {
                    TextButton(onClick = onDismissError) { Text("Dismiss") }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (presentation.isEnded) {
                item(key = "ended_card") {
                    RunnerCard {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Mission ended",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.fg,
                            )
                            Text(
                                text = "This mission is no longer present on $hostName.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.fg2,
                            )
                            RunnerSecondaryButton(text = "Back", onClick = onBack)
                        }
                    }
                }
            }

            if (projection.hasOlderHistory) {
                item(key = "load_older") {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.panel)
                                .border(1.dp, colors.lineStrong, CircleShape)
                                .clickable(enabled = online && !loadingOlder, onClick = onLoadOlder)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = if (loadingOlder) "Loading earlier…" else "Load earlier messages",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.fg2,
                            )
                        }
                    }
                }
            }

            if (projection.rows.isEmpty() && !presentation.isEnded) {
                item(key = "empty_feed") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (presentation.isLoading) "Loading mission feed…" else "No feed messages yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.fg2,
                        )
                        if (!presentation.isLoading && mission != null) {
                            Text(
                                text = "Crew messages, updates, and asks will appear here in real time.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.fg3,
                            )
                        }
                    }
                }
            }

            items(projection.rows, key = { it.key }) { row ->
                when (row) {
                    is MissionFeedRow.MessageRow -> FeedMessageCard(row = row)
                    is MissionFeedRow.AnswerRow -> FeedAnswerCard(row = row)
                    is MissionFeedRow.ResolvedAskRow -> FeedResolvedAskCard(row = row)
                    is MissionFeedRow.SignalRow -> FeedSignalRow(row = row)
                    is MissionFeedRow.UnknownRow -> FeedUnknownRow(row = row)
                }
            }
        }

        // Docked Ask Card above the composer when an unanswered ask exists.
        if (projection.dockedAsks.isNotEmpty()) {
            DockedAskCardSection(
                asks = projection.dockedAsks,
                enabled = online && !answeringAsk,
                onAnswer = onAnswerAsk,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        // Composer + Recipient Picker
        if (!presentation.isEnded) {
            MissionComposerBar(
                members = switcher.members,
                draft = composeDraft,
                enabled = online && !sendingMessage,
                onUpdateDraft = onUpdateDraft,
                onSend = onSendMessage,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun FeedMessageCard(row: MissionFeedRow.MessageRow) {
    val colors = RunnerThemeTokens.colors
    val avatarSeed = if (row.isHuman) "human" else row.from
    val senderColor = Color(PixelAvatarSpec.resolveColorHex(avatarSeed, colors.spec.avatar))
    val senderLabel = MissionProjector.formatSenderLabel(row.from)

    val containerModifier = if (row.isHuman) {
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.panel)
            .border(1.dp, colors.line, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 2.dp)
    }

    Row(
        modifier = containerModifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RoleAvatar(
            seed = avatarSeed,
            size = 26.dp,
            modifier = Modifier.padding(top = 1.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = senderLabel,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = senderColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (row.recipients.isNotEmpty()) {
                        Text(
                            text = "→ ${row.recipients.joinToString(", ") { "@${it.removePrefix("@")}" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fg2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (row.isGoal) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.accentTint)
                                .border(1.dp, colors.accentBorder, RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text("Goal", style = MaterialTheme.typography.labelSmall, color = colors.accent)
                        }
                    }
                }
                if (row.timestampLabel.isNotEmpty()) {
                    Text(
                        text = row.timestampLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.fg3,
                    )
                }
            }

            if (row.text.isNotBlank()) {
                MarkdownContent(markdown = row.text)
            }

            if (row.attachmentCount > 0) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.raised)
                        .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = RunnerIcons.Paperclip,
                        contentDescription = null,
                        tint = colors.fg2,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = if (row.attachmentCount == 1) "1 attachment" else "${row.attachmentCount} attachments",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.fg2,
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedResolvedAskCard(row: MissionFeedRow.ResolvedAskRow) {
    val colors = RunnerThemeTokens.colors
    val senderColor = Color(PixelAvatarSpec.resolveColorHex(row.from, colors.spec.avatar))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.panel)
            .border(1.dp, colors.line, RoundedCornerShape(14.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RoleAvatar(seed = row.from, size = 24.dp, modifier = Modifier.padding(top = 1.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = MissionProjector.formatSenderLabel(row.from),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = senderColor,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.raised)
                        .border(1.dp, colors.line, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text("Answered", style = MaterialTheme.typography.labelSmall, color = colors.fg2)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (row.timestampLabel.isNotEmpty()) {
                    Text(row.timestampLabel, style = MaterialTheme.typography.labelMedium, color = colors.fg3)
                }
            }
            MarkdownContent(markdown = row.prompt)
        }
    }
}

@Composable
private fun FeedAnswerCard(row: MissionFeedRow.AnswerRow) {
    val colors = RunnerThemeTokens.colors
    val avatarSeed = if (row.isHuman) "human" else row.from
    val senderColor = Color(PixelAvatarSpec.resolveColorHex(avatarSeed, colors.spec.avatar))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.panel)
            .border(1.dp, colors.line, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RoleAvatar(seed = avatarSeed, size = 24.dp, modifier = Modifier.padding(top = 1.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = MissionProjector.formatSenderLabel(row.from),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = senderColor,
                )
                if (!row.askerHandle.isNullOrBlank()) {
                    Text(
                        text = "→ ${MissionProjector.formatSenderLabel(row.askerHandle)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.fg2,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (row.timestampLabel.isNotEmpty()) {
                    Text(row.timestampLabel, style = MaterialTheme.typography.labelMedium, color = colors.fg3)
                }
            }
            Text(
                text = row.text,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.fg,
            )
        }
    }
}

@Composable
private fun FeedSignalRow(row: MissionFeedRow.SignalRow) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 34.dp, end = 4.dp, top = 1.dp, bottom = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = RunnerIcons.GitBranch,
            contentDescription = null,
            tint = colors.fg3,
            modifier = Modifier.size(13.dp),
        )
        val line = if (row.timestampLabel.isNotEmpty()) "${row.summary} · ${row.timestampLabel}" else row.summary
        Text(
            text = line,
            style = MaterialTheme.typography.bodySmall,
            color = colors.fg3,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FeedUnknownRow(row: MissionFeedRow.UnknownRow) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 34.dp, end = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.panel)
            .border(1.dp, colors.line, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(RunnerIcons.Info, null, tint = colors.fg3, modifier = Modifier.size(14.dp))
        Text(
            text = "Unsupported feed item (${row.rawKind ?: "unknown"})",
            style = MaterialTheme.typography.bodySmall,
            color = colors.fg3,
            modifier = Modifier.weight(1f),
        )
        if (row.timestampLabel.isNotEmpty()) {
            Text(row.timestampLabel, style = MaterialTheme.typography.labelMedium, color = colors.fg3)
        }
    }
}

@Composable
private fun DockedAskCardSection(
    asks: List<DockedAskItem>,
    enabled: Boolean,
    onAnswer: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    var activeIndex by remember(asks.map { it.questionId }) { mutableIntStateOf(0) }
    val safeIndex = activeIndex.coerceIn(0, asks.lastIndex)
    val ask = asks[safeIndex]
    val senderColor = Color(PixelAvatarSpec.resolveColorHex(ask.from, colors.spec.avatar))

    var freeText by remember(ask.questionId) { mutableStateOf("") }
    var showCustomInput by remember(ask.questionId) { mutableStateOf(ask.choices.isNullOrEmpty()) }

    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.warnTint)
            .border(1.dp, colors.warnBorder, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoleAvatar(seed = ask.from, size = 20.dp)
            Text(
                text = MissionProjector.formatSenderLabel(ask.from),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = senderColor,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.warnTint)
                    .border(1.dp, colors.warnBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "Needs your input",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.warn,
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            if (asks.size > 1) {
                Text(
                    text = "${safeIndex + 1}/${asks.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.warn,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { activeIndex = (safeIndex + 1) % asks.size }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            } else if (!ask.timestampLabel.isNullOrEmpty()) {
                Text(
                    text = ask.timestampLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.fg3,
                )
            }
        }

        MarkdownContent(
            markdown = ask.prompt,
            baseTextStyle = MaterialTheme.typography.bodyMedium,
            textColor = colors.fg,
        )

        if (!ask.choices.isNullOrEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ask.choices.forEachIndexed { idx, choice ->
                    val primary = idx == 0
                    val btnShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clip(btnShape)
                            .background(
                                when {
                                    primary && enabled -> colors.accent
                                    primary -> colors.accent.copy(alpha = 0.45f)
                                    else -> colors.raised
                                },
                            )
                            .let {
                                if (primary) it else it.border(1.dp, colors.lineStrong, btnShape)
                            }
                            .clickable(enabled = enabled) { onAnswer(ask.questionId, choice) }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = choice,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (primary) colors.accentInk else colors.fg,
                        )
                    }
                }
            }
            if (!showCustomInput) {
                Text(
                    text = "Or type a custom reply…",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.fg2,
                    modifier = Modifier
                        .clickable(enabled = enabled) { showCustomInput = true }
                        .padding(vertical = 2.dp),
                )
            }
        }

        if (showCustomInput) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.panel)
                    .border(1.dp, colors.lineStrong, RoundedCornerShape(12.dp))
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicTextField(
                    value = freeText,
                    onValueChange = { freeText = it },
                    enabled = enabled,
                    textStyle = TextStyle(color = colors.fg, fontSize = 14.sp, lineHeight = 19.sp),
                    cursorBrush = SolidColor(colors.accent),
                    maxLines = 3,
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        Box {
                            if (freeText.isEmpty()) {
                                Text("Type your answer…", style = MaterialTheme.typography.bodyMedium, color = colors.fg3)
                            }
                            inner()
                        }
                    },
                )
                val canSendAnswer = enabled && freeText.isNotBlank()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (canSendAnswer) colors.accent else colors.raised)
                        .clickable(enabled = canSendAnswer) {
                            val reply = freeText.trim()
                            freeText = ""
                            onAnswer(ask.questionId, reply)
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = "Reply",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (canSendAnswer) colors.accentInk else colors.fg3,
                    )
                }
            }
        }
    }
}

@Composable
private fun MissionComposerBar(
    members: List<MissionMemberOption>,
    draft: MissionComposeDraft,
    enabled: Boolean,
    onUpdateDraft: (String, List<String>) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    var pickerOpen by remember { mutableStateOf(false) }
    val targeted = draft.recipients.isNotEmpty()
    val pillLabel = MissionProjector.formatRecipientPill(draft.recipients)
    val placeholder = MissionProjector.formatComposerPlaceholder(draft.recipients)
    val canSend = enabled && draft.text.isNotBlank()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(colors.panel)
            .border(1.dp, colors.lineStrong, RoundedCornerShape(26.dp))
            .padding(start = 7.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(if (targeted) colors.accentTint else colors.raised)
                    .let {
                        if (targeted) it.border(1.dp, colors.accentBorder, CircleShape) else it
                    }
                    .clickable { pickerOpen = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = pillLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (targeted) colors.accent else colors.fg,
                    maxLines = 1,
                )
                Icon(
                    imageVector = RunnerIcons.ChevronDown,
                    contentDescription = "Choose recipient",
                    tint = if (targeted) colors.accent else colors.fg2,
                    modifier = Modifier.size(14.dp),
                )
            }

            DropdownMenu(
                expanded = pickerOpen,
                onDismissRequest = { pickerOpen = false },
                modifier = Modifier
                    .width(236.dp)
                    .border(1.dp, colors.lineStrong, RoundedCornerShape(18.dp)),
                containerColor = colors.panel,
                shape = RoundedCornerShape(18.dp),
            ) {
                // Crew broadcast row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (!targeted) colors.raised else Color.Transparent)
                        .clickable {
                            onUpdateDraft(draft.text, emptyList())
                            pickerOpen = false
                        }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(RunnerIcons.Users, null, tint = colors.fg2, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Crew",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.fg,
                        modifier = Modifier.weight(1f),
                    )
                    if (!targeted) {
                        Icon(RunnerIcons.Check, "Selected", tint = colors.accent, modifier = Modifier.size(16.dp))
                    }
                }

                if (members.isNotEmpty()) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.line,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                    for (member in members) {
                        val isSelected = member.handle in draft.recipients
                        val memberColor = Color(PixelAvatarSpec.resolveColorHex(member.handle, colors.spec.avatar))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) colors.raised else Color.Transparent)
                                .clickable {
                                    val next = MissionProjector.toggleRecipient(draft.recipients, member.handle)
                                    onUpdateDraft(draft.text, next)
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RoleAvatar(seed = member.handle, size = 22.dp)
                            Text(
                                text = "@${member.handle}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = memberColor,
                                modifier = Modifier.weight(1f),
                            )
                            if (isSelected) {
                                Icon(RunnerIcons.Check, "Selected", tint = colors.accent, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        BasicTextField(
            value = draft.text,
            onValueChange = { onUpdateDraft(it, draft.recipients) },
            textStyle = TextStyle(color = colors.fg, fontSize = 15.sp, lineHeight = 20.sp),
            cursorBrush = SolidColor(colors.accent),
            maxLines = 4,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (draft.text.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.fg3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )

        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (canSend) colors.accent else colors.raised)
                .clickable(enabled = canSend, onClick = onSend),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = RunnerIcons.ArrowUp,
                contentDescription = "Send message",
                tint = if (canSend) colors.accentInk else colors.fg3,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
