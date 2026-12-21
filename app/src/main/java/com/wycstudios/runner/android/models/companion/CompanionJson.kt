package com.wycstudios.runner.android.models.companion

import com.wycstudios.runner.android.BuildConfig
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.util.Base64

const val PROTOCOL_VERSION: Int = 1
const val TERMINAL_RESUME_FEATURE: String = "terminalResume"
const val MAX_MESSAGE_SIZE: Int = 1024 * 1024
const val TERMINAL_CHUNK_SIZE: Int = 32 * 1024
const val DEFAULT_HISTORY: Long = 1_000L

@OptIn(ExperimentalSerializationApi::class)
val CompanionJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
}

fun androidHello(build: String = BuildConfig.VERSION_NAME): Hello = Hello(
    versions = listOf(PROTOCOL_VERSION),
    client = "android",
    build = build,
)

fun terminalChunks(bytes: ByteArray): List<ByteArray> {
    if (bytes.isEmpty()) return emptyList()
    val chunks = ArrayList<ByteArray>((bytes.size + TERMINAL_CHUNK_SIZE - 1) / TERMINAL_CHUNK_SIZE)
    var offset = 0
    while (offset < bytes.size) {
        val end = minOf(offset + TERMINAL_CHUNK_SIZE, bytes.size)
        chunks.add(bytes.copyOfRange(offset, end))
        offset = end
    }
    return chunks
}

/**
 * Standard padded base64 wrapper for terminal byte payloads.
 */
@Serializable(with = TerminalBytesSerializer::class)
class TerminalBytes(val bytes: ByteArray = ByteArray(0)) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is TerminalBytes && bytes.contentEquals(other.bytes))

    override fun hashCode(): Int = bytes.contentHashCode()

    override fun toString(): String = "TerminalBytes(${bytes.size} bytes)"
}

object TerminalBytesSerializer : KSerializer<TerminalBytes> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("TerminalBytes", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: TerminalBytes) {
        encoder.encodeString(Base64.getEncoder().encodeToString(value.bytes))
    }

    override fun deserialize(decoder: Decoder): TerminalBytes {
        val raw = decoder.decodeString()
        if (raw.length % 4 != 0) {
            throw SerializationException("Invalid standard padded base64.")
        }
        val decoded = try {
            Base64.getDecoder().decode(raw)
        } catch (_: IllegalArgumentException) {
            throw SerializationException("Invalid standard padded base64.")
        }
        if (Base64.getEncoder().encodeToString(decoded) != raw) {
            throw SerializationException("Invalid standard padded base64.")
        }
        return TerminalBytes(decoded)
    }
}

internal abstract class WireEnumSerializer<T>(
    serialName: String,
    private val known: Map<String, T>,
    private val toWire: (T) -> String,
    private val unrecognized: (String) -> T,
) : KSerializer<T> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor(serialName, PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: T) {
        encoder.encodeString(toWire(value))
    }

    override fun deserialize(decoder: Decoder): T {
        val raw = decoder.decodeString()
        return known[raw] ?: unrecognized(raw)
    }
}

internal object SingleCharSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("SingleChar", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) {
            @OptIn(ExperimentalSerializationApi::class)
            encoder.encodeNull()
        } else {
            encoder.encodeString(value)
        }
    }

    override fun deserialize(decoder: Decoder): String? {
        @OptIn(ExperimentalSerializationApi::class)
        if (!decoder.decodeNotNullMark()) return decoder.decodeNull()
        val str = decoder.decodeString()
        if (str.codePointCount(0, str.length) != 1) {
            throw SerializationException("Expected a single Unicode scalar value.")
        }
        return str
    }
}

@Serializable
data class VersionRange(
    val min: Int,
    val max: Int,
) {
    fun negotiate(offered: List<Int>): Result<Int> {
        val matched = offered.filter { it in min..max }.maxOrNull()
        return if (matched != null) {
            Result.success(matched)
        } else {
            Result.failure(
                CompanionErrorException(
                    ErrorMessage(
                        id = null,
                        code = ErrorCode.UnsupportedVersion,
                        message = "No supported companion protocol version in common.",
                        versions = this,
                    ),
                ),
            )
        }
    }
}

class CompanionErrorException(val error: ErrorMessage) : Exception(error.message)

@Serializable(with = ErrorCodeSerializer::class)
sealed interface ErrorCode {
    val wireValue: String
    fun effective(): ErrorCode = if (this is Unrecognized) Failed else this

    data object UnsupportedVersion : ErrorCode { override val wireValue = "unsupportedVersion" }
    data object BadRequest : ErrorCode { override val wireValue = "badRequest" }
    data object UnknownRequest : ErrorCode { override val wireValue = "unknownRequest" }
    data object NotFound : ErrorCode { override val wireValue = "notFound" }
    data object NotRunning : ErrorCode { override val wireValue = "notRunning" }
    data object Failed : ErrorCode { override val wireValue = "failed" }
    data class Unrecognized(override val wireValue: String) : ErrorCode
}

internal object ErrorCodeSerializer : WireEnumSerializer<ErrorCode>(
    serialName = "ErrorCode",
    known = listOf(
        ErrorCode.UnsupportedVersion,
        ErrorCode.BadRequest,
        ErrorCode.UnknownRequest,
        ErrorCode.NotFound,
        ErrorCode.NotRunning,
        ErrorCode.Failed,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { ErrorCode.Unrecognized(it) },
)

@Serializable
data class RuntimeVersionGate(
    val runtime: String,
    @SerialName("installed_version")
    val installedVersion: String,
    @SerialName("min_version")
    val minVersion: String,
)

@Serializable(with = WorktreeErrorKindSerializer::class)
sealed interface WorktreeErrorKind {
    val wireValue: String

    data object BranchGone : WorktreeErrorKind { override val wireValue = "branchGone" }
    data object BranchAmbiguous : WorktreeErrorKind { override val wireValue = "branchAmbiguous" }
    data object RecreateFailed : WorktreeErrorKind { override val wireValue = "recreateFailed" }
    data object CheckoutReappeared : WorktreeErrorKind { override val wireValue = "checkoutReappeared" }
    data object SiblingBusy : WorktreeErrorKind { override val wireValue = "siblingBusy" }
    data object InvalidInput : WorktreeErrorKind { override val wireValue = "invalidInput" }
    data object Occupied : WorktreeErrorKind { override val wireValue = "occupied" }
    data object Dirty : WorktreeErrorKind { override val wireValue = "dirty" }
    data object StaleTarget : WorktreeErrorKind { override val wireValue = "staleTarget" }
    data class Unrecognized(override val wireValue: String) : WorktreeErrorKind
}

internal object WorktreeErrorKindSerializer : WireEnumSerializer<WorktreeErrorKind>(
    serialName = "WorktreeErrorKind",
    known = listOf(
        WorktreeErrorKind.BranchGone,
        WorktreeErrorKind.BranchAmbiguous,
        WorktreeErrorKind.RecreateFailed,
        WorktreeErrorKind.CheckoutReappeared,
        WorktreeErrorKind.SiblingBusy,
        WorktreeErrorKind.InvalidInput,
        WorktreeErrorKind.Occupied,
        WorktreeErrorKind.Dirty,
        WorktreeErrorKind.StaleTarget,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { WorktreeErrorKind.Unrecognized(it) },
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class WorktreeError(
    val kind: WorktreeErrorKind,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val candidateBranches: List<String> = emptyList(),
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ErrorMessage(
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val versionGate: RuntimeVersionGate? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val worktreeError: WorktreeError? = null,
    val id: Long? = null,
    val code: ErrorCode,
    val message: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val versions: VersionRange? = null,
)

typealias Extensions = Map<String, JsonElement>
