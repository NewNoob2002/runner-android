package com.wycstudios.runner.android.stores

import com.wycstudios.runner.android.models.Account
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.DEFAULT_ORIGIN
import com.wycstudios.runner.android.models.OriginValidator
import com.wycstudios.runner.android.models.Secret
import com.wycstudios.runner.android.models.SecretRedactor
import com.wycstudios.runner.android.services.account.AccountService
import com.wycstudios.runner.android.services.account.ClientEnrollmentInfo
import com.wycstudios.runner.android.services.account.EnrollmentState
import com.wycstudios.runner.android.services.account.HubRpcException
import com.wycstudios.runner.android.services.keystore.AccountCredential
import com.wycstudios.runner.android.services.keystore.PendingSignOut
import com.wycstudios.runner.android.services.keystore.SecretStore
import com.wycstudios.runner.android.services.keystore.SecretStoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.atomic.AtomicLong

sealed class AccountState {
    data class SignedOut(val lastError: String? = null) : AccountState()

    data class Enrolling(
        val origin: String,
        val deviceCode: Secret,
        val userCode: String,
        val verificationUri: String,
        val verificationUriComplete: String,
        val intervalSeconds: Int,
        val expiresAtMs: Long,
    ) : AccountState() {
        override fun toString(): String =
            "AccountState.Enrolling(origin=$origin, userCode=$userCode, expiresAtMs=$expiresAtMs)"
    }

    data class SignedIn(
        val origin: String,
        val clientId: String,
        val account: Account,
        val hosts: List<Computer> = emptyList(),
        val syncing: Boolean = false,
        val initialHostSyncPending: Boolean = true,
        val lastError: String? = null,
    ) : AccountState()
}

data class SyncedAccountHosts(
    val origin: String,
    val credential: Secret,
    val hosts: List<Computer>,
) {
    override fun toString(): String =
        "SyncedAccountHosts(origin=$origin, credential=[redacted], hostCount=${hosts.size})"
}

/**
 * Owns optional Runner Hub account enrollment, polling, host directory sync, and rollback-safe
 * `pendingSignOuts` revocation. Makes zero hosted-service calls when signed out, and fences every
 * asynchronous response to the initiating enrollment/credential generation.
 */
class AccountStore(
    private val secretStore: SecretStore,
    private val service: AccountService,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private class BrowserVisit(val expiresAtMs: Long, var canReturn: Boolean)

    private val stateLock = Any()
    private val generation = AtomicLong(0L)
    private val pollMutex = Mutex()
    private var browserVisit: BrowserVisit? = null
    private val pollWakeSignal = Channel<Unit>(Channel.CONFLATED)
    private var activeCredential: AccountCredential? = null
    private val _state: MutableStateFlow<AccountState>
    val state: StateFlow<AccountState>

    init {
        val (initialState, initialCred) = loadSavedAccount()
        activeCredential = initialCred
        _state = MutableStateFlow(initialState)
        state = _state.asStateFlow()
    }

    val isSignedIn: Boolean
        get() = _state.value is AccountState.SignedIn

    /**
     * Returns the active credential ONLY when [state] is [AccountState.SignedIn] and matches the
     * in-memory active session. Never returns a credential while [AccountState.SignedOut] or
     * [AccountState.Enrolling], even if secure storage later recovers or a revoke delete failed.
     */
    fun currentCredential(): AccountCredential? = synchronized(stateLock) {
        currentCredentialLocked()
    }

    /**
     * Explicitly attempts to restore a previously saved account credential from [SecretStore]
     * while signed out (e.g. after transient Keystore unavailability recovers).
     */
    fun restoreSavedSession(): Boolean = synchronized(stateLock) {
        if (_state.value !is AccountState.SignedOut) return false
        val (loadedState, loadedCred) = loadSavedAccount()
        if (loadedCred == null) {
            if (loadedState is AccountState.SignedOut && loadedState.lastError != null) {
                _state.value = loadedState
            }
            return false
        }
        activeCredential = loadedCred
        generation.incrementAndGet()
        _state.value = loadedState
        true
    }

    suspend fun startEnrollment(
        clientInfo: ClientEnrollmentInfo,
        origin: String = DEFAULT_ORIGIN,
    ): Result<AccountState.Enrolling> {
        val canonicalOrigin = OriginValidator.canonicalOrigin(origin).getOrElse { err ->
            synchronized(stateLock) {
                activeCredential = null
                generation.incrementAndGet()
                _state.value = AccountState.SignedOut(lastError = err.message?.let(SecretRedactor::redact))
            }
            return Result.failure(err)
        }
        val startGen = synchronized(stateLock) {
            browserVisit = null
            activeCredential = null
            generation.incrementAndGet()
        }
        val resp = service.startClientEnrollment(canonicalOrigin, clientInfo).getOrElse { err ->
            synchronized(stateLock) {
                if (generation.get() == startGen) {
                    _state.value = AccountState.SignedOut(lastError = err.message?.let(SecretRedactor::redact))
                }
            }
            return Result.failure(err)
        }
        val enrolling = AccountState.Enrolling(
            origin = canonicalOrigin,
            deviceCode = Secret(resp.deviceCode),
            userCode = resp.userCode,
            verificationUri = resp.verificationUri,
            verificationUriComplete = resp.verificationUriComplete,
            intervalSeconds = resp.interval.coerceAtLeast(1),
            expiresAtMs = clockMs() + resp.expiresIn.coerceAtLeast(1) * 1_000L,
        )
        synchronized(stateLock) {
            if (generation.get() != startGen) {
                return Result.failure(CancellationException("Enrollment superseded."))
            }
            _state.value = enrolling
        }
        return Result.success(enrolling)
    }

    suspend fun pollOnce(): Result<EnrollmentState> {
        val (enrolling, pollGen) = synchronized(stateLock) {
            val cur = _state.value as? AccountState.Enrolling
                ?: return Result.failure(IllegalStateException("No enrollment in progress."))
            cur to generation.get()
        }
        if (clockMs() >= enrolling.expiresAtMs) {
            synchronized(stateLock) {
                if (generation.get() == pollGen && _state.value === enrolling) {
                    generation.incrementAndGet()
                    _state.value = AccountState.SignedOut(lastError = "Sign-in code expired.")
                }
            }
            return Result.success(EnrollmentState.Expired)
        }
        val poll = service.pollEnrollment(enrolling.origin, enrolling.deviceCode).getOrElse { err ->
            return Result.failure(err)
        }
        var shouldFlushPending = false
        synchronized(stateLock) {
            // Fence against cancellation, sign-out, or a newer enrollment started while polling.
            if (generation.get() != pollGen || _state.value !== enrolling) {
                return Result.failure(CancellationException("Enrollment was cancelled or superseded."))
            }
            when (poll.state) {
                EnrollmentState.Pending, EnrollmentState.Unspecified -> Unit
                EnrollmentState.Denied -> {
                    generation.incrementAndGet()
                    _state.value = AccountState.SignedOut(lastError = "Sign-in request was denied.")
                }
                EnrollmentState.Expired -> {
                    generation.incrementAndGet()
                    _state.value = AccountState.SignedOut(lastError = "Sign-in code expired.")
                }
                EnrollmentState.Approved -> {
                    val cred = AccountCredential(
                        origin = enrolling.origin,
                        clientId = poll.clientId.ifEmpty { poll.hostId },
                        credential = Secret(poll.credential),
                        account = poll.account ?: Account(),
                    )
                    try {
                        secretStore.putAccountCredential(cred)
                    } catch (err: SecretStoreException) {
                        activeCredential = null
                        generation.incrementAndGet()
                        _state.value = AccountState.SignedOut(lastError = err.message?.let(SecretRedactor::redact))
                        return Result.failure(err)
                    }
                    activeCredential = cred
                    generation.incrementAndGet()
                    _state.value = AccountState.SignedIn(
                        origin = cred.origin,
                        clientId = cred.clientId,
                        account = cred.account,
                    )
                    shouldFlushPending = true
                }
            }
        }
        if (shouldFlushPending) {
            flushPendingSignOuts()
        }
        return Result.success(poll.state)
    }

    internal fun beginBrowserVisit(enrolling: AccountState.Enrolling): String? = synchronized(stateLock) {
        if (_state.value !== enrolling || clockMs() >= enrolling.expiresAtMs) return null
        val complete = enrolling.verificationUriComplete
        val url = complete.toHttpUrlOrNull()
        browserVisit = BrowserVisit(enrolling.expiresAtMs, canReturn = url != null)
        if (url == null) return complete.ifBlank { enrolling.verificationUri }
        url.newBuilder().setQueryParameter("app", "runner-android").build().toString()
    }

    internal fun claimBrowserReturn(): Boolean = synchronized(stateLock) {
        val visit = browserVisit ?: return false
        // A background poll can finish before the browser hands control back.
        if (!visit.canReturn || _state.value is AccountState.SignedOut || clockMs() >= visit.expiresAtMs) return false
        visit.canReturn = false
        true
    }

    internal fun onActivityResumed(wasStopped: Boolean) = synchronized(stateLock) {
        // Both a manual close and a claimed callback wake the same poll, once Runner is foreground.
        val fromBrowser = browserVisit != null
        browserVisit = null
        if ((fromBrowser || wasStopped) && _state.value is AccountState.Enrolling) {
            pollWakeSignal.trySend(Unit)
        }
    }

    suspend fun pollUntilFinished(): Result<EnrollmentState> {
        val initial = _state.value as? AccountState.Enrolling
            ?: return Result.failure(IllegalStateException("No enrollment in progress."))
        return pollMutex.withLock { pollUntilFinished(initial) }
    }

    private suspend fun pollUntilFinished(initial: AccountState.Enrolling): Result<EnrollmentState> {
        val baseIntervalSeconds = initial.intervalSeconds.coerceAtLeast(1).toLong()
        var currentIntervalSeconds = baseIntervalSeconds

        while (true) {
            if (_state.value !== initial) {
                return Result.failure(CancellationException("Enrollment was cancelled or superseded."))
            }
            pollWakeSignal.tryReceive()

            val startedAtMs = clockMs()
            val attempt = pollOnce()
            if (attempt.isSuccess) {
                val state = attempt.getOrThrow()
                if (state != EnrollmentState.Pending) return Result.success(state)
                currentIntervalSeconds = baseIntervalSeconds
                val intervalMs = baseIntervalSeconds * 1_000L
                waitForNextPoll(initial, intervalMs, earliestMs = startedAtMs + intervalMs)
                continue
            }

            val err = attempt.exceptionOrNull()!!
            if (err is CancellationException) {
                currentCoroutineContext().ensureActive()
                return Result.failure(err)
            }
            if (err is SecretStoreException) {
                return Result.failure(err)
            }
            if (err is HubRpcException) {
                when (err.code) {
                    in TERMINAL_POLL_ERROR_CODES -> return Result.failure(err)
                    "resource_exhausted" -> {
                        currentIntervalSeconds = maxOf(
                            currentIntervalSeconds + RESOURCE_EXHAUSTED_STEP_SECONDS,
                            err.retryAfterSeconds ?: 0L,
                        )
                        waitForNextPoll(initial, currentIntervalSeconds * 1_000L)
                        continue
                    }
                    else -> {
                        currentIntervalSeconds = minOf(MAX_POLL_BACKOFF_SECONDS, currentIntervalSeconds * 2L)
                        waitForNextPoll(initial, currentIntervalSeconds * 1_000L)
                        continue
                    }
                }
            }
            return Result.failure(err)
        }
    }

    private suspend fun waitForNextPoll(
        enrolling: AccountState.Enrolling,
        delayMs: Long,
        earliestMs: Long = 0L,
    ) {
        var remainingMs = minOf(delayMs, enrolling.expiresAtMs - clockMs())
        while (remainingMs > 0 && _state.value === enrolling) {
            withTimeoutOrNull(remainingMs) { pollWakeSignal.receive() } ?: return
            // Wake through backoff, but don't turn a recent Pending into a rate-limited double poll.
            remainingMs = minOf(earliestMs, enrolling.expiresAtMs) - clockMs()
        }
    }

    fun cancelEnrollment() = synchronized(stateLock) {
        if (_state.value is AccountState.Enrolling) {
            browserVisit = null
            generation.incrementAndGet()
            _state.value = AccountState.SignedOut()
            pollWakeSignal.trySend(Unit)
        }
    }

    /**
     * Refreshes the account's hosted computer list. Guarantees zero HTTP calls when signed out,
     * and fences results + 401 handling to the initiating credential.
     */
    suspend fun refreshHosts(): Result<List<Computer>> =
        refreshHostsWithContext().map { it?.hosts.orEmpty() }

    internal suspend fun refreshHostsWithContext(
        merge: (SyncedAccountHosts) -> Unit = {},
    ): Result<SyncedAccountHosts?> {
        val (cred, reqGen) = synchronized(stateLock) {
            val current = _state.value as? AccountState.SignedIn ?: return Result.success(null)
            val active = currentCredentialLocked() ?: return Result.success(null)
            _state.value = current.copy(syncing = true)
            active to generation.get()
        }
        return service.listAccountHosts(cred.origin, cred.credential)
            .mapCatching { hosts ->
                val synced = SyncedAccountHosts(cred.origin, cred.credential, hosts)
                if (generation.get() == reqGen && currentCredential() == cred) merge(synced)
                synced
            }
            .fold(
                onSuccess = { synced ->
                    val accepted = synchronized(stateLock) {
                        if (generation.get() != reqGen || currentCredentialLocked() != cred) {
                            false
                        } else {
                            val latest = _state.value as? AccountState.SignedIn
                            if (latest != null) {
                                _state.value = latest.copy(
                                    hosts = synced.hosts,
                                    syncing = false,
                                    initialHostSyncPending = false,
                                    lastError = null,
                                )
                            }
                            true
                        }
                    }
                    if (accepted) {
                        Result.success(synced)
                    } else {
                        Result.failure(CancellationException("Account changed during host sync."))
                    }
                },
                onFailure = { err ->
                    synchronized(stateLock) {
                        if (generation.get() == reqGen && currentCredentialLocked() == cred) {
                            if (err is HubRpcException && err.code == "unauthenticated") {
                                activeCredential = null
                                generation.incrementAndGet()
                                _state.value = AccountState.SignedOut(
                                    lastError = "Session revoked. Sign in again to use Relay.",
                                )
                                runCatching { secretStore.deleteAccountCredential() }
                            } else {
                                val latest = _state.value as? AccountState.SignedIn
                                if (latest != null) {
                                    _state.value = latest.copy(
                                        syncing = false,
                                        initialHostSyncPending = false,
                                        lastError = err.message?.let(SecretRedactor::redact) ?: "Computer directory unavailable.",
                                    )
                                }
                            }
                        }
                    }
                    Result.failure(err)
                },
            )
    }

    /**
     * Called when a Relay WebSocket closes with 4401 (`unauthenticated`) or HTTP 401.
     * Fenced to [credential] so a late close from a replaced account cannot sign out a new account.
     */
    fun onRelayUnauthenticated(origin: String, credential: Secret) = synchronized(stateLock) {
        val current = currentCredentialLocked() ?: return
        if (current.origin == origin && current.credential.value == credential.value) {
            activeCredential = null
            generation.incrementAndGet()
            _state.value = AccountState.SignedOut(
                lastError = "Session revoked. Sign in again to use Relay.",
            )
            runCatching { secretStore.deleteAccountCredential() }
        }
    }

    /**
     * Rollback-safe sign-out: persists the credential into `pendingSignOuts` BEFORE removing local
     * account state, then attempts server revocation. Preserves all direct-paired computers and keys.
     */
    suspend fun signOut(): Result<Unit> {
        synchronized(stateLock) {
            browserVisit = null
            val saved = try {
                activeCredential ?: secretStore.getAccountCredential()
            } catch (err: SecretStoreException) {
                return Result.failure(err)
            }
            if (saved == null) {
                activeCredential = null
                generation.incrementAndGet()
                _state.value = AccountState.SignedOut()
                return Result.success(Unit)
            }
            val pending = PendingSignOut(origin = saved.origin, credential = saved.credential)
            try {
                secretStore.addPendingSignOut(pending)
                secretStore.deleteAccountCredential()
            } catch (err: SecretStoreException) {
                return Result.failure(err)
            }
            activeCredential = null
            generation.incrementAndGet()
            _state.value = AccountState.SignedOut()
        }
        // Only flush once local state is already signed out.
        return flushPendingSignOuts()
    }

    suspend fun flushPendingSignOuts(): Result<Unit> {
        val pendingList = try {
            secretStore.getPendingSignOuts()
        } catch (err: SecretStoreException) {
            return Result.failure(err)
        }
        if (pendingList.isEmpty()) return Result.success(Unit)
        var lastFailure: Throwable? = null
        for (pending in pendingList) {
            val res = service.signOutClient(pending.origin, pending.credential)
            if (res.isSuccess) {
                runCatching { secretStore.removePendingSignOut(pending) }
            } else {
                val err = res.exceptionOrNull()
                if (err is HubRpcException && err.code == "unauthenticated") {
                    runCatching { secretStore.removePendingSignOut(pending) }
                } else {
                    lastFailure = err
                }
            }
        }
        return lastFailure?.let { Result.failure(it) } ?: Result.success(Unit)
    }

    private fun currentCredentialLocked(): AccountCredential? {
        val signedIn = _state.value as? AccountState.SignedIn ?: return null
        return activeCredential?.takeIf {
            it.origin == signedIn.origin && it.clientId == signedIn.clientId
        }
    }

    private fun loadSavedAccount(): Pair<AccountState, AccountCredential?> {
        val saved = try {
            secretStore.getAccountCredential()
        } catch (err: SecretStoreException) {
            return AccountState.SignedOut(lastError = err.message?.let(SecretRedactor::redact)) to null
        } ?: return AccountState.SignedOut() to null
        val canonical = OriginValidator.canonicalOrigin(saved.origin).getOrNull()
            ?: return AccountState.SignedOut(lastError = "Saved account has an invalid origin.") to null
        val normalized = saved.copy(origin = canonical)
        return AccountState.SignedIn(
            origin = normalized.origin,
            clientId = normalized.clientId,
            account = normalized.account,
        ) to normalized
    }

    companion object {
        private const val RESOURCE_EXHAUSTED_STEP_SECONDS: Long = 5L
        private const val MAX_POLL_BACKOFF_SECONDS: Long = 60L
        private val TERMINAL_POLL_ERROR_CODES = setOf(
            "invalid_argument",
            "permission_denied",
            "protocol",
        )
    }
}
