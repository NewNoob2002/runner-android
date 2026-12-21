package com.wycstudios.runner.android.stores

import com.wycstudios.runner.android.models.companion.ActionKind
import com.wycstudios.runner.android.models.companion.ActionPane
import com.wycstudios.runner.android.models.companion.ActionRequest
import com.wycstudios.runner.android.models.companion.ActionTarget
import com.wycstudios.runner.android.models.companion.AnswerRequest
import com.wycstudios.runner.android.models.companion.AttachRequest
import com.wycstudios.runner.android.models.companion.AttachResult
import com.wycstudios.runner.android.models.companion.Catalog
import com.wycstudios.runner.android.models.companion.ClientMessage
import com.wycstudios.runner.android.models.companion.ClipboardPush
import com.wycstudios.runner.android.models.companion.Closed
import com.wycstudios.runner.android.models.companion.ClosedReason
import com.wycstudios.runner.android.models.companion.CompanionErrorException
import com.wycstudios.runner.android.models.companion.CompanionJson
import com.wycstudios.runner.android.models.companion.ControlMode
import com.wycstudios.runner.android.models.companion.Controller
import com.wycstudios.runner.android.models.companion.FeedAppended
import com.wycstudios.runner.android.models.companion.FeedEntry
import com.wycstudios.runner.android.models.companion.FeedPage
import com.wycstudios.runner.android.models.companion.FeedRequest
import com.wycstudios.runner.android.models.companion.FolderPage
import com.wycstudios.runner.android.models.companion.HostMessage
import com.wycstudios.runner.android.models.companion.InputRequest
import com.wycstudios.runner.android.models.companion.MissionCreatedResult
import com.wycstudios.runner.android.models.companion.MissionRequest
import com.wycstudios.runner.android.models.companion.MissionResumedResult
import com.wycstudios.runner.android.models.companion.Output
import com.wycstudios.runner.android.models.companion.Overview
import com.wycstudios.runner.android.models.companion.OverviewRequest
import com.wycstudios.runner.android.models.companion.PostRequest
import com.wycstudios.runner.android.models.companion.ProjectCreatedResult
import com.wycstudios.runner.android.models.companion.Resized
import com.wycstudios.runner.android.models.companion.SessionCreatedResult
import com.wycstudios.runner.android.models.companion.SessionRequest
import com.wycstudios.runner.android.models.companion.Snapshot
import com.wycstudios.runner.android.models.companion.StatusPush
import com.wycstudios.runner.android.models.companion.Tab
import com.wycstudios.runner.android.models.companion.TerminalBytes
import com.wycstudios.runner.android.models.companion.ViewportRequest
import com.wycstudios.runner.android.models.companion.Welcome
import com.wycstudios.runner.android.models.companion.WorktreeSpec
import com.wycstudios.runner.android.models.companion.terminalChunks
import com.wycstudios.runner.android.services.connection.HostClient
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.services.connection.HostEvent
import com.wycstudios.runner.android.services.connection.ReceiptToken
import com.wycstudios.runner.android.terminal.TerminalController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.decodeFromJsonElement

data class MissionFeedState(
    val missionId: String,
    /** Entries normalized to canonical chronological (oldest-first) order. */
    val entries: List<FeedEntry> = emptyList(),
    val beforeCursor: String? = null,
    val following: Boolean = false,
    val hasLoadedPage: Boolean = false,
)

data class MissionComposeDraft(
    val text: String = "",
    val recipients: List<String> = emptyList(),
)

/**
 * Opaque identity of a single deferred terminal frame on a specific live connection.
 * Parsers must return this exact receipt to [HostStore.acknowledgeTerminalParsed] when processing
 * finishes; duplicates, wrong-session, or previous-socket receipts are ignored.
 */
class TerminalFrameReceipt internal constructor(
    internal val token: ReceiptToken,
) {
    val sessionId: String get() = token.sessionId
    val seq: Long get() = token.seq

    override fun equals(other: Any?): Boolean =
        other is TerminalFrameReceipt && token == other.token

    override fun hashCode(): Int = token.hashCode()

    override fun toString(): String =
        "TerminalFrameReceipt(sessionId=${token.sessionId}, seq=${token.seq}, frameId=${token.frameId})"
}

data class TerminalChunk(
    val seq: Long,
    val bytes: ByteArray,
    val isSnapshot: Boolean,
    val receipt: TerminalFrameReceipt? = null,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is TerminalChunk &&
            seq == other.seq &&
            isSnapshot == other.isSnapshot &&
            receipt == other.receipt &&
            bytes.contentEquals(other.bytes))

    override fun hashCode(): Int {
        var result = seq.hashCode()
        result = 31 * result + isSnapshot.hashCode()
        result = 31 * result + (receipt?.hashCode() ?: 0)
        result = 31 * result + bytes.contentHashCode()
        return result
    }

    override fun toString(): String = "TerminalChunk(seq=$seq, size=${bytes.size}, isSnapshot=$isSnapshot)"
}

/**
 * Retained per-session terminal state owned above Activity/Compose so fold/unfold, orientation
 * changes, and route upgrades preserve attachment intent, replay buffer, credit receipts, and drafts.
 */
data class TerminalSessionState(
    val sessionId: String,
    val attached: Boolean = false,
    val cols: Int = 80,
    val rows: Int = 24,
    val cellWidth: Int = 0,
    val cellHeight: Int = 0,
    val controller: Controller = Controller.None,
    val lastSeq: Long = 0L,
    val replayChunks: List<TerminalChunk> = emptyList(),
    val replayTotalBytes: Int = 0,
    val snapshotInProgress: Boolean = false,
    val hasCompleteSnapshot: Boolean = false,
    val precedingChar: String? = null,
    val unfinishedLen: Int = 0,
    val pendingReceipts: List<TerminalFrameReceipt> = emptyList(),
    val unackedReceipts: Int = 0,
    val ackedCreditBytes: Long = 0L,
    val draftText: String = "",
    val closedReason: ClosedReason? = null,
    val clipboardTarget: String? = null,
    val clipboardText: String? = null,
) {
    fun flattenedReplayBytes(): ByteArray {
        val out = ByteArray(replayTotalBytes)
        var offset = 0
        for (chunk in replayChunks) {
            System.arraycopy(chunk.bytes, 0, out, offset, chunk.bytes.size)
            offset += chunk.bytes.size
        }
        return out
    }

    override fun toString(): String =
        "TerminalSessionState(sessionId=$sessionId, attached=$attached, ${cols}x$rows, seq=$lastSeq, " +
            "replayBytes=$replayTotalBytes, unackedReceipts=$unackedReceipts, ackedBytes=$ackedCreditBytes)"
}

/**
 * Per-computer state container exposing immutable [StateFlow] projections for overview, catalog,
 * mission feeds, and retained [TerminalSessionState]s independent of visible screens.
 */
class HostStore(
    val fingerprint: String,
    private val scope: CoroutineScope,
    private val viewportDebounceMs: Long = DEFAULT_VIEWPORT_DEBOUNCE_MS,
    private val maxReplayBytes: Int = DEFAULT_MAX_REPLAY_BYTES,
    private val onActivity: (() -> Unit)? = null,
) {
    private data class DesiredAttachment(
        val cols: Int,
        val rows: Int,
        val cellWidth: Int?,
        val cellHeight: Int?,
    )

    private data class TerminalControlState(
        var heldControl: Boolean = false,
        var lastAttachControl: ControlMode = ControlMode.IfFree,
        var receivedControl: Boolean = false,
        var priorController: Controller = Controller.None,
    )

    private data class PendingReceiptEntry(
        val client: HostClient,
        val byteCount: Int,
    )

    private data class PartialClipboard(
        val text: StringBuilder = StringBuilder(),
        var utf8ByteLen: Long = 0L,
    )

    private val _connectionState = MutableStateFlow<HostConnectionState>(HostConnectionState.Disconnected)
    val connectionState: StateFlow<HostConnectionState> = _connectionState.asStateFlow()

    private val _overview = MutableStateFlow<Overview?>(null)
    val overview: StateFlow<Overview?> = _overview.asStateFlow()
    private val _isLoadingOverview = MutableStateFlow(false)
    val isLoadingOverview: StateFlow<Boolean> = _isLoadingOverview.asStateFlow()
    private val _overviewLoadFailed = MutableStateFlow(false)
    val overviewLoadFailed: StateFlow<Boolean> = _overviewLoadFailed.asStateFlow()
    private var initialOpenAttempted = false

    private val _catalog = MutableStateFlow<Catalog?>(null)
    val catalog: StateFlow<Catalog?> = _catalog.asStateFlow()

    private val _feeds = MutableStateFlow<Map<String, MissionFeedState>>(emptyMap())
    val feeds: StateFlow<Map<String, MissionFeedState>> = _feeds.asStateFlow()

    private val _feedEvents = MutableSharedFlow<FeedAppended>(extraBufferCapacity = 64)
    val feedEvents: SharedFlow<FeedAppended> = _feedEvents.asSharedFlow()

    private val _missionDrafts = MutableStateFlow<Map<String, MissionComposeDraft>>(emptyMap())
    val missionDrafts: StateFlow<Map<String, MissionComposeDraft>> = _missionDrafts.asStateFlow()

    private val _terminals = MutableStateFlow<Map<String, TerminalSessionState>>(emptyMap())
    val terminals: StateFlow<Map<String, TerminalSessionState>> = _terminals.asStateFlow()

    @Volatile
    private var boundClient: HostClient? = null
    private var stateCollectorJob: Job? = null
    private var eventCollectorJob: Job? = null
    private var resubscribeJob: Job? = null
    private val viewportDebounceJobs = LinkedHashMap<String, Job>()

    private val receiptLock = Any()
    private val manualReceiptSessions = HashSet<String>()
    private val pendingReceiptsByToken = LinkedHashMap<ReceiptToken, PendingReceiptEntry>()

    private val subscriptionLock = Any()
    private val desiredFollows = LinkedHashSet<String>()
    private val desiredAttachments = LinkedHashMap<String, DesiredAttachment>()
    private val terminalControlStates = LinkedHashMap<String, TerminalControlState>()
    private var lastRestoredConnectionId: Long = 0L

    private val clipboardLock = Any()
    private val clipboardBuffers = LinkedHashMap<String, PartialClipboard>()

    private val controllers = mutableMapOf<String, TerminalController>()

    internal fun openTerminal(id: String): TerminalController = synchronized(controllers) {
        controllers.getOrPut(id) {
            _terminals.update { map -> map + (id to TerminalSessionState(id, draftText = map[id]?.draftText.orEmpty())) }
            setManualReceiptMode(id, true)
            TerminalController(this, id, scope)
        }
    }

    internal fun releaseTerminal(id: String) = synchronized(controllers) {
        controllers.remove(id)?.let {
            it.dispose()
            setManualReceiptMode(id, false)
            synchronized(subscriptionLock) {
                desiredAttachments.remove(id)
                terminalControlStates.remove(id)
            }
            synchronized(viewportDebounceJobs) { viewportDebounceJobs.remove(id)?.cancel() }
            _terminals.update { map ->
                val draft = map[id]?.draftText.orEmpty()
                if (draft.isEmpty()) map - id else map + (id to TerminalSessionState(id, draftText = draft))
            }
        }
    }

    internal fun consumeClipboard(id: String): String? = synchronized(controllers) {
        val text = _terminals.value[id]?.clipboardText ?: return null
        _terminals.update { map ->
            val current = map[id] ?: return@update map
            map + (id to current.copy(clipboardText = null))
        }
        text
    }

    internal fun markOpenFailed() {
        initialOpenAttempted = true
        _isLoadingOverview.value = false
    }

    fun bindClient(client: HostClient) {
        unbindClient(preserveState = true)
        boundClient = client
        _isLoadingOverview.value = !initialOpenAttempted && _overview.value == null
        initialOpenAttempted = true
        stateCollectorJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // A newly bound client starts Disconnected before its first dial.
            client.state.dropWhile { it == HostConnectionState.Disconnected }.collect { state ->
                _connectionState.value = state
                if (state !is HostConnectionState.Connecting && state !is HostConnectionState.Connected) {
                    _isLoadingOverview.value = false
                }
            }
        }
        eventCollectorJob = scope.launch {
            for (event in client.eventChannel) {
                when (event) {
                    is HostEvent.Connected -> restoreSubscriptionsIfNeeded(client, event.connectionId, event.welcome)
                    is HostEvent.Message -> applyHostMessage(event.message, client, event.receipt)
                    is HostEvent.RouteUpgraded -> handleRouteUpgraded(client, event.connectionId, event.welcome)
                    is HostEvent.ClosingReceived -> Unit
                    is HostEvent.Disconnected -> handleDisconnected()
                }
            }
        }
    }

    fun unbindClient(preserveState: Boolean = true) {
        resubscribeJob?.cancel()
        resubscribeJob = null
        stateCollectorJob?.cancel()
        eventCollectorJob?.cancel()
        stateCollectorJob = null
        eventCollectorJob = null
        boundClient = null
        _isLoadingOverview.value = false
        _overviewLoadFailed.value = false
        clearTransientTransportState()
        if (!preserveState) {
            synchronized(subscriptionLock) {
                desiredFollows.clear()
                desiredAttachments.clear()
                terminalControlStates.clear()
                lastRestoredConnectionId = 0L
            }
            synchronized(controllers) {
                controllers.keys.toList().forEach { releaseTerminal(it) }
                _terminals.value = emptyMap()
            }
            _overview.value = null
            _catalog.value = null
            _feeds.value = emptyMap()
            _missionDrafts.value = emptyMap()
        } else {
            resetTransportAttachmentsOnDisconnect()
        }
        _connectionState.value = HostConnectionState.Disconnected
    }

    fun setManualReceiptMode(sessionId: String, enabled: Boolean) {
        val toAck = ArrayList<Pair<HostClient, ReceiptToken>>()
        var ackedBytes = 0L
        synchronized(receiptLock) {
            if (enabled) {
                manualReceiptSessions.add(sessionId)
            } else {
                manualReceiptSessions.remove(sessionId)
                val client = boundClient
                val iterator = pendingReceiptsByToken.entries.iterator()
                while (iterator.hasNext()) {
                    val (token, entry) = iterator.next()
                    if (token.sessionId == sessionId) {
                        iterator.remove()
                        if (client != null && entry.client === client) {
                            toAck.add(client to token)
                            ackedBytes += entry.byteCount
                        }
                    }
                }
            }
        }
        if (toAck.isNotEmpty()) {
            _terminals.update { map ->
                val cur = map[sessionId] ?: return@update map
                map + (sessionId to cur.copy(
                    pendingReceipts = emptyList(),
                    unackedReceipts = 0,
                    ackedCreditBytes = cur.ackedCreditBytes + ackedBytes,
                ))
            }
            for ((client, token) in toAck) {
                client.acknowledgeReceipt(token)
            }
        }
    }

    /**
     * Acknowledges completion of parsing for the exact pending deferred terminal frame identified
     * by [receipt]. Duplicate, wrong-session, or previous-socket receipts are ignored and never
     * release a newer frame's backpressure.
     */
    fun acknowledgeTerminalParsed(receipt: TerminalFrameReceipt, parsedBytes: Int? = null): Boolean {
        val (client, byteCount) = synchronized(receiptLock) {
            val entry = pendingReceiptsByToken[receipt.token] ?: return false
            val currentClient = boundClient
            if (currentClient !== entry.client) {
                pendingReceiptsByToken.remove(receipt.token)
                return false
            }
            pendingReceiptsByToken.remove(receipt.token)
            entry.client to (parsedBytes?.coerceAtLeast(0) ?: entry.byteCount)
        }
        val sessionId = receipt.sessionId
        _terminals.update { map ->
            val current = map[sessionId] ?: return@update map
            val remaining = current.pendingReceipts.filterNot { it == receipt }
            map + (sessionId to current.copy(
                pendingReceipts = remaining,
                unackedReceipts = remaining.size,
                ackedCreditBytes = current.ackedCreditBytes + byteCount,
            ))
        }
        client.acknowledgeReceipt(receipt.token)
        return true
    }

    fun updateDraft(sessionId: String, draftText: String) {
        _terminals.update { map ->
            val current = map[sessionId] ?: TerminalSessionState(sessionId = sessionId)
            map + (sessionId to current.copy(draftText = draftText))
        }
    }

    fun clearDraft(sessionId: String) {
        updateDraft(sessionId, "")
    }

    fun updateMissionDraft(missionId: String, text: String, recipients: List<String>) {
        val cleanedRecipients = recipients.map { it.trim().removePrefix("@") }.filter { it.isNotEmpty() }.distinct()
        _missionDrafts.update { map ->
            if (text.isEmpty() && cleanedRecipients.isEmpty()) {
                map - missionId
            } else {
                map + (missionId to MissionComposeDraft(text = text, recipients = cleanedRecipients))
            }
        }
    }

    fun clearMissionDraftText(missionId: String) {
        _missionDrafts.update { map ->
            val current = map[missionId] ?: return@update map
            if (current.recipients.isEmpty()) {
                map - missionId
            } else {
                map + (missionId to current.copy(text = ""))
            }
        }
    }

    suspend fun refreshOverview(): Result<Overview> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        _overviewLoadFailed.value = false
        val result = client.request { id -> ClientMessage.Overview(OverviewRequest(id)) }
            .mapCatching { element -> CompanionJson.decodeFromJsonElement<Overview>(element) }
        if (boundClient === client) {
            result.onSuccess { _overview.value = it }
            _overviewLoadFailed.value = result.isFailure && _overview.value == null
            _isLoadingOverview.value = false
        }
        return result
    }

    suspend fun refreshCatalog(): Result<Catalog> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id -> ClientMessage.Action(ActionRequest.Catalog(id)) }
            .mapCatching { element ->
                CompanionJson.decodeFromJsonElement<Catalog>(element).also { _catalog.value = it }
            }
    }

    suspend fun ping(): Result<Int> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.ping()
    }

    suspend fun listFolders(path: String? = null): Result<FolderPage> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id -> ClientMessage.Action(ActionRequest.Folders(id = id, path = path)) }
            .mapCatching { element -> CompanionJson.decodeFromJsonElement<FolderPage>(element) }
    }

    suspend fun startChat(
        role: String? = null,
        runtime: String? = null,
        model: String? = null,
        effort: String? = null,
        speed: String? = null,
        project: String? = null,
        cwd: String? = null,
        worktree: WorktreeSpec? = null,
        cols: Int = 80,
        rows: Int = 24,
    ): Result<SessionCreatedResult> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(
                ActionRequest.StartChat(
                    id = id,
                    role = role,
                    runtime = runtime,
                    model = model,
                    effort = effort,
                    speed = speed,
                    project = project,
                    cwd = cwd,
                    worktree = worktree,
                    cols = cols,
                    rows = rows,
                ),
            )
        }.mapCatching { element -> CompanionJson.decodeFromJsonElement<SessionCreatedResult>(element) }
    }

    suspend fun startShell(
        project: String? = null,
        cwd: String? = null,
        worktree: WorktreeSpec? = null,
        cols: Int = 80,
        rows: Int = 24,
    ): Result<SessionCreatedResult> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(
                ActionRequest.StartShell(
                    id = id,
                    project = project,
                    cwd = cwd,
                    worktree = worktree,
                    cols = cols,
                    rows = rows,
                ),
            )
        }.mapCatching { element -> CompanionJson.decodeFromJsonElement<SessionCreatedResult>(element) }
    }

    suspend fun startMission(
        crew: String,
        title: String,
        goal: String? = null,
        project: String? = null,
        cwd: String? = null,
        worktree: WorktreeSpec? = null,
        cols: Int = 80,
        rows: Int = 24,
    ): Result<MissionCreatedResult> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(
                ActionRequest.StartMission(
                    id = id,
                    crew = crew,
                    project = project,
                    title = title,
                    goal = goal,
                    cwd = cwd,
                    worktree = worktree,
                    cols = cols,
                    rows = rows,
                ),
            )
        }.mapCatching { element -> CompanionJson.decodeFromJsonElement<MissionCreatedResult>(element) }
    }

    suspend fun createProject(name: String, path: String? = null): Result<ProjectCreatedResult> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.CreateProject(id = id, name = name, path = path))
        }.mapCatching { element -> CompanionJson.decodeFromJsonElement<ProjectCreatedResult>(element) }
    }

    suspend fun renameTarget(target: ActionTarget, name: String): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.Rename(id = id, target = target, name = name))
        }.map { }
    }

    suspend fun pinTarget(target: ActionTarget, pinned: Boolean): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.Pin(id = id, target = target, pinned = pinned))
        }.map { }
    }

    suspend fun archiveTarget(target: ActionTarget, withMissions: Boolean = false): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.Archive(id = id, target = target, withMissions = withMissions))
        }.map { }
    }

    suspend fun closeSession(sessionId: String): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id -> ClientMessage.Action(ActionRequest.Close(id, sessionId)) }.map { }
    }

    suspend fun updateTab(tab: Tab, panes: ActionPane): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.Layout(id, ActionTarget(ActionKind.Tab, tab.id),
                tab.project, tab.name, panes, emptyList()))
        }.map { }
    }

    suspend fun stopSession(sessionId: String): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.Stop(id = id, session = sessionId))
        }.map { }
    }

    suspend fun resumeSession(sessionId: String, cols: Int = 80, rows: Int = 24): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.Resume(id = id, session = sessionId, cols = cols, rows = rows))
        }.map { }
    }

    suspend fun stopMission(missionId: String): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.StopMission(id = id, mission = missionId))
        }.map { }
    }

    suspend fun resumeMission(
        missionId: String,
        cols: Int = 80,
        rows: Int = 24,
    ): Result<MissionResumedResult> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.ResumeMission(id = id, mission = missionId, cols = cols, rows = rows))
        }.mapCatching { element -> CompanionJson.decodeFromJsonElement<MissionResumedResult>(element) }
    }

    suspend fun markViewed(sessionId: String): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id ->
            ClientMessage.Action(ActionRequest.MarkViewed(id = id, session = sessionId))
        }.map { }
    }

    /**
     * Loads a page of mission feed entries. Wire `result_feed` returns entries newest-first;
     * this normalizes and merges them into canonical chronological (oldest-first) order while
     * preserving older history and `beforeCursor` across refreshes.
     */
    suspend fun loadFeedPage(missionId: String, before: String? = null, limit: Long = 50L): Result<FeedPage> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        val preRequestIds = if (before == null) {
            _feeds.value[missionId]?.entries?.mapTo(HashSet()) { it.id }.orEmpty()
        } else {
            emptySet()
        }
        return client.request { id ->
            ClientMessage.Feed(FeedRequest(id = id, mission = missionId, before = before, limit = limit))
        }.mapCatching { element ->
            val page = CompanionJson.decodeFromJsonElement<FeedPage>(element)
            val pageChronological = page.entries.asReversed()
            _feeds.update { current ->
                val existing = current[missionId] ?: MissionFeedState(missionId = missionId)
                val (merged, nextCursor) = when {
                    before != null -> {
                        // Older history page prepends before existing newer entries and updates beforeCursor.
                        mergeChronological(older = pageChronological, newer = existing.entries) to page.before
                    }
                    !existing.hasLoadedPage -> {
                        // First history page merges AHEAD of any live-only FeedAppended entries and
                        // adopts the page's beforeCursor.
                        mergeChronological(older = pageChronological, newer = existing.entries) to page.before
                    }
                    else -> {
                        mergeLatestPageRefresh(
                            existing = existing.entries,
                            existingBeforeCursor = existing.beforeCursor,
                            pageChronological = pageChronological,
                            pageBeforeCursor = page.before,
                            preRequestIds = preRequestIds,
                        )
                    }
                }
                current + (missionId to existing.copy(
                    entries = merged,
                    beforeCursor = nextCursor,
                    hasLoadedPage = true,
                ))
            }
            page
        }
    }

    suspend fun loadOlderFeed(missionId: String, limit: Long = 50L): Result<FeedPage?> {
        val cursor = _feeds.value[missionId]?.beforeCursor ?: return Result.success(null)
        return loadFeedPage(missionId = missionId, before = cursor, limit = limit).map { it }
    }

    suspend fun followMission(missionId: String): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        synchronized(subscriptionLock) { desiredFollows.add(missionId) }
        return client.request { id -> ClientMessage.Follow(MissionRequest(id, missionId)) }
            .map {
                _feeds.update { current ->
                    val existing = current[missionId] ?: MissionFeedState(missionId = missionId)
                    current + (missionId to existing.copy(following = true))
                }
            }
    }

    suspend fun unfollowMission(missionId: String): Result<Unit> {
        synchronized(subscriptionLock) { desiredFollows.remove(missionId) }
        _feeds.update { current ->
            val existing = current[missionId] ?: return@update current
            current + (missionId to existing.copy(following = false))
        }
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id -> ClientMessage.Unfollow(MissionRequest(id, missionId)) }.map { }
    }

    suspend fun postMissionMessage(missionId: String, to: List<String>, text: String): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        onActivity?.invoke()
        return client.request { id -> ClientMessage.Post(PostRequest(id, missionId, to, text)) }.map { }
    }

    suspend fun answerMission(missionId: String, questionId: String, text: String): Result<Unit> =
        answerMissionAsk(missionId = missionId, questionId = questionId, text = text)

    suspend fun answerMissionAsk(missionId: String, questionId: String, text: String): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        onActivity?.invoke()
        return client.request { id -> ClientMessage.Answer(AnswerRequest(id, missionId, questionId, text)) }.map { }
    }

    suspend fun attachTerminal(
        sessionId: String,
        cols: Int,
        rows: Int,
        cellWidth: Int? = null,
        cellHeight: Int? = null,
        control: ControlMode = ControlMode.IfFree,
        history: Long? = null,
    ): Result<AttachResult> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        val desired = DesiredAttachment(cols, rows, cellWidth, cellHeight)
        synchronized(subscriptionLock) { desiredAttachments[sessionId] = desired }
        return sendAttach(
            client = client,
            sessionId = sessionId,
            desired = desired,
            control = control,
            history = history,
        )
    }

    private suspend fun sendAttach(
        client: HostClient,
        sessionId: String,
        desired: DesiredAttachment,
        control: ControlMode,
        history: Long?,
        welcomeOverride: Welcome? = null,
    ): Result<AttachResult> {
        val welcome = welcomeOverride ?: (client.state.value as? HostConnectionState.Connected)?.welcome
        val existing = _terminals.value[sessionId]
        val canResume = welcome?.supportsTerminalResume == true &&
            existing != null &&
            existing.hasCompleteSnapshot &&
            !existing.snapshotInProgress &&
            existing.lastSeq > 0L
        val effectiveResume = if (canResume) existing.lastSeq else null
        synchronized(subscriptionLock) {
            val controlState = terminalControlStates.getOrPut(sessionId) { TerminalControlState() }
            controlState.lastAttachControl = control
            controlState.receivedControl = false
        }

        return client.request { id ->
            ClientMessage.Attach(
                AttachRequest(
                    id = id,
                    session = sessionId,
                    cols = desired.cols,
                    rows = desired.rows,
                    cellWidth = desired.cellWidth,
                    cellHeight = desired.cellHeight,
                    control = control,
                    history = history,
                    resume = effectiveResume,
                ),
            )
        }.mapCatching { element ->
            val parsed = runCatching { CompanionJson.decodeFromJsonElement<AttachResult>(element) }
                .getOrDefault(AttachResult(resumed = false))
            val restoredController = synchronized(subscriptionLock) {
                val controlState = terminalControlStates[sessionId]
                if (parsed.resumed && controlState != null && !controlState.receivedControl) {
                    val restored = when {
                        controlState.priorController != Controller.None -> controlState.priorController
                        controlState.heldControl -> Controller.You
                        else -> null
                    }
                    if (restored != null) {
                        controlState.receivedControl = true
                        controlState.heldControl = restored == Controller.You
                        controlState.priorController = restored
                    }
                    restored
                } else {
                    null
                }
            }
            var updatedCols = 0
            var updatedRows = 0
            var updatedController: Controller = Controller.None
            _terminals.update { map ->
                val cur = map[sessionId] ?: TerminalSessionState(sessionId = sessionId)
                val nextController = if (restoredController != null && cur.controller == Controller.None) {
                    restoredController
                } else {
                    cur.controller
                }
                updatedCols = cur.cols
                updatedRows = cur.rows
                updatedController = nextController
                map + (sessionId to cur.copy(
                    attached = true,
                    controller = nextController,
                    closedReason = null,
                ))
            }
            if (restoredController != null && updatedController == Controller.You) {
                val shouldConverge = synchronized(subscriptionLock) {
                    desiredAttachments[sessionId]?.let { it.cols != updatedCols || it.rows != updatedRows } == true
                }
                if (shouldConverge) {
                    scheduleViewportConvergence(sessionId)
                }
            }
            parsed
        }
    }

    suspend fun detachTerminal(sessionId: String): Result<Unit> {
        synchronized(subscriptionLock) {
            desiredAttachments.remove(sessionId)
            terminalControlStates.remove(sessionId)
        }
        synchronized(viewportDebounceJobs) { viewportDebounceJobs.remove(sessionId)?.cancel() }
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        return client.request { id -> ClientMessage.Detach(SessionRequest(id, sessionId)) }
            .map {
                _terminals.update { map ->
                    val cur = map[sessionId] ?: return@update map
                    map + (sessionId to cur.copy(attached = false))
                }
            }
    }

    suspend fun sendTerminalInput(sessionId: String, bytes: ByteArray): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        onActivity?.invoke()
        for (chunk in terminalChunks(bytes)) {
            val res = client.request { id ->
                ClientMessage.Input(InputRequest(id = id, session = sessionId, data = TerminalBytes(chunk)))
            }
            if (res.isFailure) return res.map { }
        }
        return Result.success(Unit)
    }

    suspend fun takeControl(
        sessionId: String,
        cols: Int,
        rows: Int,
        cellWidth: Int? = null,
        cellHeight: Int? = null,
    ): Result<Unit> {
        val client = boundClient ?: return Result.failure(IllegalStateException("Host is not connected."))
        rememberDesiredViewport(sessionId, cols, rows, cellWidth, cellHeight)
        val priorTracking = synchronized(subscriptionLock) {
            if (sessionId in desiredAttachments) {
                val cs = terminalControlStates.getOrPut(sessionId) { TerminalControlState() }
                val snapshot = cs.lastAttachControl to cs.receivedControl
                cs.lastAttachControl = ControlMode.Take
                cs.receivedControl = false
                snapshot
            } else {
                null
            }
        }
        return client.request { id ->
            ClientMessage.TakeControl(
                ViewportRequest(
                    id = id,
                    session = sessionId,
                    cols = cols,
                    rows = rows,
                    cellWidth = cellWidth,
                    cellHeight = cellHeight,
                ),
            )
        }.onFailure { err ->
            if (err is CompanionErrorException && priorTracking != null) {
                synchronized(subscriptionLock) {
                    val cs = terminalControlStates[sessionId]
                    if (cs != null && !cs.receivedControl) {
                        cs.lastAttachControl = priorTracking.first
                        cs.receivedControl = priorTracking.second
                    }
                }
            }
        }.map { }
    }

    /**
     * Debounces rapid viewport size updates across fold/unfold and IME animations so only the
     * settled cell grid is sent to the host, while immediately recording the latest desired
     * viewport for automatic reattach if the route drops before the timer fires.
     */
    fun scheduleViewportResize(
        sessionId: String,
        cols: Int,
        rows: Int,
        cellWidth: Int? = null,
        cellHeight: Int? = null,
    ) {
        rememberDesiredViewport(sessionId, cols, rows, cellWidth, cellHeight)
        enqueueDebouncedViewportSend(
            sessionId = sessionId,
            explicitTarget = DesiredAttachment(cols, rows, cellWidth, cellHeight),
        )
    }

    private fun scheduleViewportConvergence(sessionId: String) {
        enqueueDebouncedViewportSend(
            sessionId = sessionId,
            explicitTarget = null,
        )
    }

    private fun enqueueDebouncedViewportSend(
        sessionId: String,
        explicitTarget: DesiredAttachment?,
    ) {
        val targetForGrace = explicitTarget ?: synchronized(subscriptionLock) { desiredAttachments[sessionId] } ?: return
        // Rotation can report a keyboard-down grid before the IME relayout starts.
        val current = _terminals.value[sessionId]
        val changingWidth = current?.controller == Controller.You && current.cols != targetForGrace.cols
        synchronized(viewportDebounceJobs) {
            if (explicitTarget == null && viewportDebounceJobs[sessionId]?.isActive == true) {
                return
            }
            viewportDebounceJobs.remove(sessionId)?.cancel()
            viewportDebounceJobs[sessionId] = scope.launch {
                delay(viewportDebounceMs + if (changingWidth) IME_RELAYOUT_GRACE_MS else 0L)
                val client = boundClient ?: return@launch
                val toSend = if (explicitTarget != null) {
                    synchronized(subscriptionLock) { desiredAttachments[sessionId] } ?: explicitTarget
                } else {
                    val latest = synchronized(subscriptionLock) { desiredAttachments[sessionId] } ?: return@launch
                    val term = _terminals.value[sessionId] ?: return@launch
                    if (term.controller != Controller.You) return@launch
                    if (term.cols == latest.cols && term.rows == latest.rows) return@launch
                    latest
                }
                client.request { id ->
                    ClientMessage.Viewport(
                        ViewportRequest(
                            id = id,
                            session = sessionId,
                            cols = toSend.cols,
                            rows = toSend.rows,
                            cellWidth = toSend.cellWidth,
                            cellHeight = toSend.cellHeight,
                        ),
                    )
                }
            }
        }
    }

    private fun rememberDesiredViewport(
        sessionId: String,
        cols: Int,
        rows: Int,
        cellWidth: Int?,
        cellHeight: Int?,
    ) {
        synchronized(subscriptionLock) {
            val prev = desiredAttachments[sessionId] ?: return
            desiredAttachments[sessionId] = DesiredAttachment(
                cols = cols,
                rows = rows,
                cellWidth = cellWidth ?: prev.cellWidth,
                cellHeight = cellHeight ?: prev.cellHeight,
            )
        }
    }

    private fun handleDisconnected() {
        _isLoadingOverview.value = false
        resubscribeJob?.cancel()
        resubscribeJob = null
        clearTransientTransportState()
        resetTransportAttachmentsOnDisconnect()
    }

    private fun handleRouteUpgraded(client: HostClient, connectionId: Long, welcome: Welcome) {
        clearTransientTransportState()
        resetTransportAttachmentsOnDisconnect()
        restoreSubscriptionsIfNeeded(client, connectionId, welcome)
    }

    /**
     * Restores desired mission follows and terminal attachments once per live connection across
     * both in-place route upgrades and replacement [HostClient] failovers. Reattaches preserve
     * phone control ([ControlMode.Take]) when the phone held control or had an unacknowledged
     * take-control attach in flight, falling back to [ControlMode.IfFree] only when another
     * controller took control while open.
     */
    private fun restoreSubscriptionsIfNeeded(client: HostClient, connectionId: Long, welcome: Welcome) {
        val (followsSnapshot, attachmentIds) = synchronized(subscriptionLock) {
            if (lastRestoredConnectionId == connectionId) return
            lastRestoredConnectionId = connectionId
            desiredFollows.toList() to desiredAttachments.keys.toList()
        }
        if (followsSnapshot.isEmpty() && attachmentIds.isEmpty()) return
        resubscribeJob?.cancel()
        resubscribeJob = scope.launch {
            for (missionId in followsSnapshot) {
                if (boundClient !== client) return@launch
                val stillWanted = synchronized(subscriptionLock) { missionId in desiredFollows }
                if (!stillWanted) continue
                client.request { id -> ClientMessage.Follow(MissionRequest(id, missionId)) }
                    .onSuccess {
                        _feeds.update { current ->
                            val existing = current[missionId] ?: MissionFeedState(missionId = missionId)
                            current + (missionId to existing.copy(following = true))
                        }
                        if (boundClient === client && synchronized(subscriptionLock) { missionId in desiredFollows }) {
                            launch { loadFeedPage(missionId) }
                        }
                    }
            }
            for (sessionId in attachmentIds) {
                if (boundClient !== client) return@launch
                val (desired, reattachControl) = synchronized(subscriptionLock) {
                    val d = desiredAttachments[sessionId] ?: return@synchronized null
                    val cs = terminalControlStates[sessionId]
                    val mode = when {
                        cs == null -> ControlMode.IfFree
                        cs.heldControl -> ControlMode.Take
                        !cs.receivedControl && cs.lastAttachControl == ControlMode.Take -> ControlMode.Take
                        else -> ControlMode.IfFree
                    }
                    d to mode
                } ?: continue
                sendAttach(
                    client = client,
                    sessionId = sessionId,
                    desired = desired,
                    control = reattachControl,
                    history = null,
                    welcomeOverride = welcome,
                ).onSuccess {
                    synchronized(controllers) { controllers[sessionId] }?.onAttachmentRestored()
                }
            }
        }
    }

    private fun clearTransientTransportState() {
        synchronized(viewportDebounceJobs) {
            for ((_, job) in viewportDebounceJobs) job.cancel()
            viewportDebounceJobs.clear()
        }
        synchronized(clipboardLock) { clipboardBuffers.clear() }
        synchronized(receiptLock) { pendingReceiptsByToken.clear() }
    }

    private fun resetTransportAttachmentsOnDisconnect() {
        synchronized(controllers) { controllers.values.forEach { it.engine.disconnected() } }
        _terminals.update { map ->
            map.mapValues { (_, term) ->
                if (term.snapshotInProgress) {
                    // Partial snapshot cannot be resumed; force fresh snapshot on next attach while keeping draft.
                    term.copy(
                        attached = false,
                        controller = Controller.None,
                        snapshotInProgress = false,
                        hasCompleteSnapshot = false,
                        replayChunks = emptyList(),
                        replayTotalBytes = 0,
                        lastSeq = 0L,
                        precedingChar = null,
                        unfinishedLen = 0,
                        pendingReceipts = emptyList(),
                        unackedReceipts = 0,
                    )
                } else {
                    term.copy(
                        attached = false,
                        controller = Controller.None,
                        pendingReceipts = emptyList(),
                        unackedReceipts = 0,
                    )
                }
            }
        }
        _feeds.update { map ->
            map.mapValues { (_, feed) -> feed.copy(following = false) }
        }
    }

    internal fun applyHostMessage(
        message: HostMessage,
        client: HostClient? = boundClient,
        receipt: ReceiptToken? = null,
    ) {
        when (message) {
            is HostMessage.OverviewPush -> {
                _overview.value = message.value
                _overviewLoadFailed.value = false
                _isLoadingOverview.value = false
            }
            is HostMessage.Status -> applyStatusPush(message.value)
            is HostMessage.Feed -> applyFeedAppended(message.value)
            is HostMessage.SnapshotPush -> synchronized(controllers) { applySnapshot(message.value, client, receipt) }
            is HostMessage.OutputPush -> synchronized(controllers) { applyOutput(message.value, client, receipt) }
            is HostMessage.ResizedPush -> synchronized(controllers) { applyResized(message.value) }
            is HostMessage.ClosedPush -> synchronized(controllers) { applyClosed(message.value) }
            is HostMessage.Clipboard -> synchronized(controllers) { applyClipboard(message.value) }
            else -> Unit
        }
    }

    private fun applyStatusPush(push: StatusPush) {
        _overview.update { current ->
            val ov = current ?: return@update null
            val existing = ov.sessions[push.session] ?: return@update ov
            ov.copy(sessions = ov.sessions + (push.session to existing.copy(status = push.status)))
        }
    }

    private fun applyFeedAppended(appended: FeedAppended) {
        onActivity?.invoke()
        _feeds.update { current ->
            val existing = current[appended.mission] ?: MissionFeedState(missionId = appended.mission)
            val merged = mergeChronological(older = existing.entries, newer = appended.entries)
            current + (appended.mission to existing.copy(entries = merged))
        }
        _feedEvents.tryEmit(appended)
    }

    private fun applySnapshot(snapshot: Snapshot, client: HostClient?, receipt: ReceiptToken?) {
        val bytes = snapshot.data.bytes.copyOf()
        val frameReceipt: TerminalFrameReceipt? = synchronized(receiptLock) {
            val isManual = snapshot.session in manualReceiptSessions
            if (isManual && receipt != null && client != null) {
                pendingReceiptsByToken[receipt] = PendingReceiptEntry(client, bytes.size)
                TerminalFrameReceipt(receipt)
            } else {
                null
            }
        }
        val controller = controllers[snapshot.session]
        controller?.engine?.snapshot(snapshot)
        _terminals.update { map ->
            val cur = map[snapshot.session] ?: TerminalSessionState(sessionId = snapshot.session)
            val baseChunks = if (cur.snapshotInProgress) cur.replayChunks else emptyList()
            val (nextChunks, nextTotal) = appendBoundedChunk(
                baseChunks,
                TerminalChunk(seq = snapshot.seq, bytes = bytes, isSnapshot = true, receipt = frameReceipt),
            )
            val nextPending = if (frameReceipt != null) cur.pendingReceipts + frameReceipt else cur.pendingReceipts
            map + (snapshot.session to cur.copy(
                attached = true,
                cols = snapshot.cols,
                rows = snapshot.rows,
                cellWidth = snapshot.cellWidth,
                cellHeight = snapshot.cellHeight,
                lastSeq = snapshot.seq,
                replayChunks = nextChunks,
                replayTotalBytes = nextTotal,
                snapshotInProgress = snapshot.more,
                hasCompleteSnapshot = !snapshot.more,
                precedingChar = snapshot.precedingChar,
                unfinishedLen = snapshot.unfinishedLen,
                pendingReceipts = nextPending,
                unackedReceipts = nextPending.size,
                ackedCreditBytes = if (frameReceipt != null) cur.ackedCreditBytes else cur.ackedCreditBytes + bytes.size,
                closedReason = null,
            ))
        }
        if (controller != null) {
            controller.revision.update { it + 1 }
            if (frameReceipt != null) acknowledgeTerminalParsed(frameReceipt)
        }
        if (frameReceipt == null && receipt != null) {
            client?.acknowledgeReceipt(receipt)
        }
    }

    private fun applyOutput(output: Output, client: HostClient?, receipt: ReceiptToken?) {
        onActivity?.invoke()
        val bytes = output.data.bytes.copyOf()
        val currentBefore = _terminals.value[output.session]
        if (currentBefore != null && output.seq <= currentBefore.lastSeq && currentBefore.lastSeq > 0L) {
            // Settle ignored duplicates immediately so deferred backpressure never deadlocks reads.
            if (receipt != null) {
                client?.acknowledgeReceipt(receipt)
            }
            return
        }
        val frameReceipt: TerminalFrameReceipt? = synchronized(receiptLock) {
            val isManual = output.session in manualReceiptSessions
            if (isManual && receipt != null && client != null) {
                pendingReceiptsByToken[receipt] = PendingReceiptEntry(client, bytes.size)
                TerminalFrameReceipt(receipt)
            } else {
                null
            }
        }
        val controller = controllers[output.session]
        controller?.engine?.output(bytes)
        _terminals.update { map ->
            val cur = map[output.session] ?: TerminalSessionState(sessionId = output.session)
            // The live engine already owns the full history. Retaining a growing list
            // of tiny Output frames here would copy it on every parser receipt.
            val (nextChunks, nextTotal) = appendBoundedChunk(
                if (controller == null) cur.replayChunks else emptyList(),
                TerminalChunk(seq = output.seq, bytes = bytes, isSnapshot = false, receipt = frameReceipt),
            )
            val nextPending = if (frameReceipt != null) cur.pendingReceipts + frameReceipt else cur.pendingReceipts
            map + (output.session to cur.copy(
                attached = true,
                lastSeq = output.seq,
                replayChunks = nextChunks,
                replayTotalBytes = nextTotal,
                pendingReceipts = nextPending,
                unackedReceipts = nextPending.size,
                ackedCreditBytes = if (frameReceipt != null) cur.ackedCreditBytes else cur.ackedCreditBytes + bytes.size,
            ))
        }
        if (controller != null) {
            controller.revision.update { it + 1 }
            if (frameReceipt != null) acknowledgeTerminalParsed(frameReceipt)
        }
        if (frameReceipt == null && receipt != null) {
            client?.acknowledgeReceipt(receipt)
        }
    }

    private fun applyResized(resized: Resized) {
        controllers[resized.session]?.let {
            it.engine.resized(resized)
            it.revision.update { value -> value + 1 }
        }
        val shouldConverge = synchronized(subscriptionLock) {
            val controlState = terminalControlStates.getOrPut(resized.session) { TerminalControlState() }
            controlState.receivedControl = true
            controlState.heldControl = resized.controller == Controller.You
            controlState.priorController = resized.controller
            val desired = desiredAttachments[resized.session]
            resized.controller == Controller.You &&
                desired != null &&
                (desired.cols != resized.cols || desired.rows != resized.rows)
        }
        _terminals.update { map ->
            val cur = map[resized.session] ?: TerminalSessionState(sessionId = resized.session)
            map + (resized.session to cur.copy(
                cols = resized.cols,
                rows = resized.rows,
                cellWidth = resized.cellWidth,
                cellHeight = resized.cellHeight,
                controller = resized.controller,
                lastSeq = maxOf(cur.lastSeq, resized.seq),
            ))
        }
        if (shouldConverge) {
            scheduleViewportConvergence(resized.session)
        }
    }

    private fun applyClosed(closed: Closed) {
        controllers[closed.session]?.closed()
        synchronized(viewportDebounceJobs) { viewportDebounceJobs.remove(closed.session)?.cancel() }
        synchronized(subscriptionLock) {
            desiredAttachments.remove(closed.session)
            terminalControlStates.remove(closed.session)
        }
        _terminals.update { map ->
            val cur = map[closed.session] ?: TerminalSessionState(sessionId = closed.session)
            map + (closed.session to cur.copy(attached = false, hasCompleteSnapshot = false, closedReason = closed.reason))
        }
    }

    /**
     * Reassembles OSC 52 clipboard chunks per `(session, target)` using strict UTF-8 byte offsets
     * and the desktop 1 MiB cap (`MAX_CLIPBOARD_BYTES`), dropping invalid/out-of-order/oversized writes.
     */
    private fun applyClipboard(push: ClipboardPush) {
        val key = "${push.session}\u0000${push.target}"
        val completed: String? = synchronized(clipboardLock) {
            val existing = clipboardBuffers.remove(key)
            val partial = if (push.offset == 0L) {
                PartialClipboard()
            } else {
                if (existing == null || existing.utf8ByteLen != push.offset) {
                    return@synchronized null
                }
                existing
            }
            val pieceBytes = push.text.toByteArray(Charsets.UTF_8).size.toLong()
            if (partial.utf8ByteLen + pieceBytes > MAX_CLIPBOARD_BYTES) {
                return@synchronized null
            }
            partial.text.append(push.text)
            partial.utf8ByteLen += pieceBytes
            if (push.more) {
                clipboardBuffers[key] = partial
                null
            } else {
                partial.text.toString()
            }
        }
        if (completed != null) {
            _terminals.update { map ->
                val cur = map[push.session] ?: TerminalSessionState(sessionId = push.session)
                map + (push.session to cur.copy(clipboardTarget = push.target, clipboardText = completed))
            }
        }
    }

    private fun appendBoundedChunk(
        existing: List<TerminalChunk>,
        chunk: TerminalChunk,
    ): Pair<List<TerminalChunk>, Int> {
        val list = ArrayList<TerminalChunk>(existing.size + 1)
        list.addAll(existing)
        list.add(chunk)
        var total = list.sumOf { it.bytes.size }
        while (total > maxReplayBytes && list.size > 1) {
            total -= list.removeAt(0).bytes.size
        }
        return list to total
    }

    private fun mergeLatestPageRefresh(
        existing: List<FeedEntry>,
        existingBeforeCursor: String?,
        pageChronological: List<FeedEntry>,
        pageBeforeCursor: String?,
        preRequestIds: Set<String>,
    ): Pair<List<FeedEntry>, String?> {
        if (pageChronological.isEmpty()) return existing to existingBeforeCursor
        val pageIds = pageChronological.mapTo(HashSet()) { it.id }
        val firstOverlap = existing.indexOfFirst { it.id in pageIds }
        val lastOverlap = existing.indexOfLast { it.id in pageIds }
        if (firstOverlap == -1) {
            // Discontinuous gap larger than one page: discard stale pre-request slice so no silent
            // middle gap is created, retain only live entries appended during the RPC, and adopt page.before.
            val appendedDuringRequest = existing.filter { it.id !in preRequestIds }
            return mergeChronological(older = pageChronological, newer = appendedDuringRequest) to pageBeforeCursor
        }
        val prefixOlder = existing.subList(0, firstOverlap)
        val suffixNewer = existing.subList(lastOverlap + 1, existing.size)
        val merged = LinkedHashMap<String, FeedEntry>(prefixOlder.size + pageChronological.size + suffixNewer.size)
        for (entry in prefixOlder) merged[entry.id] = entry
        for (entry in pageChronological) merged[entry.id] = entry
        for (entry in suffixNewer) merged[entry.id] = entry
        val cursor = if (prefixOlder.isNotEmpty()) existingBeforeCursor else pageBeforeCursor
        return merged.values.toList() to cursor
    }

    /**
     * Merges two chronological (oldest-first) slices, preserving older-before-newer ordering while
     * deduplicating by entry id.
     */
    private fun mergeChronological(older: List<FeedEntry>, newer: List<FeedEntry>): List<FeedEntry> {
        val merged = LinkedHashMap<String, FeedEntry>(older.size + newer.size)
        for (entry in older) merged[entry.id] = entry
        for (entry in newer) merged[entry.id] = entry
        return merged.values.toList()
    }

    companion object {
        const val DEFAULT_VIEWPORT_DEBOUNCE_MS: Long = 200L
        private const val IME_RELAYOUT_GRACE_MS = 350L
        const val DEFAULT_MAX_REPLAY_BYTES: Int = 2 * 1024 * 1024
        const val MAX_CLIPBOARD_BYTES: Long = 1L shl 20
    }
}
