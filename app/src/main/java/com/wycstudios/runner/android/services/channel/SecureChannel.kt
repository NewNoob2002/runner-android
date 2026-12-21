package com.wycstudios.runner.android.services.channel

/**
 * Pure-JVM secure channel state machine supporting PairMode.Pin (0x03), PairMode.Link (0x08),
 * Noise_IK reconnect (0x01/0x02), plaintext Reject frames (0x07, never wiping saved keys), and
 * credit-controlled record framing once established.
 */
sealed class ChannelEvent {
    data class Paired(
        val hostPublicKey: ByteArray,
        val pairFinishFrame: ByteArray,
    ) : ChannelEvent() {
        override fun toString(): String = "ChannelEvent.Paired([redacted])"
    }

    data object Connected : ChannelEvent()

    data class Message(val payload: ByteArray) : ChannelEvent() {
        override fun toString(): String = "ChannelEvent.Message(${payload.size} bytes)"
    }

    /**
     * Plaintext reject from the host. By protocol invariant, plaintext reject frames are
     * unauthenticated and must NEVER cause the client to wipe saved pairing keys.
     */
    data class Rejected(
        val reject: ChannelReject?,
        val rawReason: String,
    ) : ChannelEvent() {
        val wipesSavedKeys: Boolean get() = false
    }
}

class SecureChannel private constructor(
    private var state: State,
) {
    private sealed class State {
        class AwaitingPairReply(
            val pair: ClientPair,
            val deviceName: String,
        ) : State()

        class AwaitingAccept(
            val connect: ClientConnect,
        ) : State()

        class Established(
            val records: Records,
        ) : State()

        data object Closed : State()
    }

    val isEstablished: Boolean
        get() = state is State.Established

    fun onFrame(frame: ByteArray, allowReadAhead: Boolean = false): ChannelEvent? {
        ChannelFraming.parseRejectFrame(frame)?.let { (reject, rawReason) ->
            close()
            return ChannelEvent.Rejected(reject = reject, rawReason = rawReason)
        }
        return when (val s = state) {
            is State.AwaitingPairReply -> {
                val finished = try {
                    s.pair.finish(frame, s.deviceName)
                } catch (err: Throwable) {
                    close()
                    throw err
                }
                state = State.Established(Records(finished.transport))
                ChannelEvent.Paired(
                    hostPublicKey = finished.hostPublicKey,
                    pairFinishFrame = finished.pairFinishFrame,
                )
            }
            is State.AwaitingAccept -> {
                val transport = try {
                    s.connect.accept(frame)
                } catch (err: Throwable) {
                    close()
                    throw err
                }
                state = State.Established(Records(transport))
                ChannelEvent.Connected
            }
            is State.Established -> {
                val payload = try {
                    s.records.receive(frame, allowReadAhead)
                } catch (err: Throwable) {
                    close()
                    throw err
                }
                payload?.let { ChannelEvent.Message(it) }
            }
            State.Closed -> throw ChannelException(ChannelReject.BadHandshake, message = "Channel is closed.")
        }
    }

    fun queueMessage(bytes: ByteArray) {
        val established = state as? State.Established
            ?: throw ChannelException(ChannelReject.BadHandshake, message = "Channel is not established.")
        established.records.queue(bytes)
    }

    fun drainOutgoingFrames(nowMs: Long = System.currentTimeMillis()): List<ByteArray> {
        val established = state as? State.Established ?: return emptyList()
        val frames = ArrayList<ByteArray>()
        while (true) {
            val next = established.records.nextFrame(nowMs) ?: break
            frames.add(next)
        }
        return frames
    }

    fun nextFrame(nowMs: Long = System.currentTimeMillis()): ByteArray? {
        val established = state as? State.Established ?: return null
        return established.records.nextFrame(nowMs)
    }

    fun markHandled() {
        (state as? State.Established)?.records?.handled()
    }

    fun sendCredit(): Int = (state as? State.Established)?.records?.sendCredit ?: 0

    fun sending(): Boolean = (state as? State.Established)?.records?.sending ?: false

    fun outputPaced(nowMs: Long = System.currentTimeMillis()): Boolean =
        (state as? State.Established)?.records?.outputPaced(nowMs) ?: false

    fun close() {
        when (val s = state) {
            is State.AwaitingPairReply -> s.pair.zeroize()
            is State.AwaitingAccept -> s.connect.zeroize()
            is State.Established -> s.records.zeroize()
            State.Closed -> Unit
        }
        state = State.Closed
    }

    override fun toString(): String = "SecureChannel([redacted])"

    companion object {
        fun startPairLink(
            keys: NoiseKeys,
            secret: String,
            deviceName: String,
            expectedHostFingerprint: String,
            sid: ByteArray? = null,
            scalar: ByteArray? = null,
        ): Pair<SecureChannel, ByteArray> = startPair(
            keys = keys,
            mode = PairMode.Link,
            secret = secret,
            deviceName = deviceName,
            expectedHostFingerprint = expectedHostFingerprint,
            sid = sid,
            scalar = scalar,
        )

        fun startPairPin(
            keys: NoiseKeys,
            pin: String,
            deviceName: String,
            expectedHostFingerprint: String? = null,
            sid: ByteArray? = null,
            scalar: ByteArray? = null,
        ): Pair<SecureChannel, ByteArray> = startPair(
            keys = keys,
            mode = PairMode.Pin,
            secret = pin,
            deviceName = deviceName,
            expectedHostFingerprint = expectedHostFingerprint,
            sid = sid,
            scalar = scalar,
        )

        fun startPair(
            keys: NoiseKeys,
            mode: PairMode,
            secret: String,
            deviceName: String,
            expectedHostFingerprint: String? = null,
            sid: ByteArray? = null,
            scalar: ByteArray? = null,
        ): Pair<SecureChannel, ByteArray> {
            val (pair, openerFrame) = if (sid != null && scalar != null) {
                ClientPair.start(keys, mode, secret, expectedHostFingerprint, sid, scalar)
            } else {
                ClientPair.start(keys, mode, secret, expectedHostFingerprint)
            }
            return SecureChannel(State.AwaitingPairReply(pair, deviceName)) to openerFrame
        }

        fun startConnect(
            keys: NoiseKeys,
            hostPublicKey: ByteArray,
        ): Pair<SecureChannel, ByteArray> {
            val (connect, connectFrame) = ClientConnect.start(keys, hostPublicKey)
            return SecureChannel(State.AwaitingAccept(connect)) to connectFrame
        }
    }
}
