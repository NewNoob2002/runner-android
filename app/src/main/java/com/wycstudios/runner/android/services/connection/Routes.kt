package com.wycstudios.runner.android.services.connection

import com.wycstudios.runner.android.models.DirectEndpoint
import com.wycstudios.runner.android.models.DirectProbeFailureKind
import com.wycstudios.runner.android.models.OriginValidator
import com.wycstudios.runner.android.models.RELAY_CLIENT_SUBPROTOCOL
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.models.Secret
import com.wycstudios.runner.android.models.SecretRedactor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed class TransportFrame {
    data class Binary(val bytes: ByteArray) : TransportFrame() {
        override fun toString(): String = "TransportFrame.Binary(${bytes.size} bytes)"
    }

    data class Closed(val code: Int, val reason: String) : TransportFrame()

    data class Failure(val cause: Throwable) : TransportFrame()
}

interface WebSocketConnection {
    val incoming: ReceiveChannel<TransportFrame>
    suspend fun send(bytes: ByteArray): Boolean
    fun close(code: Int = 1000, reason: String = "")
    fun cancel()
}

data class WebSocketDialRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val subprotocol: String? = null,
    val connectTimeoutMs: Long = 10_000L,
) {
    override fun toString(): String =
        "WebSocketDialRequest(url=$url, subprotocol=$subprotocol, headerCount=${headers.size})"
}

sealed class WebSocketDialResult {
    data class Connected(
        val connection: WebSocketConnection,
        val negotiatedSubprotocol: String? = null,
    ) : WebSocketDialResult()

    data class HttpRefused(
        val statusCode: Int,
        val retryAfterSeconds: Long? = null,
    ) : WebSocketDialResult()

    data class Failed(
        val cause: Throwable,
        val kind: DirectProbeFailureKind,
    ) : WebSocketDialResult()
}

interface WebSocketDialer {
    suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult
}

class OkHttpWebSocketDialer(
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .pingInterval(15, TimeUnit.SECONDS)
        .build(),
) : WebSocketDialer {
    override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult {
        val hasAuthHeader = request.headers.keys.any { it.equals("Authorization", ignoreCase = true) }
        if (hasAuthHeader) {
            val uri = runCatching { java.net.URI(request.url) }.getOrNull()
            val scheme = uri?.scheme?.lowercase()
            val host = uri?.host?.lowercase()
            val allowedCleartext = scheme == "ws" && (host == "localhost" || host == "127.0.0.1")
            if (scheme != "wss" && !allowedCleartext) {
                return WebSocketDialResult.Failed(
                    IllegalArgumentException("Refusing to send Authorization header over cleartext non-localhost WebSocket."),
                    DirectProbeFailureKind.Unreachable,
                )
            }
        }
        val client = baseClient.newBuilder()
            .connectTimeout(request.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val reqBuilder = Request.Builder().url(request.url)
        for ((name, value) in request.headers) {
            reqBuilder.header(name, value)
        }
        if (request.subprotocol != null) {
            reqBuilder.header("Sec-WebSocket-Protocol", request.subprotocol)
        }
        val opened = CompletableDeferred<WebSocketDialResult>()
        val incoming = Channel<TransportFrame>(capacity = Channel.UNLIMITED)

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val negotiated = response.header("Sec-WebSocket-Protocol")
                if (request.subprotocol != null && negotiated != request.subprotocol) {
                    webSocket.close(1002, "Unexpected subprotocol")
                    incoming.close()
                    opened.complete(
                        WebSocketDialResult.Failed(
                            IllegalStateException("Unexpected WebSocket subprotocol: $negotiated"),
                            DirectProbeFailureKind.Unreachable,
                        ),
                    )
                    return
                }
                opened.complete(
                    WebSocketDialResult.Connected(
                        connection = OkHttpWebSocketConnection(webSocket, incoming),
                        negotiatedSubprotocol = negotiated,
                    ),
                )
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                incoming.trySend(TransportFrame.Binary(bytes.toByteArray()))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                incoming.trySend(TransportFrame.Closed(code, reason))
                webSocket.close(code, reason)
                incoming.close()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                incoming.trySend(TransportFrame.Closed(code, reason))
                incoming.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!opened.isCompleted) {
                    if (response != null) {
                        val retryAfter = response.header("Retry-After")?.trim()?.toLongOrNull()
                        opened.complete(WebSocketDialResult.HttpRefused(response.code, retryAfter))
                    } else {
                        opened.complete(WebSocketDialResult.Failed(t, classifyThrowable(t)))
                    }
                } else {
                    incoming.trySend(TransportFrame.Failure(t))
                }
                incoming.close()
            }
        }

        val ws = client.newWebSocket(reqBuilder.build(), listener)
        return try {
            opened.await()
        } catch (err: Throwable) {
            ws.cancel()
            incoming.close()
            throw err
        }
    }

    private class OkHttpWebSocketConnection(
        private val ws: WebSocket,
        override val incoming: ReceiveChannel<TransportFrame>,
    ) : WebSocketConnection {
        override suspend fun send(bytes: ByteArray): Boolean = ws.send(bytes.toByteString())
        override fun close(code: Int, reason: String) {
            ws.close(code, reason)
        }
        override fun cancel() {
            ws.cancel()
        }
    }

    companion object {
        fun classifyThrowable(t: Throwable): DirectProbeFailureKind = when (t) {
            is SocketTimeoutException -> DirectProbeFailureKind.TimedOut
            is ConnectException -> DirectProbeFailureKind.ConnectionRefused
            else -> DirectProbeFailureKind.Unreachable
        }
    }
}

sealed class RouteDialFailure(
    val message: String,
    val retryable: Boolean,
) {
    data class DirectFailure(
        val kind: DirectProbeFailureKind,
        val detail: String,
    ) : RouteDialFailure(detail, retryable = kind != DirectProbeFailureKind.HostMismatch)

    data class RelayHttpRefused(
        val statusCode: Int,
        val retryAfterSeconds: Long?,
        val code: String,
    ) : RouteDialFailure(
        message = "Remote route refused: $code (HTTP $statusCode).",
        retryable = statusCode != 400 && statusCode != 401 && statusCode != 403,
    )

    data class RelayClosed(
        val closeCode: RelayCloseCode,
    ) : RouteDialFailure(
        message = "Remote route closed: ${closeCode.reason} (${closeCode.code}).",
        retryable = closeCode.retryable,
    )
}

enum class RelayCloseCode(
    val code: Int,
    val reason: String,
    val retryable: Boolean,
) {
    Unauthenticated(4401, "unauthenticated", retryable = false),
    NotFound(4404, "notFound", retryable = false),
    Offline(4409, "offline", retryable = true),
    UnsupportedVersion(4426, "channelsUnsupported", retryable = false),
    ChannelLimit(4429, "tooManyChannels", retryable = true),
    TransportDrop(1006, "routeClosed", retryable = true),
    Normal(1000, "closed", retryable = false),
    Other(-1, "routeClosed", retryable = true);

    companion object {
        fun fromCode(code: Int): RelayCloseCode = when (code) {
            4401 -> Unauthenticated
            4404 -> NotFound
            4409 -> Offline
            4426 -> UnsupportedVersion
            4429 -> ChannelLimit
            1006 -> TransportDrop
            1000 -> Normal
            else -> Other
        }
    }
}

sealed class RouteDialResult {
    data class Connected(
        val routeKind: RouteKind,
        val connection: WebSocketConnection,
    ) : RouteDialResult()

    data class Failed(
        val routeKind: RouteKind,
        val failure: RouteDialFailure,
    ) : RouteDialResult()
}

object DirectRoute {
    fun buildRequest(
        endpoint: DirectEndpoint,
        connectTimeoutMs: Long = 10_000L,
    ): WebSocketDialRequest = WebSocketDialRequest(
        url = endpoint.websocketUrl(),
        connectTimeoutMs = connectTimeoutMs,
    )

    suspend fun dial(
        dialer: WebSocketDialer,
        routeKind: RouteKind,
        endpoint: DirectEndpoint,
        connectTimeoutMs: Long = 10_000L,
    ): RouteDialResult {
        require(routeKind != RouteKind.Relay) { "DirectRoute only supports LAN and Tailscale." }
        return when (val result = dialer.connect(buildRequest(endpoint, connectTimeoutMs))) {
            is WebSocketDialResult.Connected -> RouteDialResult.Connected(routeKind, result.connection)
            is WebSocketDialResult.HttpRefused -> RouteDialResult.Failed(
                routeKind,
                RouteDialFailure.DirectFailure(
                    DirectProbeFailureKind.Unreachable,
                    "Direct route refused (HTTP ${result.statusCode}).",
                ),
            )
            is WebSocketDialResult.Failed -> RouteDialResult.Failed(
                routeKind,
                RouteDialFailure.DirectFailure(
                    result.kind,
                    result.cause.message ?: "Direct route unreachable.",
                ),
            )
        }
    }
}

object RelayRoute {
    fun buildUrl(origin: String, relayHostId: String): Result<String> {
        val canonical = OriginValidator.canonicalOrigin(origin).getOrElse { return Result.failure(it) }
        val wsOrigin = when {
            canonical.startsWith("https://") -> "wss://" + canonical.removePrefix("https://")
            canonical.startsWith("http://") -> "ws://" + canonical.removePrefix("http://")
            else -> return Result.failure(IllegalArgumentException("Unsupported relay origin: $origin"))
        }
        val encodedHost = URLEncoder.encode(relayHostId, Charsets.UTF_8.name())
        return Result.success("$wsOrigin/relay/client?host=$encodedHost")
    }

    fun buildRequest(
        origin: String,
        relayHostId: String,
        credential: Secret,
        connectTimeoutMs: Long = 10_000L,
    ): Result<WebSocketDialRequest> {
        val url = buildUrl(origin, relayHostId).getOrElse { return Result.failure(it) }
        return Result.success(
            WebSocketDialRequest(
                url = url,
                headers = mapOf("Authorization" to "Bearer ${credential.value}"),
                subprotocol = RELAY_CLIENT_SUBPROTOCOL,
                connectTimeoutMs = connectTimeoutMs,
            ),
        )
    }

    fun classifyHttpRefusal(statusCode: Int, retryAfterSeconds: Long?): RouteDialFailure.RelayHttpRefused {
        val code = when (statusCode) {
            400 -> "unsupported_protocol"
            401 -> "unauthenticated"
            403 -> "permission_denied"
            404 -> "not_found"
            429 -> "rate_limited"
            else -> "unavailable"
        }
        val effectiveRetryAfter = if (statusCode == 429) retryAfterSeconds ?: 60L else retryAfterSeconds
        return RouteDialFailure.RelayHttpRefused(
            statusCode = statusCode,
            retryAfterSeconds = effectiveRetryAfter,
            code = code,
        )
    }

    suspend fun dial(
        dialer: WebSocketDialer,
        origin: String,
        relayHostId: String,
        credential: Secret,
        connectTimeoutMs: Long = 10_000L,
    ): RouteDialResult {
        val request = buildRequest(origin, relayHostId, credential, connectTimeoutMs).getOrElse { err ->
            return RouteDialResult.Failed(
                RouteKind.Relay,
                RouteDialFailure.DirectFailure(
                    DirectProbeFailureKind.Unreachable,
                    SecretRedactor.redact(err.message ?: "Invalid relay configuration."),
                ),
            )
        }
        return when (val result = dialer.connect(request)) {
            is WebSocketDialResult.Connected -> {
                if (result.negotiatedSubprotocol != null &&
                    result.negotiatedSubprotocol != RELAY_CLIENT_SUBPROTOCOL
                ) {
                    result.connection.close(1002, "Unexpected subprotocol")
                    RouteDialResult.Failed(
                        RouteKind.Relay,
                        RouteDialFailure.DirectFailure(
                            DirectProbeFailureKind.Unreachable,
                            "Relay did not negotiate $RELAY_CLIENT_SUBPROTOCOL.",
                        ),
                    )
                } else {
                    RouteDialResult.Connected(RouteKind.Relay, result.connection)
                }
            }
            is WebSocketDialResult.HttpRefused -> RouteDialResult.Failed(
                RouteKind.Relay,
                classifyHttpRefusal(result.statusCode, result.retryAfterSeconds),
            )
            is WebSocketDialResult.Failed -> RouteDialResult.Failed(
                RouteKind.Relay,
                RouteDialFailure.DirectFailure(
                    result.kind,
                    SecretRedactor.redact(result.cause.message ?: "Relay unreachable."),
                ),
            )
        }
    }
}
