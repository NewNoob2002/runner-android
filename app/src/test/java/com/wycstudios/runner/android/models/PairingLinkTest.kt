package com.wycstudios.runner.android.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PairingLinkTest {

    private val fp = "300c 9c96 03b9 2a4b 39ed"
    private val fpHex = "300c9c9603b92a4b39ed"
    private val secret16 = Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16) { 0x42 }))

    private fun baseRelayLink() = PairingLink(
        fingerprint = fp,
        secret = secret16,
        relayHostId = "7383920468475904",
    )

    @Test
    fun fingerprintDerivationMatchesRunnerCoreVector() {
        val rawKey = ByteArray(32) { it.toByte() }
        assertEquals("630d cd29 66c4 3366 9112", Fingerprint.derive(rawKey))
        assertEquals("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=", Fingerprint.encodeKey(rawKey))
        assertTrue(Fingerprint.isValid("630d cd29 66c4 3366 9112"))
        assertFalse(Fingerprint.isValid("630D cd29 66c4 3366 9112"))
        assertEquals("630dcd2966c433669112", Fingerprint.compact("630d cd29 66c4 3366 9112"))
        assertEquals("630d cd29 66c4 3366 9112", Fingerprint.expand("630dcd2966c433669112"))
    }

    @Test
    fun roundTripsMinimalAndFullLinksWithDefaultOmission() {
        val minimal = baseRelayLink()
        val encoded = minimal.encode().getOrThrow()
        assertEquals("runner://pair?v=1&fp=$fpHex&k=${secret16.value}&r=7383920468475904", encoded.value)
        assertFalse(encoded.value.contains("&p="))
        assertFalse(encoded.value.contains("&o="))
        assertFalse(encoded.value.contains("&n="))
        assertEquals(minimal, PairingLink.parse(encoded.value).getOrThrow())
        assertEquals(listOf(RouteKind.Relay), minimal.routes())

        val full = PairingLink(
            fingerprint = fp,
            secret = Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(64) { 0xab.toByte() })),
            name = "Mac Studio + C++ 主机",
            lan = "192.168.1.42",
            tailscale = "mac-studio.tail1a2b.ts.net",
            port = 41921,
            relayHostId = "42",
            origin = "https://relay.example.com",
        )
        val encodedFull = full.encode().getOrThrow().value
        assertTrue(encodedFull.contains("&n=Mac%20Studio%20%2B%20C%2B%2B%20"))
        assertTrue(encodedFull.contains("&lan=192.168.1.42"))
        assertTrue(encodedFull.contains("&ts=mac-studio.tail1a2b.ts.net"))
        assertTrue(encodedFull.contains("&p=41921"))
        assertTrue(encodedFull.contains("&r=42"))
        assertTrue(encodedFull.contains("&o=https%3A%2F%2Frelay.example.com"))
        val parsed = PairingLink.parse(encodedFull).getOrThrow()
        assertEquals(full, parsed)
        assertEquals(listOf(RouteKind.Lan, RouteKind.Tailscale, RouteKind.Relay), parsed.routes())
    }

    @Test
    fun roundTripsOptionalRoutesAndIpv6AndRedactsSecrets() {
        val cases = listOf(
            baseRelayLink().copy(name = "Studio"),
            baseRelayLink().copy(lan = "10.0.0.5", relayHostId = null),
            baseRelayLink().copy(tailscale = "100.88.14.2", relayHostId = null),
            baseRelayLink().copy(tailscale = "fd7a:115c:a1e0::1", relayHostId = null),
            baseRelayLink().copy(lan = "192.168.1.10", port = 50000, relayHostId = null),
            baseRelayLink().copy(origin = "http://127.0.0.1:8080"),
        )
        for (link in cases) {
            val encoded = link.encode().getOrThrow()
            assertEquals(link, PairingLink.parse(encoded.value).getOrThrow())
        }

        val link = baseRelayLink()
        assertFalse(link.toString().contains(secret16.value))
        assertTrue(link.toString().contains("[redacted]"))
        assertEquals(
            "failed: runner://pair?v=1&fp=$fpHex&k=[redacted]&r=42 done",
            SecretRedactor.redact("failed: runner://pair?v=1&fp=$fpHex&k=${secret16.value}&r=42 done"),
        )
        assertEquals(
            "Bearer [redacted] and [redacted]!",
            SecretRedactor.redact("Bearer rcc_abc-123 and rhc_xyz!"),
        )
    }

    @Test
    fun validatesAndRedactsClientAndHostCredentials() {
        val validRcc = "rcc_AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_aBcDe"
        val validRhc = "rhc_ZyXwVuTsRqPoNmLkJiHgFeDcBa9876543210_-zYxWv"
        assertEquals(47, validRcc.length)
        assertEquals(47, validRhc.length)

        assertTrue(SecretRedactor.isValidCredential(validRcc))
        assertTrue(SecretRedactor.isValidCredential(validRhc))
        assertTrue(SecretRedactor.isValidClientCredential(validRcc))
        assertFalse(SecretRedactor.isValidClientCredential(validRhc))

        val invalidCredentials = listOf(
            "",
            "rcc_",
            "rhc_",
            "rcc_short",
            "rcc_" + "a".repeat(42),
            "rcc_" + "a".repeat(44),
            "rhc_" + "a".repeat(42),
            "rhc_" + "a".repeat(44),
            "xyz_" + "a".repeat(43),
            "RCC_" + "a".repeat(43),
            "RHC_" + "a".repeat(43),
            "rcc_" + "a".repeat(42) + "=",
            "rcc_" + "a".repeat(42) + "+",
            "rcc_" + "a".repeat(42) + "/",
            "rcc_" + "a".repeat(42) + " ",
        )
        for (bad in invalidCredentials) {
            assertFalse("Expected invalid credential: $bad", SecretRedactor.isValidCredential(bad))
            assertFalse("Expected invalid client credential: $bad", SecretRedactor.isValidClientCredential(bad))
        }

        assertEquals(
            "client=[redacted] host=[redacted] link=runner://pair?v=1&fp=$fpHex&k=[redacted]&r=42",
            SecretRedactor.redact(
                "client=$validRcc host=$validRhc link=runner://pair?v=1&fp=$fpHex&k=${secret16.value}&r=42",
            ),
        )
        assertEquals(
            "single [redacted] token",
            SecretRedactor.redact("single rcc_outer_rhc_inner token"),
        )

        // Credential-like values before k in a pairing URI must not truncate pairing secret redaction.
        for (nameToken in listOf("rcc_demo", "rhc_demo")) {
            val uri = "runner://pair?v=1&fp=$fpHex&n=$nameToken&k=${secret16.value}&r=42"
            val redactedOnce = SecretRedactor.redact(uri)
            val expected = "runner://pair?v=1&fp=$fpHex&n=[redacted]&k=[redacted]&r=42"
            assertEquals("Failed redacting $nameToken before k", expected, redactedOnce)
            assertFalse(redactedOnce.contains(secret16.value))
            assertEquals("Redaction must be idempotent for $nameToken", expected, SecretRedactor.redact(redactedOnce))
        }
    }

    @Test
    fun enforcesEveryMalformedInputRejectionRule() {
        val k = secret16.value
        val shortK = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(15) { 1 })
        val longK = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(65) { 1 })
        val paddedK = "${Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16) { 1 })}=="
        val stdB64K = Base64.getEncoder().withoutPadding().encodeToString(ByteArray(16) { 0xfb.toByte() })

        val cases = listOf(
            "https://pair?v=1&fp=$fpHex&k=$k&r=42" to PairingUriError.InvalidFormat,
            "runner://other?v=1&fp=$fpHex&k=$k&r=42" to PairingUriError.InvalidFormat,
            "runner://pair/extra?v=1&fp=$fpHex&k=$k&r=42" to PairingUriError.InvalidFormat,
            "runner://pair:41920?v=1&fp=$fpHex&k=$k&r=42" to PairingUriError.InvalidFormat,
            "runner://user@pair?v=1&fp=$fpHex&k=$k&r=42" to PairingUriError.InvalidFormat,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42#frag" to PairingUriError.InvalidFormat,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42\n" to PairingUriError.InvalidFormat,
            "runner://pair?fp=$fpHex&k=$k&r=42" to PairingUriError.InvalidFormat,
            "runner://pair?v=2&fp=$fpHex&k=$k&r=42" to PairingUriError.UnsupportedVersion,
            "runner://pair?v=1&k=$k&r=42" to PairingUriError.InvalidFingerprint,
            "runner://pair?v=1&fp=300C9C9603B92A4B39ED&k=$k&r=42" to PairingUriError.InvalidFingerprint,
            "runner://pair?v=1&fp=300c9c96&k=$k&r=42" to PairingUriError.InvalidFingerprint,
            "runner://pair?v=1&fp=300c%209c96%2003b9%202a4b%2039ed&k=$k&r=42" to PairingUriError.InvalidFingerprint,
            "runner://pair?v=1&fp=$fpHex&r=42" to PairingUriError.InvalidSecret,
            "runner://pair?v=1&fp=$fpHex&k=$shortK&r=42" to PairingUriError.InvalidSecret,
            "runner://pair?v=1&fp=$fpHex&k=$longK&r=42" to PairingUriError.InvalidSecret,
            "runner://pair?v=1&fp=$fpHex&k=$paddedK&r=42" to PairingUriError.InvalidSecret,
            "runner://pair?v=1&fp=$fpHex&k=$stdB64K&r=42" to PairingUriError.InvalidSecret,
            "runner://pair?v=1&fp=$fpHex&k=$k" to PairingUriError.MissingRoute,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42&p=0" to PairingUriError.InvalidPort,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42&p=70000" to PairingUriError.InvalidPort,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42&p=041920" to PairingUriError.InvalidPort,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42&o=http://example.com" to PairingUriError.InvalidOrigin,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42&o=https://example.com/path" to PairingUriError.InvalidOrigin,
            "runner://pair?v=1&fp=$fpHex&k=$k&lan=not-an-ip" to PairingUriError.InvalidLanAddress,
            "runner://pair?v=1&fp=$fpHex&k=$k&ts=bad%20host!" to PairingUriError.InvalidTailscaleAddress,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=abc" to PairingUriError.InvalidRelayHostId,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42&n=" to PairingUriError.InvalidName,
            "runner://pair?v=1&fp=$fpHex&k=$k&r=42&r=43" to PairingUriError.DuplicateParameter,
        )
        for ((uri, expected) in cases) {
            val failure = PairingLink.parse(uri).exceptionOrNull() as? PairingUriException
            assertEquals("Unexpected error for $uri", expected, failure?.error)
        }
    }
}
