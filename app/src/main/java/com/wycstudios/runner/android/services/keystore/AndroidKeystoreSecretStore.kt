package com.wycstudios.runner.android.services.keystore

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.wycstudios.runner.android.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface VaultCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

/**
 * Atomic encrypted vault storage backing [AndroidKeystoreSecretStore].
 *
 * Existing ciphertext is NEVER deleted, quarantined, or overwritten with a fabricated empty vault
 * on Keystore/provider/IO/decryption failure: reads and read-modify-writes fail with
 * [SecretStoreUnavailableException] so existing pairings and pending revocations remain intact.
 */
internal class EncryptedVaultSecretStore(
    private val vaultDir: File,
    private val cipher: VaultCipher,
) : SecretStore {

    @Serializable
    private data class Vault(
        val version: Int = 1,
        val accountCredential: AccountCredential? = null,
        val pendingSignOuts: List<PendingSignOut> = emptyList(),
        val hostKeys: Map<String, PairedHostKeys> = emptyMap(),
    )

    private val lock = Any()
    internal val vaultFile: File = File(vaultDir, "vault.enc")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun getAccountCredential(): AccountCredential? = synchronized(lock) {
        readVault().accountCredential
    }

    override fun putAccountCredential(credential: AccountCredential) = synchronized(lock) {
        val current = readVault()
        writeVault(current.copy(accountCredential = credential))
    }

    override fun deleteAccountCredential() = synchronized(lock) {
        val current = readVault()
        if (current.accountCredential != null) {
            writeVault(current.copy(accountCredential = null))
        }
    }

    override fun getPendingSignOuts(): List<PendingSignOut> = synchronized(lock) {
        readVault().pendingSignOuts
    }

    override fun addPendingSignOut(pending: PendingSignOut) = synchronized(lock) {
        val current = readVault()
        if (current.pendingSignOuts.any {
                it.origin == pending.origin && it.credential.value == pending.credential.value
            }
        ) {
            return
        }
        writeVault(current.copy(pendingSignOuts = current.pendingSignOuts + pending))
    }

    override fun removePendingSignOut(pending: PendingSignOut) = synchronized(lock) {
        val current = readVault()
        val updated = current.pendingSignOuts.filterNot {
            it.origin == pending.origin && it.credential.value == pending.credential.value
        }
        if (updated.size != current.pendingSignOuts.size) {
            writeVault(current.copy(pendingSignOuts = updated))
        }
    }

    override fun getHostKeys(fingerprint: String): PairedHostKeys? = synchronized(lock) {
        readVault().hostKeys[fingerprint]
    }

    override fun putHostKeys(keys: PairedHostKeys) = synchronized(lock) {
        val current = readVault()
        writeVault(current.copy(hostKeys = current.hostKeys + (keys.fingerprint to keys)))
    }

    override fun deleteHostKeys(fingerprint: String) = synchronized(lock) {
        val current = readVault()
        if (fingerprint in current.hostKeys) {
            writeVault(current.copy(hostKeys = current.hostKeys - fingerprint))
        }
    }

    override fun listHostKeyFingerprints(): Set<String> = synchronized(lock) {
        readVault().hostKeys.keys
    }

    private fun readVault(): Vault {
        if (!vaultFile.exists()) return Vault()
        val payload = try {
            vaultFile.readBytes()
        } catch (err: IOException) {
            throw SecretStoreUnavailableException("Could not read secure vault.", err)
        }
        if (payload.isEmpty()) {
            throw SecretStoreUnavailableException("Secure vault file is truncated or corrupt.")
        }
        val plaintext = try {
            cipher.decrypt(payload)
        } catch (err: SecretStoreException) {
            throw err
        } catch (err: Exception) {
            throw SecretStoreUnavailableException("Secure storage could not decrypt vault.", err)
        }
        return try {
            val decoded = json.decodeFromString(Vault.serializer(), plaintext.toString(Charsets.UTF_8))
            if (decoded.version != 1) {
                throw SecretStoreUnavailableException("Unsupported secure vault version: ${decoded.version}.")
            }
            decoded
        } catch (err: SecretStoreException) {
            throw err
        } catch (err: Exception) {
            throw SecretStoreUnavailableException("Secure vault content is unreadable.", err)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun writeVault(vault: Vault) {
        if (!vaultDir.exists() && !vaultDir.mkdirs() && !vaultDir.exists()) {
            throw SecretStoreUnavailableException("Could not create secure vault directory.")
        }
        val plaintext = json.encodeToString(Vault.serializer(), vault).toByteArray(Charsets.UTF_8)
        val encrypted = try {
            cipher.encrypt(plaintext)
        } catch (err: SecretStoreException) {
            throw err
        } catch (err: Exception) {
            throw SecretStoreUnavailableException("Secure storage could not encrypt vault.", err)
        } finally {
            plaintext.fill(0)
        }
        val tmp = try {
            File.createTempFile("vault-", ".tmp", vaultDir)
        } catch (err: IOException) {
            throw SecretStoreUnavailableException("Could not create temporary vault file.", err)
        }
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(encrypted)
                fos.flush()
                fos.fd.sync()
            }
            moveAtomically(tmp, vaultFile)
        } catch (err: Throwable) {
            tmp.delete()
            if (err is SecretStoreException) throw err
            throw SecretStoreUnavailableException("Could not persist secure vault.", err)
        }
    }

    companion object {
        internal fun moveAtomically(src: File, dst: File) {
            try {
                Files.move(
                    src.toPath(),
                    dst.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}

/**
 * Android Keystore-backed non-backupable [SecretStore].
 *
 * Encrypts a single vault file inside [Context.getNoBackupFilesDir] using a hardware-backed
 * AES-256-GCM key stored in `AndroidKeyStore`.
 */
class AndroidKeystoreSecretStore(
    context: Context,
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretStore {

    private val delegate = EncryptedVaultSecretStore(
        vaultDir = File(context.noBackupFilesDir, "runner-secrets"),
        cipher = AndroidKeystoreVaultCipher(keyAlias),
    )

    override fun getAccountCredential(): AccountCredential? = delegate.getAccountCredential()
    override fun putAccountCredential(credential: AccountCredential) = delegate.putAccountCredential(credential)
    override fun deleteAccountCredential() = delegate.deleteAccountCredential()
    override fun getPendingSignOuts(): List<PendingSignOut> = delegate.getPendingSignOuts()
    override fun addPendingSignOut(pending: PendingSignOut) = delegate.addPendingSignOut(pending)
    override fun removePendingSignOut(pending: PendingSignOut) = delegate.removePendingSignOut(pending)
    override fun getHostKeys(fingerprint: String): PairedHostKeys? = delegate.getHostKeys(fingerprint)
    override fun putHostKeys(keys: PairedHostKeys) = delegate.putHostKeys(keys)
    override fun deleteHostKeys(fingerprint: String) = delegate.deleteHostKeys(fingerprint)
    override fun listHostKeyFingerprints(): Set<String> = delegate.listHostKeyFingerprints()

    private class AndroidKeystoreVaultCipher(
        private val keyAlias: String,
    ) : VaultCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            return ByteArray(iv.size + ciphertext.size).also { out ->
                System.arraycopy(iv, 0, out, 0, iv.size)
                System.arraycopy(ciphertext, 0, out, iv.size, ciphertext.size)
            }
        }

        override fun decrypt(ciphertext: ByteArray): ByteArray {
            if (ciphertext.size <= GCM_IV_LEN) {
                throw SecretStoreUnavailableException("Vault ciphertext is truncated.")
            }
            val iv = ciphertext.copyOfRange(0, GCM_IV_LEN)
            val body = ciphertext.copyOfRange(GCM_IV_LEN, ciphertext.size)
            val key = getExistingKey()
                ?: throw SecretStoreUnavailableException("Android Keystore key is unavailable.")
            return try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.doFinal(body)
            } catch (err: GeneralSecurityException) {
                throw SecretStoreUnavailableException("Failed to decrypt secure vault.", err)
            }
        }

        private fun getExistingKey(): SecretKey? {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            return ks.getKey(keyAlias, null) as? SecretKey
        }

        private fun getOrCreateKey(): SecretKey {
            getExistingKey()?.let { return it }
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "${BuildConfig.APPLICATION_ID}.secret_vault_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LEN = 12
        private const val GCM_TAG_BITS = 128
    }
}
