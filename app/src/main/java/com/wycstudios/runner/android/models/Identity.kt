package com.wycstudios.runner.android.models

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

const val DEFAULT_ORIGIN: String = "https://runner.yeelinks.com.cn"
const val DEFAULT_DIRECT_PORT: Int = 41920
const val RELAY_CLIENT_SUBPROTOCOL: String = "runner-client.v1"
const val DIRECT_CHANNEL_PATH: String = "/runner/v1/channel"
const val ENROLLMENT_RPC_PATH: String = "/api/runner_server.v1.HostEnrollmentService/"
const val HOST_CLIENT_RPC_PATH: String = "/api/runner_server.v1.HostClientService/"
const val OUTGOING_TURNED_OFF_ERROR: String =
    "Outgoing connections to this computer are turned off. Turn on a route in Computers settings to reconnect."

/**
 * Wraps sensitive credentials or pairing secrets so accidental string interpolation never leaks them.
 */
@Serializable
data class Secret(val value: String) {
    override fun toString(): String = "[redacted]"
}

object Fingerprint {
    fun derive(publicKey: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKey)
        val sb = StringBuilder(24)
        for (i in 0 until 10 step 2) {
            if (i > 0) sb.append(' ')
            sb.append(String.format("%02x%02x", digest[i].toInt() and 0xff, digest[i + 1].toInt() and 0xff))
        }
        return sb.toString()
    }

    fun isValid(value: String): Boolean {
        if (value.length != 24) return false
        for (i in value.indices) {
            val ch = value[i]
            if (i % 5 == 4) {
                if (ch != ' ') return false
            } else if (!isLowerHex(ch)) {
                return false
            }
        }
        return true
    }

    fun compact(value: String): String? {
        if (!isValid(value)) return null
        return buildString(20) {
            for (ch in value) {
                if (ch != ' ') append(ch)
            }
        }
    }

    fun expand(hex: String): String? {
        if (hex.length != 20 || !hex.all(::isLowerHex)) return null
        return buildString(24) {
            for (i in 0 until 20 step 4) {
                if (i > 0) append(' ')
                append(hex, i, i + 4)
            }
        }
    }

    fun encodeKey(publicKey: ByteArray): String = Base64.getEncoder().encodeToString(publicKey)

    fun decodeKey(encoded: String): ByteArray? = try {
        val decoded = Base64.getDecoder().decode(encoded)
        if (decoded.size == 32 && Base64.getEncoder().encodeToString(decoded) == encoded) decoded else null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun isLowerHex(ch: Char): Boolean = (ch in '0'..'9') || (ch in 'a'..'f')
}

object SecretRedactor {
    private const val PAIRING_PREFIX = "runner://pair?"
    private const val CLIENT_CREDENTIAL_PREFIX = "rcc_"
    private const val HOST_CREDENTIAL_PREFIX = "rhc_"
    private val CREDENTIAL_PREFIXES = listOf(CLIENT_CREDENTIAL_PREFIX, HOST_CREDENTIAL_PREFIX)
    private const val CREDENTIAL_TOKEN_LENGTH = 43

    fun isValidCredential(value: String): Boolean =
        CREDENTIAL_PREFIXES.any { hasValidCredentialBody(value, it) }

    fun isValidClientCredential(value: String): Boolean =
        hasValidCredentialBody(value, CLIENT_CREDENTIAL_PREFIX)

    private fun hasValidCredentialBody(value: String, prefix: String): Boolean {
        if (!value.startsWith(prefix)) return false
        val token = value.substring(prefix.length)
        return token.length == CREDENTIAL_TOKEN_LENGTH && token.all(::isCredentialTokenChar)
    }

    private fun isCredentialTokenChar(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '-'

    fun redact(value: String): String {
        val afterPairing = redactPairingSecrets(value)
        return buildString(afterPairing.length) {
            var idx = 0
            while (idx < afterPairing.length) {
                val match = afterPairing.findAnyOf(CREDENTIAL_PREFIXES, startIndex = idx)
                if (match == null) {
                    append(afterPairing, idx, afterPairing.length)
                    break
                }
                val (at, prefix) = match
                append(afterPairing, idx, at)
                append("[redacted]")
                var end = at + prefix.length
                while (end < afterPairing.length && isCredentialTokenChar(afterPairing[end])) {
                    end++
                }
                idx = end
            }
        }
    }

    private fun redactPairingSecrets(value: String): String = buildString(value.length) {
        var idx = 0
        while (idx < value.length) {
            val uriStart = findPairingPrefix(value, idx)
            if (uriStart < 0) {
                append(value, idx, value.length)
                break
            }
            append(value, idx, uriStart)
            var uriEnd = uriStart
            while (uriEnd < value.length) {
                val ch = value[uriEnd]
                if (ch.isWhitespace() || ch == '"' || ch == '\'' || ch == ')' || ch == ']' || ch == '>') {
                    break
                }
                uriEnd++
            }
            val uri = value.substring(uriStart, uriEnd)
            val prefix = uri.substring(0, PAIRING_PREFIX.length)
            val queryAndFrag = uri.substring(PAIRING_PREFIX.length)
            val hashIdx = queryAndFrag.indexOf('#')
            val query = if (hashIdx >= 0) queryAndFrag.substring(0, hashIdx) else queryAndFrag
            val frag = if (hashIdx >= 0) queryAndFrag.substring(hashIdx) else ""
            append(prefix)
            query.split('&').forEachIndexed { segIndex, segment ->
                if (segIndex > 0) append('&')
                val eqIdx = segment.indexOf('=')
                if (eqIdx >= 0 && paramKeyIsK(segment.substring(0, eqIdx))) {
                    append(segment, 0, eqIdx)
                    append("=[redacted]")
                } else {
                    append(segment)
                }
            }
            append(frag)
            idx = uriEnd
        }
    }

    private fun findPairingPrefix(value: String, startIndex: Int): Int {
        val maxStart = value.length - PAIRING_PREFIX.length
        for (i in startIndex..maxStart) {
            if (value.regionMatches(i, PAIRING_PREFIX, 0, PAIRING_PREFIX.length, ignoreCase = true)) {
                return i
            }
        }
        return -1
    }

    private fun paramKeyIsK(rawKey: String): Boolean {
        val bytes = rawKey.toByteArray(Charsets.UTF_8)
        val out = ByteArray(bytes.size)
        var outLen = 0
        var i = 0
        while (i < bytes.size) {
            if (bytes[i] == '%'.code.toByte() && i + 2 < bytes.size) {
                val hi = hexDigit(bytes[i + 1])
                val lo = hexDigit(bytes[i + 2])
                if (hi >= 0 && lo >= 0) {
                    out[outLen++] = ((hi shl 4) or lo).toByte()
                    i += 3
                    continue
                }
            }
            out[outLen++] = bytes[i]
            i++
        }
        return outLen == 1 && out[0] == 'k'.code.toByte()
    }

    private fun hexDigit(b: Byte): Int = when (val c = b.toInt().toChar()) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}

object PinValidator {
    private val WEAK_PINS = setOf(
        "121212", "123123", "112233", "123321", "111222", "000111",
        "159753", "147258", "789456", "696969", "101010", "112358",
    )

    fun isValidFormat(pin: String): Boolean =
        pin.length == 6 && pin.all { it in '0'..'9' }

    fun isWeak(pin: String): Boolean {
        if (!isValidFormat(pin)) return false
        val digits = pin.map { it - '0' }
        val allSame = digits.all { it == digits[0] }
        val ascending = (0 until 5).all { digits[it + 1] == (digits[it] + 1) % 10 }
        val descending = (0 until 5).all { digits[it + 1] == (digits[it] + 9) % 10 }
        return allSame || ascending || descending || pin in WEAK_PINS
    }
}

object OriginValidator {
    fun canonicalOrigin(raw: String): Result<String> {
        if (raw.isEmpty() || raw.any { it.code < 0x20 || it.code == 0x7f || it.isWhitespace() }) {
            return Result.failure(IllegalArgumentException("Enter a valid service origin."))
        }
        val uri = try {
            URI(raw)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("Enter a valid service origin."))
        }
        val scheme = uri.scheme?.lowercase()
            ?: return Result.failure(IllegalArgumentException("Enter a valid service origin."))
        val host = uri.host?.lowercase()
            ?: return Result.failure(IllegalArgumentException("Enter a valid service origin."))
        val rawPath = uri.rawPath ?: ""
        if (uri.rawUserInfo != null ||
            (rawPath.isNotEmpty() && rawPath != "/") ||
            uri.rawQuery != null ||
            uri.rawFragment != null
        ) {
            return Result.failure(
                IllegalArgumentException("Service origin must have no path, user info, query or fragment."),
            )
        }
        val allowedHttp = scheme == "http" && (host == "localhost" || host == "127.0.0.1")
        if (scheme != "https" && !allowedHttp) {
            return Result.failure(
                IllegalArgumentException("Service origin must use HTTPS; explicit HTTP localhost is allowed."),
            )
        }
        val defaultPort = if (scheme == "https") 443 else 80
        val port = uri.port
        if (port == 0 || port > 65535) {
            return Result.failure(IllegalArgumentException("Enter a valid service origin."))
        }
        val portSuffix = if (port > 0 && port != defaultPort) ":$port" else ""
        return Result.success("$scheme://$host$portSuffix")
    }

    fun sameOrigin(origin: String, link: String): Boolean {
        val base = try {
            URI(origin)
        } catch (_: Exception) {
            return false
        }
        val target = try {
            URI(link)
        } catch (_: Exception) {
            return false
        }
        val baseScheme = base.scheme?.lowercase() ?: return false
        val targetScheme = target.scheme?.lowercase() ?: return false
        val baseHost = base.host?.lowercase() ?: return false
        val targetHost = target.host?.lowercase() ?: return false
        if (target.rawUserInfo != null) return false
        val basePort = effectivePort(baseScheme, base.port) ?: return false
        val targetPort = effectivePort(targetScheme, target.port) ?: return false
        return baseScheme == targetScheme && baseHost == targetHost && basePort == targetPort
    }

    private fun effectivePort(scheme: String, port: Int): Int? = when {
        port > 0 -> port
        scheme == "https" || scheme == "wss" -> 443
        scheme == "http" || scheme == "ws" -> 80
        else -> null
    }
}

@Serializable
enum class RouteKind {
    @SerialName("lan")
    Lan,

    @SerialName("tailscale")
    Tailscale,

    @SerialName("relay")
    Relay;

    val wireName: String
        get() = when (this) {
            Lan -> "lan"
            Tailscale -> "tailscale"
            Relay -> "relay"
        }

    companion object {
        val ALL: List<RouteKind> = listOf(Lan, Tailscale, Relay)

        fun defaultPriority(): List<RouteKind> = ALL

        fun normalizePriority(order: List<RouteKind>): List<RouteKind> {
            val out = ArrayList<RouteKind>(ALL.size)
            for (route in order) {
                if (route !in out) out.add(route)
            }
            for (route in ALL) {
                if (route !in out) out.add(route)
            }
            return out
        }
    }
}

@Serializable
data class DirectEndpoint(
    val address: String,
    val port: Int,
) {
    fun formatHostPort(): String =
        if (address.contains(':') && !address.startsWith('[')) "[$address]:$port" else "$address:$port"

    fun websocketUrl(): String = "ws://${formatHostPort()}$DIRECT_CHANNEL_PATH"

    companion object {
        fun normalizeHost(raw: String): Result<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() ||
                trimmed.contains("://") ||
                trimmed.any { it.isWhitespace() || it.isISOControl() || it == '/' || it == '?' || it == '#' }
            ) {
                return Result.failure(IllegalArgumentException("Enter a valid IP address or hostname."))
            }
            if (trimmed.startsWith('[') && trimmed.endsWith(']')) {
                val inner = trimmed.substring(1, trimmed.length - 1)
                val normalized = IpLiteralParser.normalizeIpv6(inner)
                    ?: return Result.failure(IllegalArgumentException("Enter a valid IP address or hostname."))
                return Result.success(normalized)
            }
            IpLiteralParser.normalizeIp(trimmed)?.let { return Result.success(it) }
            val normalized = trimmed.trimEnd('.')
            if (normalized.isEmpty() ||
                normalized.length > 253 ||
                normalized.contains(':') ||
                normalized.startsWith('.')
            ) {
                return Result.failure(IllegalArgumentException("Enter a valid IP address or hostname."))
            }
            for (label in normalized.split('.')) {
                if (label.isEmpty() ||
                    label.length > 63 ||
                    label.startsWith('-') ||
                    label.endsWith('-') ||
                    !label.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
                ) {
                    return Result.failure(IllegalArgumentException("Enter a valid IP address or hostname."))
                }
            }
            return Result.success(normalized)
        }

        fun normalize(route: RouteKind, address: String, port: Int): Result<DirectEndpoint> {
            if (route == RouteKind.Relay) {
                return Result.failure(IllegalArgumentException("Only direct routes can have a manual address."))
            }
            val host = normalizeHost(address).getOrElse { return Result.failure(it) }
            if (port !in 1..65535) {
                return Result.failure(IllegalArgumentException("Port must be between 1 and 65535."))
            }
            return Result.success(DirectEndpoint(address = host, port = port))
        }
    }
}

/**
 * Pure syntactic IPv4/IPv6 validator that never triggers DNS lookups.
 */
internal object IpLiteralParser {
    fun isValidIp(value: String): Boolean = normalizeIp(value) != null

    fun normalizeIp(value: String): String? = normalizeIpv4(value) ?: normalizeIpv6(value)

    fun normalizeIpv4(value: String): String? {
        val parts = value.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            val n = part.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            octets[i] = n
        }
        return octets.joinToString(".")
    }

    fun normalizeIpv6(value: String): String? {
        if (value.isEmpty() || !value.contains(':') || value.contains('%')) return null
        val doubleColon = value.indexOf("::")
        if (doubleColon >= 0 && value.indexOf("::", doubleColon + 2) >= 0) return null
        val halves = if (doubleColon >= 0) {
            listOf(value.substring(0, doubleColon), value.substring(doubleColon + 2))
        } else {
            listOf(value)
        }

        val leftGroups = parseIpv6Groups(halves[0], allowTrailingIpv4 = halves.size == 1) ?: return null
        val rightGroups = if (halves.size == 2) {
            parseIpv6Groups(halves[1], allowTrailingIpv4 = true) ?: return null
        } else {
            emptyList()
        }

        val full = IntArray(8)
        if (halves.size == 1) {
            if (leftGroups.size != 8) return null
            for (i in 0 until 8) full[i] = leftGroups[i]
        } else {
            val missing = 8 - (leftGroups.size + rightGroups.size)
            if (missing < 1) return null
            for (i in leftGroups.indices) full[i] = leftGroups[i]
            for (i in rightGroups.indices) full[leftGroups.size + missing + i] = rightGroups[i]
        }
        return formatCanonicalIpv6(full)
    }

    private fun parseIpv6Groups(segment: String, allowTrailingIpv4: Boolean): List<Int>? {
        if (segment.isEmpty()) return emptyList()
        if (segment.startsWith(':') || segment.endsWith(':')) return null
        val parts = segment.split(':')
        val groups = ArrayList<Int>(parts.size + 1)
        for (i in parts.indices) {
            val part = parts[i]
            if (part.contains('.')) {
                if (!allowTrailingIpv4 || i != parts.lastIndex) return null
                val ipv4 = normalizeIpv4(part) ?: return null
                val octets = ipv4.split('.').map { it.toInt() }
                groups.add((octets[0] shl 8) or octets[1])
                groups.add((octets[2] shl 8) or octets[3])
            } else {
                if (part.isEmpty() || part.length > 4 || !part.all {
                        it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
                    }
                ) {
                    return null
                }
                groups.add(part.toInt(16))
            }
        }
        return groups
    }

    private fun formatCanonicalIpv6(groups: IntArray): String {
        var bestStart = -1
        var bestLen = 0
        var runStart = -1
        for (i in 0 until 8) {
            if (groups[i] == 0) {
                if (runStart < 0) runStart = i
            } else if (runStart >= 0) {
                val len = i - runStart
                if (len > bestLen && len >= 2) {
                    bestStart = runStart
                    bestLen = len
                }
                runStart = -1
            }
        }
        if (runStart >= 0) {
            val len = 8 - runStart
            if (len > bestLen && len >= 2) {
                bestStart = runStart
                bestLen = len
            }
        }
        return buildString {
            var i = 0
            while (i < 8) {
                if (i == bestStart) {
                    append("::")
                    i += bestLen
                } else {
                    if (isNotEmpty() && last() != ':') append(':')
                    append(groups[i].toString(16))
                    i++
                }
            }
        }
    }
}

@Serializable
enum class DirectProbeFailureKind {
    @SerialName("timed_out")
    TimedOut,

    @SerialName("connection_refused")
    ConnectionRefused,

    @SerialName("host_mismatch")
    HostMismatch,

    @SerialName("unreachable")
    Unreachable,
}

@Serializable
data class DirectRouteDiagnostic(
    val kind: DirectProbeFailureKind,
    val endpoint: DirectEndpoint,
    val failedAt: String,
    val manualOrExplicit: Boolean = false,
)

@Serializable
sealed class DirectEndpointTestResult {
    @Serializable
    @SerialName("reachable")
    data class Reachable(val rttMs: Int) : DirectEndpointTestResult()

    @Serializable
    @SerialName("failed")
    data class Failed(val kind: DirectProbeFailureKind, val message: String) : DirectEndpointTestResult()
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ComputerRoutePolicy(
    val useDefault: Boolean = true,
    val order: List<RouteKind> = emptyList(),
    val disabled: List<RouteKind> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val turnedOff: Boolean = false,
) {
    val isDefault: Boolean
        get() = useDefault && disabled.isEmpty() && !turnedOff
}

@Serializable
data class HostInfo(
    val hostname: String = "",
    val platform: String = "",
    val arch: String = "",
    val osVersion: String = "",
    val runnerVersion: String = "",
)

@Serializable
data class Account(
    val username: String = "",
    val displayName: String = "",
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Computer(
    val id: String = "",
    val relayHostId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val relayHostAliases: List<String> = emptyList(),
    val name: String = "",
    val info: HostInfo = HostInfo(),
    val fingerprint: String = "",
    val online: Boolean = false,
    val connectedAt: String? = null,
    val lastSeenAt: String? = null,
    val pairedAt: String? = null,
    @SerialName("self")
    val isSelf: Boolean = false,
    val paired: Boolean = false,
    val relayConfigured: Boolean = false,
    val availableRoutes: List<RouteKind> = emptyList(),
    val activeRoute: RouteKind? = null,
    val activeRttMs: Int? = null,
    val lanEndpoint: DirectEndpoint? = null,
    val tailscaleEndpoint: DirectEndpoint? = null,
    val lanAutoLearned: Boolean? = null,
    val tailscaleAutoLearned: Boolean? = null,
    val lanDiagnostic: DirectRouteDiagnostic? = null,
    val tailscaleDiagnostic: DirectRouteDiagnostic? = null,
    val routePinned: Boolean = false,
    val routeOverride: ComputerRoutePolicy? = null,
) {
    fun matchesRelayId(id: String): Boolean =
        relayHostId == id || id in relayHostAliases

    val isTurnedOff: Boolean
        get() = routeOverride?.turnedOff == true
}
