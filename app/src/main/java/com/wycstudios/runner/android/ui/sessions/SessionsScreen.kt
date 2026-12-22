package com.wycstudios.runner.android.ui.sessions

import android.animation.ValueAnimator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.models.companion.Catalog
import com.wycstudios.runner.android.models.companion.CatalogCrew
import com.wycstudios.runner.android.models.companion.CatalogRole
import com.wycstudios.runner.android.models.companion.Overview
import com.wycstudios.runner.android.models.companion.SessionKind
import com.wycstudios.runner.android.models.companion.Status
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.stores.HostStore
import com.wycstudios.runner.android.stores.Hosts
import com.wycstudios.runner.android.ui.components.BannerTone
import com.wycstudios.runner.android.ui.components.CrewAvatarGrid
import com.wycstudios.runner.android.ui.components.RoleAvatar
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerPrimaryButton
import com.wycstudios.runner.android.ui.components.RunnerStatusBanner
import com.wycstudios.runner.android.ui.components.RuntimeMark
import com.wycstudios.runner.android.ui.components.StatusGlyph
import com.wycstudios.runner.android.ui.components.platformIcon
import com.wycstudios.runner.android.ui.navigation.AppNavState
import com.wycstudios.runner.android.ui.navigation.AppRouter
import com.wycstudios.runner.android.ui.navigation.CreateSheetDraft
import com.wycstudios.runner.android.ui.navigation.Destination
import com.wycstudios.runner.android.ui.navigation.SessionsView
import com.wycstudios.runner.android.ui.permissions.LocalNetworkPermission
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    hosts: Hosts,
    router: AppRouter,
    navState: AppNavState,
    isSignedIn: Boolean,
    showUpdateDot: Boolean = false,
) {
    val colors = RunnerThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val computers by hosts.computers.collectAsState()
    val openHostFp by hosts.openSessionsHost.collectAsState()
    val activeConnPair by hosts.activeConnectionState.collectAsState()

    val sessions by hosts.sessions.collectAsState()
    val activeComputer = sessions.computer
    val activeStore: HostStore? = remember(activeComputer?.fingerprint) {
        activeComputer?.fingerprint?.let { hosts.hostStoreFor(it) }
    }
    val overview by activeStore?.overview?.collectAsState() ?: remember { mutableStateOf<Overview?>(null) }
    val overviewLoadFailed = activeStore?.overviewLoadFailed?.collectAsState()?.value == true
    val catalog by activeStore?.catalog?.collectAsState() ?: remember { mutableStateOf<Catalog?>(null) }
    val connectionState = if (activeConnPair.first == activeComputer?.fingerprint) {
        activeConnPair.second
    } else {
        HostConnectionState.Disconnected
    }

    val sessionsView = navState.sessionsView == SessionsView.Projects || navState.sessionsView == SessionsView.Active
    val showLoading = sessions.isLoadingSessions && overview == null && (sessionsView || activeComputer == null)
    var viewMenuOpen by remember(showLoading) { mutableStateOf(false) }
    var newMenuOpen by remember(showLoading) { mutableStateOf(false) }
    var hostSwitcherOpen by remember { mutableStateOf(false) }
    var teamFilterFocused by remember { mutableStateOf(false) }
    var contextTarget by remember { mutableStateOf<SessionListItem?>(null) }
    var renameTarget by remember { mutableStateOf<SessionListItem?>(null) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var hasLanGrant by remember { mutableStateOf(LocalNetworkPermission.hasGrant(context)) }
    var askedLanPermission by remember { mutableStateOf(false) }

    val lanPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        askedLanPermission = true
        hasLanGrant = granted
        if (granted) {
            hosts.requestOnLocalNetworkPermissionGranted()
        }
    }

    LifecycleResumeEffect(Unit) {
        val prev = hasLanGrant
        val now = LocalNetworkPermission.hasGrant(context)
        hasLanGrant = now
        if (!prev && now) {
            hosts.requestOnLocalNetworkPermissionGranted()
        }
        onPauseOrDispose { }
    }

    LaunchedEffect(navState.sessionsView) {
        teamFilterFocused = false
    }

    LaunchedEffect(activeComputer?.fingerprint) {
        val fp = activeComputer?.fingerprint
        if (fp == null) {
            router.closeCreateSheet()
        } else {
            router.clearCreateSheetIfNotOwnedBy(fp)
        }
    }

    // Application-scoped opener: never cancelled when openHostFp updates mid-dial.
    val needsInitialOpen = activeComputer != null && openHostFp == null
    LaunchedEffect(needsInitialOpen) {
        if (needsInitialOpen) {
            hosts.requestEnsureOpenHost()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (activeComputer == null && !showLoading) {
                UnpairedTopBar(onScanQr = { router.navigate(Destination.QrScanner()) })
                UnpairedGuideContent(
                    directoryUnavailable = sessions.directoryUnavailable,
                    onRetryDirectory = { hosts.requestSyncAccountHosts() },
                    deepLinkError = navState.deepLinkError,
                    onDismissError = { router.clearDeepLinkError() },
                    onScanQr = { router.navigate(Destination.QrScanner()) },
                    onSignIn = { router.navigate(Destination.HubSignIn) },
                    modifier = Modifier.weight(1f),
                )
            } else if (navState.searchActive) {
                SearchTopBar(
                    query = navState.searchQuery,
                    onQueryChange = { router.setSearchQuery(it) },
                    onCancel = { router.closeSearch() },
                )
                SearchResultsList(
                    hostName = activeComputer?.name ?: "Computer",
                    overview = overview,
                    query = navState.searchQuery,
                    onOpenSession = { tabRow ->
                        val fp = activeComputer?.fingerprint ?: return@SearchResultsList
                        val sid = tabRow.primarySessionId ?: return@SearchResultsList
                        router.navigate(Destination.Terminal(fp, sid, tabRow.tabId))
                    },
                    onOpenMission = { mission ->
                        val fp = activeComputer?.fingerprint ?: return@SearchResultsList
                        router.navigate(Destination.Mission(fp, mission.id))
                    },
                    onJumpToProject = { projectId -> router.expandProject(projectId) },
                    modifier = Modifier.weight(1f),
                )
            } else {
                SessionsRootTopBar(
                    currentView = navState.sessionsView,
                    loading = showLoading,
                    crewsCount = catalog?.crews?.size ?: 0,
                    rolesCount = catalog?.roles?.size ?: 0,
                    viewMenuOpen = viewMenuOpen,
                    onToggleViewMenu = { viewMenuOpen = !viewMenuOpen },
                    onDismissViewMenu = { viewMenuOpen = false },
                    onSelectView = {
                        viewMenuOpen = false
                        router.setSessionsView(it)
                    },
                    showSearchButton = sessionsView,
                    onOpenSearch = { router.openSearch() },
                    newMenuOpen = newMenuOpen,
                    onToggleNewMenu = { newMenuOpen = !newMenuOpen },
                    onDismissNewMenu = { newMenuOpen = false },
                    hostConnected = connectionState is HostConnectionState.Connected,
                    onNewChat = {
                        newMenuOpen = false
                        activeComputer?.fingerprint?.let { fp ->
                            router.openCreateSheet(CreateSheetDraft.NewChat(hostFingerprint = fp))
                        }
                    },
                    onNewMission = {
                        newMenuOpen = false
                        activeComputer?.fingerprint?.let { fp ->
                            router.openCreateSheet(CreateSheetDraft.NewMission(hostFingerprint = fp))
                        }
                    },
                    onNewTerminal = {
                        newMenuOpen = false
                        activeComputer?.fingerprint?.let { fp ->
                            router.openCreateSheet(CreateSheetDraft.NewTerminal(hostFingerprint = fp))
                        }
                    },
                    onNewProject = {
                        newMenuOpen = false
                        activeComputer?.fingerprint?.let { fp ->
                            router.openCreateSheet(CreateSheetDraft.NewProject(hostFingerprint = fp))
                        }
                    },
                    onScanQr = {
                        newMenuOpen = false
                        router.navigate(Destination.QrScanner())
                    },
                )

                val contentBottomPad = 92.dp
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (showLoading) 0.dp else 6.dp,
                        bottom = contentBottomPad,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showLoading) {
                        item(key = "loading_sessions") { SessionsLoadingList() }
                        return@LazyColumn
                    }
                    if (navState.deepLinkError != null) {
                        item(key = "deeplink_err") {
                            RunnerStatusBanner(
                                title = "Pairing link error",
                                body = navState.deepLinkError,
                                tone = BannerTone.Danger,
                                icon = RunnerIcons.AlertTriangle,
                                secondaryActionLabel = "Dismiss",
                                onSecondaryAction = { router.clearDeepLinkError() },
                            )
                        }
                    }

                    if (actionFeedback != null) {
                        item(key = "action_feedback") {
                            RunnerStatusBanner(
                                title = "Action failed",
                                body = actionFeedback!!,
                                tone = BannerTone.Warning,
                                icon = RunnerIcons.AlertTriangle,
                                secondaryActionLabel = "Dismiss",
                                onSecondaryAction = { actionFeedback = null },
                            )
                        }
                    }

                    // Active host connection / local network permission / revoked banners (1E parity).
                    if (activeComputer != null) {
                        if (!hasLanGrant && LocalNetworkPermission.isLanEnabledFor(activeComputer)) {
                            item(key = "lan_perm_banner") {
                                val settingsFallback = askedLanPermission && !LocalNetworkPermission.shouldShowRationale(context)
                                val hasFallback = LocalNetworkPermission.hasNonLanFallback(activeComputer, isSignedIn)
                                RunnerStatusBanner(
                                    title = "Local network permission needed for LAN",
                                    body = if (hasFallback) {
                                        "Grant Local network permission to connect to ${activeComputer.name} over LAN. Tailscale and Relay routes remain usable."
                                    } else {
                                        "Grant Local network permission on Android so Runner can connect to ${activeComputer.name} over LAN."
                                    },
                                    tone = BannerTone.Warning,
                                    icon = RunnerIcons.WifiOff,
                                    primaryActionLabel = if (settingsFallback) "Open app settings" else "Allow local network",
                                    onPrimaryAction = {
                                        if (settingsFallback) {
                                            LocalNetworkPermission.openAppSettings(context)
                                        } else {
                                            lanPermissionLauncher.launch(LocalNetworkPermission.PERMISSION)
                                        }
                                    },
                                    secondaryActionLabel = "Edit routes",
                                    onSecondaryAction = {
                                        router.navigate(Destination.ComputerDetail(activeComputer.fingerprint))
                                    },
                                )
                            }
                        }

                        item(key = "conn_banner") {
                            HostConnectionBanner(
                                computer = activeComputer,
                                state = connectionState,
                                overviewUnavailable = sessionsView && overview == null && overviewLoadFailed,
                                isSignedIn = isSignedIn,
                                hideLanPermissionError = !hasLanGrant && LocalNetworkPermission.isLanEnabledFor(activeComputer),
                                onRepairQr = {
                                    router.navigate(Destination.QrScanner(expectedFingerprint = activeComputer.fingerprint))
                                },
                                onRepairPin = {
                                    val relayId = activeComputer.relayHostId
                                    if (relayId != null) {
                                        router.navigate(
                                            Destination.PairWithPin(
                                                fingerprint = activeComputer.fingerprint,
                                                relayHostId = relayId,
                                                computerName = activeComputer.name,
                                            ),
                                        )
                                    }
                                },
                                onRetry = {
                                    if (connectionState is HostConnectionState.Connected) {
                                        scope.launch { activeStore?.refreshOverview() }
                                    } else {
                                        hosts.requestOpenHost(activeComputer.fingerprint)
                                    }
                                },
                                onEditRoutes = {
                                    router.navigate(Destination.ComputerDetail(activeComputer.fingerprint))
                                },
                                onSignIn = { router.navigate(Destination.HubSignIn) },
                            )
                        }
                    }

                    when (navState.sessionsView) {
                        SessionsView.Projects -> {
                            val ov = overview
                            if (ov != null) {
                                val proj = SessionsProjector.projectProjects(ov, navState.collapsedProjects)
                                if (proj.pinned.isNotEmpty()) {
                                    item(key = "hdr_pinned") {
                                        SectionHeaderRow(title = "PINNED")
                                    }
                                    items(proj.pinned, key = { "pin_${it.key}" }) { row ->
                                        SessionRowBlock(
                                            item = row,
                                            showProjectSubtitle = true,
                                            expandedRollups = navState.expandedRollups,
                                            onToggleRollup = { router.toggleRollupExpanded(it) },
                                            onOpenTab = { tab ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                val sid = tab.primarySessionId ?: return@SessionRowBlock
                                                router.navigate(Destination.Terminal(fp, sid, tab.tabId))
                                            },
                                            onOpenMission = { mission ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                router.navigate(Destination.Mission(fp, mission.id))
                                            },
                                            onLongPress = { contextTarget = it },
                                        )
                                    }
                                }

                                if (proj.projects.isNotEmpty()) {
                                    item(key = "hdr_projects") {
                                        SectionHeaderRow(title = "PROJECTS")
                                    }
                                    for (group in proj.projects) {
                                        item(key = "proj_hdr_${group.id}") {
                                            ProjectHeaderRow(
                                                group = group,
                                                onToggle = { router.toggleProjectCollapsed(group.id) },
                                            )
                                        }
                                        if (!group.collapsed) {
                                            items(group.items, key = { "proj_${group.id}_${it.key}" }) { row ->
                                                Box(modifier = Modifier.padding(start = 12.dp)) {
                                                    SessionRowBlock(
                                                        item = row,
                                                        showProjectSubtitle = false,
                                                        expandedRollups = navState.expandedRollups,
                                                        onToggleRollup = { router.toggleRollupExpanded(it) },
                                                        onOpenTab = { tab ->
                                                            val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                            val sid = tab.primarySessionId ?: return@SessionRowBlock
                                                            router.navigate(Destination.Terminal(fp, sid, tab.tabId))
                                                        },
                                                        onOpenMission = { mission ->
                                                            val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                            router.navigate(Destination.Mission(fp, mission.id))
                                                        },
                                                        onLongPress = { contextTarget = it },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (proj.recents.isNotEmpty()) {
                                    item(key = "hdr_recents") {
                                        SectionHeaderRow(title = "RECENTS", count = proj.recents.size)
                                    }
                                    items(proj.recents, key = { "recent_${it.key}" }) { row ->
                                        SessionRowBlock(
                                            item = row,
                                            showProjectSubtitle = false,
                                            expandedRollups = navState.expandedRollups,
                                            onToggleRollup = { router.toggleRollupExpanded(it) },
                                            onOpenTab = { tab ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                val sid = tab.primarySessionId ?: return@SessionRowBlock
                                                router.navigate(Destination.Terminal(fp, sid, tab.tabId))
                                            },
                                            onOpenMission = { mission ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                router.navigate(Destination.Mission(fp, mission.id))
                                            },
                                            onLongPress = { contextTarget = it },
                                        )
                                    }
                                }

                                if (proj.pinned.isEmpty() && proj.projects.isEmpty() && proj.recents.isEmpty()) {
                                    item(key = "empty_ov") {
                                        EmptyOverviewCard(
                                            onNewChat = {
                                                activeComputer?.fingerprint?.let { fp ->
                                                    router.openCreateSheet(CreateSheetDraft.NewChat(hostFingerprint = fp))
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        SessionsView.Active -> {
                            val ov = overview
                            if (ov != null) {
                                val activeProj = SessionsProjector.projectActive(ov)
                                if (activeProj.pinned.isNotEmpty()) {
                                    item(key = "hdr_active_pinned") {
                                        SectionHeaderRow(title = "PINNED")
                                    }
                                    items(activeProj.pinned, key = { "act_pin_${it.key}" }) { row ->
                                        SessionRowBlock(
                                            item = row,
                                            showProjectSubtitle = true,
                                            expandedRollups = navState.expandedRollups,
                                            onToggleRollup = { router.toggleRollupExpanded(it) },
                                            onOpenTab = { tab ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                val sid = tab.primarySessionId ?: return@SessionRowBlock
                                                router.navigate(Destination.Terminal(fp, sid, tab.tabId))
                                            },
                                            onOpenMission = { mission ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                router.navigate(Destination.Mission(fp, mission.id))
                                            },
                                            onLongPress = { contextTarget = it },
                                        )
                                    }
                                }
                                if (activeProj.active.isNotEmpty()) {
                                    item(key = "hdr_active") {
                                        SectionHeaderRow(title = "ACTIVE", count = activeProj.active.size)
                                    }
                                    items(activeProj.active, key = { "act_${it.key}" }) { row ->
                                        SessionRowBlock(
                                            item = row,
                                            showProjectSubtitle = true,
                                            expandedRollups = navState.expandedRollups,
                                            onToggleRollup = { router.toggleRollupExpanded(it) },
                                            onOpenTab = { tab ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                val sid = tab.primarySessionId ?: return@SessionRowBlock
                                                router.navigate(Destination.Terminal(fp, sid, tab.tabId))
                                            },
                                            onOpenMission = { mission ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                router.navigate(Destination.Mission(fp, mission.id))
                                            },
                                            onLongPress = { contextTarget = it },
                                        )
                                    }
                                }
                                if (activeProj.terminals.isNotEmpty()) {
                                    item(key = "hdr_terminals") {
                                        SectionHeaderRow(title = "TERMINALS", count = activeProj.terminals.size)
                                    }
                                    items(activeProj.terminals, key = { "term_${it.key}" }) { row ->
                                        SessionRowBlock(
                                            item = row,
                                            showProjectSubtitle = true,
                                            expandedRollups = navState.expandedRollups,
                                            onToggleRollup = { router.toggleRollupExpanded(it) },
                                            onOpenTab = { tab ->
                                                val fp = activeComputer?.fingerprint ?: return@SessionRowBlock
                                                val sid = tab.primarySessionId ?: return@SessionRowBlock
                                                router.navigate(Destination.Terminal(fp, sid, tab.tabId))
                                            },
                                            onOpenMission = { },
                                            onLongPress = { contextTarget = it },
                                        )
                                    }
                                }
                                if (activeProj.pinned.isEmpty() && activeProj.active.isEmpty() && activeProj.terminals.isEmpty()) {
                                    item(key = "empty_active") {
                                        Text(
                                            text = "No active sessions on ${activeComputer?.name ?: "this computer"}.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.fg2,
                                            modifier = Modifier.padding(vertical = 28.dp, horizontal = 8.dp),
                                        )
                                    }
                                }
                            }
                        }

                        SessionsView.Crews -> {
                            item(key = "crews_filter") {
                                InlineFilterBox(
                                    placeholder = "Filter crews…",
                                    query = navState.teamFilterQuery,
                                    onQueryChange = { router.setTeamFilterQuery(it) },
                                    onFocusChanged = { teamFilterFocused = it },
                                )
                            }
                            val crews = SessionsProjector.projectCrews(catalog, navState.teamFilterQuery)
                            if (crews.isEmpty()) {
                                item(key = "empty_crews") {
                                    Text(
                                        text = if (catalog == null) "Loading crews…" else "No matching crews.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.fg2,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            } else {
                                items(crews, key = { it.id }) { crew ->
                                    CrewRow(
                                        crew = crew,
                                        onClick = {
                                            activeComputer?.fingerprint?.let { fp ->
                                                router.openCreateSheet(
                                                    CreateSheetDraft.NewMission(hostFingerprint = fp, crewId = crew.id),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        SessionsView.Roles -> {
                            item(key = "roles_filter") {
                                InlineFilterBox(
                                    placeholder = "Filter roles…",
                                    query = navState.teamFilterQuery,
                                    onQueryChange = { router.setTeamFilterQuery(it) },
                                    onFocusChanged = { teamFilterFocused = it },
                                )
                            }
                            val roles = SessionsProjector.projectRoles(catalog, navState.teamFilterQuery)
                            if (roles.isEmpty()) {
                                item(key = "empty_roles") {
                                    Text(
                                        text = if (catalog == null) "Loading roles…" else "No matching roles.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.fg2,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            } else {
                                items(roles, key = { it.id }) { role ->
                                    RoleRow(
                                        role = role,
                                        onClick = {
                                            activeComputer?.fingerprint?.let { fp ->
                                                router.openCreateSheet(
                                                    CreateSheetDraft.NewChat(hostFingerprint = fp, roleId = role.id),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating bottom controls — hidden during search/filter input and on pushed screens.
        if (!navState.searchActive && !teamFilterFocused) {
            FloatingSessionsBottomBar(
                activeComputer = activeComputer,
                computerName = sessions.sessionsComputerName,
                loading = sessions.isLoadingSessions,
                connectionState = connectionState,
                showUpdateDot = showUpdateDot,
                onOpenHostSwitcher = {
                    if (activeComputer == null) {
                        router.navigate(Destination.QrScanner())
                    } else {
                        hosts.requestProbeStandbyHosts()
                        hostSwitcherOpen = true
                    }
                },
                onOpenSettings = { router.navigate(Destination.SettingsIndex) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }

    if (hostSwitcherOpen && activeComputer != null) {
        HostSwitcherSheet(
            computers = computers,
            openHostFingerprint = openHostFp,
            activeConnectionState = connectionState,
            onDismiss = { hostSwitcherOpen = false },
            onSelectComputer = { fp ->
                hostSwitcherOpen = false
                router.clearCreateSheetIfNotOwnedBy(fp)
                hosts.requestOpenHost(fp)
            },
            onOpenRoutesAndPairing = {
                hostSwitcherOpen = false
                router.navigate(Destination.Computers)
            },
            onScanQr = {
                hostSwitcherOpen = false
                router.navigate(Destination.QrScanner())
            },
        )
    }

    val activeDraft = navState.activeCreateSheet
    if (activeDraft != null &&
        activeStore != null &&
        activeComputer != null &&
        activeDraft.hostFingerprint == activeComputer.fingerprint
    ) {
        val draftHostFp = activeDraft.hostFingerprint
        val draftStore = hosts.hostStoreFor(draftHostFp)
        when (activeDraft) {
            is CreateSheetDraft.NewChat -> NewChatSheet(
                hostName = activeComputer.name,
                hostStore = draftStore,
                catalog = catalog,
                overview = overview,
                draft = activeDraft,
                onUpdateDraft = { updated -> router.updateCreateSheet { updated } },
                onDismiss = { router.closeCreateSheet() },
                onCreated = { sessionId ->
                    router.closeCreateSheet()
                    scope.launch { draftStore.refreshOverview() }
                    router.navigate(Destination.Terminal(draftHostFp, sessionId, null))
                },
            )
            is CreateSheetDraft.NewMission -> NewMissionSheet(
                hostName = activeComputer.name,
                hostStore = draftStore,
                catalog = catalog,
                overview = overview,
                draft = activeDraft,
                onUpdateDraft = { updated -> router.updateCreateSheet { updated } },
                onDismiss = { router.closeCreateSheet() },
                onCreated = { missionId ->
                    router.closeCreateSheet()
                    scope.launch { draftStore.refreshOverview() }
                    router.navigate(Destination.Mission(draftHostFp, missionId))
                },
            )
            is CreateSheetDraft.NewTerminal -> NewTerminalSheet(
                hostName = activeComputer.name,
                hostStore = draftStore,
                catalog = catalog,
                overview = overview,
                draft = activeDraft,
                onUpdateDraft = { updated -> router.updateCreateSheet { updated } },
                onDismiss = { router.closeCreateSheet() },
                onCreated = { sessionId ->
                    router.closeCreateSheet()
                    scope.launch { draftStore.refreshOverview() }
                    router.navigate(Destination.Terminal(draftHostFp, sessionId, null))
                },
            )
            is CreateSheetDraft.NewProject -> NewProjectSheet(
                hostName = activeComputer.name,
                hostStore = draftStore,
                catalog = catalog,
                draft = activeDraft,
                onUpdateDraft = { updated -> router.updateCreateSheet { updated } },
                onDismiss = { router.closeCreateSheet() },
                onCreated = {
                    router.closeCreateSheet()
                    scope.launch {
                        draftStore.refreshOverview()
                        draftStore.refreshCatalog()
                    }
                },
            )
        }
    }

    val targetForActions = contextTarget
    if (targetForActions != null && activeStore != null) {
        SessionContextActionsSheet(
            item = targetForActions,
            onDismiss = { contextTarget = null },
            onRename = {
                contextTarget = null
                renameTarget = targetForActions
            },
            onTogglePin = {
                contextTarget = null
                scope.launch {
                    val res = activeStore.pinTarget(targetForActions.actionTarget, !targetForActions.pinned)
                    res.onFailure { actionFeedback = it.message ?: "Failed to update pin." }
                    res.onSuccess { activeStore.refreshOverview() }
                }
            },
            onStopOrResume = {
                contextTarget = null
                scope.launch {
                    val shouldResume = targetForActions.isStoppedForAction
                    val res = when (targetForActions) {
                        is SessionListItem.TabRow -> {
                            val sid = targetForActions.primarySessionId
                            if (sid == null) Result.failure(IllegalStateException("Session ID unavailable."))
                            else if (shouldResume) activeStore.resumeSession(sid)
                            else activeStore.stopSession(sid)
                        }
                        is SessionListItem.MissionRow -> {
                            if (shouldResume) {
                                activeStore.resumeMission(targetForActions.mission.id).map { }
                            } else {
                                activeStore.stopMission(targetForActions.mission.id)
                            }
                        }
                    }
                    res.onFailure { actionFeedback = it.message ?: "Failed to update session state." }
                    res.onSuccess { activeStore.refreshOverview() }
                }
            },
            onArchive = {
                contextTarget = null
                scope.launch {
                    val res = activeStore.archiveTarget(targetForActions.actionTarget)
                    res.onFailure { actionFeedback = it.message ?: "Failed to archive." }
                    res.onSuccess { activeStore.refreshOverview() }
                }
            },
        )
    }

    val targetForRename = renameTarget
    if (targetForRename != null && activeStore != null) {
        var newName by remember(targetForRename.key) { mutableStateOf(targetForRename.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = colors.panel,
            titleContentColor = colors.fg,
            textContentColor = colors.fg2,
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newName.trim().isNotEmpty(),
                    onClick = {
                        val trimmed = newName.trim()
                        renameTarget = null
                        scope.launch {
                            val res = activeStore.renameTarget(targetForRename.actionTarget, trimmed)
                            res.onFailure { actionFeedback = it.message ?: "Failed to rename." }
                            res.onSuccess { activeStore.refreshOverview() }
                        }
                    },
                ) {
                    Text("Save", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = colors.fg2)
                }
            },
        )
    }
}

@Composable
private fun UnpairedTopBar(onScanQr: () -> Unit) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.accentTint)
                .border(1.dp, colors.accentBorder, CircleShape)
                .clickable(onClick = onScanQr),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = RunnerIcons.Plus,
                contentDescription = "Pair computer",
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun UnpairedGuideContent(
    directoryUnavailable: Boolean,
    onRetryDirectory: () -> Unit,
    deepLinkError: String?,
    onDismissError: () -> Unit,
    onScanQr: () -> Unit,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 100.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (deepLinkError != null) {
            item {
                RunnerStatusBanner(
                    title = "Pairing link error",
                    body = deepLinkError,
                    tone = BannerTone.Danger,
                    icon = RunnerIcons.AlertTriangle,
                    secondaryActionLabel = "Dismiss",
                    onSecondaryAction = onDismissError,
                )
            }
        }
        if (directoryUnavailable) {
            item {
                RunnerStatusBanner(
                    title = "Computer directory unavailable",
                    body = "Check your connection and try again.",
                    tone = BannerTone.Warning,
                    icon = RunnerIcons.WifiOff,
                    primaryActionLabel = "Retry",
                    onPrimaryAction = onRetryDirectory,
                )
            }
            return@LazyColumn
        }
        item {
            Spacer(modifier = Modifier.height(24.dp))
            Icon(
                imageVector = RunnerIcons.Monitor,
                contentDescription = null,
                tint = colors.fg2,
                modifier = Modifier.size(42.dp),
            )
        }
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "No computers paired",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.fg,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Pair a computer to see its sessions here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.fg2,
                    textAlign = TextAlign.Center,
                )
            }
        }
        item {
            RunnerCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    GuideStepRow(
                        step = "1",
                        title = "Open pairing on your computer",
                        description = "In Runner, open Settings → Remote access. Turn on Local network or Tailscale, then click Pair a device.",
                    )
                    GuideStepRow(
                        step = "2",
                        title = "Pair this phone",
                        description = "Scan the QR code or paste the pairing link from your computer.",
                    )
                }
            }
        }
        item {
            RunnerPrimaryButton(
                text = "Scan QR code or paste link",
                icon = RunnerIcons.QrCode,
                onClick = onScanQr,
            )
        }
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clickable(onClick = onSignIn)
                    .padding(vertical = 4.dp, horizontal = 12.dp),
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

@Composable
private fun GuideStepRow(
    step: String,
    title: String,
    description: String,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(colors.raised),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = step,
                style = MaterialTheme.typography.labelMedium,
                color = colors.fg2,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.fg,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg2,
            )
        }
    }
}

@Composable
private fun SessionsRootTopBar(
    currentView: SessionsView,
    loading: Boolean,
    crewsCount: Int,
    rolesCount: Int,
    viewMenuOpen: Boolean,
    onToggleViewMenu: () -> Unit,
    onDismissViewMenu: () -> Unit,
    onSelectView: (SessionsView) -> Unit,
    showSearchButton: Boolean,
    onOpenSearch: () -> Unit,
    newMenuOpen: Boolean,
    onToggleNewMenu: () -> Unit,
    onDismissNewMenu: () -> Unit,
    hostConnected: Boolean,
    onNewChat: () -> Unit,
    onNewMission: () -> Unit,
    onNewTerminal: () -> Unit,
    onNewProject: () -> Unit,
    onScanQr: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val viewIcon = when (currentView) {
        SessionsView.Projects -> RunnerIcons.Folder
        SessionsView.Active -> RunnerIcons.Activity
        SessionsView.Crews -> RunnerIcons.Users
        SessionsView.Roles -> RunnerIcons.User
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (loading) 0.55f else 1f)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Row(
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.panel)
                    .border(1.dp, colors.lineStrong, RoundedCornerShape(20.dp))
                    .clickable(enabled = !loading, onClick = onToggleViewMenu)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = viewIcon,
                    contentDescription = null,
                    tint = if (currentView == SessionsView.Projects) colors.fg2 else colors.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = currentView.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.fg,
                )
                Icon(
                    imageVector = RunnerIcons.ChevronDown,
                    contentDescription = "Switch view",
                    tint = colors.fg2,
                    modifier = Modifier.size(14.dp),
                )
            }

            DropdownMenu(
                expanded = viewMenuOpen,
                onDismissRequest = onDismissViewMenu,
                containerColor = colors.panel,
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(
                    text = "VIEWS",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.fg3,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                ViewMenuItem(
                    label = "Projects",
                    icon = RunnerIcons.Folder,
                    selected = currentView == SessionsView.Projects,
                    count = null,
                    onClick = { onSelectView(SessionsView.Projects) },
                )
                ViewMenuItem(
                    label = "Active",
                    icon = RunnerIcons.Activity,
                    selected = currentView == SessionsView.Active,
                    count = null,
                    onClick = { onSelectView(SessionsView.Active) },
                )
                HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = "TEAM",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.fg3,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                ViewMenuItem(
                    label = "Crews",
                    icon = RunnerIcons.Users,
                    selected = currentView == SessionsView.Crews,
                    count = crewsCount.takeIf { it > 0 },
                    onClick = { onSelectView(SessionsView.Crews) },
                )
                ViewMenuItem(
                    label = "Roles",
                    icon = RunnerIcons.User,
                    selected = currentView == SessionsView.Roles,
                    count = rolesCount.takeIf { it > 0 },
                    onClick = { onSelectView(SessionsView.Roles) },
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showSearchButton) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.panel)
                        .border(1.dp, colors.lineStrong, CircleShape)
                        .clickable(enabled = !loading, onClick = onOpenSearch),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RunnerIcons.Search,
                        contentDescription = "Search",
                        tint = colors.fg,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Box {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.accentTint)
                        .border(1.dp, colors.accentBorder, CircleShape)
                        .clickable(enabled = !loading, onClick = onToggleNewMenu),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RunnerIcons.Plus,
                        contentDescription = "New",
                        tint = colors.accent,
                        modifier = Modifier.size(19.dp),
                    )
                }

                DropdownMenu(
                    expanded = newMenuOpen,
                    onDismissRequest = onDismissNewMenu,
                    containerColor = colors.panel,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    DropdownMenuItem(
                        enabled = hostConnected,
                        leadingIcon = {
                            Icon(RunnerIcons.MessageSquarePlus, null, tint = colors.fg2, modifier = Modifier.size(18.dp))
                        },
                        text = { Text("New chat", color = if (hostConnected) colors.fg else colors.fg3) },
                        onClick = onNewChat,
                    )
                    DropdownMenuItem(
                        enabled = hostConnected,
                        leadingIcon = {
                            Icon(RunnerIcons.Users, null, tint = colors.fg2, modifier = Modifier.size(18.dp))
                        },
                        text = { Text("New mission", color = if (hostConnected) colors.fg else colors.fg3) },
                        onClick = onNewMission,
                    )
                    DropdownMenuItem(
                        enabled = hostConnected,
                        leadingIcon = {
                            Icon(RunnerIcons.Terminal, null, tint = colors.fg2, modifier = Modifier.size(18.dp))
                        },
                        text = { Text("New terminal", color = if (hostConnected) colors.fg else colors.fg3) },
                        onClick = onNewTerminal,
                    )
                    HorizontalDivider(color = colors.line)
                    DropdownMenuItem(
                        enabled = hostConnected,
                        leadingIcon = {
                            Icon(RunnerIcons.FolderPlus, null, tint = colors.fg2, modifier = Modifier.size(18.dp))
                        },
                        text = { Text("New project…", color = if (hostConnected) colors.fg else colors.fg3) },
                        onClick = onNewProject,
                    )
                    HorizontalDivider(color = colors.line)
                    Text(
                        text = "COMPUTERS",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.fg3,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(RunnerIcons.QrCode, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        },
                        text = {
                            Column {
                                Text(
                                    text = "Scan QR code…",
                                    color = colors.accent,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Pair a computer or add routes",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.fg2,
                                )
                            }
                        },
                        onClick = onScanQr,
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewMenuItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    count: Int?,
    onClick: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    DropdownMenuItem(
        modifier = Modifier
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.raised else colors.panel),
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) colors.accent else colors.fg2,
                modifier = Modifier.size(18.dp),
            )
        },
        text = {
            Text(
                text = label,
                color = colors.fg,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        },
        trailingIcon = {
            if (selected) {
                Icon(RunnerIcons.Check, null, tint = colors.accent, modifier = Modifier.size(16.dp))
            } else if (count != null) {
                Text(count.toString(), style = MaterialTheme.typography.bodySmall, color = colors.fg3)
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun SearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.panel)
                .border(1.5.dp, colors.accent, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = RunnerIcons.Search,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(17.dp),
            )
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search sessions, missions, projects…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.fg3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.fg),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    imageVector = RunnerIcons.Close,
                    contentDescription = "Clear search",
                    tint = colors.fg2,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { onQueryChange("") },
                )
            }
        }
        Text(
            text = "Cancel",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = colors.accent,
            modifier = Modifier
                .clickable(onClick = onCancel)
                .padding(vertical = 6.dp, horizontal = 4.dp),
        )
    }
}

@Composable
private fun SearchResultsList(
    hostName: String,
    overview: Overview?,
    query: String,
    onOpenSession: (SessionListItem.TabRow) -> Unit,
    onOpenMission: (MissionItem) -> Unit,
    onJumpToProject: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    if (overview == null) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("Connect to search sessions.", color = colors.fg2)
        }
        return
    }
    val projection = remember(overview, query) { SessionsProjector.projectSearch(overview, query) }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "search_hdr") {
            SectionHeaderRow(title = "ON ${hostName.uppercase()}", count = projection.totalCount)
        }
        items(projection.results, key = { item ->
            when (item) {
                is SearchResultItem.SessionMatch -> "sm_${item.item.key}"
                is SearchResultItem.ProjectMatch -> "pm_${item.projectId}"
            }
        }) { match ->
            when (match) {
                is SearchResultItem.SessionMatch -> SessionRowBlock(
                    item = match.item,
                    showProjectSubtitle = true,
                    expandedRollups = emptySet(),
                    onToggleRollup = {},
                    onOpenTab = onOpenSession,
                    onOpenMission = onOpenMission,
                    onLongPress = {},
                )
                is SearchResultItem.ProjectMatch -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onJumpToProject(match.projectId) }
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = RunnerIcons.Folder,
                        contentDescription = null,
                        tint = colors.fg2,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = match.name,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.fg,
                        )
                        Text(
                            text = "Open in Projects",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fg3,
                        )
                    }
                    Icon(
                        imageVector = RunnerIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.fg3,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineFilterBox(
    placeholder: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.panel)
            .border(1.dp, colors.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(RunnerIcons.Search, null, tint = colors.fg3, modifier = Modifier.size(16.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = colors.fg3)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.fg),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChanged(it.isFocused) },
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                imageVector = RunnerIcons.Close,
                contentDescription = "Clear filter",
                tint = colors.fg2,
                modifier = Modifier
                    .size(15.dp)
                    .clickable { onQueryChange("") },
            )
        }
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    count: Int? = null,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp, start = 2.dp, end = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = colors.fg3,
        )
        if (count != null) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = colors.fg3,
            )
        }
    }
}

@Composable
private fun ProjectHeaderRow(
    group: ProjectGroup,
    onToggle: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (group.collapsed) RunnerIcons.ChevronRight else RunnerIcons.ChevronDown,
            contentDescription = if (group.collapsed) "Expand project" else "Collapse project",
            tint = colors.fg3,
            modifier = Modifier.size(14.dp),
        )
        Icon(
            imageVector = RunnerIcons.Folder,
            contentDescription = null,
            tint = colors.fg2,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = group.name,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (group.collapsed) {
            if (group.summaryStatus != null) {
                StatusGlyph(status = group.summaryStatus, unread = false, size = 16.dp)
            } else if (group.totalCount > 0) {
                Text(
                    text = group.totalCount.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg3,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRowBlock(
    item: SessionListItem,
    showProjectSubtitle: Boolean,
    expandedRollups: Set<String>,
    onToggleRollup: (String) -> Unit,
    onOpenTab: (SessionListItem.TabRow) -> Unit,
    onOpenMission: (MissionItem) -> Unit,
    onLongPress: (SessionListItem) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = {
                        when (item) {
                            is SessionListItem.TabRow -> onOpenTab(item)
                            is SessionListItem.MissionRow -> onOpenMission(item.mission)
                        }
                    },
                    onLongClick = { onLongPress(item) },
                )
                .padding(horizontal = 6.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (item) {
                is SessionListItem.TabRow -> {
                    val stopped = item.status.effective() == Status.Stopped
                    when {
                        !item.roleHandle.isNullOrBlank() -> RoleAvatar(
                            seed = item.roleHandle,
                            size = 22.dp,
                            stopped = stopped,
                        )
                        item.kind.effective() == SessionKind.Shell -> RuntimeMark(
                            runtime = "shell",
                            size = 18.dp,
                            stopped = stopped,
                        )
                        else -> RuntimeMark(
                            runtime = item.runtime,
                            size = 20.dp,
                            stopped = stopped,
                        )
                    }
                }
                is SessionListItem.MissionRow -> Icon(
                    imageVector = RunnerIcons.Flag,
                    contentDescription = "Mission",
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (item.status.effective() == Status.Stopped) colors.fg2 else colors.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildSubtitle(
                    projectName = if (showProjectSubtitle) item.projectName else null,
                    branch = item.branch,
                )
                if (subtitle != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        Icon(
                            imageVector = if (item.branch != null) RunnerIcons.GitBranch else RunnerIcons.Folder,
                            contentDescription = null,
                            tint = colors.fg3,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fg3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (item is SessionListItem.TabRow && item.rollup != null) {
                val expanded = item.key in expandedRollups
                RollupPill(
                    rollup = item.rollup,
                    expanded = expanded,
                    onClick = { onToggleRollup(item.key) },
                )
            }

            StatusGlyph(
                status = item.status,
                unread = item.unread,
                size = 18.dp,
            )
        }

        if (item is SessionListItem.TabRow && item.linkedMissions.isNotEmpty() && item.key in expandedRollups) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, top = 2.dp, bottom = 4.dp)
                    .border(
                        width = 0.dp,
                        color = androidx.compose.ui.graphics.Color.Transparent,
                    ),
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .width(1.5.dp)
                            .height((item.linkedMissions.size * 52).dp)
                            .background(colors.lineStrong),
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (mission in item.linkedMissions) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .combinedClickable(
                                        onClick = { onOpenMission(mission) },
                                        onLongClick = { onLongPress(SessionListItem.MissionRow(mission)) },
                                    )
                                    .padding(horizontal = 6.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.Flag,
                                    contentDescription = "Linked mission",
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mission.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!mission.branch.isNullOrBlank()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = RunnerIcons.GitBranch,
                                                contentDescription = null,
                                                tint = colors.fg3,
                                                modifier = Modifier.size(11.dp),
                                            )
                                            Text(
                                                text = mission.branch,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.fg3,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                StatusGlyph(
                                    status = mission.status,
                                    unread = mission.unread,
                                    size = 16.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RollupPill(
    rollup: MissionRollup,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val (bg, border, content) = when (rollup.tone) {
        RollupTone.NeedsYou -> Triple(colors.warnTint, colors.warnBorder, colors.warn)
        RollupTone.Working -> Triple(colors.raised, colors.lineStrong, colors.fg2)
        RollupTone.Neutral -> Triple(colors.bg, colors.line, colors.fg2)
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when (rollup.tone) {
            RollupTone.NeedsYou -> Icon(RunnerIcons.AlertTriangle, null, tint = content, modifier = Modifier.size(12.dp))
            RollupTone.Working -> StatusGlyph(status = Status.Working, unread = false, size = 12.dp)
            RollupTone.Neutral -> Icon(RunnerIcons.Flag, null, tint = content, modifier = Modifier.size(12.dp))
        }
        Text(
            text = rollup.count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = content,
        )
        Icon(
            imageVector = if (expanded) RunnerIcons.ChevronDown else RunnerIcons.ChevronRight,
            contentDescription = if (expanded) "Collapse linked missions" else "Expand linked missions",
            tint = content,
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
private fun CrewRow(
    crew: CatalogCrew,
    onClick: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CrewAvatarGrid(
            seeds = crew.slots.map { it.handle.ifBlank { it.role } },
            size = 40.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = crew.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.fg,
            )
            Text(
                text = crew.slots.joinToString(" · ") { it.handle.ifBlank { it.role } },
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(RunnerIcons.ChevronRight, null, tint = colors.fg3, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun RoleRow(
    role: CatalogRole,
    onClick: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val meta = listOfNotNull(
        role.runtime.replaceFirstChar { it.uppercase() }.takeIf { it.isNotBlank() },
        role.model?.takeIf { it.isNotBlank() },
        role.effort?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RoleAvatar(seed = role.handle.ifBlank { role.name }, size = 36.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = role.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.fg,
            )
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(RunnerIcons.ChevronRight, null, tint = colors.fg3, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun HostConnectionBanner(
    computer: Computer,
    state: HostConnectionState,
    overviewUnavailable: Boolean,
    isSignedIn: Boolean,
    hideLanPermissionError: Boolean,
    onRepairQr: () -> Unit,
    onRepairPin: () -> Unit,
    onRetry: () -> Unit,
    onEditRoutes: () -> Unit,
    onSignIn: () -> Unit,
) {
    when {
        computer.isTurnedOff -> {
            RunnerStatusBanner(
                title = "Connections turned off for ${computer.name}",
                body = "Outgoing connections are turned off. Enable a route in Computers settings to reconnect.",
                tone = BannerTone.Warning,
                icon = RunnerIcons.PowerOff,
                primaryActionLabel = "Manage routes",
                onPrimaryAction = onEditRoutes,
            )
        }
        state is HostConnectionState.Revoked -> {
            RunnerStatusBanner(
                title = "Access revoked on ${computer.name}",
                body = "This phone was removed in Runner → Remote access. Re-pair in place to reconnect without losing saved LAN/Tailscale routes.",
                tone = BannerTone.Warning,
                icon = RunnerIcons.ShieldAlert,
                primaryActionLabel = "Re-pair with QR or link",
                onPrimaryAction = onRepairQr,
                secondaryActionLabel = if (isSignedIn && computer.relayHostId != null) "Re-pair with PIN" else null,
                onSecondaryAction = if (isSignedIn && computer.relayHostId != null) onRepairPin else null,
            )
        }
        state is HostConnectionState.RelaySignedOut -> {
            RunnerStatusBanner(
                title = "Runner Hub session expired",
                body = "Sign in again to reconnect over Runner relay, or enable a direct LAN/Tailscale route.",
                tone = BannerTone.Warning,
                icon = RunnerIcons.Cloud,
                primaryActionLabel = "Sign in",
                onPrimaryAction = onSignIn,
                secondaryActionLabel = "Edit routes",
                onSecondaryAction = onEditRoutes,
            )
        }
        state is HostConnectionState.Error &&
            !(hideLanPermissionError && state.message == com.wycstudios.runner.android.stores.LOCAL_NETWORK_PERMISSION_ERROR) -> {
            RunnerStatusBanner(
                title = "Couldn't reach ${computer.name}",
                body = state.message,
                tone = BannerTone.Warning,
                icon = RunnerIcons.WifiOff,
                primaryActionLabel = "Retry",
                onPrimaryAction = onRetry,
                secondaryActionLabel = "Edit routes",
                onSecondaryAction = onEditRoutes,
            )
        }
        state is HostConnectionState.RouteDisabled ||
            computer.availableRoutes.none { it !in computer.routeOverride?.disabled.orEmpty() } -> {
            RunnerStatusBanner(
                title = "Route disabled",
                body = "No enabled routes are available for ${computer.name}. Turn on LAN, Tailscale, or Relay.",
                tone = BannerTone.Warning,
                icon = RunnerIcons.WifiOff,
                primaryActionLabel = "Edit routes",
                onPrimaryAction = onEditRoutes,
            )
        }
        state is HostConnectionState.Disconnected || state is HostConnectionState.Paused -> {
            RunnerStatusBanner(
                title = "${computer.name} is offline",
                body = "Reconnect to update sessions.",
                tone = BannerTone.Warning,
                icon = RunnerIcons.WifiOff,
                primaryActionLabel = "Retry",
                onPrimaryAction = onRetry,
                secondaryActionLabel = "Edit routes",
                onSecondaryAction = onEditRoutes,
            )
        }
        state is HostConnectionState.Connecting -> {
            RunnerStatusBanner(
                title = "Reconnecting to ${computer.name}…",
                body = "Sessions will update when the connection returns.",
                tone = BannerTone.Neutral,
                icon = RunnerIcons.WifiOff,
            )
        }
        state is HostConnectionState.Connected && overviewUnavailable -> {
            RunnerStatusBanner(
                title = "Sessions unavailable",
                body = "Couldn’t load sessions from ${computer.name}.",
                tone = BannerTone.Warning,
                icon = RunnerIcons.AlertTriangle,
                primaryActionLabel = "Retry",
                onPrimaryAction = onRetry,
            )
        }
        else -> Unit
    }
}

@Composable
private fun SessionsLoadingList() {
    val colors = RunnerThemeTokens.colors
    val pulse = if (ValueAnimator.areAnimatorsEnabled()) {
        rememberInfiniteTransition(label = "Sessions").animateFloat(
            initialValue = 1f,
            targetValue = 0.55f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = EaseInOut),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "Loading opacity",
        )
    } else null
    val rowColor = if (colors.isLight) colors.line else colors.raised
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = "Loading sessions" }
            .graphicsLayer { alpha = pulse?.value ?: 1f },
    ) {
        for ((section, widths) in listOf(52 to listOf(150, 212), 70 to listOf(184, 122, 240, 168, 204, 136))) {
            Box(Modifier.height(44.dp).padding(top = 18.dp)) {
                Spacer(Modifier.size(section.dp, 8.dp).background(colors.lineStrong, RoundedCornerShape(4.dp)))
            }
            for (width in widths) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                        Spacer(Modifier.size(16.dp).background(rowColor, RoundedCornerShape(5.dp)))
                    }
                    Spacer(Modifier.size(width.dp, 10.dp).background(rowColor, RoundedCornerShape(5.dp)))
                }
            }
        }
    }
}

@Composable
private fun EmptyOverviewCard(onNewChat: () -> Unit) {
    val colors = RunnerThemeTokens.colors
    RunnerCard(modifier = Modifier.padding(top = 16.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "No sessions yet",
                style = MaterialTheme.typography.titleMedium,
                color = colors.fg,
            )
            Text(
                text = "Start a chat, mission, or terminal on this computer.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg2,
                textAlign = TextAlign.Center,
            )
            RunnerPrimaryButton(
                text = "New chat",
                icon = RunnerIcons.MessageSquarePlus,
                onClick = onNewChat,
            )
        }
    }
}

@Composable
private fun FloatingSessionsBottomBar(
    activeComputer: Computer?,
    computerName: String,
    loading: Boolean,
    connectionState: HostConnectionState,
    showUpdateDot: Boolean,
    onOpenHostSwitcher: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = RunnerThemeTokens.colors
    val connected = connectionState as? HostConnectionState.Connected
    val discovering = loading && activeComputer == null
    val routeSubtitle = when {
        activeComputer == null -> "Pair a computer to start"
        activeComputer.isTurnedOff -> "Turned off"
        connected != null -> {
            val label = when (connected.route) {
                RouteKind.Lan -> "LAN"
                RouteKind.Tailscale -> "Tailscale"
                RouteKind.Relay -> "Relay"
            }
            val rtt = connected.rttMs
            if (rtt != null) "$label · $rtt ms" else label
        }
        loading || connectionState is HostConnectionState.Connecting -> "Connecting…"
        connectionState is HostConnectionState.Revoked -> "Access revoked"
        else -> "Offline"
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .shadow(elevation = if (colors.isLight) 6.dp else 0.dp, shape = RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .background(colors.panel)
                .border(1.dp, colors.lineStrong, RoundedCornerShape(28.dp))
                .clickable(enabled = !discovering, onClick = onOpenHostSwitcher)
                .padding(start = 8.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.raised),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = activeComputer?.let { platformIcon(it.info.platform) } ?: RunnerIcons.Monitor,
                    contentDescription = null,
                    tint = if (activeComputer == null) colors.fg3 else colors.fg2,
                    modifier = Modifier.size(16.dp),
                )
            }
            val typography = MaterialTheme.typography
            val labelHeight = with(LocalDensity.current) {
                typography.titleSmall.lineHeight.toDp() + typography.bodySmall.lineHeight.toDp()
            }
            Column(
                modifier = Modifier.weight(1f, fill = false).heightIn(min = labelHeight),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = computerName,
                    style = if (discovering) typography.titleSmall else typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (activeComputer == null) colors.fg2 else colors.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!discovering) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (activeComputer != null) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        connected != null -> colors.accent
                                        connectionState is HostConnectionState.Revoked -> colors.warn
                                        else -> colors.fg3
                                    },
                                ),
                        )
                    }
                    Text(
                        text = routeSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.fg2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (activeComputer != null) {
                Icon(
                    imageVector = RunnerIcons.ChevronsUpDown,
                    contentDescription = "Switch computer",
                    tint = colors.fg3,
                    modifier = Modifier.size(15.dp),
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Box(modifier = Modifier.size(48.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(elevation = if (colors.isLight) 6.dp else 0.dp, shape = CircleShape)
                    .clip(CircleShape)
                    .background(colors.panel)
                    .border(1.dp, colors.lineStrong, CircleShape)
                    .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RunnerIcons.Settings,
                    contentDescription = if (showUpdateDot) "Settings, update available" else "Settings",
                    tint = colors.fg,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (showUpdateDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-1).dp, y = 1.dp)
                        .size(12.dp)
                        .background(colors.accent, CircleShape)
                        .border(2.5.dp, colors.bg, CircleShape),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionContextActionsSheet(
    item: SessionListItem,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onStopOrResume: () -> Unit,
    onArchive: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val stopped = item.isStoppedForAction
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.panel,
        contentColor = colors.fg,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            ContextActionRow(
                icon = RunnerIcons.Edit,
                label = "Rename",
                onClick = onRename,
            )
            ContextActionRow(
                icon = RunnerIcons.Pin,
                label = if (item.pinned) "Unpin" else "Pin to top",
                onClick = onTogglePin,
            )
            ContextActionRow(
                icon = if (stopped) RunnerIcons.Play else RunnerIcons.StopSquare,
                label = if (stopped) "Resume" else "Stop",
                onClick = onStopOrResume,
            )
            ContextActionRow(
                icon = RunnerIcons.Archive,
                label = "Archive",
                tint = colors.danger,
                onClick = onArchive,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ContextActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color = RunnerThemeTokens.colors.fg,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

private fun buildSubtitle(projectName: String?, branch: String?): String? = when {
    !projectName.isNullOrBlank() && !branch.isNullOrBlank() -> "$projectName › $branch"
    !branch.isNullOrBlank() -> branch
    !projectName.isNullOrBlank() -> projectName
    else -> null
}
