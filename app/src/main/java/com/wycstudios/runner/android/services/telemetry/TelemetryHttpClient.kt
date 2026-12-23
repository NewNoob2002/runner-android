package com.wycstudios.runner.android.services.telemetry

import com.wycstudios.runner.android.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

fun interface TelemetryHttpClient {
    suspend fun post(payload: HeartbeatPayload): Boolean
}

class OkHttpTelemetryHttpClient(
    private val endpoint: String = "https://runnersh.dev/api/heartbeat",
    private val enabled: Boolean = BuildConfig.ENABLE_HEARTBEAT,
) : TelemetryHttpClient {
    private val json = Json { encodeDefaults = true }
    private val client by lazy {
        OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }

    override suspend fun post(payload: HeartbeatPayload): Boolean {
        if (!enabled) return false
        return suspendCancellableCoroutine { continuation ->
            val body = json.encodeToString(HeartbeatPayload.serializer(), payload)
            val request = Request.Builder()
                .url(endpoint)
                .post(body.toByteArray().toRequestBody("application/json".toMediaType()))
                .build()
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resume(false)

                override fun onResponse(call: Call, response: Response) {
                    continuation.resume(response.use { it.isSuccessful })
                }
            })
        }
    }
}
