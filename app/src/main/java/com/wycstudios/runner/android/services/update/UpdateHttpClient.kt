package com.wycstudios.runner.android.services.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

sealed class UpdateHttpResponse {
    data class Success(val body: String) : UpdateHttpResponse()
    data class NotFound(val statusCode: Int = 404) : UpdateHttpResponse()
    data class RateLimited(val statusCode: Int, val retryAfterSeconds: Long? = null) : UpdateHttpResponse()
    data class HttpError(val statusCode: Int) : UpdateHttpResponse()
}

interface UpdateHttpClient {
    suspend fun getLatestReleaseJson(
        url: String = LATEST_RELEASE_URL,
        userAgent: String,
    ): Result<UpdateHttpResponse>

    suspend fun getTextAsset(
        url: String,
        userAgent: String,
        maxBytes: Long = MAX_CHECKSUMS_BYTES,
    ): Result<String>

    suspend fun downloadFile(
        url: String,
        userAgent: String,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<Long>

    companion object {
        const val LATEST_RELEASE_URL: String =
            "https://api.github.com/repos/NewNoob2002/runner-android/releases/latest"
        const val NIGHTLY_RELEASE_URL: String =
            "https://api.github.com/repos/NewNoob2002/runner-android/releases/tags/nightly"
        const val GITHUB_API_VERSION: String = "2022-11-28"
        const val MAX_API_RESPONSE_BYTES: Long = 512L * 1024L
        const val MAX_CHECKSUMS_BYTES: Long = Sha256SumsParser.MAX_CHECKSUMS_BYTES.toLong()
        const val MAX_APK_BYTES: Long = 512L * 1024L * 1024L
    }
}

class OkHttpUpdateHttpClient(
    baseClient: OkHttpClient = defaultClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : UpdateHttpClient {
    // Always enforce manual redirect validation so redirects cannot downgrade scheme or escape allowed GitHub hosts.
    private val client: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override suspend fun getLatestReleaseJson(
        url: String,
        userAgent: String,
    ): Result<UpdateHttpResponse> = withContext(ioDispatcher) {
        executeSafely {
            executeWithAllowedRedirects(
                initialUrl = url,
                urlValidator = UpdateUrlValidator::isAllowedApiUrl,
                buildRequest = { targetUrl ->
                    Request.Builder()
                        .url(targetUrl)
                        .get()
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", UpdateHttpClient.GITHUB_API_VERSION)
                        .header("User-Agent", userAgent)
                        .build()
                },
            ) { response ->
                when (response.code) {
                    200 -> UpdateHttpResponse.Success(
                        readUtf8Bounded(response, UpdateHttpClient.MAX_API_RESPONSE_BYTES),
                    )
                    404 -> UpdateHttpResponse.NotFound(response.code)
                    403, 429 -> UpdateHttpResponse.RateLimited(
                        statusCode = response.code,
                        retryAfterSeconds = response.header("Retry-After")?.trim()?.toLongOrNull(),
                    )
                    else -> UpdateHttpResponse.HttpError(response.code)
                }
            }
        }
    }

    override suspend fun getTextAsset(
        url: String,
        userAgent: String,
        maxBytes: Long,
    ): Result<String> = withContext(ioDispatcher) {
        executeSafely {
            executeWithAllowedRedirects(
                initialUrl = url,
                urlValidator = UpdateUrlValidator::isAllowedDownloadUrl,
                buildRequest = { targetUrl ->
                    Request.Builder()
                        .url(targetUrl)
                        .get()
                        .header("Accept", "text/plain, */*")
                        .header("User-Agent", userAgent)
                        .build()
                },
            ) { response ->
                if (response.code != 200) {
                    throw IOException("Unexpected HTTP ${response.code} fetching release checksums.")
                }
                readUtf8Bounded(response, maxBytes)
            }
        }
    }

    override suspend fun downloadFile(
        url: String,
        userAgent: String,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<Long> = withContext(ioDispatcher) {
        executeSafely {
            executeWithAllowedRedirects(
                initialUrl = url,
                urlValidator = UpdateUrlValidator::isAllowedDownloadUrl,
                buildRequest = { targetUrl ->
                    Request.Builder()
                        .url(targetUrl)
                        .get()
                        .header("Accept", "application/octet-stream")
                        .header("User-Agent", userAgent)
                        .build()
                },
            ) { response ->
                if (response.code != 200) {
                    throw IOException("Unexpected HTTP ${response.code} downloading update APK.")
                }
                val body = response.body ?: throw IOException("Empty APK download response.")
                val totalBytes = body.contentLength().takeIf { it > 0L }
                if (totalBytes != null && totalBytes > UpdateHttpClient.MAX_APK_BYTES) {
                    throw IOException("APK download exceeds maximum allowed size.")
                }

                destination.parentFile?.mkdirs()
                val source = body.source()
                val buffer = ByteArray(16 * 1024)
                var written = 0L
                var lastReportedBytes = 0L
                var lastReportNano = System.nanoTime()
                onProgress(0L, totalBytes)

                FileOutputStream(destination).use { fos ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = source.read(buffer)
                        if (read == -1) break
                        written += read
                        if (written > UpdateHttpClient.MAX_APK_BYTES) {
                            throw IOException("APK download exceeded maximum allowed size.")
                        }
                        fos.write(buffer, 0, read)
                        val nowNano = System.nanoTime()
                        if (written - lastReportedBytes >= PROGRESS_STEP_BYTES ||
                            nowNano - lastReportNano >= PROGRESS_INTERVAL_NANOS
                        ) {
                            lastReportedBytes = written
                            lastReportNano = nowNano
                            onProgress(written, totalBytes)
                        }
                    }
                    fos.flush()
                    fos.fd.sync()
                }

                if (totalBytes != null && written != totalBytes) {
                    throw IOException("Incomplete APK download ($written of $totalBytes bytes).")
                }
                if (written <= 0L) {
                    throw IOException("Downloaded APK is empty.")
                }
                if (written != lastReportedBytes) {
                    onProgress(written, totalBytes)
                }
                written
            }
        }
    }

    private suspend inline fun <T> executeSafely(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (err: CancellationException) {
        throw err
    } catch (err: Throwable) {
        currentCoroutineContext().ensureActive()
        Result.failure(err)
    }

    private suspend fun <T> executeWithAllowedRedirects(
        initialUrl: String,
        urlValidator: (String) -> Boolean,
        buildRequest: (HttpUrl) -> Request,
        onResponse: suspend (Response) -> T,
    ): T {
        var currentUrl = initialUrl.trim()
        var redirects = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!urlValidator(currentUrl)) {
                throw SecurityException("Blocked disallowed update URL.")
            }
            val parsedUrl = currentUrl.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Invalid update URL.")
            val call = client.newCall(buildRequest(parsedUrl))
            var redirectLocation: String? = null
            var result: T? = null
            var hasResult = false

            withCallCancellation(call) {
                call.execute().use { response ->
                    if (response.code in REDIRECT_CODES) {
                        redirectLocation = response.header("Location")?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?: throw IOException("Redirect response missing Location header.")
                    } else {
                        result = onResponse(response)
                        hasResult = true
                    }
                }
            }

            if (hasResult) {
                @Suppress("UNCHECKED_CAST")
                return result as T
            }

            redirects++
            if (redirects > MAX_REDIRECTS) {
                throw IOException("Too many redirects while contacting GitHub Releases.")
            }
            val resolved = parsedUrl.resolve(redirectLocation!!)?.toString()
                ?: throw IOException("Malformed redirect target.")
            if (!urlValidator(resolved)) {
                throw SecurityException("Blocked redirect to disallowed host or scheme.")
            }
            currentUrl = resolved
        }
    }

    /**
     * Cancels [call] immediately on the cancelling thread while [block] is executing or reading a
     * blocking OkHttp stream, rather than waiting for the coroutine to finish unwinding.
     */
    private suspend fun <T> withCallCancellation(
        call: Call,
        block: suspend () -> T,
    ): T = coroutineScope {
        val finished = AtomicBoolean(false)
        val watcher = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!finished.get()) {
                    call.cancel()
                }
            }
        }
        try {
            block()
        } finally {
            finished.set(true)
            watcher.cancel()
        }
    }

    private suspend fun readUtf8Bounded(response: Response, maxBytes: Long): String {
        val body = response.body ?: return ""
        val contentLength = body.contentLength()
        if (contentLength > maxBytes) {
            throw IOException("Response body exceeded $maxBytes byte limit.")
        }
        val source = body.source()
        val buf = Buffer()
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = source.read(buf, 8192L)
            if (read == -1L) break
            total += read
            if (total > maxBytes) {
                throw IOException("Response body exceeded $maxBytes byte limit.")
            }
        }
        return buf.readUtf8()
    }

    companion object {
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private const val MAX_REDIRECTS = 5
        private const val PROGRESS_STEP_BYTES = 32L * 1024L
        private const val PROGRESS_INTERVAL_NANOS = 50_000_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
