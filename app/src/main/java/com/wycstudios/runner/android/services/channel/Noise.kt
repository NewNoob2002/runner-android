package com.wycstudios.runner.android.services.channel

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal class NoiseDecryptException : Exception("Noise AEAD decryption failed.")

internal enum class NoisePattern(
    val protocolName: String,
    val isPsk: Boolean,
) {
    XXpsk3("Noise_XXpsk3_25519_ChaChaPoly_SHA256", isPsk = true),
    IK("Noise_IK_25519_ChaChaPoly_SHA256", isPsk = false),
}

internal class NoiseCipherState(
    private var key: ByteArray? = null,
    private var nonce: ULong = 0uL,
) {
    val hasKey: Boolean
        get() = key != null

    fun initializeKey(newKey: ByteArray) {
        require(newKey.size == 32) { "ChaChaPoly key must be 32 bytes." }
        key?.fill(0)
        key = newKey.copyOf()
        nonce = 0uL
    }

    fun encryptWithAd(ad: ByteArray, plaintext: ByteArray): ByteArray {
        val k = key ?: return plaintext.copyOf()
        if (nonce == ULong.MAX_VALUE) throw ChannelException(ChannelReject.BadHandshake)
        val out = aeadEncrypt(k, encodeNonce(nonce), ad, plaintext)
        nonce += 1uL
        return out
    }

    fun decryptWithAd(ad: ByteArray, ciphertext: ByteArray): ByteArray {
        val k = key ?: return ciphertext.copyOf()
        if (nonce == ULong.MAX_VALUE) throw ChannelException(ChannelReject.BadHandshake)
        if (ciphertext.size < TAG_LEN) throw NoiseDecryptException()
        val out = aeadDecrypt(k, encodeNonce(nonce), ad, ciphertext)
        nonce += 1uL
        return out
    }

    fun zeroize() {
        key?.fill(0)
        key = null
    }

    override fun toString(): String = "NoiseCipherState([redacted])"

    companion object {
        const val TAG_LEN: Int = 16

        private fun encodeNonce(n: ULong): ByteArray {
            val out = ByteArray(12)
            var v = n
            for (i in 4 until 12) {
                out[i] = (v and 0xffuL).toByte()
                v = v shr 8
            }
            return out
        }

        private fun aeadEncrypt(key: ByteArray, nonce: ByteArray, ad: ByteArray, plaintext: ByteArray): ByteArray {
            val cipher = ChaCha20Poly1305()
            cipher.init(true, AEADParameters(KeyParameter(key), TAG_LEN * 8, nonce, ad))
            val out = ByteArray(cipher.getOutputSize(plaintext.size))
            var len = cipher.processBytes(plaintext, 0, plaintext.size, out, 0)
            len += cipher.doFinal(out, len)
            return if (len == out.size) out else out.copyOf(len)
        }

        private fun aeadDecrypt(key: ByteArray, nonce: ByteArray, ad: ByteArray, ciphertext: ByteArray): ByteArray {
            val cipher = ChaCha20Poly1305()
            cipher.init(false, AEADParameters(KeyParameter(key), TAG_LEN * 8, nonce, ad))
            val out = ByteArray(cipher.getOutputSize(ciphertext.size))
            return try {
                var len = cipher.processBytes(ciphertext, 0, ciphertext.size, out, 0)
                len += cipher.doFinal(out, len)
                if (len == out.size) out else out.copyOf(len)
            } catch (_: InvalidCipherTextException) {
                throw NoiseDecryptException()
            }
        }
    }
}

internal class NoiseSymmetricState(protocolName: String) {
    private val cipherState = NoiseCipherState()
    private var ck: ByteArray
    private var h: ByteArray

    init {
        val nameBytes = protocolName.toByteArray(Charsets.UTF_8)
        h = if (nameBytes.size <= 32) {
            ByteArray(32).also { System.arraycopy(nameBytes, 0, it, 0, nameBytes.size) }
        } else {
            sha256(nameBytes)
        }
        ck = h.copyOf()
    }

    fun mixHash(data: ByteArray) {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(h)
        digest.update(data)
        h = digest.digest()
    }

    fun mixKey(ikm: ByteArray) {
        val (newCk, tempK) = hkdf2(ck, ikm)
        ck.fill(0)
        ck = newCk
        cipherState.initializeKey(tempK)
        tempK.fill(0)
    }

    fun mixKeyAndHash(ikm: ByteArray) {
        val (newCk, tempH, tempK) = hkdf3(ck, ikm)
        ck.fill(0)
        ck = newCk
        mixHash(tempH)
        cipherState.initializeKey(tempK)
        tempH.fill(0)
        tempK.fill(0)
    }

    fun encryptAndHash(plaintext: ByteArray): ByteArray {
        val ciphertext = cipherState.encryptWithAd(h, plaintext)
        mixHash(ciphertext)
        return ciphertext
    }

    fun decryptAndHash(ciphertext: ByteArray): ByteArray {
        val plaintext = cipherState.decryptWithAd(h, ciphertext)
        mixHash(ciphertext)
        return plaintext
    }

    fun hasKey(): Boolean = cipherState.hasKey

    fun split(): Pair<NoiseCipherState, NoiseCipherState> {
        val (k1, k2) = hkdf2(ck, ByteArray(0))
        val c1 = NoiseCipherState(k1, 0uL)
        val c2 = NoiseCipherState(k2, 0uL)
        ck.fill(0)
        h.fill(0)
        cipherState.zeroize()
        return c1 to c2
    }

    fun zeroize() {
        ck.fill(0)
        h.fill(0)
        cipherState.zeroize()
    }

    override fun toString(): String = "NoiseSymmetricState([redacted])"

    companion object {
        private fun sha256(data: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(data)

        private fun hmacSha256(key: ByteArray, vararg inputs: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            for (chunk in inputs) mac.update(chunk)
            return mac.doFinal()
        }

        private fun hkdf2(chainingKey: ByteArray, ikm: ByteArray): Pair<ByteArray, ByteArray> {
            val tempKey = hmacSha256(chainingKey, ikm)
            val out1 = hmacSha256(tempKey, byteArrayOf(1))
            val out2 = hmacSha256(tempKey, out1, byteArrayOf(2))
            tempKey.fill(0)
            return out1 to out2
        }

        private fun hkdf3(chainingKey: ByteArray, ikm: ByteArray): Triple<ByteArray, ByteArray, ByteArray> {
            val tempKey = hmacSha256(chainingKey, ikm)
            val out1 = hmacSha256(tempKey, byteArrayOf(1))
            val out2 = hmacSha256(tempKey, out1, byteArrayOf(2))
            val out3 = hmacSha256(tempKey, out2, byteArrayOf(3))
            tempKey.fill(0)
            return Triple(out1, out2, out3)
        }
    }
}

class NoiseTransport internal constructor(
    private val sendCipher: NoiseCipherState,
    private val recvCipher: NoiseCipherState,
) {
    fun writeMessage(plaintext: ByteArray): ByteArray =
        sendCipher.encryptWithAd(ByteArray(0), plaintext)

    fun readMessage(ciphertext: ByteArray): ByteArray =
        try {
            recvCipher.decryptWithAd(ByteArray(0), ciphertext)
        } catch (_: NoiseDecryptException) {
            throw ChannelException(ChannelReject.BadHandshake)
        }

    fun zeroize() {
        sendCipher.zeroize()
        recvCipher.zeroize()
    }

    override fun toString(): String = "NoiseTransport([redacted])"
}

internal class NoiseHandshakeState(
    private val pattern: NoisePattern,
    private val initiator: Boolean,
    private val localStatic: X25519KeyPair,
    prologue: ByteArray,
    remoteStatic: ByteArray? = null,
    private val fixedEphemeral: ByteArray? = null,
    private val random: SecureRandom = SecureRandom(),
) {
    private val symmetric = NoiseSymmetricState(pattern.protocolName)
    private var localEphemeral: X25519KeyPair? = null
    private var remoteEphemeral: ByteArray? = null
    private var remoteStaticKey: ByteArray? = remoteStatic?.copyOf()
    private var psk3: ByteArray? = null
    private var messageIndex: Int = 0

    init {
        symmetric.mixHash(prologue)
        if (pattern == NoisePattern.IK) {
            val rs = if (initiator) {
                remoteStaticKey ?: throw ChannelException(ChannelReject.BadHandshake)
            } else {
                localStatic.rawPublicKey()
            }
            if (rs.size != 32) throw ChannelException(ChannelReject.BadHandshake)
            symmetric.mixHash(rs)
        }
    }

    fun setPsk3(psk: ByteArray) {
        if (psk.size != 32) throw ChannelException(ChannelReject.BadHandshake)
        psk3?.fill(0)
        psk3 = psk.copyOf()
    }

    fun remoteStaticPublicKey(): ByteArray? = remoteStaticKey?.copyOf()

    fun writeMessage(payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        when (pattern) {
            NoisePattern.XXpsk3 -> writeXxPsk3(out, payload)
            NoisePattern.IK -> writeIk(out, payload)
        }
        messageIndex++
        return out.toByteArray()
    }

    fun readMessage(message: ByteArray): ByteArray {
        val payload = when (pattern) {
            NoisePattern.XXpsk3 -> readXxPsk3(message)
            NoisePattern.IK -> readIk(message)
        }
        messageIndex++
        return payload
    }

    fun intoTransportMode(): NoiseTransport {
        val expected = when (pattern) {
            NoisePattern.XXpsk3 -> 3
            NoisePattern.IK -> 2
        }
        if (messageIndex != expected) throw ChannelException(ChannelReject.BadHandshake)
        val (c1, c2) = symmetric.split()
        localEphemeral?.zeroize()
        psk3?.fill(0)
        return if (initiator) NoiseTransport(c1, c2) else NoiseTransport(c2, c1)
    }

    fun zeroize() {
        symmetric.zeroize()
        localEphemeral?.zeroize()
        psk3?.fill(0)
    }

    private fun generateEphemeral(): X25519KeyPair {
        val pair = if (fixedEphemeral != null) {
            X25519KeyPair.fromPrivateKey(fixedEphemeral)
        } else {
            X25519KeyPair.generate(random)
        }
        localEphemeral = pair
        return pair
    }

    private fun writeXxPsk3(out: ByteArrayOutputStream, payload: ByteArray) {
        when (messageIndex) {
            0 -> {
                if (!initiator) throw ChannelException(ChannelReject.BadHandshake)
                val e = generateEphemeral()
                out.write(e.rawPublicKey())
                symmetric.mixHash(e.rawPublicKey())
                symmetric.mixKey(e.rawPublicKey())
                out.write(symmetric.encryptAndHash(payload))
            }
            1 -> {
                if (initiator) throw ChannelException(ChannelReject.BadHandshake)
                val e = generateEphemeral()
                out.write(e.rawPublicKey())
                symmetric.mixHash(e.rawPublicKey())
                symmetric.mixKey(e.rawPublicKey())
                val re = remoteEphemeral ?: throw ChannelException(ChannelReject.BadHandshake)
                symmetric.mixKey(X25519KeyPair.dh(e.rawPrivateKey(), re))
                out.write(symmetric.encryptAndHash(localStatic.rawPublicKey()))
                symmetric.mixKey(X25519KeyPair.dh(localStatic.rawPrivateKey(), re))
                out.write(symmetric.encryptAndHash(payload))
            }
            2 -> {
                if (!initiator) throw ChannelException(ChannelReject.BadHandshake)
                val re = remoteEphemeral ?: throw ChannelException(ChannelReject.BadHandshake)
                val psk = psk3 ?: throw ChannelException(ChannelReject.BadHandshake)
                out.write(symmetric.encryptAndHash(localStatic.rawPublicKey()))
                symmetric.mixKey(X25519KeyPair.dh(localStatic.rawPrivateKey(), re))
                symmetric.mixKeyAndHash(psk)
                out.write(symmetric.encryptAndHash(payload))
            }
            else -> throw ChannelException(ChannelReject.BadHandshake)
        }
    }

    private fun readXxPsk3(message: ByteArray): ByteArray {
        var offset = 0
        fun take(n: Int): ByteArray {
            if (offset + n > message.size) throw ChannelException(ChannelReject.BadHandshake)
            val slice = message.copyOfRange(offset, offset + n)
            offset += n
            return slice
        }
        return when (messageIndex) {
            0 -> {
                if (initiator) throw ChannelException(ChannelReject.BadHandshake)
                val re = take(32)
                remoteEphemeral = re
                symmetric.mixHash(re)
                symmetric.mixKey(re)
                symmetric.decryptAndHash(message.copyOfRange(offset, message.size))
            }
            1 -> {
                if (!initiator) throw ChannelException(ChannelReject.BadHandshake)
                val re = take(32)
                remoteEphemeral = re
                symmetric.mixHash(re)
                symmetric.mixKey(re)
                val e = localEphemeral ?: throw ChannelException(ChannelReject.BadHandshake)
                symmetric.mixKey(X25519KeyPair.dh(e.rawPrivateKey(), re))
                val rsLen = if (symmetric.hasKey()) 48 else 32
                val rs = symmetric.decryptAndHash(take(rsLen))
                remoteStaticKey = rs
                symmetric.mixKey(X25519KeyPair.dh(e.rawPrivateKey(), rs))
                symmetric.decryptAndHash(message.copyOfRange(offset, message.size))
            }
            2 -> {
                if (initiator) throw ChannelException(ChannelReject.BadHandshake)
                val e = localEphemeral ?: throw ChannelException(ChannelReject.BadHandshake)
                val psk = psk3 ?: throw ChannelException(ChannelReject.BadHandshake)
                val rsLen = if (symmetric.hasKey()) 48 else 32
                val rs = symmetric.decryptAndHash(take(rsLen))
                remoteStaticKey = rs
                symmetric.mixKey(X25519KeyPair.dh(e.rawPrivateKey(), rs))
                symmetric.mixKeyAndHash(psk)
                symmetric.decryptAndHash(message.copyOfRange(offset, message.size))
            }
            else -> throw ChannelException(ChannelReject.BadHandshake)
        }
    }

    private fun writeIk(out: ByteArrayOutputStream, payload: ByteArray) {
        when (messageIndex) {
            0 -> {
                if (!initiator) throw ChannelException(ChannelReject.BadHandshake)
                val rs = remoteStaticKey ?: throw ChannelException(ChannelReject.BadHandshake)
                val e = generateEphemeral()
                out.write(e.rawPublicKey())
                symmetric.mixHash(e.rawPublicKey())
                symmetric.mixKey(X25519KeyPair.dh(e.rawPrivateKey(), rs))
                out.write(symmetric.encryptAndHash(localStatic.rawPublicKey()))
                symmetric.mixKey(X25519KeyPair.dh(localStatic.rawPrivateKey(), rs))
                out.write(symmetric.encryptAndHash(payload))
            }
            1 -> {
                if (initiator) throw ChannelException(ChannelReject.BadHandshake)
                val re = remoteEphemeral ?: throw ChannelException(ChannelReject.BadHandshake)
                val rs = remoteStaticKey ?: throw ChannelException(ChannelReject.BadHandshake)
                val e = generateEphemeral()
                out.write(e.rawPublicKey())
                symmetric.mixHash(e.rawPublicKey())
                symmetric.mixKey(X25519KeyPair.dh(e.rawPrivateKey(), re))
                symmetric.mixKey(X25519KeyPair.dh(e.rawPrivateKey(), rs))
                out.write(symmetric.encryptAndHash(payload))
            }
            else -> throw ChannelException(ChannelReject.BadHandshake)
        }
    }

    private fun readIk(message: ByteArray): ByteArray {
        var offset = 0
        fun take(n: Int): ByteArray {
            if (offset + n > message.size) throw ChannelException(ChannelReject.BadHandshake)
            val slice = message.copyOfRange(offset, offset + n)
            offset += n
            return slice
        }
        return when (messageIndex) {
            0 -> {
                if (initiator) throw ChannelException(ChannelReject.BadHandshake)
                val re = take(32)
                remoteEphemeral = re
                symmetric.mixHash(re)
                symmetric.mixKey(X25519KeyPair.dh(localStatic.rawPrivateKey(), re))
                val rs = symmetric.decryptAndHash(take(48))
                remoteStaticKey = rs
                symmetric.mixKey(X25519KeyPair.dh(localStatic.rawPrivateKey(), rs))
                symmetric.decryptAndHash(message.copyOfRange(offset, message.size))
            }
            1 -> {
                if (!initiator) throw ChannelException(ChannelReject.BadHandshake)
                val e = localEphemeral ?: throw ChannelException(ChannelReject.BadHandshake)
                val re = take(32)
                remoteEphemeral = re
                symmetric.mixHash(re)
                symmetric.mixKey(X25519KeyPair.dh(e.rawPrivateKey(), re))
                symmetric.mixKey(X25519KeyPair.dh(localStatic.rawPrivateKey(), re))
                symmetric.decryptAndHash(message.copyOfRange(offset, message.size))
            }
            else -> throw ChannelException(ChannelReject.BadHandshake)
        }
    }

    override fun toString(): String = "NoiseHandshakeState([redacted])"
}
