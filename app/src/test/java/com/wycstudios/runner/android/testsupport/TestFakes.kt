package com.wycstudios.runner.android.testsupport

import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.companion.ClientMessage
import com.wycstudios.runner.android.models.companion.CompanionJson
import com.wycstudios.runner.android.models.companion.HostMessage
import com.wycstudios.runner.android.models.companion.Pong
import com.wycstudios.runner.android.models.companion.ResultMessage
import com.wycstudios.runner.android.models.companion.Welcome
import com.wycstudios.runner.android.services.channel.ChannelException
import com.wycstudios.runner.android.services.channel.ChannelFraming
import com.wycstudios.runner.android.services.channel.ChannelReject
import com.wycstudios.runner.android.services.channel.FrameKind
import com.wycstudios.runner.android.services.channel.HostConnect
import com.wycstudios.runner.android.services.channel.HostPair
import com.wycstudios.runner.android.services.channel.NoiseKeys
import com.wycstudios.runner.android.services.channel.PairMode
import com.wycstudios.runner.android.services.channel.Records
import com.wycstudios.runner.android.services.channel.X25519KeyPair
import com.wycstudios.runner.android.services.connection.TransportFrame
import com.wycstudios.runner.android.services.connection.WebSocketConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.JsonNull
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-memory bidirectional WebSocket pair for pure-JVM offline tests.
 */
class FakeWebSocketPair {
    private val clientToServer = Channel<TransportFrame>(Channel.UNLIMITED)
    private val serverToClient = Channel<TransportFrame>(Channel.UNLIMITED)
    val closed = AtomicBoolean(false)

    val client: WebSocketConnection = object : WebSocketConnection {
        override val incoming: ReceiveChannel<TransportFrame> = serverToClient
        override suspend fun send(bytes: ByteArray): Boolean {
            if (closed.get()) return false
            return clientToServer.trySend(TransportFrame.Binary(bytes.copyOf())).isSuccess
        }

        override fun close(code: Int, reason: String) {
            if (closed.compareAndSet(false, true)) {
                clientToServer.trySend(TransportFrame.Closed(code, reason))
                clientToServer.close()
                serverToClient.trySend(TransportFrame.Closed(code, reason))
                serverToClient.close()
            }
        }

        override fun cancel() {
            close(1006, "cancelled")
        }
    }

    val server: WebSocketConnection = object : WebSocketConnection {
        override val incoming: ReceiveChannel<TransportFrame> = clientToServer
        override suspend fun send(bytes: ByteArray): Boolean {
            if (closed.get()) return false
            return serverToClient.trySend(TransportFrame.Binary(bytes.copyOf())).isSuccess
        }

        override fun close(code: Int, reason: String) {
            if (closed.compareAndSet(false, true)) {
                serverToClient.trySend(TransportFrame.Closed(code, reason))
                serverToClient.close()
                clientToServer.trySend(TransportFrame.Closed(code, reason))
                clientToServer.close()
            }
        }

        override fun cancel() {
            close(1006, "cancelled")
        }
    }
}

/**
 * Real-crypto in-memory host simulator backed by [HostPair], [HostConnect], and [Records].
 */
class FakeRunnerHost(
    val hostKeyPair: X25519KeyPair = X25519KeyPair.generate(),
    val welcome: Welcome = Welcome(
        version = 1,
        name = "Studio",
        runnerVersion = "0.22.0",
        platform = "macos",
        features = listOf("answer", "post", "ping", "terminalResume"),
    ),
    var pairingSecret: String? = null,
    var pairingPin: String? = null,
    val allowedClientKeys: MutableSet<String> = mutableSetOf(),
    var rejectAllConnectsWith: ChannelReject? = null,
    var onClientMessage: suspend (ClientMessage, suspend (HostMessage) -> Unit) -> Unit = { msg, reply ->
        when (msg) {
            is ClientMessage.Ping -> reply(HostMessage.PongMessage(Pong(msg.request.id)))
            is ClientMessage.Viewport -> reply(HostMessage.Result(ResultMessage(msg.request.id, JsonNull)))
            is ClientMessage.Attach -> reply(
                HostMessage.Result(
                    ResultMessage(msg.request.id, CompanionJson.parseToJsonElement("""{"resumed":false}""")),
                ),
            )
            else -> msg.requestId()?.let { id ->
                reply(HostMessage.Result(ResultMessage(id, JsonNull)))
            }
        }
    },
) {
    val fingerprint: String = Fingerprint.derive(hostKeyPair.publicKeyCopy())
    val receivedClientMessages = CopyOnWriteArrayList<ClientMessage>()
    val activeServerSessions = CopyOnWriteArrayList<ActiveHostSession>()

    class ActiveHostSession(
        private val conn: WebSocketConnection,
        private val outbound: Channel<HostMessage>,
    ) {
        suspend fun sendMessage(msg: HostMessage) {
            outbound.trySend(msg)
        }

        fun closeWithCode(code: Int, reason: String = "") {
            conn.close(code, reason)
        }
    }

    fun acceptConnection(scope: CoroutineScope): WebSocketConnection {
        val pair = FakeWebSocketPair()
        scope.launch {
            runServer(pair.server)
        }
        return pair.client
    }

    private suspend fun runServer(conn: WebSocketConnection) {
        val first = conn.incoming.receiveCatching().getOrNull() as? TransportFrame.Binary ?: return
        val kind = first.bytes.firstOrNull()?.let { FrameKind.fromByte(it) } ?: run {
            conn.send(ChannelReject.BadHandshake.frame())
            return
        }
        val noiseKeys = NoiseKeys(hostKeyPair.privateKeyCopy())
        val transport = try {
            when (kind) {
                FrameKind.Pair, FrameKind.PairLink -> {
                    val mode = if (kind == FrameKind.Pair) PairMode.Pin else PairMode.Link
                    val secret = if (mode == PairMode.Pin) pairingPin else pairingSecret
                    if (secret == null) {
                        conn.send(ChannelReject.NoPin.frame())
                        conn.close(1000, "")
                        return
                    }
                    val (hostPair, reply) = HostPair.start(noiseKeys, mode, secret, first.bytes)
                    conn.send(reply)
                    val finishFrame = conn.incoming.receiveCatching().getOrNull() as? TransportFrame.Binary ?: return
                    val (t, identity) = hostPair.finish(finishFrame.bytes)
                    allowedClientKeys.add(Fingerprint.encodeKey(identity.publicKey))
                    t
                }
                FrameKind.Connect -> {
                    rejectAllConnectsWith?.let { reject ->
                        conn.send(reject.frame())
                        conn.close(1000, "")
                        return
                    }
                    val res = HostConnect.accept(noiseKeys, first.bytes) { pub ->
                        allowedClientKeys.isEmpty() || Fingerprint.encodeKey(pub) in allowedClientKeys
                    }
                    conn.send(res.acceptFrame)
                    res.transport
                }
                else -> {
                    conn.send(ChannelReject.BadHandshake.frame())
                    conn.close(1000, "")
                    return
                }
            }
        } catch (err: ChannelException) {
            conn.send(err.reject.frame())
            conn.close(1000, "")
            return
        }

        val records = Records(transport)
        val outbound = Channel<HostMessage>(Channel.UNLIMITED)
        val pendingOutbound = ArrayDeque<ByteArray>()
        val session = ActiveHostSession(conn, outbound)
        activeServerSessions.add(session)

        suspend fun flushOutgoing() {
            while (true) {
                if (!records.sending && pendingOutbound.isNotEmpty()) {
                    records.queue(pendingOutbound.removeFirst())
                }
                val out = records.nextFrame() ?: break
                if (!conn.send(out)) break
            }
        }

        try {
            var running = true
            while (running) {
                select<Unit> {
                    outbound.onReceive { msg ->
                        pendingOutbound.addLast(HostMessage.encodeToBytes(msg))
                        flushOutgoing()
                    }
                    conn.incoming.onReceiveCatching { received ->
                        val frame = received.getOrNull()
                        if (frame !is TransportFrame.Binary) {
                            running = false
                        } else {
                            val payload = try {
                                records.receive(frame.bytes)
                            } catch (_: Throwable) {
                                running = false
                                null
                            }
                            if (running) {
                                flushOutgoing()
                                if (payload != null) {
                                    records.handled()
                                    flushOutgoing()
                                    val clientMsg = ClientMessage.decode(payload).getOrNull()
                                    if (clientMsg != null) {
                                        receivedClientMessages.add(clientMsg)
                                        if (clientMsg is ClientMessage.HelloMessage) {
                                            pendingOutbound.addLast(HostMessage.encodeToBytes(HostMessage.WelcomeMessage(welcome)))
                                            flushOutgoing()
                                        } else {
                                            onClientMessage(clientMsg) { reply ->
                                                pendingOutbound.addLast(HostMessage.encodeToBytes(reply))
                                                flushOutgoing()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            outbound.close()
            activeServerSessions.remove(session)
        }
    }
}
