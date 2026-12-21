package com.wycstudios.runner.android.services.channel

import com.wycstudios.runner.android.models.companion.MAX_MESSAGE_SIZE
import java.io.ByteArrayOutputStream

/**
 * Credit-controlled Noise transport record framing (`part` = 0, `end` = 1, `credit` = 2)
 * matching runner-core/src/companion/channel/records.rs.
 */
class Records(
    private val noise: NoiseTransport,
) {
    private data class InFlightFrame(
        var remainingBytes: Int,
        val cost: Int,
        val sentAtMs: Long,
    )

    var sendCredit: Int = INITIAL_CREDIT
        private set
    var receiveCredit: Int = INITIAL_CREDIT
        private set
    private var owed: Int = 0
    private var owedCost: Int = 0
    private val inFlight = ArrayDeque<InFlightFrame>()
    private var inFlightCost: Int = 0
    private var incoming = ByteArrayOutputStream()
    private class PendingCredit(var bytes: Int, var cost: Int)
    private val handling = ArrayDeque<PendingCredit>()
    private var handlingCost = 0
    private var outgoingBytes: ByteArray? = null
    private var outgoingOffset: Int = 0

    val sending: Boolean
        get() = outgoingBytes != null

    val queuedBytes: Int
        get() = outgoingBytes?.let { it.size - outgoingOffset } ?: 0

    fun queue(bytes: ByteArray) {
        if (bytes.size > MAX_MESSAGE_SIZE || outgoingBytes != null) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        outgoingBytes = bytes
        outgoingOffset = 0
    }

    fun outputPaced(nowMs: Long): Boolean {
        if (inFlightCost <= PACING_WINDOW) return false
        val oldest = inFlight.firstOrNull() ?: return false
        return nowMs - oldest.sentAtMs >= PACING_DELAY_MS
    }

    fun nextFrame(nowMs: Long = System.currentTimeMillis()): ByteArray? {
        val record: ByteArray = when {
            owed > 0 && (owed >= CREDIT_THRESHOLD || owedCost >= CREDIT_THRESHOLD) -> {
                val n = owed
                owed = 0
                owedCost = 0
                receiveCredit += n
                byteArrayOf(
                    2,
                    (n ushr 24).toByte(),
                    (n ushr 16).toByte(),
                    (n ushr 8).toByte(),
                    n.toByte(),
                )
            }
            outgoingBytes != null -> {
                val message = outgoingBytes!!
                val left = message.size - outgoingOffset
                if (left > 0 && sendCredit == 0) return null
                val n = minOf(left, MAX_RECORD_BODY, sendCredit)
                val cost = n + 1 + 16 + 1 + 64
                if (inFlightCost + cost > MAX_IN_FLIGHT) return null
                inFlight.addLast(InFlightFrame(remainingBytes = n, cost = cost, sentAtMs = nowMs))
                inFlightCost += cost
                val end = n == left
                val rec = ByteArray(n + 1)
                rec[0] = if (end) 1 else 0
                System.arraycopy(message, outgoingOffset, rec, 1, n)
                outgoingOffset += n
                sendCredit -= n
                if (end) {
                    outgoingBytes = null
                    outgoingOffset = 0
                }
                rec
            }
            else -> return null
        }
        val encrypted = noise.writeMessage(record)
        return ChannelFraming.frame(FrameKind.Data, encrypted)
    }

    fun receive(frameBytes: ByteArray, allowReadAhead: Boolean = false): ByteArray? {
        val cost = frameBytes.size + 64
        val body = ChannelFraming.body(frameBytes, FrameKind.Data)
        val record = noise.readMessage(body)
        if (record.isEmpty()) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        val payloadLen = record.size - 1
        return when (record[0].toInt() and 0xff) {
            0, 1 -> {
                if ((handling.isNotEmpty() && !allowReadAhead) ||
                    handlingCost + cost > MAX_IN_FLIGHT ||
                    payloadLen > receiveCredit ||
                    incoming.size() + payloadLen > MAX_MESSAGE_SIZE
                ) {
                    throw ChannelException(ChannelReject.BadHandshake)
                }
                receiveCredit -= payloadLen
                incoming.write(record, 1, payloadLen)
                if (record[0].toInt() == 0) {
                    // Credit is cumulative. Even a later fragment would credit the oldest unparsed output.
                    val previous = handling.lastOrNull()
                    if (previous == null) {
                        owed += payloadLen
                        owedCost += cost
                    } else {
                        previous.bytes += payloadLen
                        previous.cost += cost
                        handlingCost += cost
                    }
                    null
                } else {
                    handling.addLast(PendingCredit(payloadLen, cost))
                    handlingCost += cost
                    val assembled = incoming.toByteArray()
                    incoming = ByteArrayOutputStream()
                    assembled
                }
            }
            2 -> {
                if (payloadLen != 4) throw ChannelException(ChannelReject.BadHandshake)
                val nUnsigned = ((record[1].toInt() and 0xff) shl 24) or
                    ((record[2].toInt() and 0xff) shl 16) or
                    ((record[3].toInt() and 0xff) shl 8) or
                    (record[4].toInt() and 0xff)
                val nLong = nUnsigned.toLong() and 0xffffffffL
                val maxReturn = (INITIAL_CREDIT - sendCredit).toLong()
                if (nLong == 0L || nLong > maxReturn) {
                    throw ChannelException(ChannelReject.BadHandshake)
                }
                val n = nLong.toInt()
                sendCredit += n
                var remaining = n
                while (inFlight.isNotEmpty()) {
                    val front = inFlight.first()
                    val credited = minOf(remaining, front.remainingBytes)
                    front.remainingBytes -= credited
                    remaining -= credited
                    if (front.remainingBytes > 0) break
                    inFlightCost -= front.cost
                    inFlight.removeFirst()
                }
                null
            }
            else -> throw ChannelException(ChannelReject.BadHandshake)
        }
    }

    fun handled() {
        val current = handling.removeFirstOrNull() ?: return
        handlingCost -= current.cost
        owed += current.bytes
        owedCost += current.cost
    }

    fun zeroize() {
        noise.zeroize()
    }

    override fun toString(): String = "Records([redacted])"
}
