package com.obitoabyss.reanimex.web

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class MultiAudioReliabilityTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = createTempDir(prefix = "multi_audio_rel_test")
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    // 1. CaptureBarrierSession: never tears down before inventoryFinalized even if expectedAudioCount <= 1
    @Test
    fun barrierWaitsForInventoryFinalizedBeforeTeardown() {
        val barrier = CaptureBarrierSession("ep:1:sub:HD-1", generation = 7L, downloadAllAudio = true)
        barrier.onVideoQueued()
        barrier.onPrimaryAudioQueued()
        assertFalse("Must not tear down before inventoryFinalized", barrier.isReadyForTeardown())

        val unfinalized = AudioInventoryManifest(
            episodeKey = "ep:1:sub:HD-1",
            generation = 7L,
            hlsInstanceId = "hls_1",
            inventoryFinalized = false,
            inventoryState = AudioInventoryState.NOT_FINALIZED,
            primaryAudioSource = PrimaryAudioSource.UNKNOWN,
            expectedAudioCount = 0
        )
        assertTrue(barrier.onInventoryPersisted(unfinalized))
        assertFalse(barrier.isReadyForTeardown())
    }

    // 2. CaptureBarrierSession: zero-rendition finalized allows teardown once harvest completes
    @Test
    fun barrierSupportsZeroRenditionFinalizedInventory() {
        val barrier = CaptureBarrierSession("ep:2:sub:HD-1", generation = 2L, downloadAllAudio = true)
        barrier.onVideoQueued()
        val zeroInv = AudioInventoryManifest(
            episodeKey = "ep:2:sub:HD-1",
            generation = 2L,
            hlsInstanceId = "hls_2",
            inventoryFinalized = true,
            inventoryState = AudioInventoryState.FINALIZED_ZERO_RENDITIONS,
            primaryAudioSource = PrimaryAudioSource.UNKNOWN,
            expectedAudioCount = 0
        )
        assertTrue(barrier.onInventoryPersisted(zeroInv))
        assertFalse("Still needs terminal harvest event", barrier.isReadyForTeardown())
        assertTrue(barrier.onHarvestCompletePersisted("hls_2", HarvestTerminalState.ALL_CAPTURED))
        assertTrue(barrier.isReadyForTeardown())
    }

    // 3. CaptureBarrierSession: zero-rendition finalized with downloadAllAudio = false does NOT wait for primaryAudioQueued
    @Test
    fun barrierZeroRenditionWithDownloadAllAudioDisabledDoesNotHang() {
        val barrier = CaptureBarrierSession("ep:2b:sub:HD-1", generation = 22L, downloadAllAudio = false)
        barrier.onVideoQueued()
        assertFalse("Must still wait for inventoryFinalized", barrier.isReadyForTeardown())
        val zeroInv = AudioInventoryManifest(
            episodeKey = "ep:2b:sub:HD-1",
            generation = 22L,
            hlsInstanceId = "hls_2b",
            inventoryFinalized = true,
            inventoryState = AudioInventoryState.DOWNLOAD_ALL_AUDIO_DISABLED,
            primaryAudioSource = PrimaryAudioSource.UNKNOWN,
            expectedAudioCount = 0
        )
        assertTrue(barrier.onInventoryPersisted(zeroInv))
        assertTrue("Zero-rendition finalized with downloadAllAudio=false must tear down cleanly", barrier.isReadyForTeardown())
    }

    // 4. CaptureBarrierSession: single-rendition finalized requires primaryAudioQueued + harvest complete
    @Test
    fun barrierSupportsSingleRenditionFinalizedInventory() {
        val barrier = CaptureBarrierSession("ep:3:sub:HD-1", generation = 3L, downloadAllAudio = true)
        barrier.onVideoQueued()
        val singleInv = AudioInventoryManifest(
            episodeKey = "ep:3:sub:HD-1",
            generation = 3L,
            hlsInstanceId = "hls_3",
            inventoryFinalized = true,
            inventoryState = AudioInventoryState.FINALIZED_SINGLE_RENDITION,
            primaryAudioSource = PrimaryAudioSource.SEPARATE_RENDITION,
            expectedAudioCount = 1,
            primaryRenditionId = "rid_jp"
        )
        assertTrue(barrier.onInventoryPersisted(singleInv))
        assertTrue(barrier.onHarvestCompletePersisted("hls_3", HarvestTerminalState.ALL_CAPTURED))
        assertFalse("Single separate rendition still requires primaryAudioQueued", barrier.isReadyForTeardown())
        barrier.onPrimaryAudioQueued()
        assertTrue(barrier.isReadyForTeardown())
    }

    // 5. CaptureBarrierSession: rejects stale HLS instance and wrong generation callbacks
    @Test
    fun barrierRejectsStaleInstanceAndWrongGeneration() {
        val barrier = CaptureBarrierSession("ep:4:sub:HD-1", generation = 10L, downloadAllAudio = true)
        val validInv = AudioInventoryManifest(
            episodeKey = "ep:4:sub:HD-1",
            generation = 10L,
            hlsInstanceId = "hls_active",
            inventoryFinalized = true,
            inventoryState = AudioInventoryState.FINALIZED_MULTI_RENDITIONS,
            primaryAudioSource = PrimaryAudioSource.SEPARATE_RENDITION,
            expectedAudioCount = 2
        )
        assertTrue(barrier.onInventoryPersisted(validInv))
        assertFalse("Wrong generation must be rejected", barrier.onInventoryPersisted(validInv.copy(generation = 9L)))
        assertFalse("Stale Hls.js instance must be rejected", barrier.onRenditionManifestPersisted("hls_old", "rid_en"))
        assertFalse("Stale Hls.js harvest complete must be rejected", barrier.onHarvestCompletePersisted("hls_old", HarvestTerminalState.ALL_CAPTURED))
        assertTrue(barrier.onRenditionManifestPersisted("hls_active", "rid_en"))
        assertTrue(barrier.onHarvestCompletePersisted("hls_active", HarvestTerminalState.ALL_CAPTURED))
    }

    // 6. CaptureBarrierSession: downloadAllAudio disabled with separate rendition still waits for primaryAudioQueued
    @Test
    fun barrierHandlesDownloadAllAudioDisabledWithSeparateAudio() {
        val barrier = CaptureBarrierSession("ep:5:sub:HD-1", generation = 5L, downloadAllAudio = false)
        barrier.onVideoQueued()
        barrier.onInventoryPersisted(
            AudioInventoryManifest(
                episodeKey = "ep:5:sub:HD-1",
                generation = 5L,
                hlsInstanceId = "hls_5",
                inventoryFinalized = true,
                inventoryState = AudioInventoryState.DOWNLOAD_ALL_AUDIO_DISABLED,
                primaryAudioSource = PrimaryAudioSource.SEPARATE_RENDITION,
                expectedAudioCount = 2
            )
        )
        assertFalse(barrier.isReadyForTeardown())
        barrier.onPrimaryAudioQueued()
        assertTrue(barrier.isReadyForTeardown())
    }

    // 7. CaptureBarrierSession: adaptive watchdogs scale with stage timeout and expected audio count
    @Test
    fun barrierWatchdogsScaleAdaptively() {
        val barrier = CaptureBarrierSession("ep:6:sub:HD-1", generation = 6L, downloadAllAudio = true)
        barrier.onStageTimeoutReported(20_000L)
        assertEquals(24_000L, barrier.computeInactivityWatchdogMs())
        barrier.onInventoryPersisted(
            AudioInventoryManifest(
                episodeKey = "ep:6:sub:HD-1",
                generation = 6L,
                hlsInstanceId = "hls_6",
                inventoryFinalized = true,
                inventoryState = AudioInventoryState.FINALIZED_MULTI_RENDITIONS,
                primaryAudioSource = PrimaryAudioSource.SEPARATE_RENDITION,
                expectedAudioCount = 4
            )
        )
        assertEquals(30_000L + 15_000L * 4, barrier.computeOverallCeilingMs())
    }

    // 8. Stable renditionId strips volatile token/signature query params while preserving meaningful params
    @Test
    fun stableRenditionIdStripsVolatileParams() {
        val id1 = AudioCaptureUtils.computeStableRenditionId(
            "audio", "en", "https://cdn.example.com/a/eng.m3u8?track=2&token=abc123&exp=999999&sig=xyz"
        )
        val id2 = AudioCaptureUtils.computeStableRenditionId(
            "audio", "en", "https://cdn.example.com/a/eng.m3u8?sig=new999&track=2&token=def456"
        )
        val id3 = AudioCaptureUtils.computeStableRenditionId(
            "audio", "ja", "https://cdn.example.com/a/jpn.m3u8?track=1"
        )
        assertEquals(20, id1.length)
        assertEquals(id1, id2)
        assertNotEquals(id1, id3)
    }

    // 9. MpegTsValidator.validateFullSegmentFile: accepts valid aligned TS and detects mid-file / trailing corruption
    @Test
    fun mpegTsFullSegmentValidatorChecksEveryPacketAndTrailingBytes() {
        val validTs = File(tempDir, "valid.ts")
        val validBytes = ByteArray(188 * 5)
        for (i in 0 until 5) validBytes[i * 188] = 0x47
        validTs.writeBytes(validBytes)
        val ok = MpegTsValidator.validateFullSegmentFile(validTs)
        assertTrue(ok is MpegTsValidator.FullValidationResult.Valid)
        val validOk = ok as MpegTsValidator.FullValidationResult.Valid
        assertEquals(0, validOk.syncOffset)
        assertEquals(5, validOk.totalPackets)

        val trailingTs = File(tempDir, "trailing.ts")
        trailingTs.writeBytes(validBytes + ByteArray(37))
        val badTrail = MpegTsValidator.validateFullSegmentFile(trailingTs)
        assertTrue(badTrail is MpegTsValidator.FullValidationResult.Invalid)
        assertTrue((badTrail as MpegTsValidator.FullValidationResult.Invalid).reason.contains("trailing", ignoreCase = true))

        val midCorrupt = File(tempDir, "mid_corrupt.ts")
        val big = ByteArray(188 * 40)
        for (i in 0 until 40) big[i * 188] = 0x47
        big[30 * 188] = 0x00
        midCorrupt.writeBytes(big)
        val badMid = MpegTsValidator.validateFullSegmentFile(midCorrupt)
        assertTrue(badMid is MpegTsValidator.FullValidationResult.Invalid)
        assertTrue((badMid as MpegTsValidator.FullValidationResult.Invalid).reason.contains("sync", ignoreCase = true))
    }

    // 10. MkvPacker PMT audio classification: AAC, AC-3, DVB AC-3, Opus, unknown private, video-only NONE, and mixed AAC+AC-3
    @Test
    fun mkvPackerClassifiesPmtAudioStreamTypesAccurately() {
        fun buildMinimalTsWithPmtEntries(entries: List<Triple<Int, Int?, ByteArray>>, name: String): File {
            val f = File(tempDir, "pmt_$name.ts")
            val pat = ByteArray(188)
            pat[0] = 0x47; pat[1] = 0x40; pat[2] = 0x00; pat[3] = 0x10
            pat[4] = 0x00; pat[5] = 0x00; pat[6] = 0xB0.toByte(); pat[7] = 13
            pat[13] = 0x00; pat[14] = 0x01; pat[15] = 0xE1.toByte(); pat[16] = 0x00

            val pmt = ByteArray(188)
            pmt[0] = 0x47; pmt[1] = 0x41; pmt[2] = 0x00; pmt[3] = 0x10
            pmt[4] = 0x00; pmt[5] = 0x02
            var offset = 17
            var pid = 0x0101
            for ((st, descTag, descData) in entries) {
                val esInfoLen = if (descTag != null) 2 + descData.size else 0
                pmt[offset] = st.toByte()
                pmt[offset + 1] = (0xE0 or ((pid shr 8) and 0x1F)).toByte()
                pmt[offset + 2] = (pid and 0xFF).toByte()
                pmt[offset + 3] = 0xF0.toByte()
                pmt[offset + 4] = esInfoLen.toByte()
                if (descTag != null) {
                    pmt[offset + 5] = descTag.toByte()
                    pmt[offset + 6] = descData.size.toByte()
                    System.arraycopy(descData, 0, pmt, offset + 7, descData.size)
                }
                offset += 5 + esInfoLen
                pid++
            }
            val secLen = (offset - 8) + 4
            pmt[6] = 0xB0.toByte(); pmt[7] = secLen.toByte()
            pmt[15] = 0xF0.toByte(); pmt[16] = 0x00
            f.writeBytes(pat + pmt)
            return f
        }

        val aacProbe = MkvPacker.probeTsFile(buildMinimalTsWithPmtEntries(listOf(Triple(0x0F, null, ByteArray(0))), "aac"))
        assertEquals(MkvPacker.PmtAudioClassification.AAC, aacProbe.audioClassification)
        assertEquals(0x0101, aacProbe.audioPid)
        assertFalse(aacProbe.hasAdditionalUnsupportedAudio)

        val ac3Probe = MkvPacker.probeTsFile(buildMinimalTsWithPmtEntries(listOf(Triple(0x81, null, ByteArray(0))), "ac3"))
        assertEquals(MkvPacker.PmtAudioClassification.UNSUPPORTED_KNOWN_AUDIO, ac3Probe.audioClassification)

        val dvbAc3Probe = MkvPacker.probeTsFile(buildMinimalTsWithPmtEntries(listOf(Triple(0x06, 0x6A, ByteArray(0))), "dvb_ac3"))
        assertEquals(MkvPacker.PmtAudioClassification.UNSUPPORTED_KNOWN_AUDIO, dvbAc3Probe.audioClassification)

        val opusProbe = MkvPacker.probeTsFile(buildMinimalTsWithPmtEntries(listOf(Triple(0x06, 0x05, "Opus".toByteArray())), "opus"))
        assertEquals(MkvPacker.PmtAudioClassification.UNSUPPORTED_KNOWN_AUDIO, opusProbe.audioClassification)

        val unknownPrivProbe = MkvPacker.probeTsFile(buildMinimalTsWithPmtEntries(listOf(Triple(0x06, 0x7F, byteArrayOf(0x01))), "priv"))
        assertEquals(MkvPacker.PmtAudioClassification.UNKNOWN_OR_PRIVATE_STREAM, unknownPrivProbe.audioClassification)

        val videoOnlyProbe = MkvPacker.probeTsFile(buildMinimalTsWithPmtEntries(listOf(Triple(0x1B, null, ByteArray(0))), "vid"))
        assertTrue(videoOnlyProbe.pmtParsed)
        assertEquals(MkvPacker.PmtAudioClassification.NONE, videoOnlyProbe.audioClassification)
        assertEquals(0x0101, videoOnlyProbe.videoPid)

        // 1) H.264 + AAC + AC-3
        val h264AacAc3 = MkvPacker.probeTsFile(
            buildMinimalTsWithPmtEntries(
                listOf(
                    Triple(0x1B, null, ByteArray(0)),
                    Triple(0x0F, null, ByteArray(0)),
                    Triple(0x81, null, ByteArray(0))
                ),
                "h264_aac_ac3"
            )
        )
        assertEquals(MkvPacker.PmtAudioClassification.AAC, h264AacAc3.audioClassification)
        assertTrue(h264AacAc3.hasAdditionalUnsupportedAudio)
        assertTrue(0x81 in h264AacAc3.additionalAudioStreamTypes)

        // 2) H.264 + AC-3 + AAC (reverse order — AAC MUST NOT erase AC-3!)
        val h264Ac3Aac = MkvPacker.probeTsFile(
            buildMinimalTsWithPmtEntries(
                listOf(
                    Triple(0x1B, null, ByteArray(0)),
                    Triple(0x81, null, ByteArray(0)),
                    Triple(0x0F, null, ByteArray(0))
                ),
                "h264_ac3_aac"
            )
        )
        assertEquals(MkvPacker.PmtAudioClassification.AAC, h264Ac3Aac.audioClassification)
        assertTrue("Reverse order AC-3 before AAC must still flag hasAdditionalUnsupportedAudio", h264Ac3Aac.hasAdditionalUnsupportedAudio)
        assertTrue(0x81 in h264Ac3Aac.additionalAudioStreamTypes)

        // 3) AAC + opaque private stream (0x06 without known audio descriptor)
        val aacOpaquePriv = MkvPacker.probeTsFile(
            buildMinimalTsWithPmtEntries(
                listOf(
                    Triple(0x0F, null, ByteArray(0)),
                    Triple(0x06, 0x7F, byteArrayOf(0x01))
                ),
                "aac_opaque_priv"
            )
        )
        assertEquals(MkvPacker.PmtAudioClassification.AAC, aacOpaquePriv.audioClassification)
        assertTrue("AAC + opaque private stream must flag hasAdditionalUnsupportedAudio", aacOpaquePriv.hasAdditionalUnsupportedAudio)
        assertTrue(0x06 in aacOpaquePriv.additionalAudioStreamTypes)

        // 4) Unsupported DVB Opus (0x06 + Opus) followed by AAC
        val opusBeforeAac = MkvPacker.probeTsFile(
            buildMinimalTsWithPmtEntries(
                listOf(
                    Triple(0x06, 0x05, "Opus".toByteArray()),
                    Triple(0x0F, null, ByteArray(0))
                ),
                "opus_before_aac"
            )
        )
        assertEquals(MkvPacker.PmtAudioClassification.AAC, opusBeforeAac.audioClassification)
        assertTrue("Opus before AAC must still flag hasAdditionalUnsupportedAudio", opusBeforeAac.hasAdditionalUnsupportedAudio)
        assertTrue(0x06 in opusBeforeAac.additionalAudioStreamTypes)
    }

    // 10b. Production CaptureSessionValidator policy: gen-0 rejection, stale positive gen rejection, valid binding, and HLS takeover prevention
    @Test
    fun captureSessionValidatorEnforcesGenerationAndHlsInstanceIsolation() {
        val tracker = EpisodeGenerationTracker()
        val boundSessions = mutableMapOf<String, Pair<Long, String>>()
        val epKey = "ep:gen0:sub:HD-1"

        fun validate(gen: Long, hlsId: String): Boolean {
            val activeGen = tracker.activeOf(epKey)
            val isCurr = if (gen > 0L) tracker.isCurrent(epKey, gen) else activeGen == 0L
            return CaptureSessionValidator.validateAndBind(boundSessions, epKey, gen, activeGen, isCurr, hlsId)
        }

        // Activate generation 5
        tracker.registerDetailed(epKey, 5L)

        // 1) Generation 0 must be rejected once positive generation 5 is active
        assertFalse("Generation 0 must be rejected when gen 5 is active", validate(0L, "hls_old_fg"))

        // 2) Valid current generation 5 binds its original HLS instance ID
        assertTrue("Current gen 5 with original HLS instance must succeed", validate(5L, "hls_gen5_a"))
        assertTrue("Repeated callback for gen 5 + same HLS instance must succeed", validate(5L, "hls_gen5_a"))

        // 3) A different HLS instance ID cannot silently take over gen 5
        assertFalse("Different HLS instance must not hijack bound gen 5", validate(5L, "hls_gen5_hijack"))

        // 4) Newer generation 6 supersedes gen 5; older gen 5 and gen 0 are both rejected
        tracker.registerDetailed(epKey, 6L)
        assertFalse("Older positive gen 5 must be rejected after gen 6 activates", validate(5L, "hls_gen5_a"))
        assertFalse("Gen 0 must remain rejected after gen 6 activates", validate(0L, "hls_old_fg"))
        assertTrue("New active gen 6 with its own HLS instance must bind cleanly", validate(6L, "hls_gen6_b"))
    }

    // 11. Existing MKV recovery: detects verified reuse, missing sidecar, mismatched SHA-256, UNSUPPORTED_AUDIO, and legacy preserve
    @Test
    fun existingMkvEvaluationDetectsMissingAndMismatchedSidecar() {
        val mkv = File(tempDir, "episode.mkv").apply { writeBytes(ByteArray(80_000) { (it % 251).toByte() }) }
        val videoTs = File(tempDir, "video.ts").apply { writeBytes(ByteArray(70_000)) } // >= 64 KB
        val missingVideoTs = File(tempDir, "missing_video.ts")
        val sidecar = File(tempDir, "pack_manifest.json")
        val expectedIds = setOf("rid_jp", "rid_en")

        // Missing sidecar with >= 64 KB video.ts present -> UNVERIFIED_REBUILD_ELIGIBLE
        assertEquals(
            ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE,
            AudioCaptureUtils.evaluateExistingMkv(mkv, sidecar, videoTs, expectedIds, PrimaryAudioSource.SEPARATE_RENDITION)
        )

        // Valid matching sidecar -> VERIFIED_REUSE
        val realSha = AudioCaptureUtils.computeFileSha256(mkv)
        val validMeta = MkvPackVerificationMeta(
            generation = 1L,
            mkvSizeBytes = mkv.length(),
            mkvSha256 = realSha,
            primaryAudioSource = PrimaryAudioSource.SEPARATE_RENDITION,
            expectedAudioIds = listOf("rid_jp", "rid_en"),
            includedAudioIds = listOf("rid_jp", "rid_en"),
            muxedAudioIncluded = false,
            passed = true
        )
        assertTrue(AudioCaptureUtils.writeJsonAtomically(sidecar, validMeta.toJson().toString()))
        assertEquals(
            ExistingMkvState.VERIFIED_REUSE,
            AudioCaptureUtils.evaluateExistingMkv(mkv, sidecar, videoTs, expectedIds, PrimaryAudioSource.SEPARATE_RENDITION)
        )

        // UNSUPPORTED_AUDIO must never reuse even if sidecar matches file SHA-256
        assertEquals(
            ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE,
            AudioCaptureUtils.evaluateExistingMkv(mkv, sidecar, videoTs, emptySet(), PrimaryAudioSource.UNSUPPORTED_AUDIO)
        )

        // Mismatched SHA-256 -> UNVERIFIED_REBUILD_ELIGIBLE
        val staleMeta = validMeta.copy(mkvSha256 = "0000000000000000000000000000000000000000000000000000000000000000")
        assertTrue(AudioCaptureUtils.writeJsonAtomically(sidecar, staleMeta.toJson().toString()))
        assertEquals(
            ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE,
            AudioCaptureUtils.evaluateExistingMkv(mkv, sidecar, videoTs, expectedIds, PrimaryAudioSource.SEPARATE_RENDITION)
        )

        // Missing sidecar with NO source video.ts -> LEGACY_UNVERIFIED_PRESERVE
        sidecar.delete()
        assertEquals(
            ExistingMkvState.LEGACY_UNVERIFIED_PRESERVE,
            AudioCaptureUtils.evaluateExistingMkv(mkv, sidecar, missingVideoTs, emptySet(), PrimaryAudioSource.UNKNOWN)
        )
    }

    // 12. Atomic JSON replacement: overwrites atomically, returns false on invalid target, leaves zero orphaned tmp files
    @Test
    fun writeJsonAtomicallyOverwritesCleanlyAndFailsSafelyWithoutTempLeaks() {
        val target = File(tempDir, "state.json")
        assertTrue(AudioCaptureUtils.writeJsonAtomically(target, """{"v":1}"""))
        assertEquals("""{"v":1}""", target.readText(Charsets.UTF_8))

        // Atomic overwrite of existing destination
        assertTrue(AudioCaptureUtils.writeJsonAtomically(target, """{"v":2}"""))
        assertEquals("""{"v":2}""", target.readText(Charsets.UTF_8))

        // Attempting to overwrite a directory must fail cleanly (return false) with zero leftover .tmp files
        val dirTarget = File(tempDir, "dir_as_file").apply { mkdirs() }
        assertFalse(AudioCaptureUtils.writeJsonAtomically(dirTarget, """{"v":3}"""))
        val leftoverTmps = tempDir.listFiles()?.filter { it.name.contains(".tmp.") }.orEmpty()
        assertTrue("Expected no orphaned .tmp files, found: $leftoverTmps", leftoverTmps.isEmpty())
    }

    // 13. MpvLoadSessionTracker: rapid episode switch prevents delayed START_FILE from binding to newer load
    @Test
    fun mpvLoadTrackerPreventsDelayedStartFileFromBindingToNewerLoad() {
        val tracker = MpvLoadSessionTracker()
        val genA = tracker.issueLoad("/data/epA/episode.mkv")
        val genB = tracker.issueLoad("/data/epB/episode.mkv")
        val genC = tracker.issueLoad("/data/epC/episode.mkv")

        val boundB = tracker.onStartFile(playlistEntryId = 12, reportedPath = "/data/epB/episode.mkv")
        assertEquals(genB, boundB)
        assertFalse("Delayed FILE_LOADED for epB must be ignored", tracker.isEventCurrent(12, "/data/epB/episode.mkv"))

        val boundC = tracker.onStartFile(playlistEntryId = 13, reportedPath = "/data/epC/episode.mkv")
        assertEquals(genC, boundC)
        assertTrue("Current FILE_LOADED for epC must be accepted", tracker.isEventCurrent(13, "/data/epC/episode.mkv"))
        assertFalse("Old epB entryId remains stale", tracker.isEventCurrent(12, "/data/epB/episode.mkv"))
        assertNotEquals(genA, genC)
    }

    // 14. MpvLoadSessionTracker: same-path reload distinguishes stale load #1 from current load #2
    @Test
    fun mpvLoadTrackerHandlesSamePathReloadCleanly() {
        val tracker = MpvLoadSessionTracker()
        val gen1 = tracker.issueLoad("/data/ep1/episode.mkv")
        val gen2 = tracker.issueLoad("/data/ep1/episode.mkv")

        val bound1 = tracker.onStartFile(playlistEntryId = 101, reportedPath = "/data/ep1/episode.mkv")
        assertEquals(gen1, bound1)
        assertFalse(tracker.isEventCurrent(101, "/data/ep1/episode.mkv"))

        val bound2 = tracker.onStartFile(playlistEntryId = 102, reportedPath = "/data/ep1/episode.mkv")
        assertEquals(gen2, bound2)
        assertTrue(tracker.isEventCurrent(102, "/data/ep1/episode.mkv"))

        tracker.invalidateAll()
        assertFalse(tracker.isEventCurrent(102, "/data/ep1/episode.mkv"))
    }

    // 15. CapturedAudioTrackManifestV2 JSON round-trip preserves per-segment encryption and keysByUri
    @Test
    fun capturedAudioManifestV2RoundTripsPerSegmentMetadata() {
        val seg = CapturedAudioSegment(
            url = "https://cdn.example.com/a/seg001.ts",
            mediaSequence = 42L,
            duration = 4.004,
            discontinuitySeq = 1,
            gap = false,
            method = "AES-128",
            keyFormat = "identity",
            keyUri = "https://cdn.example.com/a/key.bin",
            ivHex = "0x0000000000000000000000000000002a"
        )
        val manifest = CapturedAudioTrackManifestV2(
            renditionId = "abc123def45678901234",
            name = "English",
            language = "en",
            trackUrl = "https://cdn.example.com/a/en.m3u8",
            audioCodec = "mp4a.40.2",
            isDefault = false,
            isSelected = false,
            segments = listOf(seg),
            keysByUri = mapOf("https://cdn.example.com/a/key.bin" to "AAAAAAAAAAAAAAAAAAAAAA=="),
            referer = "https://reanime.to/watch/bleach"
        )
        val parsed = CapturedAudioTrackManifestV2.fromJson(JSONObject(manifest.toJson().toString()))
        assertNotNull(parsed)
        assertEquals(manifest.renditionId, parsed!!.renditionId)
        assertEquals(1, parsed.segments.size)
        assertEquals(42L, parsed.segments[0].mediaSequence)
        assertEquals("https://cdn.example.com/a/key.bin", parsed.segments[0].keyUri)
        assertEquals("AAAAAAAAAAAAAAAAAAAAAA==", parsed.keysByUri["https://cdn.example.com/a/key.bin"])
    }

    // 16. JSON null fields for initUri/keyUri/ivHex must parse as Kotlin null, never literal "null"
    @Test
    fun capturedAudioSegmentParsesJsonNullFieldsAsNull() {
        val raw = JSONObject(
            """{"url":"https://cdn.example.com/a/seg001.ts","sn":1,"dur":4.0,"cc":0,"gap":false,"method":"NONE","keyFormat":"identity","keyUri":null,"ivHex":null,"initUri":null}"""
        )
        val parsed = CapturedAudioSegment.fromJson(raw)
        assertNotNull(parsed)
        assertEquals(null, parsed!!.initUri)
        assertEquals(null, parsed.keyUri)
        assertEquals(null, parsed.ivHex)
    }
}
