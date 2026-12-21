package com.wycstudios.runner.android.ui.missions

import com.wycstudios.runner.android.models.companion.Ask
import com.wycstudios.runner.android.models.companion.FeedContent
import com.wycstudios.runner.android.models.companion.FeedEntry
import com.wycstudios.runner.android.models.companion.Member
import com.wycstudios.runner.android.models.companion.Mission
import com.wycstudios.runner.android.models.companion.MissionPhase
import com.wycstudios.runner.android.models.companion.MissionState
import com.wycstudios.runner.android.models.companion.Overview
import com.wycstudios.runner.android.models.companion.Session
import com.wycstudios.runner.android.models.companion.SessionKind
import com.wycstudios.runner.android.models.companion.SessionStatus
import com.wycstudios.runner.android.models.companion.Status
import com.wycstudios.runner.android.stores.HostStore
import com.wycstudios.runner.android.stores.MissionFeedState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class MissionProjectionTest {

    private fun sampleMission(
        state: MissionState = MissionState.Running,
        phase: MissionPhase? = MissionPhase.Working,
        asks: List<Ask> = emptyList(),
    ): Mission = Mission(
        id = "m-1",
        title = "Search performance",
        crew = "neon trio",
        state = state,
        pinned = false,
        members = listOf(
            Member(handle = "lead", session = "s-lead", lead = true),
            Member(handle = "coder", session = "s-coder", lead = false),
            Member(handle = "reviewer", session = "s-reviewer", lead = false),
        ),
        asks = asks,
        shells = emptyList(),
        phase = phase,
    )

    private fun sampleOverview(
        mission: Mission,
        leadStatus: Status = Status.Working,
        coderStatus: Status = Status.Idle,
        reviewerStatus: Status = Status.Idle,
    ): Overview = Overview(
        projects = emptyList(),
        tabs = emptyList(),
        missions = listOf(mission),
        sessions = mapOf(
            "s-lead" to Session(
                kind = SessionKind.Agent,
                title = "Lead",
                runtime = "claude",
                status = SessionStatus(status = leadStatus, unread = false),
            ),
            "s-coder" to Session(
                kind = SessionKind.Agent,
                title = "Coder",
                runtime = "codex",
                status = SessionStatus(status = coderStatus, unread = false),
            ),
            "s-reviewer" to Session(
                kind = SessionKind.Agent,
                title = "Reviewer",
                runtime = "claude",
                status = SessionStatus(status = reviewerStatus, unread = true),
            ),
        ),
    )

    @Test
    fun projectsMessagesSignalsAttachmentsUnknownsAndDockedAsks() {
        val pendingAsk = Ask(
            question = "q-2",
            from = "lead",
            prompt = "Enable `fastSearch` by default?",
            choices = listOf("Enable it", "Keep it opt-in"),
        )
        val mission = sampleMission(phase = MissionPhase.NeedsYou, asks = listOf(pendingAsk))
        val feedState = MissionFeedState(
            missionId = "m-1",
            beforeCursor = "cursor-page-1",
            following = true,
            hasLoadedPage = true,
            entries = listOf(
                FeedEntry(
                    id = "e-1",
                    ts = "2026-10-20T09:02:00Z",
                    from = "human",
                    to = emptyList(),
                    content = FeedContent.Message("Profile cold search.", attachmentCount = 2),
                ),
                FeedEntry(
                    id = "e-2",
                    ts = "2026-10-20T09:10:00Z",
                    from = "system",
                    to = emptyList(),
                    content = FeedContent.Signal("mission_start", buildJsonObject {}),
                ),
                FeedEntry(
                    id = "e-3",
                    ts = "2026-10-20T09:12:00Z",
                    from = "coder",
                    to = emptyList(),
                    content = FeedContent.Ask("q-1", "Run full suite?", listOf("Yes", "No")),
                ),
                FeedEntry(
                    id = "e-4",
                    ts = "2026-10-20T09:13:00Z",
                    from = "human",
                    to = emptyList(),
                    content = FeedContent.Answer("q-1", "Yes"),
                ),
                FeedEntry(
                    id = "e-5",
                    ts = "2026-10-20T09:41:00Z",
                    from = "reviewer",
                    to = listOf("lead"),
                    content = FeedContent.Message("Cold searches took **61% less time**."),
                ),
                FeedEntry(
                    id = "e-6",
                    ts = "2026-10-20T09:44:00Z",
                    from = "lead",
                    to = emptyList(),
                    content = FeedContent.Ask("q-2", "Enable `fastSearch` by default?", listOf("Enable it", "Keep it opt-in")),
                ),
                FeedEntry(
                    id = "e-7",
                    ts = "2026-10-20T09:45:00Z",
                    from = "coder",
                    to = emptyList(),
                    content = FeedContent.Unknown(buildJsonObject { put("kind", "futureWidget") }),
                ),
            ),
        )

        val projected = MissionProjector.projectFeed(
            mission = mission,
            feedState = feedState,
            zoneId = ZoneOffset.UTC,
        )

        assertTrue(projected.hasOlderHistory)
        // Only q-2 is unanswered and docked; q-1 was answered so it renders inline as ResolvedAskRow.
        assertEquals(1, projected.dockedAsks.size)
        assertEquals("q-2", projected.dockedAsks[0].questionId)
        assertEquals("9:44", projected.dockedAsks[0].timestampLabel)
        assertEquals(listOf("Enable it", "Keep it opt-in"), projected.dockedAsks[0].choices)

        // e-6 is docked, so feed rows exclude e-6 to avoid duplicate ask controls.
        assertEquals(6, projected.rows.size)
        val humanMsg = projected.rows[0] as MissionFeedRow.MessageRow
        assertTrue(humanMsg.isHuman)
        assertEquals(2, humanMsg.attachmentCount)
        assertEquals("9:02", humanMsg.timestampLabel)

        val sig = projected.rows[1] as MissionFeedRow.SignalRow
        assertEquals("Mission started", sig.summary)

        val resolvedAsk = projected.rows[2] as MissionFeedRow.ResolvedAskRow
        assertEquals("q-1", resolvedAsk.questionId)
        assertEquals("Yes", resolvedAsk.answerText)

        val answer = projected.rows[3] as MissionFeedRow.AnswerRow
        assertTrue(answer.isHuman)
        assertEquals("coder", answer.askerHandle)

        val agentMsg = projected.rows[4] as MissionFeedRow.MessageRow
        assertFalse(agentMsg.isHuman)
        assertEquals(listOf("lead"), agentMsg.recipients)

        val unknown = projected.rows[5] as MissionFeedRow.UnknownRow
        assertEquals("futureWidget", unknown.rawKind)

        // Optimistically answering q-2 removes it from the dock immediately.
        val afterOptimistic = MissionProjector.projectFeed(
            mission = mission,
            feedState = feedState,
            optimisticallyAnsweredIds = setOf("q-2"),
            zoneId = ZoneOffset.UTC,
        )
        assertTrue(afterOptimistic.dockedAsks.isEmpty())
    }

    @Test
    fun missionSwitcherComputesOtherViewNeedsYouIndicatorAcrossFeedAndAgents() {
        val pendingAsk = Ask(question = "q-1", from = "lead", prompt = "Ship?", choices = listOf("Yes"))
        val mission = sampleMission(asks = listOf(pendingAsk))
        val overview = sampleOverview(
            mission = mission,
            leadStatus = Status.Working,
            coderStatus = Status.NeedsYou,
            reviewerStatus = Status.Idle,
        )
        val pres = MissionPresentation.project(overviewLoaded = true, missionId = "m-1", mission = mission)
        val docked = listOf(DockedAskItem("q-1", "lead", "Ship?", listOf("Yes"), "9:44"))

        // On Feed while @coder needs approval -> amber dot appears.
        val onFeed = MissionProjector.projectSwitcher(mission, overview, pres, MissionViewMode.Feed, docked)
        assertTrue(onFeed.feedSelected)
        assertNull(onFeed.activeMember)
        assertTrue(onFeed.otherViewNeedsYou)
        assertEquals(Status.NeedsYou, onFeed.headerStatus)

        // On @coder while Feed still has pending ask -> amber dot appears for Feed!
        val onCoder = MissionProjector.projectSwitcher(mission, overview, pres, MissionViewMode.Agent("s-coder"), docked)
        assertFalse(onCoder.feedSelected)
        assertEquals("coder", onCoder.activeMember?.handle)
        assertTrue(onCoder.otherViewNeedsYou)
        assertEquals(Status.NeedsYou, onCoder.headerStatus)

        // On @coder when NO ask is pending and no other agent needs input -> amber dot is false.
        val onCoderNoAsk = MissionProjector.projectSwitcher(
            mission.copy(asks = emptyList()),
            overview,
            pres,
            MissionViewMode.Agent("s-coder"),
            emptyList(),
        )
        assertFalse(onCoderNoAsk.otherViewNeedsYou)

        // On @reviewer when @coder needs input -> amber dot is true!
        val onReviewer = MissionProjector.projectSwitcher(
            mission.copy(asks = emptyList()),
            overview,
            pres,
            MissionViewMode.Agent("s-reviewer"),
            emptyList(),
        )
        assertTrue(onReviewer.otherViewNeedsYou)
    }

    @Test
    fun recipientAddressingTogglesCrewAndSpecificAgentHandles() {
        assertEquals("Crew", MissionProjector.formatRecipientPill(emptyList()))
        assertEquals("Message the crew", MissionProjector.formatComposerPlaceholder(emptyList()))

        val one = MissionProjector.toggleRecipient(emptyList(), "@coder")
        assertEquals(listOf("coder"), one)
        assertEquals("@coder", MissionProjector.formatRecipientPill(one))
        assertEquals("Message @coder", MissionProjector.formatComposerPlaceholder(one))

        val two = MissionProjector.toggleRecipient(one, "reviewer")
        assertEquals(listOf("coder", "reviewer"), two)
        assertEquals("@coder +1", MissionProjector.formatRecipientPill(two))
        assertEquals("Message @coder, @reviewer", MissionProjector.formatComposerPlaceholder(two))

        val backToOne = MissionProjector.toggleRecipient(two, "coder")
        assertEquals(listOf("reviewer"), backToOne)
        assertEquals(emptyList<String>(), MissionProjector.toggleRecipient(backToOne, "reviewer"))
    }

    @Test
    fun hostStoreRetainsMissionDraftsAcrossDisconnectAndClearsTextAfterSend() {
        val scope = TestScope(StandardTestDispatcher())
        val store = HostStore(fingerprint = "fp-1", scope = scope)

        store.updateMissionDraft("m-1", "Check benchmarks", listOf("@coder", "reviewer"))
        val saved = store.missionDrafts.value["m-1"]
        assertEquals("Check benchmarks", saved?.text)
        assertEquals(listOf("coder", "reviewer"), saved?.recipients)

        // Transport disconnect preserves unsent mission drafts.
        store.unbindClient(preserveState = true)
        assertEquals("Check benchmarks", store.missionDrafts.value["m-1"]?.text)
        assertEquals(listOf("coder", "reviewer"), store.missionDrafts.value["m-1"]?.recipients)

        // Clearing text keeps selected recipients for follow-ups.
        store.clearMissionDraftText("m-1")
        assertEquals("", store.missionDrafts.value["m-1"]?.text)
        assertEquals(listOf("coder", "reviewer"), store.missionDrafts.value["m-1"]?.recipients)

        // Full unbind without preserving clears drafts.
        store.unbindClient(preserveState = false)
        assertTrue(store.missionDrafts.value.isEmpty())
    }

    @Test
    fun stoppedMissionWithStoredRunningStateShowsResumeUntilMembersAreLive() {
        val stoppedPhaseMission = sampleMission(
            state = MissionState.Running,
            phase = MissionPhase.Ended,
        )
        val allStoppedOverview = sampleOverview(
            mission = stoppedPhaseMission,
            leadStatus = Status.Stopped,
            coderStatus = Status.Stopped,
            reviewerStatus = Status.Stopped,
        )

        // runnerd keeps stored mission.state == Running while phase == Ended and live_session_count == 0.
        val stoppedPres = MissionPresentation.project(
            overviewLoaded = true,
            missionId = "m-1",
            mission = stoppedPhaseMission,
            sessions = allStoppedOverview.sessions,
        )
        assertFalse(stoppedPres.isRunning)
        assertTrue(stoppedPres.canToggleRunning)
        assertEquals("stopped", stoppedPres.stateLabel)
        val stoppedSwitcher = MissionProjector.projectSwitcher(
            stoppedPhaseMission,
            allStoppedOverview,
            stoppedPres,
            MissionViewMode.Feed,
            emptyList(),
        )
        assertEquals(Status.Stopped, stoppedSwitcher.headerStatus)

        // Even with phase == null, all member sessions Stopped means not running (resumable).
        val nullPhaseMission = sampleMission(state = MissionState.Running, phase = null)
        assertFalse(MissionPresentation.isMissionRunning(nullPhaseMission, allStoppedOverview.sessions))

        // Once resumed with at least one live member session, it becomes stoppable again.
        val resumedMission = sampleMission(state = MissionState.Running, phase = MissionPhase.Working)
        val partialLiveOverview = sampleOverview(
            mission = resumedMission,
            leadStatus = Status.Idle,
            coderStatus = Status.Stopped,
            reviewerStatus = Status.Stopped,
        )
        val resumedPres = MissionPresentation.project(
            overviewLoaded = true,
            missionId = "m-1",
            mission = resumedMission,
            sessions = partialLiveOverview.sessions,
        )
        assertTrue(resumedPres.isRunning)
        assertEquals("running", resumedPres.stateLabel)
    }
}
