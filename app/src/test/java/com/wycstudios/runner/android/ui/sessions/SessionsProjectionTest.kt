package com.wycstudios.runner.android.ui.sessions

import com.wycstudios.runner.android.ui.missions.MissionPresentation
import com.wycstudios.runner.android.ui.terminal.TerminalPresentation
import com.wycstudios.runner.android.models.companion.Ask
import com.wycstudios.runner.android.models.companion.Catalog
import com.wycstudios.runner.android.models.companion.CatalogCrew
import com.wycstudios.runner.android.models.companion.CatalogRole
import com.wycstudios.runner.android.models.companion.CatalogSlot
import com.wycstudios.runner.android.models.companion.Checkout
import com.wycstudios.runner.android.models.companion.CheckoutKind
import com.wycstudios.runner.android.models.companion.LinkedChat
import com.wycstudios.runner.android.models.companion.Member
import com.wycstudios.runner.android.models.companion.Mission
import com.wycstudios.runner.android.models.companion.MissionPhase
import com.wycstudios.runner.android.models.companion.MissionState
import com.wycstudios.runner.android.models.companion.Overview
import com.wycstudios.runner.android.models.companion.Pane
import com.wycstudios.runner.android.models.companion.Project
import com.wycstudios.runner.android.models.companion.Session
import com.wycstudios.runner.android.models.companion.SessionKind
import com.wycstudios.runner.android.models.companion.SessionStatus
import com.wycstudios.runner.android.models.companion.SidebarNode
import com.wycstudios.runner.android.models.companion.SidebarNodeKind
import com.wycstudios.runner.android.models.companion.Status
import com.wycstudios.runner.android.models.companion.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionsProjectionTest {

    private fun sampleOverview(): Overview {
        val projects = listOf(
            Project("p-runner", "runner"),
            Project("p-quill", "quill"),
        )
        val sessions = mapOf(
            "s-pin" to Session(
                kind = SessionKind.Chat,
                title = "Release coordinator",
                roleHandle = "ops",
                runtime = "codex",
                status = SessionStatus(status = Status.Idle, unread = false),
            ),
            "s-frontman" to Session(
                kind = SessionKind.Chat,
                title = "Frontman",
                roleHandle = "frontman",
                runtime = "claude",
                status = SessionStatus(status = Status.Idle, unread = false),
            ),
            "s-auth" to Session(
                kind = SessionKind.Chat,
                title = "Auth & relay hardening",
                roleHandle = "architect",
                runtime = "codex",
                checkout = Checkout.Git(
                    top = "/repos/runner",
                    mainCheckout = "/repos/runner",
                    kind = CheckoutKind.Linked,
                    managed = true,
                    branch = "feat-auth",
                ),
                status = SessionStatus(status = Status.Working, unread = false),
            ),
            "s-shell-active" to Session(
                kind = SessionKind.Shell,
                title = "~/repos/runner",
                cwd = "/repos/runner",
                status = SessionStatus(status = Status.Idle, unread = false),
            ),
            "s-shell-stopped" to Session(
                kind = SessionKind.Shell,
                title = "~/Downloads",
                cwd = "/Downloads",
                status = SessionStatus(status = Status.Stopped, unread = false),
            ),
            "s-quill" to Session(
                kind = SessionKind.Chat,
                title = "EPUB import crash",
                runtime = "codex",
                status = SessionStatus(status = Status.Working, unread = true),
            ),
            "s-m1-coder" to Session(
                kind = SessionKind.Agent,
                title = "coder",
                roleHandle = "coder",
                status = SessionStatus(status = Status.NeedsYou, unread = true),
            ),
            "s-m2-coder" to Session(
                kind = SessionKind.Agent,
                title = "coder",
                roleHandle = "coder",
                status = SessionStatus(status = Status.Working, unread = false),
            ),
        )
        val tabs = listOf(
            Tab("t-pin", null, "Release coordinator", pinned = true, panes = Pane.Leaf("s-pin"), shells = emptyList()),
            Tab("t-frontman", "p-runner", "Frontman", pinned = false, panes = Pane.Leaf("s-frontman"), shells = emptyList()),
            Tab("t-auth", "p-runner", "Auth & relay hardening", pinned = false, panes = Pane.Leaf("s-auth"), shells = emptyList()),
            Tab("t-shell-active", "p-runner", "~/repos/runner", pinned = false, panes = Pane.Leaf("s-shell-active"), shells = emptyList()),
            Tab("t-quill", "p-quill", "EPUB import crash", pinned = false, panes = Pane.Leaf("s-quill"), shells = emptyList()),
            Tab("t-recent-stopped", null, "~/Downloads", pinned = false, panes = Pane.Leaf("s-shell-stopped"), shells = emptyList()),
        )
        val missions = listOf(
            Mission(
                id = "m-search",
                project = "p-runner",
                title = "Search performance",
                crew = "neon trio",
                state = MissionState.Running,
                pinned = false,
                members = listOf(Member("coder", "s-m1-coder", lead = true)),
                asks = listOf(Ask("q1", "coder", "Approve benchmark?")),
                shells = emptyList(),
                linkedChat = LinkedChat("s-frontman", "Frontman", archived = false, reports = true),
                phase = MissionPhase.NeedsYou,
                checkout = Checkout.Git("/repos/runner", "/repos/runner", CheckoutKind.Linked, true, branch = "feat-search-perf"),
            ),
            Mission(
                id = "m-repaint",
                project = "p-runner",
                title = "#1025 Repaint fix",
                crew = "neon trio",
                state = MissionState.Running,
                pinned = false,
                members = listOf(Member("coder", "s-m2-coder", lead = true)),
                asks = emptyList(),
                shells = emptyList(),
                linkedChat = LinkedChat("s-frontman", "Frontman", archived = false, reports = true),
                phase = MissionPhase.Working,
            ),
            Mission(
                id = "m-standalone",
                project = "p-runner",
                title = "Standalone release",
                crew = "release crew",
                state = MissionState.Running,
                pinned = false,
                members = emptyList(),
                asks = emptyList(),
                shells = emptyList(),
                linkedChat = LinkedChat("s-frontman", "Frontman", archived = true, reports = false),
                phase = MissionPhase.Working,
            ),
        )
        val sidebar = listOf(
            SidebarNode(SidebarNodeKind.Project, "p-runner", null, position = 0),
            SidebarNode(SidebarNodeKind.Project, "p-quill", null, position = 1),
            SidebarNode(SidebarNodeKind.Tab, "t-pin", null, position = 0, pinnedPosition = 0),
            SidebarNode(SidebarNodeKind.Tab, "t-frontman", "p-runner", position = 0),
            SidebarNode(SidebarNodeKind.Tab, "t-auth", "p-runner", position = 1),
            SidebarNode(SidebarNodeKind.Mission, "m-standalone", "p-runner", position = 2),
            SidebarNode(SidebarNodeKind.Tab, "t-shell-active", "p-runner", position = 3),
        )
        return Overview(projects = projects, tabs = tabs, missions = missions, sessions = sessions, sidebar = sidebar)
    }

    @Test
    fun projectsProjectionGroupsPinnedProjectsRollupsAndRecents() {
        val proj = SessionsProjector.projectProjects(
            overview = sampleOverview(),
            collapsedProjects = setOf("p-quill"),
        )

        assertEquals(listOf("Release coordinator"), proj.pinned.map { it.title })
        assertEquals(listOf("runner", "quill"), proj.projects.map { it.name })
        assertEquals(listOf("~/Downloads"), proj.recents.map { it.title })

        val runner = proj.projects[0]
        assertEquals(
            listOf("Frontman", "Auth & relay hardening", "Standalone release", "~/repos/runner"),
            runner.items.map { it.title },
        )

        val frontman = runner.items[0] as SessionListItem.TabRow
        assertEquals(2, frontman.linkedMissions.size)
        assertEquals(listOf("Search performance", "#1025 Repaint fix"), frontman.linkedMissions.map { it.title })
        assertNotNull(frontman.rollup)
        assertEquals(2, frontman.rollup!!.count)
        assertEquals(RollupTone.NeedsYou, frontman.rollup!!.tone)

        val auth = runner.items[1] as SessionListItem.TabRow
        assertEquals("feat-auth", auth.branch)
        assertEquals("architect", auth.roleHandle)

        // Archived linkedChat mission stays standalone rather than rolling up under Frontman.
        assertTrue(runner.items[2] is SessionListItem.MissionRow)

        val quill = proj.projects[1]
        assertTrue(quill.collapsed)
        assertEquals(Status.Working, quill.summaryStatus)
    }

    @Test
    fun activeProjectionPreservesPinnedOrderWithoutDuplicatesAndExcludesStopped() {
        val active = SessionsProjector.projectActive(sampleOverview())

        // Pinned tab appears in dedicated pinned group and is NOT duplicated in active or terminals.
        assertEquals(listOf("Release coordinator"), active.pinned.map { it.title })
        assertTrue(active.active.none { it.title == "Release coordinator" })
        assertTrue(active.terminals.none { it.title == "Release coordinator" })

        // Stopped ~/Downloads shell is excluded; live ~/repos/runner shell goes to terminals.
        assertEquals(listOf("~/repos/runner"), active.terminals.map { it.title })
        assertTrue(active.active.none { it.title == "~/Downloads" })
        // Working items sort ahead of idle items.
        assertEquals(Status.Working, active.active.first().status)
    }

    @Test
    fun stoppedFailedMissionAndSplitTabUseTargetedActionState() {
        val sessions = mapOf(
            "s-pane-a-stopped" to Session(
                kind = SessionKind.Chat,
                title = "Pane A",
                status = SessionStatus(status = Status.Stopped, unread = false),
            ),
            "s-pane-b-working" to Session(
                kind = SessionKind.Chat,
                title = "Pane B",
                status = SessionStatus(status = Status.Working, unread = false),
            ),
        )
        val splitTab = Tab(
            id = "t-split",
            project = null,
            name = "Split workspace",
            pinned = false,
            panes = Pane.Split(
                split = com.wycstudios.runner.android.models.companion.SplitDirection.Row,
                sizes = listOf(0.5, 0.5),
                a = Pane.Leaf("s-pane-a-stopped"),
                b = Pane.Leaf("s-pane-b-working"),
            ),
            shells = emptyList(),
        )
        val stoppedFailedMission = Mission(
            id = "m-failed",
            project = null,
            title = "Failed mission",
            crew = "neon trio",
            state = MissionState.Stopped,
            pinned = false,
            members = emptyList(),
            asks = emptyList(),
            shells = emptyList(),
            phase = MissionPhase.Failed,
        )
        val ov = Overview(
            projects = emptyList(),
            tabs = listOf(splitTab),
            missions = listOf(stoppedFailedMission),
            sessions = sessions,
        )

        val proj = SessionsProjector.projectProjects(ov)
        val tabRow = proj.recents.first { it is SessionListItem.TabRow } as SessionListItem.TabRow
        // Tab-wide badge reflects working pane B, while action target (primary pane A) is Stopped -> Resume.
        assertEquals(Status.Working, tabRow.status)
        assertEquals(Status.Stopped, tabRow.primarySessionStatus)
        assertTrue(tabRow.isStoppedForAction)

        val missionRow = proj.recents.first { it is SessionListItem.MissionRow } as SessionListItem.MissionRow
        // Stopped mission with Failed phase renders Error visually, yet action state is stopped -> Resume.
        assertEquals(Status.Error, missionRow.status)
        assertEquals(false, missionRow.mission.running)
        assertTrue(missionRow.isStoppedForAction)
    }

    @Test
    fun chatSelectionResolverResetsModelAndEffortAcrossRuntimeChanges() {
        val runtimes = listOf(
            com.wycstudios.runner.android.models.companion.CatalogRuntime(
                name = "claude",
                label = "Claude Code",
                available = true,
                nativeFork = true,
                defaultModel = "opus-4.5",
                defaultEffort = "high",
                models = listOf(
                    com.wycstudios.runner.android.models.companion.CatalogOption("opus-4.5", "Opus 4.5", listOf("low", "high")),
                    com.wycstudios.runner.android.models.companion.CatalogOption("haiku", "Haiku", listOf("low")),
                ),
                efforts = listOf(
                    com.wycstudios.runner.android.models.companion.CatalogOption("low", "Low"),
                    com.wycstudios.runner.android.models.companion.CatalogOption("high", "High"),
                ),
                speeds = emptyList(),
            ),
            com.wycstudios.runner.android.models.companion.CatalogRuntime(
                name = "codex",
                label = "Codex",
                available = true,
                nativeFork = false,
                defaultModel = "gpt-5.4",
                defaultEffort = "medium",
                models = listOf(
                    com.wycstudios.runner.android.models.companion.CatalogOption("gpt-5.4", "GPT-5.4", listOf("medium", "xhigh")),
                ),
                efforts = listOf(
                    com.wycstudios.runner.android.models.companion.CatalogOption("medium", "Medium"),
                    com.wycstudios.runner.android.models.companion.CatalogOption("xhigh", "XHigh"),
                ),
                speeds = emptyList(),
            ),
        )

        val claudeState = CreateChatSelectionResolver.applyRuntime(runtimes, "claude", roleId = null)
        assertEquals("opus-4.5", claudeState.model)
        assertEquals("high", claudeState.effort)

        // Switching to a Codex role that omits model/effort resets to Codex defaults instead of keeping Claude's.
        val codexRole = CatalogRole("r-rev", "Reviewer", "reviewer", runtime = "codex", model = null, effort = null)
        val afterRole = CreateChatSelectionResolver.applyRole(runtimes, codexRole, claudeState)
        assertEquals("codex", afterRole.runtime)
        assertEquals("gpt-5.4", afterRole.model)
        assertEquals("medium", afterRole.effort)

        // Switching to a model with narrower supportedEfforts adjusts effort to a supported value.
        val adjustedEffort = CreateChatSelectionResolver.applyModel(runtimes[0], "haiku", currentEffort = "high")
        assertEquals("low", adjustedEffort)
    }

    @Test
    fun searchProjectionMatchesAcrossSessionsMissionsBranchesAndProjects() {
        val ov = sampleOverview()
        val byProject = SessionsProjector.projectSearch(ov, "runner")
        assertTrue(byProject.results.any { it is SearchResultItem.ProjectMatch && it.name == "runner" })
        assertTrue(byProject.results.any { it is SearchResultItem.SessionMatch && it.item.title == "Frontman" })

        val byBranch = SessionsProjector.projectSearch(ov, "feat-search-perf")
        assertEquals(1, byBranch.totalCount)
        assertEquals("Search performance", (byBranch.results.first() as SearchResultItem.SessionMatch).item.title)

        val byRole = SessionsProjector.projectSearch(ov, "architect")
        assertEquals(1, byRole.totalCount)
        assertEquals("Auth & relay hardening", (byRole.results.first() as SearchResultItem.SessionMatch).item.title)
    }

    @Test
    fun crewsAndRolesFilterMatchesNameSlotsAndRuntime() {
        val catalog = Catalog(
            roles = listOf(
                CatalogRole("r1", "Coder", "coder", "claude", "opus-4.5", "high"),
                CatalogRole("r2", "Reviewer", "reviewer", "codex", "gpt-5.4", "high"),
            ),
            runtimes = emptyList(),
            accounts = emptyList(),
            activeAccount = "",
            crews = listOf(
                CatalogCrew("c1", "neon trio", listOf(CatalogSlot("coder", "r1", true), CatalogSlot("reviewer", "r2", false))),
                CatalogCrew("c2", "solo ops", listOf(CatalogSlot("ops", "r3", true))),
            ),
            projects = emptyList(),
            recentFolders = emptyList(),
        )

        assertEquals(listOf("neon trio"), SessionsProjector.projectCrews(catalog, "reviewer").map { it.name })
        assertEquals(listOf("Reviewer"), SessionsProjector.projectRoles(catalog, "codex").map { it.name })
    }

    @Test
    fun sessionAndMissionStubPresentationHandlesStaleCreateAndEndedTransitionsTruthfully() {
        val shellId = "s-zsh-1"
        val liveShell = Session(
            kind = SessionKind.Shell,
            title = "zsh",
            status = SessionStatus(status = Status.Idle, unread = false),
            cwd = "/tmp/work",
        )

        // 1. Stale loaded overview right after creating a shell must stay neutral (not "Session ended").
        val staleAfterCreate = TerminalPresentation.project(
            overviewLoaded = true,
            sessionId = shellId,
            session = null,
            tab = null,
            lastKnownSession = null,
            confirmedAbsent = false,
            refreshFailed = false,
        )
        assertEquals("Loading session…", staleAfterCreate.title)
        assertEquals("loading", staleAfterCreate.statusLabel)
        assertTrue(staleAfterCreate.isLoading)
        assertEquals(false, staleAfterCreate.isEnded)
        assertEquals(false, staleAfterCreate.canToggleRunning)

        // 2. Created shell appears in the refreshed overview.
        val livePres = TerminalPresentation.project(
            overviewLoaded = true,
            sessionId = shellId,
            session = liveShell,
            tab = null,
            lastKnownSession = liveShell,
        )
        assertEquals("zsh", livePres.title)
        assertEquals("shell", livePres.kindLabel)
        assertEquals("idle", livePres.statusLabel)
        assertEquals(false, livePres.isEnded)
        assertEquals(false, livePres.isLoading)
        assertTrue(livePres.canToggleRunning)

        // 3. When a previously live shell disappears after Stop, retain known metadata and render ended.
        val endedWithCache = TerminalPresentation.project(
            overviewLoaded = true,
            sessionId = shellId,
            session = null,
            tab = null,
            lastKnownSession = liveShell,
        )
        assertEquals("zsh", endedWithCache.title)
        assertEquals("shell", endedWithCache.kindLabel)
        assertEquals(Status.Stopped, endedWithCache.status)
        assertEquals("ended", endedWithCache.statusLabel)
        assertTrue(endedWithCache.isEnded)
        assertEquals(false, endedWithCache.canToggleRunning)

        // 4. Cold unseen ID confirmed absent after destination refresh renders ended without raw ID / unknown / idle.
        val endedCold = TerminalPresentation.project(
            overviewLoaded = true,
            sessionId = "s-ended-cold-1",
            session = null,
            tab = null,
            lastKnownSession = null,
            confirmedAbsent = true,
        )
        assertEquals("Ended session", endedCold.title)
        assertEquals(null, endedCold.kindLabel)
        assertEquals(Status.Stopped, endedCold.status)
        assertEquals("ended", endedCold.statusLabel)
        assertTrue(endedCold.isEnded)
        assertEquals(false, endedCold.canToggleRunning)

        // 5. Cold unseen ID when destination refresh fails stays neutral (does not falsely declare ended).
        val refreshErr = TerminalPresentation.project(
            overviewLoaded = true,
            sessionId = "s-offline-1",
            session = null,
            tab = null,
            lastKnownSession = null,
            confirmedAbsent = false,
            refreshFailed = true,
        )
        assertEquals("Session unavailable", refreshErr.title)
        assertEquals("unavailable", refreshErr.statusLabel)
        assertEquals(false, refreshErr.isEnded)
        assertEquals(false, refreshErr.isLoading)
        assertEquals(false, refreshErr.canToggleRunning)

        // 6. Stopped agent chat that stays in overview remains resumable.
        val stoppedChat = Session(
            kind = SessionKind.Chat,
            title = "Frontman",
            status = SessionStatus(status = Status.Stopped, unread = false),
        )
        val stoppedChatPres = TerminalPresentation.project(
            overviewLoaded = true,
            sessionId = "s-chat-1",
            session = stoppedChat,
            tab = null,
        )
        assertEquals(false, stoppedChatPres.isEnded)
        assertTrue(stoppedChatPres.isStopped)
        assertTrue(stoppedChatPres.canToggleRunning)

        // 7. Mission presentation: stale overview after create stays neutral; confirmed absence or failed refresh behaves truthfully.
        val missionStaleCreate = MissionPresentation.project(
            overviewLoaded = true,
            missionId = "m-new-1",
            mission = null,
            lastKnownMission = null,
            confirmedAbsent = false,
        )
        assertEquals("Loading mission…", missionStaleCreate.title)
        assertEquals("loading", missionStaleCreate.stateLabel)
        assertTrue(missionStaleCreate.isLoading)
        assertEquals(false, missionStaleCreate.isEnded)
        assertEquals(false, missionStaleCreate.canToggleRunning)

        val missionRefreshErr = MissionPresentation.project(
            overviewLoaded = true,
            missionId = "m-offline-1",
            mission = null,
            lastKnownMission = null,
            confirmedAbsent = false,
            refreshFailed = true,
        )
        assertEquals("Mission unavailable", missionRefreshErr.title)
        assertEquals("unavailable", missionRefreshErr.stateLabel)
        assertEquals(false, missionRefreshErr.isEnded)

        val removedMission = MissionPresentation.project(
            overviewLoaded = true,
            missionId = "m-gone-1",
            mission = null,
            lastKnownMission = null,
            confirmedAbsent = true,
        )
        assertEquals("Ended mission", removedMission.title)
        assertEquals("ended", removedMission.stateLabel)
        assertTrue(removedMission.isEnded)
        assertEquals(false, removedMission.canToggleRunning)
    }
}
