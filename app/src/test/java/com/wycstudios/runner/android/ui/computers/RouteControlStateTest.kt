package com.wycstudios.runner.android.ui.computers

import com.wycstudios.runner.android.models.Account
import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.ComputerRoutePolicy
import com.wycstudios.runner.android.models.DirectEndpoint
import com.wycstudios.runner.android.models.DirectEndpointTestResult
import com.wycstudios.runner.android.models.DirectProbeFailureKind
import com.wycstudios.runner.android.models.DirectRouteDiagnostic
import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.PairingLink
import com.wycstudios.runner.android.models.RouteKind
import com.wycstudios.runner.android.models.Secret
import com.wycstudios.runner.android.models.companion.ActionKind
import com.wycstudios.runner.android.models.companion.ActionRequest
import com.wycstudios.runner.android.models.companion.ActionTarget
import com.wycstudios.runner.android.models.companion.ClientMessage
import com.wycstudios.runner.android.models.companion.CompanionJson
import com.wycstudios.runner.android.models.companion.HostMessage
import com.wycstudios.runner.android.models.companion.ResultMessage
import com.wycstudios.runner.android.models.companion.Welcome
import com.wycstudios.runner.android.services.account.AccountService
import com.wycstudios.runner.android.services.account.HttpJsonResponse
import com.wycstudios.runner.android.services.account.JsonHttpClient
import com.wycstudios.runner.android.services.channel.X25519KeyPair
import com.wycstudios.runner.android.services.connection.HostConnectionState
import com.wycstudios.runner.android.services.connection.WebSocketDialRequest
import com.wycstudios.runner.android.services.connection.WebSocketDialResult
import com.wycstudios.runner.android.services.connection.WebSocketDialer
import com.wycstudios.runner.android.services.keystore.AccountCredential
import com.wycstudios.runner.android.services.keystore.LocalComputerStore
import com.wycstudios.runner.android.services.keystore.PairedHostKeys
import com.wycstudios.runner.android.stores.AccountStore
import com.wycstudios.runner.android.stores.Hosts
import com.wycstudios.runner.android.stores.LOCAL_NETWORK_PERMISSION_ERROR
import com.wycstudios.runner.android.stores.LocalNetworkPermissionRequiredException
import com.wycstudios.runner.android.stores.PreferencesStore
import com.wycstudios.runner.android.testsupport.FakeRunnerHost
import com.wycstudios.runner.android.testsupport.InMemorySecretStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.ConnectException
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class RouteControlStateTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val unusedHttp = object : JsonHttpClient {
        override suspend fun postJson(url: String, bodyJson: String, bearerToken: Secret?): Result<HttpJsonResponse> =
            error("Unused")
    }

    private fun makeSecret(fill: Byte): Secret =
        Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24) { fill }))

    private fun pairKeysFor(host: FakeRunnerHost): PairedHostKeys {
        val clientPair = X25519KeyPair.generate()
        host.allowedClientKeys.add(Fingerprint.encodeKey(clientPair.publicKeyCopy()))
        return PairedHostKeys.fromRaw(
            fingerprint = host.fingerprint,
            clientPrivateKey = clientPair.privateKeyCopy(),
            hostPublicKey = host.hostKeyPair.publicKeyCopy(),
            pairedAt = "2026-12-20T00:00:00Z",
        )
    }

    @Test
    fun moveRouteReordersCleanlyAndHandlesBounds() {
        val base = listOf(RouteKind.Lan, RouteKind.Tailscale, RouteKind.Relay)
        assertEquals(
            listOf(RouteKind.Tailscale, RouteKind.Relay, RouteKind.Lan),
            RouteControlProjector.moveRoute(base, fromIndex = 0, toIndex = 2),
        )
        assertEquals(
            listOf(RouteKind.Relay, RouteKind.Lan, RouteKind.Tailscale),
            RouteControlProjector.moveRoute(base, fromIndex = 2, toIndex = 0),
        )
        assertEquals(base, RouteControlProjector.moveRoute(base, fromIndex = -1, toIndex = 1))
        assertEquals(base, RouteControlProjector.moveRoute(base, fromIndex = 1, toIndex = 99))
    }

    @Test
    fun projectRoutesReflectsOrderDisabledDiagnosticsPermissionAndTurnedOff() {
        val computer = Computer(
            id = "fp",
            fingerprint = "2f4b 9d01 38ac 1232 931f",
            name = "Mac Studio",
            paired = true,
            relayConfigured = true,
            lanEndpoint = DirectEndpoint("192.168.1.42", 41920),
            tailscaleEndpoint = DirectEndpoint("mac-studio.tail1a2b.ts.net", 41920),
            tailscaleDiagnostic = DirectRouteDiagnostic(
                kind = DirectProbeFailureKind.TimedOut,
                endpoint = DirectEndpoint("mac-studio.tail1a2b.ts.net", 41920),
                failedAt = "2026-12-20T00:00:00Z",
            ),
            routeOverride = ComputerRoutePolicy(
                useDefault = false,
                order = listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay),
                disabled = listOf(RouteKind.Relay),
                turnedOff = false,
            ),
        )

        val connected = HostConnectionState.Connected(
            route = RouteKind.Lan,
            welcome = Welcome(1, "Mac Studio", "0.22.0", "macos"),
            rttMs = 2,
        )
        val proj = RouteControlProjector.project(
            computer = computer,
            activeConnectionState = connected,
            globalDefaultPriority = RouteKind.defaultPriority(),
            isSignedIn = true,
            hasLanPermission = true,
        )

        assertEquals(listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay), proj.orderedRoutes)
        assertTrue(proj.hasCustomPolicy)
        assertFalse(proj.isTurnedOff)

        val tsRow = proj.rows[0]
        assertEquals("Timed out", tsRow.badgeText)
        assertTrue(tsRow.badgeWarning)
        assertTrue(tsRow.enabled)

        val lanRow = proj.rows[1]
        assertEquals("2 ms", lanRow.badgeText)
        assertTrue(lanRow.badgeActive)
        assertTrue(lanRow.enabled)

        val previous = computer.copy(activeRoute = RouteKind.Tailscale, activeRttMs = 250)
        val upgrading = connected.copy(rttMs = null)
        val pending = RouteControlProjector.project(previous, upgrading, RouteKind.defaultPriority(), isSignedIn = true)
        assertEquals("Active", pending.rows.first { it.kind == RouteKind.Lan }.badgeText)
        assertNull(ComputersMapProjector.project(listOf(previous), previous.fingerprint, upgrading).activeNode!!.rttMs)

        val relayRow = proj.rows[2]
        assertEquals("Off", relayRow.badgeText)
        assertFalse(relayRow.enabled)

        // Missing LAN permission marks LAN row with warning badge without affecting Tailscale.
        val noPermProj = RouteControlProjector.project(
            computer = computer,
            activeConnectionState = null,
            globalDefaultPriority = RouteKind.defaultPriority(),
            isSignedIn = true,
            hasLanPermission = false,
        )
        val lanNoPerm = noPermProj.rows.first { it.kind == RouteKind.Lan }
        assertEquals("Permission", lanNoPerm.badgeText)
        assertTrue(lanNoPerm.badgeWarning)

        // Turned off disables every route row visually and marks isTurnedOff.
        val turnedOffProj = RouteControlProjector.project(
            computer = computer.copy(routeOverride = ComputerRoutePolicy(turnedOff = true)),
            activeConnectionState = null,
            globalDefaultPriority = RouteKind.defaultPriority(),
            isSignedIn = false,
        )
        assertTrue(turnedOffProj.isTurnedOff)
        assertTrue(turnedOffProj.rows.all { !it.enabled && it.badgeText == "Off" })
    }

    @Test
    fun computersMapClassifiesByActualConnectivityNotSelection() {
        val selectedTurnedOff = Computer(
            id = "fp-1",
            fingerprint = "2f4b 9d01 38ac 1232 931f",
            name = "TurnedOff Mac",
            paired = true,
            online = false,
            availableRoutes = listOf(RouteKind.Lan),
            lanEndpoint = DirectEndpoint("192.168.1.42", 41920),
            routeOverride = ComputerRoutePolicy(turnedOff = true),
        )
        val relayOnlyWithFailedLan = Computer(
            id = "fp-2",
            fingerprint = "91a4 7b0e 44cd 8821 0f3a",
            name = "MacBook Pro",
            paired = true,
            online = true,
            relayConfigured = true,
            availableRoutes = listOf(RouteKind.Lan, RouteKind.Relay),
            activeRoute = null, // direct LAN probe failed; only Relay says online
            lanEndpoint = DirectEndpoint("192.168.1.99", 41920),
            lanDiagnostic = DirectRouteDiagnostic(
                DirectProbeFailureKind.TimedOut,
                DirectEndpoint("192.168.1.99", 41920),
                "2026-12-20T00:00:00Z",
            ),
        )
        val offlineHost = Computer(
            id = "fp-3",
            fingerprint = "aaaa bbbb cccc dddd eeee",
            name = "Windows PC",
            paired = true,
            online = false,
            availableRoutes = listOf(RouteKind.Lan),
        )
        val unpairedOnline = Computer(
            id = "fp-4",
            fingerprint = "1111 2222 3333 4444 5555",
            name = "Studio Linux",
            paired = false,
            online = true,
            relayConfigured = true,
            relayHostId = "99",
        )

        val projection = ComputersMapProjector.project(
            computers = listOf(selectedTurnedOff, relayOnlyWithFailedLan, offlineHost, unpairedOnline),
            openHostFingerprint = selectedTurnedOff.fingerprint,
            activeConnection = HostConnectionState.Disconnected,
        )

        // Selected Turned-off host goes to offline tray, NOT reachableNodes.
        assertNull(projection.activeNode)
        assertEquals(listOf("TurnedOff Mac", "Windows PC"), projection.offlineComputers.map { it.name })
        assertEquals(listOf("MacBook Pro", "Studio Linux"), projection.reachableNodes.map { it.computer.name })

        // Relay-only standby host with failed LAN never claims LAN.
        val mbpNode = projection.reachableNodes.first { it.computer.name == "MacBook Pro" }
        assertEquals(MapNodeRole.Standby, mbpNode.role)
        assertEquals(RouteKind.Relay, mbpNode.route)
    }

    @Test
    fun hostsRouteResetAndHostStoreCompanionActionsWorkEndToEnd(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val host = FakeRunnerHost(
                onClientMessage = { msg, reply ->
                    when (msg) {
                        is ClientMessage.Action -> when (val act = msg.request) {
                            is ActionRequest.Folders -> reply(
                                HostMessage.Result(
                                    ResultMessage(
                                        act.id,
                                        CompanionJson.parseToJsonElement(
                                            """{"path":"/Users/dev","parent":"/Users","folders":["runner","quill"]}""",
                                        ),
                                    ),
                                ),
                            )
                            is ActionRequest.StartChat -> reply(
                                HostMessage.Result(
                                    ResultMessage(act.id, CompanionJson.parseToJsonElement("""{"session":"s-chat-1"}""")),
                                ),
                            )
                            is ActionRequest.StartShell -> reply(
                                HostMessage.Result(
                                    ResultMessage(act.id, CompanionJson.parseToJsonElement("""{"session":"s-shell-1"}""")),
                                ),
                            )
                            is ActionRequest.StartMission -> reply(
                                HostMessage.Result(
                                    ResultMessage(act.id, CompanionJson.parseToJsonElement("""{"mission":"m-1"}""")),
                                ),
                            )
                            is ActionRequest.CreateProject -> reply(
                                HostMessage.Result(
                                    ResultMessage(act.id, CompanionJson.parseToJsonElement("""{"project":"p-1"}""")),
                                ),
                            )
                            else -> reply(HostMessage.Result(ResultMessage(act.id, JsonNull)))
                        }
                        else -> msg.requestId()?.let { reply(HostMessage.Result(ResultMessage(it, JsonNull))) }
                    }
                },
            )
            val secrets = InMemorySecretStore()
            secrets.putHostKeys(pairKeysFor(host))
            val dataDir = tempFolder.newFolder("hosts-actions")
            val localStore = LocalComputerStore(dataDir)
            localStore.upsertPaired(
                fingerprint = host.fingerprint,
                name = "Studio",
                pairedAt = "2026-12-20T00:00:00Z",
                lan = DirectEndpoint("192.168.1.42", 41920),
            )
            val prefs = PreferencesStore(dataDir)
            val accountStore = AccountStore(secrets, AccountService(unusedHttp))
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult =
                    WebSocketDialResult.Connected(host.acceptConnection(scope))
            }
            val hosts = Hosts(secrets, localStore, accountStore, prefs, dialer, scope)

            assertTrue(hosts.openHost(host.fingerprint).isSuccess)
            val store = hosts.hostStoreFor(host.fingerprint)

            val folders = store.listFolders().getOrThrow()
            assertEquals("/Users/dev", folders.path)
            assertEquals(listOf("runner", "quill"), folders.folders)

            assertEquals("s-chat-1", store.startChat(runtime = "claude", project = "p-1").getOrThrow().session)
            assertEquals("s-shell-1", store.startShell(project = "p-1").getOrThrow().session)
            assertEquals("m-1", store.startMission(crew = "neon trio", title = "Ship M2").getOrThrow().mission)
            assertEquals("p-1", store.createProject(name = "runner", path = "/Users/dev/runner").getOrThrow().project)
            assertTrue(store.renameTarget(ActionTarget(ActionKind.Tab, "t1"), "Renamed").isSuccess)
            assertTrue(store.pinTarget(ActionTarget(ActionKind.Tab, "t1"), true).isSuccess)
            assertTrue(store.stopSession("s-chat-1").isSuccess)
            assertTrue(store.resumeSession("s-chat-1").isSuccess)
            assertTrue(store.archiveTarget(ActionTarget(ActionKind.Tab, "t1")).isSuccess)

            hosts.reorderRoutes(host.fingerprint, listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay))
            assertEquals(
                listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay),
                localStore.get(host.fingerprint)?.routeOverride?.order,
            )
            hosts.setTurnedOff(host.fingerprint, true)
            assertTrue(localStore.isTurnedOff(host.fingerprint))
            assertEquals(null, hosts.activeHostClient())

            hosts.resetRoutePolicy(host.fingerprint)
            assertFalse(localStore.isTurnedOff(host.fingerprint))
            assertEquals(null, localStore.get(host.fingerprint)?.routeOverride)
            val connectedState = withTimeout(5_000L) {
                hosts.activeConnectionState.first { it.second is HostConnectionState.Connected }
            }
            assertEquals(host.fingerprint, connectedState.first)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun lanPermissionGateBlocksLanWithoutDialingWhileKeepingTailscaleUsable(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val host = FakeRunnerHost(welcome = Welcome(1, "Studio", "0.22.0", "macos"))
            val secret = makeSecret(0x41)
            host.pairingSecret = secret.value
            val secrets = InMemorySecretStore()
            val dataDir = tempFolder.newFolder("lan-perm-gate")
            val localStore = LocalComputerStore(dataDir)
            val prefs = PreferencesStore(dataDir)
            val accountStore = AccountStore(secrets, AccountService(unusedHttp))

            val dialedUrls = CopyOnWriteArrayList<String>()
            val lanGranted = AtomicBoolean(false)
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult {
                    dialedUrls.add(request.url)
                    return WebSocketDialResult.Connected(host.acceptConnection(scope))
                }
            }
            val hosts = Hosts(
                secretStore = secrets,
                localStore = localStore,
                accountStore = accountStore,
                preferencesStore = prefs,
                dialer = dialer,
                scope = scope,
                canUseLan = { lanGranted.get() },
            )

            // LAN-only pairing link fails immediately without dialing when LAN permission is denied.
            val lanOnlyLink = PairingLink(
                fingerprint = host.fingerprint,
                secret = secret,
                name = "Studio",
                lan = "192.168.1.42",
            )
            val deniedRes = hosts.pairWithLink(lanOnlyLink)
            assertTrue(deniedRes.exceptionOrNull() is LocalNetworkPermissionRequiredException)
            assertTrue(dialedUrls.isEmpty())

            // LAN+Tailscale link skips LAN and succeeds over Tailscale while preserving the saved LAN endpoint.
            val dualLink = PairingLink(
                fingerprint = host.fingerprint,
                secret = secret,
                name = "Studio",
                lan = "192.168.1.42",
                tailscale = "studio.tail.ts.net",
            )
            val tsPair = hosts.pairWithLink(dualLink)
            assertTrue(tsPair.isSuccess)
            assertEquals(listOf("ws://studio.tail.ts.net:41920/runner/v1/channel"), dialedUrls)
            assertEquals(DirectEndpoint("192.168.1.42", 41920), localStore.get(host.fingerprint)?.lan?.endpoint)

            // Direct LAN endpoint probe is also blocked without dialing while permission is denied.
            val probeDenied = hosts.testDirectEndpoint(host.fingerprint, RouteKind.Lan, "192.168.1.42", 41920)
            assertTrue(probeDenied is DirectEndpointTestResult.Failed)
            assertEquals(LOCAL_NETWORK_PERMISSION_ERROR, (probeDenied as DirectEndpointTestResult.Failed).message)
            assertEquals(1, dialedUrls.size)

            // Once granted, permission-granted hook upgrades/probes LAN seamlessly.
            lanGranted.set(true)
            hosts.requestOnLocalNetworkPermissionGranted().join()
            val upgraded = withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    val conn = it.second as? HostConnectionState.Connected
                    conn != null && conn.route == RouteKind.Lan
                }
            }
            assertEquals(host.fingerprint, upgraded.first)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun appScopedHostTransitionCompletesDelayedDialWithoutCancelling(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val host = FakeRunnerHost(welcome = Welcome(1, "DelayedHost", "0.22.0", "macos"))
            val secrets = InMemorySecretStore()
            secrets.putHostKeys(pairKeysFor(host))
            val dataDir = tempFolder.newFolder("delayed-dial")
            val localStore = LocalComputerStore(dataDir)
            localStore.upsertPaired(
                fingerprint = host.fingerprint,
                name = "DelayedHost",
                pairedAt = "2026-12-20T00:00:00Z",
                lan = DirectEndpoint("192.168.1.50", 41920),
            )
            val prefs = PreferencesStore(dataDir)
            val accountStore = AccountStore(secrets, AccountService(unusedHttp))
            val dialStarted = CompletableDeferred<Unit>()
            val allowDialFinish = CompletableDeferred<Unit>()
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult {
                    dialStarted.complete(Unit)
                    allowDialFinish.await()
                    return WebSocketDialResult.Connected(host.acceptConnection(scope))
                }
            }
            val hosts = Hosts(secrets, localStore, accountStore, prefs, dialer, scope)

            // Calling requestEnsureOpenHost multiple times does not cancel the in-flight open.
            val firstJob = hosts.requestEnsureOpenHost()
            withTimeout(3_000L) { dialStarted.await() }
            assertEquals(host.fingerprint, hosts.openSessionsHost.value)
            val secondJob = hosts.requestEnsureOpenHost()
            assertTrue(firstJob.isActive)
            assertEquals(firstJob, secondJob)

            allowDialFinish.complete(Unit)
            firstJob.join()
            val connected = withTimeout(5_000L) {
                hosts.activeConnectionState.first { it.second is HostConnectionState.Connected }
            }
            assertEquals(host.fingerprint, connected.first)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun failedPairingRestoresPreviousHostAndRepairRespectsDisabledOrTurnedOffPolicy(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val hostA = FakeRunnerHost(welcome = Welcome(1, "Host A", "0.22.0", "macos"))
            val hostB = FakeRunnerHost(welcome = Welcome(1, "Host B", "0.22.0", "linux"))
            val secretA = makeSecret(0x11)
            val secretB = makeSecret(0x22)
            hostA.pairingSecret = secretA.value
            hostB.pairingSecret = secretB.value

            val secrets = InMemorySecretStore()
            secrets.putAccountCredential(
                AccountCredential(
                    origin = "https://runner.example",
                    clientId = "client-1",
                    credential = Secret("rhc_" + "a".repeat(43)),
                    account = Account("dev", "Dev"),
                ),
            )
            val dataDir = tempFolder.newFolder("pair-rollback")
            val localStore = LocalComputerStore(dataDir)
            val prefs = PreferencesStore(dataDir)
            val accountStore = AccountStore(secrets, AccountService(unusedHttp))

            val failHostB = AtomicBoolean(true)
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult = when {
                    request.url.contains("192.168.1.10") || request.url.contains("host-a.ts.net") ->
                        WebSocketDialResult.Connected(hostA.acceptConnection(scope))
                    request.url.contains("192.168.1.20") || request.url.contains("host=202") ->
                        if (failHostB.get()) WebSocketDialResult.Failed(ConnectException("Refused"), DirectProbeFailureKind.ConnectionRefused)
                        else WebSocketDialResult.Connected(hostB.acceptConnection(scope))
                    else -> WebSocketDialResult.Failed(ConnectException("Unknown"), DirectProbeFailureKind.Unreachable)
                }
            }
            val hosts = Hosts(secrets, localStore, accountStore, prefs, dialer, scope)

            // 1. First pairing failure (when no prior host exists) clears openSessionsHost to null.
            val badFirstLink = PairingLink(hostB.fingerprint, secretB, name = "Host B", lan = "192.168.1.20")
            assertTrue(hosts.pairWithLink(badFirstLink).isFailure)
            assertNull(hosts.openSessionsHost.value)

            // 2. Pair Host A successfully.
            val linkA = PairingLink(
                fingerprint = hostA.fingerprint,
                secret = secretA,
                name = "Host A",
                lan = "192.168.1.10",
                tailscale = "host-a.ts.net",
            )
            assertTrue(hosts.pairWithLink(linkA).isSuccess)
            assertEquals(hostA.fingerprint, hosts.openSessionsHost.value)
            withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    it.first == hostA.fingerprint && it.second is HostConnectionState.Connected
                }
            }

            // 3. Failed second link pairing for Host B restores Host A selection & reconnects Host A.
            assertTrue(hosts.pairWithLink(badFirstLink).isFailure)
            assertEquals(hostA.fingerprint, hosts.openSessionsHost.value)
            withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    it.first == hostA.fingerprint && it.second is HostConnectionState.Connected
                }
            }

            // 4. Failed second Relay PIN pairing for Host B also restores Host A selection & reconnects Host A.
            assertTrue(
                hosts.pairWithRelayPin(
                    fingerprint = hostB.fingerprint,
                    relayHostId = "202",
                    pin = "123456",
                    origin = "https://runner.example",
                    displayName = "Host B",
                ).isFailure,
            )
            assertEquals(hostA.fingerprint, hosts.openSessionsHost.value)
            withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    it.first == hostA.fingerprint && it.second is HostConnectionState.Connected
                }
            }

            // 5. Successful re-pair on a Turned-off host saves keys/routes but does NOT keep a live client.
            hosts.setTurnedOff(hostA.fingerprint, true)
            assertNull(hosts.activeHostClient())
            val repairLinkA = PairingLink(
                fingerprint = hostA.fingerprint,
                secret = secretA,
                name = "Host A",
                lan = "192.168.1.10",
                tailscale = "host-a.ts.net",
            )
            assertTrue(hosts.pairWithLink(repairLinkA).isSuccess)
            assertTrue(localStore.isTurnedOff(hostA.fingerprint))
            assertNull(hosts.activeHostClient())

            // 6. Successful re-pair over a disabled LAN route closes LAN and switches to allowed Tailscale.
            hosts.setTurnedOff(hostA.fingerprint, false)
            hosts.setRouteEnabled(hostA.fingerprint, RouteKind.Lan, enabled = false)
            val lanOnlyRepair = PairingLink(
                fingerprint = hostA.fingerprint,
                secret = secretA,
                name = "Host A",
                lan = "192.168.1.10",
            )
            assertTrue(hosts.pairWithLink(lanOnlyRepair).isSuccess)
            val settled = withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    val conn = it.second as? HostConnectionState.Connected
                    it.first == hostA.fingerprint && conn != null && conn.route == RouteKind.Tailscale
                }
            }
            assertEquals(RouteKind.Tailscale, (settled.second as HostConnectionState.Connected).route)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancelledPairingRestoresPreviousHostWithoutStuckConnecting(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val hostA = FakeRunnerHost(welcome = Welcome(1, "Host A", "0.22.0", "macos"))
            val hostB = FakeRunnerHost(welcome = Welcome(1, "Host B", "0.22.0", "linux"))
            val secretA = makeSecret(0x31)
            val secretB = makeSecret(0x32)
            hostA.pairingSecret = secretA.value
            hostB.pairingSecret = secretB.value

            val secrets = InMemorySecretStore()
            val dataDir = tempFolder.newFolder("pair-cancel")
            val localStore = LocalComputerStore(dataDir)
            val prefs = PreferencesStore(dataDir)
            val accountStore = AccountStore(secrets, AccountService(unusedHttp))

            val hostBDialStarted = CompletableDeferred<Unit>()
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult {
                    if (request.url.contains("192.168.1.10")) {
                        return WebSocketDialResult.Connected(hostA.acceptConnection(scope))
                    }
                    hostBDialStarted.complete(Unit)
                    delay(60_000L)
                    return WebSocketDialResult.Failed(ConnectException("Timeout"), DirectProbeFailureKind.TimedOut)
                }
            }
            val hosts = Hosts(secrets, localStore, accountStore, prefs, dialer, scope)

            val linkA = PairingLink(hostA.fingerprint, secretA, name = "Host A", lan = "192.168.1.10")
            assertTrue(hosts.pairWithLink(linkA).isSuccess)

            val linkB = PairingLink(hostB.fingerprint, secretB, name = "Host B", lan = "192.168.1.20")
            val pairingJob = async { hosts.pairWithLink(linkB) }
            withTimeout(3_000L) { hostBDialStarted.await() }
            pairingJob.cancel()
            runCatching { pairingJob.await() }

            assertEquals(hostA.fingerprint, hosts.openSessionsHost.value)
            val reconnected = withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    it.first == hostA.fingerprint && it.second is HostConnectionState.Connected
                }
            }
            assertEquals(hostA.fingerprint, reconnected.first)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun delayedOpenPlusReorderAndRapidSwitchesSerializeWithoutCancellingOrDroppingWrites(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val host = FakeRunnerHost(welcome = Welcome(1, "Studio", "0.22.0", "macos"))
            val secrets = InMemorySecretStore()
            secrets.putHostKeys(pairKeysFor(host))
            val dataDir = tempFolder.newFolder("serial-intents")
            val localStore = LocalComputerStore(dataDir)
            localStore.upsertPaired(
                fingerprint = host.fingerprint,
                name = "Studio",
                pairedAt = "2026-12-20T00:00:00Z",
                lan = DirectEndpoint("192.168.1.42", 41920),
                tailscale = DirectEndpoint("studio.tail.ts.net", 41920),
            )
            val prefs = PreferencesStore(dataDir)
            val accountStore = AccountStore(secrets, AccountService(unusedHttp))

            val lanDialStarted = CompletableDeferred<Unit>()
            val initialTailscaleRefused = CompletableDeferred<Unit>()
            val allowLanFinish = CompletableDeferred<Unit>()
            val allowTailscale = AtomicBoolean(false)
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult = when {
                    request.url.contains("192.168.1.42") -> {
                        if (!allowLanFinish.isCompleted) {
                            lanDialStarted.complete(Unit)
                            allowLanFinish.await()
                        }
                        WebSocketDialResult.Connected(host.acceptConnection(scope))
                    }
                    request.url.contains("studio.tail.ts.net") -> {
                        if (!allowTailscale.get()) {
                            initialTailscaleRefused.complete(Unit)
                            WebSocketDialResult.Failed(
                                ConnectException("Tailscale temporarily refused"),
                                DirectProbeFailureKind.ConnectionRefused,
                            )
                        } else {
                            WebSocketDialResult.Connected(host.acceptConnection(scope))
                        }
                    }
                    else -> WebSocketDialResult.Failed(
                        ConnectException("Unexpected route"),
                        DirectProbeFailureKind.ConnectionRefused,
                    )
                }
            }
            val hosts = Hosts(secrets, localStore, accountStore, prefs, dialer, scope)

            // 1. Start delayed open: Tailscale fails deterministically on the initial race while LAN is
            // gated, so openJob is guaranteed active until allowLanFinish is released.
            val openJob = hosts.requestOpenHost(host.fingerprint)
            withTimeout(3_000L) {
                lanDialStarted.await()
                initialTailscaleRefused.await()
            }
            assertTrue(openJob.isActive)

            allowTailscale.set(true)
            val reorderJob = hosts.requestReorderRoutes(
                host.fingerprint,
                listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay),
            )
            // Policy write persists off-thread without waiting for or cancelling the pending LAN dial.
            withTimeout(3_000L) {
                localStore.directory.first { dir ->
                    dir.computers[host.fingerprint]?.routeOverride?.order ==
                        listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay)
                }
            }
            assertTrue(openJob.isActive)

            allowLanFinish.complete(Unit)
            withTimeout(5_000L) {
                openJob.join()
                reorderJob.join()
            }
            val upgraded = withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    val conn = it.second as? HostConnectionState.Connected
                    it.first == host.fingerprint && conn != null && conn.route == RouteKind.Tailscale
                }
            }
            assertEquals(RouteKind.Tailscale, (upgraded.second as HostConnectionState.Connected).route)

            // 2. Two back-to-back actual policy changes (disabling both Tailscale and Relay, both
            // previously enabled) serialize without dropping either write and fail over to LAN.
            val j1 = hosts.requestSetRouteEnabled(host.fingerprint, RouteKind.Tailscale, enabled = false)
            val j2 = hosts.requestSetRouteEnabled(host.fingerprint, RouteKind.Relay, enabled = false)
            withTimeout(5_000L) {
                j1.join()
                j2.join()
            }
            val disabled = localStore.get(host.fingerprint)?.routeOverride?.disabled.orEmpty().toSet()
            assertEquals(setOf(RouteKind.Tailscale, RouteKind.Relay), disabled)
            val settledLan = withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    val conn = it.second as? HostConnectionState.Connected
                    it.first == host.fingerprint && conn != null && conn.route == RouteKind.Lan
                }
            }
            assertEquals(RouteKind.Lan, (settledLan.second as HostConnectionState.Connected).route)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun turningOffComputerDuringBlockedRouteUpgradeAndReconnectClosesActiveSocketImmediately(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val host = FakeRunnerHost(welcome = Welcome(1, "Mac Studio", "0.22.0", "macos"))
            val secrets = InMemorySecretStore()
            secrets.putHostKeys(pairKeysFor(host))
            val dataDir = tempFolder.newFolder("blocked-upgrade-turnoff")
            val localStore = LocalComputerStore(dataDir)
            localStore.upsertPaired(
                fingerprint = host.fingerprint,
                name = "Mac Studio",
                pairedAt = "2026-12-20T00:00:00Z",
                lan = DirectEndpoint("192.168.1.90", 41920),
                tailscale = DirectEndpoint("studio.tail.ts.net", 41920),
            )
            // Start with Tailscale prioritized above LAN so initial open connects over Tailscale.
            localStore.setRouteOrder(
                host.fingerprint,
                listOf(RouteKind.Tailscale, RouteKind.Lan, RouteKind.Relay),
            )
            val prefs = PreferencesStore(dataDir)
            val accountStore = AccountStore(secrets, AccountService(unusedHttp))

            val lanProbeStartedRef = java.util.concurrent.atomic.AtomicReference<CompletableDeferred<Unit>?>(null)
            val releaseLanProbe = CompletableDeferred<Unit>()
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult = when {
                    request.url.contains("studio.tail.ts.net") ->
                        WebSocketDialResult.Connected(host.acceptConnection(scope))
                    request.url.contains("192.168.1.90") -> {
                        lanProbeStartedRef.get()?.complete(Unit)
                        releaseLanProbe.await()
                        WebSocketDialResult.Failed(
                            ConnectException("LAN unreachable"),
                            DirectProbeFailureKind.ConnectionRefused,
                        )
                    }
                    else -> WebSocketDialResult.Failed(
                        ConnectException("Unexpected route"),
                        DirectProbeFailureKind.ConnectionRefused,
                    )
                }
            }
            val hosts = Hosts(secrets, localStore, accountStore, prefs, dialer, scope)

            // 1. Connect on Tailscale.
            withTimeout(5_000L) { hosts.requestOpenHost(host.fingerprint).join() }
            val connectedTs = withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    val conn = it.second as? HostConnectionState.Connected
                    it.first == host.fingerprint && conn != null && conn.route == RouteKind.Tailscale
                }
            }
            assertEquals(RouteKind.Tailscale, (connectedTs.second as HostConnectionState.Connected).route)
            assertTrue(hosts.activeHostClient() != null)

            // 2. Move unreachable LAN above Tailscale; wait until probeHigherRouteForActiveHost() blocks on LAN.
            val upgradeProbeStarted = CompletableDeferred<Unit>()
            lanProbeStartedRef.set(upgradeProbeStarted)
            val reorderJob = hosts.requestReorderRoutes(
                host.fingerprint,
                listOf(RouteKind.Lan, RouteKind.Tailscale, RouteKind.Relay),
            )
            withTimeout(3_000L) { upgradeProbeStarted.await() }

            // 3. Turn the computer off while the LAN upgrade probe is still suspended.
            // Must cancel the probe and close the active Tailscale client BEFORE releaseLanProbe completes.
            val turnOffJob = hosts.requestSetTurnedOff(host.fingerprint, turnedOff = true)
            withTimeout(3_000L) {
                turnOffJob.join()
                reorderJob.join()
            }
            assertFalse(releaseLanProbe.isCompleted)
            assertTrue(localStore.isTurnedOff(host.fingerprint))
            assertNull(hosts.activeHostClient())
            assertEquals(null to HostConnectionState.Disconnected, hosts.activeConnectionState.value)

            // 4. Turn back on (Tailscale connects in the race), then disable Tailscale so reconcileActiveHost
            // starts dialing the blocked LAN fallback; Turning off cancels that reconnect immediately too.
            lanProbeStartedRef.set(null)
            withTimeout(5_000L) { hosts.requestSetTurnedOff(host.fingerprint, turnedOff = false).join() }
            withTimeout(5_000L) {
                hosts.activeConnectionState.first {
                    val conn = it.second as? HostConnectionState.Connected
                    it.first == host.fingerprint && conn != null && conn.route == RouteKind.Tailscale
                }
            }

            val fallbackProbeStarted = CompletableDeferred<Unit>()
            lanProbeStartedRef.set(fallbackProbeStarted)
            val disableTsJob = hosts.requestSetRouteEnabled(host.fingerprint, RouteKind.Tailscale, enabled = false)
            withTimeout(3_000L) { fallbackProbeStarted.await() }

            val secondTurnOffJob = hosts.requestSetTurnedOff(host.fingerprint, turnedOff = true)
            withTimeout(3_000L) {
                secondTurnOffJob.join()
                disableTsJob.join()
            }
            assertFalse(releaseLanProbe.isCompleted)
            assertNull(hosts.activeHostClient())
            assertEquals(null to HostConnectionState.Disconnected, hosts.activeConnectionState.value)

            // 5. Repeated OnLanPermissionGranted calls return distinct Job completions.
            val permJob1 = hosts.requestOnLocalNetworkPermissionGranted()
            val permJob2 = hosts.requestOnLocalNetworkPermissionGranted()
            assertTrue(permJob1 !== permJob2)
            withTimeout(3_000L) {
                permJob1.join()
                permJob2.join()
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun staleStandbyProbesAreFilteredOnDisableSweepAndFailedOpenWhilePreservingRelay(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val lanOnlyHost = FakeRunnerHost(welcome = Welcome(1, "LAN Only", "0.22.0", "macos"))
            val lanRelayHost = FakeRunnerHost(welcome = Welcome(1, "LAN + Relay", "0.22.0", "linux"))
            val secrets = InMemorySecretStore()
            secrets.putHostKeys(pairKeysFor(lanOnlyHost))
            secrets.putHostKeys(pairKeysFor(lanRelayHost))
            secrets.putAccountCredential(
                AccountCredential(
                    origin = "https://runner.example",
                    clientId = "client-1",
                    credential = Secret("rhc_" + "b".repeat(43)),
                    account = Account("dev", "Dev"),
                ),
            )

            val hubHttp = object : JsonHttpClient {
                override suspend fun postJson(url: String, bodyJson: String, bearerToken: Secret?): Result<HttpJsonResponse> {
                    val body = """
                        {
                          "hosts": [
                            {
                              "id": "55",
                              "name": "LAN + Relay",
                              "fingerprint": "${lanRelayHost.fingerprint}",
                              "online": true
                            }
                          ]
                        }
                    """.trimIndent()
                    return Result.success(HttpJsonResponse(200, body))
                }
            }

            val dataDir = tempFolder.newFolder("stale-standby")
            val localStore = LocalComputerStore(dataDir)
            localStore.upsertPaired(
                fingerprint = lanOnlyHost.fingerprint,
                name = "LAN Only",
                pairedAt = "2026-12-20T00:00:00Z",
                lan = DirectEndpoint("192.168.1.71", 41920),
            )
            localStore.upsertPaired(
                fingerprint = lanRelayHost.fingerprint,
                name = "LAN + Relay",
                pairedAt = "2026-12-20T00:00:00Z",
                lan = DirectEndpoint("192.168.1.72", 41920),
            )
            val prefs = PreferencesStore(dataDir)
            val accountStore = AccountStore(secrets, AccountService(hubHttp))

            val failLanOnlyDials = AtomicBoolean(false)
            val dialer = object : WebSocketDialer {
                override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult = when {
                    request.url.contains("192.168.1.71") ->
                        if (failLanOnlyDials.get()) WebSocketDialResult.Failed(ConnectException("Down"), DirectProbeFailureKind.ConnectionRefused)
                        else WebSocketDialResult.Connected(lanOnlyHost.acceptConnection(scope))
                    request.url.contains("192.168.1.72") ->
                        WebSocketDialResult.Connected(lanRelayHost.acceptConnection(scope))
                    else -> WebSocketDialResult.Failed(ConnectException("Refused"), DirectProbeFailureKind.ConnectionRefused)
                }
            }
            val hosts = Hosts(secrets, localStore, accountStore, prefs, dialer, scope)
            assertTrue(hosts.syncAccountHosts().isSuccess)

            // 1. Standby probe succeeds on LAN for both hosts.
            hosts.probeStandbyHosts()
            val afterProbe = withTimeout(5_000L) {
                hosts.computers.first { list ->
                    val a = list.firstOrNull { it.fingerprint == lanOnlyHost.fingerprint }
                    val b = list.firstOrNull { it.fingerprint == lanRelayHost.fingerprint }
                    a?.activeRoute == RouteKind.Lan && b?.activeRoute == RouteKind.Lan
                }
            }
            assertTrue(afterProbe.first { it.fingerprint == lanOnlyHost.fingerprint }.online)
            assertTrue(afterProbe.first { it.fingerprint == lanRelayHost.fingerprint }.online)

            // 2. Disable LAN on both, then run another standby sweep (which omits both LAN-disabled hosts).
            hosts.setRouteEnabled(lanOnlyHost.fingerprint, RouteKind.Lan, enabled = false)
            hosts.setRouteEnabled(lanRelayHost.fingerprint, RouteKind.Lan, enabled = false)
            hosts.probeStandbyHosts()

            val afterDisable = withTimeout(5_000L) {
                hosts.computers.first { list ->
                    val a = list.firstOrNull { it.fingerprint == lanOnlyHost.fingerprint }
                    val b = list.firstOrNull { it.fingerprint == lanRelayHost.fingerprint }
                    a != null && !a.online && a.activeRoute == null && b != null && b.activeRoute == null
                }
            }
            val aAfter = afterDisable.first { it.fingerprint == lanOnlyHost.fingerprint }
            val bAfter = afterDisable.first { it.fingerprint == lanRelayHost.fingerprint }
            // LAN-only host is offline with no stale route/RTT.
            assertFalse(aAfter.online)
            assertNull(aAfter.activeRoute)
            assertNull(aAfter.activeRttMs)
            // LAN+Relay host stays online via Relay without claiming stale LAN!
            assertTrue(bAfter.online)
            assertNull(bAfter.activeRoute)
            assertNull(bAfter.activeRttMs)

            val mapAfterDisable = ComputersMapProjector.project(afterDisable, openHostFingerprint = null, activeConnection = null)
            assertEquals(listOf("LAN Only"), mapAfterDisable.offlineComputers.map { it.name })
            val relayStandbyNode = mapAfterDisable.reachableNodes.first { it.computer.fingerprint == lanRelayHost.fingerprint }
            assertEquals(MapNodeRole.Standby, relayStandbyNode.role)
            assertEquals(RouteKind.Relay, relayStandbyNode.route)

            // 3. Re-enable LAN on LAN-only host, probe successfully, then select it when real dial fails -> no stale standby reuse.
            hosts.setRouteEnabled(lanOnlyHost.fingerprint, RouteKind.Lan, enabled = true)
            hosts.probeStandbyHosts()
            withTimeout(5_000L) {
                hosts.computers.first { list ->
                    list.firstOrNull { it.fingerprint == lanOnlyHost.fingerprint }?.activeRoute == RouteKind.Lan
                }
            }
            failLanOnlyDials.set(true)
            assertTrue(hosts.openHost(lanOnlyHost.fingerprint).isFailure)
            val afterFailedOpen = withTimeout(5_000L) {
                hosts.computers.first { list ->
                    val a = list.firstOrNull { it.fingerprint == lanOnlyHost.fingerprint }
                    a != null && !a.online && a.activeRoute == null
                }
            }
            val failedHost = afterFailedOpen.first { it.fingerprint == lanOnlyHost.fingerprint }
            assertFalse(failedHost.online)
            assertNull(failedHost.activeRoute)
            assertNull(failedHost.activeRttMs)
        } finally {
            scope.cancel()
        }
    }
}
