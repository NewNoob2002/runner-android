package com.wycstudios.runner.android.stores

import com.wycstudios.runner.android.models.DirectEndpoint
import com.wycstudios.runner.android.models.DirectProbeFailureKind
import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.Secret
import com.wycstudios.runner.android.services.account.AccountService
import com.wycstudios.runner.android.services.account.ClientEnrollmentInfo
import com.wycstudios.runner.android.services.account.EnrollmentState
import com.wycstudios.runner.android.services.account.HttpJsonResponse
import com.wycstudios.runner.android.services.account.HubRpcException
import com.wycstudios.runner.android.services.account.JsonHttpClient
import com.wycstudios.runner.android.services.account.OkHttpJsonHttpClient
import com.wycstudios.runner.android.services.channel.X25519KeyPair
import com.wycstudios.runner.android.services.connection.RelayRoute
import com.wycstudios.runner.android.services.connection.RouteDialResult
import com.wycstudios.runner.android.services.connection.WebSocketDialRequest
import com.wycstudios.runner.android.services.connection.WebSocketDialResult
import com.wycstudios.runner.android.services.connection.WebSocketDialer
import com.wycstudios.runner.android.services.keystore.AccountCredential
import com.wycstudios.runner.android.services.keystore.LocalComputerStore
import com.wycstudios.runner.android.services.keystore.PairedHostKeys
import com.wycstudios.runner.android.services.keystore.SecretStore
import com.wycstudios.runner.android.services.keystore.SecretStoreException
import com.wycstudios.runner.android.testsupport.InMemorySecretStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AccountStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class RecordingHttpClient(
        private val handler: (url: String, body: String, bearer: Secret?) -> Result<HttpJsonResponse>,
    ) : JsonHttpClient {
        data class Call(val url: String, val body: String, val bearer: Secret?)

        val calls = mutableListOf<Call>()

        override suspend fun postJson(
            url: String,
            bodyJson: String,
            bearerToken: Secret?,
        ): Result<HttpJsonResponse> {
            calls.add(Call(url, bodyJson, bearerToken))
            return handler(url, bodyJson, bearerToken)
        }
    }

    @Test
    fun zeroHostedCallsWhenSignedOut() = runTest {
        val secretStore = InMemorySecretStore()
        val http = RecordingHttpClient { _, _, _ -> error("Should never be called while signed out") }
        val store = AccountStore(secretStore, AccountService(http))

        assertTrue(store.state.value is AccountState.SignedOut)
        assertTrue(store.refreshHosts().getOrThrow().isEmpty())
        assertTrue(store.signOut().isSuccess)
        assertTrue(store.flushPendingSignOuts().isSuccess)
        assertEquals(0, http.calls.size)
    }

    @Test
    fun clientEnrollmentPollingHostDirectorySyncAndRollbackSafeSignOut() = runTest {
        val secretStore = InMemorySecretStore()
        val localStore = LocalComputerStore(tempFolder.newFolder("acct-local"))

        // Pre-existing direct-paired computer must survive sign-in and sign-out.
        val directFp = Fingerprint.derive(ByteArray(32) { 9 })
        val directClientKey = X25519KeyPair.generate()
        val directHostKey = X25519KeyPair.generate()
        secretStore.putHostKeys(
            PairedHostKeys.fromRaw(directFp, directClientKey.privateKeyCopy(), directHostKey.publicKeyCopy(), "2026-12-20T00:00:00Z"),
        )
        localStore.upsertPaired(
            fingerprint = directFp,
            name = "Direct LAN Box",
            pairedAt = "2026-12-20T00:00:00Z",
            lan = DirectEndpoint("192.168.1.50", 41920),
        )

        val validCred = "rcc_AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_aBcDe"
        var pollCount = 0
        var signOutAttempts = 0
        val fpA = "630d cd29 66c4 3366 9112"

        val http = RecordingHttpClient { url, body, bearer ->
            when {
                url.endsWith("HostEnrollmentService/StartEnrollment") -> {
                    val req = Json.parseToJsonElement(body).jsonObject
                    assertEquals("ENROLLMENT_KIND_CLIENT", req["kind"]?.jsonPrimitive?.content)
                    assertFalse("host" in req)
                    assertFalse("hostKey" in req)
                    val client = req["client"]!!.jsonObject
                    assertEquals("android", client["platform"]?.jsonPrimitive?.content)
                    Result.success(
                        HttpJsonResponse(
                            200,
                            """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","verificationUriComplete":"https://runner.example/hosts/add?code=BCDF-GHJK","expiresIn":600,"interval":1}""",
                        ),
                    )
                }
                url.endsWith("HostEnrollmentService/PollEnrollment") -> {
                    pollCount++
                    if (pollCount == 1) {
                        Result.success(HttpJsonResponse(200, """{"state":"ENROLLMENT_STATE_PENDING"}"""))
                    } else {
                        Result.success(
                            HttpJsonResponse(
                                200,
                                """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$validCred","account":{"username":"jason","displayName":"Jason"}}""",
                            ),
                        )
                    }
                }
                url.endsWith("HostClientService/ListAccountHosts") -> {
                    assertEquals(validCred, bearer?.value)
                    Result.success(
                        HttpJsonResponse(
                            200,
                            """{"hosts":[
                                {"id":"42","name":"Studio","info":{"platform":"macos"},"fingerprint":"$fpA","online":true,"paired":true,"lanEndpoint":{"address":"10.99.99.99","port":41920}},
                                {"id":"41","name":"Studio Old","info":{"platform":"macos"},"fingerprint":"$fpA","online":false}
                            ]}""",
                        ),
                    )
                }
                url.endsWith("HostEnrollmentService/SignOutClient") -> {
                    assertEquals(validCred, bearer?.value)
                    signOutAttempts++
                    if (signOutAttempts == 1) {
                        // First revocation fails transiently -> pendingSignOuts must retain credential!
                        Result.failure(RuntimeException("network offline"))
                    } else {
                        Result.success(HttpJsonResponse(200, "{}"))
                    }
                }
                else -> error("Unexpected URL: $url")
            }
        }

        val store = AccountStore(secretStore, AccountService(http))
        val enrolling = store.startEnrollment(
            clientInfo = ClientEnrollmentInfo(name = "Fold 8", osVersion = "Android 16", runnerVersion = "0.1.0"),
            origin = "https://runner.example",
        ).getOrThrow()
        assertEquals("BCDF-GHJK", enrolling.userCode)
        assertEquals(EnrollmentState.Pending, store.pollOnce().getOrThrow())
        assertEquals(EnrollmentState.Approved, store.pollOnce().getOrThrow())

        val signedIn = store.state.value as AccountState.SignedIn
        assertEquals("501", signedIn.clientId)
        assertEquals("jason", signedIn.account.username)
        assertNotNull(secretStore.getAccountCredential())

        // Refresh host directory: deduplicates alias 41 under primary 42 and strips spoofed client-local fields.
        val hosts = store.refreshHosts().getOrThrow()
        assertEquals(1, hosts.size)
        assertEquals(fpA, hosts[0].id)
        assertEquals("42", hosts[0].relayHostId)
        assertEquals(listOf("41"), hosts[0].relayHostAliases)
        assertFalse(hosts[0].paired)
        assertNull(hosts[0].lanEndpoint)

        // Rollback-safe sign-out: first attempt fails network, but credential is removed locally and queued in pendingSignOuts.
        val firstSignOut = store.signOut()
        assertTrue(firstSignOut.isFailure)
        assertTrue(store.state.value is AccountState.SignedOut)
        assertNull(secretStore.getAccountCredential())
        assertEquals(1, secretStore.getPendingSignOuts().size)

        // Direct-paired computer and its per-fingerprint keys are untouched!
        assertNotNull(secretStore.getHostKeys(directFp))
        assertNotNull(localStore.get(directFp))

        // Retry flush succeeds and clears pendingSignOuts.
        assertTrue(store.flushPendingSignOuts().isSuccess)
        assertTrue(secretStore.getPendingSignOuts().isEmpty())
        assertEquals(2, signOutAttempts)
    }

    @Test
    fun enrollmentCanonicalizesOriginAndHttpResponseRedactsBodyAndEnforcesTls() = runTest {
        val secretStore = InMemorySecretStore()
        val cred = "rcc_" + "z".repeat(43)
        val resp = HttpJsonResponse(200, """{"credential":"$cred"}""")
        assertFalse(resp.toString().contains(cred))
        assertTrue(resp.toString().contains("[redacted]"))

        // OkHttpJsonHttpClient refuses to send Bearer credentials over non-localhost cleartext HTTP.
        val okHttp = OkHttpJsonHttpClient()
        val cleartextRes = okHttp.postJson("http://evil.example/api/test", "{}", Secret(cred))
        assertTrue(cleartextRes.isFailure)

        // Trailing slash origin is canonicalized at enrollment before saving.
        val http = RecordingHttpClient { url, _, _ ->
            when {
                url.endsWith("StartEnrollment") -> Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","verificationUriComplete":"https://runner.example/hosts/add?code=BCDF-GHJK","expiresIn":600,"interval":1}""",
                    ),
                )
                url.endsWith("PollEnrollment") -> Result.success(
                    HttpJsonResponse(
                        200,
                        """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$cred","account":{"username":"jason","displayName":"Jason"}}""",
                    ),
                )
                else -> error("Unexpected URL: $url")
            }
        }
        val store = AccountStore(secretStore, AccountService(http))
        val enrolling = store.startEnrollment(
            ClientEnrollmentInfo("Fold 8", osVersion = "Android 16"),
            origin = "https://Runner.Example:443/",
        ).getOrThrow()
        assertEquals("https://runner.example", enrolling.origin)
        assertEquals(EnrollmentState.Approved, store.pollOnce().getOrThrow())
        assertEquals("https://runner.example", secretStore.getAccountCredential()?.origin)
    }

    @Test
    fun delayedPollAfterCancelAndStaleHostSyncFromPreviousAccountAreFenced() = runTest {
        val secretStore = InMemorySecretStore()
        val pollGate = CompletableDeferred<Unit>()
        val pollStarted = CompletableDeferred<Unit>()
        val listAGate = CompletableDeferred<Unit>()
        val listAStarted = CompletableDeferred<Unit>()
        val listA401Gate = CompletableDeferred<Unit>()
        val listA401Started = CompletableDeferred<Unit>()

        val credA = "rcc_" + "a".repeat(43)
        val credB = "rcc_" + "b".repeat(43)
        val fpA = "630d cd29 66c4 3366 9112"
        val fpB = "300c 9c96 03b9 2a4b 39ed"
        var listACallCount = 0

        val http = object : JsonHttpClient {
            override suspend fun postJson(url: String, bodyJson: String, bearerToken: Secret?): Result<HttpJsonResponse> {
                return when {
                    url.endsWith("StartEnrollment") -> Result.success(
                        HttpJsonResponse(
                            200,
                            """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","verificationUriComplete":"https://runner.example/hosts/add?code=BCDF-GHJK","expiresIn":600,"interval":1}""",
                        ),
                    )
                    url.endsWith("PollEnrollment") -> {
                        pollStarted.complete(Unit)
                        pollGate.await()
                        Result.success(
                            HttpJsonResponse(
                                200,
                                """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$credA","account":{"username":"old","displayName":"Old"}}""",
                            ),
                        )
                    }
                    url.endsWith("ListAccountHosts") && bearerToken?.value == credA -> {
                        listACallCount++
                        if (listACallCount == 1) {
                            listAStarted.complete(Unit)
                            listAGate.await()
                            Result.success(
                                HttpJsonResponse(
                                    200,
                                    """{"hosts":[{"id":"11","name":"AccountAHost","info":{},"fingerprint":"$fpA","online":true}]}""",
                                ),
                            )
                        } else {
                            listA401Started.complete(Unit)
                            listA401Gate.await()
                            Result.success(HttpJsonResponse(401, """{"code":"unauthenticated","message":"revoked"}"""))
                        }
                    }
                    url.endsWith("ListAccountHosts") && bearerToken?.value == credB -> {
                        Result.success(
                            HttpJsonResponse(
                                200,
                                """{"hosts":[{"id":"22","name":"AccountBHost","info":{},"fingerprint":"$fpB","online":true}]}""",
                            ),
                        )
                    }
                    else -> Result.success(HttpJsonResponse(200, "{}"))
                }
            }
        }

        val store = AccountStore(secretStore, AccountService(http))

        // 1. Start enrollment, begin poll, cancel while poll is in flight -> delayed approval must NOT sign user in!
        store.startEnrollment(ClientEnrollmentInfo("Fold 8", osVersion = "Android 16"), "https://runner.example").getOrThrow()
        val delayedPoll = async { store.pollOnce() }
        pollStarted.await()
        store.cancelEnrollment()
        pollGate.complete(Unit)
        assertTrue(delayedPoll.await().isFailure)
        assertTrue(store.state.value is AccountState.SignedOut)
        assertNull(secretStore.getAccountCredential())

        // 2. Sign in as Account A, start ListAccountHosts (200) and another ListAccountHosts (401),
        // then replace with Account B -> neither delayed response from A may overwrite or sign out B!
        secretStore.putAccountCredential(AccountCredential("https://runner.example", "1", Secret(credA), com.wycstudios.runner.android.models.Account("a", "A")))
        val store2 = AccountStore(secretStore, AccountService(http))
        val stale200 = async { store2.refreshHosts() }
        listAStarted.await()
        val stale401 = async { store2.refreshHosts() }
        listA401Started.await()

        // Sign out A and install Account B
        store2.signOut()
        secretStore.putAccountCredential(AccountCredential("https://runner.example", "2", Secret(credB), com.wycstudios.runner.android.models.Account("b", "B")))
        // Re-sync Account B via a fresh enrollment/load or recreate store on same secretStore
        val storeB = AccountStore(secretStore, AccountService(http))
        val hostsB = storeB.refreshHosts().getOrThrow()
        assertEquals(listOf(fpB), hostsB.map { it.fingerprint })

        // Release both delayed responses from Account A on store2 -> neither affects secretStore's Account B!
        listAGate.complete(Unit)
        listA401Gate.complete(Unit)
        assertTrue(stale200.await().isFailure)
        assertTrue(stale401.await().isFailure)
        assertEquals(credB, secretStore.getAccountCredential()?.credential?.value)
        assertEquals(listOf(fpB), (storeB.state.value as AccountState.SignedIn).hosts.map { it.fingerprint })
    }

    @Test
    fun okHttpJsonHttpClientIncludesConnectProtocolVersionHeaderOnEveryPost() = runBlocking {
        val capturedHeaders = LinkedHashMap<String, String>()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val acceptThread = thread(start = true) {
            server.accept().use { socket ->
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                reader.readLine() // request line
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        capturedHeaders[line.substring(0, idx).trim().lowercase()] =
                            line.substring(idx + 1).trim()
                    }
                }
                val body = """{"ok":true}"""
                val response = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/json\r\n" +
                    "Content-Length: ${body.toByteArray().size}\r\n" +
                    "Connection: close\r\n\r\n$body"
                socket.getOutputStream().write(response.toByteArray())
                socket.getOutputStream().flush()
            }
        }
        try {
            val client = OkHttpJsonHttpClient()
            val resp = client.postJson(
                url = "http://127.0.0.1:${server.localPort}/runner.v1.HostEnrollmentService/StartEnrollment",
                bodyJson = "{}",
                bearerToken = null,
            ).getOrThrow()
            acceptThread.join(2_000L)
            assertEquals(200, resp.statusCode)
            assertEquals("1", capturedHeaders["connect-protocol-version"])
            assertEquals("application/json", capturedHeaders["accept"])
            assertTrue(capturedHeaders["content-type"].orEmpty().startsWith("application/json"))
        } finally {
            server.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun pollUntilFinishedBacksOffOnTransientErrorsResetsOnPendingAndWakesOnResume() = runTest {
        val secretStore = InMemorySecretStore()
        val validCred = "rcc_" + "v".repeat(43)
        val pollTimesMs = mutableListOf<Long>()
        val responses: ArrayDeque<Result<HttpJsonResponse>> = ArrayDeque(
            listOf(
                // 1. network -> 5 * 2 = 10s
                Result.failure(RuntimeException("socket closed in background")),
                // 2. unavailable -> 10 * 2 = 20s
                Result.success(HttpJsonResponse(503, """{"code":"unavailable","message":"retry"}""")),
                // 3. internal -> 20 * 2 = 40s
                Result.success(HttpJsonResponse(500, """{"code":"internal","message":"transient"}""")),
                // 4. unknown -> 40 * 2 = 60s
                Result.success(HttpJsonResponse(502, """{"code":"unknown","message":"gateway"}""")),
                // 5. network -> capped at 60s
                Result.failure(RuntimeException("still offline")),
                // 6. Pending -> resets back to 5s
                Result.success(HttpJsonResponse(200, """{"state":"ENROLLMENT_STATE_PENDING"}""")),
                // 7. resource_exhausted with Retry-After=12 -> max(5+5, 12) = 12s
                Result.success(HttpJsonResponse(429, """{"code":"resource_exhausted","message":"slow down"}""", retryAfterSeconds = 12L)),
                // 8. resource_exhausted without Retry-After -> max(12+5, 0) = 17s (will be woken early at +1s!)
                Result.success(HttpJsonResponse(429, """{"code":"resource_exhausted","message":"slow down"}""", retryAfterSeconds = null)),
                // 9. Approved immediately after foreground resume wakeup!
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$validCred","account":{"username":"jason","displayName":"Jason"}}""",
                    ),
                ),
            ),
        )

        val http = RecordingHttpClient { url, _, _ ->
            when {
                url.endsWith("StartEnrollment") -> Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","verificationUriComplete":"https://runner.example/hosts/add?code=BCDF-GHJK","expiresIn":600,"interval":5}""",
                    ),
                )
                url.endsWith("PollEnrollment") -> {
                    pollTimesMs.add(testScheduler.currentTime)
                    responses.removeFirst()
                }
                else -> Result.success(HttpJsonResponse(200, "{}"))
            }
        }

        val store = AccountStore(secretStore, AccountService(http), clockMs = { testScheduler.currentTime })
        store.startEnrollment(ClientEnrollmentInfo("Pixel 9", osVersion = "Android 16"), "https://runner.example").getOrThrow()

        val polling = async { store.pollUntilFinished() }
        // Advance through polls 1..8 (0, 10s, 30s, 70s, 130s, 190s, 195s, 207s), then wake at 208s (during 17s wait).
        advanceTimeBy(208_000L)
        runCurrent()
        assertEquals(listOf(0L, 10_000L, 30_000L, 70_000L, 130_000L, 190_000L, 195_000L, 207_000L), pollTimesMs)
        assertFalse("Should still be sleeping in 17s wait before wakeup", polling.isCompleted)

        store.onActivityResumed(wasStopped = true)
        runCurrent()
        assertEquals(EnrollmentState.Approved, polling.await().getOrThrow())
        assertEquals(
            listOf(0L, 10_000L, 30_000L, 70_000L, 130_000L, 190_000L, 195_000L, 207_000L, 208_000L),
            pollTimesMs,
        )
        assertTrue(store.state.value is AccountState.SignedIn)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun pollUntilFinishedFailsImmediatelyOnTerminalErrorsAndExpiresAtDeadline() = runTest {
        val validCred = "rcc_" + "t".repeat(43)
        val terminalResponses = listOf(
            "invalid_argument" to HttpJsonResponse(400, """{"code":"invalid_argument","message":"bad code"}"""),
            "permission_denied" to HttpJsonResponse(403, """{"code":"permission_denied","message":"forbidden"}"""),
            "protocol" to HttpJsonResponse(200, """{not-json"""),
        )
        for ((expectedCode, response) in terminalResponses) {
            var polls = 0
            val http = RecordingHttpClient { url, _, _ ->
                if (url.endsWith("StartEnrollment")) {
                    Result.success(
                        HttpJsonResponse(
                            200,
                            """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","expiresIn":600,"interval":5}""",
                        ),
                    )
                } else {
                    polls++
                    Result.success(response)
                }
            }
            val store = AccountStore(InMemorySecretStore(), AccountService(http), clockMs = { testScheduler.currentTime })
            store.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example").getOrThrow()
            val res = store.pollUntilFinished()
            assertTrue("Expected failure for $expectedCode", res.isFailure)
            assertEquals("Must fail immediately on $expectedCode without retry", 1, polls)
            assertEquals(expectedCode, (res.exceptionOrNull() as HubRpcException).code)
        }

        // SecretStoreException fails immediately without retrying.
        val brokenSecretStore = object : SecretStore by InMemorySecretStore() {
            override fun putAccountCredential(credential: AccountCredential) {
                throw SecretStoreException("keystore locked")
            }
        }
        var secretStorePolls = 0
        val approveHttp = RecordingHttpClient { url, _, _ ->
            if (url.endsWith("StartEnrollment")) {
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","expiresIn":600,"interval":5}""",
                    ),
                )
            } else {
                secretStorePolls++
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$validCred","account":{"username":"jason"}}""",
                    ),
                )
            }
        }
        val brokenStore = AccountStore(brokenSecretStore, AccountService(approveHttp), clockMs = { testScheduler.currentTime })
        brokenStore.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example").getOrThrow()
        val secretErr = brokenStore.pollUntilFinished()
        assertTrue(secretErr.exceptionOrNull() is SecretStoreException)
        assertEquals(1, secretStorePolls)

        // CancellationException via cancelEnrollment wakes and fails immediately.
        var cancelPolls = 0
        val pendingHttp = RecordingHttpClient { url, _, _ ->
            if (url.endsWith("StartEnrollment")) {
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","expiresIn":600,"interval":5}""",
                    ),
                )
            } else {
                cancelPolls++
                Result.success(HttpJsonResponse(200, """{"state":"ENROLLMENT_STATE_PENDING"}"""))
            }
        }
        val cancelStore = AccountStore(InMemorySecretStore(), AccountService(pendingHttp), clockMs = { testScheduler.currentTime })
        cancelStore.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example").getOrThrow()
        val cancelJob = async { cancelStore.pollUntilFinished() }
        runCurrent()
        assertEquals(1, cancelPolls)
        cancelStore.cancelEnrollment()
        runCurrent()
        assertTrue(cancelJob.await().exceptionOrNull() is CancellationException)

        // Persistent transient failures stop cleanly at expiresAtMs and transition to Expired.
        var expirePolls = 0
        val offlineHttp = RecordingHttpClient { url, _, _ ->
            if (url.endsWith("StartEnrollment")) {
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","expiresIn":25,"interval":5}""",
                    ),
                )
            } else {
                expirePolls++
                Result.failure(RuntimeException("offline"))
            }
        }
        val expireStore = AccountStore(InMemorySecretStore(), AccountService(offlineHttp), clockMs = { testScheduler.currentTime })
        val startAt = testScheduler.currentTime
        expireStore.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example").getOrThrow()
        val expireResult = expireStore.pollUntilFinished().getOrThrow()
        assertEquals(EnrollmentState.Expired, expireResult)
        assertEquals(startAt + 25_000L, testScheduler.currentTime)
        assertEquals(2, expirePolls) // t=0 (+10s -> t=10s), t=10s (+min(20s,15s) -> t=25s expires without extra network hit)
        assertTrue(expireStore.state.value is AccountState.SignedOut)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun manualBrowserReturnBeforeRecompositionWakesLongBackoff() = runTest {
        val secretStore = InMemorySecretStore()
        val validCred = "rcc_" + "w".repeat(43)
        val pollTimesMs = mutableListOf<Long>()
        val responses: ArrayDeque<Result<HttpJsonResponse>> = ArrayDeque(
            listOf(
                Result.failure(RuntimeException("bg-1")), // +10s
                Result.failure(RuntimeException("bg-2")), // +20s
                Result.failure(RuntimeException("bg-3")), // +40s
                Result.failure(RuntimeException("bg-4")), // +60s (long backoff)
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$validCred","account":{"username":"jason"}}""",
                    ),
                ),
            ),
        )
        val http = RecordingHttpClient { url, _, _ ->
            if (url.endsWith("StartEnrollment")) {
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","verificationUriComplete":"https://runner.example/hosts/add?code=BCDF-GHJK","expiresIn":600,"interval":5}""",
                    ),
                )
            } else {
                pollTimesMs.add(testScheduler.currentTime)
                responses.removeFirst()
            }
        }
        val store = AccountStore(secretStore, AccountService(http), clockMs = { testScheduler.currentTime })
        val enrolling = store.startEnrollment(
            ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example",
        ).getOrThrow()
        store.beginBrowserVisit(enrolling)

        val polling = async { store.pollUntilFinished() }
        // Advance into the 60s backoff wait (0, 10s, 30s, 70s -> sleeping until 130s).
        advanceTimeBy(72_000L)
        runCurrent()
        assertEquals(listOf(0L, 10_000L, 30_000L, 70_000L), pollTimesMs)
        assertFalse(polling.isCompleted)

        // First return from Chrome Custom Tab wakes polling immediately instead of waiting out 60s!
        store.onActivityResumed(wasStopped = false)
        assertFalse(store.claimBrowserReturn())
        runCurrent()
        assertEquals(EnrollmentState.Approved, polling.await().getOrThrow())
        assertEquals(listOf(0L, 10_000L, 30_000L, 70_000L, 72_000L), pollTimesMs)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun browserVisitIsOneShotAndBoundToAnUnexpiredEnrollment() = runTest {
        val http = RecordingHttpClient { url, _, _ ->
            val body = if (url.endsWith("StartEnrollment")) {
                """{"deviceCode":"opaque","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","verificationUriComplete":"https://runner.example/hosts/add?code=BCDF-GHJK&x=a%2Fb#section","expiresIn":30}"""
            } else {
                """{"state":"ENROLLMENT_STATE_DENIED"}"""
            }
            Result.success(HttpJsonResponse(200, body))
        }
        val store = AccountStore(InMemorySecretStore(), AccountService(http)) { testScheduler.currentTime }
        suspend fun start() = store.startEnrollment(
            ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example",
        ).getOrThrow()
        assertFalse(store.claimBrowserReturn())
        val first = start()
        assertFalse(store.claimBrowserReturn())
        assertEquals(
            "https://runner.example/hosts/add?code=BCDF-GHJK&x=a%2Fb&app=runner-android#section",
            store.beginBrowserVisit(first),
        )
        assertTrue(store.claimBrowserReturn())
        assertFalse(store.claimBrowserReturn())
        store.onActivityResumed(wasStopped = true)
        assertFalse(store.claimBrowserReturn())
        assertEquals(1, http.calls.size)
        assertTrue(store.state.value === first)
        assertNull(store.currentCredential())

        store.beginBrowserVisit(first)
        store.cancelEnrollment()
        assertFalse(store.claimBrowserReturn())
        val second = start()
        assertNull(store.beginBrowserVisit(first))
        store.beginBrowserVisit(second)
        advanceTimeBy(30_000)
        assertFalse(store.claimBrowserReturn())
        assertNull(store.beginBrowserVisit(second))
        assertEquals(EnrollmentState.Expired, store.pollOnce().getOrThrow())

        store.beginBrowserVisit(start())
        assertEquals(EnrollmentState.Denied, store.pollOnce().getOrThrow())
        assertFalse(store.claimBrowserReturn())
        assertNull(store.currentCredential())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun callbackDuringPendingPollQueuesOneWakeEvenWithTwoActivityOwners() = runTest {
        val gate = CompletableDeferred<Unit>()
        val polls = mutableListOf<Long>()
        val http = object : JsonHttpClient {
            override suspend fun postJson(url: String, bodyJson: String, bearerToken: Secret?): Result<HttpJsonResponse> {
                val body = if (url.endsWith("StartEnrollment")) {
                    """{"deviceCode":"opaque","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","verificationUriComplete":"https://runner.example/hosts/add?code=BCDF-GHJK","interval":5}"""
                } else {
                    assertTrue(url.endsWith("PollEnrollment"))
                    polls.add(testScheduler.currentTime)
                    if (polls.size == 1) gate.await()
                    if (polls.size < 3) {
                        """{"state":"ENROLLMENT_STATE_PENDING"}"""
                    } else {
                        """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"rcc_${"w".repeat(43)}"}"""
                    }
                }
                return Result.success(HttpJsonResponse(200, body))
            }
        }
        val secrets = InMemorySecretStore()
        val store = AccountStore(secrets, AccountService(http)) { testScheduler.currentTime }
        val enrolling = store.startEnrollment(
            ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example",
        ).getOrThrow()
        store.beginBrowserVisit(enrolling)
        val polling = async { store.pollUntilFinished() }
        advanceTimeBy(200)
        assertTrue(store.claimBrowserReturn())
        store.onActivityResumed(wasStopped = true)
        val recreated = async { store.pollUntilFinished() }
        runCurrent()
        assertEquals(listOf(0L), polls)
        advanceTimeBy(6_000)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(0L, 6_200L), polls)
        assertNull(store.currentCredential())
        assertFalse(store.claimBrowserReturn())
        store.onActivityResumed(wasStopped = false)
        runCurrent()
        assertEquals(listOf(0L, 6_200L), polls)
        store.beginBrowserVisit(enrolling)
        advanceTimeBy(500)
        assertTrue(store.claimBrowserReturn())
        store.onActivityResumed(wasStopped = false)
        runCurrent()
        assertEquals(listOf(0L, 6_200L), polls)

        // Reopen the tab, then let the regular poll finish just before the browser returns.
        store.beginBrowserVisit(enrolling)
        assertEquals(EnrollmentState.Approved, polling.await().getOrThrow())
        assertTrue(recreated.await().exceptionOrNull() is CancellationException)
        assertTrue(store.claimBrowserReturn())
        store.onActivityResumed(wasStopped = true)
        assertFalse(store.claimBrowserReturn())
        assertEquals("501", store.currentCredential()?.clientId)
        assertFalse(AccountStore(secrets, AccountService(http)).claimBrowserReturn())
        assertEquals(listOf(0L, 6_200L, 11_200L), polls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun pollRetries401PreservesHttpCancellationAndKeepsSignedInRevocation() = runTest {
        val validCred = "rcc_" + "u".repeat(43)
        // 1. Poll HTTP 401 (outside explicit terminal-only list) backs off and recovers on next poll.
        var pollCalls = 0
        val http401ThenApprove = RecordingHttpClient { url, _, _ ->
            when {
                url.endsWith("StartEnrollment") -> Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","expiresIn":600,"interval":5}""",
                    ),
                )
                url.endsWith("PollEnrollment") -> {
                    pollCalls++
                    if (pollCalls == 1) {
                        Result.success(HttpJsonResponse(401, """{"code":"unauthenticated","message":"proxy 401"}"""))
                    } else {
                        Result.success(
                            HttpJsonResponse(
                                200,
                                """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$validCred","account":{"username":"jason"}}""",
                            ),
                        )
                    }
                }
                url.endsWith("ListAccountHosts") -> {
                    // Signed-in 401 MUST still revoke the account immediately!
                    Result.success(HttpJsonResponse(401, """{"code":"unauthenticated","message":"revoked"}"""))
                }
                else -> Result.success(HttpJsonResponse(200, "{}"))
            }
        }
        val secrets = InMemorySecretStore()
        val store = AccountStore(secrets, AccountService(http401ThenApprove), clockMs = { testScheduler.currentTime })
        store.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example").getOrThrow()
        assertEquals(EnrollmentState.Approved, store.pollUntilFinished().getOrThrow())
        assertEquals(2, pollCalls)
        assertTrue(store.state.value is AccountState.SignedIn)
        assertNotNull(secrets.getAccountCredential())

        // Signed-in 401 on ListAccountHosts still signs out and deletes credential.
        assertTrue(store.refreshHosts().isFailure)
        assertTrue(store.state.value is AccountState.SignedOut)
        assertNull(secrets.getAccountCredential())

        // 2. JsonHttpClient returning Result.failure(CancellationException) is preserved and NOT wrapped as network/retried!
        var cancelClientPolls = 0
        val cancellingHttp = RecordingHttpClient { url, _, _ ->
            if (url.endsWith("StartEnrollment")) {
                Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","expiresIn":600,"interval":5}""",
                    ),
                )
            } else {
                cancelClientPolls++
                Result.failure(CancellationException("http call cancelled"))
            }
        }
        val cancelStore = AccountStore(InMemorySecretStore(), AccountService(cancellingHttp), clockMs = { testScheduler.currentTime })
        cancelStore.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example").getOrThrow()
        val cancelRes = cancelStore.pollUntilFinished()
        assertTrue(cancelRes.exceptionOrNull() is CancellationException)
        assertEquals("CancellationException from JsonHttpClient must fail immediately without retry", 1, cancelClientPolls)
    }

    @Test
    fun pollEnrollmentAcceptsRccAndRejectsMalformedCredentials() = runTest {
        val malformed = listOf(
            "",
            "rcc_short",
            "rcc_" + "a".repeat(42),
            "rcc_" + "a".repeat(44),
            "bad_" + "a".repeat(43),
            "RCC_" + "a".repeat(43),
            "rcc_" + "a".repeat(42) + "=",
            "rcc_" + "a".repeat(42) + "+",
        )
        for (badCred in malformed) {
            val secretStore = InMemorySecretStore()
            val http = RecordingHttpClient { url, _, _ ->
                if (url.endsWith("StartEnrollment")) {
                    Result.success(
                        HttpJsonResponse(
                            200,
                            """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","expiresIn":600,"interval":5}""",
                        ),
                    )
                } else {
                    Result.success(
                        HttpJsonResponse(
                            200,
                            """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$badCred","account":{"username":"jason"}}""",
                        ),
                    )
                }
            }
            val store = AccountStore(secretStore, AccountService(http))
            store.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example").getOrThrow()
            val res = store.pollOnce()
            assertTrue("Expected malformed credential to fail: $badCred", res.isFailure)
            val err = res.exceptionOrNull() as? HubRpcException
            assertNotNull(err)
            assertEquals("protocol", err!!.code)
            assertEquals("Invalid client credential returned.", err.message)
            assertTrue(store.state.value is AccountState.Enrolling)
            assertNull(secretStore.getAccountCredential())
        }

        // Realistic 47-char rcc_ client credential succeeds end-to-end and works on RelayRoute.
        val rccCred = "rcc_0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-_abcde"
        assertEquals(47, rccCred.length)
        val secretStore = InMemorySecretStore()
        val http = RecordingHttpClient { url, _, bearer ->
            when {
                url.endsWith("StartEnrollment") -> Result.success(
                    HttpJsonResponse(
                        200,
                        """{"deviceCode":"pV8m2Qy1nX0bJk3sTq7wE5rLc9aZ4hUd6gFiYoN1MjA","userCode":"BCDF-GHJK","verificationUri":"https://runner.example/hosts/add","expiresIn":600,"interval":5}""",
                    ),
                )
                url.endsWith("PollEnrollment") -> Result.success(
                    HttpJsonResponse(
                        200,
                        """{"state":"ENROLLMENT_STATE_APPROVED","clientId":"501","credential":"$rccCred","account":{"username":"jason","displayName":"Jason"}}""",
                    ),
                )
                url.endsWith("ListAccountHosts") -> {
                    assertEquals(rccCred, bearer?.value)
                    Result.success(HttpJsonResponse(200, """{"hosts":[]}"""))
                }
                else -> Result.success(HttpJsonResponse(200, "{}"))
            }
        }
        val store = AccountStore(secretStore, AccountService(http))
        store.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example").getOrThrow()
        assertEquals(EnrollmentState.Approved, store.pollOnce().getOrThrow())
        assertEquals(rccCred, store.currentCredential()?.credential?.value)
        assertTrue(store.refreshHosts().isSuccess)
        val relayReq = RelayRoute.buildRequest("https://runner.example", "42", Secret(rccCred)).getOrThrow()
        assertEquals("Bearer $rccCred", relayReq.headers["Authorization"])
    }

    @Test
    fun redactsRccAndRhcTokensInAccountErrorsAndRelayFailures() = runTest {
        val rccLeak = "rcc_LeakedClientSecretToken0123456789ABCDEF_-01"
        val rhcLeak = "rhc_LeakedHostSecretToken0123456789ABCDEFGH_-02"

        val http = RecordingHttpClient { url, _, _ ->
            when {
                url.endsWith("StartEnrollment") -> Result.success(
                    HttpJsonResponse(
                        500,
                        """{"code":"internal","message":"rejected $rccLeak and $rhcLeak"}""",
                    ),
                )
                url.endsWith("ListAccountHosts") -> Result.failure(
                    RuntimeException("upstream rejected Bearer $rccLeak ($rhcLeak)"),
                )
                else -> Result.success(HttpJsonResponse(200, "{}"))
            }
        }
        val secretStore = InMemorySecretStore()
        val store = AccountStore(secretStore, AccountService(http))

        val startErr = store.startEnrollment(ClientEnrollmentInfo("Pixel", osVersion = "Android 16"), "https://runner.example")
        assertTrue(startErr.isFailure)
        val startMsg = startErr.exceptionOrNull()?.message.orEmpty()
        assertFalse(startMsg.contains("rcc_"))
        assertFalse(startMsg.contains("rhc_"))
        assertEquals("rejected [redacted] and [redacted]", startMsg)
        assertEquals(startMsg, (store.state.value as AccountState.SignedOut).lastError)

        // Signed-in network failure must also redact both rcc_ and rhc_ from exception & state.lastError.
        secretStore.putAccountCredential(
            AccountCredential(
                origin = "https://runner.example",
                clientId = "501",
                credential = Secret(rccLeak),
                account = com.wycstudios.runner.android.models.Account("jason", "Jason"),
            ),
        )
        val signedInStore = AccountStore(secretStore, AccountService(http))
        val refreshRes = signedInStore.refreshHosts()
        assertTrue(refreshRes.isFailure)
        val refreshMsg = refreshRes.exceptionOrNull()?.message.orEmpty()
        assertFalse(refreshMsg.contains("rcc_"))
        assertFalse(refreshMsg.contains("rhc_"))
        assertEquals("upstream rejected Bearer [redacted] ([redacted])", refreshMsg)
        assertEquals(refreshMsg, (signedInStore.state.value as AccountState.SignedIn).lastError)

        // RelayRoute dial failures must never echo rcc_ or rhc_ tokens.
        val failingDialer = object : WebSocketDialer {
            override suspend fun connect(request: WebSocketDialRequest): WebSocketDialResult =
                WebSocketDialResult.Failed(
                    RuntimeException("dial failed for $rccLeak and $rhcLeak"),
                    DirectProbeFailureKind.Unreachable,
                )
        }
        val dialRes = RelayRoute.dial(failingDialer, "https://runner.example", "42", Secret(rccLeak))
        val failed = dialRes as RouteDialResult.Failed
        assertFalse(failed.failure.message.contains("rcc_"))
        assertFalse(failed.failure.message.contains("rhc_"))
        assertEquals("dial failed for [redacted] and [redacted]", failed.failure.message)
    }
}
