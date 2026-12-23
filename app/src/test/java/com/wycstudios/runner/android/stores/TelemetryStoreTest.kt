package com.wycstudios.runner.android.stores

import com.sun.net.httpserver.HttpServer
import com.wycstudios.runner.android.BuildConfig
import com.wycstudios.runner.android.models.Account
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.DirectEndpoint
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.models.companion.Welcome
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.services.keystore.LocalComputerStore
import com.wycstudios.runner.android.services.keystore.RelayRef
import com.wycstudios.runner.android.services.telemetry.HeartbeatMeta
import com.wycstudios.runner.android.services.telemetry.HeartbeatPayload
import com.wycstudios.runner.android.services.telemetry.OkHttpTelemetryHttpClient
import com.wycstudios.runner.android.services.telemetry.TelemetryBuild
import com.wycstudios.runner.android.services.telemetry.TelemetryHttpClient
import com.wycstudios.runner.android.ui.settings.privacySettingsSubtitle
import com.wycstudios.runner.android.ui.settings.resolvePrivacyDisplayState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private val release = TelemetryBuild("0.1.1", "20261223.1120", "production", "aarch64", debug = false)
    private val start = Instant.parse("2026-12-23T23:59:50Z")
    private val fp = "0123 4567 89ab cdef abcd"
    private val origin = "https://example.com"

    private inner class Fixture(
        val scope: TestScope,
        val dir: File = temp.newFolder(),
        build: TelemetryBuild = release,
        heartbeatAvailable: Boolean = true,
        var respond: suspend () -> Boolean = { true },
    ) {
        val prefs = PreferencesStore(dir)
        val computers = LocalComputerStore(dir)
        val account = MutableStateFlow<AccountState>(AccountState.SignedOut())
        val foreground = MutableStateFlow(false)
        val connection = MutableStateFlow<Pair<String?, HostConnectionState>>(null to HostConnectionState.Disconnected)
        val posts = mutableListOf<HeartbeatPayload>()
        val store = TelemetryStore(
            scope.backgroundScope, prefs, computers, account, foreground, connection, build,
            httpClient = TelemetryHttpClient {
                posts.add(it)
                respond()
            },
            now = { start.plusMillis(scope.testScheduler.currentTime) },
            heartbeatAvailable = heartbeatAvailable,
        )

        fun enterForeground() {
            foreground.value = false
            scope.runCurrent()
            foreground.value = true
            scope.runCurrent()
        }

        fun connect(route: RouteKind) {
            connection.value = fp to HostConnectionState.Connected(route, Welcome(1, "Host", "1", "linux"))
            scope.runCurrent()
        }
    }

    private fun assertUuid(id: String?) {
        val uuid = UUID.fromString(requireNotNull(id))
        assertEquals(uuid.toString(), id)
        assertEquals(4, uuid.version())
        assertEquals(2, uuid.variant())
    }

    @Test
    fun olderPreferencesKeepTheirSettingsAndInvalidValuesAreFiltered() {
        val file = File(temp.root, PreferencesStore.FILE_NAME)
        file.writeText("""{"deviceName":"Phone","hasSkippedOnboarding":true}""")
        val prefs = PreferencesStore(temp.root)
        assertTrue(prefs.current.telemetryEnabled)
        assertTrue(prefs.current.hasSkippedOnboarding)
        assertNull(prefs.current.telemetryInstallId)
        assertNull(prefs.current.telemetryLastSentAtIso)
        assertTrue(prefs.current.telemetryRouteLastUsedMs.isEmpty())
        prefs.prepareHeartbeat(start.toEpochMilli())
        val restored = PreferencesStore(temp.root).current
        assertEquals("Phone", restored.deviceName)
        assertUuid(restored.telemetryInstallId)
        assertEquals(prefs.current, restored)
        file.writeText("""{"telemetryInstallId":"invalid","telemetryRouteLastUsedMs":{"lan":10,"other":11}}""")
        val sanitized = PreferencesStore(temp.root).current
        assertNull(sanitized.telemetryInstallId)
        assertEquals(mapOf("lan" to 10L), sanitized.telemetryRouteLastUsedMs)
    }

    @Test
    fun firstForegroundWithoutPairedComputersSendsByDefault() = runTest {
        val f = Fixture(this)
        runCurrent()
        assertNull(f.prefs.current.telemetryInstallId)
        assertTrue(f.posts.isEmpty())
        assertFalse(f.prefs.current.hasSkippedOnboarding)
        f.enterForeground()
        val payload = f.posts.single()
        assertUuid(payload.installId)
        assertEquals(payload.installId, PreferencesStore(f.dir).current.telemetryInstallId)
        assertFalse(payload.remoteEnabled)
        assertEquals(HeartbeatMeta(emptyList(), emptyList()), payload.meta)
    }

    @Test
    fun savedOptOutSurvivesColdStartAndReEnablingImmediatelyChecks() = runTest {
        val dir = temp.newFolder()
        PreferencesStore(dir).setTelemetryEnabled(false)
        val f = Fixture(this, dir = dir)
        f.enterForeground()
        assertNull(f.prefs.current.telemetryInstallId)
        assertTrue(f.posts.isEmpty())
        f.store.setEnabled(true)
        val id = f.prefs.current.telemetryInstallId
        assertUuid(id)
        runCurrent()
        assertEquals(id, f.posts.single().installId)
    }

    @Test
    fun debugBlankMalformedAndUnknownAbiNeverPost() = runTest {
        for (build in listOf(
            release.copy(debug = true),
            release.copy(stamp = ""),
            release.copy(stamp = "20261223x1120"),
            release.copy(stamp = "20261223.1120-extra"),
            release.copy(arch = null),
        )) {
            val f = Fixture(this, build = build)
            f.enterForeground()
            assertEquals(build.arch != null, f.store.isDevBuild)
            assertUuid(f.prefs.current.telemetryInstallId)
            f.store.setEnabled(false)
            runCurrent()
            f.store.setEnabled(true)
            f.enterForeground()
            assertTrue(f.posts.isEmpty())
        }
    }

    @Test
    fun resetAndOptOutAreImmediateAndNeverBypassTheDailyLimit() = runTest {
        val f = Fixture(this)
        f.enterForeground()
        val original = f.posts.single().installId
        f.store.resetInstallId()
        val rotated = f.prefs.current.telemetryInstallId
        assertUuid(rotated)
        assertNotEquals(original, rotated)
        assertEquals(rotated, PreferencesStore(f.dir).current.telemetryInstallId)
        f.store.setEnabled(false)
        f.store.resetInstallId()
        assertNull(PreferencesStore(f.dir).current.telemetryInstallId)
        runCurrent()
        f.store.setEnabled(true)
        val newId = f.prefs.current.telemetryInstallId
        assertUuid(newId)
        assertNotEquals(rotated, newId)
        runCurrent()
        assertEquals(1, f.posts.size)
        assertEquals(start.toString(), f.prefs.current.telemetryLastSentAtIso)
    }

    @Test
    fun foregroundAndUtcMidnightSharePersistedThrottle() = runTest {
        val f = Fixture(this)
        runCurrent()
        assertTrue(f.posts.isEmpty())
        f.enterForeground()
        f.prefs.setDeviceName("Other")
        f.enterForeground()
        advanceTimeBy(9_999)
        runCurrent()
        assertEquals(1, f.posts.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, f.posts.size)
        assertEquals("2026-12-24T00:00:00Z", f.prefs.current.telemetryLastSentAtIso)
        f.foreground.value = false
        val cold = Fixture(this, dir = f.dir)
        cold.enterForeground()
        assertTrue(cold.posts.isEmpty())
        cold.foreground.value = false
        advanceTimeBy(86_400_000)
        runCurrent()
        assertTrue(cold.posts.isEmpty())
        cold.enterForeground()
        assertEquals(f.posts.first().installId, cold.posts.single().installId)
    }

    @Test
    fun foregroundChangesDoNotCancelOrDuplicateInFlightSuccess() = runTest {
        val response = CompletableDeferred<Boolean>()
        val f = Fixture(this) { response.await() }
        f.enterForeground()
        f.enterForeground()
        response.complete(true)
        runCurrent()
        f.enterForeground()
        assertEquals(1, f.posts.size)
        assertEquals(start.toString(), f.prefs.current.telemetryLastSentAtIso)
    }

    @Test
    fun ioAndHttpFailuresCoolDownForAnHourEvenAcrossMidnight() = runTest {
        val f = Fixture(this) { throw IOException("offline") }
        f.enterForeground()
        advanceTimeBy(3_599_999)
        f.enterForeground()
        assertEquals(1, f.posts.size)
        f.respond = { false }
        advanceTimeBy(1)
        f.enterForeground()
        assertEquals(2, f.posts.size)
        f.enterForeground()
        assertEquals(2, f.posts.size)
        assertNull(f.prefs.current.telemetryLastSentAtIso)
        f.foreground.value = false
        val cold = Fixture(this, dir = f.dir)
        cold.enterForeground()
        assertEquals(1, cold.posts.size)
    }

    @Test
    fun timeoutAndOptOutCancelPendingRequests() = runTest {
        var cancelled = 0
        val f = Fixture(this) {
            try {
                awaitCancellation()
            } finally {
                cancelled++
            }
        }
        f.enterForeground()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, cancelled)
        f.enterForeground()
        assertEquals(1, f.posts.size)
        advanceTimeBy(3_600_000)
        f.enterForeground()
        f.store.setEnabled(false)
        runCurrent()
        assertEquals(2, cancelled)
        assertNull(f.prefs.current.telemetryLastSentAtIso)
        assertNull(f.prefs.current.telemetryInstallId)
    }

    @Test
    fun enabledRoutesUsePairedComputersPolicyAndMatchingHubOrigin() = runTest {
        val f = Fixture(this)
        val other = "abcd ef01 2345 6789 abcd"
        f.computers.upsertPaired(
            fp, "Host", start.toString(), relay = RelayRef("1", origin),
            lan = DirectEndpoint("host.local", 41920), tailscale = DirectEndpoint("host.ts.net", 41920),
        )
        f.computers.upsertPaired(other, "Second", start.toString(), lan = DirectEndpoint("guest.local", 41920))
        f.enterForeground()
        assertEquals(listOf("lan", "tailscale"), f.posts.single().meta.remoteRoutesEnabled)
        fun nextDay(): HeartbeatPayload {
            advanceTimeBy(86_400_000L)
            runCurrent()
            return f.posts.last()
        }
        val signedIn = AccountState.SignedIn(origin, "client", Account("user"))
        f.account.value = signedIn
        assertEquals(listOf("lan", "relay", "tailscale"), nextDay().meta.remoteRoutesEnabled)
        f.computers.setTurnedOff(other, true)
        f.computers.setRouteEnabled(fp, RouteKind.Lan, false)
        f.account.value = signedIn.copy(origin = "https://other.example.com")
        assertEquals(listOf("tailscale"), nextDay().meta.remoteRoutesEnabled)
        f.computers.setTurnedOff(fp, true)
        f.account.value = signedIn.copy(hosts = listOf(Computer(fingerprint = "unpaired", relayHostId = "5")))
        val off = nextDay()
        assertTrue(off.remoteEnabled)
        assertTrue(off.meta.remoteRoutesEnabled.isEmpty())
        f.computers.setTurnedOff(other, false)
        f.account.value = signedIn.copy(hosts = listOf(Computer(fingerprint = other, relayHostId = "6")))
        assertEquals(listOf("lan", "relay"), nextDay().meta.remoteRoutesEnabled)
    }

    @Test
    fun authenticatedRouteChangesAreDeduplicatedSortedAndPruned() = runTest {
        val f = Fixture(this)
        f.connection.value = fp to HostConnectionState.RouteDisabled(RouteKind.Relay)
        runCurrent()
        assertTrue(f.prefs.current.telemetryRouteLastUsedMs.isEmpty())
        f.connect(RouteKind.Tailscale)
        advanceTimeBy(1_000)
        f.connection.value = null to HostConnectionState.Disconnected
        runCurrent()
        f.connect(RouteKind.Tailscale)
        assertEquals(mapOf("tailscale" to start.toEpochMilli()), f.prefs.current.telemetryRouteLastUsedMs)
        advanceTimeBy(60_000)
        val connected = f.connection.value.second as HostConnectionState.Connected
        f.connection.value = fp to connected.copy(rttMs = 27)
        runCurrent()
        assertEquals(start.toEpochMilli(), f.prefs.current.telemetryRouteLastUsedMs["tailscale"])
        f.connect(RouteKind.Relay)
        f.connect(RouteKind.Lan)
        f.connection.value = null to HostConnectionState.Disconnected
        runCurrent()
        f.enterForeground()
        assertEquals(listOf("lan", "relay", "tailscale"), f.posts.single().meta.remoteRoutesUsed7d)
        f.foreground.value = false
        advanceTimeBy(7 * 86_400_000L - 60_000)
        f.enterForeground()
        assertEquals(listOf("lan", "relay"), f.posts.last().meta.remoteRoutesUsed7d)
        assertEquals(setOf("lan", "relay"), PreferencesStore(f.dir).current.telemetryRouteLastUsedMs.keys)
        f.store.setEnabled(false)
        f.connect(RouteKind.Tailscale)
        assertTrue(f.prefs.current.telemetryRouteLastUsedMs.isEmpty())
    }

    @Test
    fun compileTimeDisabledHeartbeatNeverSendsOrMutatesPreferencesAndPrivacyUiIsHonest() = runTest {
        assertFalse(BuildConfig.ENABLE_HEARTBEAT)
        val dir = temp.newFolder("compile-disabled-heartbeat")
        val prefs = PreferencesStore(dir)
        val computers = LocalComputerStore(dir)
        val account = MutableStateFlow<AccountState>(AccountState.SignedOut())
        val foreground = MutableStateFlow(false)
        val connection = MutableStateFlow<Pair<String?, HostConnectionState>>(null to HostConnectionState.Disconnected)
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
            // Use default heartbeatAvailable (= BuildConfig.ENABLE_HEARTBEAT) and default OkHttpTelemetryHttpClient.
            val store = TelemetryStore(
                scope = backgroundScope,
                preferences = prefs,
                computers = computers,
                account = account,
                foreground = foreground,
                activeConnection = connection,
                build = release,
                httpClient = OkHttpTelemetryHttpClient("http://127.0.0.1:${server.address.port}/api/heartbeat"),
                now = { start.plusMillis(testScheduler.currentTime) },
            )
            assertFalse(store.heartbeatAvailable)
            assertFalse(store.isDevBuild)

            foreground.value = true
            runCurrent()
            connection.value = fp to HostConnectionState.Connected(RouteKind.Lan, Welcome(1, "Host", "1", "linux"))
            runCurrent()
            store.setEnabled(false)
            store.setEnabled(true)
            store.resetInstallId()
            advanceTimeBy(2 * 86_400_000L)
            runCurrent()
            foreground.value = false
            runCurrent()
            foreground.value = true
            runCurrent()

            assertEquals(0, requests.get())
            assertNull(prefs.current.telemetryInstallId)
            assertNull(prefs.current.telemetryLastSentAtIso)
            assertTrue(prefs.current.telemetryRouteLastUsedMs.isEmpty())

            // Privacy UI state must honestly report disabled status even on stamped release builds.
            assertEquals(
                "Disabled in Runner GT",
                privacySettingsSubtitle(heartbeatAvailable = store.heartbeatAvailable, telemetryEnabled = true, isDevBuild = false),
            )
            val display = resolvePrivacyDisplayState(
                heartbeatAvailable = store.heartbeatAvailable,
                enabled = true,
                installId = "a4f91c20-7d3e-4b82-9e14-2c6a8d0f31b7",
                isDevBuild = false,
            )
            assertFalse(display.switchChecked)
            assertFalse(display.switchEnabled)
            assertFalse(display.installIdEnabled)
            assertFalse(display.isInstallIdMonospace)
            assertTrue(display.noticeText.orEmpty().contains("Runner GT"))
            assertTrue(display.noticeText.orEmpty().contains("runnersh.dev"))
            assertFalse(display.installIdText.contains("a4f91c20"))
            assertTrue(display.installIdText.contains("Disabled"))
        } finally {
            server.stop(0)
        }
    }
}
