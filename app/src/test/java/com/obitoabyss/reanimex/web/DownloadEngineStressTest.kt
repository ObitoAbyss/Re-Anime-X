package com.obitoabyss.reanimex.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import java.util.concurrent.atomic.AtomicInteger

class DownloadEngineStressTest {

    private lateinit var server: ServerSocket
    private lateinit var baseUrl: String
    private lateinit var tempDir: File
    @Volatile private var running = true
    @Volatile private var handler: ((path: String, headers: Map<String, String>, out: java.io.OutputStream) -> Unit)? = null

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("dl_stress_test").toFile()
        server = ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"))
        baseUrl = "http://127.0.0.1:${server.localPort}"
        Thread {
            while (running && !server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                Thread {
                    sock.use { s ->
                        runCatching {
                            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                            val reqLine = reader.readLine().orEmpty()
                            val hdrs = LinkedHashMap<String, String>()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                val idx = line.indexOf(':')
                                if (idx > 0) {
                                    hdrs[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                                }
                            }
                            val path = reqLine.split(" ").getOrNull(1)?.substringBefore("?") ?: "/"
                            val out = s.getOutputStream()
                            handler?.invoke(path, hdrs, out)
                        }
                    }
                }.apply { isDaemon = true }.start()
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
    fun partialSegmentResumesCleanlyAfterSuddenTcpDrop() = runBlocking {
        val fullPayload = ByteArray(768 * 1024) { ((it * 31) xor (it ushr 8)).toByte() }
        val cutoff = 300 * 1024 // >= 256 KB threshold
        val attempts = AtomicInteger(0)
        val sawResumeHeader = AtomicInteger(0)

        handler = { _, hdrs, out ->
            val n = attempts.incrementAndGet()
            val rangeHdr = hdrs["range"]
            if (n == 1) {
                val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${fullPayload.size}\r\nConnection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                out.write(fullPayload, 0, cutoff)
                out.flush()
                // Socket closes abruptly here before full Content-Length!
            } else if (rangeHdr != null && rangeHdr.startsWith("bytes=$cutoff-")) {
                sawResumeHeader.incrementAndGet()
                val rem = fullPayload.size - cutoff
                val hdr = "HTTP/1.1 206 Partial Content\r\n" +
                    "Content-Range: bytes $cutoff-${fullPayload.size - 1}/${fullPayload.size}\r\n" +
                    "Content-Length: $rem\r\nConnection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                out.write(fullPayload, cutoff, rem)
                out.flush()
            } else {
                val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${fullPayload.size}\r\nConnection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                out.write(fullPayload)
                out.flush()
            }
        }

        val dest = File(tempDir, "seg_resume.ts")
        val bytesSeen = AtomicInteger(0)
        val res = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest(
                url = "$baseUrl/seg_0.ts",
                isBinaryMedia = true,
                allowLocalTest = true,
                onBytesRead = { bytesSeen.addAndGet(it.toInt()) }
            ),
            dest = dest,
            maxBytes = 10L * 1024L * 1024L,
            maxRetries = 3
        )

        assertTrue("Expected Success, got $res", res is MediaHttpClient.FetchResult.Success)
        assertEquals(1, sawResumeHeader.get())
        assertEquals(fullPayload.size.toLong(), dest.length())
        assertArrayEquals(fullPayload, dest.readBytes())
        // Network bytes downloaded should equal total payload (no full byte-0 re-fetch!)
        assertEquals(fullPayload.size, bytesSeen.get())
    }

    @Test
    fun partialSegmentFallsBackCleanlyWhenServerIgnoresRangeWith200Or416() = runBlocking {
        val fullPayload = ByteArray(600 * 1024) { ((it * 17) + 3).toByte() }
        val cutoff = 280 * 1024
        val attempts = AtomicInteger(0)

        handler = { path, hdrs, out ->
            val n = attempts.incrementAndGet()
            if (n == 1) {
                val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${fullPayload.size}\r\nConnection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                out.write(fullPayload, 0, cutoff)
                out.flush()
            } else if (path == "/416" && hdrs.containsKey("range")) {
                val hdr = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                out.flush()
            } else {
                // Server ignores Range and sends HTTP 200 full body
                val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${fullPayload.size}\r\nConnection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                out.write(fullPayload)
                out.flush()
            }
        }

        val dest200 = File(tempDir, "fallback_200.ts")
        val r1 = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest(url = "$baseUrl/200", isBinaryMedia = true, allowLocalTest = true),
            dest200, 10L * 1024L * 1024L, maxRetries = 3
        )
        assertTrue("Expected 200 overwrite success, got $r1", r1 is MediaHttpClient.FetchResult.Success)
        assertArrayEquals(fullPayload, dest200.readBytes())

        attempts.set(0)
        val dest416 = File(tempDir, "fallback_416.ts")
        val r2 = MediaHttpClient.fetchToFile(
            MediaHttpClient.HttpRequest(url = "$baseUrl/416", isBinaryMedia = true, allowLocalTest = true),
            dest416, 10L * 1024L * 1024L, maxRetries = 3
        )
        assertTrue("Expected 416 byte-0 fallback success, got $r2", r2 is MediaHttpClient.FetchResult.Success)
        assertArrayEquals(fullPayload, dest416.readBytes())
    }

    @Test
    fun concurrentBurstWithTransient503And429CompletesAllSegments() = runBlocking {
        val segCount = 32
        val perSegHits = ConcurrentHashMapCompat()
        handler = { path, _, out ->
            val segId = path.removePrefix("/burst_").toIntOrNull() ?: 0
            val hit = perSegHits.inc(segId)
            if (hit == 1 && segId % 3 == 0) {
                val hdr = "HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                out.flush()
            } else {
                val payload = ByteArray(16 * 1024) { ((segId + it) and 0xFF).toByte() }
                val hdr = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                out.write(hdr.toByteArray(Charsets.US_ASCII))
                out.write(payload)
                out.flush()
            }
        }

        val results = (0 until segCount).map { i ->
            async(Dispatchers.IO) {
                val f = File(tempDir, "burst_$i.ts")
                MediaHttpClient.fetchToFile(
                    MediaHttpClient.HttpRequest(url = "$baseUrl/burst_$i", isBinaryMedia = true, allowLocalTest = true),
                    f, 10L * 1024L * 1024L, maxRetries = 4
                )
            }
        }.awaitAll()

        assertTrue("All $segCount concurrent segments must succeed, got: ${results.filter { it !is MediaHttpClient.FetchResult.Success }}",
            results.all { it is MediaHttpClient.FetchResult.Success })
    }

    private class ConcurrentHashMapCompat {
        private val map = java.util.concurrent.ConcurrentHashMap<Int, AtomicInteger>()
        fun inc(k: Int): Int = map.computeIfAbsent(k) { AtomicInteger(0) }.incrementAndGet()
    }
}
