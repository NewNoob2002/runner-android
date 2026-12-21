package com.wycstudios.runner.android.ui.missions

import com.wycstudios.runner.android.models.companion.Ask
import com.wycstudios.runner.android.models.companion.Checkout
import com.wycstudios.runner.android.models.companion.FeedContent
import com.wycstudios.runner.android.models.companion.FeedEntry
import com.wycstudios.runner.android.models.companion.Mission
import com.wycstudios.runner.android.models.companion.MissionPhase
import com.wycstudios.runner.android.models.companion.MissionState
import com.wycstudios.runner.android.models.companion.Overview
import com.wycstudios.runner.android.models.companion.Session
import com.wycstudios.runner.android.models.companion.Status
import com.wycstudios.runner.android.stores.MissionFeedState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

sealed interface MissionViewMode {
    data object Feed : MissionViewMode
    data class Agent(val sessionId: String) : MissionViewMode
}

data class MissionPresentation(
    val title: String,
    val stateLabel: String,
    val isEnded: Boolean,
    val isLoading: Boolean,
    val isRunning: Boolean,
    val canToggleRunning: Boolean,
    val crewName: String?,
    val branch: String?,
) {
    companion object {
        /**
         * Matches Runner desktop's Stop vs. Resume mission rule: `runnerd` may keep stored
         * `mission.state == Running` after Stop while `phase == Ended` and all member sessions are
         * `Status.Stopped`. A mission is stoppable only when running, not ended, and at least one
         * member session is live.
         */
        fun isMissionRunning(
            mission: Mission,
            sessions: Map<String, Session>? = null,
        ): Boolean {
            if (mission.state.effective() != MissionState.Running) return false
            if (mission.phase?.effective() == MissionPhase.Ended) return false
            if (sessions == null || mission.members.isEmpty()) return true
            val memberSessions = mission.members.mapNotNull { sessions[it.session] }
            if (memberSessions.isEmpty()) return false
            return memberSessions.any { it.status.status.effective() != Status.Stopped }
        }

        fun project(
            overviewLoaded: Boolean,
            missionId: String,
            mission: Mission?,
            sessions: Map<String, Session>? = null,
            lastKnownMission: Mission? = null,
            confirmedAbsent: Boolean = false,
            refreshFailed: Boolean = false,
        ): MissionPresentation {
            val hasSeenLive = lastKnownMission != null
            val isEnded = overviewLoaded && mission == null && (hasSeenLive || confirmedAbsent)
            val isLoading = mission == null && !isEnded && !refreshFailed
            val effective = mission ?: lastKnownMission
            val running = mission != null && isMissionRunning(mission, sessions)
            val title = mission?.title?.ifBlank { null }
                ?: lastKnownMission?.title?.ifBlank { null }
                ?: when {
                    isEnded -> "Ended mission"
                    isLoading -> "Loading mission…"
                    else -> "Mission unavailable"
                }
            val stateLabel = when {
                isEnded -> "ended"
                isLoading -> "loading"
                mission == null -> "unavailable"
                !running -> MissionState.Stopped.wireValue
                else -> mission.state.wireValue
            }
            return MissionPresentation(
                title = title,
                stateLabel = stateLabel,
                isEnded = isEnded,
                isLoading = isLoading,
                isRunning = running,
                canToggleRunning = mission != null,
                crewName = effective?.crew?.ifBlank { null },
                branch = (effective?.checkout as? Checkout.Git)?.branch?.ifBlank { null },
            )
        }
    }
}

data class MissionMemberOption(
    val handle: String,
    val sessionId: String,
    val lead: Boolean,
    val runtimeLabel: String?,
    val status: Status,
    val statusLabel: String,
    val unread: Boolean,
    val selected: Boolean,
)

data class MissionSwitcherProjection(
    val missionTitle: String,
    val feedSelected: Boolean,
    val feedSubtitle: String,
    val feedHasPendingAsk: Boolean,
    val members: List<MissionMemberOption>,
    val activeMember: MissionMemberOption?,
    val otherViewNeedsYou: Boolean,
    val headerStatus: Status,
    val headerUnread: Boolean,
)

data class DockedAskItem(
    val questionId: String,
    val from: String,
    val prompt: String,
    val choices: List<String>?,
    val timestampLabel: String?,
)

sealed class MissionFeedRow {
    abstract val key: String

    data class MessageRow(
        override val key: String,
        val entryId: String,
        val from: String,
        val isHuman: Boolean,
        val recipients: List<String>,
        val text: String,
        val attachmentCount: Int,
        val timestampLabel: String,
        val isGoal: Boolean = false,
    ) : MissionFeedRow()

    data class AnswerRow(
        override val key: String,
        val entryId: String,
        val from: String,
        val isHuman: Boolean,
        val questionId: String,
        val askerHandle: String?,
        val promptPreview: String?,
        val text: String,
        val timestampLabel: String,
    ) : MissionFeedRow()

    data class ResolvedAskRow(
        override val key: String,
        val entryId: String,
        val from: String,
        val questionId: String,
        val prompt: String,
        val answerText: String,
        val timestampLabel: String,
    ) : MissionFeedRow()

    data class SignalRow(
        override val key: String,
        val entryId: String,
        val signalName: String,
        val summary: String,
        val timestampLabel: String,
    ) : MissionFeedRow()

    data class UnknownRow(
        override val key: String,
        val entryId: String,
        val from: String,
        val rawKind: String?,
        val timestampLabel: String,
    ) : MissionFeedRow()
}

data class MissionFeedProjection(
    val rows: List<MissionFeedRow>,
    val dockedAsks: List<DockedAskItem>,
    val hasOlderHistory: Boolean,
)

object MissionProjector {

    private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

    fun projectFeed(
        mission: Mission?,
        feedState: MissionFeedState?,
        sessions: Map<String, Session>? = null,
        optimisticallyAnsweredIds: Set<String> = emptySet(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): MissionFeedProjection {
        val entries = feedState?.entries.orEmpty()

        val answersByQuestion = LinkedHashMap<String, String>()
        val asksByQuestion = LinkedHashMap<String, FeedEntry>()
        for (entry in entries) {
            when (val content = entry.content) {
                is FeedContent.Ask -> asksByQuestion[content.question] = entry
                is FeedContent.Answer -> answersByQuestion[content.question] = content.text
                else -> Unit
            }
        }

        val dockedAsks = collectDockedAsks(
            mission = mission,
            sessions = sessions,
            feedEntries = entries,
            answeredQuestionIds = answersByQuestion.keys + optimisticallyAnsweredIds,
            asksByQuestion = asksByQuestion,
            zoneId = zoneId,
        )
        val dockedIds = dockedAsks.mapTo(HashSet()) { it.questionId }

        val rows = ArrayList<MissionFeedRow>(entries.size)
        for (entry in entries) {
            val tsLabel = formatTimestamp(entry.ts, zoneId)
            when (val content = entry.content) {
                is FeedContent.Message -> {
                    val isHuman = isHumanHandle(entry.from)
                    rows.add(
                        MissionFeedRow.MessageRow(
                            key = "msg:${entry.id}",
                            entryId = entry.id,
                            from = entry.from,
                            isHuman = isHuman,
                            recipients = entry.to,
                            text = content.text,
                            attachmentCount = content.attachmentCount,
                            timestampLabel = tsLabel,
                        ),
                    )
                }

                is FeedContent.Ask -> {
                    if (content.question in dockedIds) {
                        // Currently docked above the composer to avoid duplicate ask controls.
                        continue
                    }
                    val resolvedAnswer = answersByQuestion[content.question]
                    if (resolvedAnswer != null) {
                        rows.add(
                            MissionFeedRow.ResolvedAskRow(
                                key = "ask:${entry.id}",
                                entryId = entry.id,
                                from = entry.from,
                                questionId = content.question,
                                prompt = content.prompt,
                                answerText = resolvedAnswer,
                                timestampLabel = tsLabel,
                            ),
                        )
                    } else {
                        // Historical ask no longer active on mission.asks and not answered in loaded slice.
                        rows.add(
                            MissionFeedRow.MessageRow(
                                key = "ask_msg:${entry.id}",
                                entryId = entry.id,
                                from = entry.from,
                                isHuman = false,
                                recipients = entry.to,
                                text = content.prompt,
                                attachmentCount = 0,
                                timestampLabel = tsLabel,
                            ),
                        )
                    }
                }

                is FeedContent.Answer -> {
                    val askEntry = asksByQuestion[content.question]
                    val askPrompt = (askEntry?.content as? FeedContent.Ask)?.prompt
                    rows.add(
                        MissionFeedRow.AnswerRow(
                            key = "ans:${entry.id}",
                            entryId = entry.id,
                            from = entry.from,
                            isHuman = isHumanHandle(entry.from),
                            questionId = content.question,
                            askerHandle = askEntry?.from,
                            promptPreview = askPrompt,
                            text = content.text,
                            timestampLabel = tsLabel,
                        ),
                    )
                }

                is FeedContent.Signal -> {
                    when (content.signal) {
                        "mission_goal" -> {
                            val obj = content.payload as? JsonObject
                            val goalText = obj?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (goalText.isNotBlank()) {
                                rows.add(
                                    MissionFeedRow.MessageRow(
                                        key = "goal:${entry.id}",
                                        entryId = entry.id,
                                        from = entry.from,
                                        isHuman = isHumanHandle(entry.from),
                                        recipients = extractSignalRecipients(obj) ?: entry.to,
                                        text = goalText,
                                        attachmentCount = 0,
                                        timestampLabel = tsLabel,
                                        isGoal = true,
                                    ),
                                )
                            } else {
                                rows.add(
                                    MissionFeedRow.SignalRow(
                                        key = "sig:${entry.id}",
                                        entryId = entry.id,
                                        signalName = content.signal,
                                        summary = formatSignalSummary(entry, content),
                                        timestampLabel = tsLabel,
                                    ),
                                )
                            }
                        }

                        "human_said" -> {
                            val obj = content.payload as? JsonObject
                            val text = obj?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (text.isNotBlank()) {
                                rows.add(
                                    MissionFeedRow.MessageRow(
                                        key = "hs:${entry.id}",
                                        entryId = entry.id,
                                        from = "human",
                                        isHuman = true,
                                        recipients = extractSignalRecipients(obj) ?: entry.to,
                                        text = text,
                                        attachmentCount = 0,
                                        timestampLabel = tsLabel,
                                    ),
                                )
                            }
                        }

                        else -> {
                            rows.add(
                                MissionFeedRow.SignalRow(
                                    key = "sig:${entry.id}",
                                    entryId = entry.id,
                                    signalName = content.signal,
                                    summary = formatSignalSummary(entry, content),
                                    timestampLabel = tsLabel,
                                ),
                            )
                        }
                    }
                }

                is FeedContent.Unknown -> {
                    val rawKind = (content.raw["kind"] as? JsonPrimitive)?.contentOrNull
                    rows.add(
                        MissionFeedRow.UnknownRow(
                            key = "unk:${entry.id}",
                            entryId = entry.id,
                            from = entry.from,
                            rawKind = rawKind,
                            timestampLabel = tsLabel,
                        ),
                    )
                }
            }
        }

        return MissionFeedProjection(
            rows = rows,
            dockedAsks = dockedAsks,
            hasOlderHistory = feedState?.beforeCursor != null,
        )
    }

    private fun collectDockedAsks(
        mission: Mission?,
        sessions: Map<String, Session>?,
        feedEntries: List<FeedEntry>,
        answeredQuestionIds: Set<String>,
        asksByQuestion: Map<String, FeedEntry>,
        zoneId: ZoneId,
    ): List<DockedAskItem> {
        val result = LinkedHashMap<String, DockedAskItem>()
        for (ask in mission?.asks.orEmpty()) {
            if (ask.question in answeredQuestionIds) continue
            val ts = asksByQuestion[ask.question]?.ts?.let { formatTimestamp(it, zoneId) }
            result[ask.question] = DockedAskItem(
                questionId = ask.question,
                from = ask.from,
                prompt = ask.prompt,
                choices = ask.choices?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() },
                timestampLabel = ts,
            )
        }
        val includeFeedAsks = mission == null || MissionPresentation.isMissionRunning(mission, sessions)
        if (includeFeedAsks) {
            for (entry in feedEntries) {
                val content = entry.content as? FeedContent.Ask ?: continue
                if (content.question in answeredQuestionIds || content.question in result) continue
                result[content.question] = DockedAskItem(
                    questionId = content.question,
                    from = entry.from,
                    prompt = content.prompt,
                    choices = content.choices?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() },
                    timestampLabel = formatTimestamp(entry.ts, zoneId),
                )
            }
        }
        return result.values.toList()
    }

    fun projectSwitcher(
        mission: Mission?,
        overview: Overview?,
        presentation: MissionPresentation,
        selectedView: MissionViewMode,
        dockedAsks: List<DockedAskItem>,
    ): MissionSwitcherProjection {
        val sessions = overview?.sessions.orEmpty()
        val selectedAgentId = (selectedView as? MissionViewMode.Agent)?.sessionId
        val members = mission?.members.orEmpty().map { member ->
            val session = sessions[member.session]
            val status = session?.status?.status ?: Status.Idle
            val unread = session?.status?.unread ?: false
            MissionMemberOption(
                handle = member.handle,
                sessionId = member.session,
                lead = member.lead,
                runtimeLabel = formatRuntimeDisplay(session?.runtime),
                status = status,
                statusLabel = formatStatusLabel(status),
                unread = unread,
                selected = selectedAgentId == member.session,
            )
        }

        val needsYouAgentsCount = members.count { it.status.effective() == Status.NeedsYou }
        val feedHasPendingAsk = dockedAsks.isNotEmpty()
        val totalNeeds = needsYouAgentsCount + if (feedHasPendingAsk && needsYouAgentsCount == 0) 1 else 0
        val agentCountText = if (members.size == 1) "1 agent" else "${members.size} agents"
        val feedSubtitle = buildString {
            append(agentCountText)
            if (feedHasPendingAsk) {
                append(" · ")
                append(if (dockedAsks.size == 1) "1 ask waiting" else "${dockedAsks.size} asks waiting")
            } else if (needsYouAgentsCount > 0) {
                append(" · ")
                append("$needsYouAgentsCount needs you")
            }
        }

        val activeMember = members.firstOrNull { it.selected }
        val otherViewNeedsYou = when (selectedView) {
            MissionViewMode.Feed -> members.any { it.status.effective() == Status.NeedsYou }
            is MissionViewMode.Agent -> feedHasPendingAsk ||
                members.any { it.sessionId != selectedView.sessionId && it.status.effective() == Status.NeedsYou }
        }

        val headerStatus = when (selectedView) {
            is MissionViewMode.Agent -> activeMember?.status ?: Status.Idle
            MissionViewMode.Feed -> when {
                feedHasPendingAsk || mission?.phase?.effective() == MissionPhase.NeedsYou || totalNeeds > 0 -> Status.NeedsYou
                mission?.phase?.effective() == MissionPhase.Failed || members.any { it.status.effective() == Status.Error } -> Status.Error
                presentation.isEnded || !presentation.isRunning -> Status.Stopped
                mission?.phase?.effective() == MissionPhase.Working ||
                    members.any { it.status.effective() == Status.Working || it.status.effective() == Status.Starting } -> Status.Working
                else -> Status.Idle
            }
        }
        val headerUnread = when (selectedView) {
            is MissionViewMode.Agent -> activeMember?.unread ?: false
            MissionViewMode.Feed -> members.any { it.unread }
        }

        return MissionSwitcherProjection(
            missionTitle = presentation.title,
            feedSelected = selectedView is MissionViewMode.Feed,
            feedSubtitle = feedSubtitle,
            feedHasPendingAsk = feedHasPendingAsk,
            members = members,
            activeMember = activeMember,
            otherViewNeedsYou = otherViewNeedsYou,
            headerStatus = headerStatus,
            headerUnread = headerUnread,
        )
    }

    fun toggleRecipient(current: List<String>, handle: String): List<String> {
        val cleaned = handle.trim().removePrefix("@")
        if (cleaned.isEmpty()) return current
        return if (cleaned in current) current - cleaned else current + cleaned
    }

    fun formatRecipientPill(recipients: List<String>): String = when {
        recipients.isEmpty() -> "Crew"
        recipients.size == 1 -> "@${recipients[0]}"
        else -> "@${recipients[0]} +${recipients.size - 1}"
    }

    fun formatComposerPlaceholder(recipients: List<String>): String = when {
        recipients.isEmpty() -> "Message the crew"
        recipients.size == 1 -> "Message @${recipients[0]}"
        else -> "Message ${recipients.joinToString(", ") { "@$it" }}"
    }

    fun isHumanHandle(handle: String): Boolean =
        handle.equals("human", ignoreCase = true) || handle.equals("you", ignoreCase = true)

    fun formatSenderLabel(from: String): String =
        if (isHumanHandle(from)) "you" else "@${from.removePrefix("@")}"

    fun formatTimestamp(isoTimestamp: String, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val instant = runCatching { Instant.parse(isoTimestamp) }.getOrNull() ?: return ""
        return instant.atZone(zoneId).format(TIME_FORMATTER)
    }

    fun formatRuntimeDisplay(runtime: String?): String? = when (runtime?.lowercase()) {
        null, "" -> null
        "claude", "claude-code", "claude code" -> "Claude Code"
        "codex" -> "Codex"
        "antigravity" -> "Antigravity"
        "pi" -> "Pi"
        else -> runtime.replaceFirstChar { it.uppercase() }
    }

    fun formatStatusLabel(status: Status): String = when (status.effective()) {
        Status.NeedsYou -> "Needs you"
        Status.Working -> "Working"
        Status.Starting -> "Starting"
        Status.Idle -> "Idle"
        Status.Stopped -> "Stopped"
        Status.Error -> "Error"
        is Status.Unrecognized -> "Idle"
    }

    fun formatSignalSummary(entry: FeedEntry, signal: FeedContent.Signal): String {
        val obj = signal.payload as? JsonObject
        val explicitMessage = obj?.get("message")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        if (explicitMessage != null) return explicitMessage

        val actor = if (entry.from.isBlank() || entry.from == "system") null else formatSenderLabel(entry.from)
        val targets = entry.to.takeIf { it.isNotEmpty() }?.joinToString(", ") { "@$it" }
        return when (signal.signal) {
            "mission_start" -> "Mission started"
            "mission_stopped" -> "Mission stopped"
            "mission_reopened" -> "Mission resumed"
            "role_joined" -> {
                val handle = obj?.get("handle")?.jsonPrimitive?.contentOrNull ?: entry.from
                "@${handle.removePrefix("@")} joined the crew"
            }
            "role_removed" -> {
                val handle = obj?.get("handle")?.jsonPrimitive?.contentOrNull ?: entry.from
                "@${handle.removePrefix("@")} left the crew"
            }
            "slot_restarted" -> {
                val handle = obj?.get("handle")?.jsonPrimitive?.contentOrNull ?: entry.from
                "@${handle.removePrefix("@")} restarted"
            }
            "feedEntryTooLarge" -> "This feed entry is too large to send. View it on the host."
            else -> {
                val label = signal.signal.replace('_', ' ').ifBlank { "event" }
                val textSnippet = obj?.get("text")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                buildString {
                    if (actor != null) append(actor).append(' ')
                    append(label)
                    if (targets != null) append(" → ").append(targets)
                    if (textSnippet != null) append(": ").append(textSnippet.take(120))
                }.trim()
            }
        }
    }

    private fun extractSignalRecipients(obj: JsonObject?): List<String>? {
        val target = obj?.get("target") ?: return null
        return when (target) {
            is JsonArray -> target.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.removePrefix("@") }
                .filter { it.isNotBlank() }
            is JsonPrimitive -> target.contentOrNull
                ?.takeIf { it.isNotBlank() && !it.equals("all", ignoreCase = true) && !it.equals("crew", ignoreCase = true) }
                ?.let { listOf(it.removePrefix("@")) }
            else -> null
        }
    }
}
