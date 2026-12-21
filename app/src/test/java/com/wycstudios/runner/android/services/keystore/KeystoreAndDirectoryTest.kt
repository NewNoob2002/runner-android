package com.wycstudios.runner.android.services.keystore

import com.wycstudios.runner.android.models.Account
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.DirectEndpoint
import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.RELAY_CLIENT_SUBPROTOCOL
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.models.Secret
import com.wycstudios.runner.android.services.account.AccountService
import com.wycstudios.runner.android.services.account.HttpJsonResponse
import com.wycstudios.runner.android.services.account.JsonHttpClient
import com.wycstudios.runner.android.services.channel.X25519KeyPair
import com.wycstudios.runner.android.services.connection.WebSocketDialRequest
import com.wycstudios.runner.android.services.connection.WebSocketDialResult
import com.wycstudios.runner.android.services.connection.WebSocketDialer
import com.wycstudios.runner.android.stores.AccountState
import com.wycstudios.runner.android.stores.AccountStore
import com.wycstudios.runner.android.stores.Hosts
import com.wycstudios.runner.android.stores.PreferencesStore
import com.wycstudios.runner.android.testsupport.FakeRunnerHost
import com.wycstudios.runner.android.testsupport.InMemorySecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicInteger

class KeystoreAndDirectoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fp1 = Fingerprint.derive(ByteArray(32) { it.toByte() })
    private val fp2 = Fingerprint.derive(ByteArray(32) { (it + 1).toByte() })

    @Test
    fun atomicPairedComputersPersistenceAndReload() {
        val dir = tempFolder.newFolder("runner-dir")
        val store = LocalComputerStore(dir)
        store.upsertPaired(
            fingerprint = fp1,
            name = "Mac Studio",
            pairedAt = "2026-12-20T00:00:00Z",
            relay = RelayRef(hostId = "42", origin = "https://runner.yeelinks.com.cn"),
            lan = DirectEndpoint("192.168.1.42", 41920),
            tailscale = DirectEndpoint("mac-studio.tail1234.ts.net", 41920),
        )
        assertTrue(File(dir, LocalComputerStore.FILE_NAME).exists())

        val reloaded = LocalComputerStore(dir)
        val entry = reloaded.get(fp1)
        assertNotNull(entry)
        assertEquals("Mac Studio", entry?.name)
        assertEquals(DirectEndpoint("192.168.1.42", 41920), entry?.lan?.endpoint)
        assertEquals(DirectEndpoint("mac-studio.tail1234.ts.net", 41920), entry?.tailscale?.endpoint)
        assertEquals("42", entry?.relay?.hostId)
        assertEquals(
            listOf(RouteKind.Lan, RouteKind.Tailscale, RouteKind.Relay),
            entry?.effectiveRoutes(RouteKind.defaultPriority(), signedIn = true),
        )
        assertEquals(
            listOf(RouteKind.Lan, RouteKind.Tailscale),
            entry?.effectiveRoutes(RouteKind.defaultPriority(), signedIn = false),
        )
    }

    @Test
    fun corruptPairedComputersJsonIsQuarantinedToDotBad() {
        val dir = tempFolder.newFolder("corrupt-dir")
        val target = File(dir, LocalComputerStore.FILE_NAME)
        target.writeText("{not-valid-json!!!")

        val store = LocalComputerStore(dir)
        assertTrue(store.current.computers.isEmpty())
        val bad = File(dir, LocalComputerStore.BAD_FILE_NAME)
        assertTrue(bad.exists())
        assertEquals("{not-valid-json!!!", bad.readText())
        assertFalse(target.exists())

        // Schema-invalid fingerprint also gets quarantined.
        target.writeText("""{"version":1,"computers":{"INVALID_FP":{"name":"Bad","pairedAt":"2026-12-20T00:00:00Z"}}}""")
        val reloaded = LocalComputerStore(dir)
        assertTrue(reloaded.current.computers.isEmpty())
        assertTrue(bad.exists())
        assertTrue(bad.readText().contains("INVALID_FP"))
    }

    @Test
    fun routeSwitchesPriorityReorderingAndTurnedOff() {
        val dir = tempFolder.newFolder("routes-dir")
        val store = LocalComputerStore(dir)
        store.upsertPaired(
            fingerprint = fp1,
            name = "Studio",
            pairedAt = "2026-12-20T00:00:00Z",
            relay = RelayRef("42", "https://runner.yeelinks.com.cn"),
            lan = DirectEndpoint("192.168.1.42", 41920),
            tailscale = DirectEndpoint("100.64.0.9", 41920),
        )

        store.setRouteOrder(fp1, listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay))
        assertEquals(
            listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay),
            store.get(fp1)?.effectiveRoutes(RouteKind.defaultPriority(), signedIn = true),
        )

        store.setRouteEnabled(fp1, RouteKind.Lan, enabled = false)
        assertEquals(
            listOf(RouteKind.Tailscale, RouteKind.Relay),
            store.get(fp1)?.effectiveRoutes(RouteKind.defaultPriority(), signedIn = true),
        )

        store.setTurnedOff(fp1, true)
        assertTrue(store.isTurnedOff(fp1))
        assertTrue(store.get(fp1)!!.effectiveRoutes(RouteKind.defaultPriority(), signedIn = true).isEmpty())

        // Turning a route back on clears turnedOff.
        store.setRouteEnabled(fp1, RouteKind.Lan, enabled = true)
        assertFalse(store.isTurnedOff(fp1))
        assertEquals(
            listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay),
            store.get(fp1)?.effectiveRoutes(RouteKind.defaultPriority(), signedIn = true),
        )
    }

    @Test
    fun relayMergeNeverOverwritesDirectEndpointsAndPerFingerprintKeysAreRetained() {
        val dir = tempFolder.newFolder("merge-dir")
        val store = LocalComputerStore(dir)
        val secretStore = InMemorySecretStore()

        val client1 = X25519KeyPair.generate()
        val host1 = X25519KeyPair.generate()
        val client2 = X25519KeyPair.generate()
        val host2 = X25519KeyPair.generate()

        secretStore.putHostKeys(PairedHostKeys.fromRaw(fp1, client1.privateKeyCopy(), host1.publicKeyCopy(), "2026-12-20T00:00:00Z"))
        secretStore.putHostKeys(PairedHostKeys.fromRaw(fp2, client2.privateKeyCopy(), host2.publicKeyCopy(), "2026-12-20T00:00:00Z"))
        assertEquals(setOf(fp1, fp2), secretStore.listHostKeyFingerprints())
        assertFalse(secretStore.getHostKeys(fp1).toString().contains(Fingerprint.encodeKey(client1.privateKeyCopy())))

        store.upsertPaired(
            fingerprint = fp1,
            name = "Studio",
            pairedAt = "2026-12-20T00:00:00Z",
            lan = DirectEndpoint("192.168.1.42", 41920),
        )
        store.mergeRelayHosts(
            origin = "https://runner.yeelinks.com.cn",
            relayHosts = listOf(
                Computer(
                    id = fp1,
                    relayHostId = "99",
                    name = "Studio Renamed",
                    fingerprint = fp1,
                    online = true,
                    lanEndpoint = DirectEndpoint("10.0.0.99", 41920),
                ),
            ),
            pairedKeyFingerprints = secretStore.listHostKeyFingerprints(),
            pairedAtLookup = { "2026-12-20T00:00:00Z" },
        )
        val merged = store.get(fp1)!!
        assertEquals("99", merged.relay?.hostId)
        assertEquals("Studio Renamed", merged.name)
        // Direct LAN endpoint was NOT overwritten by relay listing.
        assertEquals(DirectEndpoint("192.168.1.42", 41920), merged.lan?.endpoint)

        // Welcome metadata updates auto-learned endpoints but never overwrites manual endpoints.
        store.recordWelcomeMetadata(
            fingerprint = fp1,
            name = "Studio Live",
            platform = "macos",
            runnerVersion = "0.22.0",
            lan = DirectEndpoint("192.168.1.99", 41920),
            tailscale = DirectEndpoint("100.64.0.10", 41920),
        )
        val afterWelcome = store.get(fp1)!!
        assertEquals(DirectEndpoint("192.168.1.42", 41920), afterWelcome.lan?.endpoint)
        assertEquals(DirectEndpoint("100.64.0.10", 41920), afterWelcome.tailscale?.endpoint)
        assertEquals(true, afterWelcome.tailscale?.autoLearned)

        // PreferencesStore atomic persistence
        val prefs = PreferencesStore(dir, defaultDeviceName = "Fold 8")
        prefs.setDefaultRoutePriority(listOf(RouteKind.Tailscale, RouteKind.Lan))
        prefs.setKeepAliveEnabled(true)
        val prefsReloaded = PreferencesStore(dir)
        assertEquals(listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay), prefsReloaded.current.defaultRoutePriority)
        assertTrue(prefsReloaded.current.keepAliveEnabled)
        assertEquals("Fold 8", prefsReloaded.current.deviceName)
    }

    @Test
    fun encryptedVaultPreservesCiphertextAndBlocksClobberOnTransientKeystoreFailure(): Unit = runBlocking {
        val dir = tempFolder.newFolder("vault-dir")
        var keystoreUnavailable = false
        val fakeCipher = object : VaultCipher {
            override fun encrypt(plaintext: ByteArray): ByteArray {
                if (keystoreUnavailable) throw GeneralSecurityException("Keystore temporarily locked")
                return ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor 0x5a).toByte() }
            }

            override fun decrypt(ciphertext: ByteArray): ByteArray {
                if (keystoreUnavailable) throw GeneralSecurityException("Keystore temporarily locked")
                return ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor 0x5a).toByte() }
            }
        }
        val vault = EncryptedVaultSecretStore(dir, fakeCipher)
        val fakeHost = FakeRunnerHost()
        val clientKey = X25519KeyPair.generate()
        fakeHost.allowedClientKeys.add(Fingerprint.encodeKey(clientKey.publicKeyCopy()))
        val savedKeys = PairedHostKeys.fromRaw(
            fakeHost.fingerprint,
            clientKey.privateKeyCopy(),
            fakeHost.hostKeyPair.publicKeyCopy(),
            "2026-12-20T00:00:00Z",
        )
        val savedCred = AccountCredential("https://runner.example", "10", Secret("rcc_" + "a".repeat(43)), Account("jason", "Jason"))
        val pending = PendingSignOut("https://runner.example", Secret("rcc_" + "b".repeat(43)))

        vault.putHostKeys(savedKeys)
        vault.putAccountCredential(savedCred)
        vault.addPendingSignOut(pending)

        assertTrue(vault.vaultFile.exists())
        val originalCiphertext = vault.vaultFile.readBytes()

        // Simulate transient Keystore failure: reads & writes fail with SecretStoreUnavailableException
        // WITHOUT deleting, quarantining, or clobbering existing ciphertext!
        keystoreUnavailable = true
        assertTrue(runCatching { vault.getHostKeys(fakeHost.fingerprint) }.exceptionOrNull() is SecretStoreUnavailableException)
        assertTrue(runCatching { vault.putHostKeys(savedKeys.copy(fingerprint = fp2)) }.exceptionOrNull() is SecretStoreUnavailableException)
        assertTrue(vault.vaultFile.exists())
        assertArrayEquals(originalCiphertext, vault.vaultFile.readBytes())

        // AccountStore initialization recovers gracefully without crashing startup.
        val httpCalls = AtomicInteger(0)
        var forceList401 = false
        val recordingHttp = object : JsonHttpClient {
            override suspend fun postJson(url: String, bodyJson: String, bearerToken: Secret?): Result<HttpJsonResponse> {
                httpCalls.incrementAndGet()
                return if (forceList401) {
                    Result.success(HttpJsonResponse(401, """{"code":"unauthenticated","message":"revoked"}"""))
                } else {
                    Result.success(HttpJsonResponse(200, """{"hosts":[]}"""))
                }
            }
        }
        val accountStore = AccountStore(vault, AccountService(recordingHttp))
        assertTrue(accountStore.state.value is AccountState.SignedOut)
        assertNotNull((accountStore.state.value as AccountState.SignedOut).lastError)

        // Once Keystore recovers, every pairing, credential, and pending revocation reads back intact,
        // YET while AccountStore still publishes SignedOut, refreshHosts makes ZERO Hub calls and
        // Hosts makes ZERO Relay dials until explicitly signed in or restored!
        keystoreUnavailable = false
        assertEquals(savedKeys, vault.getHostKeys(fakeHost.fingerprint))
        assertEquals(savedCred, vault.getAccountCredential())
        assertEquals(listOf(pending), vault.getPendingSignOuts())

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val relayDials = AtomicInteger(0)
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult {
                    if (request.url.contains("/relay/client")) relayDials.incrementAndGet()
                    return WebSocketDialResult.Connected(
                        fakeHost.acceptConnection(scope),
                        if (request.url.contains("/relay/client")) RELAY_CLIENT_SUBPROTOCOL else null,
                    )
                }
            }
            val localStore = LocalComputerStore(tempFolder.newFolder("vault-local")).apply {
                upsertPaired(
                    fingerprint = fakeHost.fingerprint,
                    name = "Studio",
                    pairedAt = "2026-12-20T00:00:00Z",
                    relay = RelayRef("42", "https://runner.example"),
                )
            }
            val prefs = PreferencesStore(tempFolder.newFolder("vault-prefs"))
            val hosts = Hosts(vault, localStore, accountStore, prefs, dialer, scope, closeSettleTimeoutMs = 50L)

            assertNull(accountStore.currentCredential())
            assertEquals(emptyList<Computer>(), accountStore.refreshHosts().getOrThrow())
            assertEquals("SignedOut must make 0 Hub list calls after vault recovery", 0, httpCalls.get())
            assertTrue(hosts.openHost(fakeHost.fingerprint).isFailure)
            assertEquals("SignedOut must make 0 Relay dials after vault recovery", 0, relayDials.get())

            // Explicit restore transitions back to SignedIn and re-enables Hub + Relay.
            assertTrue(accountStore.restoreSavedSession())
            assertTrue(accountStore.state.value is AccountState.SignedIn)
            accountStore.refreshHosts().getOrThrow()
            assertEquals(1, httpCalls.get())
            hosts.openHost(fakeHost.fingerprint).getOrThrow()
            assertEquals(1, relayDials.get())
            hosts.openHost(null)

            // Failed vault delete on 401 still transitions to SignedOut and sends 0 Hub/Relay requests after recovery.
            keystoreUnavailable = true
            forceList401 = true
            assertTrue(accountStore.refreshHosts().isFailure)
            assertTrue(accountStore.state.value is AccountState.SignedOut)
            assertEquals(2, httpCalls.get())

            keystoreUnavailable = false
            forceList401 = false
            assertNotNull("Credential stayed on disk because delete failed during outage", vault.getAccountCredential())
            assertNull(accountStore.currentCredential())
            assertEquals(emptyList<Computer>(), accountStore.refreshHosts().getOrThrow())
            assertEquals("SignedOut must make 0 Hub calls after failed 401 delete", 2, httpCalls.get())
            assertTrue(hosts.openHost(fakeHost.fingerprint).isFailure)
            assertEquals("SignedOut must make 0 Relay dials after failed 401 delete", 1, relayDials.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun forgetComputerDeletesKeysFirstAndPreventsSyncResurrectionAfterRetry(): Unit = runBlocking {
        val dir = tempFolder.newFolder("forget-vault")
        var keystoreUnavailable = false
        val fakeCipher = object : VaultCipher {
            override fun encrypt(plaintext: ByteArray): ByteArray {
                if (keystoreUnavailable) throw GeneralSecurityException("Keystore locked")
                return ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor 0x33).toByte() }
            }

            override fun decrypt(ciphertext: ByteArray): ByteArray {
                if (keystoreUnavailable) throw GeneralSecurityException("Keystore locked")
                return ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor 0x33).toByte() }
            }
        }
        val vault = EncryptedVaultSecretStore(dir, fakeCipher)
        val clientKey = X25519KeyPair.generate()
        val hostKey = X25519KeyPair.generate()
        val fp = Fingerprint.derive(hostKey.publicKeyCopy())
        vault.putHostKeys(PairedHostKeys.fromRaw(fp, clientKey.privateKeyCopy(), hostKey.publicKeyCopy(), "2026-12-20T00:00:00Z"))
        vault.putAccountCredential(AccountCredential("https://runner.example", "10", Secret("rcc_" + "c".repeat(43)), Account("jason", "Jason")))

        val hubHttp = object : JsonHttpClient {
            override suspend fun postJson(url: String, bodyJson: String, bearerToken: Secret?): Result<HttpJsonResponse> =
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"hosts":[{"id":"42","name":"Studio","fingerprint":"$fp","online":true}]}""",
                    ),
                )
        }
        val accountStore = AccountStore(vault, AccountService(hubHttp))
        val localStore = LocalComputerStore(tempFolder.newFolder("forget-local")).apply {
            upsertPaired(fp, "Studio", "2026-12-20T00:00:00Z", relay = RelayRef("42", "https://runner.example"))
        }
        val prefs = PreferencesStore(tempFolder.newFolder("forget-prefs"))
        val unusedDialer = object : WebSocketDialer {
            override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult = error("unused")
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val hosts = Hosts(vault, localStore, accountStore, prefs, unusedDialer, scope)

            // 1. Keystore failure during forget surfaces failure and retains retryable local row.
            keystoreUnavailable = true
            val firstAttempt = hosts.forgetComputer(fp)
            assertTrue(firstAttempt.isFailure)
            assertTrue(firstAttempt.exceptionOrNull() is SecretStoreUnavailableException)
            assertNotNull("Local entry must stay retryable when key deletion fails", localStore.get(fp))

            // 2. Recover Keystore, retry forget -> succeeds and removes both key and local row.
            keystoreUnavailable = false
            hosts.forgetComputer(fp).getOrThrow()
            assertNull(localStore.get(fp))
            assertNull(vault.getHostKeys(fp))

            // 3. Subsequent Hub directory sync must NOT recreate the forgotten computer as paired!
            hosts.syncAccountHosts().getOrThrow()
            assertNull(localStore.get(fp))
            val projected = withTimeout(1_000L) {
                hosts.computers.first { list -> list.any { it.fingerprint == fp && !it.paired } }
            }.single { it.fingerprint == fp }
            assertFalse(projected.paired)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun upsertPairedCanonicalizesRelayOriginSoReloadNeverQuarantines() {
        val dir = tempFolder.newFolder("canon-origin-dir")
        val store = LocalComputerStore(dir)
        store.upsertPaired(
            fingerprint = fp1,
            name = "Studio",
            pairedAt = "2026-12-20T00:00:00Z",
            relay = RelayRef(hostId = "42", origin = "https://Runner.Example:443/"),
        )
        assertEquals("https://runner.example", store.get(fp1)?.relay?.origin)

        val reloaded = LocalComputerStore(dir)
        assertNotNull(reloaded.get(fp1))
        assertFalse(File(dir, LocalComputerStore.BAD_FILE_NAME).exists())
    }
}
