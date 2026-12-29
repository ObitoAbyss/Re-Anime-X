package com.obitoabyss.reanimex.web

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional, opt-in local loopback (`127.0.0.1`) HTTP fallback proxy for Built-In HLS downloads.
 *
 * Normal vs. Fallback request path:
 * - Normal direct path: `MediaHttpClient` / `HlsPrefetchEngine` uses Android's `HttpURLConnection`
 *   (HTTP/1.1, system URLConnection stack).
 * - Fallback loopback proxy path: runs an independent OkHttp 5.x transport (HTTP/2 + HTTP/1.1 ALPN,
 *   fresh TLS/connection pool, custom DNS private-IP guard, browser-normalized headers, and strict
 *   origin-scoped Cookie/Referer/Origin/Authorization handling) behind a token-authenticated
 *   `127.0.0.1` ephemeral socket.
 *
 * Security invariants:
 * - Binds strictly to `127.0.0.1` on an ephemeral port (`0`).
 * - Requires a 256-bit CSPRNG per-session `X-ReAnimeX-Token` header (constant-time verified).
 * - Never acts as an open proxy: only explicitly registered media URLs validated by
 *   [MediaUrlValidator] are served, and every redirect hop is independently validated + DNS-checked
 *   to block private, loopback, link-local, and internal destinations.
 * - Origin-scoped credentials (`Cookie`, `Authorization`, `Referer`, `Origin`) are stripped on any
 *   cross-origin redirect hop.
 * - Streams large media responses in 16 KB chunks with bounded memory, upstream Call cancellation
 *   on client disconnect/shutdown, and full `Content-Length` / `Content-Range` preservation.
 */
class LocalHlsLoopbackProxy(
    private val allowLocalTest: Boolean = false,
    private val connectTimeoutMs: Long = 10_000L,
    private val readTimeoutMs: Long = 25_000L,
    private val cookieProvider: ((String) -> String?)? = null
) {
    companion object {
        const val TOKEN_HEADER = "X-ReAnimeX-Token"
        const val MAX_REDIRECTS = 5
        private const val MAX_REGISTERED_URLS = 4096
        private const val STREAM_BUFFER_BYTES = 16 * 1024

        /**
         * Determines whether a failed direct fetch is eligible for a single bounded fallback
         * attempt through the loopback proxy. Permanent failures (400, 401, 404, 410, 416,
         * unsupported encryption, malformed media) are NEVER retried through the proxy.
         */
        fun isEligibleForFallback(statusCode: Int?, isNetworkOrTlsError: Boolean): Boolean {
            if (isNetworkOrTlsError) return true
            val code = statusCode ?: return false
            return code == 403 || code == 408 || code == 429 || code in 500..599
        }

        /**
         * Shared bounded streaming fetch used by Engine 2 (`OfflineDownloadEngine`),
         * V2 captured-audio downloads (`HlsPrefetchEngine.downloadCapturedAudioManifestV2ToTs`),
         * and prefetch workers (`HlsPrefetchEngine.downloadToFile`):
         * - Direct `MediaHttpClient` (`HttpURLConnection`) request first.
         * - Single bounded fallback through [proxy] (OkHttp 5.x alternate stack) ONLY when
         *   [proxyEnabled] is true and the direct failure is eligible (never on 404/410/400/401/416).
         */
        suspend fun fetchToFileWithOptionalFallback(
            req: MediaHttpClient.HttpRequest,
            dest: java.io.File,
            maxBytes: Long,
            maxRetries: Int,
            proxyEnabled: Boolean,
            proxy: LocalHlsLoopbackProxy?,
            onFallbackUsed: (() -> Unit)? = null,
            forceProxy: Boolean = false,
            onFallbackAttempt: ((reason: String) -> Unit)? = null,
            onFallbackFailed: ((reason: String) -> Unit)? = null
        ): MediaHttpClient.FetchResult {
            val isLocalExtProxy = runCatching { MediaUrlValidator.isLocalExtensionProxy(URI(req.url)) }.getOrDefault(false)
            if (isLocalExtProxy) {
                return MediaHttpClient.fetchToFile(req, dest, maxBytes, maxRetries)
            }
            val attemptReason: String
            if (forceProxy && proxy != null) {
                attemptReason = "forced_debug"
            } else {
                val directRes = MediaHttpClient.fetchToFile(req, dest, maxBytes, maxRetries)
                if (directRes is MediaHttpClient.FetchResult.Success) return directRes
                if (!proxyEnabled || proxy == null) return directRes
                val eligible = when (directRes) {
                    is MediaHttpClient.FetchResult.IoError -> isEligibleForFallback(null, isNetworkOrTlsError = true)
                    is MediaHttpClient.FetchResult.HttpError -> isEligibleForFallback(directRes.statusCode, isNetworkOrTlsError = false)
                    else -> false
                }
                if (!eligible) return directRes
                attemptReason = when (directRes) {
                    is MediaHttpClient.FetchResult.HttpError -> "HTTP ${directRes.statusCode}"
                    is MediaHttpClient.FetchResult.IoError -> directRes.message.take(60)
                    else -> "eligible_error"
                }
            }
            onFallbackAttempt?.invoke(attemptReason)
            runCatching { dest.delete() }
            val fallbackRes = proxy.fetchToFileDirectOkHttp(req, dest, maxBytes)
            if (fallbackRes is MediaHttpClient.FetchResult.Success) {
                onFallbackUsed?.invoke()
            } else {
                onFallbackFailed?.invoke(fallbackRes.toString().take(90))
            }
            return fallbackRes
        }

        /**
         * Shared exact 16-byte AES-128 key fetch with optional bounded loopback proxy fallback.
         */
        suspend fun fetchExactKey16WithOptionalFallback(
            url: String,
            headers: Map<String, String>,
            allowLocalTest: Boolean,
            maxRetries: Int,
            proxyEnabled: Boolean,
            proxy: LocalHlsLoopbackProxy?,
            onFallbackUsed: (() -> Unit)? = null,
            forceProxy: Boolean = false,
            onFallbackAttempt: ((reason: String) -> Unit)? = null,
            onFallbackFailed: ((reason: String) -> Unit)? = null
        ): Result<ByteArray> {
            val isLocalExtProxy = runCatching { MediaUrlValidator.isLocalExtensionProxy(URI(url)) }.getOrDefault(false)
            if (isLocalExtProxy) {
                return MediaHttpClient.fetchExactKey16Detailed(
                    url = url,
                    headers = headers,
                    allowLocalTest = allowLocalTest,
                    maxRetries = maxRetries
                ).toResult()
            }
            val attemptReason: String
            if (forceProxy && proxy != null) {
                attemptReason = "forced_debug"
            } else {
                val direct = MediaHttpClient.fetchExactKey16Detailed(
                    url = url,
                    headers = headers,
                    allowLocalTest = allowLocalTest,
                    maxRetries = maxRetries
                )
                if (direct is MediaHttpClient.KeyFetchResult.Success) return direct.toResult()
                if (!proxyEnabled || proxy == null) return direct.toResult()
                val eligible = when (direct) {
                    is MediaHttpClient.KeyFetchResult.IoError -> isEligibleForFallback(null, isNetworkOrTlsError = true)
                    is MediaHttpClient.KeyFetchResult.HttpError -> isEligibleForFallback(direct.statusCode, isNetworkOrTlsError = false)
                    is MediaHttpClient.KeyFetchResult.ValidationError -> false
                    is MediaHttpClient.KeyFetchResult.Success -> false
                }
                if (!eligible) return direct.toResult()
                attemptReason = when (direct) {
                    is MediaHttpClient.KeyFetchResult.HttpError -> "HTTP ${direct.statusCode}"
                    is MediaHttpClient.KeyFetchResult.IoError -> direct.message.take(60)
                    else -> "eligible_error"
                }
            }
            onFallbackAttempt?.invoke(attemptReason)
            val fallback = proxy.fetchExactKey16DirectOkHttp(url, headers)
            if (fallback is MediaHttpClient.KeyFetchResult.Success) {
                onFallbackUsed?.invoke()
            } else {
                onFallbackFailed?.invoke(fallback.toString().take(90))
            }
            return fallback.toResult()
        }
    }

    private data class RegisteredMediaEntry(
        val canonicalUrl: String,
        val originUri: URI,
        val headers: Map<String, String>,
        val registeredAtMs: Long
    )

    private val sessionTokenBytes: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val sessionToken: String = sessionTokenBytes.joinToString("") { "%02x".format(it) }

    private val running = AtomicBoolean(false)
    private val registeredUrls = ConcurrentHashMap<String, RegisteredMediaEntry>()
    private val activeUpstreamCalls = ConcurrentHashMap.newKeySet<Call>()
    private val activeClientSockets = ConcurrentHashMap.newKeySet<Socket>()

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptExecutor: ExecutorService? = null
    @Volatile private var workerExecutor: ExecutorService? = null
    @Volatile private var boundPort: Int = -1

    private val okHttpClient: OkHttpClient by lazy {
        val disp = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 24
        }
        OkHttpClient.Builder()
            .dispatcher(disp)
            .connectionPool(ConnectionPool(24, 5, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(15_000L, TimeUnit.MILLISECONDS)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val addrs = Dns.SYSTEM.lookup(hostname)
                    if (!allowLocalTest) {
                        for (addr in addrs) {
                            if (isRestrictedIp(addr)) {
                                throw IOException("Blocked private/internal resolved IP for $hostname: ${addr.hostAddress}")
                            }
                        }
                    }
                    return addrs
                }
            })
            .build()
    }

    val port: Int get() = boundPort
    val isRunning: Boolean get() = running.get() && boundPort > 0

    @Synchronized
    fun ensureStarted(): Int {
        if (running.get() && boundPort > 0) return boundPort
        val ss = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        boundPort = ss.localPort
        running.set(true)

        val acceptPool = Executors.newSingleThreadExecutor { r ->
            Thread(r, "ReAnimeX-ProxyAccept").apply { isDaemon = true }
        }
        val workerPool = Executors.newFixedThreadPool(6) { r ->
            Thread(r, "ReAnimeX-ProxyWorker").apply { isDaemon = true }
        }
        acceptExecutor = acceptPool
        workerExecutor = workerPool

        acceptPool.execute {
            while (running.get() && !ss.isClosed) {
                try {
                    val client = ss.accept()
                    activeClientSockets.add(client)
                    workerPool.execute {
                        try {
                            handleClientSocket(client)
                        } finally {
                            activeClientSockets.remove(client)
                            runCatching { client.close() }
                        }
                    }
                } catch (_: SocketException) {
                    break
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }
        return boundPort
    }

    /**
     * Registers an allowed media URL (and its origin-scoped headers) so the loopback proxy
     * will accept a bounded fallback request for it. Rejects invalid/private URLs and self-proxy URLs.
     */
    fun registerMediaUrl(rawUrl: String, headers: Map<String, String> = emptyMap()): Boolean {
        val uri = MediaUrlValidator.validate(rawUrl, allowLocalTest = allowLocalTest).getOrNull() ?: return false
        if (isSelfProxyUri(uri)) return false
        if (registeredUrls.size >= MAX_REGISTERED_URLS) {
            val oldest = registeredUrls.entries.minByOrNull { it.value.registeredAtMs }?.key
            if (oldest != null) registeredUrls.remove(oldest)
        }
        val canonical = uri.toString()
        registeredUrls[canonical] = RegisteredMediaEntry(
            canonicalUrl = canonical,
            originUri = uri,
            headers = headers.toMap(),
            registeredAtMs = System.currentTimeMillis()
        )
        return true
    }

    /**
     * Builds a loopback proxy URL for an already-registered [targetUrl].
     * Caller MUST send [TOKEN_HEADER] = [sessionToken] on the HTTP request.
     */
    fun buildProxyUrl(targetUrl: String): String {
        val p = ensureStarted()
        val encoded = URLEncoder.encode(targetUrl, "UTF-8")
        return "http://127.0.0.1:$p/proxy?url=$encoded"
    }

    fun buildProxyHeaders(extraRangeHeader: String? = null): Map<String, String> = buildMap {
        put(TOKEN_HEADER, sessionToken)
        if (!extraRangeHeader.isNullOrBlank()) put("Range", extraRangeHeader)
    }

    /**
     * Direct OkHttp HTTP/2 fallback download (cancellable on pause, full parallel pool).
     */
    suspend fun fetchToFileDirectOkHttp(
        req: MediaHttpClient.HttpRequest,
        dest: java.io.File,
        maxBytes: Long
    ): MediaHttpClient.FetchResult {
        currentCoroutineContext().ensureActive()
        val builder = Request.Builder().url(req.url).get()
        req.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v)
        }
        if (req.byteRangeStart != null && req.byteRangeEnd != null) {
            builder.header("Range", "bytes=${req.byteRangeStart}-${req.byteRangeEnd}")
        }
        val call = okHttpClient.newCall(builder.build())
        activeUpstreamCalls.add(call)
        return try {
            MediaHttpClient.executeWithImmediateCancel(call) { resp ->
                MediaHttpClient.writeValidatedResponseBody(
                    resp = resp,
                    finalUri = URI(resp.request.url.toString()),
                    dest = dest,
                    req = req,
                    maxBytes = maxBytes
                )
            }
        } catch (ce: CancellationException) {
            runCatching { dest.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { dest.delete() }
            MediaHttpClient.FetchResult.IoError(t.message ?: t.javaClass.simpleName)
        } finally {
            activeUpstreamCalls.remove(call)
        }
    }

    /**
     * Direct OkHttp HTTP/2 fallback for exact 16-byte AES-128 keys (cancellable on pause).
     */
    suspend fun fetchExactKey16DirectOkHttp(
        url: String,
        headers: Map<String, String>
    ): MediaHttpClient.KeyFetchResult {
        currentCoroutineContext().ensureActive()
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v)
        }
        val call = okHttpClient.newCall(builder.build())
        activeUpstreamCalls.add(call)
        return try {
            MediaHttpClient.executeWithImmediateCancel(call) { resp ->
                if (!resp.isSuccessful) {
                    return@executeWithImmediateCancel MediaHttpClient.KeyFetchResult.HttpError(
                        resp.code,
                        "HTTP ${resp.code}",
                        isPermanent = resp.code in listOf(400, 401, 403, 404, 410, 416)
                    )
                }
                val contentLen = resp.body?.contentLength() ?: -1L
                if (contentLen > 0L && contentLen != 16L) {
                    return@executeWithImmediateCancel MediaHttpClient.KeyFetchResult.ValidationError("Expected 16-byte AES key, got $contentLen")
                }
                val body = resp.body ?: return@executeWithImmediateCancel MediaHttpClient.KeyFetchResult.IoError("Empty key body")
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
                    return@executeWithImmediateCancel MediaHttpClient.KeyFetchResult.ValidationError("Expected 16-byte AES key, got $total")
                }
                MediaHttpClient.KeyFetchResult.Success(buf.copyOf(16))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            MediaHttpClient.KeyFetchResult.IoError(t.message ?: t.javaClass.simpleName)
        } finally {
            activeUpstreamCalls.remove(call)
        }
    }

    fun shutdown() {
        running.set(false)
        boundPort = -1
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeUpstreamCalls.forEach { runCatching { it.cancel() } }
        activeUpstreamCalls.clear()
        activeClientSockets.forEach { runCatching { it.close() } }
        activeClientSockets.clear()
        acceptExecutor?.shutdownNow()
        acceptExecutor = null
        workerExecutor?.shutdownNow()
        workerExecutor = null
        registeredUrls.clear()
        runCatching { okHttpClient.dispatcher.cancelAll() }
        runCatching { okHttpClient.connectionPool.evictAll() }
    }

    private fun isSelfProxyUri(uri: URI): Boolean {
        val p = boundPort
        if (p <= 0) return false
        val h = uri.host?.lowercase(Locale.US).orEmpty()
        return (h == "127.0.0.1" || h == "localhost") && uri.port == p
    }

    private fun isRestrictedIp(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) return true
        val bytes = addr.address
        if (bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // 100.64.0.0/10 CGNAT, 0.0.0.0/8, 127.0.0.0/8, 169.254.0.0/16, 10/8, 172.16/12, 192.168/16
            if (b0 == 0 || b0 == 10 || b0 == 127) return true
            if (b0 == 100 && b1 in 64..127) return true
            if (b0 == 169 && b1 == 254) return true
            if (b0 == 172 && b1 in 16..31) return true
            if (b0 == 192 && b1 == 168) return true
        } else if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xFF
            if ((first and 0xFE) == 0xFC) return true // IPv6 ULA fc00::/7
            // IPv4-mapped IPv6 ::ffff:0:0/96
            val isV4Mapped = (0 until 10).all { bytes[it] == 0.toByte() } &&
                bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
            if (isV4Mapped) {
                val b0 = bytes[12].toInt() and 0xFF
                val b1 = bytes[13].toInt() and 0xFF
                if (b0 == 0 || b0 == 10 || b0 == 127) return true
                if (b0 == 100 && b1 in 64..127) return true
                if (b0 == 169 && b1 == 254) return true
                if (b0 == 172 && b1 in 16..31) return true
                if (b0 == 192 && b1 == 168) return true
            }
        }
        return false
    }

    private fun handleClientSocket(socket: Socket) {
        socket.soTimeout = readTimeoutMs.toInt()
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream())

        val requestLine = readAsciiLine(input) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) {
            writeSimpleError(output, 400, "Bad Request", "Malformed request line")
            return
        }
        val method = parts[0].uppercase(Locale.US)
        val rawPathAndQuery = parts[1]
        if (method != "GET" && method != "HEAD") {
            writeSimpleError(output, 405, "Method Not Allowed", "Only GET/HEAD supported")
            return
        }

        val reqHeaders = LinkedHashMap<String, String>()
        while (true) {
            val line = readAsciiLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val k = line.substring(0, colon).trim().lowercase(Locale.US)
                val v = line.substring(colon + 1).trim()
                reqHeaders[k] = v
            }
        }

        // 1. Constant-time session token verification
        val providedToken = reqHeaders[TOKEN_HEADER.lowercase(Locale.US)].orEmpty()
        val tokenOk = providedToken.length == sessionToken.length &&
            MessageDigest.isEqual(providedToken.toByteArray(Charsets.UTF_8), sessionToken.toByteArray(Charsets.UTF_8))
        if (!tokenOk) {
            writeSimpleError(output, 403, "Forbidden", "Missing or invalid loopback proxy token")
            return
        }

        // 2. Parse and validate registered target URL
        val targetUrl = extractQueryParam(rawPathAndQuery, "url")
        if (targetUrl.isNullOrBlank()) {
            writeSimpleError(output, 400, "Bad Request", "Missing url parameter")
            return
        }
        val validatedUri = MediaUrlValidator.validate(targetUrl, allowLocalTest = allowLocalTest).getOrNull()
        if (validatedUri == null || isSelfProxyUri(validatedUri)) {
            writeSimpleError(output, 403, "Forbidden", "Target URL rejected by validator")
            return
        }
        val entry = registeredUrls[validatedUri.toString()]
        if (entry == null) {
            writeSimpleError(output, 403, "Forbidden", "Target URL is not registered for fallback")
            return
        }

        val clientRange = reqHeaders["range"]
        streamUpstreamWithRedirects(method, entry, clientRange, output)
    }

    private fun streamUpstreamWithRedirects(
        method: String,
        entry: RegisteredMediaEntry,
        clientRange: String?,
        output: BufferedOutputStream
    ) {
        var currentUri = entry.originUri
        var redirects = 0
        var activeResp: Response? = null
        var headersSent = false
        var activeCall: Call? = null
        try {
            while (true) {
                if (!running.get() || Thread.currentThread().isInterrupted) {
                    writeSimpleError(output, 503, "Service Unavailable", "Proxy shutting down")
                    return
                }
                if (isSelfProxyUri(currentUri)) {
                    writeSimpleError(output, 403, "Forbidden", "Recursive proxy redirect blocked")
                    return
                }
                val sameAsOrigin = MediaUrlValidator.isSameOrigin(entry.originUri, currentUri)
                val reqBuilder = Request.Builder().url(currentUri.toString())
                if (method == "HEAD") reqBuilder.head() else reqBuilder.get()

                // Browser-normalized alternate headers (distinct from direct HttpURLConnection path)
                reqBuilder.header(
                    "User-Agent",
                    entry.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                        ?: "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
                reqBuilder.header("Accept", "*/*")
                reqBuilder.header("Accept-Language", "en-US,en;q=0.9")
                reqBuilder.header("Accept-Encoding", "identity")
                if (!clientRange.isNullOrBlank()) {
                    reqBuilder.header("Range", clientRange)
                }

                // Origin-scoped credentials: NEVER leak Cookie/Authorization/Referer/Origin across origins!
                for ((k, v) in entry.headers) {
                    val lk = k.lowercase(Locale.US)
                    if (lk == "user-agent" || lk == "accept" || lk == "accept-encoding" || lk == "range" || lk == "host") continue
                    val isSensitive = lk == "cookie" || lk == "authorization" || lk == "referer" || lk == "origin"
                    if (isSensitive && !sameAsOrigin) continue
                    if (v.isNotBlank()) reqBuilder.header(k, v)
                }
                if (sameAsOrigin && entry.headers.keys.none { it.equals("Cookie", true) }) {
                    val freshCookie = runCatching { cookieProvider?.invoke(currentUri.toString()) }.getOrNull()
                    if (!freshCookie.isNullOrBlank()) reqBuilder.header("Cookie", freshCookie)
                }

                val call = okHttpClient.newCall(reqBuilder.build())
                activeCall = call
                activeUpstreamCalls.add(call)
                val resp = call.execute()
                activeResp = resp

                if (resp.code in setOf(301, 302, 303, 307, 308)) {
                    val loc = resp.header("Location")
                    resp.close()
                    activeResp = null
                    activeUpstreamCalls.remove(call)
                    activeCall = null
                    if (loc.isNullOrBlank()) {
                        writeSimpleError(output, 502, "Bad Gateway", "Redirect missing Location")
                        return
                    }
                    if (redirects >= MAX_REDIRECTS) {
                        writeSimpleError(output, 502, "Bad Gateway", "Too many redirects")
                        return
                    }
                    val nextUri = MediaUrlValidator.validateRedirect(currentUri, loc, allowLocalTest = allowLocalTest)
                        .getOrElse { err ->
                            writeSimpleError(output, 403, "Forbidden", "Blocked redirect: ${err.message}")
                            return
                        }
                    if (isSelfProxyUri(nextUri)) {
                        writeSimpleError(output, 403, "Forbidden", "Recursive proxy redirect blocked")
                        return
                    }
                    currentUri = nextUri
                    redirects++
                    continue
                }

                // Stream upstream response status, required headers, and body in bounded 16 KB chunks
                val statusText = resp.message.ifBlank { if (resp.code == 200) "OK" else "Status" }
                val sb = StringBuilder()
                sb.append("HTTP/1.1 ").append(resp.code).append(' ').append(statusText).append("\r\n")
                resp.header("Content-Type")?.let { sb.append("Content-Type: ").append(it).append("\r\n") }
                resp.header("Content-Length")?.let { sb.append("Content-Length: ").append(it).append("\r\n") }
                resp.header("Content-Range")?.let { sb.append("Content-Range: ").append(it).append("\r\n") }
                resp.header("Accept-Ranges")?.let { sb.append("Accept-Ranges: ").append(it).append("\r\n") }
                sb.append("Connection: close\r\n\r\n")
                output.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
                output.flush()
                headersSent = true

                if (method != "HEAD") {
                    val bodyStream = resp.body.byteStream()
                    val buf = ByteArray(STREAM_BUFFER_BYTES)
                    while (running.get() && !Thread.currentThread().isInterrupted) {
                        val n = bodyStream.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
                return
            }
        } catch (e: IOException) {
            activeCall?.cancel()
            if (!headersSent) {
                runCatching { writeSimpleError(output, 502, "Bad Gateway", e.message ?: "Upstream IO error") }
            }
        } finally {
            runCatching { activeResp?.close() }
            activeCall?.let {
                activeUpstreamCalls.remove(it)
                if (!running.get()) runCatching { it.cancel() }
            }
        }
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var b = input.read()
        if (b == -1) return null
        while (b != -1) {
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                baos.write(b)
                if (baos.size() > 8192) break
            }
            b = input.read()
        }
        return baos.toString("ISO-8859-1")
    }

    private fun extractQueryParam(pathAndQuery: String, key: String): String? {
        val qIdx = pathAndQuery.indexOf('?')
        if (qIdx < 0) return null
        val path = pathAndQuery.substring(0, qIdx)
        if (path != "/proxy") return null
        val query = pathAndQuery.substring(qIdx + 1)
        for (pair in query.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == key) {
                return runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrNull()
            }
        }
        return null
    }

    private fun writeSimpleError(output: BufferedOutputStream, code: Int, reason: String, body: String) {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val hdr = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${bodyBytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(hdr.toByteArray(Charsets.ISO_8859_1))
        output.write(bodyBytes)
        output.flush()
    }
}
