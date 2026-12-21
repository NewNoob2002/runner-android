package com.wycstudios.runner.android.services.channel

import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.companion.CompanionJson
import kotlinx.serialization.Serializable
import java.security.SecureRandom

@Serializable
private data class PairPayload(val name: String)

data class PeerIdentity(
    val name: String,
    val publicKey: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is PeerIdentity && name == other.name && publicKey.contentEquals(other.publicKey))

    override fun hashCode(): Int = 31 * name.hashCode() + publicKey.contentHashCode()

    override fun toString(): String = "PeerIdentity([redacted])"
}

data class ClientPairFinished(
    val transport: NoiseTransport,
    val pairFinishFrame: ByteArray,
    val hostPublicKey: ByteArray,
) {
    override fun toString(): String = "ClientPairFinished([redacted])"
}

class ClientPair private constructor(
    private val noise: NoiseHandshakeState,
    private val cpace: Cpace,
    private val sid: ByteArray,
    private val expectedHostFingerprint: String?,
) {
    fun finish(replyFrame: ByteArray, deviceName: String): ClientPairFinished {
        val body = ChannelFraming.body(replyFrame, FrameKind.PairReply)
        if (body.size != 128) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        val peerShare = body.copyOfRange(0, 32)
        val noiseReply = body.copyOfRange(32, 128)
        val isk = cpace.isk(peer = peerShare, sid = sid, initiator = true)
        val psk = isk.copyOfRange(0, 32)
        isk.fill(0)
        try {
            val decryptedPayload = try {
                noise.readMessage(noiseReply)
            } catch (_: NoiseDecryptException) {
                throw ChannelException(ChannelReject.BadHandshake)
            }
            if (decryptedPayload.isNotEmpty()) {
                throw ChannelException(ChannelReject.BadHandshake)
            }
            val hostKey = noise.remoteStaticPublicKey()
                ?: throw ChannelException(ChannelReject.BadHandshake)
            // Verify host identity against the QR/link fingerprint before revealing our static key in pairFinish.
            if (expectedHostFingerprint != null) {
                val actualFingerprint = Fingerprint.derive(hostKey)
                if (actualFingerprint != expectedHostFingerprint) {
                    throw HostFingerprintMismatchException(expectedHostFingerprint, actualFingerprint)
                }
            }
            noise.setPsk3(psk)
            val payloadBytes = CompanionJson.encodeToString(PairPayload.serializer(), PairPayload(deviceName))
                .toByteArray(Charsets.UTF_8)
            val noiseFinish = noise.writeMessage(payloadBytes)
            val finishFrame = ChannelFraming.frame(FrameKind.PairFinish, noiseFinish)
            val transport = noise.intoTransportMode()
            return ClientPairFinished(
                transport = transport,
                pairFinishFrame = finishFrame,
                hostPublicKey = hostKey,
            )
        } finally {
            psk.fill(0)
        }
    }

    fun zeroize() {
        noise.zeroize()
    }

    override fun toString(): String = "ClientPair([redacted])"

    companion object {
        fun startPin(
            keys: NoiseKeys,
            pin: String,
            sid: ByteArray = randomBytes(16),
            scalar: ByteArray = randomBytes(32),
        ): Pair<ClientPair, ByteArray> = start(
            keys = keys,
            mode = PairMode.Pin,
            secret = pin,
            expectedHostFingerprint = null,
            sid = sid,
            scalar = scalar,
        )

        fun startLink(
            keys: NoiseKeys,
            secret: String,
            expectedHostFingerprint: String,
            sid: ByteArray = randomBytes(16),
            scalar: ByteArray = randomBytes(32),
        ): Pair<ClientPair, ByteArray> = start(
            keys = keys,
            mode = PairMode.Link,
            secret = secret,
            expectedHostFingerprint = expectedHostFingerprint,
            sid = sid,
            scalar = scalar,
        )

        fun start(
            keys: NoiseKeys,
            mode: PairMode,
            secret: String,
            expectedHostFingerprint: String? = null,
            sid: ByteArray = randomBytes(16),
            scalar: ByteArray = randomBytes(32),
        ): Pair<ClientPair, ByteArray> {
            if (sid.size != 16) throw ChannelException(ChannelReject.BadHandshake)
            if (mode == PairMode.Link && (expectedHostFingerprint == null || !Fingerprint.isValid(expectedHostFingerprint))) {
                throw ChannelException(
                    ChannelReject.BadHandshake,
                    message = "PairMode.Link requires a valid expected host fingerprint.",
                )
            }
            if (expectedHostFingerprint != null && !Fingerprint.isValid(expectedHostFingerprint)) {
                throw ChannelException(
                    ChannelReject.BadHandshake,
                    message = "Invalid expected host fingerprint.",
                )
            }
            val localStatic = X25519KeyPair.fromPrivateKey(keys.privateKey)
            val noise = NoiseHandshakeState(
                pattern = NoisePattern.XXpsk3,
                initiator = true,
                localStatic = localStatic,
                prologue = mode.prologue,
                fixedEphemeral = keys.fixedEphemeral,
            )
            val cpace = Cpace.create(
                prs = secret.toByteArray(Charsets.UTF_8),
                ci = mode.prologue,
                sid = sid,
                scalarBytes = scalar,
            )
            val noiseMsg1 = noise.writeMessage(ByteArray(0))
            val body = ByteArray(16 + 32 + noiseMsg1.size)
            System.arraycopy(sid, 0, body, 0, 16)
            System.arraycopy(cpace.share, 0, body, 16, 32)
            System.arraycopy(noiseMsg1, 0, body, 48, noiseMsg1.size)
            val frame = ChannelFraming.frame(mode.kind, body)
            return ClientPair(noise, cpace, sid.copyOf(), expectedHostFingerprint) to frame
        }
    }
}

class HostPair private constructor(
    private val noise: NoiseHandshakeState,
    private val psk: ByteArray,
) {
    fun finish(pairFinishFrame: ByteArray): Pair<NoiseTransport, PeerIdentity> {
        val body = ChannelFraming.body(pairFinishFrame, FrameKind.PairFinish)
        if (body.size < 64) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        try {
            noise.setPsk3(psk)
            val decrypted = try {
                noise.readMessage(body)
            } catch (_: NoiseDecryptException) {
                throw ChannelException(ChannelReject.WrongPin)
            }
            val payload = try {
                CompanionJson.decodeFromString(PairPayload.serializer(), decrypted.toString(Charsets.UTF_8))
            } catch (_: Exception) {
                throw ChannelException(ChannelReject.BadHandshake)
            }
            if (payload.name.isEmpty() || payload.name.toByteArray(Charsets.UTF_8).size > 64) {
                throw ChannelException(ChannelReject.BadHandshake)
            }
            val sanitizedName = payload.name.filterNot { it.isISOControl() }
            val remoteStatic = noise.remoteStaticPublicKey()
                ?: throw ChannelException(ChannelReject.BadHandshake)
            val transport = noise.intoTransportMode()
            return transport to PeerIdentity(name = sanitizedName, publicKey = remoteStatic)
        } finally {
            psk.fill(0)
        }
    }

    fun zeroize() {
        psk.fill(0)
        noise.zeroize()
    }

    override fun toString(): String = "HostPair([redacted])"

    companion object {
        fun startPin(
            keys: NoiseKeys,
            pin: String,
            inputFrame: ByteArray,
            scalar: ByteArray = randomBytes(32),
        ): Pair<HostPair, ByteArray> = start(keys, PairMode.Pin, pin, inputFrame, scalar)

        fun startLink(
            keys: NoiseKeys,
            secret: String,
            inputFrame: ByteArray,
            scalar: ByteArray = randomBytes(32),
        ): Pair<HostPair, ByteArray> = start(keys, PairMode.Link, secret, inputFrame, scalar)

        fun start(
            keys: NoiseKeys,
            mode: PairMode,
            secret: String,
            inputFrame: ByteArray,
            scalar: ByteArray = randomBytes(32),
        ): Pair<HostPair, ByteArray> {
            val body = ChannelFraming.body(inputFrame, mode.kind)
            if (body.size != 96) {
                throw ChannelException(ChannelReject.BadHandshake)
            }
            val sid = body.copyOfRange(0, 16)
            val ya = body.copyOfRange(16, 48)
            val noiseMsg1 = body.copyOfRange(48, 96)
            val cpace = Cpace.create(
                prs = secret.toByteArray(Charsets.UTF_8),
                ci = mode.prologue,
                sid = sid,
                scalarBytes = scalar,
            )
            val isk = cpace.isk(peer = ya, sid = sid, initiator = false)
            val psk = isk.copyOfRange(0, 32)
            isk.fill(0)
            val localStatic = X25519KeyPair.fromPrivateKey(keys.privateKey)
            val noise = NoiseHandshakeState(
                pattern = NoisePattern.XXpsk3,
                initiator = false,
                localStatic = localStatic,
                prologue = mode.prologue,
                fixedEphemeral = keys.fixedEphemeral,
            )
            val decrypted = try {
                noise.readMessage(noiseMsg1)
            } catch (_: NoiseDecryptException) {
                psk.fill(0)
                throw ChannelException(ChannelReject.BadHandshake)
            }
            if (decrypted.isNotEmpty()) {
                psk.fill(0)
                throw ChannelException(ChannelReject.BadHandshake)
            }
            val noiseReply = noise.writeMessage(ByteArray(0))
            val replyBody = ByteArray(32 + noiseReply.size)
            System.arraycopy(cpace.share, 0, replyBody, 0, 32)
            System.arraycopy(noiseReply, 0, replyBody, 32, noiseReply.size)
            return HostPair(noise, psk) to ChannelFraming.frame(FrameKind.PairReply, replyBody)
        }
    }
}

class ClientConnect private constructor(
    private val noise: NoiseHandshakeState,
) {
    fun accept(acceptFrame: ByteArray): NoiseTransport {
        val body = ChannelFraming.body(acceptFrame, FrameKind.Accept)
        if (body.size != 48) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        val payload = try {
            noise.readMessage(body)
        } catch (_: NoiseDecryptException) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        if (payload.isNotEmpty()) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        return noise.intoTransportMode()
    }

    fun zeroize() {
        noise.zeroize()
    }

    override fun toString(): String = "ClientConnect([redacted])"

    companion object {
        fun start(keys: NoiseKeys, hostPublicKey: ByteArray): Pair<ClientConnect, ByteArray> {
            val localStatic = X25519KeyPair.fromPrivateKey(keys.privateKey)
            val noise = NoiseHandshakeState(
                pattern = NoisePattern.IK,
                initiator = true,
                localStatic = localStatic,
                prologue = CONNECT_PROLOGUE,
                remoteStatic = hostPublicKey,
                fixedEphemeral = keys.fixedEphemeral,
            )
            val connectBytes = noise.writeMessage(ByteArray(0))
            return ClientConnect(noise) to ChannelFraming.frame(FrameKind.Connect, connectBytes)
        }
    }
}

data class HostConnectResult(
    val transport: NoiseTransport,
    val acceptFrame: ByteArray,
    val clientPublicKey: ByteArray,
) {
    override fun toString(): String = "HostConnectResult([redacted])"
}

object HostConnect {
    fun accept(
        keys: NoiseKeys,
        connectFrame: ByteArray,
        allowed: (ByteArray) -> Boolean,
    ): HostConnectResult {
        val body = ChannelFraming.body(connectFrame, FrameKind.Connect)
        if (body.size != 96) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        val localStatic = X25519KeyPair.fromPrivateKey(keys.privateKey)
        val noise = NoiseHandshakeState(
            pattern = NoisePattern.IK,
            initiator = false,
            localStatic = localStatic,
            prologue = CONNECT_PROLOGUE,
            fixedEphemeral = keys.fixedEphemeral,
        )
        val payload = try {
            noise.readMessage(body)
        } catch (_: NoiseDecryptException) {
            throw ChannelException(ChannelReject.UnknownDevice)
        }
        if (payload.isNotEmpty()) {
            throw ChannelException(ChannelReject.UnknownDevice)
        }
        val clientPub = noise.remoteStaticPublicKey()
            ?: throw ChannelException(ChannelReject.UnknownDevice)
        if (!allowed(clientPub)) {
            throw ChannelException(ChannelReject.UnknownDevice)
        }
        val acceptBytes = noise.writeMessage(ByteArray(0))
        val transport = noise.intoTransportMode()
        return HostConnectResult(
            transport = transport,
            acceptFrame = ChannelFraming.frame(FrameKind.Accept, acceptBytes),
            clientPublicKey = clientPub,
        )
    }
}

private fun randomBytes(size: Int, random: SecureRandom = SecureRandom()): ByteArray {
    val bytes = ByteArray(size)
    random.nextBytes(bytes)
    return bytes
}
