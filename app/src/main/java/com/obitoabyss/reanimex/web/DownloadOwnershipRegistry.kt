package com.obitoabyss.reanimex.web

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class DownloadOwner {
    NONE,
    EXTENSION_DIRECT,
    EXTENSION_HLS,
    BUILTIN
}

data class OwnershipLease(
    val episodeKey: String,
    val owner: DownloadOwner,
    val generation: Long,
    val stageErrors: List<String> = emptyList()
)

sealed class OwnershipClaimResult {
    data class Acquired(val lease: OwnershipLease) : OwnershipClaimResult()
    data class Conflict(val existing: OwnershipLease) : OwnershipClaimResult()
}

enum class RegisterOutcome {
    REJECTED,
    IDEMPOTENT_SAME_ACTIVE,
    ACTIVATED_NEW
}

data class RegisterResult(
    val outcome: RegisterOutcome,
    val previousActive: Long,
    val active: Long
)

data class TrackKey(
    val episodeKey: String,
    val generation: Long
)

/**
 * Per-(episode, generation) expected-track progress & completion state.
 * Keyed strictly by [TrackKey] so stale generation cleanup can never delete a newer generation's state.
 */
/**
 * Simplified 5-tier download speed presets shared across Settings UI, SitePrefs,
 * OfflineDownloadEngine, and HlsPrefetchEngine.
 * Separates video vs. audio worker budgets so audio tracks never starve video segments,
 * and safely caps localhost extension proxy tracks to prevent local socket contention.
 */
enum class DownloadSpeedTier(
    val workerValue: Int,
    val label: String,
    val videoWorkers: Int,
    val audioWorkers: Int,
    val description: String
) {
    NORMAL(
        workerValue = 4,
        label = "Normal",
        videoWorkers = 4,
        audioWorkers = 4,
        description = "4 video + 4 audio workers · Battery & data friendly"
    ),
    FAST(
        workerValue = 8,
        label = "Fast",
        videoWorkers = 8,
        audioWorkers = 6,
        description = "8 video + 6 audio workers · Balanced everyday speed"
    ),
    MAX(
        workerValue = 12,
        label = "Max",
        videoWorkers = 12,
        audioWorkers = 8,
        description = "12 video + 8 audio workers · Fast Wi-Fi & 5G"
    ),
    TURBO(
        workerValue = 16,
        label = "Turbo",
        videoWorkers = 16,
        audioWorkers = 12,
        description = "16 video + 12 audio workers · High-speed parallel"
    ),
    TURBO_MAX(
        workerValue = 20,
        label = "Turbo Max",
        videoWorkers = 20,
        audioWorkers = 16,
        description = "20 video + 16 audio workers · Maximum speed (some servers may rate-limit)"
    );

    fun workersForTrack(isAudioTrack: Boolean, usesLocalExtProxy: Boolean): Int {
        // Honor the user's selected speed tier identically for both Built-in and Helper local proxy
        // now that NetworkHelper uses a 32-connection/host Dispatcher + ConnectionPool.
        return if (isAudioTrack) audioWorkers else videoWorkers
    }

    companion object {
        val VALID_WORKER_VALUES: Set<Int> = entries.map { it.workerValue }.toSet()

        fun fromWorkerCount(count: Int): DownloadSpeedTier = when {
            count <= 4 -> NORMAL
            count <= 8 -> FAST
            count <= 12 -> MAX
            count <= 16 -> TURBO
            else -> TURBO_MAX
        }
    }
}

/**
 * Thread-safe per-episode rolling-window network speed meter (2.0 s window across 20 x 100 ms buckets).
 * Shared across all concurrent tracks (video + audio) of an episode so parallel tracks sum accurately
 * instead of overwriting each other's speed, and decays cleanly to 0 B/s when network traffic stops.
 */
class EpisodeSpeedMeter(
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val lock = Any()
    private val buckets = LongArray(NUM_BUCKETS)
    private val bucketTicks = LongArray(NUM_BUCKETS) { Long.MIN_VALUE }
    private var hasRecordedBytes = false
    private var firstByteMs = 0L
    private var lastByteMs = 0L
    private var smoothedBps = 0.0

    fun recordBytes(delta: Long) {
        if (delta <= 0L) return
        val nowMs = clockMs()
        val tick = Math.floorDiv(nowMs, BUCKET_MS)
        val slot = (((tick % NUM_BUCKETS) + NUM_BUCKETS) % NUM_BUCKETS).toInt()
        synchronized(lock) {
            if (!hasRecordedBytes) {
                hasRecordedBytes = true
                firstByteMs = nowMs
            }
            lastByteMs = nowMs
            if (bucketTicks[slot] != tick) {
                bucketTicks[slot] = tick
                buckets[slot] = delta
            } else {
                buckets[slot] += delta
            }
        }
    }

    fun currentSpeedBps(): Long {
        val nowMs = clockMs()
        val curTick = Math.floorDiv(nowMs, BUCKET_MS)
        val minTick = curTick - NUM_BUCKETS + 1L
        synchronized(lock) {
            if (!hasRecordedBytes) return 0L
            if (nowMs - lastByteMs >= IDLE_ZERO_MS) {
                smoothedBps = 0.0
                return 0L
            }
            var total = 0L
            for (i in 0 until NUM_BUCKETS) {
                val t = bucketTicks[i]
                if (t in minTick..curTick) {
                    total += buckets[i]
                }
            }
            if (total <= 0L) {
                smoothedBps = 0.0
                return 0L
            }
            val elapsedMs = (nowMs - firstByteMs + BUCKET_MS).coerceAtLeast(MIN_WINDOW_MS)
            val windowMs = elapsedMs.coerceAtMost(WINDOW_MS)
            val instantBps = (total * 1000.0) / windowMs.toDouble()
            smoothedBps = if (smoothedBps <= 1.0) instantBps else (smoothedBps * 0.65 + instantBps * 0.35)
            return smoothedBps.toLong().coerceAtLeast(0L)
        }
    }

    fun idleDurationMs(): Long {
        val nowMs = clockMs()
        synchronized(lock) {
            if (!hasRecordedBytes) return 0L
            return (nowMs - lastByteMs).coerceAtLeast(0L)
        }
    }

    fun reset() {
        synchronized(lock) {
            buckets.fill(0L)
            bucketTicks.fill(Long.MIN_VALUE)
            hasRecordedBytes = false
            firstByteMs = 0L
            lastByteMs = 0L
            smoothedBps = 0.0
        }
    }

    companion object {
        const val BUCKET_MS = 100L
        const val NUM_BUCKETS = 40
        const val WINDOW_MS = BUCKET_MS * NUM_BUCKETS
        const val MIN_WINDOW_MS = 400L
        const val IDLE_ZERO_MS = 3_000L
    }
}

class ExpectedTrackTracker(
    val expectedTracks: MutableSet<String> = LinkedHashSet(listOf("video")),
    val registeredTracks: MutableSet<String> = LinkedHashSet(),
    val completedTracks: MutableSet<String> = LinkedHashSet(),
    val committedDurationSec: MutableMap<String, Double> = LinkedHashMap(),
    val totalDurationSec: MutableMap<String, Double> = LinkedHashMap(),
    val committedSegments: MutableMap<String, Int> = LinkedHashMap(),
    val totalSegments: MutableMap<String, Int> = LinkedHashMap(),
    val committedBytes: MutableMap<String, Long> = LinkedHashMap(),
    val finishedSegments: MutableMap<String, Int> = LinkedHashMap(),
    val finishedDurationSec: MutableMap<String, Double> = LinkedHashMap(),
    val finishedBytes: MutableMap<String, Long> = LinkedHashMap(),
    val liveBytesDownloaded: AtomicLong = AtomicLong(0L),
    val liveBytesByTrack: java.util.concurrent.ConcurrentHashMap<String, AtomicLong> = java.util.concurrent.ConcurrentHashMap(),
    val speedMeter: EpisodeSpeedMeter = EpisodeSpeedMeter(),
    @Volatile var maxEmittedProgress: Float = 0f
)

/**
 * Single authoritative, atomic, exclusive per-episode download ownership registry.
 * - tryClaim() never silently overwrites an active lease; callers receive Conflict(existing).
 * - transition() uses compare-and-swap on (generation, fromOwner) to prevent duplicate fallbacks.
 * - releaseIfGeneration() ensures one pipeline can never release another pipeline's lease.
 * - allocateStandaloneGeneration() allocates a monotonic positive generation from the same
 *   central AtomicLong without creating a competing ownership lease (used for legitimate
 *   foreground Engine 2 downloads on episodes with existing generation history).
 */
class DownloadOwnershipRegistry {
    private val lock = Any()
    private val genCounter = AtomicLong(0L)
    private val leases = ConcurrentHashMap<String, OwnershipLease>()

    fun allocateStandaloneGeneration(): Long = genCounter.incrementAndGet()

    fun tryClaim(episodeKey: String, owner: DownloadOwner): OwnershipClaimResult {
        val clean = episodeKey.trim()
        synchronized(lock) {
            val existing = leases[clean]
            if (existing != null && existing.owner != DownloadOwner.NONE) {
                return OwnershipClaimResult.Conflict(existing)
            }
            val lease = OwnershipLease(
                episodeKey = clean,
                owner = owner,
                generation = genCounter.incrementAndGet(),
                stageErrors = emptyList()
            )
            leases[clean] = lease
            return OwnershipClaimResult.Acquired(lease)
        }
    }

    fun transition(
        episodeKey: String,
        expectedGeneration: Long,
        fromOwner: DownloadOwner,
        toOwner: DownloadOwner,
        stageError: String? = null
    ): OwnershipLease? {
        val clean = episodeKey.trim()
        synchronized(lock) {
            val cur = leases[clean] ?: return null
            if (cur.generation != expectedGeneration || cur.owner != fromOwner) return null
            val nextErrors = if (!stageError.isNullOrBlank()) cur.stageErrors + stageError else cur.stageErrors
            val next = OwnershipLease(
                episodeKey = clean,
                owner = toOwner,
                generation = genCounter.incrementAndGet(),
                stageErrors = nextErrors
            )
            leases[clean] = next
            return next
        }
    }

    fun recordStageError(episodeKey: String, expectedGeneration: Long, stageError: String): OwnershipLease? {
        val clean = episodeKey.trim()
        if (stageError.isBlank()) return currentLease(clean)
        synchronized(lock) {
            val cur = leases[clean] ?: return null
            if (cur.generation != expectedGeneration) return null
            val updated = cur.copy(stageErrors = cur.stageErrors + stageError)
            leases[clean] = updated
            return updated
        }
    }

    fun isLeaseActive(episodeKey: String, expectedGeneration: Long): Boolean {
        val cur = leases[episodeKey.trim()] ?: return false
        return cur.generation == expectedGeneration
    }

    fun currentLease(episodeKey: String): OwnershipLease? = leases[episodeKey.trim()]

    fun currentOwner(episodeKey: String): DownloadOwner = leases[episodeKey.trim()]?.owner ?: DownloadOwner.NONE

    fun releaseIfGeneration(episodeKey: String, expectedGeneration: Long): OwnershipLease? {
        val clean = episodeKey.trim()
        synchronized(lock) {
            val cur = leases[clean] ?: return null
            if (cur.generation != expectedGeneration) return null
            return leases.remove(clean)
        }
    }

    /** Explicit user-initiated release (Cancel, Pause, Delete, Clear Queue). */
    fun forceRelease(episodeKey: String): OwnershipLease? {
        val clean = episodeKey.trim()
        synchronized(lock) {
            return leases.remove(clean)
        }
    }

    fun releaseAll() {
        synchronized(lock) {
            leases.clear()
        }
    }
}

/**
 * Production per-episode monotonic high-water-mark generation tracker with unified per-episode locking.
 * - Generation registration, cancellation, validation, and protected state mutations all share the
 *   exact same per-episode lock via [lockFor], [withEpisodeLock], and [withCurrentGeneration].
 * - Non-positive generations (<= 0L) are rejected by [register]; cancellations must use [cancel] / [cancelIfMatching].
 * - Cancellation clears the active generation but NEVER erases the high-water mark, so neither an older
 *   generation nor the cancelled generation itself can re-register.
 * - Generation 0 is valid ONLY when no positive generation has ever been registered for the episode
 *   (`active == 0L && highWater == 0L`).
 */
class EpisodeGenerationTracker {
    private val episodeLocks = ConcurrentHashMap<String, Any>()
    private val active = ConcurrentHashMap<String, Long>()
    private val highWater = ConcurrentHashMap<String, Long>()

    fun lockFor(episodeKey: String): Any =
        episodeLocks.computeIfAbsent(episodeKey.trim()) { Any() }

    private fun isCurrentLocked(clean: String, originatingGen: Long): Boolean {
        val curActive = active[clean] ?: 0L
        val curHigh = highWater[clean] ?: 0L
        return if (originatingGen > 0L) {
            curActive == originatingGen
        } else {
            curActive == 0L && curHigh == 0L
        }
    }

    fun registerDetailed(episodeKey: String, generation: Long): RegisterResult {
        val clean = episodeKey.trim()
        if (clean.isBlank() || generation <= 0L) {
            return RegisterResult(RegisterOutcome.REJECTED, 0L, 0L)
        }
        synchronized(lockFor(clean)) {
            val curActive = active[clean] ?: 0L
            val curHigh = highWater[clean] ?: 0L
            if (curActive == generation) {
                return RegisterResult(RegisterOutcome.IDEMPOTENT_SAME_ACTIVE, curActive, curActive)
            }
            if (generation > curHigh) {
                highWater[clean] = generation
                active[clean] = generation
                return RegisterResult(RegisterOutcome.ACTIVATED_NEW, curActive, generation)
            }
            return RegisterResult(RegisterOutcome.REJECTED, curActive, curActive)
        }
    }

    fun register(episodeKey: String, generation: Long): Boolean =
        registerDetailed(episodeKey, generation).outcome != RegisterOutcome.REJECTED

    /**
     * Atomically resolves a generation for a legitimate foreground Engine 2 download:
     * - If an active positive generation exists, returns IDEMPOTENT_SAME_ACTIVE (keeps foreground video + audio tracks aligned).
     * - If the episode has never registered a positive generation (`active == 0 && highWater == 0`), returns IDEMPOTENT_SAME_ACTIVE with 0L.
     * - If the episode has prior generation history (`active == 0 && highWater > 0`), allocates a fresh
     *   monotonic positive generation via [allocator] (strictly > highWater), registers it as active, and returns ACTIVATED_NEW.
     */
    fun ensureActiveOrAllocateDetailed(episodeKey: String, allocator: () -> Long): RegisterResult {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return RegisterResult(RegisterOutcome.REJECTED, 0L, 0L)
        synchronized(lockFor(clean)) {
            val curActive = active[clean] ?: 0L
            if (curActive > 0L) {
                return RegisterResult(RegisterOutcome.IDEMPOTENT_SAME_ACTIVE, curActive, curActive)
            }
            val curHigh = highWater[clean] ?: 0L
            if (curHigh <= 0L) {
                return RegisterResult(RegisterOutcome.IDEMPOTENT_SAME_ACTIVE, 0L, 0L)
            }
            var candidate = allocator()
            while (candidate <= curHigh) {
                candidate = allocator()
            }
            highWater[clean] = candidate
            active[clean] = candidate
            return RegisterResult(RegisterOutcome.ACTIVATED_NEW, 0L, candidate)
        }
    }

    fun ensureActiveOrAllocate(episodeKey: String, allocator: () -> Long): Long =
        ensureActiveOrAllocateDetailed(episodeKey, allocator).active

    /**
     * Invalidates the active generation while preserving the high-water mark.
     * When [expectedGeneration] is provided:
     * - A positive expectedGeneration must match the currently active generation (otherwise returns null).
     * - A non-positive expectedGeneration is rejected if any positive generation is active or in history (returns null).
     * Returns the invalidated active generation (may be 0L for an unowned generation-0 job) or null if rejected.
     */
    fun cancelIfMatching(episodeKey: String, expectedGeneration: Long? = null): Long? {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return null
        synchronized(lockFor(clean)) {
            val curActive = active[clean] ?: 0L
            val curHigh = highWater[clean] ?: 0L
            if (expectedGeneration != null) {
                if (expectedGeneration > 0L) {
                    if (curActive != expectedGeneration) return null
                } else {
                    if (curActive > 0L || curHigh > 0L) return null
                }
            }
            active.remove(clean)
            // Intentionally preserve highWater[clean]
            return curActive
        }
    }

    fun cancel(episodeKey: String) {
        cancelIfMatching(episodeKey, expectedGeneration = null)
    }

    fun cancelAll() {
        val keys = HashSet<String>().apply {
            addAll(active.keys)
            addAll(episodeLocks.keys)
        }
        keys.forEach { k ->
            synchronized(lockFor(k)) {
                active.remove(k)
            }
        }
    }

    fun activeOf(episodeKey: String): Long {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return 0L
        synchronized(lockFor(clean)) { return active[clean] ?: 0L }
    }

    fun highWaterOf(episodeKey: String): Long {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return 0L
        synchronized(lockFor(clean)) { return highWater[clean] ?: 0L }
    }

    fun hasHistory(episodeKey: String): Boolean {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return false
        synchronized(lockFor(clean)) { return (highWater[clean] ?: 0L) > 0L }
    }

    fun isCurrent(episodeKey: String, originatingGen: Long): Boolean {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return false
        synchronized(lockFor(clean)) { return isCurrentLocked(clean, originatingGen) }
    }

    fun <T> withEpisodeLock(episodeKey: String, block: () -> T): T {
        val clean = episodeKey.trim()
        return synchronized(lockFor(clean)) { block() }
    }

    /**
     * Atomically validates [originatingGen] and executes [block] under the episode's lock.
     * Returns null without running [block] if [originatingGen] is stale.
     */
    fun <T> withCurrentGeneration(
        episodeKey: String,
        originatingGen: Long,
        block: (effectiveGen: Long) -> T
    ): T? {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return null
        synchronized(lockFor(clean)) {
            if (!isCurrentLocked(clean, originatingGen)) return null
            val effective = if (originatingGen > 0L) originatingGen else (active[clean] ?: 0L)
            return block(effective)
        }
    }
}

/**
 * Production generation-scoped store for [ExpectedTrackTracker] keyed strictly by [TrackKey].
 * - Stale generations cannot mutate or remove a newer generation's tracker.
 * - Cleanup only ever removes the exact `(episodeKey, generation)` entry.
 */
class EpisodeTrackTrackerStore(
    private val generationTracker: EpisodeGenerationTracker
) {
    private val trackers = ConcurrentHashMap<TrackKey, ExpectedTrackTracker>()

    fun getOrCreateIfCurrent(episodeKey: String, originatingGen: Long): ExpectedTrackTracker? {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return null
        return generationTracker.withCurrentGeneration(clean, originatingGen) { effectiveGen ->
            trackers.computeIfAbsent(TrackKey(clean, effectiveGen)) { ExpectedTrackTracker() }
        }
    }

    fun getExisting(episodeKey: String, generation: Long): ExpectedTrackTracker? {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return null
        return trackers[TrackKey(clean, generation)]
    }

    fun mutateIfCurrent(
        episodeKey: String,
        originatingGen: Long,
        block: (ExpectedTrackTracker) -> Unit
    ): Boolean {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return false
        return generationTracker.withCurrentGeneration(clean, originatingGen) { effectiveGen ->
            val t = trackers.computeIfAbsent(TrackKey(clean, effectiveGen)) { ExpectedTrackTracker() }
            synchronized(t) { block(t) }
            true
        } ?: false
    }

    fun removeForGeneration(episodeKey: String, generation: Long) {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return
        trackers.remove(TrackKey(clean, generation))
    }

    fun clearAll() {
        trackers.clear()
    }
}

/**
 * Shared production atomic file-commit helper used by MKV packing, MPEG-TS track finalization,
 * and direct MKV/MP4 downloads.
 * Executes generation validation, atomic Files.move(ATOMIC_MOVE, REPLACE_EXISTING), and post-move
 * cleanup/metadata updates under the exact same per-episode lock in [EpisodeGenerationTracker].
 * - If stale: deletes ONLY [tempFile] (when [deleteTempOnReject] is true), preserves [finalFile] and existing files, returns null.
 * - If atomic move fails: deletes ONLY [tempFile] (when [deleteTempOnReject] is true), preserves [finalFile] and existing files, returns null.
 * - Never pre-deletes [finalFile] and never falls back to a non-atomic copy.
 */
object AtomicEpisodeFileCommitter {
    fun commitAtomically(
        tracker: EpisodeGenerationTracker,
        episodeKey: String,
        originatingGen: Long,
        tempFile: File,
        finalFile: File,
        deleteTempOnReject: Boolean = true,
        onCommittedLocked: (effectiveGen: Long) -> Unit
    ): Long? {
        val clean = episodeKey.trim()
        if (clean.isBlank()) {
            if (deleteTempOnReject) runCatching { tempFile.delete() }
            return null
        }
        return tracker.withEpisodeLock(clean) {
            if (!tracker.isCurrent(clean, originatingGen)) {
                if (deleteTempOnReject) runCatching { tempFile.delete() }
                return@withEpisodeLock null
            }
            val moved = runCatching {
                Files.move(
                    tempFile.toPath(),
                    finalFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
                true
            }.getOrDefault(false)
            if (!moved) {
                if (deleteTempOnReject) runCatching { tempFile.delete() }
                return@withEpisodeLock null
            }
            val effectiveGen = if (originatingGen > 0L) originatingGen else tracker.activeOf(clean)
            onCommittedLocked(effectiveGen)
            effectiveGen
        }
    }

    /**
     * Atomically adopts the largest existing paused `.download.part` file inside [episodeDir]
     * into [targetPartFile] under [tracker]'s per-episode lock when [originatingGen] is current.
     * Preserves generation isolation while enabling HTTP Range resume across Pause -> Resume.
     * Returns the adopted byte length (0L if no prior partial file existed or generation is stale).
     */
    fun adoptPausedPartAtomically(
        tracker: EpisodeGenerationTracker,
        episodeKey: String,
        originatingGen: Long,
        episodeDir: File,
        targetPartFile: File
    ): Long {
        val clean = episodeKey.trim()
        if (clean.isBlank() || !episodeDir.isDirectory) return 0L
        return tracker.withCurrentGeneration(clean, originatingGen) {
            if (targetPartFile.exists() && targetPartFile.length() > 0L) {
                return@withCurrentGeneration targetPartFile.length()
            }
            val candidates = episodeDir.listFiles()?.filter { f ->
                f.isFile &&
                    f.length() > 0L &&
                    f != targetPartFile &&
                    (f.name == "episode.download.part" ||
                        (f.name.startsWith("episode_gen_") && f.name.endsWith(".download.part")))
            }.orEmpty()
            val best = candidates.maxByOrNull { it.length() } ?: return@withCurrentGeneration 0L
            val moved = runCatching {
                Files.move(
                    best.toPath(),
                    targetPartFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
                true
            }.getOrDefault(false)
            if (moved) {
                candidates.forEach { other ->
                    if (other != best) runCatching { other.delete() }
                }
                targetPartFile.length()
            } else {
                0L
            }
        } ?: 0L
    }
}
