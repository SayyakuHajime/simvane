package dev.simvane.core.telco

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * JVM/Android OkHttp implementation of [HttpTransport].
 * - Reuses a warm [ConnectionPool] + high-concurrency [Dispatcher] and caches pre-built
 *   [OkHttpClient] variants per `(allowRetry, followRedirects, timeoutMs)` tuple to avoid
 *   per-request builder allocations and maximize HTTP/2 + TLS session reuse.
 * - Strictly enforces no connection-failure or HTTP 503 auto-retry when [HttpRequest.allowRetry] is false,
 *   protecting payment creation and OTP endpoints from duplicate requests.
 */
class OkHttpTransport(
    private val client: OkHttpClient = defaultClient(),
) : HttpTransport {

    private data class ClientKey(
        val allowRetry: Boolean,
        val followRedirects: Boolean,
        val timeoutMs: Long?,
    )

    private val clientCache = ConcurrentHashMap<ClientKey, OkHttpClient>()

    private fun clientFor(request: HttpRequest): OkHttpClient {
        val key = ClientKey(
            allowRetry = request.allowRetry,
            followRedirects = request.followRedirects,
            timeoutMs = request.timeoutMs,
        )
        return clientCache.computeIfAbsent(key) {
            val builder = client.newBuilder()
                .followRedirects(request.followRedirects)
                .followSslRedirects(request.followRedirects)
                .retryOnConnectionFailure(request.allowRetry)

            val customTimeout = request.timeoutMs
            if (customTimeout != null && customTimeout > 0L) {
                builder
                    .callTimeout(customTimeout, TimeUnit.MILLISECONDS)
                    .connectTimeout(minOf(customTimeout, DEFAULT_CONNECT_TIMEOUT_MS), TimeUnit.MILLISECONDS)
                    .readTimeout(customTimeout, TimeUnit.MILLISECONDS)
                    .writeTimeout(minOf(customTimeout, DEFAULT_WRITE_TIMEOUT_MS), TimeUnit.MILLISECONDS)
            }

            if (!request.allowRetry) {
                // Strip Retry-After on HTTP 503 so OkHttp's RetryAndFollowUpInterceptor cannot auto-retry.
                builder.addNetworkInterceptor { chain ->
                    val resp = chain.proceed(chain.request())
                    if (resp.code == 503 && resp.header("Retry-After") != null) {
                        resp.newBuilder().removeHeader("Retry-After").build()
                    } else {
                        resp
                    }
                }
            }
            builder.build()
        }
    }

    override suspend fun execute(request: HttpRequest): HttpResponse {
        val effectiveClient = clientFor(request)

        val method = request.method.uppercase()
        val contentTypeHeader = request.headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value

        val requestBody = when {
            method == "GET" || method == "HEAD" -> null
            request.body != null -> {
                val mediaType = (contentTypeHeader ?: "application/json; charset=utf-8").toMediaTypeOrNull()
                request.body.toRequestBody(mediaType)
            }
            method == "POST" || method == "PUT" || method == "PATCH" -> {
                "".toRequestBody(contentTypeHeader?.toMediaTypeOrNull())
            }
            else -> null
        }

        val builder = Request.Builder()
            .url(request.url)
            .method(method, requestBody)

        for ((name, value) in request.headers) {
            builder.header(name, value)
        }

        return suspendCancellableCoroutine { cont ->
            val call = effectiveClient.newCall(builder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { resp ->
                            val result = HttpResponse(
                                statusCode = resp.code,
                                body = resp.body?.string().orEmpty(),
                                headers = resp.headers.toMultimap(),
                            )
                            if (cont.isActive) {
                                cont.resume(result)
                            }
                        }
                    } catch (t: Throwable) {
                        if (cont.isActive) {
                            cont.resumeWithException(t)
                        }
                    }
                }
            })
        }
    }

    companion object {
        private const val DEFAULT_CALL_TIMEOUT_MS = 15_000L
        private const val DEFAULT_CONNECT_TIMEOUT_MS = 8_000L
        private const val DEFAULT_READ_TIMEOUT_MS = 12_000L
        private const val DEFAULT_WRITE_TIMEOUT_MS = 10_000L

        fun defaultClient(): OkHttpClient {
            val dispatcher = Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 12
            }
            return OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
                .callTimeout(DEFAULT_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .connectTimeout(DEFAULT_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(DEFAULT_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .writeTimeout(DEFAULT_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
        }
    }
}
