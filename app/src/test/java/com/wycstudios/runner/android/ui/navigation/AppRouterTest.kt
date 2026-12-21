package com.wycstudios.runner.android.ui.navigation

import android.content.Intent
import com.wycstudios.runner.android.isHubReturn
import com.wycstudios.runner.android.services.keepalive.NotificationDeepLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class AppRouterTest {

    private val validSecret = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24) { 0x5A })
    private val validUri = "runner://pair?v=1&fp=2f4b9d0138ac1232931f&k=$validSecret&n=Mac+Studio&lan=192.168.1.42"

    @Test
    fun initialRootRespectsPairedAndSkippedState() {
        assertEquals(
            Destination.FirstLaunch,
            AppRouter(hasPairedComputers = false, hasSkippedOnboarding = false).current,
        )
        assertEquals(
            Destination.Sessions,
            AppRouter(hasPairedComputers = false, hasSkippedOnboarding = true).current,
        )
        assertEquals(
            Destination.Sessions,
            AppRouter(hasPairedComputers = true, hasSkippedOnboarding = false).current,
        )
    }

    @Test
    fun skipOnboardingTransitionsToSessionsRoot() {
        val router = AppRouter(hasPairedComputers = false, hasSkippedOnboarding = false)
        router.skipOnboarding()
        assertEquals(Destination.Sessions, router.current)
        assertFalse(router.state.value.canGoBack)
    }

    @Test
    fun deepLinkOpensConfirmPairingDeduplicatesIntentKeyAndRedactsErrors() {
        val router = AppRouter(hasPairedComputers = false, hasSkippedOnboarding = false)

        val first = router.handlePairingDeepLink(validUri, intentKey = "intent-1")
        assertTrue(first.isSuccess)
        val confirm = router.current as Destination.ConfirmPairingLink
        assertEquals("2f4b 9d01 38ac 1232 931f", confirm.link.fingerprint)
        assertEquals("Mac Studio", confirm.link.name)

        // Popping back and replaying the same intentKey (e.g. Activity recreation) does not re-open.
        assertTrue(router.popBack())
        assertEquals(Destination.FirstLaunch, router.current)
        router.handlePairingDeepLink(validUri, intentKey = "intent-1")
        assertEquals(Destination.FirstLaunch, router.current)

        // Invalid deep link sets a redacted error without leaking secret k=.
        val badUri = "runner://pair?v=99&fp=2f4b9d0138ac1232931f&k=$validSecret&lan=192.168.1.42"
        val badRes = router.handlePairingDeepLink(badUri, intentKey = "intent-2")
        assertTrue(badRes.isFailure)
        val err = router.state.value.deepLinkError
        assertNotNull(err)
        assertFalse(err!!.contains(validSecret))
        router.clearDeepLinkError()
        assertNull(router.state.value.deepLinkError)
    }

    @Test
    fun pairingCompletionAndSessionsStateTransitionsWorkCleanly() {
        val router = AppRouter(hasPairedComputers = true, hasSkippedOnboarding = false)
        val fp = "2f4b 9d01 38ac 1232 931f"

        // Re-pair from ComputerDetail returns to ComputerDetail cleanly.
        router.navigate(Destination.SettingsIndex)
        router.navigate(Destination.Computers)
        router.navigate(Destination.ComputerDetail(fp))
        router.navigate(Destination.QrScanner(expectedFingerprint = fp))
        router.onPairingCompleted(fp, returnToComputerDetail = true)
        assertEquals(Destination.ComputerDetail(fp), router.current)

        // Normal pairing resets to Sessions root.
        router.onPairingCompleted(fp, returnToComputerDetail = false)
        assertEquals(Destination.Sessions, router.current)

        // View switcher, search, project expand/collapse, and mission rollup toggles.
        router.setSessionsView(SessionsView.Active)
        assertEquals(SessionsView.Active, router.state.value.sessionsView)

        router.openSearch()
        router.setSearchQuery("runner")
        assertTrue(router.state.value.searchActive)
        assertEquals("runner", router.state.value.searchQuery)

        router.toggleProjectCollapsed("p1")
        assertTrue("p1" in router.state.value.collapsedProjects)
        router.expandProject("p1")
        assertEquals(SessionsView.Projects, router.state.value.sessionsView)
        assertFalse(router.state.value.searchActive)
        assertFalse("p1" in router.state.value.collapsedProjects)

        router.toggleRollupExpanded("tab:t1")
        assertTrue("tab:t1" in router.state.value.expandedRollups)
        router.toggleRollupExpanded("tab:t1")
        assertFalse("tab:t1" in router.state.value.expandedRollups)
    }

    @Test
    fun onlyExactHubReturnViewIsAccepted() {
        val uri = "runner://hub/sign-in"
        assertTrue(isHubReturn(Intent.ACTION_VIEW, uri, Intent.FLAG_ACTIVITY_NEW_TASK))
        assertFalse(isHubReturn(Intent.ACTION_VIEW, uri, Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        assertFalse(isHubReturn(NotificationDeepLink.ACTION_OPEN_DEEP_LINK, uri, 0))
        assertFalse(isHubReturn(null, uri, 0))
        for (other in listOf(
            null, validUri, "https://hub/sign-in", "runner://hub", "runner://hub:443/sign-in",
            "runner://user@hub/sign-in", "runner://hub/%73ign-in", "runner://hub.example/sign-in",
            "$uri/", "$uri?", "$uri?code=ignored", "$uri#fragment",
        )) {
            assertFalse(isHubReturn(Intent.ACTION_VIEW, other, 0))
        }
    }

    @Test
    fun hubSignInCompletionPreservesPendingRelayConfirmationAndHandlesOnboarding() {
        // FirstLaunch -> Relay-only pairing link -> HubSignIn -> returns to ConfirmPairingLink.
        val relayOnlyUri = "runner://pair?v=1&fp=2f4b9d0138ac1232931f&k=$validSecret&n=Mac+Studio&r=42"
        val router1 = AppRouter(hasPairedComputers = false, hasSkippedOnboarding = false)
        assertTrue(router1.handlePairingDeepLink(relayOnlyUri, intentKey = "relay-1").isSuccess)
        assertTrue(router1.current is Destination.ConfirmPairingLink)
        router1.navigate(Destination.HubSignIn)
        assertEquals(Destination.HubSignIn, router1.current)

        val leftFirstLaunch = router1.onHubSignInCompleted()
        assertFalse(leftFirstLaunch)
        assertTrue(router1.current is Destination.ConfirmPairingLink)

        // FirstLaunch -> HubSignIn directly -> advances to Sessions -> Computers.
        val router2 = AppRouter(hasPairedComputers = false, hasSkippedOnboarding = false)
        router2.navigate(Destination.HubSignIn)
        assertTrue(router2.onHubSignInCompleted())
        assertEquals(listOf(Destination.Sessions, Destination.Computers), router2.state.value.backStack)

        // Settings -> Account -> HubSignIn -> pops back to Account.
        val router3 = AppRouter(hasPairedComputers = true, hasSkippedOnboarding = false)
        router3.navigate(Destination.SettingsIndex)
        router3.navigate(Destination.SettingsAccount)
        router3.navigate(Destination.HubSignIn)
        assertFalse(router3.onHubSignInCompleted())
        assertEquals(Destination.SettingsAccount, router3.current)

        for (router in listOf(router1, router2, router3)) {
            val completed = router.state.value
            assertFalse(router.onHubSignInCompleted())
            assertEquals(completed, router.state.value)
        }
    }

    @Test
    fun createSheetDraftIsScopedToOwnerHostAcrossHostSwitchAndPairing() {
        val fpA = "2f4b 9d01 38ac 1232 931f"
        val fpB = "91a4 7b0e 44cd 8821 0f3a"
        val uriB = "runner://pair?v=1&fp=91a47b0e44cd88210f3a&k=$validSecret&n=Host+B&lan=192.168.1.99"
        val router = AppRouter(hasPairedComputers = true, hasSkippedOnboarding = false)

        // Open A's New Mission draft with folder picker active.
        router.openCreateSheet(CreateSheetDraft.NewMission(hostFingerprint = fpA, crewId = "c1"))
        router.updateCreateSheet { draft ->
            val m = draft as CreateSheetDraft.NewMission
            m.copy(
                title = "Fix API 37 LAN",
                goal = "Request runtime grant",
                folder = "/repos/runner",
                browsingFolders = true,
            )
        }

        // SingleTop deep link for B arrives, user backs out (cancels B) -> A's draft is preserved.
        assertTrue(router.handlePairingDeepLink(uriB, intentKey = "deep-b-1").isSuccess)
        assertTrue(router.current is Destination.ConfirmPairingLink)
        assertTrue(router.popBack())
        assertEquals(Destination.Sessions, router.current)
        val preserved = router.state.value.activeCreateSheet as CreateSheetDraft.NewMission
        assertEquals(fpA, preserved.hostFingerprint)
        assertEquals("/repos/runner", preserved.folder)
        assertTrue(preserved.browsingFolders)

        // Deep link for B arrives and pairing SUCCEEDS -> A's draft is cleared (never leaks onto B).
        assertTrue(router.handlePairingDeepLink(uriB, intentKey = "deep-b-2").isSuccess)
        val confirmB = router.current as Destination.ConfirmPairingLink
        router.onPairingCompleted(fpB, returnToComputerDetail = false, expectedRequestId = confirmB.requestId)
        assertEquals(Destination.Sessions, router.current)
        assertNull(router.state.value.activeCreateSheet)

        // Switching hosts clears draft for different owner while keeping same owner.
        router.openCreateSheet(CreateSheetDraft.NewProject(hostFingerprint = fpB, name = "docs"))
        router.clearCreateSheetIfNotOwnedBy(fpB)
        assertNotNull(router.state.value.activeCreateSheet)
        router.clearCreateSheetIfNotOwnedBy(fpA)
        assertNull(router.state.value.activeCreateSheet)
    }

    @Test
    fun replacingConfirmLinkWithNewLinkInvalidatesStaleCompletionCallback() {
        val fpA = "2f4b 9d01 38ac 1232 931f"
        val fpB = "91a4 7b0e 44cd 8821 0f3a"
        val uriB = "runner://pair?v=1&fp=91a47b0e44cd88210f3a&k=$validSecret&n=Host+B&lan=192.168.1.99"
        val router = AppRouter(hasPairedComputers = false, hasSkippedOnboarding = false)

        assertTrue(router.handlePairingDeepLink(validUri, intentKey = "link-a").isSuccess)
        val confirmA = router.current as Destination.ConfirmPairingLink
        assertEquals(fpA, confirmA.link.fingerprint)

        // Link B replaces pending Link A in place with a distinct requestId.
        assertTrue(router.handlePairingDeepLink(uriB, intentKey = "link-b").isSuccess)
        val confirmB = router.current as Destination.ConfirmPairingLink
        assertEquals(fpB, confirmB.link.fingerprint)
        assertTrue(confirmB.requestId != confirmA.requestId)

        // Stale completion callback from A must NOT dismiss B's confirmation screen.
        router.onPairingCompleted(fpA, returnToComputerDetail = false, expectedRequestId = confirmA.requestId)
        assertEquals(confirmB, router.current)

        // Fresh confirmation for B completes normally.
        router.onPairingCompleted(fpB, returnToComputerDetail = false, expectedRequestId = confirmB.requestId)
        assertEquals(Destination.Sessions, router.current)
    }

    @Test
    fun notificationDeepLinksRouteToTerminalAndMissionAndDeduplicateIntentKeys() {
        val fp = "2f4b 9d01 38ac 1232 931f"
        val parsedTerm = NotificationDeepLink.parseFields(
            kind = NotificationDeepLink.KIND_TERMINAL,
            hostFingerprint = fp,
            sessionId = "s-1",
            tabId = "t-1",
            missionId = null,
            agentSessionId = null,
        )
        assertEquals(NotificationDeepLink.Terminal(fp, "s-1", "t-1"), parsedTerm)

        val parsedMission = NotificationDeepLink.parseFields(
            kind = NotificationDeepLink.KIND_MISSION,
            hostFingerprint = fp,
            sessionId = null,
            tabId = null,
            missionId = "m-1",
            agentSessionId = "s-coder",
        )
        assertEquals(NotificationDeepLink.Mission(fp, "m-1", "s-coder"), parsedMission)
        assertNull(
            NotificationDeepLink.parseFields(
                kind = NotificationDeepLink.KIND_MISSION,
                hostFingerprint = fp,
                sessionId = null,
                tabId = null,
                missionId = "",
                agentSessionId = null,
            ),
        )

        // Cold start from FirstLaunch deep-links straight to Terminal with Sessions on back stack.
        val router = AppRouter(hasPairedComputers = false, hasSkippedOnboarding = false)
        assertTrue(router.handleNotificationDeepLink(parsedTerm!!, intentKey = "notif-1"))
        assertEquals(
            listOf(Destination.Sessions, Destination.Terminal(fp, "s-1", "t-1")),
            router.state.value.backStack,
        )

        // Replaying the same intentKey does not re-navigate after popping back.
        assertTrue(router.popBack())
        assertEquals(Destination.Sessions, router.current)
        assertFalse(router.handleNotificationDeepLink(parsedTerm, intentKey = "notif-1"))
        assertEquals(Destination.Sessions, router.current)

        // Warm deep link to Mission agent sets initialAgentSessionId and allocates distinct requestId.
        assertTrue(router.handleNotificationDeepLink(parsedMission!!, intentKey = "notif-2"))
        val missionAgentDest = router.current as Destination.Mission
        assertEquals(fp, missionAgentDest.hostFingerprint)
        assertEquals("m-1", missionAgentDest.missionId)
        assertEquals("s-coder", missionAgentDest.initialAgentSessionId)
        assertTrue(missionAgentDest.requestId > 0L)

        // Deep link to Mission Feed while already on Mission updates requestId and resets initialAgentSessionId to null.
        val feedTarget = NotificationDeepLink.Mission(fp, "m-1", null)
        assertTrue(router.handleNotificationDeepLink(feedTarget, intentKey = "notif-3"))
        val missionFeedDest = router.current as Destination.Mission
        assertNull(missionFeedDest.initialAgentSessionId)
        assertTrue(missionFeedDest.requestId > missionAgentDest.requestId)

        // Keep-alive ongoing notification tap preserves current Mission screen when already past FirstLaunch.
        assertTrue(router.handleNotificationDeepLink(NotificationDeepLink.Sessions, intentKey = "notif-4"))
        assertEquals(missionFeedDest, router.current)
    }
}
