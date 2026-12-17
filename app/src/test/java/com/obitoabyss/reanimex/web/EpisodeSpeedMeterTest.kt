package com.obitoabyss.reanimex.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class EpisodeSpeedMeterTest {

    @Test
    fun sumsParallelVideoAndAudioTracksWithoutOverwrite() {
        val clock = AtomicLong(10_000L)
        val meter = EpisodeSpeedMeter { clock.get() }
        val kb = 1024L
        val mb = 1024L * 1024L

        // Simulate 4 seconds of parallel Video (10 MB/s) + Audio (300 KB/s)
        for (step in 0 until 80) {
            clock.set(10_000L + step * 50L)
            meter.recordBytes(500L * kb) // 10 MB/s video
            meter.recordBytes(15L * kb)  // 300 KB/s audio
        }

        val speed = meter.currentSpeedBps()
        val expectedMin = (9.5 * mb).toLong()
        val expectedMax = (10.6 * mb).toLong()
        assertTrue("Expected combined speed in 9.5..10.6 MB/s, got $speed", speed in expectedMin..expectedMax)
    }

    @Test
    fun decaysSmoothlyToZeroWhenNetworkDrops() {
        val clock = AtomicLong(50_000L)
        val meter = EpisodeSpeedMeter { clock.get() }
        val mb = 1024L * 1024L

        for (step in 0 until 40) {
            clock.set(50_000L + step * 50L)
            meter.recordBytes(512L * 1024L) // ~10 MB/s
        }
        val activeSpeed = meter.currentSpeedBps()
        assertTrue("Expected active speed > 8 MB/s, got $activeSpeed", activeSpeed > 8L * mb)

        clock.set(52_000L + 1_000L)
        val halfDecayed = meter.currentSpeedBps()
        assertTrue("Expected speed to decay after 1s idle", halfDecayed < activeSpeed && halfDecayed > 0L)

        clock.set(52_000L + 2_500L)
        assertEquals(0L, meter.currentSpeedBps())
    }

    @Test
    fun audioFinishingEarlyDoesNotZeroActiveVideoSpeed() {
        val clock = AtomicLong(20_000L)
        val meter = EpisodeSpeedMeter { clock.get() }
        val mb = 1024L * 1024L

        for (dt in 0 until 3_000 step 100) {
            clock.set(20_000L + dt)
            meter.recordBytes(800L * 1024L) // 8 MB/s video
            if (dt < 1_500) {
                meter.recordBytes(30L * 1024L) // 300 KB/s audio
            }
        }
        val speed = meter.currentSpeedBps()
        assertTrue("Expected ~8 MB/s after audio completes, got $speed", speed in (7L * mb)..(9L * mb))
    }

    @Test
    fun directStreamSpeedDropReflectsLiveRateInsteadOfCumulativeAverage() {
        val clock = AtomicLong(100_000L)
        val meter = EpisodeSpeedMeter { clock.get() }
        val kb = 1024L

        // 5 seconds at 10 MB/s, then 5 seconds at 500 KB/s
        for (dt in 0 until 10_000 step 100) {
            clock.set(100_000L + dt)
            val chunk = if (dt < 5_000) 1024L * kb else 50L * kb
            meter.recordBytes(chunk)
        }
        val liveSpeed = meter.currentSpeedBps()
        assertTrue("Expected live speed near 500 KB/s, got $liveSpeed", liveSpeed in (400L * kb)..(600L * kb))
    }

    @Test
    fun handlesHighContentionMultiThreadedWritesAndNegativeClockOrigin() {
        val clock = AtomicLong(-50_000L) // negative monotonic origin
        val meter = EpisodeSpeedMeter { clock.get() }
        val threads = 16
        val writesPerThread = 2_000
        val pool = Executors.newFixedThreadPool(threads)
        val latch = CountDownLatch(threads)

        for (t in 0 until threads) {
            pool.execute {
                try {
                    for (i in 0 until writesPerThread) {
                        meter.recordBytes(1024L)
                    }
                } finally {
                    latch.countDown()
                }
            }
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()

        // 16 * 2000 * 1024 = 32 MB in first 250ms clamped window
        val speed = meter.currentSpeedBps()
        assertTrue("Expected positive speed under contention, got $speed", speed > 0L)

        meter.reset()
        assertEquals(0L, meter.currentSpeedBps())
    }
}
