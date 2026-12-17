package com.obitoabyss.reanimex.web

import com.obitoabyss.reanimex.data.DebugLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AuditFixesRegressionTest {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    @Test
    fun debugLoggerHandlesConcurrentMultiThreadLoggingWithoutThrowing() {
        val logger = DebugLogger(null)
        val threads = 8
        val perThread = 250
        val pool = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threads)
        val firstError = AtomicReference<Throwable?>(null)

        try {
            repeat(threads) { tId ->
                pool.submit {
                    try {
                        startGate.await()
                        for (i in 0 until perThread) {
                            logger.log("DL", "worker-$tId msg-${i % 5}", isError = (i % 10 == 0))
                        }
                    } catch (t: Throwable) {
                        firstError.compareAndSet(null, t)
                    } finally {
                        doneGate.countDown()
                    }
                }
            }
            startGate.countDown()
            assertTrue("Concurrent logging timed out", doneGate.await(15, TimeUnit.SECONDS))
            val err = firstError.get()
            assertTrue("Expected zero concurrency errors, got: $err", err == null)
            assertTrue("Expected entries to stay bounded <= 600", logger.getEntries().size <= 600)
            assertTrue("Expected entries to be recorded", logger.getEntries().isNotEmpty())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun atomicJsonWriteGuardsDirectoriesAndOverwritesSafely() {
        val root = tmpFolder.newFolder("atomic_json")
        val target = File(root, "state.json")
        assertTrue(AudioCaptureUtils.writeJsonAtomically(target, """{"step":1}"""))
        assertEquals("""{"step":1}""", target.readText(Charsets.UTF_8))

        assertTrue(AudioCaptureUtils.writeJsonAtomically(target, """{"step":2}"""))
        assertEquals("""{"step":2}""", target.readText(Charsets.UTF_8))

        val dirTarget = File(root, "folder").apply { mkdirs() }
        assertFalse(AudioCaptureUtils.writeJsonAtomically(dirTarget, """{"step":3}"""))
    }
}
