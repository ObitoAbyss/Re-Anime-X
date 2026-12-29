package com.obitoabyss.reanimex.web

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Pure-Kotlin HTTP transport for Engine 2 (`OfflineDownloadEngine`) backed by a shared
 * HTTP/2 + ConnectionPool `OkHttpClient` for fast multiplexed HLS segment downloads.
 *
 * Features:
 * - Shared OkHttp `ConnectionPool` (24 idle connections, 5 min keep-alive) with HTTP/2 + HTTP/1.1.
 * - Manual bounded redirects (max 5 hops), resolving relative `Location` headers via `MediaUrlValidator`,
 *   stripping `Cookie` and `Authorization` on cross-origin hops, and blocking `https -> http` downgrades.
 * - `Accept-Encoding: identity` on binary segment/key fetches so `Content-Length` stays accurate.
 * - `Content-Length` completeness check when a positive length is declared.
 * - RFC 7233 `Range` support: validates `206 Partial Content` `Content-Range`, slices `200 OK`
 *   representations to the exact requested `[start..end]` window, and rejects `416`.
 * - Coroutine-friendly `delay()` backoff with jitter on `429`/`503`/5xx/transient IO (honoring numeric
 *   `Retry-After`), failing fast on `400`/`403`/`404`/`410`/`416`, and immediate `Call.cancel()` on coroutine cancel.
 * - Bounded 17-byte read for exact 16-byte AES-128 keys.
 */
object MediaHttpClient {

    const val MAX_REDIRECTS = 5
    internal const val MIN_RESUME_SEGMENT_BYTES = 256L * 1024L
    private const val CONNECT_TIMEOUT_MS = 20_000L
    private const val MAX_RATE_LIMIT_EXTRA_RETRIES = 3
    private val hostRateLimitUntilMs = ConcurrentHashMap<String, AtomicLong>()

    private fun hostKeyFor(url: String): String? =
        runCatching { URI(url).host?.lowercase(Locale.US)?.takeIf { it.isNotBlank() } }.getOrNull()

    private fun recordHostRateLimitCooldown(host: String?, cooldownMs: Long) {
        if (host == null || cooldownMs <= 0L) return
        val until = System.currentTimeMillis() + cooldownMs.coerceAtMost(MAX_RETRY_AFTER_MS)
        val slot = hostRateLimitUntilMs.computeIfAbsent(host) { AtomicLong(0L) }
        slot.updateAndGet { prev -> maxOf(prev, until) }
    }

    private suspend fun awaitHostRateLimitCooldown(host: String?) {
        if (host == null) return
        val until = hostRateLimitUntilMs[host]?.get() ?: return
        val remaining = until - System.currentTimeMillis()
        if (remaining > 0L) {
            delay(remaining.coerceAtMost(MAX_RETRY_AFTER_MS) + Random.nextLong(50L, 300L))
        }
    }
    private const val READ_TIMEOUT_MS = 20_000L
    private const val WRITE_TIMEOUT_MS = 15_000L
    private const val MAX_RETRY_AFTER_MS = 10_000L

    private const val DNS_CACHE_TTL_MS = 60_000L

    internal fun createValidatedDns(delegate: Dns = Dns.SYSTEM): Dns = object : Dns {
        private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
        override fun lookup(hostname: String): List<InetAddress> {
            val now = System.currentTimeMillis()
            val hit = cache[hostname]
            if (hit != null && (now - hit.first) < DNS_CACHE_TTL_MS) {
                return hit.second
            }
            val addrs = delegate.lookup(hostname)
            if (addrs.isEmpty()) throw UnknownHostException("Empty DNS result for $hostname")
            for (addr in addrs) {
                if (MediaUrlValidator.isRestrictedAddress(addr)) {
                    throw UnknownHostException("DNS resolved to restricted IP for $hostname")
                }
            }
            cache[hostname] = now to addrs
            return addrs
        }
    }

    private val sharedClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(24, 5, TimeUnit.MINUTES))
            .dispatcher(Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 32
            })
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val strictDnsClient: OkHttpClient by lazy {
        sharedClient.newBuilder()
            .dns(createValidatedDns(Dns.SYSTEM))
            .build()
    }

    // Multi-lane HTTP/1.1 pool for binary HLS segments: prevents a single dropped cellular packet
    // from triggering HTTP/2 TCP head-of-line blocking across all parallel workers.
    private val binaryMediaClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(32, 5, TimeUnit.MINUTES))
            .dispatcher(Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 32
            })
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val strictBinaryMediaClient: OkHttpClient by lazy {
        binaryMediaClient.newBuilder()
            .dns(createValidatedDns(Dns.SYSTEM))
            .build()
    }

    /**
     * Executes an OkHttp [Call] while propagating coroutine cancellation immediately
     * (during both connect/header waits and mid-body streaming reads) via an unconfined watcher.
     */
    internal suspend fun <T> executeWithImmediateCancel(
        call: Call,
        block: suspend (Response) -> T
    ): T {
        currentCoroutineContext().ensureActive()
        val completed = AtomicBoolean(false)
        val cancelWatcher = CoroutineScope(currentCoroutineContext()).launch(
            context = Dispatchers.Unconfined,
            start = CoroutineStart.UNDISPATCHED
        ) {
            try {
                awaitCancellation()
            } finally {
                if (!completed.get()) {
                    runCatching { call.cancel() }
                }
            }
        }
        return try {
            call.execute().use { resp ->
                block(resp)
            }
        } finally {
            completed.set(true)
            cancelWatcher.cancel()
        }
    }

    data class HttpRequest(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val byteRangeStart: Long? = null,
        val byteRangeEnd: Long? = null,
        val isBinaryMedia: Boolean = true,
        val allowLocalTest: Boolean = false,
        val callTimeoutMs: Long = 0L,
        val onBytesRead: ((Long) -> Unit)? = null
    )

    sealed class FetchResult {
        data class Success(
            val bytesWritten: Long,
            val finalUri: URI,
            val statusCode: Int
        ) : FetchResult()

        data class HttpError(
            val statusCode: Int,
            val message: String,
            val retryAfterMs: Long? = null,
            val isPermanent: Boolean
        ) : FetchResult()

        data class ValidationError(val reason: String) : FetchResult()

        data class IoError(val message: String, val cause: Throwable? = null) : FetchResult()
    }

    suspend fun fetchToFile(
        req: HttpRequest,
        dest: File,
        maxBytes: Long,
        maxRetries: Int = 5
    ): FetchResult {
        val baseAttempts = maxRetries.coerceAtLeast(1)
        var lastResult: FetchResult = FetchResult.IoError("No attempts executed")
        var supportsRangeResume = req.byteRangeStart == null && req.byteRangeEnd == null
        val reqHost = hostKeyFor(req.url)
        var attempt = 0
        var rateLimitBonusLeft = MAX_RATE_LIMIT_EXTRA_RETRIES
        var didOptimistic416Reset = false
        while (attempt < baseAttempts) {
            currentCoroutineContext().ensureActive()
            awaitHostRateLimitCooldown(reqHost)
            val resumeLen = if (supportsRangeResume && dest.exists() && dest.length() >= MIN_RESUME_SEGMENT_BYTES) {
                dest.length()
            } else {
                0L
            }
            val attemptReq = if (resumeLen > 0L) req.copy(byteRangeStart = resumeLen) else req
            val res = fetchToFileOnce(attemptReq, dest, maxBytes)
            when (res) {
                is FetchResult.Success -> return res
                is FetchResult.ValidationError -> {
                    runCatching { dest.delete() }
                    return res
                }
                is FetchResult.HttpError -> {
                    val wasOptimisticResume416 = res.statusCode == 416 && attemptReq.byteRangeStart != null && req.byteRangeStart == null
                    if (wasOptimisticResume416) {
                        supportsRangeResume = false
                        runCatching { dest.delete() }
                        if (!didOptimistic416Reset) {
                            didOptimistic416Reset = true
                            lastResult = res
                            if (attempt >= baseAttempts - 1) {
                                // Grant exactly 1 reset-from-0 retry even on the final attempt
                                continue
                            }
                            attempt++
                            continue
                        }
                    }
                    val isRateLimited = res.statusCode == 429
                    val hasMoreAttempts = !res.isPermanent && (attempt < baseAttempts - 1 || (isRateLimited && rateLimitBonusLeft > 0))
                    if (!hasMoreAttempts || !supportsRangeResume || dest.length() < MIN_RESUME_SEGMENT_BYTES) {
                        runCatching { dest.delete() }
                    }
                    if (!hasMoreAttempts) return res
                    val waitMs = res.retryAfterMs?.coerceIn(250L, MAX_RETRY_AFTER_MS)
                        ?: if (isRateLimited) rateLimitBackoffDelayMs(attempt)
                        else backoffDelayMs(attempt)
                    if (isRateLimited) {
                        recordHostRateLimitCooldown(reqHost, waitMs)
                    }
                    delay(waitMs)
                    lastResult = res
                    if (isRateLimited && attempt >= baseAttempts - 1 && rateLimitBonusLeft > 0) {
                        rateLimitBonusLeft--
                    } else {
                        attempt++
                    }
                }
                is FetchResult.IoError -> {
                    if (attempt == baseAttempts - 1 || !supportsRangeResume || dest.length() < MIN_RESUME_SEGMENT_BYTES) {
                        runCatching { dest.delete() }
                    }
                    if (attempt == baseAttempts - 1) return res
                    delay(backoffDelayMs(attempt))
                    lastResult = res
                    attempt++
                }
            }
        }
        return lastResult
    }

    /**
     * Bounded exact 16-byte AES-128 key fetch: reads at most 17 bytes from the network stream
     * and rejects any response whose length is not strictly 16 bytes (including oversized HTML pages).
     */
    sealed class KeyFetchResult {
        data class Success(val bytes: ByteArray) : KeyFetchResult()
        data class HttpError(val statusCode: Int, val message: String, val isPermanent: Boolean) : KeyFetchResult()
        data class ValidationError(val reason: String, val cause: Throwable? = null) : KeyFetchResult()
        data class IoError(val message: String, val cause: Throwable? = null) : KeyFetchResult()

        fun toResult(): Result<ByteArray> = when (this) {
            is Success -> Result.success(bytes)
            is HttpError -> Result.failure(IllegalStateException(message))
            is ValidationError -> Result.failure(cause ?: IllegalArgumentException(reason))
            is IoError -> Result.failure(cause ?: java.io.IOException(message))
        }
    }

    suspend fun fetchExactKey16Detailed(
        url: String,
        headers: Map<String, String> = emptyMap(),
        allowLocalTest: Boolean = false,
        maxRetries: Int = 2
    ): KeyFetchResult {
        val totalAttempts = maxRetries.coerceAtLeast(1)
        var lastResult: KeyFetchResult = KeyFetchResult.IoError("Key fetch failed")
        for (attempt in 0 until totalAttempts) {
            currentCoroutineContext().ensureActive()
            val attemptRes = runCatching {
                val initialUri = MediaUrlValidator.validate(url, allowLocalTest = allowLocalTest).getOrThrow()
                val req = HttpRequest(url = initialUri.toString(), headers = headers, isBinaryMedia = true, allowLocalTest = allowLocalTest)
                openFollowingRedirects(req, initialUri) { resp, _ ->
                    val code = resp.code
                    if (code !in 200..299) {
                        val retryAfter = parseRetryAfterMs(resp.header("Retry-After"))
                        throw KeyHttpException(code, retryAfter, isPermanentStatus(code))
                    }
                    val body = resp.body ?: throw IllegalArgumentException("Empty AES-128 key response body")
                    val declLen = body.contentLength()
                    if (declLen > 0L && declLen != 16L) {
                        throw IllegalArgumentException("AES-128 key Content-Length must be 16 bytes, got $declLen")
                    }
                    val buf = ByteArray(17)
                    var total = 0
                    body.byteStream().use { inp ->
                        while (total < buf.size) {
                            val n = inp.read(buf, total, buf.size - total)
                            if (n <= 0) break
                            total += n
                        }
                    }
                    if (total != 16) {
                        throw IllegalArgumentException("AES-128 key must be exactly 16 bytes, got ${if (total > 16) ">16" else total}")
                    }
                    buf.copyOf(16)
                }
            }
            if (attemptRes.isSuccess) return KeyFetchResult.Success(attemptRes.getOrThrow())
            val err = attemptRes.exceptionOrNull()!!
            if (err is CancellationException) throw err
            when (err) {
                is IllegalArgumentException, is RedirectValidationException ->
                    return KeyFetchResult.ValidationError(err.message ?: "Invalid key, URL, or redirect", err)
                is KeyHttpException -> {
                    val res = KeyFetchResult.HttpError(err.code, err.message ?: "HTTP ${err.code}", err.isPermanent)
                    if (err.isPermanent || attempt == totalAttempts - 1) return res
                    lastResult = res
                    val waitMs = err.retryAfterMs?.coerceIn(250L, MAX_RETRY_AFTER_MS) ?: backoffDelayMs(attempt)
                    delay(waitMs)
                }
                else -> {
                    val res = KeyFetchResult.IoError(err.message ?: err.javaClass.simpleName, err)
                    if (attempt == totalAttempts - 1) return res
                    lastResult = res
                    delay(backoffDelayMs(attempt))
                }
            }
        }
        return lastResult
    }

    suspend fun fetchExactKey16(
        url: String,
        headers: Map<String, String> = emptyMap(),
        allowLocalTest: Boolean = false,
        maxRetries: Int = 2
    ): Result<ByteArray> = fetchExactKey16Detailed(url, headers, allowLocalTest, maxRetries).toResult()

    suspend fun fetchText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = 4L * 1024L * 1024L,
        allowLocalTest: Boolean = false,
        maxRetries: Int = 3
    ): Result<String> {
        val initialUri = MediaUrlValidator.validate(url, allowLocalTest = allowLocalTest)
            .getOrElse { return Result.failure(it) }
        val req = HttpRequest(url = initialUri.toString(), headers = headers, isBinaryMedia = false, allowLocalTest = allowLocalTest)
        var lastError: Throwable? = null
        val attempts = maxRetries.coerceAtLeast(1)
        for (attempt in 1..attempts) {
            currentCoroutineContext().ensureActive()
            var httpStatusCode: Int? = null
            val attemptRes = runCatching {
                openFollowingRedirects(req, initialUri) { resp, _ ->
                    val code = resp.code
                    if (code !in 200..299) {
                        httpStatusCode = code
                        throw IllegalStateException("HTTP $code")
                    }
                    val body = resp.body ?: return@openFollowingRedirects ""
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    body.byteStream().use { inp ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) throw IllegalArgumentException("Text response exceeded $maxBytes bytes")
                            out.write(buf, 0, n)
                        }
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            }
            if (attemptRes.isSuccess) return attemptRes
            val err = attemptRes.exceptionOrNull()
            if (err is CancellationException) throw err
            lastError = err
            val retryableHttp = httpStatusCode != null && (httpStatusCode == 429 || httpStatusCode in 500..599)
            val retryableIo = httpStatusCode == null && (err is IOException)
            if (attempt < attempts && (retryableHttp || retryableIo)) {
                delay(backoffDelayMs(attempt))
                continue
            }
            return Result.failure(err ?: IllegalStateException("Text fetch failed"))
        }
        return Result.failure(lastError ?: IllegalStateException("Text fetch failed"))
    }

    private suspend fun fetchToFileOnce(
        req: HttpRequest,
        dest: File,
        maxBytes: Long
    ): FetchResult {
        val initialUri = MediaUrlValidator.validate(req.url, allowLocalTest = req.allowLocalTest)
            .getOrElse { return FetchResult.ValidationError(it.message ?: "Invalid URL") }

        val hasRange = req.byteRangeStart != null && req.byteRangeEnd != null
        if (hasRange && (req.byteRangeStart!! < 0L || req.byteRangeEnd!! < req.byteRangeStart)) {
            return FetchResult.ValidationError("Invalid byte range: ${req.byteRangeStart}-${req.byteRangeEnd}")
        }
        val expectedRangeLen = if (hasRange) (req.byteRangeEnd!! - req.byteRangeStart!! + 1L) else -1L
        if (hasRange && maxBytes > 0L && expectedRangeLen > maxBytes) {
            return FetchResult.ValidationError("Requested range ($expectedRangeLen B) exceeds maxBytes ($maxBytes B)")
        }

        return try {
            openFollowingRedirects(req, initialUri) { resp, finalUri ->
                writeValidatedResponseBody(resp, finalUri, dest, req, maxBytes)
            }
        } catch (ce: CancellationException) {
            runCatching { dest.delete() }
            throw ce
        } catch (ve: RedirectValidationException) {
            runCatching { dest.delete() }
            FetchResult.ValidationError(ve.message ?: "Redirect validation failed")
        } catch (t: Throwable) {
            if (req.byteRangeEnd != null || dest.length() < MIN_RESUME_SEGMENT_BYTES) {
                runCatching { dest.delete() }
            }
            FetchResult.IoError(t.message ?: t.javaClass.simpleName, t)
        }
    }

    /**
     * Shared RFC 7233 range-validated and disk-checked response writer used by both
     * [MediaHttpClient] and [LocalHlsLoopbackProxy.fetchToFileDirectOkHttp].
     */
    internal suspend fun writeValidatedResponseBody(
        resp: Response,
        finalUri: URI,
        dest: File,
        req: HttpRequest,
        maxBytes: Long
    ): FetchResult {
        val code = resp.code
        if (code !in 200..299) {
            val retryAfter = parseRetryAfterMs(resp.header("Retry-After"))
            return FetchResult.HttpError(
                statusCode = code,
                message = "HTTP $code",
                retryAfterMs = retryAfter,
                isPermanent = isPermanentStatus(code)
            )
        }

        val body = resp.body ?: return FetchResult.ValidationError("Empty 0-byte response body")
        val hasRange = req.byteRangeStart != null && req.byteRangeEnd != null
        val isOpenResume = req.byteRangeStart != null && req.byteRangeStart > 0L && req.byteRangeEnd == null
        val expectedRangeLen = if (hasRange) (req.byteRangeEnd!! - req.byteRangeStart!! + 1L) else -1L
        if (hasRange && (req.byteRangeStart!! < 0L || req.byteRangeEnd!! < req.byteRangeStart!!)) {
            return FetchResult.ValidationError("Invalid byte range: ${req.byteRangeStart}..${req.byteRangeEnd}")
        }
        if (hasRange && maxBytes > 0L && expectedRangeLen > maxBytes) {
            return FetchResult.ValidationError("Requested range ($expectedRangeLen B) exceeds maxBytes ($maxBytes B)")
        }

        dest.parentFile?.mkdirs()

        if (isOpenResume) {
            val resumeOffset = req.byteRangeStart!!
            if (code == 206) {
                val cr = resp.header("Content-Range")
                val parsed = parseAndValidateResumeContentRange(cr, resumeOffset)
                    ?: return FetchResult.ValidationError("Mismatched resume Content-Range: $cr")
                val declaredPartLen = body.contentLength()
                val expectedTotal = parsed.total
                val written = copyStreamChecked(
                    input = body.byteStream(),
                    dest = dest,
                    expectedContentLength = declaredPartLen,
                    maxBytes = maxBytes,
                    expectedExactLen = if (declaredPartLen > 0L) declaredPartLen else -1L,
                    onBytesRead = req.onBytesRead,
                    append = true
                )
                if (written < 0L) {
                    return FetchResult.IoError("Truncated or oversized 206 resume response")
                }
                val finalLen = dest.length()
                if (expectedTotal != null && finalLen != expectedTotal) {
                    return FetchResult.IoError("Incomplete 206 resume ($finalLen/$expectedTotal)")
                }
                return FetchResult.Success(finalLen, finalUri, code)
            } else if (code != 200) {
                return FetchResult.ValidationError("Unexpected HTTP $code for open-ended resume")
            }
            // Server returned 200 OK instead of 206; fall through cleanly to full byte-0 overwrite (append = false)
        }

        if (hasRange) {
            if (code == 206) {
                val cr = resp.header("Content-Range")
                if (!isContentRangeMatching(cr, req.byteRangeStart!!, req.byteRangeEnd!!)) {
                    return FetchResult.ValidationError("Mismatched Content-Range: $cr")
                }
                val written = copyStreamChecked(body.byteStream(), dest, expectedRangeLen, maxBytes, expectedExactLen = expectedRangeLen, onBytesRead = req.onBytesRead)
                return if (written >= 0L) {
                    FetchResult.Success(written, finalUri, code)
                } else {
                    runCatching { dest.delete() }
                    FetchResult.ValidationError("Truncated or oversized 206 response")
                }
            } else if (code == 200) {
                // Server ignored Range and sent full representation: extract ONLY [start..end]
                val sliced = sliceStreamRange(body.byteStream(), dest, req.byteRangeStart!!, expectedRangeLen, req.onBytesRead)
                return if (sliced == expectedRangeLen) {
                    FetchResult.Success(sliced, finalUri, code)
                } else {
                    runCatching { dest.delete() }
                    FetchResult.ValidationError("200 response too short for requested range")
                }
            } else {
                return FetchResult.ValidationError("Unexpected HTTP $code for ranged request")
            }
        }

        val declaredLen = body.contentLength()
        if (maxBytes > 0L && declaredLen > maxBytes) {
            return FetchResult.ValidationError("Content-Length ($declaredLen) exceeds limit ($maxBytes)")
        }
        if (maxBytes <= 0L && !hasEnoughFreeSpace(dest, (if (declaredLen > 0L) declaredLen else 0L) + MIN_FREE_DISK_BYTES)) {
            return FetchResult.ValidationError("Insufficient storage space (need >200 MB free)")
        }
        val written = copyStreamChecked(
            input = body.byteStream(),
            dest = dest,
            expectedContentLength = declaredLen,
            maxBytes = maxBytes,
            expectedExactLen = if (declaredLen > 0L) declaredLen else -1L,
            onBytesRead = req.onBytesRead
        )
        return when {
            written == -2L || (maxBytes > 0L && dest.length() > maxBytes) -> {
                runCatching { dest.delete() }
                FetchResult.ValidationError("Response exceeded maxBytes ($maxBytes)")
            }
            written == 0L -> {
                runCatching { dest.delete() }
                FetchResult.ValidationError("Empty 0-byte response body")
            }
            written < 0L -> {
                if (dest.length() < MIN_RESUME_SEGMENT_BYTES || req.byteRangeEnd != null) {
                    runCatching { dest.delete() }
                }
                FetchResult.IoError("Truncated response (declared=$declaredLen, received=${dest.length()})")
            }
            else -> FetchResult.Success(written, finalUri, code)
        }
    }

    private suspend fun <T> openFollowingRedirects(
        req: HttpRequest,
        initialUri: URI,
        block: suspend (Response, URI) -> T
    ): T {
        var currentUri = initialUri
        var activeHeaders = sanitizeHeaders(req.headers)
        for (hop in 0..MAX_REDIRECTS) {
            currentCoroutineContext().ensureActive()
            val rb = Request.Builder()
                .url(currentUri.toString())
                .get()
            if (req.isBinaryMedia) {
                rb.header("Accept-Encoding", "identity")
            }
            if (req.byteRangeStart != null && req.byteRangeEnd != null) {
                rb.header("Range", "bytes=${req.byteRangeStart}-${req.byteRangeEnd}")
            } else if (req.byteRangeStart != null && req.byteRangeStart > 0L) {
                rb.header("Range", "bytes=${req.byteRangeStart}-")
            }
            activeHeaders.forEach { (k, v) -> rb.header(k, v) }

            val isLocalOrExt = req.allowLocalTest || MediaUrlValidator.isLocalExtensionProxy(currentUri)
            val baseClient = when {
                req.isBinaryMedia && isLocalOrExt -> binaryMediaClient
                req.isBinaryMedia -> strictBinaryMediaClient
                isLocalOrExt -> sharedClient
                else -> strictDnsClient
            }
            val client = if (req.callTimeoutMs > 0L) {
                baseClient.newBuilder()
                    .callTimeout(req.callTimeoutMs, TimeUnit.MILLISECONDS)
                    .build()
            } else {
                baseClient
            }
            val call = client.newCall(rb.build())
            var redirected = false
            val result: Any? = executeWithImmediateCancel(call) { resp ->
                val code = resp.code
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    if (hop >= MAX_REDIRECTS) {
                        throw RedirectValidationException("Exceeded max redirects ($MAX_REDIRECTS)")
                    }
                    val location = resp.header("Location")
                        ?: throw RedirectValidationException("Redirect HTTP $code missing Location header")
                    val nextUri = MediaUrlValidator.validateRedirect(currentUri, location, allowLocalTest = req.allowLocalTest)
                        .getOrElse { throw RedirectValidationException(it.message ?: "Invalid redirect target") }
                    if (!MediaUrlValidator.isSameOrigin(currentUri, nextUri)) {
                        activeHeaders = activeHeaders.filterKeys { k ->
                            val lk = k.lowercase(Locale.US)
                            lk != "cookie" && lk != "authorization"
                        }
                    }
                    currentUri = nextUri
                    redirected = true
                    null
                } else {
                    block(resp, currentUri)
                }
            }
            if (!redirected) {
                @Suppress("UNCHECKED_CAST")
                return result as T
            }
        }
        throw RedirectValidationException("Exceeded max redirects ($MAX_REDIRECTS)")
    }

    private suspend fun copyStreamChecked(
        input: InputStream,
        dest: File,
        expectedContentLength: Long,
        maxBytes: Long,
        expectedExactLen: Long,
        onBytesRead: ((Long) -> Unit)? = null,
        append: Boolean = false
    ): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        val existingBase = if (append && dest.exists()) dest.length() else 0L
        var nextSpaceCheckAt = 2L * 1024L * 1024L
        input.use { inp ->
            FileOutputStream(dest, append).use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = inp.read(buf)
                    if (n <= 0) break
                    total += n
                    onBytesRead?.invoke(n.toLong())
                    if (maxBytes > 0L && existingBase + total > maxBytes) return -2L
                    if (maxBytes <= 0L && total >= nextSpaceCheckAt) {
                        if (!hasEnoughFreeSpace(dest, MIN_FREE_DISK_BYTES)) return -1L
                        nextSpaceCheckAt = total + (2L * 1024L * 1024L)
                    }
                    out.write(buf, 0, n)
                }
            }
        }
        if (expectedExactLen > 0L && total != expectedExactLen) return -1L
        if (expectedContentLength > 0L && total != expectedContentLength) return -1L
        return total
    }

    private suspend fun sliceStreamRange(
        input: InputStream,
        dest: File,
        startOffset: Long,
        length: Long,
        onBytesRead: ((Long) -> Unit)? = null
    ): Long {
        val buf = ByteArray(64 * 1024)
        var skipped = 0L
        var written = 0L
        input.use { inp ->
            while (skipped < startOffset) {
                currentCoroutineContext().ensureActive()
                val toSkip = minOf(buf.size.toLong(), startOffset - skipped).toInt()
                val n = inp.read(buf, 0, toSkip)
                if (n <= 0) return -1L
                skipped += n
                onBytesRead?.invoke(n.toLong())
            }
            FileOutputStream(dest).use { out ->
                while (written < length) {
                    currentCoroutineContext().ensureActive()
                    val toRead = minOf(buf.size.toLong(), length - written).toInt()
                    val n = inp.read(buf, 0, toRead)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    written += n
                    onBytesRead?.invoke(n.toLong())
                }
            }
        }
        return written
    }

    data class ResumeContentRange(
        val start: Long,
        val end: Long,
        val total: Long?
    )

    /**
     * Validates an HTTP 206 `Content-Range` header for an open-ended resume request (`Range: bytes=<expectedStart>-`).
     * Requires `start == expectedStart`, `end >= start`, and when total length is present, `total > end`.
     */
    internal fun parseAndValidateResumeContentRange(header: String?, expectedStart: Long): ResumeContentRange? {
        if (header.isNullOrBlank() || expectedStart < 0L) return null
        val m = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE).matchEntire(header.trim()) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        if (start != expectedStart || end < start) return null
        val totalStr = m.groupValues[3]
        val total = if (totalStr == "*") {
            null
        } else {
            val t = totalStr.toLongOrNull() ?: return null
            if (t <= end) return null
            t
        }
        return ResumeContentRange(start = start, end = end, total = total)
    }

    /**
     * Opens a direct media stream using the shared validated OkHttp transport with manual bounded redirects,
     * DNS IP restriction checks, optional open-ended `Range: bytes=<resumeFrom>-`, and immediate `Call.cancel()`
     * on coroutine cancellation.
     */
    internal suspend fun <T> openDirectStream(
        url: String,
        headers: Map<String, String> = emptyMap(),
        resumeFrom: Long = 0L,
        rangeStart: Long? = null,
        rangeEnd: Long? = null,
        allowLocalTest: Boolean = false,
        block: suspend (Response, URI) -> T
    ): T {
        currentCoroutineContext().ensureActive()
        val initialUri = MediaUrlValidator.validate(url, allowLocalTest = allowLocalTest).getOrThrow()
        val req = HttpRequest(
            url = initialUri.toString(),
            headers = headers,
            byteRangeStart = rangeStart ?: if (resumeFrom > 0L) resumeFrom else null,
            byteRangeEnd = rangeEnd,
            isBinaryMedia = true,
            allowLocalTest = allowLocalTest
        )
        return openFollowingRedirects(req, initialUri, block)
    }

    private fun isContentRangeMatching(header: String?, reqStart: Long, reqEnd: Long): Boolean {
        if (header.isNullOrBlank()) return false
        val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE).find(header.trim()) ?: return false
        val start = m.groupValues[1].toLongOrNull() ?: return false
        val end = m.groupValues[2].toLongOrNull() ?: return false
        return start == reqStart && end == reqEnd
    }

    private val MIN_FREE_DISK_BYTES = 200L * 1024L * 1024L

    private fun hasEnoughFreeSpace(dest: File, requiredBytes: Long): Boolean {
        return runCatching {
            val dir = dest.parentFile ?: dest
            val usable = dir.usableSpace
            if (usable <= 0L) true else usable >= requiredBytes
        }.getOrDefault(true)
    }

    private fun sanitizeHeaders(raw: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        raw.forEach { (k, v) ->
            val lk = k.lowercase(Locale.US)
            if (lk == "referer" || lk == "origin" || lk == "user-agent" || lk == "accept" || lk == "cookie" || lk == "authorization") {
                out[k] = v
            }
        }
        return out
    }

    private fun isPermanentStatus(code: Int): Boolean =
        code == 400 || code == 401 || code == 403 || code == 404 || code == 410 || code == 416

    private fun parseRetryAfterMs(header: String?): Long? {
        val secs = header?.trim()?.toLongOrNull() ?: return null
        return (secs * 1000L).coerceAtLeast(250L)
    }

    private fun backoffDelayMs(attempt: Int): Long {
        val base = 450L * (1L shl attempt.coerceIn(0, 4))
        val jitter = Random.nextLong(0L, 250L)
        return (base + jitter).coerceAtMost(MAX_RETRY_AFTER_MS)
    }

    private fun rateLimitBackoffDelayMs(attempt: Int): Long {
        val base = (2000L * (1L shl attempt.coerceIn(0, 3))).coerceAtMost(10_000L)
        val jitter = Random.nextLong(200L, 700L)
        return (base + jitter).coerceAtMost(MAX_RETRY_AFTER_MS)
    }

    private class RedirectValidationException(message: String) : Exception(message)
    private class KeyHttpException(val code: Int, val retryAfterMs: Long?, val isPermanent: Boolean) : Exception("HTTP $code")
}
