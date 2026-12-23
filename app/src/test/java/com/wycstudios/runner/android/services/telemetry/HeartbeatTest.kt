package com.wycstudios.runner.android.services.telemetry

import com.sun.net.httpserver.HttpServer
import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.metadata.TelemetryVersionResolver
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.measureTimeMillis

class HeartbeatTest {
    @Test
    fun buildResolvesOnlyBoundedSemver() {
        assertEquals("1.2.3", TelemetryVersionResolver.resolve(null, "1.2.3"))
        assertEquals("0.1.1", TelemetryVersionResolver.resolve("0.1.1", "nightly.abc1234.20261223.1120"))
        assertEquals("0.1.0", TelemetryVersionResolver.resolve(null, "nightly.abc1234.20261223.1120"))
        assertEquals("2.0.0-rc.1", TelemetryVersionResolver.resolve("2.0.0-rc.1", "1.0.0"))
        assertEquals("1.0.0", TelemetryVersionResolver.resolve("broken", "1.0.0"))
        assertEquals("0.1.0", TelemetryVersionResolver.resolve("1.0.0-" + "x".repeat(27), "v1.0.0"))
    }

    @Test
    fun onlyKnownArchitecturesAreMapped() {
        assertEquals("aarch64", TelemetryArch.fromAbi("arm64-v8a"))
        assertEquals("aarch64", TelemetryArch.fromAbi("aarch64"))
        assertEquals("x86_64", TelemetryArch.fromAbi("x86_64"))
        assertNull(TelemetryArch.fromAbi("unknown"))
        assertNull(TelemetryArch.fromAbi(null))
    }

    private val payload = HeartbeatPayload(
        installId = "a4f91c20-7d3e-4b82-9e14-2c6a8d0f31b7",
        version = "0.1.1",
        buildStamp = "20261223.1120",
        channel = "nightly",
        arch = "aarch64",
        remoteEnabled = true,
        meta = HeartbeatMeta(listOf("lan", "relay"), listOf("tailscale")),
    )

    @Test
    fun loopbackPostsOnlyContractFieldsRejectsErrorsAndNeverFollowsRedirects() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val status = AtomicInteger(204)
        val requests = AtomicInteger()
        val headers = AtomicReference<List<String?>>()
        val body = AtomicReference<String>()
        val release = CountDownLatch(1)
        server.createContext("/") { exchange ->
            exchange.use {
                requests.incrementAndGet()
                headers.set(listOf(
                    it.requestMethod,
                    it.requestURI.toString(),
                    it.requestHeaders.getFirst("Content-Type"),
                    it.requestHeaders.getFirst("Cookie"),
                    it.requestHeaders.getFirst("Authorization"),
                ))
                body.set(it.requestBody.bufferedReader().readText())
                val code = status.get()
                if (code == 302) it.responseHeaders.set("Location", "/redirect")
                if (code == 0) release.await(10, TimeUnit.SECONDS) else it.sendResponseHeaders(code, -1)
            }
        }
        server.start()
        try {
            val client = OkHttpTelemetryHttpClient(
                endpoint = "http://127.0.0.1:${server.address.port}/api/heartbeat",
                enabled = true,
            )
            assertTrue(client.post(payload))
            assertEquals(listOf("POST", "/api/heartbeat", "application/json", null, null), headers.get())
            val expected = """
                {
                  "install_id":"a4f91c20-7d3e-4b82-9e14-2c6a8d0f31b7",
                  "version":"0.1.1","build_stamp":"20261223.1120","channel":"nightly",
                  "os":"android","arch":"aarch64","remote_enabled":true,
                  "meta":{"remote_routes_enabled":["lan","relay"],"remote_routes_used_7d":["tailscale"]}
                }
            """
            assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(body.get()))
            status.set(500)
            assertFalse(client.post(payload))
            status.set(302)
            assertFalse(client.post(payload))
            assertEquals(3, requests.get())
            status.set(0)
            val elapsed = measureTimeMillis { assertFalse(client.post(payload)) }
            assertTrue("Timeout after $elapsed ms", elapsed in 4_500L..8_000L)
            assertEquals(4, requests.get())
        } finally {
            release.countDown()
            server.stop(0)
        }
    }

    @Test
    fun compileTimeFlagDisablesDefaultTelemetryClientAndSendsZeroRequests() = runBlocking {
        assertFalse("Runner GT must disable heartbeat at compile time", BuildConfig.ENABLE_HEARTBEAT)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            exchange.use {
                requests.incrementAndGet()
                it.sendResponseHeaders(204, -1)
            }
        }
        server.start()
        try {
            val defaultClient = OkHttpTelemetryHttpClient("http://127.0.0.1:${server.address.port}/api/heartbeat")
            assertFalse(defaultClient.post(payload))
            assertEquals(0, requests.get())
        } finally {
            server.stop(0)
        }
    }
}
