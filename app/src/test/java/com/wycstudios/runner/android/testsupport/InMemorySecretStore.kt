package com.wycstudios.runner.android.testsupport

import com.wycstudios.runner.android.services.keystore.AccountCredential
import com.wycstudios.runner.android.services.keystore.PairedHostKeys
import com.wycstudios.runner.android.services.keystore.PendingSignOut
import com.wycstudios.runner.android.services.keystore.SecretStore

class InMemorySecretStore : SecretStore {
    private val lock = Any()
    private var accountCred: AccountCredential? = null
    private val pending = mutableListOf<PendingSignOut>()
    private val hostKeys = LinkedHashMap<String, PairedHostKeys>()

    override fun getAccountCredential(): AccountCredential? = synchronized(lock) { accountCred }

    override fun putAccountCredential(credential: AccountCredential) = synchronized(lock) {
        accountCred = credential
    }

    override fun deleteAccountCredential() = synchronized(lock) {
        accountCred = null
    }

    override fun getPendingSignOuts(): List<PendingSignOut> = synchronized(lock) { pending.toList() }

    override fun addPendingSignOut(pending: PendingSignOut) = synchronized(lock) {
        if (this.pending.none { it.origin == pending.origin && it.credential.value == pending.credential.value }) {
            this.pending.add(pending)
        }
    }

    override fun removePendingSignOut(pending: PendingSignOut) {
        synchronized(lock) {
            this.pending.removeAll { it.origin == pending.origin && it.credential.value == pending.credential.value }
        }
    }

    override fun getHostKeys(fingerprint: String): PairedHostKeys? = synchronized(lock) { hostKeys[fingerprint] }

    override fun putHostKeys(keys: PairedHostKeys) = synchronized(lock) {
        hostKeys[keys.fingerprint] = keys
    }

    override fun deleteHostKeys(fingerprint: String) {
        synchronized(lock) {
            hostKeys.remove(fingerprint)
        }
    }

    override fun listHostKeyFingerprints(): Set<String> = synchronized(lock) { hostKeys.keys.toSet() }
}
