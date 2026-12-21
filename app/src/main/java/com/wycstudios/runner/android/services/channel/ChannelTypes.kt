package com.wycstudios.runner.android.services.channel

import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.SecureRandom

const val MAX_FRAME: Int = 65_536
const val MAX_RECORD_BODY: Int = 65_518
const val INITIAL_CREDIT: Int = 512 * 1024
const val CREDIT_THRESHOLD: Int = 64 * 1024
const val MAX_IN_FLIGHT: Int = 768 * 1024
const val PACING_WINDOW: Int = 128 * 1024
const val PACING_DELAY_MS: Long = 500L

val PAIR_PROLOGUE: ByteArray = "runner-pair-v1".toByteArray(Charsets.UTF_8)
val PAIR_LINK_PROLOGUE: ByteArray = "runner-pair-link-v1".toByteArray(Charsets.UTF_8)
val CONNECT_PROLOGUE: ByteArray = "runner-connect-v1".toByteArray(Charsets.UTF_8)

enum class FrameKind(val code: Byte) {
    Connect(1),
    Accept(2),
    Pair(3),
    PairReply(4),
    PairFinish(5),
    Data(6),
    Reject(7),
    PairLink(8);

    companion object {
        fun fromByte(value: Byte): FrameKind? = entries.firstOrNull { it.code == value }
    }
}

enum class PairMode(val kind: FrameKind, val prologue: ByteArray) {
    Pin(FrameKind.Pair, PAIR_PROLOGUE),
    Link(FrameKind.PairLink, PAIR_LINK_PROLOGUE),
}

enum class ChannelReject(val reason: String) {
    NoPin("noPin"),
    PinLocked("pinLocked"),
    WrongPin("wrongPin"),
    UnknownDevice("unknownDevice"),
    Busy("busy"),
    BadHandshake("badHandshake");

    fun frame(): ByteArray = ChannelFraming.frame(FrameKind.Reject, reason.toByteArray(Charsets.UTF_8))

    companion object {
        fun fromReason(reason: String): ChannelReject? = entries.firstOrNull { it.reason == reason }
    }
}

open class ChannelException(
    val reject: ChannelReject,
    val rawReason: String = reject.reason,
    message: String = "Remote channel rejected: $rawReason.",
) : Exception(message)

class HostFingerprintMismatchException(
    val expectedFingerprint: String,
    val actualFingerprint: String,
) : ChannelException(
    reject = ChannelReject.BadHandshake,
    rawReason = "hostFingerprintMismatch",
    message = "Host public key fingerprint did not match expected pairing link.",
)

object ChannelFraming {
    fun frame(kind: FrameKind, body: ByteArray): ByteArray {
        val out = ByteArray(body.size + 1)
        out[0] = kind.code
        System.arraycopy(body, 0, out, 1, body.size)
        return out
    }

    fun body(bytes: ByteArray, expectedKind: FrameKind): ByteArray {
        if (bytes.isEmpty() || bytes[0] != expectedKind.code || bytes.size > MAX_FRAME) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        return bytes.copyOfRange(1, bytes.size)
    }

    fun parseRejectFrame(bytes: ByteArray): Pair<ChannelReject?, String>? {
        if (bytes.isEmpty() || bytes[0] != FrameKind.Reject.code || bytes.size > MAX_FRAME) {
            return null
        }
        val reason = String(bytes, 1, bytes.size - 1, Charsets.UTF_8)
        return ChannelReject.fromReason(reason) to reason
    }

    fun wrap(channelId: UInt, bytes: ByteArray): ByteArray {
        val out = ByteArray(4 + bytes.size)
        val ch = channelId.toInt()
        out[0] = (ch ushr 24).toByte()
        out[1] = (ch ushr 16).toByte()
        out[2] = (ch ushr 8).toByte()
        out[3] = ch.toByte()
        System.arraycopy(bytes, 0, out, 4, bytes.size)
        return out
    }

    fun unwrap(bytes: ByteArray): Pair<UInt, ByteArray>? {
        if (bytes.size !in 4..(MAX_FRAME + 4)) return null
        val ch = ((bytes[0].toInt() and 0xff) shl 24) or
            ((bytes[1].toInt() and 0xff) shl 16) or
            ((bytes[2].toInt() and 0xff) shl 8) or
            (bytes[3].toInt() and 0xff)
        if (ch == 0) return null
        return ch.toUInt() to bytes.copyOfRange(4, bytes.size)
    }
}

class X25519KeyPair private constructor(
    private val privateBytes: ByteArray,
    private val publicBytes: ByteArray,
) {
    fun privateKeyCopy(): ByteArray = privateBytes.copyOf()

    fun publicKeyCopy(): ByteArray = publicBytes.copyOf()

    internal fun rawPrivateKey(): ByteArray = privateBytes

    internal fun rawPublicKey(): ByteArray = publicBytes

    fun zeroize() {
        privateBytes.fill(0)
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is X25519KeyPair &&
            privateBytes.contentEquals(other.privateBytes) &&
            publicBytes.contentEquals(other.publicBytes))

    override fun hashCode(): Int = publicBytes.contentHashCode()

    override fun toString(): String = "X25519KeyPair([redacted])"

    companion object {
        fun generate(random: SecureRandom = SecureRandom()): X25519KeyPair {
            val priv = ByteArray(X25519.SCALAR_SIZE)
            X25519.generatePrivateKey(random, priv)
            val pub = ByteArray(X25519.POINT_SIZE)
            X25519.generatePublicKey(priv, 0, pub, 0)
            return X25519KeyPair(priv, pub)
        }

        fun fromPrivateKey(privateKey: ByteArray): X25519KeyPair {
            if (privateKey.size != X25519.SCALAR_SIZE) {
                throw ChannelException(ChannelReject.BadHandshake, message = "X25519 private key must be 32 bytes.")
            }
            val priv = privateKey.copyOf()
            val pub = ByteArray(X25519.POINT_SIZE)
            X25519.generatePublicKey(priv, 0, pub, 0)
            return X25519KeyPair(priv, pub)
        }

        internal fun dh(privateKey: ByteArray, publicKey: ByteArray): ByteArray {
            if (privateKey.size != X25519.SCALAR_SIZE || publicKey.size != X25519.POINT_SIZE) {
                throw ChannelException(ChannelReject.BadHandshake)
            }
            val shared = ByteArray(X25519.POINT_SIZE)
            val ok = X25519.calculateAgreement(privateKey, 0, publicKey, 0, shared, 0)
            if (!ok) {
                shared.fill(0)
                throw ChannelException(ChannelReject.BadHandshake)
            }
            return shared
        }
    }
}

class NoiseKeys(
    val privateKey: ByteArray,
    val fixedEphemeral: ByteArray? = null,
) {
    init {
        require(privateKey.size == 32) { "Noise private key must be 32 bytes." }
        require(fixedEphemeral == null || fixedEphemeral.size == 32) { "Noise ephemeral key must be 32 bytes." }
    }

    override fun toString(): String = "NoiseKeys([redacted])"
}
