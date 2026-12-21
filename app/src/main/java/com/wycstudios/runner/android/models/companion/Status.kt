package com.wycstudios.runner.android.models.companion

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@Serializable(with = StatusSerializer::class)
sealed interface Status {
    val wireValue: String
    fun effective(): Status = if (this is Unrecognized) Idle else this

    data object NeedsYou : Status { override val wireValue = "needsYou" }
    data object Working : Status { override val wireValue = "working" }
    data object Idle : Status { override val wireValue = "idle" }
    data object Starting : Status { override val wireValue = "starting" }
    data object Stopped : Status { override val wireValue = "stopped" }
    data object Error : Status { override val wireValue = "error" }
    data class Unrecognized(override val wireValue: String) : Status
}

internal object StatusSerializer : WireEnumSerializer<Status>(
    serialName = "Status",
    known = listOf(
        Status.NeedsYou,
        Status.Working,
        Status.Idle,
        Status.Starting,
        Status.Stopped,
        Status.Error,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { Status.Unrecognized(it) },
)

@Serializable(with = NeedsYouReasonSerializer::class)
sealed interface NeedsYouReason {
    val wireValue: String
    fun effective(): NeedsYouReason = if (this is Unrecognized) Unknown else this

    data object Approval : NeedsYouReason { override val wireValue = "approval" }
    data object Answer : NeedsYouReason { override val wireValue = "answer" }
    data object Unknown : NeedsYouReason { override val wireValue = "unknown" }
    data class Unrecognized(override val wireValue: String) : NeedsYouReason
}

internal object NeedsYouReasonSerializer : WireEnumSerializer<NeedsYouReason>(
    serialName = "NeedsYouReason",
    known = listOf(
        NeedsYouReason.Approval,
        NeedsYouReason.Answer,
        NeedsYouReason.Unknown,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { NeedsYouReason.Unrecognized(it) },
)

@Serializable
data class StartupError(
    val runtime: String,
    val message: String,
    val output: String,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SessionStatus(
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val startupError: StartupError? = null,
    val status: Status,
    val reason: NeedsYouReason? = null,
    val unread: Boolean,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val errorAcknowledged: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val interruptedSince: Long? = null,
)
