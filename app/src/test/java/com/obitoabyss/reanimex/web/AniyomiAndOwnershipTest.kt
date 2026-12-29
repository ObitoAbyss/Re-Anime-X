package com.obitoabyss.reanimex.web

import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AniyomiAndOwnershipTest {

    @Test
    fun exclusiveOwnershipHandlesMultiThreadedContentionAndProtectsRelease() {
        val reg = DownloadOwnershipRegistry()
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threads)
        val acquired = AtomicInteger(0)
        val conflicts = AtomicInteger(0)

        for (i in 0 until threads) {
            pool.execute {
                try {
                    startGate.await(5, TimeUnit.SECONDS)
                    val owner = if (i % 2 == 0) DownloadOwner.EXTENSION_DIRECT else DownloadOwner.BUILTIN
                    when (reg.tryClaim("ep-race-1", owner)) {
                        is OwnershipClaimResult.Acquired -> acquired.incrementAndGet()
                        is OwnershipClaimResult.Conflict -> conflicts.incrementAndGet()
                    }
                } finally {
                    doneGate.countDown()
                }
            }
        }
        startGate.countDown()
        assertTrue(doneGate.await(5, TimeUnit.SECONDS))
        pool.shutdownNow()

        assertEquals(1, acquired.get())
        assertEquals(threads - 1, conflicts.get())

        val winner = reg.currentLease("ep-race-1")!!
        assertNull(reg.releaseIfGeneration("ep-race-1", winner.generation + 1L))
        assertTrue(reg.isLeaseActive("ep-race-1", winner.generation))
        assertNotNull(reg.releaseIfGeneration("ep-race-1", winner.generation))
        assertEquals(DownloadOwner.NONE, reg.currentOwner("ep-race-1"))
    }

    @Test
    fun fallbackTransitionsPreserveErrorsAndRejectStaleCallbacks() {
        val reg = DownloadOwnershipRegistry()
        val lease1 = (reg.tryClaim("ep-fb-1", DownloadOwner.EXTENSION_DIRECT) as OwnershipClaimResult.Acquired).lease
        assertTrue(AniyomiMatcherRules.isCallbackAuthorized(lease1, lease1.generation))

        val hlsLease = reg.transition("ep-fb-1", lease1.generation, DownloadOwner.EXTENSION_DIRECT, DownloadOwner.EXTENSION_HLS, "Direct: HTTP 403")!!
        assertFalse(AniyomiMatcherRules.isCallbackAuthorized(hlsLease, lease1.generation))
        assertNull(reg.transition("ep-fb-1", lease1.generation, DownloadOwner.EXTENSION_DIRECT, DownloadOwner.EXTENSION_HLS, "Dup"))
        assertFalse(AniyomiMatcherRules.isCallbackAuthorized(hlsLease, 0L))

        val builtinLease = reg.transition("ep-fb-1", hlsLease.generation, DownloadOwner.EXTENSION_HLS, DownloadOwner.BUILTIN, "HLS: timeout")!!
        assertEquals(listOf("Direct: HTTP 403", "HLS: timeout"), builtinLease.stageErrors)
        assertFalse(AniyomiMatcherRules.isCallbackAuthorized(builtinLease, hlsLease.generation))
        assertTrue(AniyomiMatcherRules.isCallbackAuthorized(builtinLease, builtinLease.generation))

        // After lease is released (cancelled/completed), generation-owned callback is rejected
        reg.releaseIfGeneration("ep-fb-1", builtinLease.generation)
        assertFalse(AniyomiMatcherRules.isCallbackAuthorized(reg.currentLease("ep-fb-1"), builtinLease.generation))
    }

    @Test
    fun mergeAnimeDetailsPreservesSeasonsEvenWhenRefreshedIsInitializedTrue() {
        val baseSeasons = SAnime.create().apply {
            url = "multi-season-anime"
            title = "Multi Season Show"
            fetch_type = FetchType.Seasons
            season_number = 2.0
            status = SAnime.ONGOING
            thumbnail_url = "https://img.example/poster.jpg"
        }
        val refreshedDefaultEpisodes = SAnime.create().apply {
            description = "Full synopsis"
            fetch_type = FetchType.Episodes
            initialized = true
        }
        val merged = AniyomiMatcherRules.mergeAnimeDetails(baseSeasons, refreshedDefaultEpisodes)
        assertEquals(FetchType.Seasons, merged.fetch_type)
        assertEquals("multi-season-anime", merged.url)
        assertEquals("Multi Season Show", merged.title)
        assertEquals(2.0, merged.season_number, 0.001)
        assertEquals(SAnime.ONGOING, merged.status)
        assertEquals("https://img.example/poster.jpg", merged.thumbnail_url)
        assertEquals("Full synopsis", merged.description)

        val baseEpisodes = SAnime.create().apply {
            url = "upgraded-show"
            title = "Upgraded Show"
            fetch_type = FetchType.Episodes
        }
        val refreshedSeasons = SAnime.create().apply {
            fetch_type = FetchType.Seasons
            initialized = true
        }
        assertEquals(FetchType.Seasons, AniyomiMatcherRules.mergeAnimeDetails(baseEpisodes, refreshedSeasons).fetch_type)
    }

    @Test
    fun animeCandidateScoringPrefersExactTitleOverPartialSlug() {
        val exactTitleScore = AniyomiMatcherRules.scoreAnimeCandidate("naruto-abc", "Naruto", "naruto", "Naruto")
        val partialSlugScore = AniyomiMatcherRules.scoreAnimeCandidate("naruto-shippuden-xyz", "Naruto Shippuden", "naruto", "Naruto")
        assertEquals(95, exactTitleScore)
        assertEquals(88, partialSlugScore)
        assertTrue(exactTitleScore > partialSlugScore)
    }

    @Test
    fun episodeTitleExtractorIgnoresSeasonPartCourAndYear() {
        assertEquals("2", AniyomiMatcherRules.extractEpisodeNumberFromTitle("Season 1 Episode 2"))
        assertEquals("02", AniyomiMatcherRules.extractEpisodeNumberFromTitle("S01E02"))
        assertEquals("12", AniyomiMatcherRules.extractEpisodeNumberFromTitle("Part 1 - Cour 2 - Ep. 12"))
        assertEquals("10", AniyomiMatcherRules.extractEpisodeNumberFromTitle("Episode 10"))
        assertEquals("1", AniyomiMatcherRules.extractEpisodeNumberFromTitle("1"))
        assertNull(AniyomiMatcherRules.extractEpisodeNumberFromTitle("2024 Special"))
        assertNull(AniyomiMatcherRules.extractEpisodeNumberFromTitle("Season 1 Recap"))
    }

    @Test
    fun seasonHintRejectsMismatchedSingleSeasonAndAvoidsSeason1VsSeason10SubstringCollision() {
        val s1 = SAnime.create().apply { url = "anime-s1"; title = "Season 1"; season_number = 1.0 }
        val s2 = SAnime.create().apply { url = "anime-s2"; title = "Season 2"; season_number = 2.0 }
        val s10 = SAnime.create().apply { url = "anime-s10"; title = "Season 10"; season_number = 10.0 }

        // Test 1: Requesting Season 3 when only Season 2 exists must return null (not falsely accept Season 2)
        assertNull(AniyomiMatcherRules.filterUniqueSeason(listOf(s2 to "ep1-s2"), "Season 3"))

        // Test 2: Requesting Season 1 against [Season 10, Season 2] must return null (never match Season 10)
        assertNull(AniyomiMatcherRules.filterUniqueSeason(listOf(s10 to "ep1-s10", s2 to "ep1-s2"), "Season 1"))

        // Test 3: Requesting Season 1 against [Season 10, Season 1] uniquely selects Season 1
        val uniqueS1 = AniyomiMatcherRules.filterUniqueSeason(listOf(s10 to "ep1-s10", s1 to "ep1-s1"), "Season 1")
        assertNotNull(uniqueS1)
        assertEquals(1, uniqueS1!!.size)
        assertEquals("ep1-s1", uniqueS1.first().second)

        // Test 4: Missing or ambiguous hint returns null when multiple seasons exist
        val s1s2 = listOf(s1 to "ep1-s1", s2 to "ep1-s2")
        assertNull(AniyomiMatcherRules.filterUniqueSeason(s1s2, null))
        assertNull(AniyomiMatcherRules.filterUniqueSeason(s1s2, "Season"))
        val uniqueS2 = AniyomiMatcherRules.filterUniqueSeason(s1s2, "2")
        assertNotNull(uniqueS2)
        assertEquals("ep1-s2", uniqueS2!!.first().second)
    }

    @Test
    fun streamClassificationHandlesNonDownloadDirectFilesProxyHlsDashAndUnknown() {
        assertEquals(
            ExtensionStreamType.DIRECT_FILE,
            AniyomiMatcherRules.classifyStreamType(ExtensionStreamType.UNKNOWN, "https://cdn.example/video.mkv")
        )
        assertEquals(
            ExtensionStreamType.DIRECT_FILE,
            AniyomiMatcherRules.classifyStreamType(ExtensionStreamType.UNKNOWN, "https://cdn.example/video.mp4?token=1")
        )
        MediaUrlValidator.registerExtensionLoopbackPort(40541)
        try {
            assertEquals(
                ExtensionStreamType.HLS,
                AniyomiMatcherRules.classifyStreamType(ExtensionStreamType.UNKNOWN, "http://127.0.0.1:40541/_kp/stream?id=abc")
            )
        } finally {
            MediaUrlValidator.unregisterExtensionLoopbackPort(40541)
        }
        assertEquals(
            ExtensionStreamType.HLS,
            AniyomiMatcherRules.classifyStreamType(ExtensionStreamType.UNKNOWN, "https://cdn.example/master.m3u8")
        )
        assertEquals(
            ExtensionStreamType.UNKNOWN,
            AniyomiMatcherRules.classifyStreamType(ExtensionStreamType.UNKNOWN, "https://cdn.example/opaque", "text/plain", "ok")
        )
        var threwDash = false
        try {
            AniyomiMatcherRules.classifyStreamType(ExtensionStreamType.UNKNOWN, "https://cdn.example/manifest.mpd")
        } catch (e: IllegalStateException) {
            threwDash = e.message?.contains("DASH") == true
        }
        assertTrue(threwDash)
    }

    @Test
    fun seasonHintQueueJsonRoundTripAndLegacyBackwardCompatibility() {
        val withHint = JSONObject().apply {
            put("episodeKey", "show:1:sub:HD-1")
            put("seasonHint", "Season 2")
        }
        assertEquals("Season 2", withHint.optString("seasonHint").takeIf { it.isNotBlank() })

        val legacyWithoutHint = JSONObject().apply {
            put("episodeKey", "one-piece-xamk74:1:dub:HD-2")
        }
        assertNull(legacyWithoutHint.optString("seasonHint").takeIf { it.isNotBlank() })
    }

    @Test
    fun generationZeroCompatibilityAndBackgroundIsolation() {
        // Explicit positive generation always wins
        assertEquals(7L, AniyomiMatcherRules.resolveOriginatingGeneration(7L, 9L, fromBackground = false))
        assertEquals(7L, AniyomiMatcherRules.resolveOriginatingGeneration(7L, 9L, fromBackground = true))
        // Foreground passing 0L captures active generation once, or stays 0L if none exists
        assertEquals(9L, AniyomiMatcherRules.resolveOriginatingGeneration(0L, 9L, fromBackground = false))
        assertEquals(0L, AniyomiMatcherRules.resolveOriginatingGeneration(0L, 0L, fromBackground = false))
        // Background WebView with missing/zero generation is strictly rejected (never borrows another job's generation)
        assertNull(AniyomiMatcherRules.resolveOriginatingGeneration(0L, 9L, fromBackground = true))
        assertNull(AniyomiMatcherRules.resolveOriginatingGeneration(-1L, 9L, fromBackground = true))
    }

    @Test
    fun stalePlaylistAndMkvCommitCallbacksAreRejected() {
        val reg = DownloadOwnershipRegistry()
        val gen1 = (reg.tryClaim("ep-iso", DownloadOwner.BUILTIN) as OwnershipClaimResult.Acquired).lease
        reg.forceRelease("ep-iso")
        val gen2 = (reg.tryClaim("ep-iso", DownloadOwner.BUILTIN) as OwnershipClaimResult.Acquired).lease

        // Stale gen1 callback (playlist or MKV completion) must be rejected against active gen2 lease
        assertFalse(AniyomiMatcherRules.isCallbackAuthorized(gen2, gen1.generation))
        // Generation 0 callback must also be rejected when gen2 lease is active
        assertFalse(AniyomiMatcherRules.isCallbackAuthorized(gen2, 0L))
        // Only gen2 itself is authorized
        assertTrue(AniyomiMatcherRules.isCallbackAuthorized(gen2, gen2.generation))
    }

    @Test
    fun highWaterMarkRejectsNonPositiveAndCancelledGenerations() {
        val tracker = EpisodeGenerationTracker()
        // Non-positive registration is always rejected (cancellation must use cancel())
        assertFalse(tracker.register("ep-hwm", 0L))
        assertFalse(tracker.register("ep-hwm", -5L))
        // Generation 0 is valid ONLY before any positive generation has ever been registered
        assertTrue(tracker.isCurrent("ep-hwm", 0L))

        assertTrue(tracker.register("ep-hwm", 2L))
        assertEquals(2L, tracker.activeOf("ep-hwm"))
        // Once a positive generation exists, generation 0 is rejected
        assertFalse(tracker.isCurrent("ep-hwm", 0L))
        // Same active generation registers idempotently
        assertTrue(tracker.register("ep-hwm", 2L))

        tracker.cancel("ep-hwm")
        assertEquals(0L, tracker.activeOf("ep-hwm"))
        // Generation 0 remains rejected even after cancellation because high-water mark > 0
        assertFalse(tracker.isCurrent("ep-hwm", 0L))
        // Delayed older generation 1 rejected even when active map is empty
        assertFalse(tracker.register("ep-hwm", 1L))
        // Cancelled generation 2 cannot re-register itself
        assertFalse(tracker.register("ep-hwm", 2L))
        // Strictly higher generation 3 succeeds
        assertTrue(tracker.register("ep-hwm", 3L))
        assertEquals(3L, tracker.activeOf("ep-hwm"))
    }

    @Test
    fun foregroundAllocationPreservesEngine2AfterCancellationWithoutCompetingLease() {
        val reg = DownloadOwnershipRegistry()
        val tracker = EpisodeGenerationTracker()

        // Fresh episode with no history keeps generation 0
        assertEquals(0L, tracker.ensureActiveOrAllocate("ep-fg") { reg.allocateStandaloneGeneration() })

        // Background/extension download claims generation 1, then cancels
        val lease1 = (reg.tryClaim("ep-fg", DownloadOwner.EXTENSION_DIRECT) as OwnershipClaimResult.Acquired).lease
        assertTrue(tracker.register("ep-fg", lease1.generation))
        reg.forceRelease("ep-fg")
        tracker.cancel("ep-fg")

        // Stale generation-0 and generation-1 operations are rejected
        assertFalse(tracker.isCurrent("ep-fg", 0L))
        assertFalse(tracker.isCurrent("ep-fg", lease1.generation))

        // Legitimate new foreground Engine 2 download allocates a fresh monotonic generation > lease1
        // without creating a competing lease in DownloadOwnershipRegistry
        val fgGenVideo = tracker.ensureActiveOrAllocate("ep-fg") { reg.allocateStandaloneGeneration() }
        assertTrue(fgGenVideo > lease1.generation)
        assertNull(reg.currentLease("ep-fg"))
        assertTrue(tracker.isCurrent("ep-fg", fgGenVideo))

        // Companion foreground audio track reuses the same active foreground generation
        val fgGenAudio = tracker.ensureActiveOrAllocate("ep-fg") { reg.allocateStandaloneGeneration() }
        assertEquals(fgGenVideo, fgGenAudio)

        // Subsequent ownership claim gets a strictly higher generation and invalidates the foreground job
        val lease2 = (reg.tryClaim("ep-fg", DownloadOwner.BUILTIN) as OwnershipClaimResult.Acquired).lease
        assertTrue(lease2.generation > fgGenVideo)
        assertTrue(tracker.register("ep-fg", lease2.generation))
        assertFalse(tracker.isCurrent("ep-fg", fgGenVideo))
    }

    @Test
    fun transactionalWithCurrentGenerationBlocksStaleMutations() {
        val tracker = EpisodeGenerationTracker()
        assertTrue(tracker.register("ep-tx", 1L))
        assertTrue(tracker.register("ep-tx", 2L))

        var staleMutated = false
        val staleResult = tracker.withCurrentGeneration("ep-tx", 1L) {
            staleMutated = true
            it
        }
        assertNull(staleResult)
        assertFalse(staleMutated)

        var zeroMutated = false
        val zeroResult = tracker.withCurrentGeneration("ep-tx", 0L) {
            zeroMutated = true
            it
        }
        assertNull(zeroResult)
        assertFalse(zeroMutated)

        var currentMutated = false
        val currentResult = tracker.withCurrentGeneration("ep-tx", 2L) {
            currentMutated = true
            it
        }
        assertEquals(2L, currentResult)
        assertTrue(currentMutated)
    }

    @Test
    fun strictPausedCallbackAuthorizationRejectsZeroAndStaleWhenLeaseActive() {
        val reg = DownloadOwnershipRegistry()
        val lease1 = (reg.tryClaim("ep-pause", DownloadOwner.BUILTIN) as OwnershipClaimResult.Acquired).lease
        reg.forceRelease("ep-pause")

        // When no lease is active (already released by explicit pause), PAUSED notification update is allowed
        assertTrue(AniyomiMatcherRules.isPausedCallbackAuthorized(null, 0L))
        assertTrue(AniyomiMatcherRules.isPausedCallbackAuthorized(null, lease1.generation))

        // Once a newer lease is active, untagged (0L) and stale PAUSED callbacks are strictly rejected
        val lease2 = (reg.tryClaim("ep-pause", DownloadOwner.EXTENSION_DIRECT) as OwnershipClaimResult.Acquired).lease
        assertFalse(AniyomiMatcherRules.isPausedCallbackAuthorized(lease2, 0L))
        assertFalse(AniyomiMatcherRules.isPausedCallbackAuthorized(lease2, lease1.generation))
        assertTrue(AniyomiMatcherRules.isPausedCallbackAuthorized(lease2, lease2.generation))
    }

    @Test
    fun productionAtomicCommitterProtectsValidMediaOnStaleAndFailedMoves() {
        val dir = Files.createTempDirectory("reanimex_atomic_commit_test").toFile()
        try {
            val tracker = EpisodeGenerationTracker()
            assertTrue(tracker.register("ep-commit", 1L))
            assertTrue(tracker.register("ep-commit", 2L))

            val finalMkv = File(dir, "episode.mkv").apply { writeText("VALID_EXISTING_MKV") }

            // 1. Stale generation 1 cannot overwrite valid MKV; its temp file is deleted and callback never runs
            val staleTemp = File(dir, "episode_gen_1.mkv.tmp").apply { writeText("STALE_DATA") }
            var staleCommitted = false
            val staleRes = AtomicEpisodeFileCommitter.commitAtomically(
                tracker = tracker,
                episodeKey = "ep-commit",
                originatingGen = 1L,
                tempFile = staleTemp,
                finalFile = finalMkv
            ) { staleCommitted = true }
            assertNull(staleRes)
            assertFalse(staleCommitted)
            assertFalse(staleTemp.exists())
            assertEquals("VALID_EXISTING_MKV", finalMkv.readText())

            // 2. Active generation 2 with missing temp file fails move safely, preserving existing valid MKV
            val missingTemp = File(dir, "episode_gen_2_missing.mkv.tmp")
            var failedCommitted = false
            val failedRes = AtomicEpisodeFileCommitter.commitAtomically(
                tracker = tracker,
                episodeKey = "ep-commit",
                originatingGen = 2L,
                tempFile = missingTemp,
                finalFile = finalMkv
            ) { failedCommitted = true }
            assertNull(failedRes)
            assertFalse(failedCommitted)
            assertTrue(finalMkv.exists())
            assertEquals("VALID_EXISTING_MKV", finalMkv.readText())

            // 3. Active generation 2 with valid temp file atomically replaces episode.mkv and runs callback
            val validTemp = File(dir, "episode_gen_2_valid.mkv.tmp").apply { writeText("NEW_GEN2_MKV") }
            var validCommittedGen = 0L
            val okRes = AtomicEpisodeFileCommitter.commitAtomically(
                tracker = tracker,
                episodeKey = "ep-commit",
                originatingGen = 2L,
                tempFile = validTemp,
                finalFile = finalMkv
            ) { validCommittedGen = it }
            assertEquals(2L, okRes)
            assertEquals(2L, validCommittedGen)
            assertFalse(validTemp.exists())
            assertEquals("NEW_GEN2_MKV", finalMkv.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun gen1CleanupCannotRemoveGen2TrackerAndStaleJobCannotMutateTracker() {
        val genTracker = EpisodeGenerationTracker()
        val store = EpisodeTrackTrackerStore(genTracker)

        assertTrue(genTracker.register("ep-track", 1L))
        val t1 = store.getOrCreateIfCurrent("ep-track", 1L)
        assertNotNull(t1)
        assertTrue(store.mutateIfCurrent("ep-track", 1L) { it.completedTracks.add("video") })

        // Generation 2 supersedes generation 1
        assertTrue(genTracker.register("ep-track", 2L))
        val t2 = store.getOrCreateIfCurrent("ep-track", 2L)
        assertNotNull(t2)
        assertTrue(store.mutateIfCurrent("ep-track", 2L) { it.expectedTracks.add("audio") })

        // Delayed generation 1 cleanup removes ONLY TrackKey(ep, 1L) — generation 2's tracker survives intact
        store.removeForGeneration("ep-track", 1L)
        assertNull(store.getExisting("ep-track", 1L))
        val t2After = store.getExisting("ep-track", 2L)
        assertNotNull(t2After)
        assertTrue(t2After!!.expectedTracks.contains("audio"))

        // Stale generation 1 cannot mutate ExpectedTrackTracker
        assertFalse(store.mutateIfCurrent("ep-track", 1L) { it.completedTracks.add("audio") })
        assertFalse(t2After.completedTracks.contains("audio"))
    }

    @Test
    fun staleHlsJobCannotReplaceNewerJobTsOutputOrDeletePartFile() {
        val dir = Files.createTempDirectory("reanimex_ts_stale_test").toFile()
        try {
            val genTracker = EpisodeGenerationTracker()
            assertTrue(genTracker.register("ep-ts", 1L))
            assertTrue(genTracker.register("ep-ts", 2L))

            val existingValidTs = File(dir, "video.ts").apply { writeText("GEN2_VALID_TS") }
            val partFile = File(dir, "video.ts.part").apply { writeText("STALE_OR_RESUME_PART") }
            var committed = false

            // Stale gen 1 attempts to replace video.ts with deleteTempOnReject = false
            val res = AtomicEpisodeFileCommitter.commitAtomically(
                tracker = genTracker,
                episodeKey = "ep-ts",
                originatingGen = 1L,
                tempFile = partFile,
                finalFile = existingValidTs,
                deleteTempOnReject = false
            ) { committed = true }

            assertNull(res)
            assertFalse(committed)
            assertEquals("GEN2_VALID_TS", existingValidTs.readText())
            assertTrue(partFile.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pauseInvalidatesGenerationBlockingInFlightPackerAndResumeAllocatesFreshGeneration() {
        val dir = Files.createTempDirectory("reanimex_pause_resume_test").toFile()
        try {
            val reg = DownloadOwnershipRegistry()
            val genTracker = EpisodeGenerationTracker()
            val store = EpisodeTrackTrackerStore(genTracker)

            val lease1 = (reg.tryClaim("ep-pr", DownloadOwner.BUILTIN) as OwnershipClaimResult.Acquired).lease
            assertTrue(genTracker.register("ep-pr", lease1.generation))
            val partialVideo = File(dir, "video.ts.part").apply { writeText("PARTIAL_SEGMENTS_DATA") }
            val tempPackedMkv = File(dir, "episode_gen_${lease1.generation}.mkv.tmp").apply { writeText("PACKED_AFTER_PAUSE") }
            val finalMkv = File(dir, "episode.mkv")

            // User pauses generation 1 -> active generation is invalidated immediately, highWater preserved
            val pausedGen = genTracker.cancelIfMatching("ep-pr", expectedGeneration = lease1.generation)
            assertEquals(lease1.generation, pausedGen)
            reg.forceRelease("ep-pr")

            // In-flight MKV packer from generation 1 tries to commit after pause -> rejected!
            var packedCommitted = false
            val commitRes = AtomicEpisodeFileCommitter.commitAtomically(
                tracker = genTracker,
                episodeKey = "ep-pr",
                originatingGen = lease1.generation,
                tempFile = tempPackedMkv,
                finalFile = finalMkv
            ) { packedCommitted = true }
            assertNull(commitRes)
            assertFalse(packedCommitted)
            assertFalse(finalMkv.exists())
            assertFalse(tempPackedMkv.exists())

            // Partial data remains intact on disk for resume
            assertTrue(partialVideo.exists())
            assertEquals("PARTIAL_SEGMENTS_DATA", partialVideo.readText())

            // Resume allocates a fresh strictly higher generation and builds fresh tracker state
            val lease2 = (reg.tryClaim("ep-pr", DownloadOwner.BUILTIN) as OwnershipClaimResult.Acquired).lease
            assertTrue(lease2.generation > lease1.generation)
            assertTrue(genTracker.register("ep-pr", lease2.generation))
            val resumedTracker = store.getOrCreateIfCurrent("ep-pr", lease2.generation)
            assertNotNull(resumedTracker)
            assertTrue(genTracker.isCurrent("ep-pr", lease2.generation))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun stalePauseRequestCannotInvalidateNewerGeneration() {
        val genTracker = EpisodeGenerationTracker()
        assertTrue(genTracker.register("ep-stale-pause", 1L))
        assertTrue(genTracker.register("ep-stale-pause", 2L))

        // Delayed pause for gen 1 or untagged 0L must be rejected while gen 2 is active
        assertNull(genTracker.cancelIfMatching("ep-stale-pause", expectedGeneration = 1L))
        assertNull(genTracker.cancelIfMatching("ep-stale-pause", expectedGeneration = 0L))
        assertEquals(2L, genTracker.activeOf("ep-stale-pause"))
        assertTrue(genTracker.isCurrent("ep-stale-pause", 2L))

        // Matching pause for gen 2 succeeds
        assertEquals(2L, genTracker.cancelIfMatching("ep-stale-pause", expectedGeneration = 2L))
        assertEquals(0L, genTracker.activeOf("ep-stale-pause"))
    }

    @Test
    fun idempotentRegistrationPreservesCompanionTrackWhileNewGenerationSupersedes() {
        val genTracker = EpisodeGenerationTracker()

        // First registration of gen 2 activates new generation
        val first = genTracker.registerDetailed("ep-sup", 2L)
        assertEquals(RegisterOutcome.ACTIVATED_NEW, first.outcome)
        assertEquals(0L, first.previousActive)
        assertEquals(2L, first.active)

        // Repeated registration of gen 2 (e.g. companion audio track) is IDEMPOTENT_SAME_ACTIVE -> does NOT cancel video job
        val companion = genTracker.registerDetailed("ep-sup", 2L)
        assertEquals(RegisterOutcome.IDEMPOTENT_SAME_ACTIVE, companion.outcome)
        assertEquals(2L, companion.active)

        // Registration of strictly newer gen 3 activates new generation and reports previousActive == 2L for superseding
        val superseded = genTracker.registerDetailed("ep-sup", 3L)
        assertEquals(RegisterOutcome.ACTIVATED_NEW, superseded.outcome)
        assertEquals(2L, superseded.previousActive)
        assertEquals(3L, superseded.active)
        assertFalse(genTracker.isCurrent("ep-sup", 2L))
        assertTrue(genTracker.isCurrent("ep-sup", 3L))
    }

    @Test
    fun directDownloadResumeAtomicallyAdoptsPausedPartForNewGeneration() {
        val dir = Files.createTempDirectory("reanimex_direct_resume_test").toFile()
        try {
            val tracker = EpisodeGenerationTracker()
            assertTrue(tracker.register("ep-direct", 1L))
            val pausedPart = File(dir, "episode_gen_1_1000.download.part").apply { writeText("HALF_DOWNLOADED_MKV_DATA") }

            // User pauses generation 1 -> generation 1 invalidated, partial file preserved on disk
            assertEquals(1L, tracker.cancelIfMatching("ep-direct", expectedGeneration = 1L))
            assertTrue(pausedPart.exists())

            // Stale generation 1 cannot adopt into a new target
            val staleTarget = File(dir, "episode_gen_1_2000.download.part")
            assertEquals(0L, AtomicEpisodeFileCommitter.adoptPausedPartAtomically(tracker, "ep-direct", 1L, dir, staleTarget))
            assertFalse(staleTarget.exists())

            // Resumed generation 2 atomically adopts the paused partial file into its own unique temp file
            assertTrue(tracker.register("ep-direct", 2L))
            val resumedTarget = File(dir, "episode_gen_2_3000.download.part")
            val adoptedBytes = AtomicEpisodeFileCommitter.adoptPausedPartAtomically(tracker, "ep-direct", 2L, dir, resumedTarget)
            assertEquals("HALF_DOWNLOADED_MKV_DATA".length.toLong(), adoptedBytes)
            assertFalse(pausedPart.exists())
            assertTrue(resumedTarget.exists())
            assertEquals("HALF_DOWNLOADED_MKV_DATA", resumedTarget.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun yuzonoRepoFindsReAnimeExtensionAndDefaultsCleanly() {
        val sample = listOf(
            RemoteAniyomiExtension("HiAnime", "eu.kanade.tachiyomi.animeextension.en.hianime", "hianime.apk", "en", 10, "14.10", "https://example/hianime.apk", "https://example/hianime.png"),
            RemoteAniyomiExtension("Re:ANIME", "eu.kanade.tachiyomi.animeextension.en.reanime", "reanime.apk", "en", 12, "14.12", "https://example/reanime.apk", "https://example/reanime.png")
        )
        val found = AniyomiExtensionUpdater.findReAnimeExtension(sample)
        assertNotNull(found)
        assertEquals("eu.kanade.tachiyomi.animeextension.en.reanime", found!!.pkg)
        assertTrue(AniyomiExtensionUpdater.YUZONO_REPO_INDEX_URL.startsWith("https://"))
    }

    @Test
    fun closestResolutionRankerSelectsDeterministicTargets() {
        val pool = listOf("HD-1 1080p", "HD-1 720p", "HD-1 480p")
        // auto -> highest resolution
        assertEquals(
            "HD-1 1080p",
            AniyomiMatcherRules.selectBestQualityCandidate(pool, "auto") { AniyomiMatcherRules.extractResolutionHeight(it) }
        )
        // exact match -> 720p
        assertEquals(
            "HD-1 720p",
            AniyomiMatcherRules.selectBestQualityCandidate(pool, "720p") { AniyomiMatcherRules.extractResolutionHeight(it) }
        )
        // 360p on [1080, 720, 480] -> lowest > targetH = 480p (never 1080p!)
        assertEquals(
            "HD-1 480p",
            AniyomiMatcherRules.selectBestQualityCandidate(pool, "360p") { AniyomiMatcherRules.extractResolutionHeight(it) }
        )
        // 540p on [1080, 720, 480] -> closest <= targetH = 480p
        assertEquals(
            "HD-1 480p",
            AniyomiMatcherRules.selectBestQualityCandidate(pool, "540p") { AniyomiMatcherRules.extractResolutionHeight(it) }
        )
    }
}
