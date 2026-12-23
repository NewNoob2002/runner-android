package com.wycstudios.runner.android.services.keystore

import com.wycstudios.runner.android.models.Account
import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.Secret
import com.wycstudios.runner.android.services.channel.X25519KeyPair
import kotlinx.serialization.Serializable

@Serializable
data class AccountCredential(
    val origin: String,
    val clientId: String,
    val credential: Secret,
    val account: Account = Account(),
) {
    override fun toString(): String =
        "AccountCredential(origin=$origin, clientId=$clientId, credential=[redacted], account=$account)"
}

@Serializable
data class PendingSignOut(
    val origin: String,
    val credential: Secret,
) {
    override fun toString(): String = "PendingSignOut(origin=$origin, credential=[redacted])"
}

@Serializable
data class PairedHostKeys(
    val fingerprint: String,
    val clientPrivateKeyBase64: String,
    val hostPublicKeyBase64: String,
    val pairedAt: String,
) {
    fun clientKeyPair(): X25519KeyPair {
        val raw = Fingerprint.decodeKey(clientPrivateKeyBase64)
            ?: throw IllegalStateException("Corrupt client private key for $fingerprint")
        return try {
            X25519KeyPair.fromPrivateKey(raw)
        } finally {
            raw.fill(0)
        }
    }

    fun hostPublicKey(): ByteArray =
        Fingerprint.decodeKey(hostPublicKeyBase64)
            ?: throw IllegalStateException("Corrupt host public key for $fingerprint")

    override fun toString(): String =
        "PairedHostKeys(fingerprint=$fingerprint, pairedAt=$pairedAt, [redacted])"

    companion object {
        fun fromRaw(
            fingerprint: String,
            clientPrivateKey: ByteArray,
            hostPublicKey: ByteArray,
            pairedAt: String,
        ): PairedHostKeys {
            require(Fingerprint.isValid(fingerprint)) { "Invalid host fingerprint." }
            require(clientPrivateKey.size == 32) { "Client private key must be 32 bytes." }
            require(hostPublicKey.size == 32) { "Host public key must be 32 bytes." }
            return PairedHostKeys(
                fingerprint = fingerprint,
                clientPrivateKeyBase64 = Fingerprint.encodeKey(clientPrivateKey),
                hostPublicKeyBase64 = Fingerprint.encodeKey(hostPublicKey),
                pairedAt = pairedAt,
            )
        }
    }
}

/**
 * Recoverable storage failure surfaced when Keystore or encrypted vault storage cannot be read
 * or written without risking loss of existing pairings or pending revocations.
 */
open class SecretStoreException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

class SecretStoreUnavailableException(
    message: String,
    cause: Throwable? = null,
) : SecretStoreException(message, cause)

/**
 * Non-backupable secret storage boundary for Hub account credentials, pending sign-outs,
 * per-fingerprint X25519 client keys, and pinned host static public keys.
 */
interface SecretStore {
    fun getAccountCredential(): AccountCredential?
    fun putAccountCredential(credential: AccountCredential)
    fun deleteAccountCredential()

    fun getPendingSignOuts(): List<PendingSignOut>
    fun addPendingSignOut(pending: PendingSignOut)
    fun removePendingSignOut(pending: PendingSignOut)

    fun getHostKeys(fingerprint: String): PairedHostKeys?
    fun putHostKeys(keys: PairedHostKeys)
    fun deleteHostKeys(fingerprint: String)
    fun listHostKeyFingerprints(): Set<String>
}
