package com.obitoabyss.reanimex.web

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ReliabilityV104RegressionTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("reanimex_v104_rel_test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun cdnEdgeRotationPreservesPrimaryAndSecondaryAudioFingerprintsAndCache() {
        val m1 = NormalizedTrackManifest(
            episodeKey = "ep:1:sub:HD-1",
            isAudioTrack = true,
            segments = listOf(
                NormalizedSegment(
                    index = 0,
                    url = "https://edge-a1.cdn-example.net/hls/ep1/audio_jp/seg_000.ts?token=abc111&exp=1700000000&track=jp",
                    durationSec = 6.0,
                    mediaSequence = 0L,
                    encryption = TrackEncryptionState.ConfirmedPlaintext
                ),
                NormalizedSegment(
                    index = 1,
                    url = "https://edge-a1.cdn-example.net/hls/ep1/audio_jp/seg_001.ts?token=abc222&exp=1700000000&track=jp",
                    durationSec = 6.0,
                    mediaSequence = 1L,
                    encryption = TrackEncryptionState.ConfirmedPlaintext
                )
            )
        )
        val m2 = m1.copy(
            segments = listOf(
                m1.segments[0].copy(
                    url = "https://edge-b9.cdn-example.org/hls/ep1/audio_jp/seg_000.ts?sig=zzz999&track=jp&expires=1999999999"
                ),
                m1.segments[1].copy(
                    url = "https://edge-b9.cdn-example.org/hls/ep1/audio_jp/seg_001.ts?sig=yyy888&track=jp&expires=1999999999"
                )
            )
        )
        assertEquals(
            "Equivalent CDN edge and volatile token rotation must keep the same primary manifest fingerprint",
            m1.fingerprint,
            m2.fingerprint
        )

        val sec1 = CapturedAudioTrackManifestV2(
            renditionId = "jpn_0",
            name = "Japanese",
            language = "ja",
            trackUrl = "https://edge-a1.cdn-example.net/hls/ep1/audio_jp/index.m3u8?token=aaa",
            segments = listOf(
                CapturedAudioSegment(
                    url = "https://edge-a1.cdn-example.net/hls/ep1/audio_jp/seg_000.ts?token=aaa&exp=123",
                    mediaSequence = 0L,
                    duration = 6.0,
                    method = "AES-128",
                    keyUri = "https://edge-a1.cdn-example.net/hls/ep1/keys/k1.key?token=aaa",
                    ivHex = "0x00000000000000000000000000000001"
                )
            )
        )
        val sec2 = sec1.copy(
            trackUrl = "https://edge-c3.cdn-example.org/hls/ep1/audio_jp/index.m3u8?sig=bbb",
            segments = listOf(
                sec1.segments[0].copy(
                    url = "https://edge-c3.cdn-example.org/hls/ep1/audio_jp/seg_000.ts?sig=bbb&expires=999",
                    keyUri = "https://edge-c3.cdn-example.org/hls/ep1/keys/k1.key?sig=bbb"
                )
            )
        )
        assertEquals(
            "Equivalent CDN edge rotation must preserve secondary audio manifest fingerprint",
            sec1.fingerprint,
            sec2.fingerprint
        )

        val (dir1, reset1) = SecondaryAudioCacheHelper.prepareTmpDir(tempDir, "jpn_0", sec1.fingerprint)
        assertFalse(reset1)
        val cachedSeg = File(dir1, "seg_0.ts").apply { writeBytes(ByteArray(376) { 0x47 }) }
        val leftoverRaw = File(dir1, "seg_0_raw.bin").apply { writeBytes(ByteArray(32)) }

        val (dir2, reset2) = SecondaryAudioCacheHelper.prepareTmpDir(tempDir, "jpn_0", sec2.fingerprint)
        assertFalse("Matching fingerprint across CDN rotation must not wipe valid cached segments", reset2)
        assertEquals(dir1.absolutePath, dir2.absolutePath)
        assertTrue("Valid cached seg_0.ts must be preserved", cachedSeg.exists())
        assertFalse("Transient *_raw.bin temp file must be cleaned", leftoverRaw.exists())
    }

    @Test
    fun secondaryAudioManifestChangeInvalidatesStaleCachedSegments() {
        val orig = CapturedAudioTrackManifestV2(
            renditionId = "eng_1",
            name = "English",
            language = "en",
            trackUrl = "https://cdn.example.net/hls/ep1/audio_en/index.m3u8",
            segments = listOf(
                CapturedAudioSegment(
                    url = "https://cdn.example.net/hls/ep1/audio_en/seg_000.ts",
                    mediaSequence = 0L,
                    duration = 6.0,
                    method = "NONE"
                )
            )
        )
        val changedPath = orig.copy(
            segments = listOf(orig.segments[0].copy(url = "https://cdn.example.net/hls/ep1/audio_en_v2/seg_000.ts"))
        )
        val changedDuration = orig.copy(
            segments = listOf(orig.segments[0].copy(duration = 4.0))
        )
        val changedEncryption = orig.copy(
            segments = listOf(orig.segments[0].copy(method = "AES-128", keyUri = "https://cdn.example.net/k.key"))
        )

        assertNotEquals(orig.fingerprint, changedPath.fingerprint)
        assertNotEquals(orig.fingerprint, changedDuration.fingerprint)
        assertNotEquals(orig.fingerprint, changedEncryption.fingerprint)

        val (tmpDir, _) = SecondaryAudioCacheHelper.prepareTmpDir(tempDir, "eng_1", orig.fingerprint)
        val staleSeg = File(tmpDir, "seg_0.ts").apply { writeBytes(ByteArray(376) { 0x47 }) }
        assertTrue(staleSeg.exists())

        val (_, wasReset) = SecondaryAudioCacheHelper.prepareTmpDir(tempDir, "eng_1", changedPath.fingerprint)
        assertTrue("Changed manifest fingerprint must wipe stale secondary audio cache", wasReset)
        assertFalse("Stale seg_0.ts must be deleted on fingerprint mismatch", staleSeg.exists())
        assertEquals(
            changedPath.fingerprint,
            File(tmpDir, SecondaryAudioCacheHelper.FINGERPRINT_FILE).readText(Charsets.UTF_8).trim()
        )
    }

    @Test
    fun directDownloadContentRangeValidationAcceptsValidAndRejectsMismatchedHeaders() {
        val exact = MediaHttpClient.parseAndValidateResumeContentRange("bytes 50-99/100", expectedStart = 50L)
        assertNotNull(exact)
        assertEquals(50L, exact!!.start)
        assertEquals(99L, exact.end)
        assertEquals(100L, exact.total)

        val unknownTotal = MediaHttpClient.parseAndValidateResumeContentRange("BYTES 1024-4095/*", expectedStart = 1024L)
        assertNotNull(unknownTotal)
        assertEquals(1024L, unknownTotal!!.start)
        assertEquals(4095L, unknownTotal.end)
        assertNull(unknownTotal.total)

        // Mismatched start offset (server sent from byte 0 instead of 50)
        assertNull(MediaHttpClient.parseAndValidateResumeContentRange("bytes 0-99/100", expectedStart = 50L))
        // Inverted range (end < start)
        assertNull(MediaHttpClient.parseAndValidateResumeContentRange("bytes 60-50/100", expectedStart = 60L))
        // Total <= end
        assertNull(MediaHttpClient.parseAndValidateResumeContentRange("bytes 50-100/100", expectedStart = 50L))
        // Blank / malformed headers
        assertNull(MediaHttpClient.parseAndValidateResumeContentRange(null, expectedStart = 50L))
        assertNull(MediaHttpClient.parseAndValidateResumeContentRange("", expectedStart = 50L))
        assertNull(MediaHttpClient.parseAndValidateResumeContentRange("bytes */100", expectedStart = 50L))
    }

    @Test
    fun mkvPackerParsesRealH264SpsDimensionsAndRejectsInvalidNalus() {
        // 1920x1080 High profile (120x68 MBs = 1920x1088 with bottom crop=4 -> 1080)
        val sps1080p = byteArrayOf(
            0x67.toByte(), 0x64.toByte(), 0x00.toByte(), 0x28.toByte(), 0xAC.toByte(),
            0xEC.toByte(), 0x07.toByte(), 0x80.toByte(), 0x22.toByte(), 0x7E.toByte(), 0x54.toByte()
        )
        assertEquals(1920 to 1080, MkvPacker.parseH264SpsDimensions(sps1080p))

        // 1280x720 Main profile with Annex-B 4-byte start code
        val sps720pAnnexB = byteArrayOf(
            0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x01.toByte(), 0x67.toByte(),
            0x4D.toByte(), 0x00.toByte(), 0x28.toByte(), 0xF6.toByte(), 0x02.toByte(),
            0x80.toByte(), 0x2D.toByte(), 0xC8.toByte()
        )
        assertEquals(1280 to 720, MkvPacker.parseH264SpsDimensions(sps720pAnnexB))

        // 640x360 Baseline profile (40x23 MBs = 640x368 with bottom crop=4 -> 360)
        val sps360p = byteArrayOf(
            0x67.toByte(), 0x42.toByte(), 0x00.toByte(), 0x28.toByte(), 0xF6.toByte(),
            0x05.toByte(), 0x01.toByte(), 0x7F.toByte(), 0xCA.toByte(), 0x80.toByte()
        )
        assertEquals(640 to 360, MkvPacker.parseH264SpsDimensions(sps360p))

        // Non-SPS (PPS NAL type 8) and truncated arrays return null
        val ppsBytes = byteArrayOf(0x68.toByte(), 0xEE.toByte(), 0x3C.toByte(), 0x80.toByte(), 0x00.toByte())
        assertNull(MkvPacker.parseH264SpsDimensions(ppsBytes))
        assertNull(MkvPacker.parseH264SpsDimensions(byteArrayOf(0x67.toByte(), 0x64.toByte())))
    }
}
