package com.wycstudios.runner.android.terminal

import com.wycstudios.runner.android.models.companion.ControlMode
import com.wycstudios.runner.android.models.companion.Controller
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.stores.HostStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class TerminalController(
    private val store: HostStore,
    val session: String,
    private val scope: CoroutineScope,
) {
    val engine = TerminalEngine()
    val error = MutableStateFlow<String?>(null)
    val revision = MutableStateFlow(0L)
    private val input = Mutex()
    private var grid: Grid? = null
    @Volatile private var requested = false
    @Volatile private var disposed = false

    val interactive: Boolean
        get() {
            val state = store.terminals.value[session] ?: return false
            return !disposed && state.attached && !state.snapshotInProgress &&
                state.controller == Controller.You && state.closedReason == null &&
                store.connectionState.value is HostConnectionState.Connected
        }

    fun viewport(next: Grid) {
        if (disposed || next == grid) return
        grid = next
        if (requested) store.scheduleViewportResize(session, next.cols, next.rows, next.cellWidth, next.cellHeight)
    }

    fun attach() {
        val size = grid ?: return
        if (disposed || requested || store.connectionState.value !is HostConnectionState.Connected) return
        requested = true
        error.value = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            store.attachTerminal(
                sessionId = session,
                cols = size.cols,
                rows = size.rows,
                cellWidth = size.cellWidth,
                cellHeight = size.cellHeight,
                control = ControlMode.Take,
            )
                .onFailure {
                    requested = false
                    error.value = it.message
                }
                .onSuccess { store.markViewed(session) }
        }
    }

    internal fun onAttachmentRestored() {
        if (disposed) return
        requested = true
        error.value = null
    }

    fun closed() {
        requested = false
    }

    suspend fun takeControl(): Result<Unit> {
        val size = grid ?: return Result.failure(IllegalStateException("Waiting for terminal size"))
        return store.takeControl(session, size.cols, size.rows, size.cellWidth, size.cellHeight)
    }

    suspend fun resume(): Result<Unit> {
        val result = store.resumeSession(session, grid?.cols ?: 80, grid?.rows ?: 24)
        if (result.isSuccess) {
            requested = false
            attach()
        }
        return result
    }

    fun send(bytes: ByteArray, draft: String? = null) {
        if (bytes.isEmpty() || !interactive) return
        engine.scroll(0)
        revision.update { it + 1 }
        // Enter must not overtake a multiframe paste, even on a high-latency route.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            input.withLock {
                if (!interactive) return@withLock
                store.sendTerminalInput(session, bytes)
                    .onFailure { error.value = it.message }
                    .onSuccess {
                        if (draft != null && store.terminals.value[session]?.draftText == draft) store.clearDraft(session)
                    }
            }
        }
    }

    fun dispose() {
        disposed = true
        if (requested) scope.launch(start = CoroutineStart.UNDISPATCHED) { store.detachTerminal(session) }
        engine.close()
    }
}
