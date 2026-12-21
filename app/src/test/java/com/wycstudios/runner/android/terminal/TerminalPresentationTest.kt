package com.wycstudios.runner.android.terminal

import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.models.companion.*
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.ui.navigation.AppRouter
import com.wycstudios.runner.android.ui.navigation.Destination
import com.wycstudios.runner.android.ui.terminal.*
import org.junit.Assert.*
import org.junit.Test

class TerminalPresentationTest {
    @Test
    fun reconnectOnlyAfterTransportLoss() {
        val healthy = HostConnectionState.Connected(RouteKind.Lan, Welcome(1, "Host", "1", "macos"))
        assertFalse(healthy.canReconnectTerminal())
        assertFalse(HostConnectionState.Connecting.canReconnectTerminal())
        assertFalse(HostConnectionState.Paused(ClosingReason.Paused).canReconnectTerminal())
        assertFalse(HostConnectionState.Revoked().canReconnectTerminal())
        assertTrue(HostConnectionState.Disconnected.canReconnectTerminal())
        assertTrue(HostConnectionState.Error("Connection aborted").canReconnectTerminal())
    }

    @Test
    fun resolvingTabAfterLaunchKeepsTheSameTerminalDuringRecreation() {
        val opened = Destination.Terminal("host", "shell")
        val resolved = opened.copy(tabId = "tab")
        assertTrue(opened.isSameSession(resolved))
        assertFalse(opened.isSameSession(resolved.copy(hostFingerprint = "another")))
        assertFalse(opened.isSameSession(resolved.copy(sessionId = "another")))
        assertFalse(opened.isSameSession(Destination.Sessions))
    }

    @Test
    fun switchingPanesReplacesTopAndAddingAShellPreservesTheOtherBranch() {
        val router = AppRouter(hasPairedComputers = true, hasSkippedOnboarding = false)
        val first = Destination.Terminal("host", "agent", "tab")
        router.navigate(first)
        val tree = Pane.Split(SplitDirection.Column, listOf(30.0, 70.0), Pane.Leaf("agent"), Pane.Leaf("shell"))
        val second = first.copy(sessionId = tree.sessionIds()[1])
        router.replaceTop(second)
        assertEquals(second, router.state.value.current)
        val changed = tree.splitWith(second.sessionId, "new") as ActionPane.Split
        assertEquals(tree.sizes, changed.sizes)
        assertEquals("agent", (changed.a as ActionPane.Leaf).session)
        val split = changed.b as ActionPane.Split
        assertEquals("shell", (split.a as ActionPane.Leaf).session)
        assertEquals("new", (split.b as ActionPane.Leaf).session)
        router.popBack()
        assertEquals(Destination.Sessions, router.state.value.current)
    }

    @Test
    fun onlyStoppedConversationsOfferResume() {
        fun project(kind: SessionKind, status: Status) = TerminalPresentation.project(
            true, "id", Session(kind, "Title", status = SessionStatus(status = status, unread = false)), null,
        )
        assertNull(project(SessionKind.Shell, Status.Idle).overlay(null))
        assertEquals(TerminalOverlay.Ended, project(SessionKind.Shell, Status.Idle).overlay(ClosedReason.Exited))
        assertEquals(TerminalOverlay.Ended, project(SessionKind.Shell, Status.Stopped).overlay(null))
        assertEquals(TerminalOverlay.Stopped, project(SessionKind.Chat, Status.Stopped).overlay(null))
        assertEquals(TerminalOverlay.Stopped, project(SessionKind.Agent, Status.Working).overlay(ClosedReason.Stopped))
        assertEquals(TerminalOverlay.Ended, project(SessionKind.Chat, Status.Stopped).overlay(ClosedReason.Archived))
    }
}
