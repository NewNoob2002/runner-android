package com.wycstudios.runner.android.ui.navigation

import com.wycstudios.runner.android.models.PairingLink
import com.wycstudios.runner.android.models.SecretRedactor
import com.wycstudios.runner.android.services.keepalive.NotificationDeepLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

enum class SessionsView(val label: String) {
    Projects("Projects"),
    Active("Active"),
    Crews("Crews"),
    Roles("Roles"),
}

sealed interface CreateSheetDraft {
    val hostFingerprint: String

    data class NewChat(
        override val hostFingerprint: String,
        val runtime: String? = null,
        val roleId: String? = null,
        val model: String? = null,
        val effort: String? = null,
        val projectId: String? = null,
        val folder: String = "",
        val browsingFolders: Boolean = false,
        val initializedFromCatalog: Boolean = false,
    ) : CreateSheetDraft

    data class NewMission(
        override val hostFingerprint: String,
        val crewId: String? = null,
        val title: String = "",
        val goal: String = "",
        val projectId: String? = null,
        val folder: String = "",
        val browsingFolders: Boolean = false,
        val initializedFromCatalog: Boolean = false,
    ) : CreateSheetDraft

    data class NewTerminal(
        override val hostFingerprint: String,
        val projectId: String? = null,
        val folder: String = "",
        val browsingFolders: Boolean = false,
        val initializedFromCatalog: Boolean = false,
    ) : CreateSheetDraft

    data class NewProject(
        override val hostFingerprint: String,
        val name: String = "",
        val folder: String = "",
        val browsingFolders: Boolean = false,
    ) : CreateSheetDraft
}

sealed interface Destination {
    data object FirstLaunch : Destination
    data object Sessions : Destination
    data class QrScanner(val expectedFingerprint: String? = null) : Destination
    data class ConfirmPairingLink(
        val link: PairingLink,
        val expectedFingerprint: String? = null,
        val requestId: Long = 0L,
    ) : Destination

    data class PairWithPin(
        val fingerprint: String,
        val relayHostId: String,
        val computerName: String,
        val returnToDetail: Boolean = false,
    ) : Destination

    data object HubSignIn : Destination
    data class Terminal(
        val hostFingerprint: String,
        val sessionId: String,
        val tabId: String? = null,
    ) : Destination {
        fun isSameSession(other: Destination) = other is Terminal &&
            hostFingerprint == other.hostFingerprint && sessionId == other.sessionId
    }

    data class Mission(
        val hostFingerprint: String,
        val missionId: String,
        val initialAgentSessionId: String? = null,
        val requestId: Long = 0L,
    ) : Destination {
        fun isSameMission(other: Destination): Boolean =
            other is Mission && hostFingerprint == other.hostFingerprint && missionId == other.missionId
    }

    data object SettingsIndex : Destination
    data object SettingsAccount : Destination
    data object Computers : Destination
    data class ComputerDetail(val fingerprint: String) : Destination
    data object SettingsAppearance : Destination
    data object SettingsTerminal : Destination
    data object SettingsBackground : Destination
    data object SettingsPrivacy : Destination
    data object SettingsAbout : Destination
    data object SettingsHelp : Destination
}

data class AppNavState(
    val backStack: List<Destination>,
    val sessionsView: SessionsView = SessionsView.Projects,
    val searchActive: Boolean = false,
    val searchQuery: String = "",
    val teamFilterQuery: String = "",
    val collapsedProjects: Set<String> = emptySet(),
    val expandedRollups: Set<String> = emptySet(),
    val activeCreateSheet: CreateSheetDraft? = null,
    val deepLinkError: String? = null,
) {
    val current: Destination
        get() = backStack.last()

    val canGoBack: Boolean
        get() = backStack.size > 1
}

/**
 * Process-scoped navigation and UI projection state held in [RunnerContainer] above [MainActivity]
 * so orientation changes, fold/unfold transitions, and Activity recreation preserve navigation,
 * search state, expanded rollups, and in-progress pairing flows.
 */
class AppRouter(
    hasPairedComputers: Boolean,
    hasSkippedOnboarding: Boolean,
) {
    private val initialRoot: Destination =
        if (hasPairedComputers || hasSkippedOnboarding) Destination.Sessions else Destination.FirstLaunch

    private val _state = MutableStateFlow(AppNavState(backStack = listOf(initialRoot)))
    val state: StateFlow<AppNavState> = _state.asStateFlow()

    private val consumedIntentKeys = LinkedHashSet<String>()
    private val nextPairingRequestId = AtomicLong(1L)
    private val nextDeepLinkRequestId = AtomicLong(1L)

    val current: Destination
        get() = _state.value.current

    fun openConfirmPairingLink(link: PairingLink, expectedFingerprint: String? = null) {
        val reqId = nextPairingRequestId.getAndIncrement()
        navigate(Destination.ConfirmPairingLink(link = link, expectedFingerprint = expectedFingerprint, requestId = reqId))
    }

    fun navigate(destination: Destination) {
        _state.update { cur ->
            if (cur.backStack.lastOrNull() == destination) return@update cur
            cur.copy(backStack = cur.backStack + destination)
        }
    }

    fun replaceTop(destination: Destination) {
        _state.update { cur ->
            val prefix = if (cur.backStack.size > 1) cur.backStack.dropLast(1) else emptyList()
            cur.copy(backStack = prefix + destination)
        }
    }

    fun popBack(): Boolean {
        var popped = false
        _state.update { cur ->
            if (cur.backStack.size <= 1) {
                cur
            } else {
                popped = true
                cur.copy(backStack = cur.backStack.dropLast(1))
            }
        }
        return popped
    }

    fun skipOnboarding() {
        _state.update { cur ->
            cur.copy(
                backStack = listOf(Destination.Sessions),
                deepLinkError = null,
            )
        }
    }

    fun resetToSessions() {
        _state.update { cur ->
            cur.copy(
                backStack = listOf(Destination.Sessions),
                searchActive = false,
                searchQuery = "",
                deepLinkError = null,
            )
        }
    }

    fun onPairingCompleted(
        fingerprint: String,
        returnToComputerDetail: Boolean = false,
        expectedRequestId: Long? = null,
    ) {
        _state.update { cur ->
            if (expectedRequestId != null) {
                val top = cur.backStack.lastOrNull() as? Destination.ConfirmPairingLink
                if (top == null || top.requestId != expectedRequestId) {
                    return@update cur
                }
            }
            val retainedDraft = cur.activeCreateSheet?.takeIf { it.hostFingerprint == fingerprint }
            if (returnToComputerDetail) {
                val base = cur.backStack.dropLastWhile {
                    it is Destination.ConfirmPairingLink ||
                        it is Destination.QrScanner ||
                        it is Destination.PairWithPin
                }
                val hasDetail = base.lastOrNull() == Destination.ComputerDetail(fingerprint)
                val targetStack = if (hasDetail) base else listOf(Destination.Sessions, Destination.SettingsIndex, Destination.Computers, Destination.ComputerDetail(fingerprint))
                cur.copy(backStack = targetStack, activeCreateSheet = retainedDraft, deepLinkError = null)
            } else {
                cur.copy(
                    backStack = listOf(Destination.Sessions),
                    searchActive = false,
                    searchQuery = "",
                    activeCreateSheet = retainedDraft,
                    deepLinkError = null,
                )
            }
        }
    }

    fun handlePairingDeepLink(rawUri: String, intentKey: String? = null): Result<PairingLink> {
        if (intentKey != null) {
            synchronized(consumedIntentKeys) {
                if (!consumedIntentKeys.add(intentKey)) {
                    return PairingLink.parse(rawUri)
                }
            }
        }
        val parsed = PairingLink.parse(rawUri)
        parsed.fold(
            onSuccess = { link ->
                val reqId = nextPairingRequestId.getAndIncrement()
                _state.update { cur ->
                    val nextStack = cur.backStack
                        .dropLastWhile { it is Destination.ConfirmPairingLink } +
                        Destination.ConfirmPairingLink(link = link, requestId = reqId)
                    cur.copy(backStack = nextStack, deepLinkError = null)
                }
            },
            onFailure = { err ->
                val message = SecretRedactor.redact(err.message ?: "Invalid pairing link.")
                _state.update { cur -> cur.copy(deepLinkError = message) }
            },
        )
        return parsed
    }

    fun handleNotificationDeepLink(
        target: NotificationDeepLink,
        intentKey: String? = null,
    ): Boolean {
        if (intentKey != null) {
            synchronized(consumedIntentKeys) {
                if (!consumedIntentKeys.add(intentKey)) {
                    return false
                }
            }
        }
        when (target) {
            NotificationDeepLink.Sessions -> {
                _state.update { cur ->
                    if (cur.current == Destination.FirstLaunch) {
                        cur.copy(backStack = listOf(Destination.Sessions), deepLinkError = null)
                    } else {
                        cur
                    }
                }
            }
            is NotificationDeepLink.Terminal -> {
                val dest = Destination.Terminal(
                    hostFingerprint = target.hostFingerprint,
                    sessionId = target.sessionId,
                    tabId = target.tabId,
                )
                _state.update { cur ->
                    val top = cur.backStack.lastOrNull()
                    if (top is Destination.Terminal && dest.isSameSession(top)) {
                        cur.copy(deepLinkError = null)
                    } else {
                        cur.copy(
                            backStack = listOf(Destination.Sessions, dest),
                            searchActive = false,
                            searchQuery = "",
                            deepLinkError = null,
                        )
                    }
                }
            }
            is NotificationDeepLink.Mission -> {
                val reqId = nextDeepLinkRequestId.getAndIncrement()
                val dest = Destination.Mission(
                    hostFingerprint = target.hostFingerprint,
                    missionId = target.missionId,
                    initialAgentSessionId = target.agentSessionId,
                    requestId = reqId,
                )
                _state.update { cur ->
                    cur.copy(
                        backStack = listOf(Destination.Sessions, dest),
                        searchActive = false,
                        searchQuery = "",
                        deepLinkError = null,
                    )
                }
            }
        }
        return true
    }

    fun clearDeepLinkError() {
        _state.update { it.copy(deepLinkError = null) }
    }

    fun setSessionsView(view: SessionsView) {
        _state.update { cur ->
            cur.copy(
                sessionsView = view,
                searchActive = false,
                searchQuery = "",
                teamFilterQuery = "",
            )
        }
    }

    fun openSearch() {
        _state.update { it.copy(searchActive = true) }
    }

    fun closeSearch() {
        _state.update { it.copy(searchActive = false, searchQuery = "") }
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun setTeamFilterQuery(query: String) {
        _state.update { it.copy(teamFilterQuery = query) }
    }

    fun toggleProjectCollapsed(projectId: String) {
        _state.update { cur ->
            val next = if (projectId in cur.collapsedProjects) {
                cur.collapsedProjects - projectId
            } else {
                cur.collapsedProjects + projectId
            }
            cur.copy(collapsedProjects = next)
        }
    }

    fun expandProject(projectId: String) {
        _state.update { cur ->
            cur.copy(
                sessionsView = SessionsView.Projects,
                searchActive = false,
                searchQuery = "",
                collapsedProjects = cur.collapsedProjects - projectId,
            )
        }
    }

    /**
     * Completes a Hub sign-in flow while preserving any pending [Destination.ConfirmPairingLink]
     * beneath [Destination.HubSignIn]. Returns `true` when transitioning out of [Destination.FirstLaunch].
     */
    fun onHubSignInCompleted(): Boolean {
        var leftFirstLaunch = false
        _state.update { cur ->
            if (cur.current != Destination.HubSignIn) return@update cur
            val stack = cur.backStack
            val prev = if (stack.size >= 2) stack[stack.size - 2] else null
            when {
                prev is Destination.ConfirmPairingLink -> {
                    cur.copy(backStack = stack.dropLast(1), deepLinkError = null)
                }
                stack.size == 2 && stack[0] == Destination.FirstLaunch -> {
                    leftFirstLaunch = true
                    cur.copy(
                        backStack = listOf(Destination.Sessions, Destination.Computers),
                        deepLinkError = null,
                    )
                }
                stack.size > 1 -> {
                    cur.copy(backStack = stack.dropLast(1), deepLinkError = null)
                }
                else -> cur
            }
        }
        return leftFirstLaunch
    }

    fun openCreateSheet(draft: CreateSheetDraft) {
        _state.update { it.copy(activeCreateSheet = draft) }
    }

    fun updateCreateSheet(transform: (CreateSheetDraft) -> CreateSheetDraft) {
        _state.update { cur ->
            val existing = cur.activeCreateSheet ?: return@update cur
            cur.copy(activeCreateSheet = transform(existing))
        }
    }

    fun closeCreateSheet() {
        _state.update { it.copy(activeCreateSheet = null) }
    }

    fun clearCreateSheetIfNotOwnedBy(hostFingerprint: String?) {
        _state.update { cur ->
            val existing = cur.activeCreateSheet ?: return@update cur
            if (existing.hostFingerprint == hostFingerprint) cur else cur.copy(activeCreateSheet = null)
        }
    }

    fun toggleRollupExpanded(parentKey: String) {
        _state.update { cur ->
            val next = if (parentKey in cur.expandedRollups) {
                cur.expandedRollups - parentKey
            } else {
                cur.expandedRollups + parentKey
            }
            cur.copy(expandedRollups = next)
        }
    }
}
