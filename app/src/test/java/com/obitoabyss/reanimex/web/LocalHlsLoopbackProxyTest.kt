package com.obitoabyss.reanimex.web

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class LocalHlsLoopbackProxyTest {

    private val proxiesToClose = mutableListOf<LocalHlsLoopbackProxy>()
    private val serversToClose = mutableListOf<ServerSocket>()

    @After
    fun tearDown() {
        proxiesToClose.forEach { runCatching { it.shutdown() } }
        serversToClose.forEach { runCatching { it.close() } }
    }

    private fun startStubServer(handler: (String, Map<String, String>, java.io.OutputStream) -> Unit): ServerSocket {
        val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        serversToClose.add(ss)
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val sock = runCatching { ss.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
                        val reqLine = reader.readLine() ?: return@use
                        val path = reqLine.split(" ").getOrElse(1) { "/" }
                        val hdrs = LinkedHashMap<String, String>()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) hdrs[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                        }
                        handler(path, hdrs, s.getOutputStream())
                    }
                }
            }
        }
        return ss
    }

    // 1. Authentication failure: missing or wrong X-ReAnimeX-Token returns 403
    @Test
    fun rejectsMissingOrInvalidAuthToken() {
        val proxy = LocalHlsLoopbackProxy(allowLocalTest = true).also { proxiesToClose.add(it) }
        val url = "http://127.0.0.1:9999/seg.ts"
        assertTrue(proxy.registerMediaUrl(url))
        val proxyUrl = proxy.buildProxyUrl(url)

        val connMissing = (URL(proxyUrl).openConnection() as HttpURLConnection)
        assertEquals(403, connMissing.responseCode)
        connMissing.disconnect()

        val connWrong = (URL(proxyUrl).openConnection() as HttpURLConnection).apply {
            setRequestProperty(LocalHlsLoopbackProxy.TOKEN_HEADER, "deadbeef")
        }
        assertEquals(403, connWrong.responseCode)
        connWrong.disconnect()
    }

    // 2. Invalid / unregistered target URL rejected (never acts as an open proxy)
    @Test
    fun rejectsInvalidAndUnregisteredTargetUrls() {
        val proxy = LocalHlsLoopbackProxy(allowLocalTest = false).also { proxiesToClose.add(it) }
        assertFalse("Private IP registration must be rejected", proxy.registerMediaUrl("http://127.0.0.1:8080/secret"))
        assertFalse("File scheme must be rejected", proxy.registerMediaUrl("file:///etc/passwd"))

        val proxyUrl = proxy.buildProxyUrl("https://cdn.example.com/unregistered.ts")
        val conn = (URL(proxyUrl).openConnection() as HttpURLConnection).apply {
            proxy.buildProxyHeaders().forEach { (k, v) -> setRequestProperty(k, v) }
        }
        assertEquals(403, conn.responseCode)
        conn.disconnect()
    }

    // 3. Redirect to private/loopback IP is blocked by MediaUrlValidator
    @Test
    fun blocksRedirectToPrivateOrLoopbackIp() {
        val origin = java.net.URI("https://cdn.example.com/seg.ts")
        assertTrue(MediaUrlValidator.validateRedirect(origin, "http://127.0.0.1/admin", allowLocalTest = false).isFailure)
        assertTrue(MediaUrlValidator.validateRedirect(origin, "https://192.168.1.1/router", allowLocalTest = false).isFailure)
        assertTrue(MediaUrlValidator.validateRedirect(origin, "https://169.254.169.254/latest/meta-data", allowLocalTest = false).isFailure)
    }

    // 4. Cross-origin redirect strips Cookie, Authorization, Referer, and Origin
    @Test
    fun stripsSensitiveHeadersOnCrossOriginRedirect() {
        val destHeaders = CopyOnWriteArrayList<Map<String, String>>()
        val destServer = startStubServer { _, hdrs, out ->
            destHeaders.add(hdrs)
            val body = "OK_DEST".toByteArray()
            out.write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(body)
            out.flush()
        }
        val srcServer = startStubServer { _, _, out ->
            val loc = "http://127.0.0.1:${destServer.localPort}/final.ts"
            out.write("HTTP/1.1 302 Found\r\nLocation: $loc\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
        }
        val proxy = LocalHlsLoopbackProxy(allowLocalTest = true).also { proxiesToClose.add(it) }
        val srcUrl = "http://127.0.0.1:${srcServer.localPort}/start.ts"
        assertTrue(
            proxy.registerMediaUrl(
                srcUrl,
                mapOf(
                    "Cookie" to "session=SECRET_COOKIE",
                    "Authorization" to "Bearer SECRET_TOKEN",
                    "Referer" to "https://reanime.to/watch/1",
                    "Origin" to "https://reanime.to"
                )
            )
        )
        val conn = (URL(proxy.buildProxyUrl(srcUrl)).openConnection() as HttpURLConnection).apply {
            proxy.buildProxyHeaders().forEach { (k, v) -> setRequestProperty(k, v) }
        }
        assertEquals(200, conn.responseCode)
        assertEquals("OK_DEST", conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
        conn.disconnect()

        assertEquals(1, destHeaders.size)
        val seen = destHeaders[0]
        assertNull("Cookie must be stripped across origins", seen["cookie"])
        assertNull("Authorization must be stripped across origins", seen["authorization"])
        assertNull("Referer must be stripped across origins", seen["referer"])
        assertNull("Origin must be stripped across origins", seen["origin"])
    }

    // 5. Large streamed response preserves Content-Length, Content-Range, and exact bytes
    @Test
    fun streamsLargeResponseAndPreservesRangeHeaders() {
        val totalSize = 2 * 1024 * 1024 // 2 MB
        val chunk = ByteArray(16 * 1024) { (it % 251).toByte() }
        val upstream = startStubServer { _, hdrs, out ->
            val range = hdrs["range"]
            if (range == "bytes=0-1023") {
                val slice = chunk.copyOfRange(0, 1024)
                out.write(
                    "HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp2t\r\nContent-Length: 1024\r\nContent-Range: bytes 0-1023/$totalSize\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n".toByteArray()
                )
                out.write(slice)
                out.flush()
            } else {
                out.write(
                    "HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: $totalSize\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\n".toByteArray()
                )
                var remaining = totalSize
                while (remaining > 0) {
                    val toWrite = minOf(remaining, chunk.size)
                    out.write(chunk, 0, toWrite)
                    remaining -= toWrite
                }
                out.flush()
            }
        }
        val proxy = LocalHlsLoopbackProxy(allowLocalTest = true).also { proxiesToClose.add(it) }
        val url = "http://127.0.0.1:${upstream.localPort}/big.ts"
        assertTrue(proxy.registerMediaUrl(url))

        // Full 2 MB stream
        val connFull = (URL(proxy.buildProxyUrl(url)).openConnection() as HttpURLConnection).apply {
            proxy.buildProxyHeaders().forEach { (k, v) -> setRequestProperty(k, v) }
        }
        assertEquals(200, connFull.responseCode)
        assertEquals(totalSize.toString(), connFull.getHeaderField("Content-Length"))
        val received = connFull.inputStream.use { it.readBytes() }
        assertEquals(totalSize, received.size)
        connFull.disconnect()

        // 206 Range request
        val connRange = (URL(proxy.buildProxyUrl(url)).openConnection() as HttpURLConnection).apply {
            proxy.buildProxyHeaders("bytes=0-1023").forEach { (k, v) -> setRequestProperty(k, v) }
        }
        assertEquals(206, connRange.responseCode)
        assertEquals("bytes 0-1023/$totalSize", connRange.getHeaderField("Content-Range"))
        assertEquals(1024, connRange.inputStream.use { it.readBytes().size })
        connRange.disconnect()
    }

    // 6. Mid-stream cancellation verifies upstream write loop actually terminates after client disconnects
    @Test
    fun handlesMidStreamCancellationAndTerminatesUpstream() {
        val startedLatch = CountDownLatch(1)
        val upstreamAbortedLatch = CountDownLatch(1)
        val upstream = startStubServer { _, _, out ->
            startedLatch.countDown()
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 104857600\r\nConnection: close\r\n\r\n".toByteArray())
            val blk = ByteArray(32 * 1024)
            try {
                repeat(3200) {
                    out.write(blk)
                    out.flush()
                }
            } catch (_: Throwable) {
                upstreamAbortedLatch.countDown()
            }
        }
        val proxy = LocalHlsLoopbackProxy(allowLocalTest = true).also { proxiesToClose.add(it) }
        val url = "http://127.0.0.1:${upstream.localPort}/slow.ts"
        assertTrue(proxy.registerMediaUrl(url))

        val conn = (URL(proxy.buildProxyUrl(url)).openConnection() as HttpURLConnection).apply {
            proxy.buildProxyHeaders().forEach { (k, v) -> setRequestProperty(k, v) }
        }
        assertEquals(200, conn.responseCode)
        val firstBuf = ByteArray(1024)
        assertTrue(conn.inputStream.read(firstBuf) > 0)
        assertTrue(startedLatch.await(3, TimeUnit.SECONDS))
        // Disconnect client mid-stream and verify upstream write terminates promptly
        conn.inputStream.close()
        conn.disconnect()
        assertTrue("Upstream stream must abort promptly after client cancellation", upstreamAbortedLatch.await(5, TimeUnit.SECONDS))
    }

    // 7 & 8. Transient fallback eligibility vs permanent failures (404/410/400/401/416)
    @Test
    fun fallbackEligibilityAllowsTransientAndBlocksPermanentErrors() {
        assertTrue(LocalHlsLoopbackProxy.isEligibleForFallback(null, isNetworkOrTlsError = true))
        assertTrue(LocalHlsLoopbackProxy.isEligibleForFallback(403, isNetworkOrTlsError = false))
        assertTrue(LocalHlsLoopbackProxy.isEligibleForFallback(429, isNetworkOrTlsError = false))
        assertTrue(LocalHlsLoopbackProxy.isEligibleForFallback(502, isNetworkOrTlsError = false))
        assertTrue(LocalHlsLoopbackProxy.isEligibleForFallback(503, isNetworkOrTlsError = false))

        assertFalse(LocalHlsLoopbackProxy.isEligibleForFallback(404, isNetworkOrTlsError = false))
        assertFalse(LocalHlsLoopbackProxy.isEligibleForFallback(410, isNetworkOrTlsError = false))
        assertFalse(LocalHlsLoopbackProxy.isEligibleForFallback(400, isNetworkOrTlsError = false))
        assertFalse(LocalHlsLoopbackProxy.isEligibleForFallback(401, isNetworkOrTlsError = false))
        assertFalse(LocalHlsLoopbackProxy.isEligibleForFallback(416, isNetworkOrTlsError = false))

        // Real integrated fallback helper test: direct 503 -> automatic proxy fallback succeeds; direct 404 -> NOT retried
        val attempts503 = AtomicInteger(0)
        val flaky503 = startStubServer { _, _, out ->
            if (attempts503.incrementAndGet() == 1) {
                out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            } else {
                val ok = "RECOVERED_INTEGRATED".toByteArray()
                out.write("HTTP/1.1 200 OK\r\nContent-Length: ${ok.size}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(ok)
            }
            out.flush()
        }
        val attempts404 = AtomicInteger(0)
        val permanent404 = startStubServer { _, _, out ->
            attempts404.incrementAndGet()
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
        }

        val proxy = LocalHlsLoopbackProxy(allowLocalTest = true).also { proxiesToClose.add(it) }
        val tmpDir = createTempDir(prefix = "proxy_integrated_test")
        try {
            var fallbackUsedCount = 0
            val dest503 = java.io.File(tmpDir, "seg503.ts")
            val res503 = runBlocking {
                LocalHlsLoopbackProxy.fetchToFileWithOptionalFallback(
                    req = MediaHttpClient.HttpRequest(url = "http://127.0.0.1:${flaky503.localPort}/seg.ts", allowLocalTest = true),
                    dest = dest503,
                    maxBytes = 1024 * 1024L,
                    maxRetries = 1,
                    proxyEnabled = true,
                    proxy = proxy,
                    onFallbackUsed = { fallbackUsedCount++ }
                )
            }
            assertTrue("Integrated fallback must recover 503", res503 is MediaHttpClient.FetchResult.Success)
            assertEquals(1, fallbackUsedCount)
            assertEquals("RECOVERED_INTEGRATED", dest503.readText(Charsets.UTF_8))

            // Permanent 404 must NOT invoke proxy fallback
            val dest404 = java.io.File(tmpDir, "seg404.ts")
            val res404 = runBlocking {
                LocalHlsLoopbackProxy.fetchToFileWithOptionalFallback(
                    req = MediaHttpClient.HttpRequest(url = "http://127.0.0.1:${permanent404.localPort}/missing.ts", allowLocalTest = true),
                    dest = dest404,
                    maxBytes = 1024 * 1024L,
                    maxRetries = 1,
                    proxyEnabled = true,
                    proxy = proxy,
                    onFallbackUsed = { fallbackUsedCount++ }
                )
            }
            assertTrue("Permanent 404 must return HttpError", res404 is MediaHttpClient.FetchResult.HttpError)
            assertEquals("404 must not trigger proxy fallback", 1, fallbackUsedCount)
            assertEquals("404 must only hit upstream once", 1, attempts404.get())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    // 9. Clean proxy shutdown closes socket and marks not running
    @Test
    fun shutdownStopsProxyCleanly() {
        val proxy = LocalHlsLoopbackProxy(allowLocalTest = true).also { proxiesToClose.add(it) }
        val port = proxy.ensureStarted()
        assertTrue(port > 0)
        assertTrue(proxy.isRunning)
        proxy.shutdown()
        assertFalse(proxy.isRunning)
        assertEquals(-1, proxy.port)
    }

    // 10. Integrated exact 16-byte AES-128 key fallback tests (all 7 required scenarios)
    @Test
    fun exactKey16FallbackCoversTransientBlockingPermanentAndMalformedResponses() {
        val validKey16 = ByteArray(16) { (it + 1).toByte() }
        val proxy = LocalHlsLoopbackProxy(allowLocalTest = true).also { proxiesToClose.add(it) }

        // Scenario 1: Direct 503 -> proxy fallback succeeds
        val hits503 = AtomicInteger(0)
        val srv503 = startStubServer { _, _, out ->
            if (hits503.incrementAndGet() == 1) {
                out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            } else {
                out.write("HTTP/1.1 200 OK\r\nContent-Length: 16\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(validKey16)
            }
            out.flush()
        }
        var fb503 = 0
        val res503 = runBlocking {
            LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                url = "http://127.0.0.1:${srv503.localPort}/k503.bin",
                headers = emptyMap(),
                allowLocalTest = true,
                maxRetries = 1,
                proxyEnabled = true,
                proxy = proxy,
                onFallbackUsed = { fb503++ }
            )
        }
        assertTrue("Direct 503 must recover via proxy", res503.isSuccess)
        assertEquals(16, res503.getOrThrow().size)
        assertEquals(1, fb503)

        // Scenario 2: Direct 403 -> proxy fallback succeeds
        val hits403 = AtomicInteger(0)
        val srv403 = startStubServer { _, _, out ->
            if (hits403.incrementAndGet() == 1) {
                out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            } else {
                out.write("HTTP/1.1 200 OK\r\nContent-Length: 16\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(validKey16)
            }
            out.flush()
        }
        var fb403 = 0
        val res403 = runBlocking {
            LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                url = "http://127.0.0.1:${srv403.localPort}/k403.bin",
                headers = emptyMap(),
                allowLocalTest = true,
                maxRetries = 1,
                proxyEnabled = true,
                proxy = proxy,
                onFallbackUsed = { fb403++ }
            )
        }
        assertTrue("Direct 403 must remain eligible and recover via proxy", res403.isSuccess)
        assertEquals(16, res403.getOrThrow().size)
        assertEquals(1, fb403)

        // Scenario 3: Direct 404 -> does NOT invoke proxy fallback
        val hits404 = AtomicInteger(0)
        val srv404 = startStubServer { _, _, out ->
            hits404.incrementAndGet()
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
        }
        var fb404 = 0
        val res404 = runBlocking {
            LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                url = "http://127.0.0.1:${srv404.localPort}/k404.bin",
                headers = emptyMap(),
                allowLocalTest = true,
                maxRetries = 1,
                proxyEnabled = true,
                proxy = proxy,
                onFallbackUsed = { fb404++ }
            )
        }
        assertTrue(res404.isFailure)
        assertEquals(0, fb404)
        assertEquals(1, hits404.get())

        // Scenario 4: Direct 401 -> does NOT invoke proxy fallback
        val hits401 = AtomicInteger(0)
        val srv401 = startStubServer { _, _, out ->
            hits401.incrementAndGet()
            out.write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
        }
        var fb401 = 0
        val res401 = runBlocking {
            LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                url = "http://127.0.0.1:${srv401.localPort}/k401.bin",
                headers = emptyMap(),
                allowLocalTest = true,
                maxRetries = 1,
                proxyEnabled = true,
                proxy = proxy,
                onFallbackUsed = { fb401++ }
            )
        }
        assertTrue(res401.isFailure)
        assertEquals(0, fb401)
        assertEquals(1, hits401.get())

        // Scenario 5: 15-byte malformed key -> does NOT invoke proxy fallback
        val hits15 = AtomicInteger(0)
        val srv15 = startStubServer { _, _, out ->
            hits15.incrementAndGet()
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 15\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(ByteArray(15))
            out.flush()
        }
        var fb15 = 0
        val res15 = runBlocking {
            LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                url = "http://127.0.0.1:${srv15.localPort}/k15.bin",
                headers = emptyMap(),
                allowLocalTest = true,
                maxRetries = 1,
                proxyEnabled = true,
                proxy = proxy,
                onFallbackUsed = { fb15++ }
            )
        }
        assertTrue(res15.isFailure)
        assertEquals(0, fb15)
        assertEquals(1, hits15.get())

        // Scenario 6: Oversized 64-byte key response -> does NOT invoke proxy fallback
        val hits64 = AtomicInteger(0)
        val srv64 = startStubServer { _, _, out ->
            hits64.incrementAndGet()
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 64\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(ByteArray(64))
            out.flush()
        }
        var fb64 = 0
        val res64 = runBlocking {
            LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                url = "http://127.0.0.1:${srv64.localPort}/k64.bin",
                headers = emptyMap(),
                allowLocalTest = true,
                maxRetries = 1,
                proxyEnabled = true,
                proxy = proxy,
                onFallbackUsed = { fb64++ }
            )
        }
        assertTrue(res64.isFailure)
        assertEquals(0, fb64)
        assertEquals(1, hits64.get())

        // Scenario 7: Genuine network failure (connection reset/EOF before response) -> recovers via proxy
        val hitsNet = AtomicInteger(0)
        val srvNet = startStubServer { _, _, out ->
            if (hitsNet.incrementAndGet() == 1) {
                // Close immediately without writing HTTP status line -> triggers genuine IOException on direct attempt
                out.close()
            } else {
                out.write("HTTP/1.1 200 OK\r\nContent-Length: 16\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(validKey16)
                out.flush()
            }
        }
        var fbNet = 0
        val resNet = runBlocking {
            LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                url = "http://127.0.0.1:${srvNet.localPort}/knet.bin",
                headers = emptyMap(),
                allowLocalTest = true,
                maxRetries = 1,
                proxyEnabled = true,
                proxy = proxy,
                onFallbackUsed = { fbNet++ }
            )
        }
        assertTrue("Genuine network IO failure must recover via proxy", resNet.isSuccess)
        assertEquals(16, resNet.getOrThrow().size)
        assertEquals(1, fbNet)

        // Scenario 8: Redirect without valid Location header -> ValidationError, must NOT invoke proxy fallback
        val hitsBadRedir = AtomicInteger(0)
        val srvBadRedir = startStubServer { _, _, out ->
            hitsBadRedir.incrementAndGet()
            out.write("HTTP/1.1 302 Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
        }
        var fbBadRedir = 0
        val resBadRedir = runBlocking {
            LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                url = "http://127.0.0.1:${srvBadRedir.localPort}/kredir.bin",
                headers = emptyMap(),
                allowLocalTest = true,
                maxRetries = 1,
                proxyEnabled = true,
                proxy = proxy,
                onFallbackUsed = { fbBadRedir++ }
            )
        }
        assertTrue("Redirect missing Location must fail", resBadRedir.isFailure)
        assertEquals("Redirect validation failure must not invoke proxy fallback", 0, fbBadRedir)
        assertEquals("Origin must receive only the direct request", 1, hitsBadRedir.get())
    }
}
