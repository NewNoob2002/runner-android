package com.wycstudios.runner.android.models.companion

import com.wycstudios.runner.android.models.DirectEndpoint
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

@Serializable
data class Hello(
    val versions: List<Int>,
    val client: String,
    val build: String,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Welcome(
    val version: Int,
    val name: String,
    val runnerVersion: String,
    val platform: String,
    val features: List<String> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val lan: DirectEndpoint? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val tailscale: DirectEndpoint? = null,
) {
    val supportsTerminalResume: Boolean
        get() = TERMINAL_RESUME_FEATURE in features
}

@Serializable
data class OverviewRequest(val id: Long)

@Serializable
data class FeedRequest(
    val id: Long,
    val mission: String,
    val before: String? = null,
    val limit: Long,
)

@Serializable
data class MissionRequest(
    val id: Long,
    val mission: String,
)

@Serializable
data class AnswerRequest(
    val id: Long,
    val mission: String,
    val question: String,
    val text: String,
)

@Serializable
data class PostRequest(
    val id: Long,
    val mission: String,
    val to: List<String>,
    val text: String,
)

@Serializable(with = ControlModeSerializer::class)
sealed interface ControlMode {
    val wireValue: String
    fun effective(): ControlMode = if (this is Unrecognized) IfFree else this

    data object Take : ControlMode { override val wireValue = "take" }
    data object IfFree : ControlMode { override val wireValue = "ifFree" }
    data class Unrecognized(override val wireValue: String) : ControlMode
}

internal object ControlModeSerializer : WireEnumSerializer<ControlMode>(
    serialName = "ControlMode",
    known = listOf(ControlMode.Take, ControlMode.IfFree).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { ControlMode.Unrecognized(it) },
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class AttachRequest(
    val id: Long,
    val session: String,
    val cols: Int,
    val rows: Int,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cellWidth: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cellHeight: Int? = null,
    val control: ControlMode,
    val history: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val resume: Long? = null,
) {
    fun historyLines(): Long = history ?: DEFAULT_HISTORY

    fun clampedSize(): Pair<Int, Int> = cols.coerceIn(20, 512) to rows.coerceIn(8, 256)

    fun clampedCellSize(): Pair<Int, Int> = normalizeCellSize(cellWidth ?: 0, cellHeight ?: 0)
}

@Serializable
data class InputRequest(
    val id: Long,
    val session: String,
    val data: TerminalBytes,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ViewportRequest(
    val id: Long,
    val session: String,
    val cols: Int,
    val rows: Int,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cellWidth: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val cellHeight: Int? = null,
) {
    fun clampedSize(): Pair<Int, Int> = cols.coerceIn(20, 512) to rows.coerceIn(8, 256)

    fun clampedCellSize(): Pair<Int, Int> = normalizeCellSize(cellWidth ?: 0, cellHeight ?: 0)
}

fun normalizeCellSize(width: Int, height: Int): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 0 to 0
    return width.coerceAtMost(1024) to height.coerceAtMost(1024)
}

@Serializable
data class SessionRequest(
    val id: Long,
    val session: String,
)

@Serializable
data class PingRequest(val id: Long)

@Serializable
data class Pong(val id: Long)

data class UnknownRequest(
    val requestType: String,
    val id: Long,
    val extensions: Extensions = emptyMap(),
) {
    fun response(): HostMessage.Error = HostMessage.Error(
        ErrorMessage(
            id = id,
            code = ErrorCode.UnknownRequest,
            message = "The host does not serve that request.",
        ),
    )

    override fun toString(): String = "UnknownRequest(type=$requestType, id=$id, [redacted])"
}

data class UnknownPush(
    val pushType: String,
    val extensions: Extensions = emptyMap(),
) {
    override fun toString(): String = "UnknownPush(type=$pushType, [redacted])"
}

@Serializable
data class ResultMessage(
    val id: Long,
    val result: JsonElement,
) {
    override fun toString(): String = "ResultMessage(id=$id, [redacted])"
}

@Serializable(with = StatusPushSerializer::class)
data class StatusPush(
    val session: String,
    val status: SessionStatus,
)

internal object StatusPushSerializer : KSerializer<StatusPush> {
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class Wire(
        val session: String,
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

    override val descriptor: SerialDescriptor = Wire.serializer().descriptor

    override fun serialize(encoder: Encoder, value: StatusPush) {
        Wire.serializer().serialize(
            encoder,
            Wire(
                session = value.session,
                startupError = value.status.startupError,
                status = value.status.status,
                reason = value.status.reason,
                unread = value.status.unread,
                errorAcknowledged = value.status.errorAcknowledged,
                interruptedSince = value.status.interruptedSince,
            ),
        )
    }

    override fun deserialize(decoder: Decoder): StatusPush {
        val wire = Wire.serializer().deserialize(decoder)
        return StatusPush(
            session = wire.session,
            status = SessionStatus(
                startupError = wire.startupError,
                status = wire.status,
                reason = wire.reason,
                unread = wire.unread,
                errorAcknowledged = wire.errorAcknowledged,
                interruptedSince = wire.interruptedSince,
            ),
        )
    }
}

@Serializable
data class FeedPage(
    val entries: List<FeedEntry>,
    val before: String? = null,
)

@Serializable
data class FeedAppended(
    val mission: String,
    val entries: List<FeedEntry>,
)

@Serializable(with = FeedEntrySerializer::class)
data class FeedEntry(
    val id: String,
    val ts: String,
    val from: String,
    val to: List<String>,
    val content: FeedContent,
)

sealed class FeedContent {
    data class Message(
        val text: String,
        val attachmentCount: Int = 0,
    ) : FeedContent()

    data class Ask(
        val question: String,
        val prompt: String,
        val choices: List<String>? = null,
    ) : FeedContent()

    data class Answer(
        val question: String,
        val text: String,
    ) : FeedContent()

    data class Signal(
        val signal: String,
        val payload: JsonElement,
    ) : FeedContent()

    data class Unknown(
        val raw: JsonObject,
    ) : FeedContent()
}

internal object FeedEntrySerializer : KSerializer<FeedEntry> {
    private val ENVELOPE_KEYS = setOf("id", "ts", "from", "to")

    @Serializable
    private data class MessageFields(val text: String, val attachmentCount: Int = 0)

    @Serializable
    private data class AskFields(val question: String, val prompt: String, val choices: List<String>? = null)

    @Serializable
    private data class AnswerFields(val question: String, val text: String)

    @Serializable
    private data class SignalFields(val signal: String, val payload: JsonElement)

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("FeedEntry")

    override fun serialize(encoder: Encoder, value: FeedEntry) {
        val jsonEncoder = encoder as JsonEncoder
        val obj = buildJsonObject {
            put("id", value.id)
            put("ts", value.ts)
            put("from", value.from)
            put("to", jsonEncoder.json.encodeToJsonElement(value.to))
            when (val c = value.content) {
                is FeedContent.Message -> {
                    put("kind", "message")
                    put("text", c.text)
                    if (c.attachmentCount != 0) put("attachmentCount", c.attachmentCount)
                }
                is FeedContent.Ask -> {
                    put("kind", "ask")
                    put("question", c.question)
                    put("prompt", c.prompt)
                    put("choices", jsonEncoder.json.encodeToJsonElement(c.choices))
                }
                is FeedContent.Answer -> {
                    put("kind", "answer")
                    put("question", c.question)
                    put("text", c.text)
                }
                is FeedContent.Signal -> {
                    put("kind", "signal")
                    put("signal", c.signal)
                    put("payload", c.payload)
                }
                is FeedContent.Unknown -> {
                    for ((k, v) in c.raw) {
                        if (k !in ENVELOPE_KEYS) put(k, v)
                    }
                }
            }
        }
        jsonEncoder.encodeJsonElement(obj)
    }

    override fun deserialize(decoder: Decoder): FeedEntry {
        val jsonDecoder = decoder as JsonDecoder
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject
            ?: throw SerializationException("FeedEntry must be a JSON object.")
        val id = (obj["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SerializationException("FeedEntry requires string id.")
        val ts = (obj["ts"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SerializationException("FeedEntry requires string ts.")
        val from = (obj["from"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SerializationException("FeedEntry requires string from.")
        val to = jsonDecoder.json.decodeFromJsonElement<List<String>>(
            obj["to"] ?: throw SerializationException("FeedEntry requires to."),
        )
        val remainder = JsonObject(obj.filterKeys { it !in ENVELOPE_KEYS })
        val kind = (remainder["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val content: FeedContent = when (kind) {
            "message" -> {
                val f = jsonDecoder.json.decodeFromJsonElement<MessageFields>(remainder)
                FeedContent.Message(f.text, f.attachmentCount)
            }
            "ask" -> {
                val f = jsonDecoder.json.decodeFromJsonElement<AskFields>(remainder)
                FeedContent.Ask(f.question, f.prompt, f.choices)
            }
            "answer" -> {
                val f = jsonDecoder.json.decodeFromJsonElement<AnswerFields>(remainder)
                FeedContent.Answer(f.question, f.text)
            }
            "signal" -> {
                val f = jsonDecoder.json.decodeFromJsonElement<SignalFields>(remainder)
                FeedContent.Signal(f.signal, f.payload)
            }
            else -> FeedContent.Unknown(remainder)
        }
        return FeedEntry(id = id, ts = ts, from = from, to = to, content = content)
    }
}

@Serializable
data class Snapshot(
    val session: String,
    val seq: Long,
    val cols: Int,
    val rows: Int,
    val cellWidth: Int = 0,
    val cellHeight: Int = 0,
    val data: TerminalBytes,
    val more: Boolean,
    @Serializable(with = SingleCharSerializer::class)
    val precedingChar: String? = null,
    val unfinishedLen: Int = 0,
) {
    init {
        require(unfinishedLen >= 0) { "unfinishedLen must be non-negative." }
    }

    override fun toString(): String = "Snapshot(session=$session, seq=$seq, cols=$cols, rows=$rows, [redacted])"
}

@Serializable
data class Output(
    val session: String,
    val seq: Long,
    val data: TerminalBytes,
) {
    override fun toString(): String = "Output(session=$session, seq=$seq, [redacted])"
}

@Serializable
data class Resized(
    val session: String,
    val seq: Long,
    val cols: Int,
    val rows: Int,
    val cellWidth: Int = 0,
    val cellHeight: Int = 0,
    val controller: Controller,
)

@Serializable(with = ControllerSerializer::class)
sealed class Controller {
    data object You : Controller()
    data object Desktop : Controller()
    data class Browser(val name: String) : Controller()
    data object None : Controller()
    data class Unknown(val raw: JsonElement) : Controller()

    fun effective(): Controller = if (this is Unknown) None else this
}

internal object ControllerSerializer : KSerializer<Controller> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("Controller")

    override fun serialize(encoder: Encoder, value: Controller) {
        val jsonEncoder = encoder as JsonEncoder
        val element = when (value) {
            Controller.You -> buildJsonObject { put("kind", "you") }
            Controller.Desktop -> buildJsonObject { put("kind", "desktop") }
            is Controller.Browser -> buildJsonObject {
                put("kind", "browser")
                put("name", value.name)
            }
            Controller.None -> buildJsonObject { put("kind", "none") }
            is Controller.Unknown -> value.raw
        }
        jsonEncoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): Controller {
        val jsonDecoder = decoder as JsonDecoder
        val element = jsonDecoder.decodeJsonElement()
        val obj = element as? JsonObject ?: return Controller.Unknown(element)
        return when ((obj["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content) {
            "you" -> Controller.You
            "desktop" -> Controller.Desktop
            "browser" -> {
                val name = (obj["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: return Controller.Unknown(element)
                Controller.Browser(name)
            }
            "none" -> Controller.None
            else -> Controller.Unknown(element)
        }
    }
}

@Serializable(with = ClosedReasonSerializer::class)
sealed interface ClosedReason {
    val wireValue: String
    fun effective(): ClosedReason = if (this is Unrecognized) Unknown else this

    data object Exited : ClosedReason { override val wireValue = "exited" }
    data object Stopped : ClosedReason { override val wireValue = "stopped" }
    data object Archived : ClosedReason { override val wireValue = "archived" }
    data object Unknown : ClosedReason { override val wireValue = "unknown" }
    data class Unrecognized(override val wireValue: String) : ClosedReason
}

internal object ClosedReasonSerializer : WireEnumSerializer<ClosedReason>(
    serialName = "ClosedReason",
    known = listOf(
        ClosedReason.Exited,
        ClosedReason.Stopped,
        ClosedReason.Archived,
        ClosedReason.Unknown,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { ClosedReason.Unrecognized(it) },
)

@Serializable
data class Closed(
    val session: String,
    val reason: ClosedReason,
)

@Serializable(with = ClosingReasonSerializer::class)
sealed interface ClosingReason {
    val wireValue: String
    fun effective(): ClosingReason = if (this is Unrecognized) Unknown else this

    data object Paused : ClosingReason { override val wireValue = "paused" }
    data object RouteDisabled : ClosingReason { override val wireValue = "routeDisabled" }
    data object Unknown : ClosingReason { override val wireValue = "unknown" }
    data class Unrecognized(override val wireValue: String) : ClosingReason
}

internal object ClosingReasonSerializer : WireEnumSerializer<ClosingReason>(
    serialName = "ClosingReason",
    known = listOf(
        ClosingReason.Paused,
        ClosingReason.RouteDisabled,
        ClosingReason.Unknown,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { ClosingReason.Unrecognized(it) },
)

@Serializable
data class Closing(
    val reason: ClosingReason,
)

@Serializable
data class ClipboardPush(
    val session: String,
    val target: String,
    val text: String,
    val offset: Long = 0L,
    val more: Boolean = false,
) {
    override fun toString(): String =
        "ClipboardPush(session=$session, target=$target, offset=$offset, more=$more, [redacted])"
}

@Serializable(with = ClientMessageSerializer::class)
sealed class ClientMessage {
    fun requestId(): Long? = when (this) {
        is HelloMessage -> null
        is Overview -> request.id
        is Feed -> request.id
        is Follow -> request.id
        is Unfollow -> request.id
        is Answer -> request.id
        is Post -> request.id
        is Attach -> request.id
        is Input -> request.id
        is TakeControl -> request.id
        is Viewport -> request.id
        is Detach -> request.id
        is Ping -> request.id
        is Unknown -> request.id
        is Action -> request.id
    }

    override fun toString(): String = "ClientMessage(id=${requestId()}, [redacted])"

    data class HelloMessage(val request: Hello) : ClientMessage() { override fun toString() = super.toString() }
    data class Overview(val request: OverviewRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Feed(val request: FeedRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Follow(val request: MissionRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Unfollow(val request: MissionRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Answer(val request: AnswerRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Post(val request: PostRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Attach(val request: AttachRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Input(val request: InputRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class TakeControl(val request: ViewportRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Viewport(val request: ViewportRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Detach(val request: SessionRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Ping(val request: PingRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Unknown(val request: UnknownRequest) : ClientMessage() { override fun toString() = super.toString() }
    data class Action(val request: ActionRequest) : ClientMessage() { override fun toString() = super.toString() }

    companion object {
        fun encodeToBytes(message: ClientMessage): ByteArray =
            CompanionJson.encodeToString(ClientMessage.serializer(), message).toByteArray(Charsets.UTF_8)

        fun decode(bytes: ByteArray): Result<ClientMessage> {
            val element = try {
                CompanionJson.parseToJsonElement(bytes.toString(Charsets.UTF_8))
            } catch (_: Exception) {
                return Result.failure(
                    CompanionErrorException(badRequest(null, "A companion message must be valid JSON.")),
                )
            }
            return decodeElement(element)
        }

        internal fun decodeElement(element: JsonElement): Result<ClientMessage> {
            val obj = element as? JsonObject ?: return Result.failure(
                CompanionErrorException(badRequest(null, "A companion message must be a JSON object.")),
            )
            val rawId = parseNonNegativeLong(obj["id"])
            val type = (obj["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return Result.failure(
                CompanionErrorException(badRequest(rawId, "A companion message requires a string type.")),
            )
            val id = if (type == "hello") null else rawId
            if (type != "hello" && id == null) {
                return Result.failure(
                    CompanionErrorException(badRequest(null, "A request requires a numeric id.")),
                )
            }
            val body = JsonObject(obj.filterKeys { it != "type" })
            return try {
                val msg: ClientMessage = when (type) {
                    "hello" -> {
                        validateU32Array(body["versions"])
                        ClientMessage.HelloMessage(CompanionJson.decodeFromJsonElement(body))
                    }
                    "overview" -> ClientMessage.Overview(CompanionJson.decodeFromJsonElement(body))
                    "feed" -> {
                        validateU32(body["limit"])
                        ClientMessage.Feed(CompanionJson.decodeFromJsonElement(body))
                    }
                    "follow" -> ClientMessage.Follow(CompanionJson.decodeFromJsonElement(body))
                    "unfollow" -> ClientMessage.Unfollow(CompanionJson.decodeFromJsonElement(body))
                    "answer" -> ClientMessage.Answer(CompanionJson.decodeFromJsonElement(body))
                    "post" -> ClientMessage.Post(CompanionJson.decodeFromJsonElement(body))
                    "attach" -> {
                        validateU16(body["cols"])
                        validateU16(body["rows"])
                        validateOptionalU16(body["cellWidth"])
                        validateOptionalU16(body["cellHeight"])
                        validateOptionalU32(body["history"])
                        validateOptionalU64(body["resume"])
                        ClientMessage.Attach(CompanionJson.decodeFromJsonElement(body))
                    }
                    "input" -> ClientMessage.Input(CompanionJson.decodeFromJsonElement(body))
                    "takeControl" -> {
                        validateU16(body["cols"])
                        validateU16(body["rows"])
                        validateOptionalU16(body["cellWidth"])
                        validateOptionalU16(body["cellHeight"])
                        ClientMessage.TakeControl(CompanionJson.decodeFromJsonElement(body))
                    }
                    "viewport" -> {
                        validateU16(body["cols"])
                        validateU16(body["rows"])
                        validateOptionalU16(body["cellWidth"])
                        validateOptionalU16(body["cellHeight"])
                        ClientMessage.Viewport(CompanionJson.decodeFromJsonElement(body))
                    }
                    "detach" -> ClientMessage.Detach(CompanionJson.decodeFromJsonElement(body))
                    "ping" -> ClientMessage.Ping(CompanionJson.decodeFromJsonElement(body))
                    in ActionRequest.NAMES -> ClientMessage.Action(decodeAction(type, body))
                    else -> ClientMessage.Unknown(
                        UnknownRequest(
                            requestType = type,
                            id = id!!,
                            extensions = body.filterKeys { it != "id" },
                        ),
                    )
                }
                Result.success(msg)
            } catch (_: Exception) {
                Result.failure(
                    CompanionErrorException(badRequest(id, "$type: invalid request fields.")),
                )
            }
        }

        private fun decodeAction(type: String, body: JsonObject): ActionRequest = when (type) {
            "role" -> CompanionJson.decodeFromJsonElement<ActionRequest.Role>(body)
            "crew" -> CompanionJson.decodeFromJsonElement<ActionRequest.Crew>(body)
            "createRole" -> CompanionJson.decodeFromJsonElement<ActionRequest.CreateRole>(body)
            "updateRole" -> CompanionJson.decodeFromJsonElement<ActionRequest.UpdateRole>(body)
            "deleteRole" -> CompanionJson.decodeFromJsonElement<ActionRequest.DeleteRole>(body)
            "createCrew" -> CompanionJson.decodeFromJsonElement<ActionRequest.CreateCrew>(body)
            "updateCrew" -> CompanionJson.decodeFromJsonElement<ActionRequest.UpdateCrew>(body)
            "deleteCrew" -> CompanionJson.decodeFromJsonElement<ActionRequest.DeleteCrew>(body)
            "addSlot" -> CompanionJson.decodeFromJsonElement<ActionRequest.AddSlot>(body)
            "updateSlot" -> CompanionJson.decodeFromJsonElement<ActionRequest.UpdateSlot>(body)
            "removeSlot" -> CompanionJson.decodeFromJsonElement<ActionRequest.RemoveSlot>(body)
            "reorderSlots" -> CompanionJson.decodeFromJsonElement<ActionRequest.ReorderSlots>(body)
            "runtimeTaskStart" -> CompanionJson.decodeFromJsonElement<ActionRequest.RuntimeTaskStart>(body)
            "runtimeTask" -> CompanionJson.decodeFromJsonElement<ActionRequest.RuntimeTask>(body)
            "catalog" -> CompanionJson.decodeFromJsonElement<ActionRequest.Catalog>(body)
            "usage" -> CompanionJson.decodeFromJsonElement<ActionRequest.Usage>(body)
            "folders" -> CompanionJson.decodeFromJsonElement<ActionRequest.Folders>(body)
            "startChat" -> {
                validateU16(body["cols"])
                validateU16(body["rows"])
                CompanionJson.decodeFromJsonElement<ActionRequest.StartChat>(body)
            }
            "startShell" -> {
                validateU16(body["cols"])
                validateU16(body["rows"])
                CompanionJson.decodeFromJsonElement<ActionRequest.StartShell>(body)
            }
            "stop" -> CompanionJson.decodeFromJsonElement<ActionRequest.Stop>(body)
            "markViewed" -> CompanionJson.decodeFromJsonElement<ActionRequest.MarkViewed>(body)
            "resume" -> {
                validateU16(body["cols"])
                validateU16(body["rows"])
                CompanionJson.decodeFromJsonElement<ActionRequest.Resume>(body)
            }
            "restart" -> {
                validateU16(body["cols"])
                validateU16(body["rows"])
                CompanionJson.decodeFromJsonElement<ActionRequest.Restart>(body)
            }
            "fork" -> {
                validateU16(body["cols"])
                validateU16(body["rows"])
                CompanionJson.decodeFromJsonElement<ActionRequest.Fork>(body)
            }
            "close" -> CompanionJson.decodeFromJsonElement<ActionRequest.Close>(body)
            "rename" -> CompanionJson.decodeFromJsonElement<ActionRequest.Rename>(body)
            "archive" -> CompanionJson.decodeFromJsonElement<ActionRequest.Archive>(body)
            "layout" -> CompanionJson.decodeFromJsonElement<ActionRequest.Layout>(body)
            "pin" -> CompanionJson.decodeFromJsonElement<ActionRequest.Pin>(body)
            "move" -> CompanionJson.decodeFromJsonElement<ActionRequest.Move>(body)
            "reorderPinned" -> CompanionJson.decodeFromJsonElement<ActionRequest.ReorderPinned>(body)
            "createProject" -> CompanionJson.decodeFromJsonElement<ActionRequest.CreateProject>(body)
            "updateProject" -> decodeUpdateProject(body)
            "deleteProject" -> CompanionJson.decodeFromJsonElement<ActionRequest.DeleteProject>(body)
            "startMission" -> {
                validateU16(body["cols"])
                validateU16(body["rows"])
                CompanionJson.decodeFromJsonElement<ActionRequest.StartMission>(body)
            }
            "stopMission" -> CompanionJson.decodeFromJsonElement<ActionRequest.StopMission>(body)
            "resumeMission" -> {
                validateU16(body["cols"])
                validateU16(body["rows"])
                CompanionJson.decodeFromJsonElement<ActionRequest.ResumeMission>(body)
            }
            "linkMission" -> CompanionJson.decodeFromJsonElement<ActionRequest.LinkMission>(body)
            "unlinkMission" -> CompanionJson.decodeFromJsonElement<ActionRequest.UnlinkMission>(body)
            "addMissionRole" -> {
                validateU16(body["cols"])
                validateU16(body["rows"])
                CompanionJson.decodeFromJsonElement<ActionRequest.AddMissionRole>(body)
            }
            "removeMissionRole" -> CompanionJson.decodeFromJsonElement<ActionRequest.RemoveMissionRole>(body)
            "worktreeCheckout" -> CompanionJson.decodeFromJsonElement<ActionRequest.WorktreeCheckout>(body)
            "worktreeList" -> CompanionJson.decodeFromJsonElement<ActionRequest.WorktreeList>(body)
            "worktreeBranches" -> CompanionJson.decodeFromJsonElement<ActionRequest.WorktreeBranches>(body)
            "worktreeCheck" -> CompanionJson.decodeFromJsonElement<ActionRequest.WorktreeCheck>(body)
            "worktreeArchivePreview" -> CompanionJson.decodeFromJsonElement<ActionRequest.WorktreeArchivePreview>(body)
            "worktreeRemove" -> CompanionJson.decodeFromJsonElement<ActionRequest.WorktreeRemove>(body)
            else -> throw SerializationException("Unknown action type: $type")
        }

        private fun decodeUpdateProject(body: JsonObject): ActionRequest.UpdateProject {
            val id = parseNonNegativeLong(body["id"])
                ?: throw SerializationException("updateProject requires numeric id.")
            val project = (body["project"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw SerializationException("updateProject requires project.")
            val name = when (val elem = body["name"]) {
                null, is JsonNull -> null
                is JsonPrimitive -> elem.takeIf { it.isString }?.content
                    ?: throw SerializationException("updateProject name must be string or null.")
                else -> throw SerializationException("updateProject name must be string or null.")
            }
            val path: FieldPatch<String?> = if ("path" !in body) {
                FieldPatch.Unchanged
            } else {
                when (val elem = body["path"]) {
                    null, is JsonNull -> FieldPatch.Set(null)
                    is JsonPrimitive -> FieldPatch.Set(
                        elem.takeIf { it.isString }?.content
                            ?: throw SerializationException("updateProject path must be string or null."),
                    )
                    else -> throw SerializationException("updateProject path must be string or null.")
                }
            }
            return ActionRequest.UpdateProject(id = id, project = project, name = name, path = path)
        }

        private fun badRequest(id: Long?, message: String): ErrorMessage =
            ErrorMessage(id = id, code = ErrorCode.BadRequest, message = message)

        private fun parseNonNegativeLong(element: JsonElement?): Long? {
            val primitive = element as? JsonPrimitive ?: return null
            if (primitive.isString || primitive.booleanOrNull != null) return null
            val v = primitive.longOrNull ?: return null
            return v.takeIf { it >= 0L }
        }

        private fun validateU16(element: JsonElement?) {
            val v = parseNonNegativeLong(element)
            if (v == null || v !in 0L..65535L) throw SerializationException("Expected u16.")
        }

        private fun validateOptionalU16(element: JsonElement?) {
            if (element == null || element is JsonNull) return
            validateU16(element)
        }

        private fun validateU32(element: JsonElement?) {
            val v = parseNonNegativeLong(element)
            if (v == null || v !in 0L..0xFFFFFFFFL) throw SerializationException("Expected u32.")
        }

        private fun validateOptionalU32(element: JsonElement?) {
            if (element == null || element is JsonNull) return
            validateU32(element)
        }

        private fun validateOptionalU64(element: JsonElement?) {
            if (element == null || element is JsonNull) return
            if (parseNonNegativeLong(element) == null) throw SerializationException("Expected u64.")
        }

        private fun validateU32Array(element: JsonElement?) {
            val array = element as? JsonArray ?: throw SerializationException("Expected array of u32.")
            for (item in array) validateU32(item)
        }
    }
}

internal object ClientMessageSerializer : KSerializer<ClientMessage> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("ClientMessage")

    override fun serialize(encoder: Encoder, value: ClientMessage) {
        val jsonEncoder = encoder as JsonEncoder
        val json = jsonEncoder.json
        val element: JsonObject = when (value) {
            is ClientMessage.HelloMessage -> withType("hello", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Overview -> withType("overview", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Feed -> withType("feed", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Follow -> withType("follow", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Unfollow -> withType("unfollow", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Answer -> withType("answer", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Post -> withType("post", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Attach -> withType("attach", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Input -> withType("input", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.TakeControl -> withType("takeControl", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Viewport -> withType("viewport", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Detach -> withType("detach", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Ping -> withType("ping", json.encodeToJsonElement(value.request).jsonObject)
            is ClientMessage.Unknown -> buildJsonObject {
                put("type", value.request.requestType)
                put("id", value.request.id)
                for ((k, v) in value.request.extensions) {
                    if (k != "type" && k != "id") put(k, v)
                }
            }
            is ClientMessage.Action -> serializeAction(json, value.request)
        }
        jsonEncoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): ClientMessage {
        val jsonDecoder = decoder as JsonDecoder
        val element = jsonDecoder.decodeJsonElement()
        return ClientMessage.decodeElement(element).getOrElse { err ->
            throw SerializationException(err.message ?: "Invalid client message.")
        }
    }

    private fun serializeAction(json: kotlinx.serialization.json.Json, action: ActionRequest): JsonObject {
        val obj = when (action) {
            is ActionRequest.Role -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Crew -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.CreateRole -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.UpdateRole -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.DeleteRole -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.CreateCrew -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.UpdateCrew -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.DeleteCrew -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.AddSlot -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.UpdateSlot -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.RemoveSlot -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.ReorderSlots -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.RuntimeTaskStart -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.RuntimeTask -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Catalog -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Usage -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Folders -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.StartChat -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.StartShell -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Stop -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.MarkViewed -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Resume -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Restart -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Fork -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Close -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Rename -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Archive -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Layout -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Pin -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.Move -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.ReorderPinned -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.CreateProject -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.UpdateProject -> buildJsonObject {
                put("id", action.id)
                put("project", action.project)
                if (action.name != null) put("name", action.name)
                when (val patch = action.path) {
                    FieldPatch.Unchanged -> Unit
                    is FieldPatch.Set -> if (patch.value == null) put("path", JsonNull) else put("path", patch.value)
                }
            }
            is ActionRequest.DeleteProject -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.StartMission -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.StopMission -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.ResumeMission -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.LinkMission -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.UnlinkMission -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.AddMissionRole -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.RemoveMissionRole -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.WorktreeCheckout -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.WorktreeList -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.WorktreeBranches -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.WorktreeCheck -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.WorktreeArchivePreview -> json.encodeToJsonElement(action).jsonObject
            is ActionRequest.WorktreeRemove -> json.encodeToJsonElement(action).jsonObject
        }
        return withType(action.wireType, obj)
    }

    private fun withType(type: String, obj: JsonObject): JsonObject = buildJsonObject {
        put("type", type)
        for ((k, v) in obj) {
            if (k != "type") put(k, v)
        }
    }
}

@Serializable(with = HostMessageSerializer::class)
sealed class HostMessage {
    override fun toString(): String = "HostMessage([redacted])"

    data class WelcomeMessage(val value: Welcome) : HostMessage() { override fun toString() = super.toString() }
    data class Result(val value: ResultMessage) : HostMessage() { override fun toString() = super.toString() }
    data class Error(val value: ErrorMessage) : HostMessage() { override fun toString() = super.toString() }
    data class OverviewPush(val value: Overview) : HostMessage() { override fun toString() = super.toString() }
    data class Status(val value: StatusPush) : HostMessage() { override fun toString() = super.toString() }
    data class Feed(val value: FeedAppended) : HostMessage() { override fun toString() = super.toString() }
    data class SnapshotPush(val value: Snapshot) : HostMessage() { override fun toString() = super.toString() }
    data class OutputPush(val value: Output) : HostMessage() { override fun toString() = super.toString() }
    data class ResizedPush(val value: Resized) : HostMessage() { override fun toString() = super.toString() }
    data class ClosedPush(val value: Closed) : HostMessage() { override fun toString() = super.toString() }
    data class Clipboard(val value: ClipboardPush) : HostMessage() { override fun toString() = super.toString() }
    data class PongMessage(val value: Pong) : HostMessage() { override fun toString() = super.toString() }
    data class ClosingNotice(val value: Closing) : HostMessage() { override fun toString() = super.toString() }
    data class Unknown(val value: UnknownPush) : HostMessage() { override fun toString() = super.toString() }

    companion object {
        fun encodeToBytes(message: HostMessage): ByteArray =
            CompanionJson.encodeToString(HostMessage.serializer(), message).toByteArray(Charsets.UTF_8)

        fun decode(bytes: ByteArray): kotlin.Result<HostMessage> = runCatching {
            CompanionJson.decodeFromString(HostMessage.serializer(), bytes.toString(Charsets.UTF_8))
        }
    }
}

internal object HostMessageSerializer : KSerializer<HostMessage> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("HostMessage")

    override fun serialize(encoder: Encoder, value: HostMessage) {
        val jsonEncoder = encoder as JsonEncoder
        val json = jsonEncoder.json
        val element: JsonObject = when (value) {
            is HostMessage.WelcomeMessage -> withType("welcome", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.Result -> withType("result", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.Error -> withType("error", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.OverviewPush -> withType("overview", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.Status -> withType("status", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.Feed -> withType("feedAppended", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.SnapshotPush -> withType("snapshot", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.OutputPush -> withType("output", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.ResizedPush -> withType("resized", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.ClosedPush -> withType("closed", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.Clipboard -> withType("clipboard", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.PongMessage -> withType("pong", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.ClosingNotice -> withType("closing", json.encodeToJsonElement(value.value).jsonObject)
            is HostMessage.Unknown -> buildJsonObject {
                put("type", value.value.pushType)
                for ((k, v) in value.value.extensions) {
                    if (k != "type") put(k, v)
                }
            }
        }
        jsonEncoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): HostMessage {
        val jsonDecoder = decoder as JsonDecoder
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject
            ?: throw SerializationException("A companion message must be a JSON object.")
        val type = (obj["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SerializationException("A companion message requires a string type.")
        val body = JsonObject(obj.filterKeys { it != "type" })
        val json = jsonDecoder.json
        return when (type) {
            "welcome" -> HostMessage.WelcomeMessage(json.decodeFromJsonElement(body))
            "result" -> {
                validateNumericId(body["id"], allowNull = false)
                HostMessage.Result(json.decodeFromJsonElement(body))
            }
            "error" -> {
                validateNumericId(body["id"], allowNull = true)
                HostMessage.Error(json.decodeFromJsonElement(body))
            }
            "overview" -> HostMessage.OverviewPush(json.decodeFromJsonElement(body))
            "status" -> HostMessage.Status(json.decodeFromJsonElement(body))
            "feedAppended" -> HostMessage.Feed(json.decodeFromJsonElement(body))
            "snapshot" -> HostMessage.SnapshotPush(json.decodeFromJsonElement(body))
            "output" -> HostMessage.OutputPush(json.decodeFromJsonElement(body))
            "resized" -> HostMessage.ResizedPush(json.decodeFromJsonElement(body))
            "closed" -> HostMessage.ClosedPush(json.decodeFromJsonElement(body))
            "clipboard" -> HostMessage.Clipboard(json.decodeFromJsonElement(body))
            "pong" -> HostMessage.PongMessage(json.decodeFromJsonElement(body))
            "closing" -> HostMessage.ClosingNotice(json.decodeFromJsonElement(body))
            else -> HostMessage.Unknown(UnknownPush(pushType = type, extensions = body))
        }
    }

    private fun validateNumericId(element: JsonElement?, allowNull: Boolean) {
        if (element == null || element is JsonNull) {
            if (allowNull) return
            throw SerializationException("Expected numeric id.")
        }
        val primitive = element as? JsonPrimitive ?: throw SerializationException("Expected numeric id.")
        if (primitive.isString || primitive.booleanOrNull != null || (primitive.longOrNull ?: -1L) < 0L) {
            throw SerializationException("Expected numeric id.")
        }
    }

    private fun withType(type: String, obj: JsonObject): JsonObject = buildJsonObject {
        put("type", type)
        for ((k, v) in obj) {
            if (k != "type") put(k, v)
        }
    }
}
