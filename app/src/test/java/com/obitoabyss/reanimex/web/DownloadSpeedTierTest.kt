package com.obitoabyss.reanimex.web

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadSpeedTierTest {

    @Test
    fun mapsAllFiveSpeedTiersAccurately() {
        assertEquals(DownloadSpeedTier.NORMAL, DownloadSpeedTier.fromWorkerCount(4))
        assertEquals(DownloadSpeedTier.FAST, DownloadSpeedTier.fromWorkerCount(8))
        assertEquals(DownloadSpeedTier.MAX, DownloadSpeedTier.fromWorkerCount(12))
        assertEquals(DownloadSpeedTier.TURBO, DownloadSpeedTier.fromWorkerCount(16))
        assertEquals(DownloadSpeedTier.TURBO_MAX, DownloadSpeedTier.fromWorkerCount(20))
    }

    @Test
    fun separatesVideoAndAudioWorkerBudgets() {
        assertEquals(4, DownloadSpeedTier.NORMAL.workersForTrack(isAudioTrack = false, usesLocalExtProxy = false))
        assertEquals(4, DownloadSpeedTier.NORMAL.workersForTrack(isAudioTrack = true, usesLocalExtProxy = false))

        assertEquals(12, DownloadSpeedTier.MAX.workersForTrack(isAudioTrack = false, usesLocalExtProxy = false))
        assertEquals(8, DownloadSpeedTier.MAX.workersForTrack(isAudioTrack = true, usesLocalExtProxy = false))

        assertEquals(20, DownloadSpeedTier.TURBO_MAX.workersForTrack(isAudioTrack = false, usesLocalExtProxy = false))
        assertEquals(16, DownloadSpeedTier.TURBO_MAX.workersForTrack(isAudioTrack = true, usesLocalExtProxy = false))
    }

    @Test
    fun honorsFullSpeedTierForLocalExtensionProxyTracks() {
        assertEquals(20, DownloadSpeedTier.TURBO_MAX.workersForTrack(isAudioTrack = false, usesLocalExtProxy = true))
        assertEquals(16, DownloadSpeedTier.TURBO_MAX.workersForTrack(isAudioTrack = true, usesLocalExtProxy = true))
        assertEquals(4, DownloadSpeedTier.NORMAL.workersForTrack(isAudioTrack = false, usesLocalExtProxy = true))
        assertEquals(4, DownloadSpeedTier.NORMAL.workersForTrack(isAudioTrack = true, usesLocalExtProxy = true))
    }
}
