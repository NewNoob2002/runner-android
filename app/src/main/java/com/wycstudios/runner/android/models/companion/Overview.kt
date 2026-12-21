package com.wycstudios.runner.android.models.companion

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable(with = MissionStateSerializer::class)
sealed interface MissionState {
    val wireValue: String
    fun effective(): MissionState = if (this is Unrecognized) Stopped else this

    data object Running : MissionState { override val wireValue = "running" }
    data object Stopped : MissionState { override val wireValue = "stopped" }
    data class Unrecognized(override val wireValue: String) : MissionState
}

internal object MissionStateSerializer : WireEnumSerializer<MissionState>(
    serialName = "MissionState",
    known = listOf(MissionState.Running, MissionState.Stopped).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { MissionState.Unrecognized(it) },
)

@Serializable(with = MissionPhaseSerializer::class)
sealed interface MissionPhase {
    val wireValue: String
    fun effective(): MissionPhase = if (this is Unrecognized) Working else this

    data object NeedsYou : MissionPhase { override val wireValue = "needsYou" }
    data object Failed : MissionPhase { override val wireValue = "failed" }
    data object Interrupted : MissionPhase { override val wireValue = "interrupted" }
    data object Working : MissionPhase { override val wireValue = "working" }
    data object Settled : MissionPhase { override val wireValue = "settled" }
    data object Ended : MissionPhase { override val wireValue = "ended" }
    data class Unrecognized(override val wireValue: String) : MissionPhase
}

internal object MissionPhaseSerializer : WireEnumSerializer<MissionPhase>(
    serialName = "MissionPhase",
    known = listOf(
        MissionPhase.NeedsYou,
        MissionPhase.Failed,
        MissionPhase.Interrupted,
        MissionPhase.Working,
        MissionPhase.Settled,
        MissionPhase.Ended,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { MissionPhase.Unrecognized(it) },
)

@Serializable(with = SessionKindSerializer::class)
sealed interface SessionKind {
    val wireValue: String
    fun effective(): SessionKind = if (this is Unrecognized) Chat else this

    data object Chat : SessionKind { override val wireValue = "chat" }
    data object Agent : SessionKind { override val wireValue = "agent" }
    data object Shell : SessionKind { override val wireValue = "shell" }
    data class Unrecognized(override val wireValue: String) : SessionKind
}

internal object SessionKindSerializer : WireEnumSerializer<SessionKind>(
    serialName = "SessionKind",
    known = listOf(SessionKind.Chat, SessionKind.Agent, SessionKind.Shell).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { SessionKind.Unrecognized(it) },
)

@Serializable(with = SplitDirectionSerializer::class)
sealed interface SplitDirection {
    val wireValue: String
    fun effective(): SplitDirection = if (this is Unrecognized) Row else this

    data object Row : SplitDirection { override val wireValue = "row" }
    data object Column : SplitDirection { override val wireValue = "column" }
    data class Unrecognized(override val wireValue: String) : SplitDirection
}

internal object SplitDirectionSerializer : WireEnumSerializer<SplitDirection>(
    serialName = "SplitDirection",
    known = listOf(SplitDirection.Row, SplitDirection.Column).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { SplitDirection.Unrecognized(it) },
)

@Serializable(with = SidebarNodeKindSerializer::class)
sealed interface SidebarNodeKind {
    val wireValue: String
    fun effective(): SidebarNodeKind = if (this is Unrecognized) Tab else this

    data object Project : SidebarNodeKind { override val wireValue = "project" }
    data object Tab : SidebarNodeKind { override val wireValue = "tab" }
    data object Mission : SidebarNodeKind { override val wireValue = "mission" }
    data class Unrecognized(override val wireValue: String) : SidebarNodeKind
}

internal object SidebarNodeKindSerializer : WireEnumSerializer<SidebarNodeKind>(
    serialName = "SidebarNodeKind",
    known = listOf(
        SidebarNodeKind.Project,
        SidebarNodeKind.Tab,
        SidebarNodeKind.Mission,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { SidebarNodeKind.Unrecognized(it) },
)

@Serializable(with = CheckoutKindSerializer::class)
sealed interface CheckoutKind {
    val wireValue: String
    fun effective(): CheckoutKind = if (this is Unrecognized) Main else this

    data object Main : CheckoutKind { override val wireValue = "main" }
    data object Linked : CheckoutKind { override val wireValue = "linked" }
    data class Unrecognized(override val wireValue: String) : CheckoutKind
}

internal object CheckoutKindSerializer : WireEnumSerializer<CheckoutKind>(
    serialName = "CheckoutKind",
    known = listOf(CheckoutKind.Main, CheckoutKind.Linked).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { CheckoutKind.Unrecognized(it) },
)

@Serializable(with = MissingBranchStateSerializer::class)
sealed interface MissingBranchState {
    val wireValue: String
    fun effective(): MissingBranchState = if (this is Unrecognized) Gone else this

    data object Surviving : MissingBranchState { override val wireValue = "surviving" }
    data object Ambiguous : MissingBranchState { override val wireValue = "ambiguous" }
    data object Gone : MissingBranchState { override val wireValue = "gone" }
    data class Unrecognized(override val wireValue: String) : MissingBranchState
}

internal object MissingBranchStateSerializer : WireEnumSerializer<MissingBranchState>(
    serialName = "MissingBranchState",
    known = listOf(
        MissingBranchState.Surviving,
        MissingBranchState.Ambiguous,
        MissingBranchState.Gone,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { MissingBranchState.Unrecognized(it) },
)

@Serializable
data class TerminalPalette(
    val background: List<Int>,
    val foreground: List<Int>,
    val cursor: List<Int>,
    val cursorAccent: List<Int>,
    val selection: List<Int>,
    val ansi: List<List<Int>>,
) {
    init {
        require(background.size == 3 && foreground.size == 3 && cursor.size == 3 &&
            cursorAccent.size == 3 && selection.size == 3 && ansi.size == 16 && ansi.all { it.size == 3 }) {
            "TerminalPalette requires 3-channel RGB tuples and 16 ANSI colors."
        }
    }
}

@Serializable
data class SidebarNode(
    val kind: SidebarNodeKind,
    val id: String,
    val parent: String? = null,
    val position: Long,
    val pinnedPosition: Long? = null,
)

@Serializable
data class Project(
    val id: String,
    val name: String,
)

@Serializable
data class Tab(
    val id: String,
    val project: String? = null,
    val name: String,
    val pinned: Boolean,
    val panes: Pane,
    val shells: List<String>,
)

@Serializable(with = PaneSerializer::class)
sealed class Pane {
    data class Split(
        val split: SplitDirection,
        val sizes: List<Double>,
        val a: Pane,
        val b: Pane,
    ) : Pane() {
        init {
            require(sizes.size == 2) { "Pane.Split requires exactly two sizes." }
        }
    }

    data class Leaf(val session: String?) : Pane()

    data class Unknown(val raw: JsonElement) : Pane()

    fun effective(): Pane = if (this is Unknown) Leaf(null) else this

    fun sessionIds(): List<String> = when (this) {
        is Leaf -> listOfNotNull(session)
        is Split -> a.sessionIds() + b.sessionIds()
        is Unknown -> emptyList()
    }
}

internal object PaneSerializer : KSerializer<Pane> {
    @Serializable
    private data class SplitWire(
        val split: SplitDirection,
        val sizes: List<Double>,
        val a: Pane,
        val b: Pane,
    )

    @Serializable
    private data class LeafWire(
        val session: String? = null,
    )

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("Pane")

    override fun serialize(encoder: Encoder, value: Pane) {
        val jsonEncoder = encoder as JsonEncoder
        val element = when (value) {
            is Pane.Split -> jsonEncoder.json.encodeToJsonElement(
                SplitWire(value.split, value.sizes, value.a, value.b),
            )
            is Pane.Leaf -> jsonEncoder.json.encodeToJsonElement(LeafWire(value.session))
            is Pane.Unknown -> value.raw
        }
        jsonEncoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): Pane {
        val jsonDecoder = decoder as JsonDecoder
        val element = jsonDecoder.decodeJsonElement()
        val obj = element as? JsonObject ?: return Pane.Unknown(element)
        if ("split" in obj) {
            val wire = try {
                jsonDecoder.json.decodeFromJsonElement<SplitWire>(obj)
            } catch (_: Exception) {
                return Pane.Unknown(element)
            }
            if (wire.sizes.size != 2) return Pane.Unknown(element)
            return Pane.Split(wire.split, wire.sizes, wire.a, wire.b)
        }
        if ("session" in obj) {
            val sessionElem = obj["session"]
            return when {
                sessionElem == null || sessionElem is JsonNull -> Pane.Leaf(null)
                sessionElem is JsonPrimitive && sessionElem.isString -> Pane.Leaf(sessionElem.content)
                else -> Pane.Unknown(element)
            }
        }
        return Pane.Unknown(element)
    }
}

@Serializable
data class LinkedChat(
    val sessionId: String,
    val title: String,
    val archived: Boolean,
    val reports: Boolean,
)

@Serializable
data class Member(
    val handle: String,
    val session: String,
    val lead: Boolean,
)

@Serializable
data class Ask(
    val question: String,
    val from: String,
    val prompt: String,
    val choices: List<String>? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Mission(
    val id: String,
    val project: String? = null,
    val title: String,
    val crew: String,
    val state: MissionState,
    val pinned: Boolean,
    val members: List<Member>,
    val asks: List<Ask>,
    val shells: List<String>,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val linkedChat: LinkedChat? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val phase: MissionPhase? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cwd: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val checkout: Checkout? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val removedHandles: List<String> = emptyList(),
)

@Serializable(with = CheckoutSerializer::class)
sealed class Checkout {
    data class Git(
        val top: String,
        val mainCheckout: String,
        val kind: CheckoutKind,
        val managed: Boolean,
        val branch: String? = null,
        val commit: String? = null,
        val missing: Boolean = false,
        val missingBranch: MissingBranchState? = null,
        val candidateBranches: List<String> = emptyList(),
        val autoBase: String? = null,
    ) : Checkout()

    data class Plain(
        val missing: Boolean = false,
    ) : Checkout()

    data class Unknown(val raw: JsonElement) : Checkout()
}

internal object CheckoutSerializer : KSerializer<Checkout> {
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class GitWire(
        val status: String = "git",
        val top: String,
        val mainCheckout: String,
        val kind: CheckoutKind,
        val managed: Boolean,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val branch: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val commit: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val missing: Boolean = false,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val missingBranch: MissingBranchState? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val candidateBranches: List<String> = emptyList(),
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val autoBase: String? = null,
    )

    @Serializable
    private data class PlainWire(
        val status: String = "plain",
        val missing: Boolean = false,
    )

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("Checkout")

    override fun serialize(encoder: Encoder, value: Checkout) {
        val jsonEncoder = encoder as JsonEncoder
        val element = when (value) {
            is Checkout.Git -> jsonEncoder.json.encodeToJsonElement(
                GitWire(
                    top = value.top,
                    mainCheckout = value.mainCheckout,
                    kind = value.kind,
                    managed = value.managed,
                    branch = value.branch,
                    commit = value.commit,
                    missing = value.missing,
                    missingBranch = value.missingBranch,
                    candidateBranches = value.candidateBranches,
                    autoBase = value.autoBase,
                ),
            )
            is Checkout.Plain -> jsonEncoder.json.encodeToJsonElement(PlainWire(missing = value.missing))
            is Checkout.Unknown -> value.raw
        }
        jsonEncoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): Checkout {
        val jsonDecoder = decoder as JsonDecoder
        val element = jsonDecoder.decodeJsonElement()
        val obj = element as? JsonObject
            ?: throw SerializationException("Checkout must be a JSON object.")
        val status = (obj["status"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SerializationException("Checkout requires a string status field.")
        return when (status) {
            "git" -> {
                val wire = jsonDecoder.json.decodeFromJsonElement<GitWire>(obj)
                Checkout.Git(
                    top = wire.top,
                    mainCheckout = wire.mainCheckout,
                    kind = wire.kind,
                    managed = wire.managed,
                    branch = wire.branch,
                    commit = wire.commit,
                    missing = wire.missing,
                    missingBranch = wire.missingBranch,
                    candidateBranches = wire.candidateBranches,
                    autoBase = wire.autoBase,
                )
            }
            "plain" -> {
                val wire = jsonDecoder.json.decodeFromJsonElement<PlainWire>(obj)
                Checkout.Plain(missing = wire.missing)
            }
            else -> Checkout.Unknown(element)
        }
    }
}

@Serializable(with = SessionSerializer::class)
data class Session(
    val kind: SessionKind,
    val title: String,
    val runtime: String? = null,
    val roleHandle: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val cwd: String? = null,
    val status: SessionStatus,
    val checkout: Checkout? = null,
    val resumable: Boolean? = null,
    val titlePinned: Boolean? = null,
    val defaultTitle: String? = null,
)

internal object SessionSerializer : KSerializer<Session> {
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class SessionWire(
        val kind: SessionKind,
        val title: String,
        val runtime: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val roleHandle: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val model: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val effort: String? = null,
        val cwd: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val startupError: StartupError? = null,
        val status: Status,
        val reason: NeedsYouReason? = null,
        val unread: Boolean,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val errorAcknowledged: Boolean = false,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val interruptedSince: Long? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val checkout: Checkout? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val resumable: Boolean? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val titlePinned: Boolean? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val defaultTitle: String? = null,
    )

    override val descriptor: SerialDescriptor = SessionWire.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Session) {
        SessionWire.serializer().serialize(
            encoder,
            SessionWire(
                kind = value.kind,
                title = value.title,
                runtime = value.runtime,
                roleHandle = value.roleHandle,
                model = value.model,
                effort = value.effort,
                cwd = value.cwd,
                startupError = value.status.startupError,
                status = value.status.status,
                reason = value.status.reason,
                unread = value.status.unread,
                errorAcknowledged = value.status.errorAcknowledged,
                interruptedSince = value.status.interruptedSince,
                checkout = value.checkout,
                resumable = value.resumable,
                titlePinned = value.titlePinned,
                defaultTitle = value.defaultTitle,
            ),
        )
    }

    override fun deserialize(decoder: Decoder): Session {
        val wire = SessionWire.serializer().deserialize(decoder)
        return Session(
            kind = wire.kind,
            title = wire.title,
            runtime = wire.runtime,
            roleHandle = wire.roleHandle,
            model = wire.model,
            effort = wire.effort,
            cwd = wire.cwd,
            status = SessionStatus(
                startupError = wire.startupError,
                status = wire.status,
                reason = wire.reason,
                unread = wire.unread,
                errorAcknowledged = wire.errorAcknowledged,
                interruptedSince = wire.interruptedSince,
            ),
            checkout = wire.checkout,
            resumable = wire.resumable,
            titlePinned = wire.titlePinned,
            defaultTitle = wire.defaultTitle,
        )
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Overview(
    val projects: List<Project>,
    val tabs: List<Tab>,
    val missions: List<Mission>,
    val sessions: Map<String, Session>,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val sidebar: List<SidebarNode>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val terminalPalette: TerminalPalette? = null,
) {
    override fun toString(): String = "Overview([redacted])"
}
