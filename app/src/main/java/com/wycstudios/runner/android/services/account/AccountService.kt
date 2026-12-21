package com.wycstudios.runner.android.services.account

import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.models.Account
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.ENROLLMENT_RPC_PATH
import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.HOST_CLIENT_RPC_PATH
import com.wycstudios.runner.android.models.HostInfo
import com.wycstudios.runner.android.models.OriginValidator
import com.wycstudios.runner.android.models.Secret
import com.wycstudios.runner.android.models.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.util.concurrent.TimeUnit

data class HttpJsonResponse(
    val statusCode: Int,
    val body: String,
    val retryAfterSeconds: Long? = null,
) {
    override fun toString(): String =
        "HttpJsonResponse(statusCode=$statusCode, body=[redacted], retryAfterSeconds=$retryAfterSeconds)"
}

interface JsonHttpClient {
    suspend fun postJson(
        url: String,
        bodyJson: String,
        bearerToken: Secret? = null,
    ): Result<HttpJsonResponse>
}

class OkHttpJsonHttpClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build(),
) : JsonHttpClient {
    override suspend fun postJson(
        url: String,
        bodyJson: String,
        bearerToken: Secret?,
    ): Result<HttpJsonResponse> = withContext(Dispatchers.IO) {
        runCatching {
            if (bearerToken != null) {
                val uri = java.net.URI(url)
                val scheme = uri.scheme?.lowercase()
                val host = uri.host?.lowercase()
                val allowedHttp = scheme == "http" && (host == "localhost" || host == "127.0.0.1")
                require(scheme == "https" || allowedHttp) {
                    "Refusing to send Bearer credential over cleartext non-localhost URL."
                }
            }
            val builder = Request.Builder()
                .url(url)
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .header("Accept", "application/json")
                .header("Connect-Protocol-Version", CONNECT_PROTOCOL_VERSION)
            if (bearerToken != null) {
                builder.header("Authorization", "Bearer ${bearerToken.value}")
            }
            client.newCall(builder.build()).execute().use { response ->
                val retryAfter = response.header("Retry-After")?.trim()?.toLongOrNull()
                val source = response.body?.source()
                val body = if (source != null) {
                    val buf = okio.Buffer()
                    var total = 0L
                    while (true) {
                        val read = source.read(buf, 8192L)
                        if (read == -1L) break
                        total += read
                        if (total > MAX_RESPONSE_BYTES) {
                            throw IllegalStateException("Response body exceeded size limit.")
                        }
                    }
                    buf.readUtf8()
                } else {
                    ""
                }
                HttpJsonResponse(statusCode = response.code, body = body, retryAfterSeconds = retryAfter)
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
        }
    }

    companion object {
        const val CONNECT_PROTOCOL_VERSION: String = "1"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_RESPONSE_BYTES: Long = 128L * 1024L
    }
}

@Serializable
data class ClientEnrollmentInfo(
    val name: String,
    val platform: String = "android",
    val osVersion: String,
    val runnerVersion: String = BuildConfig.VERSION_NAME,
) {
    fun normalized(): ClientEnrollmentInfo = copy(
        name = name.trim().ifEmpty { "Android" }.take(64),
        platform = "android",
        osVersion = osVersion.trim().ifEmpty { "Android" }.take(64),
        runnerVersion = runnerVersion.trim().ifEmpty { "0.1.0" }.take(32),
    )
}

@Serializable
data class StartClientEnrollmentRequest(
    val kind: String = ENROLLMENT_KIND_CLIENT,
    val client: ClientEnrollmentInfo,
) {
    companion object {
        const val ENROLLMENT_KIND_CLIENT: String = "ENROLLMENT_KIND_CLIENT"
    }
}

@Serializable
data class StartEnrollmentResponse(
    val deviceCode: String = "",
    val userCode: String = "",
    val verificationUri: String = "",
    val verificationUriComplete: String = "",
    val expiresIn: Int = 600,
    val interval: Int = 5,
) {
    override fun toString(): String =
        "StartEnrollmentResponse(deviceCode=[redacted], userCode=$userCode, expiresIn=$expiresIn, interval=$interval)"
}

@Serializable
enum class EnrollmentState {
    @SerialName("ENROLLMENT_STATE_PENDING")
    Pending,

    @SerialName("ENROLLMENT_STATE_DENIED")
    Denied,

    @SerialName("ENROLLMENT_STATE_EXPIRED")
    Expired,

    @SerialName("ENROLLMENT_STATE_APPROVED")
    Approved,

    @SerialName("ENROLLMENT_STATE_UNSPECIFIED")
    Unspecified,
}

@Serializable
data class PollEnrollmentResponse(
    val state: EnrollmentState = EnrollmentState.Unspecified,
    val hostId: String = "",
    val clientId: String = "",
    val credential: String = "",
    val relayUrl: String = "",
    val account: Account? = null,
    val claimExpiresAt: String? = null,
) {
    override fun toString(): String =
        "PollEnrollmentResponse(state=$state, clientId=$clientId, credential=[redacted], account=$account)"
}

class HubRpcException(
    val code: String,
    override val message: String,
    val statusCode: Int? = null,
    val retryAfterSeconds: Long? = null,
) : Exception(message)

class AccountService(
    private val http: JsonHttpClient,
) {
    @Serializable
    private data class PollRequestWire(val deviceCode: String)

    @Serializable
    private data class RpcErrorWire(val code: String = "unknown", val message: String = "")

    @Serializable
    private data class ListHostsWire(val hosts: List<RelayAccountHostWire> = emptyList())

    @Serializable
    private data class RelayAccountHostWire(
        val id: String = "",
        val name: String = "",
        val info: HostInfo = HostInfo(),
        val fingerprint: String = "",
        val online: Boolean = false,
        val connectedAt: String? = null,
        val lastSeenAt: String? = null,
        @SerialName("self")
        val isSelf: Boolean = false,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun startClientEnrollment(
        origin: String,
        clientInfo: ClientEnrollmentInfo,
    ): Result<StartEnrollmentResponse> {
        val canonical = OriginValidator.canonicalOrigin(origin).getOrElse { return Result.failure(it) }
        val request = StartClientEnrollmentRequest(client = clientInfo.normalized())
        val payload = json.encodeToString(StartClientEnrollmentRequest.serializer(), request)
        val resp = rpcPost(
            url = "$canonical${ENROLLMENT_RPC_PATH}StartEnrollment",
            bodyJson = payload,
            bearerToken = null,
        ).getOrElse { return Result.failure(it) }
        val decoded = try {
            json.decodeFromString(StartEnrollmentResponse.serializer(), resp)
        } catch (err: Exception) {
            return Result.failure(HubRpcException("protocol", "Invalid enrollment response."))
        }
        if (decoded.deviceCode.isBlank() ||
            decoded.userCode.isBlank() ||
            !OriginValidator.sameOrigin(canonical, decoded.verificationUri) ||
            (decoded.verificationUriComplete.isNotBlank() &&
                !OriginValidator.sameOrigin(canonical, decoded.verificationUriComplete))
        ) {
            return Result.failure(HubRpcException("protocol", "Invalid enrollment verification URL."))
        }
        return Result.success(decoded)
    }

    suspend fun pollEnrollment(
        origin: String,
        deviceCode: Secret,
    ): Result<PollEnrollmentResponse> {
        val canonical = OriginValidator.canonicalOrigin(origin).getOrElse { return Result.failure(it) }
        val payload = json.encodeToString(PollRequestWire.serializer(), PollRequestWire(deviceCode.value))
        val resp = rpcPost(
            url = "$canonical${ENROLLMENT_RPC_PATH}PollEnrollment",
            bodyJson = payload,
            bearerToken = null,
        ).getOrElse { return Result.failure(it) }
        val decoded = try {
            json.decodeFromString(PollEnrollmentResponse.serializer(), resp)
        } catch (_: Exception) {
            return Result.failure(HubRpcException("protocol", "Invalid poll response."))
        }
        if (decoded.state == EnrollmentState.Approved && !SecretRedactor.isValidCredential(decoded.credential)) {
            return Result.failure(HubRpcException("protocol", "Invalid client credential returned."))
        }
        return Result.success(decoded)
    }

    suspend fun signOutClient(
        origin: String,
        credential: Secret,
    ): Result<Unit> {
        val canonical = OriginValidator.canonicalOrigin(origin).getOrElse { return Result.failure(it) }
        return rpcPost(
            url = "$canonical${ENROLLMENT_RPC_PATH}SignOutClient",
            bodyJson = "{}",
            bearerToken = credential,
        ).map { }
    }

    suspend fun listAccountHosts(
        origin: String,
        credential: Secret,
    ): Result<List<Computer>> {
        val canonical = OriginValidator.canonicalOrigin(origin).getOrElse { return Result.failure(it) }
        val resp = rpcPost(
            url = "$canonical${HOST_CLIENT_RPC_PATH}ListAccountHosts",
            bodyJson = "{}",
            bearerToken = credential,
        ).getOrElse { return Result.failure(it) }
        val wire = try {
            json.decodeFromString(ListHostsWire.serializer(), resp)
        } catch (_: Exception) {
            return Result.failure(HubRpcException("protocol", "Invalid host directory response."))
        }
        val mapped = ArrayList<Computer>(wire.hosts.size)
        for (host in wire.hosts) {
            if (!Fingerprint.isValid(host.fingerprint) || host.id.toULongOrNull() == null) {
                return Result.failure(HubRpcException("protocol", "Invalid relay computer identity."))
            }
            // Strip client-local fields at the relay list boundary: only pairing links and
            // verified manual edits may populate direct endpoints or local route policies.
            mapped.add(
                Computer(
                    id = host.fingerprint,
                    relayHostId = host.id,
                    name = host.name,
                    info = host.info,
                    fingerprint = host.fingerprint,
                    online = host.online,
                    connectedAt = host.connectedAt,
                    lastSeenAt = host.lastSeenAt,
                    isSelf = host.isSelf,
                    paired = false,
                ),
            )
        }
        return Result.success(selectRelayHosts(mapped))
    }

    private suspend fun rpcPost(
        url: String,
        bodyJson: String,
        bearerToken: Secret?,
    ): Result<String> {
        val httpResp = http.postJson(url, bodyJson, bearerToken).getOrElse { err ->
            if (err is CancellationException) {
                currentCoroutineContext().ensureActive()
                return Result.failure(err)
            }
            return Result.failure(HubRpcException("network", SecretRedactor.redact(err.message ?: "Network error.")))
        }
        if (httpResp.statusCode != 200) {
            val rpcErr = runCatching {
                json.decodeFromString(RpcErrorWire.serializer(), httpResp.body)
            }.getOrDefault(RpcErrorWire())
            val code = when {
                httpResp.statusCode == 401 -> "unauthenticated"
                httpResp.statusCode == 403 -> "permission_denied"
                httpResp.statusCode == 429 -> "resource_exhausted"
                rpcErr.code in KNOWN_RPC_CODES -> rpcErr.code
                else -> "unknown"
            }
            val msg = SecretRedactor.redact(rpcErr.message).ifBlank { "Hub request failed ($code)." }
            return Result.failure(
                HubRpcException(
                    code = code,
                    message = msg,
                    statusCode = httpResp.statusCode,
                    retryAfterSeconds = httpResp.retryAfterSeconds,
                ),
            )
        }
        return Result.success(httpResp.body)
    }

    companion object {
        private val KNOWN_RPC_CODES = setOf(
            "invalid_argument",
            "permission_denied",
            "resource_exhausted",
            "unauthenticated",
            "unavailable",
            "internal",
            "unknown",
        )

        /**
         * Deduplicates re-enrolled relay rows that share a host fingerprint while preserving list order
         * and keeping superseded relay IDs as aliases.
         */
        fun selectRelayHosts(hosts: List<Computer>): List<Computer> {
            val selected = ArrayList<Computer>(hosts.size)
            val positions = LinkedHashMap<String, Int>()
            for (host in hosts) {
                val existingIndex = positions[host.id]
                if (existingIndex == null) {
                    positions[host.id] = selected.size
                    selected.add(host)
                    continue
                }
                val current = selected[existingIndex]
                val winner: Computer
                val loser: Computer
                if (compareHostRank(host, current) > 0) {
                    winner = host.copy(relayHostAliases = current.relayHostAliases)
                    loser = current
                } else {
                    winner = current
                    loser = host
                }
                val loserRelayId = loser.relayHostId
                val updated = if (loserRelayId != null && !winner.matchesRelayId(loserRelayId)) {
                    winner.copy(relayHostAliases = winner.relayHostAliases + loserRelayId)
                } else {
                    winner
                }
                selected[existingIndex] = updated
            }
            return selected
        }

        private fun compareHostRank(a: Computer, b: Computer): Int {
            if (a.isSelf != b.isSelf) return if (a.isSelf) 1 else -1
            if (a.online != b.online) return if (a.online) 1 else -1
            val timeA = latestTimestamp(a)
            val timeB = latestTimestamp(b)
            if (timeA != timeB) {
                return when {
                    timeA == null -> -1
                    timeB == null -> 1
                    else -> timeA.compareTo(timeB)
                }
            }
            val idA = a.relayHostId?.toULongOrNull() ?: 0uL
            val idB = b.relayHostId?.toULongOrNull() ?: 0uL
            return idA.compareTo(idB)
        }

        private fun latestTimestamp(host: Computer): Instant? =
            listOfNotNull(host.connectedAt, host.lastSeenAt)
                .mapNotNull { runCatching { Instant.parse(it) }.getOrNull() }
                .maxOrNull()
    }
}
