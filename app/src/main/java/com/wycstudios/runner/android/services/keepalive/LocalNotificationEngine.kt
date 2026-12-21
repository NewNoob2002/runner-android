package com.wycstudios.runner.android.services.keepalive

import com.wycstudios.runner.android.models.companion.FeedAppended
import com.wycstudios.runner.android.models.companion.FeedContent
import com.wycstudios.runner.android.models.companion.Mission
import com.wycstudios.runner.android.models.companion.MissionPhase
import com.wycstudios.runner.android.models.companion.MissionState
import com.wycstudios.runner.android.models.companion.NeedsYouReason
import com.wycstudios.runner.android.models.companion.Overview
import com.wycstudios.runner.android.models.companion.Status
import com.wycstudios.runner.android.stores.AppPreferences
import com.wycstudios.runner.android.ui.missions.MissionProjector

data class ForegroundView(
    val appInForeground: Boolean = false,
    val hostFingerprint: String? = null,
    val terminalSessionId: String? = null,
    val missionId: String? = null,
    val missionAgentSessionId: String? = null,
) {
    fun isViewingSession(hostFp: String, sessionId: String): Boolean {
        if (!appInForeground || hostFingerprint != hostFp) return false
        return terminalSessionId == sessionId || missionAgentSessionId == sessionId
    }

    fun isViewingMissionFeed(hostFp: String, targetMissionId: String): Boolean {
        if (!appInForeground || hostFingerprint != hostFp) return false
        return missionId == targetMissionId && missionAgentSessionId == null
    }
}

data class LocalNotificationEvent(
    val dedupKey: String,
    val notificationId: Int,
    val channelId: String,
    val categoryLabel: String,
    val title: String,
    val body: String,
    val primaryActionLabel: String,
    val hostFingerprint: String,
    val deepLink: NotificationDeepLink,
)

/**
 * Pure Kotlin notification event detector with per-host baseline seeding, deduplication across
 * repeated Overview/Status/Feed pushes, per-host mute support, and exact foreground suppression.
 */
class LocalNotificationEngine {

    private class HostBaseline {
        var seeded: Boolean = false
        val activeNeedsYouBySession = HashMap<String, String>()
        val seenAskQuestions = HashSet<String>()
        val seenReplyEntryIds = HashSet<String>()
        val missionWasActive = HashMap<String, Boolean>()
        val finishedMissionNotified = HashSet<String>()
        val postedNotificationIds = HashMap<String, MutableSet<Int>>()
    }

    private val lock = Any()
    private val baselines = HashMap<String, HostBaseline>()
    private val mutedHosts = HashSet<String>()

    fun muteHost(hostFingerprint: String) = synchronized(lock) {
        mutedHosts.add(hostFingerprint)
    }

    fun unmuteHost(hostFingerprint: String) = synchronized(lock) {
        mutedHosts.remove(hostFingerprint)
    }

    fun isHostMuted(hostFingerprint: String): Boolean = synchronized(lock) {
        hostFingerprint in mutedHosts
    }

    fun mutedHostFingerprints(): Set<String> = synchronized(lock) {
        mutedHosts.toSet()
    }

    fun resetHost(hostFingerprint: String) {
        synchronized(lock) {
            baselines.remove(hostFingerprint)
        }
    }

    fun onOverview(
        hostFingerprint: String,
        hostName: String,
        overview: Overview,
        prefs: AppPreferences,
        foreground: ForegroundView,
    ): List<LocalNotificationEvent> = synchronized(lock) {
        val state = baselines.getOrPut(hostFingerprint) { HostBaseline() }
        val displayHost = hostName.ifBlank { hostFingerprint.take(9) }

        val missionBySession = HashMap<String, Pair<Mission, String>>()
        for (mission in overview.missions) {
            for (member in mission.members) {
                missionBySession[member.session] = mission to member.handle
            }
        }
        val tabBySession = HashMap<String, Pair<String, String>>()
        for (tab in overview.tabs) {
            for (sid in tab.panes.sessionIds()) {
                tabBySession[sid] = tab.id to tab.name
            }
        }

        if (!state.seeded) {
            state.seeded = true
            for ((sid, session) in overview.sessions) {
                if (session.status.status.effective() == Status.NeedsYou) {
                    state.activeNeedsYouBySession[sid] = needsYouSignature(session.status.reason)
                }
            }
            for (mission in overview.missions) {
                for (ask in mission.asks) {
                    state.seenAskQuestions.add("${mission.id}:${ask.question}")
                }
                val active = isMissionActive(mission, overview)
                state.missionWasActive[mission.id] = active
                if (!active) {
                    state.finishedMissionNotified.add(mission.id)
                }
            }
            return emptyList()
        }

        val hostMuted = hostFingerprint in mutedHosts
        val events = ArrayList<LocalNotificationEvent>()

        // 1. Agent / chat needs approval or input
        val currentSessionIds = overview.sessions.keys
        state.activeNeedsYouBySession.keys.retainAll(currentSessionIds)
        for ((sid, session) in overview.sessions) {
            val isNeedsYou = session.status.status.effective() == Status.NeedsYou
            if (!isNeedsYou) {
                state.activeNeedsYouBySession.remove(sid)
                continue
            }
            val sig = needsYouSignature(session.status.reason)
            val prevSig = state.activeNeedsYouBySession[sid]
            if (prevSig == sig) continue
            state.activeNeedsYouBySession[sid] = sig

            if (!prefs.notifyNeedsYou || hostMuted || foreground.isViewingSession(hostFingerprint, sid)) {
                continue
            }

            val missionMember = missionBySession[sid]
            val tabInfo = tabBySession[sid]
            val dedupKey = "needs_you:$hostFingerprint:$sid:$sig"
            val notifId = notificationIdFor(dedupKey)
            val reasonBody = when (session.status.reason?.effective()) {
                NeedsYouReason.Approval -> "${MissionProjector.formatRuntimeDisplay(session.runtime) ?: "Agent"} is waiting for approval."
                NeedsYouReason.Answer -> "${MissionProjector.formatRuntimeDisplay(session.runtime) ?: "Agent"} is waiting for your answer."
                else -> "${MissionProjector.formatRuntimeDisplay(session.runtime) ?: "Agent"} needs your input."
            }

            val event = if (missionMember != null) {
                val (mission, handle) = missionMember
                LocalNotificationEvent(
                    dedupKey = dedupKey,
                    notificationId = notifId,
                    channelId = NotificationChannels.CHANNEL_NEEDS_YOU,
                    categoryLabel = "Needs approval",
                    title = "${mission.title.ifBlank { "Mission" }} · @$handle",
                    body = reasonBody,
                    primaryActionLabel = "Open terminal",
                    hostFingerprint = hostFingerprint,
                    deepLink = NotificationDeepLink.Mission(
                        hostFingerprint = hostFingerprint,
                        missionId = mission.id,
                        agentSessionId = sid,
                    ),
                )
            } else {
                val label = tabInfo?.second?.ifBlank { null } ?: session.title.ifBlank { "Session" }
                LocalNotificationEvent(
                    dedupKey = dedupKey,
                    notificationId = notifId,
                    channelId = NotificationChannels.CHANNEL_NEEDS_YOU,
                    categoryLabel = "Needs approval",
                    title = "$label · $displayHost",
                    body = reasonBody,
                    primaryActionLabel = "Open terminal",
                    hostFingerprint = hostFingerprint,
                    deepLink = NotificationDeepLink.Terminal(
                        hostFingerprint = hostFingerprint,
                        sessionId = sid,
                        tabId = tabInfo?.first,
                    ),
                )
            }
            state.postedNotificationIds.getOrPut("session:$sid") { LinkedHashSet() }.add(notifId)
            events.add(event)
        }

        // 2. Mission pending asks
        for (mission in overview.missions) {
            for (ask in mission.asks) {
                val askKey = "${mission.id}:${ask.question}"
                if (!state.seenAskQuestions.add(askKey)) continue
                if (!prefs.notifyMissionAsk || hostMuted || foreground.isViewingMissionFeed(hostFingerprint, mission.id)) {
                    continue
                }
                val dedupKey = "mission_ask:$hostFingerprint:$askKey"
                val notifId = notificationIdFor(dedupKey)
                state.postedNotificationIds.getOrPut("mission:${mission.id}:${ask.question}") { LinkedHashSet() }.add(notifId)
                events.add(
                    LocalNotificationEvent(
                        dedupKey = dedupKey,
                        notificationId = notifId,
                        channelId = NotificationChannels.CHANNEL_NEEDS_YOU,
                        categoryLabel = "Mission ask",
                        title = "${mission.title.ifBlank { "Mission" }} · @${ask.from.removePrefix("@")}",
                        body = ask.prompt.trim().take(240),
                        primaryActionLabel = "Open mission",
                        hostFingerprint = hostFingerprint,
                        deepLink = NotificationDeepLink.Mission(
                            hostFingerprint = hostFingerprint,
                            missionId = mission.id,
                            agentSessionId = null,
                        ),
                    ),
                )
            }

            // 3. Mission finished transitions
            val activeNow = isMissionActive(mission, overview)
            val wasActive = state.missionWasActive[mission.id] == true
            state.missionWasActive[mission.id] = activeNow
            if (activeNow) {
                state.finishedMissionNotified.remove(mission.id)
            } else if (wasActive && isMissionFinished(mission, overview) && state.finishedMissionNotified.add(mission.id)) {
                if (prefs.notifyMissionFinished && !hostMuted && !foreground.isViewingMissionFeed(hostFingerprint, mission.id)) {
                    val dedupKey = "mission_done:$hostFingerprint:${mission.id}"
                    val notifId = notificationIdFor(dedupKey)
                    state.postedNotificationIds.getOrPut("mission_done:${mission.id}") { LinkedHashSet() }.add(notifId)
                    events.add(
                        LocalNotificationEvent(
                            dedupKey = dedupKey,
                            notificationId = notifId,
                            channelId = NotificationChannels.CHANNEL_MISSION_DONE,
                            categoryLabel = "Mission finished",
                            title = "${mission.title.ifBlank { "Mission" }} · $displayHost",
                            body = if (mission.state.effective() == MissionState.Stopped) {
                                "Mission stopped."
                            } else {
                                "All crew agents reached idle."
                            },
                            primaryActionLabel = "Open mission",
                            hostFingerprint = hostFingerprint,
                            deepLink = NotificationDeepLink.Mission(
                                hostFingerprint = hostFingerprint,
                                missionId = mission.id,
                                agentSessionId = null,
                            ),
                        ),
                    )
                }
            }
        }

        events
    }

    fun onFeedAppended(
        hostFingerprint: String,
        hostName: String,
        mission: Mission?,
        appended: FeedAppended,
        prefs: AppPreferences,
        foreground: ForegroundView,
    ): List<LocalNotificationEvent> = synchronized(lock) {
        val state = baselines.getOrPut(hostFingerprint) { HostBaseline() }
        val hostMuted = hostFingerprint in mutedHosts
        val missionTitle = mission?.title?.ifBlank { null } ?: "Mission"
        val viewingFeed = foreground.isViewingMissionFeed(hostFingerprint, appended.mission)
        val events = ArrayList<LocalNotificationEvent>()

        for (entry in appended.entries) {
            when (val content = entry.content) {
                is FeedContent.Ask -> {
                    val askKey = "${appended.mission}:${content.question}"
                    if (!state.seenAskQuestions.add(askKey)) continue
                    if (!prefs.notifyMissionAsk || hostMuted || viewingFeed) continue
                    val dedupKey = "mission_ask:$hostFingerprint:$askKey"
                    val notifId = notificationIdFor(dedupKey)
                    state.postedNotificationIds.getOrPut("mission:${appended.mission}:${content.question}") { LinkedHashSet() }.add(notifId)
                    events.add(
                        LocalNotificationEvent(
                            dedupKey = dedupKey,
                            notificationId = notifId,
                            channelId = NotificationChannels.CHANNEL_NEEDS_YOU,
                            categoryLabel = "Mission ask",
                            title = "$missionTitle · @${entry.from.removePrefix("@")}",
                            body = content.prompt.trim().take(240),
                            primaryActionLabel = "Open mission",
                            hostFingerprint = hostFingerprint,
                            deepLink = NotificationDeepLink.Mission(
                                hostFingerprint = hostFingerprint,
                                missionId = appended.mission,
                                agentSessionId = null,
                            ),
                        ),
                    )
                }

                is FeedContent.Message -> {
                    if (MissionProjector.isHumanHandle(entry.from)) continue
                    val mentionsHuman = entry.to.any { MissionProjector.isHumanHandle(it) } ||
                        HUMAN_MENTION_REGEX.containsMatchIn(content.text)
                    if (!mentionsHuman) continue
                    if (!state.seenReplyEntryIds.add(entry.id)) continue
                    if (!prefs.notifyMissionAsk || hostMuted || viewingFeed) continue
                    val dedupKey = "mission_reply:$hostFingerprint:${appended.mission}:${entry.id}"
                    val notifId = notificationIdFor(dedupKey)
                    state.postedNotificationIds.getOrPut("mission_reply:${appended.mission}:${entry.id}") { LinkedHashSet() }.add(notifId)
                    events.add(
                        LocalNotificationEvent(
                            dedupKey = dedupKey,
                            notificationId = notifId,
                            channelId = NotificationChannels.CHANNEL_NEEDS_YOU,
                            categoryLabel = "Mission reply",
                            title = "$missionTitle · @${entry.from.removePrefix("@")}",
                            body = content.text.trim().take(240),
                            primaryActionLabel = "Open mission",
                            hostFingerprint = hostFingerprint,
                            deepLink = NotificationDeepLink.Mission(
                                hostFingerprint = hostFingerprint,
                                missionId = appended.mission,
                                agentSessionId = null,
                            ),
                        ),
                    )
                }

                else -> Unit
            }
        }

        events
    }

    fun notificationIdsToCancelFor(foreground: ForegroundView): List<Int> = synchronized(lock) {
        if (!foreground.appInForeground) return emptyList()
        val fp = foreground.hostFingerprint ?: return emptyList()
        val state = baselines[fp] ?: return emptyList()
        val toRemoveKeys = ArrayList<String>()
        val ids = ArrayList<Int>()

        val viewedSession = foreground.terminalSessionId ?: foreground.missionAgentSessionId
        if (viewedSession != null) {
            val k = "session:$viewedSession"
            state.postedNotificationIds[k]?.let { set ->
                ids.addAll(set)
                toRemoveKeys.add(k)
            }
        }
        val viewedMissionFeed = foreground.missionId?.takeIf { foreground.missionAgentSessionId == null }
        if (viewedMissionFeed != null) {
            val prefixes = listOf(
                "mission:$viewedMissionFeed:",
                "mission_reply:$viewedMissionFeed:",
                "mission_done:$viewedMissionFeed",
            )
            for ((k, set) in state.postedNotificationIds) {
                if (prefixes.any { k == it || k.startsWith(it) }) {
                    ids.addAll(set)
                    toRemoveKeys.add(k)
                }
            }
        }
        for (k in toRemoveKeys) state.postedNotificationIds.remove(k)
        ids
    }

    private fun isMissionActive(mission: Mission, overview: Overview): Boolean {
        if (mission.state.effective() != MissionState.Running) return false
        val phase = mission.phase?.effective()
        if (phase == MissionPhase.Working || phase == MissionPhase.NeedsYou) return true
        if (phase == MissionPhase.Settled || phase == MissionPhase.Ended) return false
        return mission.members.any { member ->
            val st = overview.sessions[member.session]?.status?.status?.effective()
            st == Status.Working || st == Status.Starting || st == Status.NeedsYou
        }
    }

    private fun isMissionFinished(mission: Mission, overview: Overview): Boolean {
        if (mission.asks.isNotEmpty()) return false
        if (mission.state.effective() == MissionState.Stopped) return true
        val phase = mission.phase?.effective()
        if (phase == MissionPhase.Settled || phase == MissionPhase.Ended) return true
        return mission.members.isNotEmpty() && mission.members.all { member ->
            val st = overview.sessions[member.session]?.status?.status?.effective()
            st == Status.Idle || st == Status.Stopped
        }
    }

    private fun needsYouSignature(reason: NeedsYouReason?): String =
        reason?.effective()?.wireValue ?: "any"

    companion object {
        private val HUMAN_MENTION_REGEX = Regex("""(?i)(^|\s)@(human|you)\b""")
        private const val BASE_NOTIFICATION_ID: Int = 20_000

        fun notificationIdFor(dedupKey: String): Int {
            val positiveHash = dedupKey.hashCode() and 0x0FFF_FFFF
            return BASE_NOTIFICATION_ID + (positiveHash % 500_000)
        }
    }
}
