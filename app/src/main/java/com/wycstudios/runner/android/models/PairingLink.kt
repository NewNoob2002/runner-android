package com.wycstudios.runner.android.models

import java.net.URI
import java.util.Base64

const val PAIRING_URI_VERSION: Int = 1
const val PAIRING_SECRET_MIN_BYTES: Int = 16
const val PAIRING_SECRET_MAX_BYTES: Int = 64

enum class PairingUriError(val message: String) {
    InvalidFormat("Enter a valid runner://pair link."),
    UnsupportedVersion("This pairing link uses an unsupported version."),
    InvalidFingerprint("This pairing link has an invalid host fingerprint."),
    InvalidSecret("This pairing link has an invalid pairing secret."),
    MissingRoute("This pairing link does not include any connection route."),
    InvalidName("This pairing link has an invalid computer name."),
    InvalidLanAddress("This pairing link has an invalid local network address."),
    InvalidTailscaleAddress("This pairing link has an invalid Tailscale address."),
    InvalidPort("This pairing link has an invalid port."),
    InvalidRelayHostId("This pairing link has an invalid relay host ID."),
    InvalidOrigin("This pairing link has an invalid relay service origin."),
    DuplicateParameter("This pairing link has duplicate parameters."),
}

class PairingUriException(val error: PairingUriError) : IllegalArgumentException(error.message)

data class PairingLink(
    val fingerprint: String,
    val secret: Secret,
    val name: String? = null,
    val lan: String? = null,
    val tailscale: String? = null,
    val port: Int = DEFAULT_DIRECT_PORT,
    val relayHostId: String? = null,
    val origin: String = DEFAULT_ORIGIN,
) {
    fun routes(): List<RouteKind> = buildList {
        if (lan != null) add(RouteKind.Lan)
        if (tailscale != null) add(RouteKind.Tailscale)
        if (relayHostId != null) add(RouteKind.Relay)
    }

    fun lanEndpoint(): DirectEndpoint? = lan?.let { DirectEndpoint(it, port) }

    fun tailscaleEndpoint(): DirectEndpoint? = tailscale?.let { DirectEndpoint(it, port) }

    fun encode(): Result<Secret> {
        val fpHex = Fingerprint.compact(fingerprint)
            ?: return Result.failure(PairingUriException(PairingUriError.InvalidFingerprint))
        validateSecret(secret.value)?.let { return Result.failure(PairingUriException(it)) }
        if (port !in 1..65535) {
            return Result.failure(PairingUriException(PairingUriError.InvalidPort))
        }
        if (lan == null && tailscale == null && relayHostId == null) {
            return Result.failure(PairingUriException(PairingUriError.MissingRoute))
        }
        val canonicalOrigin = OriginValidator.canonicalOrigin(origin).getOrElse {
            return Result.failure(PairingUriException(PairingUriError.InvalidOrigin))
        }
        name?.let { validateName(it)?.let { err -> return Result.failure(PairingUriException(err)) } }
        lan?.let { validateLan(it)?.let { err -> return Result.failure(PairingUriException(err)) } }
        tailscale?.let { validateTailscale(it)?.let { err -> return Result.failure(PairingUriException(err)) } }
        relayHostId?.let { validateRelayHostId(it)?.let { err -> return Result.failure(PairingUriException(err)) } }

        val uri = buildString {
            append("runner://pair?v=1")
            appendParam("fp", fpHex)
            appendParam("k", secret.value)
            if (name != null) appendParam("n", name)
            if (lan != null) appendParam("lan", lan)
            if (tailscale != null) appendParam("ts", tailscale)
            if (port != DEFAULT_DIRECT_PORT) appendParam("p", port.toString())
            if (relayHostId != null) appendParam("r", relayHostId)
            if (canonicalOrigin != DEFAULT_ORIGIN) appendParam("o", canonicalOrigin)
        }
        return Result.success(Secret(uri))
    }

    override fun toString(): String =
        "PairingLink(fingerprint=$fingerprint, secret=[redacted], name=$name, lan=$lan, " +
            "tailscale=$tailscale, port=$port, relayHostId=$relayHostId, origin=$origin)"

    companion object {
        fun parse(input: String): Result<PairingLink> {
            if (input.isEmpty() || input.any { it.code < 0x20 || it.code == 0x7f }) {
                return Result.failure(PairingUriException(PairingUriError.InvalidFormat))
            }
            val uri = try {
                URI(input)
            } catch (_: Exception) {
                return Result.failure(PairingUriException(PairingUriError.InvalidFormat))
            }
            val rawQuery = uri.rawQuery
            if (uri.scheme?.lowercase() != "runner" ||
                uri.host?.lowercase() != "pair" ||
                uri.rawUserInfo != null ||
                uri.port != -1 ||
                !uri.rawPath.isNullOrEmpty() ||
                uri.rawFragment != null ||
                rawQuery == null
            ) {
                return Result.failure(PairingUriException(PairingUriError.InvalidFormat))
            }

            var version: String? = null
            var fp: String? = null
            var secret: Secret? = null
            var name: String? = null
            var lan: String? = null
            var tailscale: String? = null
            var port: Int? = null
            var relayHostId: String? = null
            var origin: String? = null

            val pairs = parseQueryPairs(rawQuery)
                ?: return Result.failure(PairingUriException(PairingUriError.InvalidFormat))
            for ((key, value) in pairs) {
                when (key) {
                    "v" -> {
                        if (version != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        version = value
                    }
                    "fp" -> {
                        val expanded = Fingerprint.expand(value)
                            ?: return Result.failure(PairingUriException(PairingUriError.InvalidFingerprint))
                        if (fp != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        fp = expanded
                    }
                    "k" -> {
                        validateSecret(value)?.let { return Result.failure(PairingUriException(it)) }
                        if (secret != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        secret = Secret(value)
                    }
                    "n" -> {
                        validateName(value)?.let { return Result.failure(PairingUriException(it)) }
                        if (name != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        name = value
                    }
                    "lan" -> {
                        validateLan(value)?.let { return Result.failure(PairingUriException(it)) }
                        if (lan != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        lan = value
                    }
                    "ts" -> {
                        validateTailscale(value)?.let { return Result.failure(PairingUriException(it)) }
                        if (tailscale != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        tailscale = value
                    }
                    "p" -> {
                        val parsedPort = parsePort(value)
                            ?: return Result.failure(PairingUriException(PairingUriError.InvalidPort))
                        if (port != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        port = parsedPort
                    }
                    "r" -> {
                        validateRelayHostId(value)?.let { return Result.failure(PairingUriException(it)) }
                        if (relayHostId != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        relayHostId = value
                    }
                    "o" -> {
                        val canonical = OriginValidator.canonicalOrigin(value).getOrElse {
                            return Result.failure(PairingUriException(PairingUriError.InvalidOrigin))
                        }
                        if (origin != null) return Result.failure(PairingUriException(PairingUriError.DuplicateParameter))
                        origin = canonical
                    }
                }
            }

            when (version) {
                "1" -> Unit
                null -> return Result.failure(PairingUriException(PairingUriError.InvalidFormat))
                else -> return Result.failure(PairingUriException(PairingUriError.UnsupportedVersion))
            }
            val parsedFp = fp ?: return Result.failure(PairingUriException(PairingUriError.InvalidFingerprint))
            val parsedSecret = secret ?: return Result.failure(PairingUriException(PairingUriError.InvalidSecret))
            if (lan == null && tailscale == null && relayHostId == null) {
                return Result.failure(PairingUriException(PairingUriError.MissingRoute))
            }

            return Result.success(
                PairingLink(
                    fingerprint = parsedFp,
                    secret = parsedSecret,
                    name = name,
                    lan = lan,
                    tailscale = tailscale,
                    port = port ?: DEFAULT_DIRECT_PORT,
                    relayHostId = relayHostId,
                    origin = origin ?: DEFAULT_ORIGIN,
                ),
            )
        }

        private fun parseQueryPairs(rawQuery: String): List<Pair<String, String>>? {
            if (rawQuery.isEmpty()) return emptyList()
            val out = ArrayList<Pair<String, String>>()
            for (part in rawQuery.split('&')) {
                if (part.isEmpty()) continue
                val eqIdx = part.indexOf('=')
                val rawKey = if (eqIdx >= 0) part.substring(0, eqIdx) else part
                val rawVal = if (eqIdx >= 0) part.substring(eqIdx + 1) else ""
                val key = percentDecode(rawKey) ?: return null
                val value = percentDecode(rawVal) ?: return null
                out.add(key to value)
            }
            return out
        }

        private fun percentDecode(input: String): String? {
            val bytes = ByteArray(input.length)
            var len = 0
            var i = 0
            while (i < input.length) {
                val ch = input[i]
                when {
                    ch == '+' -> {
                        bytes[len++] = ' '.code.toByte()
                        i++
                    }
                    ch == '%' -> {
                        if (i + 2 >= input.length) return null
                        val hi = Character.digit(input[i + 1], 16)
                        val lo = Character.digit(input[i + 2], 16)
                        if (hi < 0 || lo < 0) return null
                        bytes[len++] = ((hi shl 4) or lo).toByte()
                        i += 3
                    }
                    ch.code < 0x80 -> {
                        bytes[len++] = ch.code.toByte()
                        i++
                    }
                    else -> {
                        val encoded = ch.toString().toByteArray(Charsets.UTF_8)
                        val expanded = if (len + encoded.size > bytes.size) {
                            // Fall back to byte list if multi-byte UTF-8 appears unescaped
                            return percentDecodeSlow(input)
                        } else {
                            bytes
                        }
                        System.arraycopy(encoded, 0, expanded, len, encoded.size)
                        len += encoded.size
                        i++
                    }
                }
            }
            return String(bytes, 0, len, Charsets.UTF_8)
        }

        private fun percentDecodeSlow(input: String): String? {
            val out = ArrayList<Byte>(input.length)
            var i = 0
            while (i < input.length) {
                val ch = input[i]
                when {
                    ch == '+' -> {
                        out.add(' '.code.toByte())
                        i++
                    }
                    ch == '%' -> {
                        if (i + 2 >= input.length) return null
                        val hi = Character.digit(input[i + 1], 16)
                        val lo = Character.digit(input[i + 2], 16)
                        if (hi < 0 || lo < 0) return null
                        out.add(((hi shl 4) or lo).toByte())
                        i += 3
                    }
                    else -> {
                        for (b in ch.toString().toByteArray(Charsets.UTF_8)) out.add(b)
                        i++
                    }
                }
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }

        private fun StringBuilder.appendParam(key: String, value: String) {
            append('&')
            append(key)
            append('=')
            val hex = "0123456789ABCDEF"
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val u = byte.toInt() and 0xff
                val c = u.toChar()
                if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '.' || c == '_' || c == '~') {
                    append(c)
                } else {
                    append('%')
                    append(hex[u ushr 4])
                    append(hex[u and 0x0f])
                }
            }
        }

        private fun validateSecret(value: String): PairingUriError? {
            if (value.isEmpty() || !value.all {
                    it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_'
                }
            ) {
                return PairingUriError.InvalidSecret
            }
            val decoded = try {
                Base64.getUrlDecoder().decode(value)
            } catch (_: IllegalArgumentException) {
                return PairingUriError.InvalidSecret
            }
            val canonical = Base64.getUrlEncoder().withoutPadding().encodeToString(decoded)
            if (canonical != value || decoded.size !in PAIRING_SECRET_MIN_BYTES..PAIRING_SECRET_MAX_BYTES) {
                return PairingUriError.InvalidSecret
            }
            return null
        }

        private fun validateName(value: String): PairingUriError? {
            if (value.isEmpty() ||
                value.toByteArray(Charsets.UTF_8).size > 255 ||
                value.any { it.isISOControl() }
            ) {
                return PairingUriError.InvalidName
            }
            return null
        }

        private fun validateLan(value: String): PairingUriError? =
            if (IpLiteralParser.isValidIp(value)) null else PairingUriError.InvalidLanAddress

        private fun validateTailscale(value: String): PairingUriError? {
            if (value.isEmpty() || value.length > 253) return PairingUriError.InvalidTailscaleAddress
            if (IpLiteralParser.isValidIp(value)) return null
            if (value.startsWith('.') || value.endsWith('.')) return PairingUriError.InvalidTailscaleAddress
            for (label in value.split('.')) {
                if (label.isEmpty() ||
                    label.length > 63 ||
                    label.startsWith('-') ||
                    label.endsWith('-') ||
                    !label.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
                ) {
                    return PairingUriError.InvalidTailscaleAddress
                }
            }
            return null
        }

        private fun parsePort(value: String): Int? {
            if (value.isEmpty() || !value.all { it in '0'..'9' }) return null
            val parsed = value.toIntOrNull() ?: return null
            if (parsed !in 1..65535 || parsed.toString() != value) return null
            return parsed
        }

        private fun validateRelayHostId(value: String): PairingUriError? {
            if (value.isEmpty() || !value.all { it in '0'..'9' } || value.toULongOrNull() == null) {
                return PairingUriError.InvalidRelayHostId
            }
            return null
        }
    }
}
