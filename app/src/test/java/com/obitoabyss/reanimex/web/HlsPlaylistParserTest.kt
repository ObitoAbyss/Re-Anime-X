package com.obitoabyss.reanimex.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsPlaylistParserTest {

    @Test
    fun parsesKeyRotationMethodNoneByteRangeAndDiscontinuity() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXT-X-MEDIA-SEQUENCE:100
            #EXT-X-KEY:METHOD=AES-128,URI="k1.key",IV=0x00000000000000000000000000000001
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://fairplay",KEYFORMAT="com.apple.streamingkeydelivery"
            #EXTINF:6.0,
            #EXT-X-BYTERANGE:1000@0
            seg1.ts
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-DISCONTINUITY
            #EXTINF:5.5,
            #EXT-X-BYTERANGE:2000
            seg1.ts
        """.trimIndent()

        val res = HlsPlaylistParser.parseMediaPlaylist(m3u8, "https://cdn.example.com/hls/index.m3u8")
        assertTrue(res.isSuccess)
        val mf = res.getOrThrow()
        assertEquals(2, mf.segments.size)

        val s0 = mf.segments[0]
        assertEquals(100L, s0.mediaSequence)
        assertTrue(s0.encryption is TrackEncryptionState.ConfirmedAes128)
        assertEquals("https://cdn.example.com/hls/k1.key", (s0.encryption as TrackEncryptionState.ConfirmedAes128).keyUri)
        assertEquals(0L, s0.byteRange?.start)
        assertEquals(1000L, s0.byteRange?.length)
        assertFalse(s0.isDiscontinuity)

        val s1 = mf.segments[1]
        assertEquals(101L, s1.mediaSequence)
        assertTrue(s1.encryption is TrackEncryptionState.ConfirmedPlaintext)
        assertTrue(s1.isDiscontinuity)
        assertEquals(1000L, s1.byteRange?.start)
        assertEquals(2000L, s1.byteRange?.length)

        // JSON persistence round-trip preserves fingerprint & metadata
        val roundTrip = NormalizedTrackManifest.fromJson(mf.toJson())
        assertNotNull(roundTrip)
        assertEquals(mf.fingerprint, roundTrip!!.fingerprint)
    }

    @Test
    fun rejectsSampleAesWhenNoIdentityFallbackExists() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="https://cdn.example.com/key"
            #EXTINF:5.0,
            seg0.ts
        """.trimIndent()

        val res = HlsPlaylistParser.parseMediaPlaylist(m3u8, "https://cdn.example.com/index.m3u8")
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is HlsPlaylistParser.UnsupportedEncryptionException)
    }

    @Test
    fun rejectsEncryptedExtXMapWithoutExplicitIvPerRfc8216() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/key"
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:5.0,
            seg0.m4s
        """.trimIndent()

        val res = HlsPlaylistParser.parseMediaPlaylist(m3u8, "https://cdn.example.com/index.m3u8")
        assertTrue(res.isFailure)
    }

    @Test
    fun acceptsValidImplicitByteRangeOffsetsOnSameUriAndResetsOnExplicitOffset() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:100@0
            pack.ts
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:200
            pack.ts
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:150
            pack.ts
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:80@1000
            pack.ts
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:40
            pack.ts
        """.trimIndent()

        val manifest = HlsPlaylistParser.parseMediaPlaylist(m3u8, "https://cdn.example.com/index.m3u8").getOrThrow()
        assertEquals(5, manifest.segments.size)
        assertEquals(ByteRangeSpec(0L, 100L), manifest.segments[0].byteRange)
        assertEquals(ByteRangeSpec(100L, 200L), manifest.segments[1].byteRange)
        assertEquals(ByteRangeSpec(300L, 150L), manifest.segments[2].byteRange)
        assertEquals(ByteRangeSpec(1000L, 80L), manifest.segments[3].byteRange)
        assertEquals(ByteRangeSpec(1080L, 40L), manifest.segments[4].byteRange)
    }

    @Test
    fun rejectsFirstByteRangeWithoutExplicitOffset() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:100
            pack.ts
        """.trimIndent()

        val res = HlsPlaylistParser.parseMediaPlaylist(m3u8, "https://cdn.example.com/index.m3u8")
        assertTrue(res.isFailure)
    }

    @Test
    fun rejectsImplicitByteRangeWhenUriChangesBetweenConsecutiveSegments() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:100@0
            packA.ts
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:200
            packB.ts
        """.trimIndent()

        val res = HlsPlaylistParser.parseMediaPlaylist(m3u8, "https://cdn.example.com/index.m3u8")
        assertTrue(res.isFailure)
    }
}
