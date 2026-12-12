package com.obitoabyss.reanimex.web

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class MediaHttpClientTest {

    private data class MockResponse(
        val status: Int,
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray = ByteArray(0)
    )

    private lateinit var server: ServerSocket
    private lateinit var baseUrl: String
    private lateinit var tempDir: File
    private val routes = ConcurrentHashMap<String, () -> MockResponse>()
    @Volatile private var running = true

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("media_http_test").toFile()
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        baseUrl = "http://127.0.0.1:${server.localPort}"
        Thread {
            while (running && !server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                Thread {
                    sock.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        val reqLine = reader.readLine().orEmpty()
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                        }
                        val path = reqLine.split(" ").getOrNull(1)?.substringBefore("?") ?: "/"
                        val resp = routes[path]?.invoke() ?: MockResponse(404)
                        val out = s.getOutputStream()
                        val sb = StringBuilder()
                        sb.append("HTTP/1.1 ${resp.status} OK\r\n")
                        sb.append("Content-Length: ${resp.body.size}\r\n")
                        sb.append("Connection: close\r\n")
                        resp.headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
                        sb.append("\r\n")
                        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
                        if (resp.body.isNotEmpty()) out.write(resp.body)
                        out.flush()
                    }
                }.start()
            }
        }.apply { isDaemon = true }.start()
    }

    @After
    fun tearDown() {
        running = false
        runCatching { server.close() }
        tempDir.deleteRecursively()
    }

    @Test
    fun followsRelativeRedirectAndEnforcesMaxHops() = runBlocking {
        routes["/start"] = { MockResponse(302, mapOf("Location" to "/final")) }
        routes["/final"] = { MockResponse(200, body = ByteArray(64) { 0x47 }) }
        routes["/loop"] = { MockResponse(302, mapOf("Location" to "/loop")) }

        val okFile = File(tempDir, "ok.bin")
        val res = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest("$baseUrl/start", allowLocalTest = true),
            okFile,
            maxBytes = 1024 * 1024
        )
        assertTrue(res is MediaHttpClient.FetchResult.Success)
        assertEquals(64L, okFile.length())

        val loopFile = File(tempDir, "loop.bin")
        val loopRes = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest("$baseUrl/loop", allowLocalTest = true),
            loopFile,
            maxBytes = 1024 * 1024
        )
        assertTrue(loopRes is MediaHttpClient.FetchResult.ValidationError)
    }

    @Test
    fun handles206PartialAnd200RangeSlicing() = runBlocking {
        val full = ByteArray(100) { it.toByte() }
        routes["/range206"] = {
            MockResponse(206, mapOf("Content-Range" to "bytes 10-29/100"), full.copyOfRange(10, 30))
        }
        routes["/range200"] = { MockResponse(200, body = full) }

        val f206 = File(tempDir, "r206.bin")
        val r206 = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest("$baseUrl/range206", byteRangeStart = 10, byteRangeEnd = 29, allowLocalTest = true),
            f206,
            maxBytes = 1024
        )
        assertTrue(r206 is MediaHttpClient.FetchResult.Success)
        assertArrayEquals(full.copyOfRange(10, 30), f206.readBytes())

        val f200 = File(tempDir, "r200.bin")
        val r200 = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest("$baseUrl/range200", byteRangeStart = 10, byteRangeEnd = 29, allowLocalTest = true),
            f200,
            maxBytes = 1024
        )
        assertTrue(r200 is MediaHttpClient.FetchResult.Success)
        assertArrayEquals(full.copyOfRange(10, 30), f200.readBytes())
    }

    @Test
    fun retries503AndFailsFastOn403() = runBlocking {
        val hits503 = AtomicInteger(0)
        val hits403 = AtomicInteger(0)
        routes["/flaky"] = {
            if (hits503.incrementAndGet() == 1) {
                MockResponse(503, mapOf("Retry-After" to "1"))
            } else {
                MockResponse(200, body = ByteArray(16) { 1 })
            }
        }
        routes["/expired"] = {
            hits403.incrementAndGet()
            MockResponse(403)
        }

        val f1 = File(tempDir, "flaky.bin")
        val r1 = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest("$baseUrl/flaky", allowLocalTest = true),
            f1,
            maxBytes = 1024,
            maxRetries = 3
        )
        assertTrue(r1 is MediaHttpClient.FetchResult.Success)
        assertEquals(2, hits503.get())

        val f2 = File(tempDir, "expired.bin")
        val r2 = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest("$baseUrl/expired", allowLocalTest = true),
            f2,
            maxBytes = 1024,
            maxRetries = 3
        )
        assertTrue(r2 is MediaHttpClient.FetchResult.HttpError)
        assertEquals(1, hits403.get())
    }

    @Test
    fun boundedKeyFetchAcceptsExact16BytesAndRejectsOthers() = runBlocking {
        val exact16 = ByteArray(16) { (it + 1).toByte() }
        routes["/key16"] = { MockResponse(200, body = exact16) }
        routes["/key15"] = { MockResponse(200, body = ByteArray(15)) }
        routes["/keyHtml"] = { MockResponse(200, body = "<html><body>404 Not Found</body></html>".toByteArray()) }

        val ok = MediaHttpClient.fetchExactKey16("$baseUrl/key16", allowLocalTest = true)
        assertTrue(ok.isSuccess)
        assertArrayEquals(exact16, ok.getOrThrow())

        assertTrue(MediaHttpClient.fetchExactKey16("$baseUrl/key15", allowLocalTest = true).isFailure)
        assertTrue(MediaHttpClient.fetchExactKey16("$baseUrl/keyHtml", allowLocalTest = true).isFailure)
    }

    @Test
    fun normalizedManifestFingerprintToleratesTokenRotationAndDetectsLayoutChanges() {
        val baseSeg = NormalizedSegment(
            index = 0,
            url = "https://edge-01.cdn.example.com/ep1/seg0.ts?quality=1080&token=abc&expires=111",
            durationSec = 4.0,
            mediaSequence = 0L,
            encryption = TrackEncryptionState.ConfirmedAes128("https://k1.example.com/k?sig=1", "")
        )
        val rotatedSeg = baseSeg.copy(
            url = "https://edge-09.cdn.example.com/ep1/seg0.ts?expires=999&quality=1080&token=xyz",
            encryption = TrackEncryptionState.ConfirmedAes128("https://k2.example.com/k?sig=2", "")
        )
        val diffPathSeg = baseSeg.copy(url = "https://edge-01.cdn.example.com/ep1/alt_seg0.ts?quality=1080&token=abc")
        val diffDurSeg = baseSeg.copy(durationSec = 6.0)
        val gapSeg = baseSeg.copy(isGap = true)
        val discSeg = baseSeg.copy(isDiscontinuity = true)

        val mBase = NormalizedTrackManifest("ep-1", false, listOf(baseSeg))
        val mRotated = NormalizedTrackManifest("ep-1", false, listOf(rotatedSeg))
        val mDiffPath = NormalizedTrackManifest("ep-1", false, listOf(diffPathSeg))
        val mDiffDur = NormalizedTrackManifest("ep-1", false, listOf(diffDurSeg))
        val mGap = NormalizedTrackManifest("ep-1", false, listOf(gapSeg))
        val mDisc = NormalizedTrackManifest("ep-1", false, listOf(discSeg))

        assertEquals(mBase.fingerprint, mRotated.fingerprint)
        assertTrue(mBase.fingerprint != mDiffPath.fingerprint)
        assertTrue(mBase.fingerprint != mDiffDur.fingerprint)
        assertTrue(mBase.fingerprint != mGap.fingerprint)
        assertTrue(mBase.fingerprint != mDisc.fingerprint)
    }
}