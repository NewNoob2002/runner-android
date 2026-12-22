package com.wycstudios.runner.android.stores

import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.DirectEndpoint
import com.wycstudios.runner.android.models.DirectEndpointTestResult
import com.wycstudios.runner.android.models.DirectProbeFailureKind
import com.wycstudios.runner.android.models.DirectRouteDiagnostic
import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.OUTGOING_TURNED_OFF_ERROR
import com.wycstudios.runner.android.models.OriginValidator
import com.wycstudios.runner.android.models.PairingLink
import com.wycstudios.runner.android.models.PinValidator
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.models.Secret
import com.wycstudios.runner.android.services.channel.PairMode
import com.wycstudios.runner.android.services.channel.X25519KeyPair
import com.wycstudios.runner.android.services.connection.HostClient
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.services.connection.RelayCooldownTracker
import com.wycstudios.runner.android.services.connection.RouteTarget
import com.wycstudios.runner.android.services.connection.WebSocketDialer
import com.wycstudios.runner.android.services.connection.monotonicTimeMs
import com.wycstudios.runner.android.services.keystore.LocalComputer
import com.wycstudios.runner.android.services.keystore.LocalComputerStore
import com.wycstudios.runner.android.services.keystore.PairedHostKeys
import com.wycstudios.runner.android.services.keystore.RelayRef
import com.wycstudios.runner.android.services.keystore.SecretStore
import com.wycstudios.runner.android.services.keystore.SecretStoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.EmptyCoroutineContext

const val LOCAL_NETWORK_PERMISSION_ERROR: String =
    "Local network permission is required to reach this computer over LAN."

class LocalNetworkPermissionRequiredException(
    message: String = LOCAL_NETWORK_PERMISSION_ERROR,
) : IllegalStateException(message)

data class StandbyProbeSnapshot(
    val reachableRoute: RouteKind? = null,
    val rttMs: Int? = null,
    val lanDiagnostic: DirectRouteDiagnostic? = null,
    val tailscaleDiagnostic: DirectRouteDiagnostic? = null,
)

data class SessionsState(
    val computer: Computer?,
    val isLoadingSessions: Boolean,
    val directoryUnavailable: Boolean = false,
) {
    val sessionsComputerName: String
        get() = computer?.name ?: if (isLoadingSessions) "Finding computers…" else "No computer"
}

/**
 * Process-scoped coordinator enforcing:
 * - Single active open host (`openSessionsHost`) with at most 1 persistent [HostClient]
 * - Retained per-fingerprint [HostStore]s across host switches and configuration changes
 * - Origin-scoped Relay credentials (never sending Bearer tokens to foreign origins)
 * - Shared 4-slot bounded standby direct reachability probes (0 Relay probes)
 * - Shared Relay `Retry-After` cooldown across reconnects without blocking direct routes
 * - Verified Test & Save manual endpoint edits (`Noise_IK` + `hello`/`welcome` v1 before saving)
 */
class Hosts(
    private val secretStore: SecretStore,
    private val localStore: LocalComputerStore,
    private val accountStore: AccountStore,
    private val preferencesStore: PreferencesStore,
    private val dialer: WebSocketDialer,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val nowIso: () -> String = { Instant.now().toString() },
    private val handshakeTimeoutMs: Long = 10_000L,
    private val standbyProbeTimeoutMs: Long = 3_000L,
    private val closeSettleTimeoutMs: Long = 250L,
    private val helloBuild: String = BuildConfig.VERSION_NAME,
    private val deferTerminalHandled: Boolean = true,
    val relayCooldown: RelayCooldownTracker = RelayCooldownTracker(clockMs),
    private val canUseLan: () -> Boolean = { true },
    private val ioDispatcher: CoroutineDispatcher? = null,
    private val onHostActivity: (() -> Unit)? = null,
    private val canAutoReconnect: () -> Boolean = { true },
    private val networkHandoffPingTimeoutMs: Long = NETWORK_HANDOFF_PING_TIMEOUT_MS,
    private val autoReconnectBaseDelayMs: Long = DEFAULT_AUTO_RECONNECT_BASE_DELAY_MS,
    private val autoReconnectMaxDelayMs: Long = DEFAULT_AUTO_RECONNECT_MAX_DELAY_MS,
    private val autoReconnectMaxAttempts: Int = DEFAULT_AUTO_RECONNECT_MAX_ATTEMPTS,
    private val monotonicMs: () -> Long = ::monotonicTimeMs,
) {
    private val reconcileMutex = Mutex()
    private val standbyProbeSemaphore = Semaphore(STANDBY_PROBE_CONCURRENCY)
    private val storesLock = Any()
    private val hostStores = LinkedHashMap<String, HostStore>()

    private sealed class HostIntent {
        val done: CompletableDeferred<Unit> = CompletableDeferred()

        data class OpenHost(val fingerprint: String?, val generation: Long) : HostIntent()
        data class EnsureOpen(val generation: Long) : HostIntent()
        data class ReconcileRouteChange(val fingerprint: String, val enabled: Boolean) : HostIntent()
        data class ReconcileTurnedOff(val fingerprint: String, val turnedOff: Boolean) : HostIntent()
        data class ReorderRoutes(val fingerprint: String) : HostIntent()
        data class ResetPolicy(val fingerprint: String) : HostIntent()
        class OnLanPermissionGranted : HostIntent()
        class DisconnectActive : HostIntent()
        data class NetworkTransition(val forceReconnect: Boolean) : HostIntent()
        data class AutoReconnect(val fingerprint: String, val epoch: Long) : HostIntent()
    }

    private val policyWriteChannel = Channel<Pair<() -> Unit, HostIntent>>(capacity = Channel.UNLIMITED)
    private val intentChannel = Channel<HostIntent>(capacity = Channel.UNLIMITED)
    private val dialLock = Any()
    private var inFlightDialJob: Job? = null
    private var inFlightDialTarget: String? = null
    private var inFlightDialIsAutoReconnect: Boolean = false
    private var latestOpenGeneration: Long = 0L
    private var pendingEnsureOpenJob: Job? = null

    private val autoReconnectLock = Any()
    @Volatile
    private var appInForeground: Boolean = false
    @Volatile
    private var disconnectedByCaller: Boolean = false
    private var autoReconnectJob: Job? = null
    private var autoReconnectTargetFp: String? = null
    private var autoReconnectAttempts: Int = 0
    private var autoReconnectEpoch: Long = 0L
    private var autoReconnectTriggeredForClient: HostClient? = null

    private val _connectAttemptGeneration = MutableStateFlow(0L)
    internal val connectAttemptGeneration: StateFlow<Long> = _connectAttemptGeneration.asStateFlow()

    private val _openSessionsHost = MutableStateFlow<String?>(null)
    val openSessionsHost: StateFlow<String?> = _openSessionsHost.asStateFlow()

    private val _activeConnection = MutableStateFlow<Pair<String?, HostConnectionState>>(null to HostConnectionState.Disconnected)
    val activeConnectionState: StateFlow<Pair<String?, HostConnectionState>> = _activeConnection.asStateFlow()
    private val _standbyProbes = MutableStateFlow<Map<String, StandbyProbeSnapshot>>(emptyMap())

    @Volatile
    private var activeClient: HostClient? = null
    private var activeStateJob: Job? = null

    init {
        scope.launch {
            accountStore.state
                .map { st ->
                    when (st) {
                        is AccountState.SignedIn -> st.origin to st.clientId
                        else -> null
                    }
                }
                .distinctUntilChanged()
                .collect {
                    reconcileActiveHost()
                }
        }
        scope.launch(ioDispatcher ?: EmptyCoroutineContext) {
            processPolicyWrites()
        }
        scope.launch {
            processIntentQueue()
        }
    }

    val computers: StateFlow<List<Computer>> = combine(
        localStore.directory,
        accountStore.state,
        preferencesStore.preferences,
        _openSessionsHost,
        combine(_activeConnection, _standbyProbes) { a, b -> a to b },
    ) { localDir, accountState, prefs, openFp, (activeConn, standbyMap) ->
        buildComputerProjection(
            localMap = localDir.computers,
            accountState = accountState,
            globalDefaultPriority = prefs.defaultRoutePriority,
            openHostFp = openFp,
            activeConnection = activeConn,
            standbyMap = standbyMap,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = buildComputerProjection(
            localMap = localStore.current.computers,
            accountState = accountStore.state.value,
            globalDefaultPriority = preferencesStore.current.defaultRoutePriority,
            openHostFp = _openSessionsHost.value,
            activeConnection = _activeConnection.value,
            standbyMap = _standbyProbes.value,
        ),
    )

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val sessions: StateFlow<SessionsState> = openSessionsHost.flatMapLatest { openFp ->
        val loading = openFp?.let { hostStoreFor(it).isLoadingOverview } ?: flowOf(true)
        combine(computers, accountStore.state, loading) { list, account, pending ->
            sessionsState(list, account, openFp, pending)
        }
    }.stateIn(
        scope, SharingStarted.Eagerly,
        sessionsState(computers.value, accountStore.state.value, openFp = null, pending = true),
    )

    private fun sessionsState(
        list: List<Computer>,
        account: AccountState,
        openFp: String?,
        pending: Boolean,
    ): SessionsState {
        val selected = openFp ?: localStore.current.sessionsHost
        val computer = list.firstOrNull { it.paired && it.fingerprint == selected }
        if (computer == null) {
            val signedIn = account as? AccountState.SignedIn
            return SessionsState(
                computer = null,
                isLoadingSessions = signedIn?.initialHostSyncPending == true || localStore.current.sessionsHost != null,
                directoryUnavailable = signedIn?.lastError != null,
            )
        }
        val enabled = !computer.isTurnedOff && computer.availableRoutes.any {
            it !in computer.routeOverride?.disabled.orEmpty()
        }
        return SessionsState(computer, pending && enabled && hostStoreFor(computer.fingerprint).overview.value == null)
    }

    fun hostStoreFor(fingerprint: String): HostStore = synchronized(storesLock) {
        hostStores.getOrPut(fingerprint) {
            HostStore(
                fingerprint = fingerprint,
                scope = scope,
                onActivity = onHostActivity,
            )
        }
    }

    fun activeHostClient(): HostClient? = activeClient

    fun setForeground(inForeground: Boolean) {
        val pendingState: Triple<HostClient?, String, HostConnectionState>? = synchronized(autoReconnectLock) {
            appInForeground = inForeground
            if (!inForeground) {
                cancelAutoReconnectLocked(resetAttempts = true)
                null
            } else {
                val fp = _openSessionsHost.value
                val activeConn = _activeConnection.value
                val st = if (fp != null && activeConn.first == fp) activeConn.second else null
                if (fp != null && st != null && (st is HostConnectionState.Disconnected || st is HostConnectionState.Error)) {
                    Triple(activeClient?.takeIf { it.fingerprint == fp }, fp, st)
                } else {
                    null
                }
            }
        }
        if (!inForeground) {
            cancelInFlightAutoReconnectDial()
            return
        }
        if (pendingState != null) {
            maybeScheduleAutoReconnect(pendingState.first, pendingState.second, pendingState.third)
        }
    }

    /**
     * Switches the single active host (`openSessionsHost`). Any previously active [HostClient] is
     * cleanly closed before opening the new host so at most one persistent channel exists.
     * Re-evaluates allowed targets if the current active route is no longer permitted.
     */
    suspend fun openHost(fingerprint: String?): Result<Unit> {
        disconnectedByCaller = false
        if (fingerprint != null) _connectAttemptGeneration.update { it + 1L }
        cancelAutoReconnect(resetAttempts = true)
        cancelInFlightAutoReconnectDial()
        return reconcileMutex.withLock {
            openHostLocked(fingerprint)
        }
    }

    /**
     * Application-scoped serialized host transition and route-edit entry points.
     * Local route writes persist off the UI thread on [policyWriteChannel] in strict FIFO order
     * before queueing network reconciliation so rapid edits never drop writes, UI switches never
     * stall on disk I/O or slow network dials, and route reorders never cancel an in-flight dial.
     */
    fun requestOpenHost(fingerprint: String?): Job {
        disconnectedByCaller = false
        if (fingerprint != null) _connectAttemptGeneration.update { it + 1L }
        cancelAutoReconnect(resetAttempts = true)
        val gen = synchronized(dialLock) {
            if (inFlightDialTarget != fingerprint || inFlightDialIsAutoReconnect) {
                inFlightDialJob?.cancel()
            }
            ++latestOpenGeneration
        }
        return enqueuePolicyWrite(HostIntent.OpenHost(fingerprint, gen)) {}
    }

    fun requestEnsureOpenHost(): Job = synchronized(dialLock) {
        disconnectedByCaller = false
        val existing = pendingEnsureOpenJob
        if (existing != null && existing.isActive) {
            return@synchronized existing
        }
        if (_openSessionsHost.value != null) {
            return@synchronized inFlightDialJob ?: CompletableDeferred(Unit)
        }
        enqueuePolicyWrite(HostIntent.EnsureOpen(latestOpenGeneration)) {}.also { pendingEnsureOpenJob = it }
    }

    fun requestSetRouteEnabled(fingerprint: String, route: RouteKind, enabled: Boolean): Job =
        enqueuePolicyWrite(HostIntent.ReconcileRouteChange(fingerprint, enabled)) {
            localStore.setRouteEnabled(fingerprint, route, enabled)
            if (!enabled) {
                pruneStandbyProbeForDisabledRoute(fingerprint, route)
            }
        }

    fun requestSetTurnedOff(fingerprint: String, turnedOff: Boolean): Job =
        enqueuePolicyWrite(HostIntent.ReconcileTurnedOff(fingerprint, turnedOff)) {
            localStore.setTurnedOff(fingerprint, turnedOff)
            if (turnedOff) {
                _standbyProbes.update { it - fingerprint }
                if (_openSessionsHost.value == fingerprint) {
                    cancelAutoReconnect(resetAttempts = true)
                }
                cancelInFlightDial(onlyIfTarget = fingerprint)
            }
        }

    fun requestReorderRoutes(fingerprint: String, order: List<RouteKind>): Job =
        enqueuePolicyWrite(HostIntent.ReorderRoutes(fingerprint)) {
            localStore.setRouteOrder(fingerprint, order)
        }

    fun requestResetRoutePolicy(fingerprint: String): Job =
        enqueuePolicyWrite(HostIntent.ResetPolicy(fingerprint)) {
            localStore.setRoutePolicy(fingerprint, null)
        }

    fun requestOnLocalNetworkPermissionGranted(): Job =
        enqueuePolicyWrite(HostIntent.OnLanPermissionGranted()) {}

    fun requestDisconnectActiveHost(): Job {
        disconnectedByCaller = true
        cancelAutoReconnect(resetAttempts = true)
        cancelInFlightDial()
        return enqueuePolicyWrite(HostIntent.DisconnectActive()) {}
    }

    fun requestHandleNetworkTransition(forceReconnect: Boolean = false): Job =
        enqueuePolicyWrite(HostIntent.NetworkTransition(forceReconnect)) {}

    suspend fun disconnectActiveHost() {
        disconnectedByCaller = true
        cancelAutoReconnect(resetAttempts = true)
        cancelInFlightAutoReconnectDial()
        reconcileMutex.withLock {
            closeActiveClientLocked()
        }
    }

    suspend fun handleNetworkTransition(forceReconnect: Boolean = false) = reconcileMutex.withLock {
        if (!canAutoReconnect()) return@withLock
        disconnectedByCaller = false
        cancelAutoReconnect(resetAttempts = true)
        val fp = _openSessionsHost.value ?: return@withLock
        val local = localStore.get(fp) ?: return@withLock
        if (local.isTurnedOff) return@withLock
        val current = activeClient
        if (current == null || current.fingerprint != fp) {
            val curState = _activeConnection.value.takeIf { it.first == fp }?.second
            if (curState != null && !isAutoReconnectable(curState)) {
                return@withLock
            }
            openHostLocked(fp)
            return@withLock
        }
        when (val st = current.state.value) {
            is HostConnectionState.Connected -> {
                if (forceReconnect) {
                    closeActiveClientLocked()
                    openHostLocked(fp)
                } else {
                    val alive = withTimeoutOrNull(networkHandoffPingTimeoutMs) { current.ping() }?.isSuccess == true
                    if (!alive) {
                        closeActiveClientLocked()
                        openHostLocked(fp)
                    } else {
                        val keys = runCatching { secretStore.getHostKeys(fp) }.getOrNull()
                        if (keys != null) {
                            val ordered = buildOrderedTargets(fp, local)
                            current.probeHigherPriorityRoutes(
                                orderedRoutes = ordered,
                                keys = keys,
                                isRouteStillAllowed = { target -> isRouteCurrentlyAllowed(fp, target) },
                            )
                        }
                        if (activeClient === current && current.state.value is HostConnectionState.Connected) {
                            val store = hostStoreFor(fp)
                            scope.launch { store.refreshOverview() }
                        }
                    }
                }
            }
            is HostConnectionState.Disconnected, is HostConnectionState.Error -> {
                if (isAutoReconnectable(st)) {
                    openHostLocked(fp)
                }
            }
            else -> Unit
        }
    }

    fun requestProbeStandbyHosts(): Job = scope.launch {
        probeStandbyHosts()
    }

    fun requestSyncAccountHosts(): Job = scope.launch {
        syncAccountHosts()
    }

    private fun enqueuePolicyWrite(intent: HostIntent, write: () -> Unit): Job {
        policyWriteChannel.trySend(write to intent)
        return intent.done
    }

    private suspend fun processPolicyWrites() {
        for ((write, intent) in policyWriteChannel) {
            try {
                write()
                intentChannel.trySend(intent)
            } catch (err: Throwable) {
                intent.done.completeExceptionally(err)
                if (err is CancellationException) throw err
            }
        }
    }

    private fun cancelInFlightDial(onlyIfTarget: String? = null) {
        synchronized(dialLock) {
            if (onlyIfTarget == null) {
                latestOpenGeneration++
                inFlightDialJob?.cancel()
            } else if (inFlightDialTarget == onlyIfTarget) {
                inFlightDialJob?.cancel()
            }
        }
    }

    private fun cancelInFlightAutoReconnectDial() {
        synchronized(dialLock) {
            if (inFlightDialIsAutoReconnect) {
                inFlightDialJob?.cancel()
            }
        }
    }

    private suspend fun runTrackableDial(
        targetFp: String?,
        isAutoReconnect: Boolean = false,
        block: suspend () -> Unit,
    ) {
        val job = scope.launch(start = CoroutineStart.LAZY) { block() }
        synchronized(dialLock) {
            inFlightDialTarget = targetFp
            inFlightDialJob = job
            inFlightDialIsAutoReconnect = isAutoReconnect
        }
        job.start()
        try {
            job.join()
        } finally {
            synchronized(dialLock) {
                if (inFlightDialJob === job) {
                    inFlightDialJob = null
                    inFlightDialTarget = null
                    inFlightDialIsAutoReconnect = false
                }
            }
        }
    }

    private suspend fun processIntentQueue() {
        for (intent in intentChannel) {
            try {
                when (intent) {
                    is HostIntent.OpenHost -> {
                        val isLatest = synchronized(dialLock) { intent.generation == latestOpenGeneration }
                        if (isLatest) {
                            runTrackableDial(intent.fingerprint) {
                                openHost(intent.fingerprint)
                            }
                        }
                    }
                    is HostIntent.EnsureOpen -> {
                        val isLatest = synchronized(dialLock) { intent.generation == latestOpenGeneration }
                        if (isLatest && _openSessionsHost.value == null) {
                            localStore.current.sessionsHost?.let { candidate ->
                                runTrackableDial(candidate) { openHost(candidate) }
                            }
                        }
                    }
                    is HostIntent.ReconcileRouteChange -> {
                        if (_openSessionsHost.value == intent.fingerprint) {
                            runTrackableDial(intent.fingerprint) {
                                reconcileActiveHost()
                                if (intent.enabled && !localStore.isTurnedOff(intent.fingerprint)) {
                                    if (activeClient == null) {
                                        openHost(intent.fingerprint)
                                    } else {
                                        probeHigherRouteForActiveHost()
                                    }
                                }
                            }
                        }
                    }
                    is HostIntent.ReconcileTurnedOff -> {
                        if (_openSessionsHost.value == intent.fingerprint) {
                            if (intent.turnedOff) {
                                reconcileActiveHost()
                            } else if (activeClient == null && !localStore.isTurnedOff(intent.fingerprint)) {
                                runTrackableDial(intent.fingerprint) { openHost(intent.fingerprint) }
                            }
                        }
                    }
                    is HostIntent.ReorderRoutes -> {
                        if (_openSessionsHost.value == intent.fingerprint &&
                            activeClient != null &&
                            !localStore.isTurnedOff(intent.fingerprint)
                        ) {
                            runTrackableDial(intent.fingerprint) {
                                probeHigherRouteForActiveHost()
                            }
                        }
                    }
                    is HostIntent.ResetPolicy -> {
                        if (_openSessionsHost.value == intent.fingerprint) {
                            runTrackableDial(intent.fingerprint) {
                                reconcileActiveHost()
                                if (!localStore.isTurnedOff(intent.fingerprint)) {
                                    if (activeClient == null) {
                                        openHost(intent.fingerprint)
                                    } else {
                                        probeHigherRouteForActiveHost()
                                    }
                                }
                            }
                        }
                    }
                    is HostIntent.OnLanPermissionGranted -> {
                        val fp = _openSessionsHost.value
                        if (fp != null && !localStore.isTurnedOff(fp)) {
                            runTrackableDial(fp) {
                                if (activeClient == null || activeClient?.state?.value !is HostConnectionState.Connected) {
                                    openHost(fp)
                                } else {
                                    probeHigherRouteForActiveHost()
                                }
                            }
                        }
                        requestProbeStandbyHosts()
                    }
                    is HostIntent.DisconnectActive -> {
                        disconnectActiveHost()
                    }
                    is HostIntent.NetworkTransition -> {
                        val fp = _openSessionsHost.value
                        if (fp != null && !localStore.isTurnedOff(fp)) {
                            runTrackableDial(fp) {
                                handleNetworkTransition(forceReconnect = intent.forceReconnect)
                            }
                        }
                    }
                    is HostIntent.AutoReconnect -> {
                        val stillValid = synchronized(autoReconnectLock) {
                            intent.epoch == autoReconnectEpoch &&
                                appInForeground &&
                                !disconnectedByCaller &&
                                canAutoReconnect() &&
                                _openSessionsHost.value == intent.fingerprint
                        }
                        if (stillValid && !localStore.isTurnedOff(intent.fingerprint)) {
                            runTrackableDial(intent.fingerprint, isAutoReconnect = true) {
                                autoReconnectLocked(intent.fingerprint, intent.epoch)
                            }
                        }
                    }
                }
            } finally {
                intent.done.complete(Unit)
            }
        }
    }

    /**
     * Reconciles the currently active connection against updated route switches, turned-off state,
     * or account sign-out/change. Disallowed active routes (e.g. disabled LAN or Relay after
     * sign-out) are closed immediately and failed over to remaining allowed routes when present.
     */
    suspend fun reconcileActiveHost() = reconcileMutex.withLock {
        val current = activeClient ?: return@withLock
        val fp = current.fingerprint
        val local = localStore.get(fp)
        if (local == null || local.isTurnedOff) {
            closeActiveClientLocked()
            return@withLock
        }
        val targets = buildOrderedTargets(fp, local)
        val allowedKinds = targets.mapTo(HashSet()) { it.kind }
        val st = current.state.value
        val shouldReset = when (st) {
            is HostConnectionState.Connected -> st.route !in allowedKinds
            is HostConnectionState.RelaySignedOut -> true
            is HostConnectionState.Disconnected -> true
            else -> false
        }
        if (shouldReset) {
            closeActiveClientLocked()
            if (targets.isNotEmpty()) {
                val keys = runCatching { secretStore.getHostKeys(fp) }.getOrNull()
                if (keys != null) {
                    connectNewClientLocked(fp, targets, keys)
                }
            }
        }
    }

    private suspend fun openHostLocked(fingerprint: String?): Result<Unit> {
        if (fingerprint == null) {
            closeActiveClientLocked()
            _openSessionsHost.value = null
            return Result.success(Unit)
        }
        val local = localStore.get(fingerprint)
            ?: return Result.failure(IllegalStateException("Computer is not paired."))
        _standbyProbes.update { it - fingerprint }
        if (local.isTurnedOff) {
            closeActiveClientLocked()
            localStore.selectComputer(fingerprint)
            hostStoreFor(fingerprint).markOpenFailed()
            _openSessionsHost.value = fingerprint
            return Result.failure(IllegalStateException(OUTGOING_TURNED_OFF_ERROR))
        }
        val keys = try {
            secretStore.getHostKeys(fingerprint) ?: throw SecretStoreException("Missing saved keys for computer.")
        } catch (err: SecretStoreException) {
            if (_openSessionsHost.value == null) {
                hostStoreFor(fingerprint).markOpenFailed()
                _activeConnection.value = fingerprint to HostConnectionState.Error("Could not load saved pairing keys.")
                _openSessionsHost.value = fingerprint
            }
            return Result.failure(err)
        }
        localStore.selectComputer(fingerprint)
        val targets = buildOrderedTargets(fingerprint, local)
        if (targets.isEmpty()) {
            closeActiveClientLocked()
            hostStoreFor(fingerprint).markOpenFailed()
            _openSessionsHost.value = fingerprint
            val lanBlockedByPermission = local.lan != null &&
                RouteKind.Lan !in local.routeOverride?.disabled.orEmpty() &&
                !canUseLan()
            return if (lanBlockedByPermission) {
                _activeConnection.value = fingerprint to HostConnectionState.Error(LOCAL_NETWORK_PERMISSION_ERROR)
                Result.failure(LocalNetworkPermissionRequiredException())
            } else {
                Result.failure(IllegalStateException("No enabled routes available for this computer."))
            }
        }

        val allowedKinds = targets.mapTo(HashSet()) { it.kind }
        val existing = activeClient
        if (existing != null && existing.fingerprint == fingerprint) {
            val st = existing.state.value
            if (st is HostConnectionState.Connected && st.route in allowedKinds) {
                return Result.success(Unit)
            }
        }
        closeActiveClientLocked()
        _standbyProbes.update { it - fingerprint }
        return connectNewClientLocked(fingerprint, targets, keys)
    }

    private suspend fun connectNewClientLocked(
        fingerprint: String,
        targets: List<RouteTarget>,
        keys: PairedHostKeys,
    ): Result<Unit> {
        val client = createClient(fingerprint)
        val store = hostStoreFor(fingerprint)
        store.bindClient(client)
        _openSessionsHost.value = fingerprint
        attachActiveClientLocked(client, autoReconnectArmed = AtomicBoolean(true))

        val result = try {
            client.connect(targets, keys)
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                if (activeClient === client) {
                    closeActiveClientLocked()
                }
            }
            throw ce
        }
        result.onSuccess { welcome ->
            onActiveHostConnected(fingerprint)
            localStore.recordWelcomeMetadata(
                fingerprint = fingerprint,
                name = welcome.name,
                platform = welcome.platform,
                runnerVersion = welcome.runnerVersion,
                lan = welcome.lan,
                tailscale = welcome.tailscale,
                lastSeenAt = nowIso(),
            )
            val latest = client.state.value
            if (activeClient === client &&
                (latest is HostConnectionState.Disconnected || latest is HostConnectionState.Error)
            ) {
                maybeScheduleAutoReconnect(client, fingerprint, latest)
            }
        }.onFailure {
            if (activeClient === client) {
                maybeScheduleAutoReconnect(client, fingerprint, client.state.value)
            }
        }
        return result.map { }
    }

    private fun loadPairingIdentity(fingerprint: String): Result<Pair<X25519KeyPair, String?>> {
        val saved = try {
            secretStore.getHostKeys(fingerprint)
        } catch (err: SecretStoreException) {
            return Result.failure(err)
        }
        val clientKeys = try {
            saved?.clientKeyPair() ?: X25519KeyPair.generate()
        } catch (err: IllegalStateException) {
            return Result.failure(err)
        }
        return Result.success(clientKeys to saved?.pairedAt)
    }

    /**
     * Pairs using a `runner://pair` QR code / link (`PairMode.Link`, `0x08`).
     * Enforces canonical account origin before ever attaching a Relay Bearer token: skips a
     * mismatched Relay route when direct routes are present and fails Relay-only mismatches
     * without dialing. Restores the previous active host on failure or cancellation, and respects
     * saved route/turned-off policies after re-pairing.
     */
    suspend fun pairWithLink(link: PairingLink): Result<Computer> {
        disconnectedByCaller = false
        _connectAttemptGeneration.update { it + 1L }
        cancelAutoReconnect(resetAttempts = true)
        cancelInFlightDial()
        return reconcileMutex.withLock {
            val previousOpenFp = _openSessionsHost.value
            val previousWasConnected = activeClient?.fingerprint == previousOpenFp &&
                activeClient?.state?.value is HostConnectionState.Connected
            val targets = buildPairingTargetsFromLink(link).getOrElse { err ->
                return@withLock Result.failure(err)
            }
            val (clientKeys, previousPairedAt) = loadPairingIdentity(link.fingerprint).getOrElse { err ->
                return@withLock Result.failure(err)
            }
            closeActiveClientLocked()

            val client = createClient(link.fingerprint)
            val store = hostStoreFor(link.fingerprint)
            store.bindClient(client)
            val autoReconnectArmed = AtomicBoolean(false)
            attachActiveClientLocked(client, autoReconnectArmed)
            _openSessionsHost.value = link.fingerprint

            val deviceName = preferencesStore.current.deviceName
            val pairResult = try {
                client.pair(
                    routes = targets,
                    keys = clientKeys,
                    mode = PairMode.Link,
                    secret = link.secret,
                    deviceName = deviceName,
                    expectedHostFingerprint = link.fingerprint,
                )
            } catch (ce: CancellationException) {
                clientKeys.zeroize()
                withContext(NonCancellable) {
                    restorePreviousHostAfterPairingAbortLocked(previousOpenFp, link.fingerprint, previousWasConnected)
                }
                throw ce
            }

            pairResult.fold(
                onSuccess = { paired ->
                    val timestamp = nowIso()
                    val savedKeys = PairedHostKeys.fromRaw(
                        fingerprint = paired.hostFingerprint,
                        clientPrivateKey = clientKeys.privateKeyCopy(),
                        hostPublicKey = paired.hostPublicKey,
                        pairedAt = previousPairedAt ?: timestamp,
                    )
                    try {
                        secretStore.putHostKeys(savedKeys)
                    } catch (err: SecretStoreException) {
                        clientKeys.zeroize()
                        restorePreviousHostAfterPairingAbortLocked(previousOpenFp, link.fingerprint, previousWasConnected)
                        return@withLock Result.failure(err)
                    }
                    clientKeys.zeroize()
                    val canonicalLinkOrigin = OriginValidator.canonicalOrigin(link.origin).getOrNull()
                    val relayRef = if (link.relayHostId != null && canonicalLinkOrigin != null) {
                        RelayRef(hostId = link.relayHostId, origin = canonicalLinkOrigin)
                    } else {
                        null
                    }
                    localStore.upsertPaired(
                        fingerprint = paired.hostFingerprint,
                        name = paired.welcome.name.ifBlank { link.name ?: paired.hostFingerprint },
                        pairedAt = savedKeys.pairedAt,
                        relay = relayRef,
                        lan = link.lanEndpoint(),
                        tailscale = link.tailscaleEndpoint(),
                        lastSeenAt = timestamp,
                    )
                    localStore.recordWelcomeMetadata(
                        fingerprint = paired.hostFingerprint,
                        name = paired.welcome.name,
                        platform = paired.welcome.platform,
                        runnerVersion = paired.welcome.runnerVersion,
                        lan = paired.welcome.lan,
                        tailscale = paired.welcome.tailscale,
                        lastSeenAt = timestamp,
                    )
                    enforcePolicyAfterPairingLocked(paired.hostFingerprint, paired.route, savedKeys)
                    autoReconnectArmed.set(true)
                    val projected = computers.value.firstOrNull { it.fingerprint == paired.hostFingerprint }
                        ?: Computer(id = paired.hostFingerprint, fingerprint = paired.hostFingerprint, name = paired.welcome.name, paired = true)
                    Result.success(projected)
                },
                onFailure = { err ->
                    clientKeys.zeroize()
                    restorePreviousHostAfterPairingAbortLocked(previousOpenFp, link.fingerprint, previousWasConnected)
                    Result.failure(err)
                },
            )
        }
    }

    /**
     * Pairs via 6-digit PIN over Relay (`PairMode.Pin`, `0x03`). Strictly requires the canonical
     * signed-in account origin before dialing, preserves previously saved direct routes, restores
     * the previous host on failure or cancellation, and respects saved route/turned-off policies.
     */
    suspend fun pairWithRelayPin(
        fingerprint: String,
        relayHostId: String,
        pin: String,
        origin: String? = null,
        displayName: String? = null,
    ): Result<Computer> {
        disconnectedByCaller = false
        _connectAttemptGeneration.update { it + 1L }
        cancelAutoReconnect(resetAttempts = true)
        cancelInFlightDial()
        return reconcileMutex.withLock {
            val previousOpenFp = _openSessionsHost.value
            val previousWasConnected = activeClient?.fingerprint == previousOpenFp &&
                activeClient?.state?.value is HostConnectionState.Connected
            if (!Fingerprint.isValid(fingerprint)) {
                return@withLock Result.failure(IllegalArgumentException("Invalid host fingerprint."))
            }
            if (relayHostId.toULongOrNull() == null) {
                return@withLock Result.failure(IllegalArgumentException("Invalid relay host ID."))
            }
            if (!PinValidator.isValidFormat(pin)) {
                return@withLock Result.failure(IllegalArgumentException("The PIN must be exactly six digits."))
            }
            val accountCred = accountStore.currentCredential()
                ?: return@withLock Result.failure(IllegalStateException("Sign in to Runner Hub to pair over Relay."))
            val canonicalAccountOrigin = OriginValidator.canonicalOrigin(accountCred.origin).getOrElse {
                return@withLock Result.failure(IllegalStateException("Saved account has an invalid origin."))
            }
            if (origin != null) {
                val canonicalRequested = OriginValidator.canonicalOrigin(origin).getOrElse { err ->
                    return@withLock Result.failure(err)
                }
                if (canonicalRequested != canonicalAccountOrigin) {
                    return@withLock Result.failure(
                        IllegalArgumentException("Relay origin does not match the signed-in account."),
                    )
                }
            }
            val (clientKeys, previousPairedAt) = loadPairingIdentity(fingerprint).getOrElse { err ->
                return@withLock Result.failure(err)
            }
            closeActiveClientLocked()

            val client = createClient(fingerprint)
            val store = hostStoreFor(fingerprint)
            store.bindClient(client)
            val autoReconnectArmed = AtomicBoolean(false)
            attachActiveClientLocked(client, autoReconnectArmed)
            _openSessionsHost.value = fingerprint

            val target = RouteTarget.Relay(
                origin = canonicalAccountOrigin,
                relayHostId = relayHostId,
                credential = accountCred.credential,
            )
            val pairResult = try {
                client.pair(
                    routes = listOf(target),
                    keys = clientKeys,
                    mode = PairMode.Pin,
                    secret = Secret(pin),
                    deviceName = preferencesStore.current.deviceName,
                    expectedHostFingerprint = fingerprint,
                )
            } catch (ce: CancellationException) {
                clientKeys.zeroize()
                withContext(NonCancellable) {
                    restorePreviousHostAfterPairingAbortLocked(previousOpenFp, fingerprint, previousWasConnected)
                }
                throw ce
            }

            pairResult.fold(
                onSuccess = { paired ->
                    val timestamp = nowIso()
                    val savedKeys = PairedHostKeys.fromRaw(
                        fingerprint = paired.hostFingerprint,
                        clientPrivateKey = clientKeys.privateKeyCopy(),
                        hostPublicKey = paired.hostPublicKey,
                        pairedAt = previousPairedAt ?: timestamp,
                    )
                    try {
                        secretStore.putHostKeys(savedKeys)
                    } catch (err: SecretStoreException) {
                        clientKeys.zeroize()
                        restorePreviousHostAfterPairingAbortLocked(previousOpenFp, fingerprint, previousWasConnected)
                        return@withLock Result.failure(err)
                    }
                    clientKeys.zeroize()
                    localStore.upsertPaired(
                        fingerprint = paired.hostFingerprint,
                        name = paired.welcome.name.ifBlank { displayName ?: paired.hostFingerprint },
                        pairedAt = savedKeys.pairedAt,
                        relay = RelayRef(hostId = relayHostId, origin = canonicalAccountOrigin),
                        lastSeenAt = timestamp,
                    )
                    localStore.recordWelcomeMetadata(
                        fingerprint = paired.hostFingerprint,
                        name = paired.welcome.name,
                        platform = paired.welcome.platform,
                        runnerVersion = paired.welcome.runnerVersion,
                        lan = paired.welcome.lan,
                        tailscale = paired.welcome.tailscale,
                        lastSeenAt = timestamp,
                    )
                    enforcePolicyAfterPairingLocked(paired.hostFingerprint, paired.route, savedKeys)
                    autoReconnectArmed.set(true)
                    val projected = computers.value.firstOrNull { it.fingerprint == paired.hostFingerprint }
                        ?: Computer(id = paired.hostFingerprint, fingerprint = paired.hostFingerprint, name = paired.welcome.name, paired = true)
                    Result.success(projected)
                },
                onFailure = { err ->
                    clientKeys.zeroize()
                    restorePreviousHostAfterPairingAbortLocked(previousOpenFp, fingerprint, previousWasConnected)
                    Result.failure(err)
                },
            )
        }
    }

    private suspend fun restorePreviousHostAfterPairingAbortLocked(
        previousOpenFp: String?,
        attemptedFp: String,
        previousWasConnected: Boolean,
    ) {
        closeActiveClientLocked()
        if (localStore.get(attemptedFp) == null) {
            synchronized(storesLock) { hostStores.remove(attemptedFp) }
        }
        if (previousOpenFp != null && localStore.get(previousOpenFp) != null) {
            _openSessionsHost.value = previousOpenFp
            val shouldReconnect = (previousOpenFp != attemptedFp || previousWasConnected) &&
                !localStore.isTurnedOff(previousOpenFp)
            if (shouldReconnect) {
                requestOpenHost(previousOpenFp)
            }
        } else {
            _openSessionsHost.value = null
        }
    }

    private suspend fun enforcePolicyAfterPairingLocked(
        fingerprint: String,
        pairedRoute: RouteKind,
        savedKeys: PairedHostKeys,
    ) {
        val savedLocal = localStore.get(fingerprint) ?: return
        if (savedLocal.isTurnedOff) {
            closeActiveClientLocked()
            return
        }
        val allowedTargets = buildOrderedTargets(fingerprint, savedLocal)
        val allowedKinds = allowedTargets.mapTo(HashSet()) { it.kind }
        if (pairedRoute !in allowedKinds) {
            closeActiveClientLocked()
            if (allowedTargets.isNotEmpty()) {
                connectNewClientLocked(fingerprint, allowedTargets, savedKeys)
            }
        }
    }

    /**
     * Probes higher-priority routes for the currently active host and upgrades seamlessly only if
     * the candidate route is still allowed when it finishes authenticating.
     */
    suspend fun probeHigherRouteForActiveHost(): RouteKind? {
        val client = activeClient ?: return null
        val fp = client.fingerprint
        val local = localStore.get(fp) ?: return null
        val keys = runCatching { secretStore.getHostKeys(fp) }.getOrNull() ?: return null
        val ordered = buildOrderedTargets(fp, local)
        val upgraded = client.probeHigherPriorityRoutes(
            orderedRoutes = ordered,
            keys = keys,
            isRouteStillAllowed = { target -> isRouteCurrentlyAllowed(fp, target) },
        )
        if (upgraded == null && activeClient === client && client.state.value is HostConnectionState.Disconnected) {
            reconcileActiveHost()
        }
        return upgraded
    }

    /**
     * Runs bounded ephemeral direct reachability checks across standby paired computers:
     * - Strictly excludes `openSessionsHost`
     * - Shares one 4-slot concurrency semaphore across overlapping sweeps
     * - Runs 0 Relay probes (only LAN / Tailscale direct routes)
     */
    suspend fun probeStandbyHosts(): Map<String, StandbyProbeSnapshot> = coroutineScope {
        val activeFp = _openSessionsHost.value
        val lanAllowed = canUseLan()
        val candidates = localStore.current.computers.entries
            .filter { (fp, local) -> fp != activeFp && !local.isTurnedOff }
            .mapNotNull { (fp, local) ->
                val keys = runCatching { secretStore.getHostKeys(fp) }.getOrNull() ?: return@mapNotNull null
                val directRoutes = local.effectiveRoutes(
                    globalPriority = preferencesStore.current.defaultRoutePriority,
                    signedIn = false,
                ).filter { it != RouteKind.Relay && (it != RouteKind.Lan || lanAllowed) }
                if (directRoutes.isEmpty()) return@mapNotNull null
                Triple(fp, local, directRoutes to keys)
            }

        val results = candidates.map { (fp, local, routeAndKeys) ->
            async {
                standbyProbeSemaphore.withPermit {
                    val (routes, keys) = routeAndKeys
                    var reachableRoute: RouteKind? = null
                    var reachableRtt: Int? = null
                    var lanDiag: DirectRouteDiagnostic? = null
                    var tsDiag: DirectRouteDiagnostic? = null

                    for (route in routes) {
                        val endpoint = when (route) {
                            RouteKind.Lan -> local.lan?.endpoint
                            RouteKind.Tailscale -> local.tailscale?.endpoint
                            RouteKind.Relay -> null
                        } ?: continue
                        val manual = when (route) {
                            RouteKind.Lan -> local.lan?.autoLearned == false
                            RouteKind.Tailscale -> local.tailscale?.autoLearned == false
                            RouteKind.Relay -> false
                        }
                        when (
                            val probe = HostClient.probeDirectEndpoint(
                                dialer = dialer,
                                routeKind = route,
                                endpoint = endpoint,
                                keys = keys,
                                timeoutMs = standbyProbeTimeoutMs,
                                clockMs = clockMs,
                                monotonicMs = monotonicMs,
                                helloBuild = helloBuild,
                            )
                        ) {
                            is DirectEndpointTestResult.Reachable -> {
                                reachableRoute = route
                                reachableRtt = probe.rttMs
                                break
                            }
                            is DirectEndpointTestResult.Failed -> {
                                val diag = DirectRouteDiagnostic(
                                    kind = probe.kind,
                                    endpoint = endpoint,
                                    failedAt = nowIso(),
                                    manualOrExplicit = manual,
                                )
                                if (route == RouteKind.Lan) lanDiag = diag else tsDiag = diag
                            }
                        }
                    }
                    fp to StandbyProbeSnapshot(
                        reachableRoute = reachableRoute,
                        rttMs = reachableRtt,
                        lanDiagnostic = lanDiag,
                        tailscaleDiagnostic = tsDiag,
                    )
                }
            }
        }.awaitAll().toMap()

        val eligibleFps = candidates.mapTo(HashSet()) { it.first }
        _standbyProbes.update { current -> current.filterKeys { it in eligibleFps } + results }
        results
    }

    /**
     * Tests a candidate direct endpoint with authenticated `Noise_IK`, `hello`/`welcome` and `ping`/`pong` (v1)
     * without mutating persisted state.
     */
    suspend fun testDirectEndpoint(
        fingerprint: String,
        route: RouteKind,
        address: String,
        port: Int,
    ): DirectEndpointTestResult {
        if (route == RouteKind.Lan && !canUseLan()) {
            return DirectEndpointTestResult.Failed(
                kind = DirectProbeFailureKind.Unreachable,
                message = LOCAL_NETWORK_PERMISSION_ERROR,
            )
        }
        val normalized = DirectEndpoint.normalize(route, address, port).getOrElse { err ->
            return DirectEndpointTestResult.Failed(
                kind = DirectProbeFailureKind.Unreachable,
                message = err.message ?: "Invalid endpoint.",
            )
        }
        val keys = try {
            secretStore.getHostKeys(fingerprint)
        } catch (err: SecretStoreException) {
            return DirectEndpointTestResult.Failed(
                kind = DirectProbeFailureKind.Unreachable,
                message = err.message ?: "Secure storage unavailable.",
            )
        } ?: return DirectEndpointTestResult.Failed(
            kind = DirectProbeFailureKind.Unreachable,
            message = "Computer is not paired.",
        )
        return HostClient.probeDirectEndpoint(
            dialer = dialer,
            routeKind = route,
            endpoint = normalized,
            keys = keys,
            timeoutMs = handshakeTimeoutMs,
            clockMs = clockMs,
            monotonicMs = monotonicMs,
            helloBuild = helloBuild,
        )
    }

    /**
     * Verified **Test & Save**: probes the candidate LAN/Tailscale endpoint with authenticated
     * `Noise_IK`, `hello`/`welcome` and `ping`/`pong` (v1), and persists it to [LocalComputerStore] ONLY on success.
     */
    suspend fun testAndSaveDirectEndpoint(
        fingerprint: String,
        route: RouteKind,
        address: String,
        port: Int,
    ): DirectEndpointTestResult {
        val normalized = DirectEndpoint.normalize(route, address, port).getOrElse { err ->
            return DirectEndpointTestResult.Failed(
                kind = DirectProbeFailureKind.Unreachable,
                message = err.message ?: "Invalid endpoint.",
            )
        }
        val probe = testDirectEndpoint(fingerprint, route, normalized.address, normalized.port)
        if (probe is DirectEndpointTestResult.Reachable) {
            localStore.setSavedEndpoint(fingerprint, route, normalized)
            _standbyProbes.update { current ->
                val prev = current[fingerprint] ?: StandbyProbeSnapshot()
                current + (fingerprint to prev.copy(
                    rttMs = if (prev.reachableRoute == route) probe.rttMs else prev.rttMs,
                    lanDiagnostic = if (route == RouteKind.Lan) null else prev.lanDiagnostic,
                    tailscaleDiagnostic = if (route == RouteKind.Tailscale) null else prev.tailscaleDiagnostic,
                ))
            }
        }
        return probe
    }

    suspend fun setRouteEnabled(fingerprint: String, route: RouteKind, enabled: Boolean) {
        localStore.setRouteEnabled(fingerprint, route, enabled)
        if (!enabled) {
            pruneStandbyProbeForDisabledRoute(fingerprint, route)
        }
        if (_openSessionsHost.value == fingerprint) {
            reconcileActiveHost()
            if (enabled) {
                if (activeClient == null) {
                    openHost(fingerprint)
                } else {
                    probeHigherRouteForActiveHost()
                }
            }
        }
    }

    suspend fun setTurnedOff(fingerprint: String, turnedOff: Boolean) {
        localStore.setTurnedOff(fingerprint, turnedOff)
        if (turnedOff) {
            _standbyProbes.update { it - fingerprint }
            if (_openSessionsHost.value == fingerprint) {
                cancelAutoReconnect(resetAttempts = true)
            }
        }
        if (_openSessionsHost.value == fingerprint) {
            if (turnedOff) {
                reconcileActiveHost()
            } else if (activeClient == null) {
                openHost(fingerprint)
            }
        }
    }

    private fun pruneStandbyProbeForDisabledRoute(fingerprint: String, route: RouteKind) {
        _standbyProbes.update { current ->
            val prev = current[fingerprint] ?: return@update current
            val clearedReachable = if (prev.reachableRoute == route) null else prev.reachableRoute
            val clearedRtt = if (prev.reachableRoute == route) null else prev.rttMs
            val next = prev.copy(
                reachableRoute = clearedReachable,
                rttMs = clearedRtt,
                lanDiagnostic = if (route == RouteKind.Lan) null else prev.lanDiagnostic,
                tailscaleDiagnostic = if (route == RouteKind.Tailscale) null else prev.tailscaleDiagnostic,
            )
            current + (fingerprint to next)
        }
    }

    fun setRouteOrder(fingerprint: String, order: List<RouteKind>) {
        localStore.setRouteOrder(fingerprint, order)
    }

    suspend fun reorderRoutes(fingerprint: String, order: List<RouteKind>) {
        localStore.setRouteOrder(fingerprint, order)
        if (_openSessionsHost.value == fingerprint && activeClient != null) {
            probeHigherRouteForActiveHost()
        }
    }

    suspend fun resetRoutePolicy(fingerprint: String) {
        localStore.setRoutePolicy(fingerprint, null)
        if (_openSessionsHost.value == fingerprint) {
            reconcileActiveHost()
            if (activeClient == null) {
                openHost(fingerprint)
            } else {
                probeHigherRouteForActiveHost()
            }
        }
    }

    suspend fun syncAccountHosts(): Result<List<Computer>> {
        return accountStore.refreshHostsWithContext { synced ->
            val fingerprints = runCatching { secretStore.listHostKeyFingerprints() }.getOrDefault(emptySet())
            localStore.mergeRelayHosts(
                origin = synced.origin,
                relayHosts = synced.hosts,
                pairedKeyFingerprints = fingerprints,
                pairedAtLookup = { fp ->
                    runCatching { secretStore.getHostKeys(fp)?.pairedAt }.getOrNull() ?: nowIso()
                },
            )
        }.map { it?.hosts.orEmpty() }
    }

    /**
     * Forgets a paired computer by deleting its saved keys from [SecretStore] BEFORE removing the
     * local directory row. If secure storage is unavailable, surfaces the failure and keeps the
     * local entry intact so the user can retry without Hub sync recreating a half-deleted entry.
     */
    suspend fun forgetComputer(fingerprint: String): Result<Unit> {
        if (_openSessionsHost.value == fingerprint) {
            cancelAutoReconnect(resetAttempts = true)
        }
        cancelInFlightDial(onlyIfTarget = fingerprint)
        return reconcileMutex.withLock {
            if (_openSessionsHost.value == fingerprint) {
                closeActiveClientLocked()
                _openSessionsHost.value = null
            }
            try {
                secretStore.deleteHostKeys(fingerprint)
            } catch (err: SecretStoreException) {
                return@withLock Result.failure(err)
            }
            localStore.remove(fingerprint)
            synchronized(storesLock) {
                hostStores.remove(fingerprint)?.unbindClient(preserveState = false)
            }
            _standbyProbes.update { it - fingerprint }
            Result.success(Unit)
        }
    }

    private fun isRouteCurrentlyAllowed(fingerprint: String, target: RouteTarget): Boolean {
        if (_openSessionsHost.value != fingerprint) return false
        val local = localStore.get(fingerprint) ?: return false
        if (local.isTurnedOff) return false
        val allowed = buildOrderedTargets(fingerprint, local)
        return allowed.any { candidate ->
            when {
                candidate is RouteTarget.Direct && target is RouteTarget.Direct ->
                    candidate.kind == target.kind && candidate.endpoint == target.endpoint
                candidate is RouteTarget.Relay && target is RouteTarget.Relay ->
                    candidate.origin == target.origin &&
                        candidate.relayHostId == target.relayHostId &&
                        candidate.credential.value == target.credential.value
                else -> false
            }
        }
    }

    private fun createClient(fingerprint: String): HostClient = HostClient(
        fingerprint = fingerprint,
        dialer = dialer,
        parentScope = scope,
        clockMs = clockMs,
        monotonicMs = monotonicMs,
        handshakeTimeoutMs = handshakeTimeoutMs,
        closeSettleTimeoutMs = closeSettleTimeoutMs,
        helloBuild = helloBuild,
        deferTerminalHandled = deferTerminalHandled,
        relayCooldown = relayCooldown,
        onRelayUnauthenticated = { origin, cred ->
            accountStore.onRelayUnauthenticated(origin, cred)
        },
        isRelayCredentialValid = { origin, cred ->
            val current = accountStore.currentCredential()
            current != null && current.origin == origin && current.credential.value == cred.value
        },
    )

    private fun attachActiveClientLocked(
        client: HostClient,
        autoReconnectArmed: AtomicBoolean,
    ) {
        activeClient = client
        activeStateJob?.cancel()
        activeStateJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var sawInitial = false
            client.state.collect { st ->
                _activeConnection.value = client.fingerprint to st
                if (!sawInitial) {
                    sawInitial = true
                    return@collect
                }
                if (!autoReconnectArmed.get()) return@collect
                when (st) {
                    is HostConnectionState.Connected -> onActiveHostConnected(client.fingerprint)
                    is HostConnectionState.Disconnected, is HostConnectionState.Error ->
                        maybeScheduleAutoReconnect(client, client.fingerprint, st)
                    is HostConnectionState.Revoked,
                    is HostConnectionState.Paused,
                    is HostConnectionState.RelaySignedOut,
                    is HostConnectionState.RouteDisabled ->
                        cancelAutoReconnect(resetAttempts = true)
                    is HostConnectionState.Connecting -> Unit
                }
            }
        }
    }

    private suspend fun autoReconnectLocked(fingerprint: String, epoch: Long) = reconcileMutex.withLock {
        val stillValid = synchronized(autoReconnectLock) {
            epoch == autoReconnectEpoch &&
                appInForeground &&
                !disconnectedByCaller &&
                canAutoReconnect() &&
                _openSessionsHost.value == fingerprint
        }
        if (!stillValid) return@withLock
        val local = localStore.get(fingerprint) ?: return@withLock
        if (local.isTurnedOff) return@withLock
        val current = activeClient
        if (current != null && current.fingerprint == fingerprint) {
            val st = current.state.value
            if (!isAutoReconnectable(st)) return@withLock
        } else {
            val curState = _activeConnection.value.takeIf { it.first == fingerprint }?.second
            if (curState != null && !isAutoReconnectable(curState)) return@withLock
        }
        openHostLocked(fingerprint)
        val abortedAfterDial = synchronized(autoReconnectLock) {
            !appInForeground || disconnectedByCaller || !canAutoReconnect() || _openSessionsHost.value != fingerprint
        } || localStore.isTurnedOff(fingerprint)
        if (abortedAfterDial && activeClient?.fingerprint == fingerprint) {
            closeActiveClientLocked()
        }
    }

    private fun onActiveHostConnected(fingerprint: String) {
        synchronized(autoReconnectLock) {
            if (autoReconnectTargetFp == null || autoReconnectTargetFp == fingerprint) {
                cancelAutoReconnectLocked(resetAttempts = true)
            }
        }
    }

    private fun isAutoReconnectable(state: HostConnectionState): Boolean = when (state) {
        is HostConnectionState.Disconnected -> true
        is HostConnectionState.Error -> {
            state.message != LOCAL_NETWORK_PERMISSION_ERROR &&
                state.relayCloseCode?.retryable != false
        }
        is HostConnectionState.Revoked,
        is HostConnectionState.Paused,
        is HostConnectionState.RelaySignedOut,
        is HostConnectionState.RouteDisabled,
        is HostConnectionState.Connected,
        is HostConnectionState.Connecting -> false
    }

    private fun maybeScheduleAutoReconnect(
        client: HostClient?,
        fingerprint: String,
        state: HostConnectionState,
    ) {
        if (!isAutoReconnectable(state)) {
            cancelAutoReconnect(resetAttempts = true)
            return
        }
        val local = localStore.get(fingerprint) ?: return
        if (local.isTurnedOff) {
            cancelAutoReconnect(resetAttempts = true)
            return
        }
        if (buildOrderedTargets(fingerprint, local).isEmpty()) {
            cancelAutoReconnect(resetAttempts = true)
            return
        }
        val (delayMs, epoch) = synchronized(autoReconnectLock) {
            if (!appInForeground || disconnectedByCaller || !canAutoReconnect()) return
            if (_openSessionsHost.value != fingerprint) return
            if (client != null) {
                if (activeClient !== client) return
                if (autoReconnectTriggeredForClient === client) return
                autoReconnectTriggeredForClient = client
            }
            if (autoReconnectTargetFp != fingerprint) {
                autoReconnectTargetFp = fingerprint
                autoReconnectAttempts = 0
            }
            if (autoReconnectAttempts >= autoReconnectMaxAttempts) return
            val attemptIndex = autoReconnectAttempts++
            val shift = attemptIndex.coerceAtMost(10)
            val expDelayMs = (autoReconnectBaseDelayMs * (1L shl shift)).coerceAtMost(autoReconnectMaxDelayMs)
            val retryAfterMs = (state as? HostConnectionState.Error)
                ?.retryAfterSeconds
                ?.coerceAtLeast(1L)
                ?.times(1_000L)
                ?: 0L
            val computedDelay = maxOf(expDelayMs, retryAfterMs)
            val nextEpoch = ++autoReconnectEpoch
            autoReconnectJob?.cancel()
            computedDelay to nextEpoch
        }

        val job = scope.launch {
            delay(delayMs)
            val stillValid = synchronized(autoReconnectLock) {
                epoch == autoReconnectEpoch &&
                    appInForeground &&
                    !disconnectedByCaller &&
                    canAutoReconnect() &&
                    _openSessionsHost.value == fingerprint
            }
            if (!stillValid) return@launch
            enqueuePolicyWrite(HostIntent.AutoReconnect(fingerprint, epoch)) {}
        }
        synchronized(autoReconnectLock) {
            if (epoch == autoReconnectEpoch) {
                autoReconnectJob = job
            } else {
                job.cancel()
            }
        }
    }

    private fun cancelAutoReconnect(resetAttempts: Boolean) {
        synchronized(autoReconnectLock) {
            cancelAutoReconnectLocked(resetAttempts)
        }
    }

    private fun cancelAutoReconnectLocked(resetAttempts: Boolean) {
        autoReconnectEpoch++
        autoReconnectJob?.cancel()
        autoReconnectJob = null
        autoReconnectTriggeredForClient = null
        if (resetAttempts) {
            autoReconnectAttempts = 0
            autoReconnectTargetFp = null
        }
    }

    private suspend fun closeActiveClientLocked() {
        val existing = activeClient ?: return
        withContext(NonCancellable) {
            activeClient = null
            activeStateJob?.cancel()
            activeStateJob = null
            try {
                existing.disconnect()
            } finally {
                existing.close()
                synchronized(storesLock) {
                    hostStores[existing.fingerprint]?.unbindClient(preserveState = true)
                }
                _activeConnection.value = null to HostConnectionState.Disconnected
            }
        }
    }

    private fun buildOrderedTargets(fingerprint: String, local: LocalComputer): List<RouteTarget> {
        val accountCred = accountStore.currentCredential()
        val canonicalAccountOrigin = accountCred?.let {
            OriginValidator.canonicalOrigin(it.origin).getOrNull()
        }
        val relayHostFromAccount = (accountStore.state.value as? AccountState.SignedIn)
            ?.takeIf { canonicalAccountOrigin != null && it.origin == canonicalAccountOrigin }
            ?.hosts
            ?.firstOrNull { it.fingerprint == fingerprint }
            ?.relayHostId
        val matchingLocalRelayId = local.relay
            ?.takeIf { canonicalAccountOrigin != null && it.origin == canonicalAccountOrigin }
            ?.hostId
        val relayHostId = relayHostFromAccount ?: matchingLocalRelayId

        val routes = local.effectiveRoutes(
            globalPriority = preferencesStore.current.defaultRoutePriority,
            signedIn = accountCred != null && canonicalAccountOrigin != null,
            relayHostIdOverride = relayHostId,
            accountOrigin = canonicalAccountOrigin,
        )
        val lanAllowed = canUseLan()
        return routes.mapNotNull { kind ->
            when (kind) {
                RouteKind.Lan -> if (lanAllowed) local.lan?.let { RouteTarget.Direct(RouteKind.Lan, it.endpoint) } else null
                RouteKind.Tailscale -> local.tailscale?.let { RouteTarget.Direct(RouteKind.Tailscale, it.endpoint) }
                RouteKind.Relay -> {
                    if (accountCred != null && canonicalAccountOrigin != null && relayHostId != null) {
                        RouteTarget.Relay(canonicalAccountOrigin, relayHostId, accountCred.credential)
                    } else {
                        null
                    }
                }
            }
        }
    }

    private fun buildPairingTargetsFromLink(link: PairingLink): Result<List<RouteTarget>> {
        val accountCred = accountStore.currentCredential()
        val canonicalLinkOrigin = OriginValidator.canonicalOrigin(link.origin).getOrElse { err ->
            return Result.failure(err)
        }
        val canonicalAccountOrigin = accountCred?.let {
            OriginValidator.canonicalOrigin(it.origin).getOrNull()
        }

        val lanAllowed = canUseLan()
        val targets = ArrayList<RouteTarget>(3)
        var lanBlocked = false
        link.lanEndpoint()?.let {
            if (lanAllowed) targets.add(RouteTarget.Direct(RouteKind.Lan, it)) else lanBlocked = true
        }
        link.tailscaleEndpoint()?.let { targets.add(RouteTarget.Direct(RouteKind.Tailscale, it)) }

        val relayId = link.relayHostId
        var originMismatch = false
        if (relayId != null && accountCred != null && canonicalAccountOrigin != null) {
            if (canonicalLinkOrigin == canonicalAccountOrigin) {
                targets.add(RouteTarget.Relay(canonicalAccountOrigin, relayId, accountCred.credential))
            } else {
                // Never send the signed-in account's Bearer credential to a foreign origin.
                originMismatch = true
            }
        }

        if (targets.isEmpty()) {
            return when {
                lanBlocked -> Result.failure(LocalNetworkPermissionRequiredException())
                originMismatch -> Result.failure(
                    IllegalArgumentException("Pairing link relay origin does not match the signed-in account."),
                )
                else -> Result.failure(
                    IllegalStateException("No usable routes in pairing link (sign in for Relay-only links)."),
                )
            }
        }
        return Result.success(targets)
    }

    private fun buildComputerProjection(
        localMap: Map<String, LocalComputer>,
        accountState: AccountState,
        globalDefaultPriority: List<RouteKind>,
        openHostFp: String?,
        activeConnection: Pair<String?, HostConnectionState>,
        standbyMap: Map<String, StandbyProbeSnapshot>,
    ): List<Computer> {
        val signedIn = accountState as? AccountState.SignedIn
        val relayHosts = signedIn?.hosts.orEmpty()
        val relayByFp = relayHosts.associateBy { it.fingerprint }
        val result = ArrayList<Computer>(localMap.size + relayHosts.size)
        val seen = HashSet<String>()
        val lanAllowed = canUseLan()

        for ((fp, local) in localMap) {
            seen.add(fp)
            val relayHost = relayByFp[fp]
            val isSelectedOpen = openHostFp == fp
            val isActiveConn = activeConnection.first == fp
            val connState = if (isActiveConn) activeConnection.second else null
            val connected = connState as? HostConnectionState.Connected
            val standby = if (!isSelectedOpen && !local.isTurnedOff) standbyMap[fp] else null
            val allowedDirectRoutes = if (local.isTurnedOff) {
                emptySet()
            } else {
                local.effectiveRoutes(
                    globalPriority = globalDefaultPriority,
                    signedIn = false,
                ).filter { it != RouteKind.Relay && (it != RouteKind.Lan || lanAllowed) }.toSet()
            }
            val validStandbyRoute = standby?.reachableRoute?.takeIf { it in allowedDirectRoutes }
            val validStandbyRtt = if (validStandbyRoute != null) standby.rttMs else null

            val matchingLocalRelayId = local.relay
                ?.takeIf { signedIn == null || it.origin == signedIn.origin }
                ?.hostId
            val relayId = relayHost?.relayHostId ?: matchingLocalRelayId
            val relayDisabled = RouteKind.Relay in local.routeOverride?.disabled.orEmpty()
            val relayOnline = !local.isTurnedOff && !relayDisabled && signedIn != null && relayId != null && relayHost?.online == true

            val online = when {
                connected != null -> true
                validStandbyRoute != null -> true
                relayOnline -> true
                else -> false
            }
            result.add(
                Computer(
                    id = fp,
                    relayHostId = relayId,
                    relayHostAliases = relayHost?.relayHostAliases.orEmpty(),
                    name = local.name,
                    info = local.info,
                    fingerprint = fp,
                    online = online,
                    connectedAt = relayHost?.connectedAt,
                    lastSeenAt = local.lastSeenAt ?: relayHost?.lastSeenAt,
                    pairedAt = local.pairedAt,
                    isSelf = false,
                    paired = true,
                    relayConfigured = relayId != null,
                    availableRoutes = local.availableRoutes(
                        relayHostIdOverride = relayId,
                        accountOrigin = signedIn?.origin,
                    ),
                    activeRoute = connected?.route ?: validStandbyRoute,
                    activeRttMs = if (connected != null) connected.rttMs else validStandbyRtt,
                    lanEndpoint = local.lan?.endpoint,
                    tailscaleEndpoint = local.tailscale?.endpoint,
                    lanAutoLearned = local.lan?.autoLearned,
                    tailscaleAutoLearned = local.tailscale?.autoLearned,
                    lanDiagnostic = standby?.lanDiagnostic?.takeIf { RouteKind.Lan in allowedDirectRoutes },
                    tailscaleDiagnostic = standby?.tailscaleDiagnostic?.takeIf { RouteKind.Tailscale in allowedDirectRoutes },
                    routePinned = local.routeOverride != null && !local.routeOverride.useDefault,
                    routeOverride = local.routeOverride,
                ),
            )
        }

        for (relayHost in relayHosts) {
            if (relayHost.isSelf || relayHost.fingerprint in seen) continue
            result.add(
                relayHost.copy(
                    paired = false,
                    relayConfigured = relayHost.relayHostId != null,
                    availableRoutes = if (relayHost.relayHostId != null) listOf(RouteKind.Relay) else emptyList(),
                ),
            )
        }
        return result
    }

    companion object {
        const val STANDBY_PROBE_CONCURRENCY: Int = 4
        const val NETWORK_HANDOFF_PING_TIMEOUT_MS: Long = 2_500L
        const val DEFAULT_AUTO_RECONNECT_BASE_DELAY_MS: Long = 2_000L
        const val DEFAULT_AUTO_RECONNECT_MAX_DELAY_MS: Long = 30_000L
        const val DEFAULT_AUTO_RECONNECT_MAX_ATTEMPTS: Int = 5
    }
}
