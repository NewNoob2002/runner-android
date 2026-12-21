package com.wycstudios.runner.android.services.channel

import cafe.cryptography.curve25519.CompressedRistretto
import cafe.cryptography.curve25519.InvalidEncodingException
import cafe.cryptography.curve25519.RistrettoElement
import cafe.cryptography.curve25519.Scalar
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * CPACE-RISTR255-SHA512 (draft-irtf-cfrg-cpace-21) matching runner-core byte for byte.
 */
class Cpace private constructor(
    private val scalar: Scalar,
    private val shareBytes: ByteArray,
) {
    val share: ByteArray
        get() = shareBytes.copyOf()

    fun isk(
        peer: ByteArray,
        sid: ByteArray,
        initiator: Boolean,
        ada: ByteArray = ByteArray(0),
        adb: ByteArray = ByteArray(0),
    ): ByteArray {
        if (peer.size != 32) throw ChannelException(ChannelReject.BadHandshake)
        val peerPoint = try {
            CompressedRistretto(peer).decompress()
        } catch (_: InvalidEncodingException) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        val k = peerPoint.multiply(scalar)
        if (k == RistrettoElement.IDENTITY) {
            throw ChannelException(ChannelReject.BadHandshake)
        }
        val (a, b) = if (initiator) shareBytes to peer else peer to shareBytes
        val prefix = lv(listOf(ISK_DSI, sid, k.compress().toByteArray()))
        val suffix = lv(listOf(a, ada, b, adb))
        val digest = MessageDigest.getInstance("SHA-512")
        digest.update(prefix)
        digest.update(suffix)
        return digest.digest()
    }

    override fun toString(): String = "Cpace([redacted])"

    companion object {
        private val DSI: ByteArray = "CPaceRistretto255".toByteArray(Charsets.UTF_8)
        private val ISK_DSI: ByteArray = "CPaceRistretto255_ISK".toByteArray(Charsets.UTF_8)

        fun create(
            prs: ByteArray,
            ci: ByteArray,
            sid: ByteArray,
            scalarBytes: ByteArray = randomScalarBytes(),
        ): Cpace {
            if (scalarBytes.size != 32) throw ChannelException(ChannelReject.BadHandshake)
            val clamped = scalarBytes.copyOf()
            clamped[31] = (clamped[31].toInt() and 0x0f).toByte()
            val scalar = Scalar.fromBytesModOrder(clamped)
            clamped.fill(0)
            if (scalar == Scalar.ZERO) {
                throw ChannelException(ChannelReject.BadHandshake)
            }
            val share = generator(prs, ci, sid).multiply(scalar).compress().toByteArray()
            return Cpace(scalar = scalar, shareBytes = share)
        }

        internal fun generator(prs: ByteArray, ci: ByteArray, sid: ByteArray): RistrettoElement {
            val prefixLen = lv(listOf(DSI, prs)).size
            val padLen = maxOf(0, 127 - prefixLen)
            val padding = ByteArray(padLen)
            val hash = MessageDigest.getInstance("SHA-512")
                .digest(lv(listOf(DSI, prs, padding, ci, sid)))
            return RistrettoElement.fromUniformBytes(hash)
        }

        private fun lv(fields: List<ByteArray>): ByteArray {
            val out = ByteArrayOutputStream()
            for (field in fields) {
                var len = field.size
                while (true) {
                    val b = (len and 0x7f) or if (len >= 128) 0x80 else 0
                    out.write(b)
                    len = len ushr 7
                    if (len == 0) break
                }
                out.write(field)
            }
            return out.toByteArray()
        }

        private fun randomScalarBytes(random: SecureRandom = SecureRandom()): ByteArray {
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            return bytes
        }
    }
}
