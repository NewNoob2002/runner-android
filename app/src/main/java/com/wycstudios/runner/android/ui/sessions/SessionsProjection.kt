package com.wycstudios.runner.android.ui.sessions

import com.wycstudios.runner.android.models.companion.ActionKind
import com.wycstudios.runner.android.models.companion.ActionTarget
import com.wycstudios.runner.android.models.companion.Catalog
import com.wycstudios.runner.android.models.companion.CatalogCrew
import com.wycstudios.runner.android.models.companion.CatalogRole
import com.wycstudios.runner.android.models.companion.CatalogRuntime
import com.wycstudios.runner.android.models.companion.Checkout
import com.wycstudios.runner.android.models.companion.Mission
import com.wycstudios.runner.android.models.companion.MissionPhase
import com.wycstudios.runner.android.models.companion.MissionState
import com.wycstudios.runner.android.models.companion.Overview
import com.wycstudios.runner.android.models.companion.Session
import com.wycstudios.runner.android.models.companion.SessionKind
import com.wycstudios.runner.android.models.companion.SidebarNodeKind
import com.wycstudios.runner.android.models.companion.Status
import com.wycstudios.runner.android.models.companion.Tab
import com.wycstudios.runner.android.ui.missions.MissionPresentation

enum class RollupTone { NeedsYou, Working, Neutral }

data class MissionRollup(
    val count: Int,
    val tone: RollupTone,
)

data class MissionItem(
    val id: String,
    val title: String,
    val crew: String,
    val projectId: String?,
    val projectName: String?,
    val branch: String?,
    val status: Status,
    val unread: Boolean,
    val pinned: Boolean,
    val running: Boolean,
    val askCount: Int,
    val memberCount: Int,
    val linkedChatSessionId: String?,
    val actionTarget: ActionTarget,
)

sealed interface SessionListItem {
    val key: String
    val title: String
    val projectId: String?
    val projectName: String?
    val branch: String?
    val status: Status
    val unread: Boolean
    val pinned: Boolean
    val isStoppedForAction: Boolean
    val actionTarget: ActionTarget

    data class TabRow(
        val tabId: String,
        val primarySessionId: String?,
        val primarySessionStatus: Status,
        override val title: String,
        override val projectId: String?,
        override val projectName: String?,
        override val branch: String?,
        val kind: SessionKind,
        val roleHandle: String?,
        val runtime: String?,
        val cwd: String?,
        val paneCount: Int,
        override val status: Status,
        override val unread: Boolean,
        override val pinned: Boolean,
        val linkedMissions: List<MissionItem>,
        val rollup: MissionRollup?,
        override val actionTarget: ActionTarget,
    ) : SessionListItem {
        override val key: String = "tab:$tabId"
        override val isStoppedForAction: Boolean
            get() = primarySessionStatus.effective() == Status.Stopped
    }

    data class MissionRow(
        val mission: MissionItem,
    ) : SessionListItem {
        override val key: String = "mission:${mission.id}"
        override val title: String = mission.title
        override val projectId: String? = mission.projectId
        override val projectName: String? = mission.projectName
        override val branch: String? = mission.branch
        override val status: Status = mission.status
        override val unread: Boolean = mission.unread
        override val pinned: Boolean = mission.pinned
        override val isStoppedForAction: Boolean
            get() = !mission.running
        override val actionTarget: ActionTarget = mission.actionTarget
    }
}

data class ProjectGroup(
    val id: String,
    val name: String,
    val collapsed: Boolean,
    val items: List<SessionListItem>,
    val totalCount: Int,
    val summaryStatus: Status?,
)

data class ProjectsProjection(
    val pinned: List<SessionListItem>,
    val projects: List<ProjectGroup>,
    val recents: List<SessionListItem>,
)

data class ActiveProjection(
    val pinned: List<SessionListItem>,
    val active: List<SessionListItem>,
    val terminals: List<SessionListItem.TabRow>,
)

sealed interface SearchResultItem {
    data class SessionMatch(val item: SessionListItem) : SearchResultItem
    data class ProjectMatch(val projectId: String, val name: String) : SearchResultItem
}

data class SearchProjection(
    val results: List<SearchResultItem>,
    val totalCount: Int,
)

data class ChatSelectionState(
    val runtime: String?,
    val roleId: String?,
    val model: String?,
    val effort: String?,
)

object CreateChatSelectionResolver {
    fun applyRuntime(
        runtimes: List<CatalogRuntime>,
        runtimeName: String,
        roleId: String?,
    ): ChatSelectionState {
        val rt = runtimes.firstOrNull { it.name == runtimeName }
        val model = rt?.defaultModel ?: rt?.models?.firstOrNull()?.value
        val effort = resolveCompatibleEffort(rt, model, rt?.defaultEffort ?: rt?.efforts?.firstOrNull()?.value)
        return ChatSelectionState(
            runtime = runtimeName,
            roleId = roleId,
            model = model,
            effort = effort,
        )
    }

    fun applyRole(
        runtimes: List<CatalogRuntime>,
        role: CatalogRole?,
        current: ChatSelectionState,
    ): ChatSelectionState {
        if (role == null) {
            return current.copy(roleId = null)
        }
        val targetRuntimeName = role.runtime.takeIf { it.isNotBlank() } ?: current.runtime
        val targetRuntime = runtimes.firstOrNull { it.name == targetRuntimeName }
        val runtimeChanged = targetRuntimeName != current.runtime
        val nextModel = when {
            !role.model.isNullOrBlank() -> role.model
            runtimeChanged -> targetRuntime?.defaultModel ?: targetRuntime?.models?.firstOrNull()?.value
            else -> current.model ?: targetRuntime?.defaultModel ?: targetRuntime?.models?.firstOrNull()?.value
        }
        val candidateEffort = when {
            !role.effort.isNullOrBlank() -> role.effort
            runtimeChanged -> targetRuntime?.defaultEffort ?: targetRuntime?.efforts?.firstOrNull()?.value
            else -> current.effort ?: targetRuntime?.defaultEffort ?: targetRuntime?.efforts?.firstOrNull()?.value
        }
        val nextEffort = resolveCompatibleEffort(targetRuntime, nextModel, candidateEffort)
        return ChatSelectionState(
            runtime = targetRuntimeName,
            roleId = role.id,
            model = nextModel,
            effort = nextEffort,
        )
    }

    fun applyModel(
        runtime: CatalogRuntime?,
        modelValue: String,
        currentEffort: String?,
    ): String? = resolveCompatibleEffort(runtime, modelValue, currentEffort)

    private fun resolveCompatibleEffort(
        runtime: CatalogRuntime?,
        modelValue: String?,
        preferredEffort: String?,
    ): String? {
        if (runtime == null) return preferredEffort
        val modelOpt = runtime.models.firstOrNull { it.value == modelValue }
        val supported = modelOpt?.supportedEfforts?.takeIf { it.isNotEmpty() }
            ?: runtime.efforts.map { it.value }.takeIf { it.isNotEmpty() }
            ?: return null
        if (preferredEffort != null && preferredEffort in supported) return preferredEffort
        if (runtime.defaultEffort != null && runtime.defaultEffort in supported) return runtime.defaultEffort
        return supported.firstOrNull()
    }
}

object SessionsProjector {
    /**
     * Builds the Projects view (`Pinned`, `Projects`, `Recents`) in a single pass over the
     * overview's missions, tabs, projects, and optional sidebar ordering metadata.
     */
    fun projectProjects(
        overview: Overview,
        collapsedProjects: Set<String> = emptySet(),
    ): ProjectsProjection {
        val projectNames = LinkedHashMap<String, String>(overview.projects.size)
        for (p in overview.projects) projectNames[p.id] = p.name

        val sidebarPos = HashMap<Pair<SidebarNodeKind, String>, Long>()
        val pinnedPos = HashMap<Pair<SidebarNodeKind, String>, Long>()
        overview.sidebar?.forEach { node ->
            val kind = node.kind.effective()
            sidebarPos[kind to node.id] = node.position
            node.pinnedPosition?.let { pinnedPos[kind to node.id] = it }
        }

        // Index tab session membership in one pass so linked missions can roll up cleanly.
        val sessionToTabId = HashMap<String, String>(overview.tabs.size * 2)
        for (tab in overview.tabs) {
            for (sid in tab.panes.sessionIds()) {
                sessionToTabId.putIfAbsent(sid, tab.id)
            }
        }

        // Single pass over missions: partition into linked-to-tab rollups vs standalone rows.
        val linkedByTabId = HashMap<String, MutableList<MissionItem>>()
        val standaloneMissions = ArrayList<MissionItem>()
        for (mission in overview.missions) {
            val item = mission.toMissionItem(overview.sessions, projectNames)
            val linkedSession = mission.linkedChat?.takeIf { !it.archived }?.sessionId
            val parentTabId = linkedSession?.let { sessionToTabId[it] }
            if (parentTabId != null) {
                linkedByTabId.getOrPut(parentTabId) { ArrayList() }.add(item)
            } else {
                standaloneMissions.add(item)
            }
        }

        val pinnedEntries = ArrayList<Pair<Long, SessionListItem>>()
        val projectItems = LinkedHashMap<String, MutableList<Pair<Long, SessionListItem>>>(overview.projects.size)
        for (project in overview.projects) {
            projectItems[project.id] = ArrayList()
        }
        val recents = ArrayList<Pair<Long, SessionListItem>>()

        // Single pass over tabs.
        overview.tabs.forEachIndexed { idx, tab ->
            val linked = linkedByTabId[tab.id].orEmpty()
            val row = tab.toTabRow(overview.sessions, projectNames, linked)
            val key = SidebarNodeKind.Tab to tab.id
            val order = sidebarPos[key] ?: idx.toLong()
            if (row.pinned) {
                val pOrder = pinnedPos[key] ?: order
                pinnedEntries.add(pOrder to row)
            } else {
                val bucket = row.projectId?.let { projectItems[it] }
                if (bucket != null) {
                    bucket.add(order to row)
                } else {
                    recents.add(order to row)
                }
            }
        }

        // Single pass over standalone missions.
        standaloneMissions.forEachIndexed { idx, mission ->
            val row = SessionListItem.MissionRow(mission)
            val key = SidebarNodeKind.Mission to mission.id
            val order = sidebarPos[key] ?: (overview.tabs.size + idx).toLong()
            if (row.pinned) {
                val pOrder = pinnedPos[key] ?: order
                pinnedEntries.add(pOrder to row)
            } else {
                val bucket = row.projectId?.let { projectItems[it] }
                if (bucket != null) {
                    bucket.add(order to row)
                } else {
                    recents.add(order to row)
                }
            }
        }

        pinnedEntries.sortBy { it.first }
        recents.sortBy { it.first }

        val orderedProjects = overview.projects
            .mapIndexed { idx, project ->
                val pOrder = sidebarPos[SidebarNodeKind.Project to project.id] ?: idx.toLong()
                pOrder to project
            }
            .sortedBy { it.first }
            .map { (_, project) ->
                val rawItems = projectItems[project.id].orEmpty().sortedBy { it.first }.map { it.second }
                val summaryStatus = highestPriorityStatus(rawItems)
                val count = rawItems.sumOf { item ->
                    when (item) {
                        is SessionListItem.TabRow -> 1 + item.linkedMissions.size
                        is SessionListItem.MissionRow -> 1
                    }
                }
                ProjectGroup(
                    id = project.id,
                    name = project.name,
                    collapsed = project.id in collapsedProjects,
                    items = rawItems,
                    totalCount = count,
                    summaryStatus = summaryStatus,
                )
            }

        return ProjectsProjection(
            pinned = pinnedEntries.map { it.second },
            projects = orderedProjects,
            recents = recents.map { it.second },
        )
    }

    /**
     * Single-pass projection for the `Active` view: preserves the dedicated `Pinned` section in
     * sidebar pinned order without duplicating items into `Active` or `Terminals`.
     */
    fun projectActive(overview: Overview): ActiveProjection {
        val projectNames = HashMap<String, String>(overview.projects.size)
        for (p in overview.projects) projectNames[p.id] = p.name

        val sidebarPos = HashMap<Pair<SidebarNodeKind, String>, Long>()
        val pinnedPos = HashMap<Pair<SidebarNodeKind, String>, Long>()
        overview.sidebar?.forEach { node ->
            val kind = node.kind.effective()
            sidebarPos[kind to node.id] = node.position
            node.pinnedPosition?.let { pinnedPos[kind to node.id] = it }
        }

        val sessionToTabId = HashMap<String, String>(overview.tabs.size * 2)
        for (tab in overview.tabs) {
            for (sid in tab.panes.sessionIds()) {
                sessionToTabId.putIfAbsent(sid, tab.id)
            }
        }

        val linkedByTabId = HashMap<String, MutableList<MissionItem>>()
        val standaloneMissions = ArrayList<MissionItem>()
        for (mission in overview.missions) {
            val item = mission.toMissionItem(overview.sessions, projectNames)
            val isActive = item.running ||
                item.status.effective() == Status.NeedsYou ||
                item.status.effective() == Status.Working ||
                item.status.effective() == Status.Error ||
                item.unread
            if (!isActive && !item.pinned) continue
            val linkedSession = mission.linkedChat?.takeIf { !it.archived }?.sessionId
            val parentTabId = linkedSession?.let { sessionToTabId[it] }
            if (parentTabId != null) {
                linkedByTabId.getOrPut(parentTabId) { ArrayList() }.add(item)
            } else {
                standaloneMissions.add(item)
            }
        }

        val pinnedEntries = ArrayList<Pair<Long, SessionListItem>>()
        val active = ArrayList<SessionListItem>()
        val terminals = ArrayList<SessionListItem.TabRow>()

        overview.tabs.forEachIndexed { idx, tab ->
            val linked = linkedByTabId[tab.id].orEmpty()
            val row = tab.toTabRow(overview.sessions, projectNames, linked)
            val key = SidebarNodeKind.Tab to tab.id
            if (row.pinned) {
                val pOrder = pinnedPos[key] ?: sidebarPos[key] ?: idx.toLong()
                pinnedEntries.add(pOrder to row)
                return@forEachIndexed
            }
            val eff = row.status.effective()
            val isLive = eff != Status.Stopped || row.unread || linked.isNotEmpty()
            if (!isLive) return@forEachIndexed
            if (row.kind.effective() == SessionKind.Shell) {
                terminals.add(row)
            } else {
                active.add(row)
            }
        }

        standaloneMissions.forEachIndexed { idx, mission ->
            val row = SessionListItem.MissionRow(mission)
            val key = SidebarNodeKind.Mission to mission.id
            if (row.pinned) {
                val pOrder = pinnedPos[key] ?: sidebarPos[key] ?: (overview.tabs.size + idx).toLong()
                pinnedEntries.add(pOrder to row)
            } else {
                active.add(row)
            }
        }

        pinnedEntries.sortBy { it.first }
        active.sortBy { statusSortRank(it.status, it.unread) }
        return ActiveProjection(
            pinned = pinnedEntries.map { it.second },
            active = active,
            terminals = terminals,
        )
    }

    /**
     * Single-pass whole-host search across tabs, missions, and projects.
     */
    fun projectSearch(overview: Overview, query: String): SearchProjection {
        val needle = query.trim().lowercase()
        val projectNames = HashMap<String, String>(overview.projects.size)
        for (p in overview.projects) projectNames[p.id] = p.name

        val results = ArrayList<SearchResultItem>()

        for (tab in overview.tabs) {
            val row = tab.toTabRow(overview.sessions, projectNames, emptyList())
            if (needle.isEmpty() || matchesTab(row, needle)) {
                results.add(SearchResultItem.SessionMatch(row))
            }
        }
        for (mission in overview.missions) {
            val item = mission.toMissionItem(overview.sessions, projectNames)
            if (needle.isEmpty() || matchesMission(item, needle)) {
                results.add(SearchResultItem.SessionMatch(SessionListItem.MissionRow(item)))
            }
        }
        if (needle.isNotEmpty()) {
            for (project in overview.projects) {
                if (project.name.lowercase().contains(needle)) {
                    results.add(SearchResultItem.ProjectMatch(project.id, project.name))
                }
            }
        }
        return SearchProjection(results = results, totalCount = results.size)
    }

    fun projectCrews(catalog: Catalog?, query: String): List<CatalogCrew> {
        val crews = catalog?.crews.orEmpty()
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return crews
        return crews.filter { crew ->
            crew.name.lowercase().contains(needle) ||
                crew.slots.any { it.handle.lowercase().contains(needle) || it.role.lowercase().contains(needle) }
        }
    }

    fun projectRoles(catalog: Catalog?, query: String): List<CatalogRole> {
        val roles = catalog?.roles.orEmpty()
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return roles
        return roles.filter { role ->
            role.name.lowercase().contains(needle) ||
                role.handle.lowercase().contains(needle) ||
                role.runtime.lowercase().contains(needle) ||
                (role.model?.lowercase()?.contains(needle) == true)
        }
    }

    private fun matchesTab(row: SessionListItem.TabRow, needle: String): Boolean =
        row.title.lowercase().contains(needle) ||
            (row.projectName?.lowercase()?.contains(needle) == true) ||
            (row.branch?.lowercase()?.contains(needle) == true) ||
            (row.roleHandle?.lowercase()?.contains(needle) == true) ||
            (row.runtime?.lowercase()?.contains(needle) == true) ||
            (row.cwd?.lowercase()?.contains(needle) == true)

    private fun matchesMission(item: MissionItem, needle: String): Boolean =
        item.title.lowercase().contains(needle) ||
            item.crew.lowercase().contains(needle) ||
            (item.projectName?.lowercase()?.contains(needle) == true) ||
            (item.branch?.lowercase()?.contains(needle) == true)

    private fun Tab.toTabRow(
        sessions: Map<String, Session>,
        projectNames: Map<String, String>,
        linkedMissions: List<MissionItem>,
    ): SessionListItem.TabRow {
        val sessionIds = panes.sessionIds()
        val tabSessions = sessionIds.mapNotNull { sessions[it] }
        val primaryId = sessionIds.firstOrNull()
        val primary = primaryId?.let { sessions[it] }
        val primaryStatus = primary?.status?.status ?: Status.Idle
        val effectiveStatus = pickWorstStatus(tabSessions.map { it.status.status }) ?: Status.Idle
        val anyUnread = tabSessions.any { it.status.unread }
        val branch = (primary?.checkout as? Checkout.Git)?.branch
        val rollup = computeRollup(linkedMissions)
        val displayTitle = name.ifBlank { primary?.title ?: primary?.cwd ?: id }
        return SessionListItem.TabRow(
            tabId = id,
            primarySessionId = primaryId,
            primarySessionStatus = primaryStatus,
            title = displayTitle,
            projectId = project,
            projectName = project?.let { projectNames[it] },
            branch = branch,
            kind = primary?.kind ?: SessionKind.Chat,
            roleHandle = primary?.roleHandle,
            runtime = primary?.runtime,
            cwd = primary?.cwd,
            paneCount = sessionIds.size.coerceAtLeast(1),
            status = effectiveStatus,
            unread = anyUnread,
            pinned = pinned,
            linkedMissions = linkedMissions,
            rollup = rollup,
            actionTarget = ActionTarget(ActionKind.Tab, id),
        )
    }

    private fun Mission.toMissionItem(
        sessions: Map<String, Session>,
        projectNames: Map<String, String>,
    ): MissionItem {
        val memberSessions = members.mapNotNull { sessions[it.session] }
        val derivedStatus = when {
            asks.isNotEmpty() || phase?.effective() == MissionPhase.NeedsYou -> Status.NeedsYou
            phase?.effective() == MissionPhase.Failed -> Status.Error
            state.effective() == MissionState.Stopped || phase?.effective() == MissionPhase.Ended -> Status.Stopped
            phase?.effective() == MissionPhase.Working -> Status.Working
            else -> pickWorstStatus(memberSessions.map { it.status.status }) ?: Status.Idle
        }
        val unread = memberSessions.any { it.status.unread } || asks.isNotEmpty()
        val branch = (checkout as? Checkout.Git)?.branch
        return MissionItem(
            id = id,
            title = title.ifBlank { crew },
            crew = crew,
            projectId = project,
            projectName = project?.let { projectNames[it] },
            branch = branch,
            status = derivedStatus,
            unread = unread,
            pinned = pinned,
            running = MissionPresentation.isMissionRunning(this, sessions),
            askCount = asks.size,
            memberCount = members.size,
            linkedChatSessionId = linkedChat?.takeIf { !it.archived }?.sessionId,
            actionTarget = ActionTarget(ActionKind.Mission, id),
        )
    }

    private fun computeRollup(missions: List<MissionItem>): MissionRollup? {
        if (missions.isEmpty()) return null
        val tone = when {
            missions.any { it.status.effective() == Status.NeedsYou || it.status.effective() == Status.Error || it.askCount > 0 } ->
                RollupTone.NeedsYou
            missions.any { it.status.effective() == Status.Working || it.status.effective() == Status.Starting } ->
                RollupTone.Working
            else -> RollupTone.Neutral
        }
        return MissionRollup(count = missions.size, tone = tone)
    }

    private fun highestPriorityStatus(items: List<SessionListItem>): Status? {
        val statuses = ArrayList<Status>()
        for (item in items) {
            statuses.add(item.status)
            if (item is SessionListItem.TabRow) {
                for (m in item.linkedMissions) statuses.add(m.status)
            }
        }
        val worst = pickWorstStatus(statuses) ?: return null
        return when (worst.effective()) {
            Status.NeedsYou, Status.Working, Status.Starting, Status.Error -> worst
            else -> null
        }
    }

    private fun pickWorstStatus(statuses: List<Status>): Status? {
        if (statuses.isEmpty()) return null
        return statuses.minByOrNull { statusPriority(it) }
    }

    private fun statusPriority(status: Status): Int = when (status.effective()) {
        Status.NeedsYou -> 0
        Status.Error -> 1
        Status.Working -> 2
        Status.Starting -> 3
        Status.Idle -> 4
        Status.Stopped -> 5
        is Status.Unrecognized -> 4
    }

    private fun statusSortRank(status: Status, unread: Boolean): Int = when (status.effective()) {
        Status.NeedsYou -> 0
        Status.Error -> 1
        Status.Working -> 2
        Status.Starting -> 3
        Status.Idle -> if (unread) 4 else 5
        Status.Stopped -> 6
        is Status.Unrecognized -> 5
    }
}
