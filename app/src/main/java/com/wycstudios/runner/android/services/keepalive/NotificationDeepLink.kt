package com.wycstudios.runner.android.services.keepalive

import android.content.Context
import android.content.Intent
import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.MainActivity

sealed interface NotificationDeepLink {
    data object Sessions : NotificationDeepLink

    data class Terminal(
        val hostFingerprint: String,
        val sessionId: String,
        val tabId: String? = null,
    ) : NotificationDeepLink

    data class Mission(
        val hostFingerprint: String,
        val missionId: String,
        val agentSessionId: String? = null,
    ) : NotificationDeepLink

    companion object {
        const val ACTION_OPEN_DEEP_LINK: String = "${BuildConfig.APPLICATION_ID}.action.OPEN_NOTIFICATION_LINK"
        const val EXTRA_KIND: String = "runner_deep_link_kind"
        const val EXTRA_HOST_FP: String = "runner_deep_link_host_fp"
        const val EXTRA_SESSION_ID: String = "runner_deep_link_session_id"
        const val EXTRA_TAB_ID: String = "runner_deep_link_tab_id"
        const val EXTRA_MISSION_ID: String = "runner_deep_link_mission_id"
        const val EXTRA_AGENT_SESSION_ID: String = "runner_deep_link_agent_session_id"
        const val EXTRA_INTENT_KEY: String = "runner_deep_link_intent_key"

        const val KIND_SESSIONS: String = "sessions"
        const val KIND_TERMINAL: String = "terminal"
        const val KIND_MISSION: String = "mission"

        fun parseFields(
            kind: String?,
            hostFingerprint: String?,
            sessionId: String?,
            tabId: String?,
            missionId: String?,
            agentSessionId: String?,
        ): NotificationDeepLink? = when (kind) {
            KIND_SESSIONS -> Sessions
            KIND_TERMINAL -> {
                val fp = hostFingerprint?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                val sid = sessionId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                Terminal(
                    hostFingerprint = fp,
                    sessionId = sid,
                    tabId = tabId?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
            KIND_MISSION -> {
                val fp = hostFingerprint?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                val mid = missionId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                Mission(
                    hostFingerprint = fp,
                    missionId = mid,
                    agentSessionId = agentSessionId?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
            else -> null
        }

        fun fromIntent(intent: Intent?): Pair<NotificationDeepLink, String?>? {
            if (intent == null || intent.action != ACTION_OPEN_DEEP_LINK) return null
            val target = parseFields(
                kind = intent.getStringExtra(EXTRA_KIND),
                hostFingerprint = intent.getStringExtra(EXTRA_HOST_FP),
                sessionId = intent.getStringExtra(EXTRA_SESSION_ID),
                tabId = intent.getStringExtra(EXTRA_TAB_ID),
                missionId = intent.getStringExtra(EXTRA_MISSION_ID),
                agentSessionId = intent.getStringExtra(EXTRA_AGENT_SESSION_ID),
            ) ?: return null
            val key = intent.getStringExtra(EXTRA_INTENT_KEY)
                ?: "${System.identityHashCode(intent)}:${target.hashCode()}"
            return target to key
        }

        fun toIntent(
            context: Context,
            target: NotificationDeepLink,
            intentKey: String,
        ): Intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_DEEP_LINK
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_INTENT_KEY, intentKey)
            when (target) {
                Sessions -> putExtra(EXTRA_KIND, KIND_SESSIONS)
                is Terminal -> {
                    putExtra(EXTRA_KIND, KIND_TERMINAL)
                    putExtra(EXTRA_HOST_FP, target.hostFingerprint)
                    putExtra(EXTRA_SESSION_ID, target.sessionId)
                    target.tabId?.let { putExtra(EXTRA_TAB_ID, it) }
                }
                is Mission -> {
                    putExtra(EXTRA_KIND, KIND_MISSION)
                    putExtra(EXTRA_HOST_FP, target.hostFingerprint)
                    putExtra(EXTRA_MISSION_ID, target.missionId)
                    target.agentSessionId?.let { putExtra(EXTRA_AGENT_SESSION_ID, it) }
                }
            }
        }
    }
}
