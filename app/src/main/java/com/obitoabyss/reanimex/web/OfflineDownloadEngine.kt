package com.obitoabyss.reanimex.web

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.obitoabyss.reanimex.data.DebugLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicReference
/**
 * Playback target returned for an offline episode.
 * Supports:
 * - Packed `episode.mkv` (MPEG-TS H.264+AAC remuxed via `MkvPacker`)
 * - Single/dual MPEG-TS (`video.ts` + optional `audio.ts` + `video_index.m3u8`)
 * - Gated Phase 4 fMP4 (`master_fmp4.m3u8` / `video_fmp4.m3u8` / `video.mp4` + `audio.mp4`)
 * - Legacy pre-v4.3.5 `legacyPlaylistFile`
 */
data class OfflinePlaybackMedia(
    val mkvFile: File? = null,
    val videoFile: File? = null,
    val audioFile: File? = null,
    val byteRangePlaylistFile: File? = null,
    val fmp4PlaylistFile: File? = null,
    val legacyPlaylistFile: File? = null,
    val hasDiscontinuity: Boolean = false
) {
    val isMkv: Boolean
        get() = mkvFile != null && mkvFile.exists() && mkvFile.length() > 0L

    val isSingleFile: Boolean
        get() = isMkv ||
            (fmp4PlaylistFile != null && fmp4PlaylistFile.exists() && fmp4PlaylistFile.length() > 20L) ||
            (videoFile != null && videoFile.exists() && videoFile.length() > 0L)

    val primaryPlayableFile: File?
        get() = when {
            isMkv -> mkvFile
            fmp4PlaylistFile != null && fmp4PlaylistFile.exists() && fmp4PlaylistFile.length() > 20L -> fmp4PlaylistFile
            byteRangePlaylistFile != null && byteRangePlaylistFile.exists() && byteRangePlaylistFile.length() > 20L -> byteRangePlaylistFile
            videoFile != null && videoFile.exists() && videoFile.length() > 0L -> videoFile
            legacyPlaylistFile != null && legacyPlaylistFile.exists() && legacyPlaylistFile.length() > 20L -> legacyPlaylistFile
            else -> null
        }

    val isPlayable: Boolean
        get() = primaryPlayableFile != null
}

/**
 * Engine 2 — Dedicated Offline Stream-Append Downloader (Coordinated Migration Architecture).
 *
 * - Phase 1A: Atomic single-writer `ConcurrentHashMap<String, Job>` reservation (`CoroutineStart.LAZY` +
 *   `putIfAbsent` + 2-arg `remove(jobKey, masterJob)`) + per-track writer lock preventing cancellation races.
 * - Phase 1B/1C: Uses `MediaUrlValidator` + `MediaHttpClient` (bounded redirects, `Accept-Encoding: identity`,
 *   `Content-Length` check, Range `206`/`200`, coroutine `delay()` backoff, fast-fail `403`/`404`/`410`).
 * - Phase 2: Exact 16-byte AES-128 key enforcement, synchronous in-memory key cache (`memAesKeys`),
 *   bounded 17-byte HTTP key fetch, streaming `Aes128StreamDecryptor` (`Cipher.update`+`doFinal`),
 *   `MpegTsValidator` (4 KB disguised-header scan, explicit invalid on failure), crash-safe contiguous
 *   checkpointing (`lastWritten_idx` + `committedBytes` + `manifestFingerprint` + `fd.sync()` + recovery
 *   truncation), and strict `failedCount == 0` completion.
 * - Phase 3: `NormalizedTrackManifest` persistence (`track_*.json`), per-segment key rotation, `METHOD=NONE`,
 *   unsupported encryption fail-fast, and `enqueueTrackDownload()` compatibility adapter.
 * - Phase 4 (Gated): `IsoBmffValidator` + `Fmp4TrackAssembler` behind `enableExperimentalFmp4` (default `false`).
 * - Phase 5A: Episode-level `ExpectedTrackTracker` + committed duration-weighted progress clamped `<= 99%`
 *   until every expected track completes.
 */
class OfflineDownloadEngine(
    context: Context,
    private val logger: DebugLogger
) {
    private val legacyInternalOfflineRootDir = File(context.filesDir, "offline_episodes")
    val offlineRootDir: File = (context.getExternalFilesDir(null)?.let { File(it, "offline_episodes") }
        ?: legacyInternalOfflineRootDir).apply { mkdirs() }

    @Volatile
    var videoStageCeilingProvider: ((String) -> Float)? = null

    private fun allOfflineRoots(): List<File> =
        listOf(offlineRootDir, legacyInternalOfflineRootDir)
            .distinctBy { it.absolutePath }
            .filter { it.exists() }

    private fun existingEpisodeDirFor(episodeKey: String): File {
        val h = hashKey(episodeKey.trim())
        val primary = File(offlineRootDir, h)
        if (primary.exists()) return primary
        if (legacyInternalOfflineRootDir.absolutePath != offlineRootDir.absolutePath) {
            val legacy = File(legacyInternalOfflineRootDir, h)
            if (legacy.exists()) return legacy
        }
        return primary
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val downloadDispatcher = Dispatchers.IO.limitedParallelism(WORKER_POOL_SIZE)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val writerDispatcher = Dispatchers.IO.limitedParallelism(4)
    private val downloadExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            logger.log("DL", "Caught background download error: ${throwable.javaClass.simpleName}: ${throwable.message}", isError = true)
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + downloadDispatcher + downloadExceptionHandler)

    private val appContext = context.applicationContext
    private data class ActiveTrackJob(val job: Job, val generation: Long)

    private val episodesByKey = ConcurrentHashMap<String, EpisodeDownloadMeta>()
    private val activeTrackJobs = ConcurrentHashMap<String, ActiveTrackJob>()
    private val loggedAlreadyPackedKeys = ConcurrentHashMap.newKeySet<String>()
    private val generationTracker = EpisodeGenerationTracker()
    private val trackTrackerStore = EpisodeTrackTrackerStore(generationTracker)

    private fun detachJobsForGenerationLocked(cleanKey: String, targetGen: Long): List<Job> {
        val detached = ArrayList<Job>(3)
        listOf("$cleanKey|video", "$cleanKey|audio", "$cleanKey|direct").forEach { k ->
            val entry = activeTrackJobs[k]
            if (entry != null && entry.generation == targetGen && activeTrackJobs.remove(k, entry)) {
                detached.add(entry.job)
            }
        }
        return detached
    }

    private fun detachStaleJobsLocked(cleanKey: String, keepGeneration: Long?): List<Job> {
        val detached = ArrayList<Job>(3)
        listOf("$cleanKey|video", "$cleanKey|audio", "$cleanKey|direct").forEach { k ->
            val entry = activeTrackJobs[k]
            if (entry != null && (keepGeneration == null || entry.generation != keepGeneration)) {
                if (activeTrackJobs.remove(k, entry)) {
                    detached.add(entry.job)
                }
            }
        }
        return detached
    }

    /**
     * Registers positive [generation] for [episodeKey] using a monotonic high-water mark that survives cancellation.
     * Non-positive generations (<= 0L) are rejected; cancellation must use [cancelDownload].
     * When a strictly newer generation activates, detaches superseded jobs under the episode lock and
     * cancels them AFTER releasing the lock. Idempotent registration of the same active generation
     * never cancels its own companion video/audio jobs.
     */
    fun setEpisodeGeneration(episodeKey: String, generation: Long): Boolean {
        val clean = episodeKey.trim()
        if (clean.isBlank() || generation <= 0L) return false
        var jobsToCancel: List<Job> = emptyList()
        val accepted = generationTracker.withEpisodeLock(clean) {
            val res = generationTracker.registerDetailed(clean, generation)
            when (res.outcome) {
                RegisterOutcome.REJECTED -> false
                RegisterOutcome.IDEMPOTENT_SAME_ACTIVE -> true
                RegisterOutcome.ACTIVATED_NEW -> {
                    jobsToCancel = detachStaleJobsLocked(clean, keepGeneration = generation)
                    if (res.previousActive > 0L) {
                        trackTrackerStore.removeForGeneration(clean, res.previousActive)
                    }
                    true
                }
            }
        }
        jobsToCancel.forEach { it.cancel() }
        return accepted
    }

    /**
     * Atomically returns the active generation for a foreground Engine 2 download, keeping 0L when
     * no positive generation has ever been registered, or allocating a fresh monotonic positive
     * generation via [allocator] when prior generation history exists.
     */
    fun ensureForegroundGeneration(episodeKey: String, allocator: () -> Long): Long {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return 0L
        var jobsToCancel: List<Job> = emptyList()
        val resolved = generationTracker.withEpisodeLock(clean) {
            val res = generationTracker.ensureActiveOrAllocateDetailed(clean, allocator)
            if (res.outcome == RegisterOutcome.ACTIVATED_NEW) {
                jobsToCancel = detachStaleJobsLocked(clean, keepGeneration = res.active)
                if (res.previousActive > 0L) {
                    trackTrackerStore.removeForGeneration(clean, res.previousActive)
                }
            }
            res.active
        }
        jobsToCancel.forEach { it.cancel() }
        return resolved
    }

    fun getEpisodeGeneration(episodeKey: String): Long =
        generationTracker.activeOf(episodeKey)

    fun isGenerationCurrent(episodeKey: String, originatingGen: Long): Boolean =
        generationTracker.isCurrent(episodeKey, originatingGen)

    fun <T> withEpisodeGenerationLock(episodeKey: String, block: () -> T): T =
        generationTracker.withEpisodeLock(episodeKey.trim(), block)

    @Volatile var localProxyFallbackEnabled: Boolean = false
    @Volatile var forceLocalProxyDebug: Boolean = false
    @Volatile var localProxyFallback: LocalHlsLoopbackProxy? = null
    private val forcedProxyLogCount = java.util.concurrent.atomic.AtomicInteger(0)

    private suspend fun fetchToFileWithOptionalProxyFallback(
        req: MediaHttpClient.HttpRequest,
        dest: File,
        maxBytes: Long,
        maxRetries: Int = 3
    ): MediaHttpClient.FetchResult = LocalHlsLoopbackProxy.fetchToFileWithOptionalFallback(
        req = req,
        dest = dest,
        maxBytes = maxBytes,
        maxRetries = maxRetries,
        proxyEnabled = localProxyFallbackEnabled || forceLocalProxyDebug,
        proxy = localProxyFallback,
        forceProxy = forceLocalProxyDebug,
        onFallbackAttempt = { reason ->
            if (reason != "forced_debug") {
                logger.log("DL", "Loopback proxy fallback attempted ($reason) for ${req.url.take(80)}")
            } else {
                val n = forcedProxyLogCount.incrementAndGet()
                if (n == 1 || n % 50 == 0) {
                    logger.log("DL", "Loopback proxy [FORCED DEBUG] routing segment #$n via 127.0.0.1 (${req.url.take(70)})")
                }
            }
        },
        onFallbackUsed = {
            if (!forceLocalProxyDebug) {
                logger.log("DL", "Loopback proxy fallback recovered media fetch for ${req.url.take(80)}")
            }
        },
        onFallbackFailed = { err ->
            logger.log("DL", "Loopback proxy fallback failed ($err) for ${req.url.take(80)}", isError = true)
        }
    )

    private val trackWriteMutexes = ConcurrentHashMap<String, Mutex>()
    private val lastProgressEmitMs = ConcurrentHashMap<String, Long>()

    // Synchronous validated 16-byte AES-128 key caches (prevents async disk-write races & supports key rotation)
    private val memAesKeysByTrack = ConcurrentHashMap<String, ByteArray>() // "$episodeKey|$suffix"
    private val memAesKeysByUri = ConcurrentHashMap<String, ByteArray>()   // "$episodeKey|$keyUri" 

    private val _progressMap = MutableStateFlow<Map<String, DownloadProgressState>>(emptyMap())
    val progressMap: StateFlow<Map<String, DownloadProgressState>> = _progressMap.asStateFlow()

    private val _episodesFlow = MutableStateFlow<List<EpisodeDownloadMeta>>(emptyList())
    val episodesFlow: StateFlow<List<EpisodeDownloadMeta>> = _episodesFlow.asStateFlow()

    @Volatile var enableExperimentalFmp4: Boolean = false
    @Volatile var configuredWorkerCount: Int = 12
    private val episodeNetworkSemaphores = ConcurrentHashMap<String, Pair<Int, Semaphore>>()

    private fun getEpisodeNetworkSemaphore(cleanKey: String, maxPermits: Int): Semaphore {
        val cap = maxPermits.coerceAtLeast(1)
        return episodeNetworkSemaphores.compute(cleanKey) { _, prev ->
            if (prev != null && prev.first == cap) prev else cap to Semaphore(cap)
        }!!.second
    }

    fun cleanupOrphanedParts() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                allOfflineRoots().forEach { root -> root.listFiles()?.forEach { epDir ->
                    if (!epDir.isDirectory) return@forEach
                    val hasFinal = File(epDir, "episode.mkv").exists() || File(epDir, "episode.mp4").exists()
                    if (hasFinal) {
                        epDir.listFiles()?.forEach { f ->
                            if (f.name.endsWith(".part") || f.name.endsWith(".tmp") || f.name.endsWith(".legacy.bak")) f.delete()
                        }
                    }
                } }
            }
        }
    }
    @Volatile var allowLocalTestUrls: Boolean = false
    @Volatile var onEpisodeProgressChanged: ((String, Float) -> Unit)? = null
    @Volatile var onEpisodeStatusChanged: ((String, DownloadStatus, String?, Long) -> Unit)? = null
    @Volatile var onTrackQueued: ((String, Long) -> Unit)? = null
    @Volatile var onTrackQueuedTyped: ((episodeKey: String, generation: Long, isAudioTrack: Boolean) -> Unit)? = null
    @Volatile var onEpisodeReadyForMkvPack: ((String, File, Long) -> Unit)? = null

    private sealed class SegmentWriteResult {
        data class Written(val bytes: Long) : SegmentWriteResult()
        data class Failed(val reason: String) : SegmentWriteResult()
    }

    private val initialLoadComplete = CompletableDeferred<Unit>()

    fun isReady(): Boolean = initialLoadComplete.isCompleted

    suspend fun awaitReady() = initialLoadComplete.await()

    fun isEpisodeActivelyDownloading(episodeKey: String): Boolean =
        episodeKey.trim().let { it.isNotBlank() && isAnyTrackRunning(it) }

    fun hasAnyActiveDownload(): Boolean =
        activeTrackJobs.values.any { it.job.isActive }

    init {
        scope.launch {
            try {
                loadAllFromDisk()
                publishEpisodesSnapshot()
            } finally {
                initialLoadComplete.complete(Unit)
            }
        }
    }

    private fun restoreTrackStateFromDisk(dir: File, tracker: ExpectedTrackTracker) {
        val existingMeta = readMetaJson(dir) ?: return
        synchronized(tracker) {
            if (existingMeta.optBoolean("videoComplete", false) && File(dir, "video.ts").let { it.exists() && it.length() > 0L }) {
                tracker.expectedTracks.add("video")
                tracker.registeredTracks.add("video")
                tracker.completedTracks.add("video")
                val vSegs = existingMeta.optInt("total_video_segs", 0)
                if (vSegs > 0) {
                    tracker.totalSegments["video"] = vSegs
                    tracker.committedSegments["video"] = vSegs
                }
                tracker.committedBytes["video"] = File(dir, "video.ts").length()
            }
            if (existingMeta.optBoolean("audioComplete", false) && File(dir, "audio.ts").let { it.exists() && it.length() > 0L }) {
                tracker.expectedTracks.add("audio")
                tracker.registeredTracks.add("audio")
                tracker.completedTracks.add("audio")
                val aSegs = existingMeta.optInt("total_audio_segs", 0)
                if (aSegs > 0) {
                    tracker.totalSegments["audio"] = aSegs
                    tracker.committedSegments["audio"] = aSegs
                }
                tracker.committedBytes["audio"] = File(dir, "audio.ts").length()
            }
        }
    }

    private fun trackMutexFor(jobKey: String): Mutex =
        trackWriteMutexes.computeIfAbsent(jobKey) { Mutex() }

    private fun lockFor(episodeKey: String): Any =
        generationTracker.lockFor(episodeKey)

    fun episodeDirFor(episodeKey: String): File =
        File(offlineRootDir, hashKey(episodeKey.trim())).apply { mkdirs() }

    private fun publishEpisodesSnapshot() {
        _episodesFlow.value = episodesByKey.values.map { meta ->
            val running = isAnyTrackRunning(meta.episodeKey)
            meta.copy(isDownloading = running, pinned = true)
        }.sortedByDescending { it.savedAt }
    }

    private fun publishProgressState(state: DownloadProgressState) {
        val current = _progressMap.value
        val next = LinkedHashMap<String, DownloadProgressState>(current.size + 1)
        next.putAll(current)
        next[state.episodeKey] = state
        _progressMap.value = next
    }

    fun removeProgressState(episodeKey: String) {
        val clean = episodeKey.trim()
        val current = _progressMap.value
        if (!current.containsKey(clean)) return
        val next = LinkedHashMap<String, DownloadProgressState>(current.size)
        next.putAll(current)
        next.remove(clean)
        _progressMap.value = next
    }

    fun updateStageProgress(
        episodeKey: String,
        progress: Float,
        stageLabel: String,
        status: DownloadStatus = DownloadStatus.DOWNLOADING,
        originatingGeneration: Long = 0L
    ) {
        val clean = episodeKey.trim()
        generationTracker.withCurrentGeneration(clean, originatingGeneration) {
            val prev = _progressMap.value[clean]
            val meta = episodesByKey[clean]
            val base = prev ?: DownloadProgressState(
                episodeKey = clean,
                slug = meta?.slug ?: clean.substringBefore(":"),
                title = meta?.title ?: clean,
                ep = meta?.ep ?: "1",
                lang = meta?.lang ?: "sub",
                server = meta?.server ?: "HD-1",
                watchUrl = meta?.watchUrl ?: "",
                posterUrl = meta?.posterUrl ?: ""
            )
            publishProgressState(
                base.copy(
                    status = status,
                    progress = progress.coerceIn(0f, 0.99f),
                    stageLabel = stageLabel,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            Unit
        }
    }

    fun markPackingMkv(episodeKey: String, originatingGeneration: Long = 0L, progress: Float = 0.93f, stageLabel: String = "Packing MKV…") {
        val clean = episodeKey.trim()
        val committedGen = generationTracker.withCurrentGeneration(clean, originatingGeneration) { effectiveGen ->
            val meta = episodesByKey[clean] ?: return@withCurrentGeneration null
            val prev = _progressMap.value[clean]
            publishProgressState(
                (prev ?: DownloadProgressState(
                    episodeKey = clean,
                    slug = meta.slug,
                    title = meta.title,
                    ep = meta.ep,
                    lang = meta.lang,
                    server = meta.server,
                    watchUrl = meta.watchUrl,
                    posterUrl = meta.posterUrl
                )).copy(
                    status = DownloadStatus.PACKING_MKV,
                    progress = progress.coerceIn(0.90f, 0.99f),
                    stageLabel = stageLabel,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            effectiveGen
        } ?: return
        onEpisodeStatusChanged?.invoke(clean, DownloadStatus.PACKING_MKV, null, committedGen)
    }

    /**
     * Generation-aware packing failure API: transitions progress to FAILED, notifies queue
     * listeners via onEpisodeStatusChanged, and preserves source TS files for inspection/retry.
     */
    fun markPackingFailed(episodeKey: String, reason: String, originatingGeneration: Long = 0L) {
        val clean = episodeKey.trim()
        val failedGen = generationTracker.withCurrentGeneration(clean, originatingGeneration) { effectiveGen ->
            val meta = episodesByKey[clean]
            val prev = _progressMap.value[clean]
            if (meta != null) {
                val updated = meta.copy(isDownloading = false)
                episodesByKey[clean] = updated
                saveEpisodeMetaLocked(clean, updated)
                publishProgressState(
                    DownloadProgressState(
                        episodeKey = clean,
                        slug = meta.slug,
                        title = meta.title,
                        ep = meta.ep,
                        lang = meta.lang,
                        server = meta.server,
                        watchUrl = meta.watchUrl,
                        posterUrl = meta.posterUrl,
                        fetchedSegments = prev?.fetchedSegments ?: meta.downloadedSegments,
                        totalSegments = prev?.totalSegments ?: meta.totalSegments,
                        downloadedBytes = prev?.downloadedBytes ?: meta.totalBytes,
                        totalBytes = prev?.totalBytes ?: meta.totalBytes,
                        progress = prev?.progress ?: 0f,
                        status = DownloadStatus.FAILED,
                        errorMessage = reason
                    )
                )
            }
            effectiveGen
        } ?: return
        publishEpisodesSnapshot()
        logger.log("MKV", "Packing failed for $clean (gen=$failedGen): $reason", isError = true)
        onEpisodeStatusChanged?.invoke(clean, DownloadStatus.FAILED, reason, failedGen)
    }

    /**
     * Phase 1 of Two-Phase Verified MKV Commit: atomically replaces finalMkvFile with stagedMkvFile
     * under the active generation lock WITHOUT marking COMPLETED and WITHOUT deleting source TS files.
     */
    fun replaceMkvFileAtomically(
        episodeKey: String,
        originatingGeneration: Long,
        stagedMkvFile: File,
        finalMkvFile: File
    ): Boolean {
        val clean = episodeKey.trim()
        val committedGen = AtomicEpisodeFileCommitter.commitAtomically(
            tracker = generationTracker,
            episodeKey = clean,
            originatingGen = originatingGeneration,
            tempFile = stagedMkvFile,
            finalFile = finalMkvFile
        ) { /* Phase 1 intentionally defers COMPLETED status & source cleanup until sidecar persists */ }
        return committedGen != null
    }

    /**
     * Phase 2 of Two-Phase Verified MKV Commit: called ONLY after pack_manifest.json has been
     * atomically persisted with full-file SHA-256. Runs source cleanup and transitions to COMPLETED.
     */
    fun finalizeVerifiedMkvCommit(
        episodeKey: String,
        originatingGeneration: Long,
        finalMkvFile: File,
        preverifiedSha256: String? = null,
        onCleanupAfterSidecar: () -> Unit
    ): Boolean {
        val clean = episodeKey.trim()
        val finalizedGen = generationTracker.withCurrentGeneration(clean, originatingGeneration) { effectiveGen ->
            // Verify final MKV + pack_manifest.json sidecar (passed == true, exact size & full-file SHA-256)
            // BEFORE deleting any leftover source TS/key/subtitle/font files. Safe & idempotent on repeated calls.
            val sidecarFile = File(finalMkvFile.parentFile, "pack_manifest.json")
            val sidecarMeta = runCatching {
                if (!finalMkvFile.exists() || finalMkvFile.length() < 64 * 1024L) null
                else if (!sidecarFile.exists() || sidecarFile.length() < 10L) null
                else MkvPackVerificationMeta.fromJson(JSONObject(sidecarFile.readText(Charsets.UTF_8)))
            }.getOrNull()
            val shaMatches = if (!preverifiedSha256.isNullOrBlank()) {
                preverifiedSha256.equals(sidecarMeta?.mkvSha256, ignoreCase = true)
            } else {
                runCatching { AudioCaptureUtils.computeFileSha256(finalMkvFile) }
                    .getOrNull()
                    ?.equals(sidecarMeta?.mkvSha256, ignoreCase = true) == true
            }
            val sidecarValid = sidecarMeta != null &&
                sidecarMeta.passed &&
                sidecarMeta.mkvSizeBytes == finalMkvFile.length() &&
                shaMatches
            if (!sidecarValid) {
                logger.log("MKV", "Refusing source cleanup for $clean: pack_manifest.json missing or SHA-256 mismatch", isError = true)
                return@withCurrentGeneration null
            }
            onCleanupAfterSidecar()
            runCatching {
                (finalMkvFile.parentFile ?: existingEpisodeDirFor(clean)).listFiles()?.forEach { f ->
                    if (f.name.endsWith(".legacy.bak")) f.delete()
                }
            }
            val meta = episodesByKey[clean]
            if (meta != null) {
                val finalBytes = finalMkvFile.length()
                val trackCount = countDownloadedAudioTracks(finalMkvFile.parentFile ?: existingEpisodeDirFor(clean))
                val updated = meta.copy(
                    downloadedSegments = maxOf(meta.totalSegments, meta.downloadedSegments),
                    totalBytes = finalBytes,
                    isDownloading = false,
                    savedAt = System.currentTimeMillis(),
                    audioTrackCount = trackCount
                )
                episodesByKey[clean] = updated
                saveEpisodeMetaLocked(clean, updated)
                publishProgressState(
                    DownloadProgressState(
                        episodeKey = clean,
                        slug = meta.slug,
                        title = meta.title,
                        ep = meta.ep,
                        lang = meta.lang,
                        server = meta.server,
                        watchUrl = meta.watchUrl,
                        posterUrl = meta.posterUrl,
                        fetchedSegments = maxOf(meta.totalSegments, 1),
                        totalSegments = maxOf(meta.totalSegments, 1),
                        downloadedBytes = finalBytes,
                        totalBytes = finalBytes,
                        progress = 1f,
                        status = DownloadStatus.COMPLETED
                    )
                )
            }
            effectiveGen
        } ?: return false
        publishEpisodesSnapshot()
        onEpisodeStatusChanged?.invoke(clean, DownloadStatus.COMPLETED, null, finalizedGen)
        return true
    }

    fun markCompleted(episodeKey: String, originatingGeneration: Long = 0L) {
        val clean = episodeKey.trim()
        val committedGen = generationTracker.withCurrentGeneration(clean, originatingGeneration) { effectiveGen ->
            val meta = episodesByKey[clean]
            if (meta != null) {
                val dir = existingEpisodeDirFor(clean)
                val finalBytes = computeEpisodeDirBytes(dir)
                val trackCount = countDownloadedAudioTracks(dir)
                val updated = meta.copy(
                    downloadedSegments = maxOf(meta.totalSegments, meta.downloadedSegments),
                    totalBytes = maxOf(finalBytes, meta.totalBytes),
                    isDownloading = false,
                    savedAt = System.currentTimeMillis(),
                    audioTrackCount = trackCount
                )
                episodesByKey[clean] = updated
                saveEpisodeMetaLocked(clean, updated)
                publishProgressState(
                    DownloadProgressState(
                        episodeKey = clean,
                        slug = meta.slug,
                        title = meta.title,
                        ep = meta.ep,
                        lang = meta.lang,
                        server = meta.server,
                        watchUrl = meta.watchUrl,
                        posterUrl = meta.posterUrl,
                        status = DownloadStatus.COMPLETED,
                        progress = 1f,
                        fetchedSegments = maxOf(meta.totalSegments, meta.downloadedSegments),
                        totalSegments = maxOf(meta.totalSegments, meta.downloadedSegments),
                        downloadedBytes = maxOf(finalBytes, meta.totalBytes),
                        totalBytes = maxOf(finalBytes, meta.totalBytes),
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
            trackTrackerStore.removeForGeneration(clean, effectiveGen)
            effectiveGen
        } ?: return
        publishEpisodesSnapshot()
        onEpisodeStatusChanged?.invoke(clean, DownloadStatus.COMPLETED, null, committedGen)
    }

    /**
     * Atomically validates originatingGeneration, renames tempMkvFile -> finalMkvFile (no non-atomic copy fallback),
     * runs source-file cleanup, and updates completion state under the same per-episode lock.
     * - If stale: deletes ONLY tempMkvFile and preserves all source/newer files.
     * - If rename fails: deletes ONLY tempMkvFile, preserves all source files, and returns false.
     */
    fun commitPackedMkvAtomically(
        episodeKey: String,
        originatingGeneration: Long,
        tempMkvFile: File,
        finalMkvFile: File,
        onCleanupAfterRename: () -> Unit
    ): Boolean {
        val clean = episodeKey.trim()
        val committedGen = AtomicEpisodeFileCommitter.commitAtomically(
            tracker = generationTracker,
            episodeKey = clean,
            originatingGen = originatingGeneration,
            tempFile = tempMkvFile,
            finalFile = finalMkvFile
        ) {
            onCleanupAfterRename()
            val meta = episodesByKey[clean]
            if (meta != null) {
                val finalBytes = finalMkvFile.length()
                val trackCount = countDownloadedAudioTracks(finalMkvFile.parentFile ?: existingEpisodeDirFor(clean))
                val updated = meta.copy(
                    downloadedSegments = maxOf(meta.totalSegments, meta.downloadedSegments),
                    totalBytes = finalBytes,
                    isDownloading = false,
                    savedAt = System.currentTimeMillis(),
                    audioTrackCount = trackCount
                )
                episodesByKey[clean] = updated
                saveEpisodeMetaLocked(clean, updated)
                publishProgressState(
                    DownloadProgressState(
                        episodeKey = clean,
                        slug = meta.slug,
                        title = meta.title,
                        ep = meta.ep,
                        lang = meta.lang,
                        server = meta.server,
                        watchUrl = meta.watchUrl,
                        posterUrl = meta.posterUrl,
                        status = DownloadStatus.COMPLETED,
                        progress = 1f,
                        fetchedSegments = maxOf(meta.totalSegments, meta.downloadedSegments),
                        totalSegments = maxOf(meta.totalSegments, meta.downloadedSegments),
                        downloadedBytes = finalBytes,
                        totalBytes = finalBytes,
                        speedBytesPerSec = 0L,
                        etaSeconds = 0L,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
            trackTrackerStore.removeForGeneration(clean, it)
        } ?: return false
        publishEpisodesSnapshot()
        onEpisodeStatusChanged?.invoke(clean, DownloadStatus.COMPLETED, null, committedGen)
        return true
    }

    /**
     * Pauses an episode download safely:
     * 1. Validates [expectedGeneration] (when supplied) and immediately invalidates the active generation
     *    under the per-episode lock so an in-flight MKV packer cannot commit after pause.
     * 2. Preserves high-water mark, .part files, ahead-of-order segments, and checkpoint metadata for resume.
     * 3. Detaches active jobs under the lock and cancels them AFTER releasing the lock.
     */
    fun markPaused(episodeKey: String, expectedGeneration: Long? = null) {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return
        var jobsToCancel: List<Job> = emptyList()
        val pausedGen = generationTracker.withEpisodeLock(clean) {
            val invalidated = generationTracker.cancelIfMatching(clean, expectedGeneration) ?: return@withEpisodeLock null
            jobsToCancel = detachStaleJobsLocked(clean, keepGeneration = null)
            trackTrackerStore.removeForGeneration(clean, invalidated)
            episodesByKey[clean]?.let {
                val updated = it.copy(isDownloading = false)
                episodesByKey[clean] = updated
                saveEpisodeMetaLocked(clean, updated)
            }
            val meta = episodesByKey[clean]
            val prev = _progressMap.value[clean]
            val diskBytes = computeMediaBytesOnly(existingEpisodeDirFor(clean))
            if (meta != null || prev != null) {
                val baseState = prev ?: DownloadProgressState(
                    episodeKey = clean,
                    slug = meta?.slug.orEmpty(),
                    title = meta?.title.orEmpty(),
                    ep = meta?.ep.orEmpty().ifBlank { "1" },
                    lang = meta?.lang.orEmpty().ifBlank { "sub" },
                    server = meta?.server.orEmpty().ifBlank { "HD-1" },
                    watchUrl = meta?.watchUrl.orEmpty(),
                    posterUrl = meta?.posterUrl.orEmpty(),
                    progress = if ((meta?.totalSegments ?: 0) > 0) {
                        ((meta?.downloadedSegments ?: 0).toFloat() / (meta?.totalSegments ?: 1).toFloat()).coerceIn(0f, 1f)
                    } else 0f,
                    fetchedSegments = meta?.downloadedSegments ?: 0,
                    totalSegments = meta?.totalSegments ?: 0,
                    downloadedBytes = maxOf(meta?.totalBytes ?: 0L, diskBytes)
                )
                publishProgressState(
                    baseState.copy(
                        status = DownloadStatus.PAUSED,
                        downloadedBytes = maxOf(baseState.downloadedBytes, diskBytes),
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
            invalidated
        } ?: return
        jobsToCancel.forEach { it.cancel() }
        publishEpisodesSnapshot()
        onEpisodeStatusChanged?.invoke(clean, DownloadStatus.PAUSED, null, pausedGen)
    }

    fun registerEpisode(
        episodeKey: String,
        slug: String,
        title: String,
        ep: String,
        lang: String,
        server: String,
        watchUrl: String,
        posterUrl: String = ""
    ) {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return
        synchronized(lockFor(cleanKey)) {
            val prev = episodesByKey[cleanKey]
            val meta = EpisodeDownloadMeta(
                episodeKey = cleanKey,
                slug = slug.ifBlank { cleanKey.substringBefore(":") },
                title = title.ifBlank { prev?.title.orEmpty().ifBlank { slug.ifBlank { cleanKey } } },
                ep = ep.ifBlank { prev?.ep.orEmpty().ifBlank { "1" } },
                lang = lang.ifBlank { prev?.lang.orEmpty().ifBlank { "sub" } },
                server = server.ifBlank { prev?.server.orEmpty().ifBlank { "HD-1" } },
                watchUrl = watchUrl.ifBlank { prev?.watchUrl.orEmpty() },
                posterUrl = posterUrl.ifBlank { prev?.posterUrl.orEmpty() },
                totalSegments = prev?.totalSegments ?: 0,
                downloadedSegments = prev?.downloadedSegments ?: 0,
                totalBytes = prev?.totalBytes ?: 0L,
                pinned = true,
                isDownloading = prev?.isDownloading ?: false,
                savedAt = prev?.savedAt ?: System.currentTimeMillis()
            )
            episodesByKey[cleanKey] = meta
            saveEpisodeMetaLocked(cleanKey, meta)
        }
        publishEpisodesSnapshot()
    }

    fun hasCompletedMkvOrMp4(episodeKey: String): Boolean {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return false
        val dir = existingEpisodeDirFor(clean)
        val mkv = File(dir, "episode.mkv")
        val mp4 = File(dir, "episode.mp4")
        val fmp4Master = File(dir, "master_fmp4.m3u8")
        val fmp4Video = File(dir, "video_fmp4.m3u8")
        val vidMp4 = File(dir, "video.mp4")
        return (mkv.exists() && mkv.length() > 64 * 1024L) ||
            (mp4.exists() && mp4.length() > 64 * 1024L) ||
            (fmp4Master.exists() && fmp4Master.length() > 20L) ||
            (fmp4Video.exists() && fmp4Video.length() > 20L) ||
            (vidMp4.exists() && vidMp4.length() > 64 * 1024L)
    }

    fun deletePartialDirectFile(episodeKey: String) {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return
        activeTrackJobs["$clean|direct"]?.job?.cancel()
        val dir = File(offlineRootDir, hashKey(clean))
        runCatching { File(dir, "episode.download.part").delete() }
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith("episode_gen_") && f.name.endsWith(".download.part")) f.delete()
            }
        }
    }

    fun deletePartialHlsTemp(episodeKey: String) {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return
        val activeGen = generationTracker.activeOf(clean)
        listOf("$clean|video", "$clean|audio").forEach { activeTrackJobs[it]?.job?.cancel() }
        val dir = File(offlineRootDir, hashKey(clean))
        runCatching { File(dir, "tmp_v").deleteRecursively() }
        runCatching { File(dir, "tmp_a").deleteRecursively() }
        if (activeGen > 0L) trackTrackerStore.removeForGeneration(clean, activeGen)
    }

    fun hasEpisode(episodeKey: String): Boolean {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return false
        return episodesByKey.containsKey(clean)
    }

    fun isEpisodePlayable(episodeKey: String): Boolean =
        getPlaybackMedia(episodeKey)?.isSingleFile == true

    fun getPlaybackMedia(episodeKey: String): OfflinePlaybackMedia? {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return null
        val dir = existingEpisodeDirFor(clean)
        if (!dir.exists()) return null
        val metaObj = readMetaJson(dir)
        val hasDisc = metaObj?.optBoolean("hasDiscontinuity", false) == true

        val mkvFinal = File(dir, "episode.mkv").takeIf { it.exists() && it.length() > 64 * 1024L }
        if (mkvFinal != null) {
            return OfflinePlaybackMedia(mkvFile = mkvFinal, hasDiscontinuity = hasDisc)
        }
        val directMp4 = File(dir, "episode.mp4").takeIf { it.exists() && it.length() > 64 * 1024L }
        if (directMp4 != null) {
            return OfflinePlaybackMedia(videoFile = directMp4, hasDiscontinuity = hasDisc)
        }

        // Phase 4 (Gated): Only expose fMP4 local playlists when experimental gate is active
        if (enableExperimentalFmp4) {
            val fmp4Master = File(dir, "master_fmp4.m3u8").takeIf { it.exists() && it.length() > 20L }
            val fmp4VideoPl = File(dir, "video_fmp4.m3u8").takeIf { it.exists() && it.length() > 20L }
            val chosenPl = fmp4Master ?: fmp4VideoPl
            if (chosenPl != null) {
                return OfflinePlaybackMedia(fmp4PlaylistFile = chosenPl, hasDiscontinuity = hasDisc)
            }
            val mp4Video = File(dir, "video.mp4").takeIf { it.exists() && it.length() > 64 * 1024L }
            if (mp4Video != null) {
                val mp4Audio = File(dir, "audio.mp4").takeIf { it.exists() && it.length() > 8 * 1024L }
                return OfflinePlaybackMedia(videoFile = mp4Video, audioFile = mp4Audio, hasDiscontinuity = hasDisc)
            }
        }

        val videoFinal = File(dir, "video.ts").takeIf { it.exists() && it.length() > 0L }
            ?: File(dir, "video.ts.part").takeIf { it.exists() && it.length() > 64 * 1024L }
        if (videoFinal == null) return null
        val audioFinal = File(dir, "audio.ts").takeIf { it.exists() && it.length() > 0L }
            ?: File(dir, "audio.ts.part").takeIf { it.exists() && it.length() > 16 * 1024L }
        val brPl = File(dir, "video_index.m3u8").takeIf {
            videoFinal.name == "video.ts" && it.exists() && it.length() > 20L
        }
        return OfflinePlaybackMedia(
            mkvFile = null,
            videoFile = videoFinal,
            audioFile = audioFinal,
            byteRangePlaylistFile = brPl,
            fmp4PlaylistFile = null,
            legacyPlaylistFile = null,
            hasDiscontinuity = hasDisc
        )
    }

    fun findPlayableEpisodeForSlugEp(slug: String, ep: String, preferredLang: String = ""): EpisodeDownloadMeta? {
        val cleanSlug = slug.trim()
        val cleanEp = ep.trim()
        if (cleanSlug.isBlank() || cleanEp.isBlank()) return null
        val candidates = episodesByKey.values.filter {
            (it.slug.equals(cleanSlug, ignoreCase = true) || it.episodeKey.startsWith("$cleanSlug:")) &&
                it.ep == cleanEp &&
                isEpisodePlayable(it.episodeKey)
        }
        if (candidates.isEmpty()) return null
        if (preferredLang.isNotBlank()) {
            candidates.firstOrNull { it.lang.equals(preferredLang, ignoreCase = true) }?.let { return it }
        }
        return candidates.maxByOrNull { it.totalBytes }
    }

    /**
     * Exact 16-byte AES-128 key ingress with synchronous in-memory caching to prevent async disk-write races.
     * Never logs raw key material.
     */
    fun saveRawAesKey(episodeKey: String, isAudioTrack: Boolean, keyB64: String, keyIvHex: String) {
        val clean = episodeKey.trim()
        if (clean.isBlank() || keyB64.isBlank()) return
        val raw = runCatching { android.util.Base64.decode(keyB64, android.util.Base64.DEFAULT) }.getOrNull() ?: return
        if (raw.size != 16) {
            logger.log("DL", "Rejected invalid AES-128 key length (${raw.size} bytes) for $clean", isError = true)
            return
        }
        val suffix = if (isAudioTrack) "a" else "v"
        // Populate in-memory cache SYNCHRONOUSLY before launching disk persistence
        memAesKeysByTrack["$clean|$suffix"] = raw.copyOf(16)
        scope.launch {
            runCatching {
                val dir = episodeDirFor(clean)
                synchronized(lockFor(clean)) {
                    File(dir, "key_$suffix.bin").writeBytes(raw)
                    if (keyIvHex.isNotBlank() && Aes128StreamDecryptor.parseExplicitIvHex(keyIvHex).isSuccess) {
                        File(dir, "iv_$suffix.txt").writeText(keyIvHex.trim(), Charsets.UTF_8)
                    }
                }
                logger.log("DL", "Saved exact 16-byte AES-128 key ($suffix) for $clean")
            }
        }
    }

    /**
     * Legacy compatibility adapter preserving existing callers (`HlsPrefetchEngine.prefetchExactUrls`, etc.).
     * Explicitly marks blank `keyUrl` as `TrackEncryptionState.Unknown` (not `ConfirmedPlaintext`).
     */
    fun enqueueTrackDownload(
        episodeKey: String,
        urls: List<String>,
        headers: Map<String, String>?,
        durations: List<Double> = emptyList(),
        isAudioTrack: Boolean = false,
        keyUrl: String = "",
        keyIvHex: String = "",
        mediaSequence: Long = 0L,
        hasDiscontinuity: Boolean = false,
        originatingGeneration: Long = 0L
    ) {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank() || urls.isEmpty()) return
        val manifest = NormalizedTrackManifest.fromLegacyTrack(
            episodeKey = cleanKey,
            urls = urls,
            durations = durations,
            isAudioTrack = isAudioTrack,
            keyUrl = keyUrl,
            keyIvHex = keyIvHex,
            mediaSequence = mediaSequence,
            hasDiscontinuity = hasDiscontinuity,
            watchUrl = episodesByKey[cleanKey]?.watchUrl.orEmpty()
        )
        enqueueNormalizedTrack(manifest = manifest, headers = headers, originatingGeneration = originatingGeneration)
    }

    /**
     * Primary Phase 1–5A entry point for normalized per-track downloads.
     * Guarantees atomic single-writer reservation per `episodeKey|trackPrefix`, crash-safe contiguous
     * checkpointing, strict AES-128 / MPEG-TS / gated fMP4 validation, and expected-track progress.
     */
    fun enqueueNormalizedTrack(
        manifest: NormalizedTrackManifest,
        headers: Map<String, String>?,
        originatingGeneration: Long = 0L
    ) {
        val cleanKey = manifest.episodeKey.trim()
        if (cleanKey.isBlank() || manifest.segments.isEmpty()) return
        val originatingGen = originatingGeneration
        if (!isGenerationCurrent(cleanKey, originatingGen)) return

        val dir = episodeDirFor(cleanKey)
        val trackPrefix = if (manifest.isAudioTrack) "audio" else "video"
        val keySuffix = if (manifest.isAudioTrack) "a" else "v"
        val jobKey = "$cleanKey|$trackPrefix"

        // Gate check for Phase 4 fMP4
        if (manifest.isFmp4 && !enableExperimentalFmp4) {
            val msg = "Experimental fMP4 downloads are disabled in this build"
            logger.log("DL", "$msg ($cleanKey)", isError = true)
            emitTrackFailure(cleanKey, manifest, msg, originatingGen)
            return
        }

        // Fail fast on unsupported encryption methods (e.g., SAMPLE-AES)
        val unsupported = manifest.segments.firstOrNull { it.encryption is TrackEncryptionState.Unsupported }
        if (unsupported != null) {
            val ue = unsupported.encryption as TrackEncryptionState.Unsupported
            val msg = "Unsupported HLS encryption: ${ue.method} (${ue.keyFormat})"
            logger.log("DL", "$msg ($cleanKey)", isError = true)
            emitTrackFailure(cleanKey, manifest, msg, originatingGen)
            return
        }

        // Skip if already packed as episode.mkv or track already complete
        val existingMkv = File(dir, "episode.mkv")
        if (existingMkv.exists() && existingMkv.length() > 64 * 1024L) {
            if (loggedAlreadyPackedKeys.add(cleanKey)) logger.log("DL", "Episode already packed as MKV: $cleanKey")
            onTrackQueued?.invoke(cleanKey, originatingGen)
            onTrackQueuedTyped?.invoke(cleanKey, originatingGen, manifest.isAudioTrack)
            return
        }
        val finalFile = File(dir, if (manifest.isFmp4) "${trackPrefix}_fmp4.m3u8" else "$trackPrefix.ts")
        val existingMeta = readMetaJson(dir)
        val alreadyComplete = existingMeta?.optBoolean("${trackPrefix}Complete", false) == true &&
            finalFile.exists() && finalFile.length() > 0L
        // Phase 5A: Register expected tracks under generation-scoped TrackKey(cleanKey, originatingGen)
        val tracker = trackTrackerStore.getOrCreateIfCurrent(cleanKey, originatingGen) ?: return
        restoreTrackStateFromDisk(dir, tracker)
        synchronized(tracker) {
            tracker.expectedTracks.add(trackPrefix)
            if (manifest.expectsSeparateAudio == true) {
                tracker.expectedTracks.add("audio")
            }
            tracker.registeredTracks.add(trackPrefix)
            tracker.totalDurationSec[trackPrefix] = manifest.totalDurationSec
            tracker.totalSegments[trackPrefix] = manifest.segments.size
            if (alreadyComplete) {
                tracker.completedTracks.add(trackPrefix)
                tracker.committedDurationSec[trackPrefix] = manifest.totalDurationSec
                tracker.committedSegments[trackPrefix] = manifest.segments.size
                tracker.committedBytes[trackPrefix] = finalFile.length()
            }
        }
        if (alreadyComplete) {
            logger.log("DL", "Track already complete ($trackPrefix): $cleanKey")
            onTrackQueued?.invoke(cleanKey, originatingGen)
            onTrackQueuedTyped?.invoke(cleanKey, originatingGen, manifest.isAudioTrack)
            maybeFinalizeEpisode(cleanKey, dir, trackPrefix, tracker, originatingGen)
            return
        }

        val safeHeaders = headers?.toMap() ?: emptyMap()

        // Phase 1A: Lazy coroutine + atomic putIfAbsent reservation BEFORE any async work begins!
        lateinit var masterJob: Job
        masterJob = scope.launch(start = CoroutineStart.LAZY) {
            val tmpDir = File(dir, "tmp_$keySuffix").apply { mkdirs() }
            try {
                // Serialize file access per episode|track so a replacement job NEVER overlaps a cancelling writer!
                var startedCurrent = false
                trackMutexFor(jobKey).withLock {
                    startedCurrent = generationTracker.withCurrentGeneration(cleanKey, originatingGen) {
                        persistManifestAtomically(dir, trackPrefix, manifest)
                        val prev = episodesByKey[cleanKey]
                        val updated = (prev ?: EpisodeDownloadMeta(
                            episodeKey = cleanKey,
                            slug = cleanKey.substringBefore(":"),
                            title = cleanKey.substringBefore(":"),
                            ep = cleanKey.split(":").getOrNull(1) ?: "1",
                            lang = cleanKey.split(":").getOrNull(2) ?: "sub",
                            server = cleanKey.split(":").getOrNull(3) ?: "HD-1",
                            watchUrl = manifest.watchUrl
                        )).copy(
                            totalSegments = if (!manifest.isAudioTrack) maxOf(prev?.totalSegments ?: 0, manifest.segments.size) else (prev?.totalSegments ?: manifest.segments.size),
                            pinned = true,
                            isDownloading = true,
                            savedAt = System.currentTimeMillis()
                        )
                        episodesByKey[cleanKey] = updated
                        saveEpisodeMetaLocked(
                            cleanKey,
                            updated,
                            extraUpdater = { obj ->
                                obj.put("hasDiscontinuity", obj.optBoolean("hasDiscontinuity", false) || manifest.hasDiscontinuity)
                                obj.put("total_${trackPrefix}_segs", manifest.segments.size)
                                obj.put("isFmp4_${trackPrefix}", manifest.isFmp4)
                            }
                        )
                        true
                    } ?: false
                }
                if (!startedCurrent) return@launch

                onTrackQueued?.invoke(cleanKey, originatingGen)
            onTrackQueuedTyped?.invoke(cleanKey, originatingGen, manifest.isAudioTrack)
                if (isGenerationCurrent(cleanKey, originatingGen)) onEpisodeStatusChanged?.invoke(cleanKey, DownloadStatus.DOWNLOADING, null, originatingGen)

                if (manifest.isFmp4) {
                    runFmp4TrackDownload(cleanKey, dir, tmpDir, trackPrefix, keySuffix, manifest, safeHeaders, tracker, originatingGen)
                } else {
                    runMpegTsTrackDownload(cleanKey, dir, tmpDir, trackPrefix, keySuffix, manifest, safeHeaders, tracker, jobKey, originatingGen)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val errMsg = t.message ?: "Download error"
                logger.log("DL", "Track error ($trackPrefix): $errMsg", isError = true)
                markNotDownloading(cleanKey, originatingGen)
                emitTrackFailure(cleanKey, manifest, errMsg, originatingGen)
            } finally {
                // Two-argument atomic removal: NEVER deletes a newer job's reservation!
                activeTrackJobs.remove(jobKey, ActiveTrackJob(masterJob, originatingGen))
                refreshDownloadingFlag(cleanKey)
            }
        }

        // Atomic reservation check: replace finished or stale-generation jobs; never cancel a newer job for a stale one
        val newEntry = ActiveTrackJob(masterJob, originatingGen)
        var supersededJob: Job? = null
        while (true) {
            if (!isGenerationCurrent(cleanKey, originatingGen)) {
                masterJob.cancel()
                return
            }
            val existing = activeTrackJobs.putIfAbsent(jobKey, newEntry)
            if (existing == null) break
            if (existing.generation == originatingGen && existing.job.isActive) {
                masterJob.cancel()
                return
            }
            if (activeTrackJobs.replace(jobKey, existing, newEntry)) {
                if (existing.generation != originatingGen) supersededJob = existing.job
                break
            }
        }
        supersededJob?.cancel()
        masterJob.start()
    }

    private suspend fun runMpegTsTrackDownload(
        cleanKey: String,
        dir: File,
        tmpDir: File,
        trackPrefix: String,
        keySuffix: String,
        manifest: NormalizedTrackManifest,
        safeHeaders: Map<String, String>,
        tracker: ExpectedTrackTracker,
        jobKey: String,
        originatingGen: Long = 0L
    ) {
        val partFile = File(dir, "$trackPrefix.ts.part")
        val finalFile = File(dir, "$trackPrefix.ts")
        val segments = manifest.segments
        val totalSegs = segments.size

        // Crash-safe checkpoint recovery serialized with trackMutex so a rapid Pause -> Resume
        // always waits for any prior writerJob to finish flushing its paused checkpoint first.
        val (startIdx, initialBytes) = trackMutexFor(jobKey).withLock {
            val savedMeta = readMetaJson(dir)
            val savedLastIdx = savedMeta?.optInt("lastWritten_${trackPrefix}_idx", -1) ?: -1
            val savedCommittedBytes = savedMeta?.optLong("committedBytes_${trackPrefix}", -1L) ?: -1L
            val savedFingerprint = savedMeta?.optString("manifestFingerprint_${trackPrefix}", "") ?: ""

            if (savedLastIdx >= 0 && savedLastIdx < totalSegs &&
                savedCommittedBytes > 0L &&
                savedFingerprint == manifest.fingerprint &&
                partFile.exists() && partFile.length() >= savedCommittedBytes
            ) {
                // Truncate any uncommitted trailing bytes written before a prior crash!
                if (partFile.length() > savedCommittedBytes) {
                    runCatching { RandomAccessFile(partFile, "rw").use { it.setLength(savedCommittedBytes) } }
                    logger.log("DL", "Truncated uncommitted trailing bytes on resume ($trackPrefix): $cleanKey")
                }
                (savedLastIdx + 1) to savedCommittedBytes
            } else {
                // Legacy partial file without committedBytes or changed manifest -> back up safely & restart cleanly
                if (partFile.exists() && partFile.length() > 0L) {
                    val backup = File(dir, "$trackPrefix.ts.part.legacy.bak")
                    if (backup.exists()) backup.delete()
                    runCatching { partFile.renameTo(backup) }
                    logger.log("DL", "Backed up incompatible legacy partial file ($trackPrefix) & restarting cleanly: $cleanKey")
                }
                0 to 0L
            }
        }

        // Bind tmpDir to current manifest fingerprint so stale .prep/.tmp/.fail files from prior playlists never contaminate retries
        val fpMarker = File(tmpDir, "tmp_fingerprint.txt")
        val savedTmpFp = runCatching { if (fpMarker.exists()) fpMarker.readText(Charsets.UTF_8).trim() else "" }.getOrDefault("")
        if (startIdx == 0 || savedTmpFp != manifest.fingerprint) {
            runCatching { tmpDir.deleteRecursively() }
            tmpDir.mkdirs()
            runCatching { fpMarker.writeText(manifest.fingerprint, Charsets.UTF_8) }
        } else {
            // Clean any leftover transient/legacy failure artifacts while preserving validated .prep files for the same manifest
            runCatching {
                tmpDir.listFiles()?.forEach { f ->
                    if (f.name.endsWith(".fail") || f.name.endsWith(".tmp") || f.name.endsWith(".dec") || f.name.endsWith(".align")) {
                        f.delete()
                    }
                }
            }
        }

        // Pre-seed committed & live progress in tracker for resumed segments
        val resumedDur = segments.take(startIdx).sumOf { it.durationSec }
        synchronized(tracker) {
            tracker.committedDurationSec[trackPrefix] = resumedDur
            tracker.committedSegments[trackPrefix] = startIdx
            tracker.committedBytes[trackPrefix] = initialBytes
            tracker.finishedSegments[trackPrefix] = startIdx
            tracker.finishedDurationSec[trackPrefix] = resumedDur
            tracker.finishedBytes[trackPrefix] = initialBytes
            tracker.liveBytesByTrack.getOrPut(trackPrefix) { AtomicLong(0L) }.set(initialBytes)
            tracker.liveBytesDownloaded.set(tracker.liveBytesByTrack.values.sumOf { it.get() })
        }

        val nextWriteIndex = AtomicInteger(startIdx)
        val nextFetchIndex = AtomicInteger(startIdx)
        val bytesWritten = AtomicLong(initialBytes)
        val trackLiveBytes = tracker.liveBytesByTrack.getOrPut(trackPrefix) { AtomicLong(initialBytes) }

        fun recordNetworkBytes(delta: Long) {
            tracker.speedMeter.recordBytes(delta)
            trackLiveBytes.addAndGet(delta)
            val liveTotal = tracker.liveBytesByTrack.values.sumOf { it.get() }
            tracker.liveBytesDownloaded.set(liveTotal)
            emitCommittedProgress(cleanKey, tracker, liveTotal, force = false, originatingGen = originatingGen)
        }

        val fatalError = AtomicReference<String?>(null)
        val abortFlag = AtomicInteger(0)
        val segmentFailures = ConcurrentHashMap<Int, String>()

        emitCommittedProgress(cleanKey, tracker, initialBytes, force = true, originatingGen = originatingGen)

        logger.log("DL", "Stream-Append START ($trackPrefix): $cleanKey — $startIdx/$totalSegs")

        // Launch bounded parallel segment fetchers with dynamic lookahead & parallel decrypt/TS-validation
        val usesLocalExtProxy = segments.firstOrNull { !it.isGap }?.url?.let { u ->
            runCatching { MediaUrlValidator.isLocalExtensionProxy(java.net.URI(u)) }.getOrDefault(false)
        } ?: false
        val speedTier = DownloadSpeedTier.fromWorkerCount(configuredWorkerCount)
        val desiredWorkers = speedTier.workersForTrack(
            isAudioTrack = manifest.isAudioTrack,
            usesLocalExtProxy = usesLocalExtProxy
        )
        val episodeNetSem = getEpisodeNetworkSemaphore(cleanKey, speedTier.workerValue)
        val workerCount = minOf(desiredWorkers, (totalSegs - startIdx).coerceAtLeast(1))
        val maxAheadChunks = maxOf(workerCount * 5, MIN_AHEAD_CHUNKS)
        val aheadSemaphore = Semaphore(maxAheadChunks)
        val segReadySignals = ConcurrentHashMap<Int, CompletableDeferred<Unit>>()
        fun signalSegment(segIdx: Int) {
            segReadySignals.computeIfAbsent(segIdx) { CompletableDeferred() }.complete(Unit)
        }
        val activeWorkerCount = AtomicInteger(workerCount)
        val workers = List(workerCount) {
            scope.async {
                try {
                while (isActive && abortFlag.get() == 0) {
                    val idx = nextFetchIndex.getAndIncrement()
                    if (idx >= totalSegs) break

                    aheadSemaphore.acquire()
                    if (!isActive || abortFlag.get() != 0) {
                        aheadSemaphore.release()
                        break
                    }

                    val seg = segments[idx]
                    if (seg.isGap) {
                        signalSegment(idx)
                        aheadSemaphore.release()
                        continue
                    }

                    val prepFile = File(tmpDir, "seg_$idx.prep")
                    if (prepFile.exists() && prepFile.length() > 0L) {
                        val existingPrepLen = prepFile.length()
                        trackLiveBytes.addAndGet(existingPrepLen)
                        tracker.liveBytesDownloaded.set(tracker.liveBytesByTrack.values.sumOf { it.get() })
                        trackTrackerStore.mutateIfCurrent(cleanKey, originatingGen) { t ->
                            t.finishedSegments[trackPrefix] = (t.finishedSegments[trackPrefix] ?: startIdx) + 1
                            t.finishedDurationSec[trackPrefix] = (t.finishedDurationSec[trackPrefix] ?: resumedDur) + seg.durationSec
                            t.finishedBytes[trackPrefix] = (t.finishedBytes[trackPrefix] ?: initialBytes) + existingPrepLen
                        }
                        signalSegment(idx)
                        continue
                    }

                    val tmpFile = File(tmpDir, "seg_$idx.tmp")
                    val attemptBytes = AtomicLong(0L)
                    val req = MediaHttpClient.HttpRequest(
                        url = seg.url,
                        headers = safeHeaders,
                        byteRangeStart = seg.byteRange?.start,
                        byteRangeEnd = seg.byteRange?.endInclusive,
                        isBinaryMedia = true,
                        allowLocalTest = allowLocalTestUrls,
                        callTimeoutMs = 90_000L,
                        onBytesRead = { delta ->
                            attemptBytes.addAndGet(delta)
                            recordNetworkBytes(delta)
                        }
                    )
                    val res = episodeNetSem.withPermit {
                        fetchToFileWithOptionalProxyFallback(req, tmpFile, MAX_SEGMENT_BYTES, maxRetries = 5)
                    }
                    if (res !is MediaHttpClient.FetchResult.Success) {
                        val discarded = attemptBytes.getAndSet(0L)
                        if (discarded > 0L) {
                            trackLiveBytes.updateAndGet { cur -> (cur - discarded).coerceAtLeast(initialBytes) }
                            tracker.liveBytesDownloaded.set(tracker.liveBytesByTrack.values.sumOf { it.get() })
                        }
                    }
                    when (res) {
                        is MediaHttpClient.FetchResult.Success -> {
                            val prepRes = prepareDecryptedTsSegment(
                                cleanKey = cleanKey,
                                dir = dir,
                                tmpDir = tmpDir,
                                keySuffix = keySuffix,
                                seg = seg,
                                srcFile = tmpFile,
                                destPrepFile = prepFile,
                                headers = safeHeaders
                            )
                            runCatching { tmpFile.delete() }
                            if (prepRes is SegmentWriteResult.Failed) {
                                runCatching { prepFile.delete() }
                                val discarded = attemptBytes.getAndSet(0L)
                                if (discarded > 0L) {
                                    trackLiveBytes.updateAndGet { cur -> (cur - discarded).coerceAtLeast(initialBytes) }
                                    tracker.liveBytesDownloaded.set(tracker.liveBytesByTrack.values.sumOf { it.get() })
                                }
                                segmentFailures[idx] = "Segment #$idx rejected: ${prepRes.reason}"
                                signalSegment(idx)
                                continue
                            }
                            val segPrepBytes = prepFile.length()
                            val attemptOvershoot = attemptBytes.getAndSet(0L) - segPrepBytes
                            if (attemptOvershoot > 0L) {
                                trackLiveBytes.updateAndGet { cur -> (cur - attemptOvershoot).coerceAtLeast(initialBytes) }
                                tracker.liveBytesDownloaded.set(tracker.liveBytesByTrack.values.sumOf { it.get() })
                            }
                            trackTrackerStore.mutateIfCurrent(cleanKey, originatingGen) { t ->
                                t.finishedSegments[trackPrefix] = (t.finishedSegments[trackPrefix] ?: startIdx) + 1
                                t.finishedDurationSec[trackPrefix] = (t.finishedDurationSec[trackPrefix] ?: resumedDur) + seg.durationSec
                                t.finishedBytes[trackPrefix] = (t.finishedBytes[trackPrefix] ?: initialBytes) + segPrepBytes
                            }
                            signalSegment(idx)
                            emitCommittedProgress(cleanKey, tracker, tracker.liveBytesDownloaded.get(), force = false, originatingGen = originatingGen)
                        }
                        is MediaHttpClient.FetchResult.HttpError -> {
                            runCatching { tmpFile.delete() }
                            val reason = if (res.statusCode == 403 || res.statusCode == 410) {
                                "Download link expired (HTTP ${res.statusCode}) — tap Retry from watch page"
                            } else {
                                "Segment #$idx failed (${res.message})"
                            }
                            segmentFailures[idx] = reason
                            signalSegment(idx)
                        }
                        is MediaHttpClient.FetchResult.ValidationError -> {
                            runCatching { tmpFile.delete() }
                            segmentFailures[idx] = "Segment #$idx invalid: ${res.reason}"
                            signalSegment(idx)
                        }
                        is MediaHttpClient.FetchResult.IoError -> {
                            runCatching { tmpFile.delete() }
                            segmentFailures[idx] = "Segment #$idx I/O error: ${res.message}"
                            signalSegment(idx)
                        }
                    }
                }
                } finally {
                    activeWorkerCount.decrementAndGet()
                    for (pending in startIdx until totalSegs) {
                        if (activeWorkerCount.get() <= 0) signalSegment(pending)
                    }
                }
            }
        }

        // Dedicated sequential writer: streams pre-decrypted, TS-aligned segments contiguously!
        val byteRangeLogFile = File(dir, "${trackPrefix}_byteranges.tsv")
        val byteRanges = ArrayList<Triple<Long, Long, Double>>()
        if (startIdx == 0) {
            runCatching { byteRangeLogFile.delete() }
        } else if (!manifest.isAudioTrack && byteRangeLogFile.exists()) {
            runCatching {
                val restored = ArrayList<Triple<Long, Long, Double>>(startIdx)
                byteRangeLogFile.forEachLine(Charsets.UTF_8) { ln ->
                    val parts = ln.split('\t')
                    if (parts.size == 4) {
                        val sIdx = parts[0].toIntOrNull()
                        val off = parts[1].toLongOrNull()
                        val len = parts[2].toLongOrNull()
                        val dur = parts[3].toDoubleOrNull()
                        if (sIdx != null && sIdx < startIdx && off != null && len != null && dur != null && off + len <= initialBytes) {
                            restored.add(Triple(off, len, dur))
                        }
                    }
                }
                if (restored.size == startIdx) {
                    byteRanges.addAll(restored)
                    byteRangeLogFile.writeText(
                        restored.mapIndexed { rIdx, (off, len, dur) -> "$rIdx\t$off\t$len\t$dur\n" }.joinToString(""),
                        Charsets.UTF_8
                    )
                } else {
                    byteRangeLogFile.delete()
                }
            }
        }
        val writerJob = scope.launch(writerDispatcher) {
            trackMutexFor(jobKey).withLock {
                if (!isActive || !isGenerationCurrent(cleanKey, originatingGen) || !dir.exists()) {
                    abortFlag.set(1)
                    return@withLock
                }
                var currentOffset = initialBytes
                var committedDur = resumedDur
                val brOut = if (!manifest.isAudioTrack && (startIdx == 0 || byteRanges.size == startIdx)) {
                    runCatching { FileOutputStream(byteRangeLogFile, startIdx > 0).bufferedWriter(Charsets.UTF_8) }.getOrNull()
                } else null
                try {
                val fos = FileOutputStream(partFile, /* append = */ startIdx > 0)
                BufferedOutputStream(fos, 256 * 1024).use { out ->
                    var idx = startIdx
                    var lastWriteMs = System.currentTimeMillis()
                    var lastStallEmitMs = 0L
                    try {
                    while (idx < totalSegs && isActive) {
                        val seg = segments[idx]
                        if (seg.isGap) {
                            idx++
                            nextWriteIndex.set(idx)
                            continue
                        }

                        val prepFile = File(tmpDir, "seg_$idx.prep")
                        val failReason = segmentFailures[idx]
                        if (!prepFile.exists() && failReason == null) {
                            if (activeWorkerCount.get() <= 0 && !prepFile.exists() && segmentFailures[idx] == null) {
                                fatalError.set("Segment #$idx worker exited unexpectedly")
                                abortFlag.set(1)
                                out.flush()
                                runCatching { fos.fd.sync() }
                                persistContiguousCheckpoint(
                                    cleanKey, trackPrefix, idx - 1, currentOffset, manifest.fingerprint, totalSegs, manifest.isAudioTrack, isComplete = false, originatingGen = originatingGen
                                )
                                break
                            }
                            val nowWaitMs = System.currentTimeMillis()
                            if (nowWaitMs - lastStallEmitMs >= 500L) {
                                lastStallEmitMs = nowWaitMs
                                emitCommittedProgress(cleanKey, tracker, currentOffset, force = false, originatingGen = originatingGen)
                            }
                            val sig = segReadySignals.computeIfAbsent(idx) { CompletableDeferred() }
                            withTimeoutOrNull(500L) { sig.await() }
                            continue
                        }
                        segReadySignals.remove(idx)
                        if (failReason != null) {
                            aheadSemaphore.release()
                            fatalError.set(failReason)
                            abortFlag.set(1)
                            // Flush & persist exact last contiguous committed segment (idx - 1)!
                            out.flush()
                            runCatching { fos.fd.sync() }
                            persistContiguousCheckpoint(
                                cleanKey, trackPrefix, idx - 1, currentOffset, manifest.fingerprint, totalSegs, manifest.isAudioTrack, isComplete = false, originatingGen = originatingGen
                            )
                            break
                        }

                        if (!isGenerationCurrent(cleanKey, originatingGen)) {
                            abortFlag.set(1)
                            break
                        }
                        val writeRes = appendPreparedTsSegment(prepFile, out)
                        runCatching { prepFile.delete() }
                        aheadSemaphore.release()

                        when (writeRes) {
                            is SegmentWriteResult.Written -> {
                                val segDur = seg.durationSec.coerceIn(0.5, 60.0)
                                byteRanges.add(Triple(currentOffset, writeRes.bytes, segDur))
                                runCatching { brOut?.write("$idx\t$currentOffset\t${writeRes.bytes}\t$segDur\n") }
                                currentOffset += writeRes.bytes
                                bytesWritten.set(currentOffset)
                                committedDur += segDur
                                idx++
                                nextWriteIndex.set(idx)
                                lastWriteMs = System.currentTimeMillis()

                                if (!trackTrackerStore.mutateIfCurrent(cleanKey, originatingGen) { t ->
                                    t.committedDurationSec[trackPrefix] = committedDur
                                    t.committedSegments[trackPrefix] = idx
                                    t.committedBytes[trackPrefix] = currentOffset
                                }) {
                                    abortFlag.set(1)
                                    break
                                }
                                emitCommittedProgress(cleanKey, tracker, currentOffset, force = false, originatingGen = originatingGen)

                                if (idx % 5 == 0 || idx == totalSegs) {
                                    out.flush()
                                    persistContiguousCheckpoint(
                                        cleanKey, trackPrefix, idx - 1, currentOffset, manifest.fingerprint, totalSegs, manifest.isAudioTrack, isComplete = false, originatingGen = originatingGen
                                    )
                                }
                            }
                            is SegmentWriteResult.Failed -> {
                                fatalError.set("Segment #$idx rejected: ${writeRes.reason}")
                                abortFlag.set(1)
                                out.flush()
                                runCatching { fos.fd.sync() }
                                persistContiguousCheckpoint(
                                    cleanKey, trackPrefix, idx - 1, currentOffset, manifest.fingerprint, totalSegs, manifest.isAudioTrack, isComplete = false, originatingGen = originatingGen
                                )
                                break
                            }
                        }
                    }
                    out.flush()
                    runCatching { fos.fd.sync() }
                    if (idx > startIdx && !isGenerationCurrent(cleanKey, originatingGen)) {
                        persistContiguousCheckpoint(
                            cleanKey, trackPrefix, idx - 1, currentOffset, manifest.fingerprint, totalSegs, manifest.isAudioTrack, isComplete = false, originatingGen = originatingGen, allowPausedCommit = true
                        )
                    }
                    } catch (ce: CancellationException) {
                        abortFlag.set(1)
                        if (idx > startIdx) {
                            runCatching {
                                out.flush()
                                fos.fd.sync()
                            }
                            persistContiguousCheckpoint(
                                cleanKey, trackPrefix, idx - 1, currentOffset, manifest.fingerprint, totalSegs, manifest.isAudioTrack, isComplete = false, originatingGen = originatingGen, allowPausedCommit = true
                            )
                        }
                        throw ce
                    }
                }
                } catch (ce: CancellationException) {
                    abortFlag.set(1)
                    throw ce
                } catch (ioe: java.io.IOException) {
                    abortFlag.set(1)
                    if (isActive && isGenerationCurrent(cleanKey, originatingGen) && dir.exists()) {
                        fatalError.set("I/O error writing $trackPrefix: ${ioe.message}")
                    }
                } finally {
                    runCatching { brOut?.flush(); brOut?.close() }
                }
            }
        }

        try {
            writerJob.join()
            if (abortFlag.get() != 0) {
                workers.forEach { it.cancel() }
            }
            runCatching { workers.awaitAll() }
        } finally {
            if (!currentCoroutineContext().isActive || !isGenerationCurrent(cleanKey, originatingGen)) {
                abortFlag.set(1)
                writerJob.cancel()
                workers.forEach { it.cancel() }
            }
        }

        if (!currentCoroutineContext().isActive || !isGenerationCurrent(cleanKey, originatingGen)) return

        val err = fatalError.get()
        if (err != null) {
            // Retain ahead-of-order seg_*.ready files in tmpDir for fast retry reuse!
            logger.log("DL", "Track paused/failed at contiguous checkpoint ($trackPrefix): $cleanKey — $err", isError = true)
            markNotDownloading(cleanKey, originatingGen)
            emitTrackFailure(cleanKey, manifest, err, originatingGen)
            return
        }

        // All required segments verified & committed (failedCount == 0)!
        if (partFile.exists() && partFile.length() > 0L) {
            val tmpFinal = File(dir, "$trackPrefix.ts")
            val committedGen = AtomicEpisodeFileCommitter.commitAtomically(
                tracker = generationTracker,
                episodeKey = cleanKey,
                originatingGen = originatingGen,
                tempFile = partFile,
                finalFile = tmpFinal,
                deleteTempOnReject = false
            ) {
                runCatching { tmpDir.deleteRecursively() }
                if (!manifest.isAudioTrack && byteRanges.isNotEmpty()) {
                    writeByteRangeIndex(dir, tmpFinal, byteRanges)
                }
                runCatching { byteRangeLogFile.delete() }
                val finalTrackBytes = tmpFinal.length().coerceAtLeast(bytesWritten.get())
                persistContiguousCheckpoint(
                    cleanKey, trackPrefix, totalSegs - 1, finalTrackBytes, manifest.fingerprint, totalSegs, manifest.isAudioTrack, isComplete = true, originatingGen = originatingGen
                )
                synchronized(tracker) {
                    tracker.completedTracks.add(trackPrefix)
                    tracker.committedDurationSec[trackPrefix] = manifest.totalDurationSec
                    tracker.committedSegments[trackPrefix] = totalSegs
                }
            }
            if (committedGen == null) {
                if (!isGenerationCurrent(cleanKey, originatingGen)) return
                emitTrackFailure(cleanKey, manifest, "Atomic move failed finalizing $trackPrefix.ts", originatingGen)
                return
            }
            logger.log("DL", "Stream-Append COMPLETE ($trackPrefix): $cleanKey (${tmpFinal.length() / (1024 * 1024)} MB)")
            maybeFinalizeEpisode(cleanKey, dir, trackPrefix, tracker, originatingGen)
        } else {
            emitTrackFailure(cleanKey, manifest, "Output file missing after completion", originatingGen)
        }
    }

    /**
     * Phase 4 (Gated) fMP4 track download: validates deduplicated init maps & fragments via `IsoBmffValidator`,
     * writes local decrypted `video_fmp4.m3u8` (+ `master_fmp4.m3u8` if separate audio exists).
     */
    private suspend fun runFmp4TrackDownload(
        cleanKey: String,
        dir: File,
        tmpDir: File,
        trackPrefix: String,
        keySuffix: String,
        manifest: NormalizedTrackManifest,
        safeHeaders: Map<String, String>,
        tracker: ExpectedTrackTracker,
        originatingGen: Long = 0L
    ) {
        val segments = manifest.segments
        val totalSegs = segments.size
        val localSegs = ArrayList<Fmp4TrackAssembler.LocalFmp4Segment>(segments.size)
        val initCacheLock = Mutex()
        val speedTier = DownloadSpeedTier.fromWorkerCount(configuredWorkerCount)
        val desiredWorkers = speedTier.workersForTrack(isAudioTrack = manifest.isAudioTrack, usesLocalExtProxy = false)
        val episodeNetSem = getEpisodeNetworkSemaphore(cleanKey, speedTier.workerValue)
        val workerCount = minOf(desiredWorkers, totalSegs.coerceAtLeast(1))
        val initFilesBySeg = arrayOfNulls<File>(totalSegs)
        val fragFilesBySeg = arrayOfNulls<File>(totalSegs)
        val segmentFailures = ConcurrentHashMap<Int, String>()
        val abortFlag = AtomicInteger(0)
        val nextFetchIdx = AtomicInteger(0)

        fun recordFmp4NetworkBytes(delta: Long) {
            tracker.speedMeter.recordBytes(delta)
        }

        val completedFragCount = AtomicInteger(0)
        val totalBytesCounter = AtomicLong(0L)
        val workers = List(workerCount) {
            scope.async {
                while (isActive && abortFlag.get() == 0 && isGenerationCurrent(cleanKey, originatingGen)) {
                    val idx = nextFetchIdx.getAndIncrement()
                    if (idx >= totalSegs) break
                    val seg = segments[idx]
                    if (seg.isGap) continue

                    // 1. Download & validate deduplicated #EXT-X-MAP init section if present
                    val initFile: File? = seg.initMap?.let { mapSpec ->
                        initCacheLock.withLock {
                            val targetInit = Fmp4TrackAssembler.initFileFor(dir, mapSpec)
                            if (!targetInit.exists() || targetInit.length() < 8L) {
                                val tmpInit = File(tmpDir, "init_${mapSpec.cacheIdentity()}.tmp")
                                val req = MediaHttpClient.HttpRequest(
                                    url = mapSpec.uri,
                                    headers = safeHeaders,
                                    byteRangeStart = mapSpec.byteRange?.start,
                                    byteRangeEnd = mapSpec.byteRange?.endInclusive,
                                    isBinaryMedia = true,
                                    allowLocalTest = allowLocalTestUrls,
                                    callTimeoutMs = 90_000L,
                                    onBytesRead = { delta -> recordFmp4NetworkBytes(delta) }
                                )
                                val fetchRes = fetchToFileWithOptionalProxyFallback(req, tmpInit, MAX_SEGMENT_BYTES, maxRetries = 5)
                                if (fetchRes !is MediaHttpClient.FetchResult.Success) {
                                    runCatching { tmpInit.delete() }
                                    segmentFailures[idx] = "Failed to fetch fMP4 init map: $fetchRes"
                                    abortFlag.set(1)
                                    return@withLock null
                                }
                                val decInit = decryptIfNeeded(cleanKey, dir, tmpDir, keySuffix, mapSpec.encryption, seg.mediaSequence, tmpInit, safeHeaders)
                                    .getOrElse {
                                        runCatching { tmpInit.delete() }
                                        segmentFailures[idx] = "Failed to decrypt fMP4 init map: ${it.message}"
                                        abortFlag.set(1)
                                        return@withLock null
                                    }
                                val vRes = IsoBmffValidator.validateInitSection(decInit)
                                if (vRes !is IsoBmffValidator.ValidationResult.Valid) {
                                    runCatching { decInit.delete(); tmpInit.delete() }
                                    segmentFailures[idx] = "Invalid fMP4 init map: ${(vRes as IsoBmffValidator.ValidationResult.Invalid).reason}"
                                    abortFlag.set(1)
                                    return@withLock null
                                }
                                if (!decInit.renameTo(targetInit)) {
                                    decInit.copyTo(targetInit, overwrite = true)
                                    decInit.delete()
                                }
                                if (tmpInit != decInit) runCatching { tmpInit.delete() }
                            }
                            targetInit
                        }
                    }
                    if (abortFlag.get() != 0 || segmentFailures.containsKey(idx)) break
                    initFilesBySeg[idx] = initFile

                    // 2. Download, decrypt & validate media fragment
                    val fragDest = Fmp4TrackAssembler.fragmentFileFor(dir, trackPrefix, idx)
                    if (!fragDest.exists() || fragDest.length() < 8L) {
                        val tmpFrag = File(tmpDir, "frag_$idx.tmp")
                        val req = MediaHttpClient.HttpRequest(
                            url = seg.url,
                            headers = safeHeaders,
                            byteRangeStart = seg.byteRange?.start,
                            byteRangeEnd = seg.byteRange?.endInclusive,
                            isBinaryMedia = true,
                            allowLocalTest = allowLocalTestUrls,
                            callTimeoutMs = 90_000L,
                            onBytesRead = { delta -> recordFmp4NetworkBytes(delta) }
                        )
                        val fetchRes = episodeNetSem.withPermit {
                            fetchToFileWithOptionalProxyFallback(req, tmpFrag, MAX_SEGMENT_BYTES, maxRetries = 5)
                        }
                        if (fetchRes !is MediaHttpClient.FetchResult.Success) {
                            runCatching { tmpFrag.delete() }
                            segmentFailures[idx] = "fMP4 fragment #$idx fetch failed: $fetchRes"
                            abortFlag.set(1)
                            break
                        }
                        val decFrag = decryptIfNeeded(cleanKey, dir, tmpDir, keySuffix, seg.encryption, seg.mediaSequence, tmpFrag, safeHeaders)
                            .getOrElse {
                                runCatching { tmpFrag.delete() }
                                segmentFailures[idx] = "fMP4 fragment #$idx decrypt failed: ${it.message}"
                                abortFlag.set(1)
                                break
                            }
                        val vRes = IsoBmffValidator.validateMediaFragment(decFrag)
                        if (vRes !is IsoBmffValidator.ValidationResult.Valid) {
                            runCatching { decFrag.delete(); tmpFrag.delete() }
                            segmentFailures[idx] = "Invalid fMP4 fragment #$idx: ${(vRes as IsoBmffValidator.ValidationResult.Invalid).reason}"
                            abortFlag.set(1)
                            break
                        }
                        if (!decFrag.renameTo(fragDest)) {
                            decFrag.copyTo(fragDest, overwrite = true)
                            decFrag.delete()
                        }
                        if (tmpFrag != decFrag) runCatching { tmpFrag.delete() }
                    }
                    fragFilesBySeg[idx] = fragDest
                    val totalNow = totalBytesCounter.addAndGet(fragDest.length())
                    val doneNow = completedFragCount.incrementAndGet()
                    trackTrackerStore.mutateIfCurrent(cleanKey, originatingGen) { t ->
                        t.committedDurationSec[trackPrefix] = (t.committedDurationSec[trackPrefix] ?: 0.0) + seg.durationSec
                        t.committedSegments[trackPrefix] = doneNow
                        t.committedBytes[trackPrefix] = totalNow
                    }
                    emitCommittedProgress(cleanKey, tracker, totalNow, force = false, originatingGen = originatingGen)
                }
            }
        }
        try {
            workers.awaitAll()
        } catch (ce: CancellationException) {
            abortFlag.set(1)
            workers.forEach { it.cancel() }
            throw ce
        }
        if (!currentCoroutineContext().isActive || !isGenerationCurrent(cleanKey, originatingGen)) return

        val firstErr = segmentFailures.entries.minByOrNull { it.key }?.value
        if (firstErr != null) {
            emitTrackFailure(cleanKey, manifest, firstErr, originatingGen)
            return
        }

        var committedDur = 0.0
        for ((idx, seg) in segments.withIndex()) {
            if (seg.isGap) continue
            val fragDest = fragFilesBySeg[idx] ?: Fmp4TrackAssembler.fragmentFileFor(dir, trackPrefix, idx)
            committedDur += seg.durationSec
            localSegs.add(
                Fmp4TrackAssembler.LocalFmp4Segment(
                    index = idx,
                    file = fragDest,
                    durationSec = seg.durationSec,
                    initMapFile = initFilesBySeg[idx],
                    isDiscontinuity = seg.isDiscontinuity
                )
            )
        }
        val totalBytesAcc = totalBytesCounter.get()

        val finalized = generationTracker.withCurrentGeneration(cleanKey, originatingGen) {
            val localPl = File(dir, "${trackPrefix}_fmp4.m3u8")
            Fmp4TrackAssembler.writeLocalMediaPlaylist(
                destFile = localPl,
                mediaSequenceStart = manifest.mediaSequenceStart,
                discontinuitySequenceStart = manifest.discontinuitySequenceStart,
                segments = localSegs
            )
            val vidPl = File(dir, "video_fmp4.m3u8")
            val audPl = File(dir, "audio_fmp4.m3u8")
            if (vidPl.exists() && audPl.exists()) {
                Fmp4TrackAssembler.writeLocalMasterPlaylist(File(dir, "master_fmp4.m3u8"), vidPl, audPl)
            }
            runCatching { tmpDir.deleteRecursively() }
            val trackBytes = totalBytesAcc.coerceAtLeast(localPl.length())
            persistContiguousCheckpoint(
                cleanKey, trackPrefix, segments.size - 1, trackBytes, manifest.fingerprint, segments.size, manifest.isAudioTrack, isComplete = true, originatingGen = originatingGen
            )
            synchronized(tracker) {
                tracker.completedTracks.add(trackPrefix)
                tracker.committedDurationSec[trackPrefix] = committedDur
                tracker.committedSegments[trackPrefix] = totalSegs
            }
            true
        } ?: false
        if (!finalized) return
        // fMP4 bypasses MkvPacker; complete directly once all expected tracks finish
        val allDone = synchronized(tracker) { tracker.completedTracks.containsAll(tracker.expectedTracks) }
        if (allDone && !isAnyTrackRunning(cleanKey, excludePrefix = trackPrefix)) {
            markCompleted(cleanKey, originatingGen)
        }
    }

    /**
     * Runs inside parallel download workers: decrypts AES-128 (if encrypted), validates MPEG-TS sync,
     * strips any disguised leading header bytes, and atomically publishes `destPrepFile` (`seg_$idx.prep`)
     * so the dedicated writer only performs fast sequential copies.
     */
    private suspend fun prepareDecryptedTsSegment(
        cleanKey: String,
        dir: File,
        tmpDir: File,
        keySuffix: String,
        seg: NormalizedSegment,
        srcFile: File,
        destPrepFile: File,
        headers: Map<String, String>
    ): SegmentWriteResult {
        if (!srcFile.exists() || srcFile.length() <= 0L) {
            return SegmentWriteResult.Failed("Empty or missing segment file")
        }

        val effectiveEnc: TrackEncryptionState = when (val e = seg.encryption) {
            is TrackEncryptionState.Unknown -> {
                val cachedKey = memAesKeysByTrack["$cleanKey|$keySuffix"]
                    ?: File(dir, "key_$keySuffix.bin").takeIf { it.exists() && it.length() == 16L }?.readBytes()
                if (cachedKey != null) {
                    val savedIv = File(dir, "iv_$keySuffix.txt").takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim().orEmpty()
                    TrackEncryptionState.ConfirmedAes128(keyUri = "__CACHED__", explicitIvHex = savedIv)
                } else {
                    TrackEncryptionState.Unknown
                }
            }
            else -> e
        }

        // Fast in-memory path for normal HLS segments (<= 8 MB) — eliminates .dec and .align flash writes!
        if (effectiveEnc is TrackEncryptionState.ConfirmedAes128 && srcFile.length() <= 8L * 1024L * 1024L) {
            val keyBytes = resolveExactKey16(cleanKey, dir, keySuffix, effectiveEnc.keyUri, headers)
                .getOrElse { return SegmentWriteResult.Failed("Required AES-128 key unavailable: ${it.message}") }
            val ivBytes = if (effectiveEnc.explicitIvHex.isNotBlank()) {
                Aes128StreamDecryptor.parseExplicitIvHex(effectiveEnc.explicitIvHex)
                    .getOrElse { return SegmentWriteResult.Failed("Malformed explicit IV: ${it.message}") }
            } else {
                Aes128StreamDecryptor.buildSequenceIv(seg.mediaSequence)
            }
            val plainBytes = Aes128StreamDecryptor.decryptFileToBytes(srcFile, keyBytes, ivBytes)
                .getOrElse { return SegmentWriteResult.Failed(it.message ?: "AES-128 decryption failed") }
            val memCheck = MpegTsValidator.validateBytes(plainBytes, plainBytes.size)
            if (memCheck !is MpegTsValidator.ValidationResult.Valid) {
                return SegmentWriteResult.Failed((memCheck as MpegTsValidator.ValidationResult.Invalid).reason)
            }
            val startOff = memCheck.syncOffset
            val outLen = plainBytes.size - startOff
            if (outLen <= 0) return SegmentWriteResult.Failed("0 bytes after TS validation")
            val stagingFile = File(tmpDir, "${destPrepFile.name}.staging")
            runCatching {
                FileOutputStream(stagingFile).use { fos ->
                    fos.write(plainBytes, startOff, outLen)
                }
                if (destPrepFile.exists()) destPrepFile.delete()
                if (!stagingFile.renameTo(destPrepFile)) {
                    throw java.io.IOException("Atomic rename to .prep failed")
                }
            }.onFailure {
                runCatching { stagingFile.delete() }
                runCatching { destPrepFile.delete() }
                return SegmentWriteResult.Failed("Failed to stage segment: ${it.message}")
            }
            return SegmentWriteResult.Written(outLen.toLong())
        }

        val readyToValidate = decryptIfNeeded(cleanKey, dir, tmpDir, keySuffix, effectiveEnc, seg.mediaSequence, srcFile, headers)
            .getOrElse { return SegmentWriteResult.Failed(it.message ?: "AES-128 decryption failed") }

        val tsCheck = MpegTsValidator.validateFile(readyToValidate)
        if (tsCheck !is MpegTsValidator.ValidationResult.Valid) {
            if (readyToValidate != srcFile) runCatching { readyToValidate.delete() }
            return SegmentWriteResult.Failed((tsCheck as MpegTsValidator.ValidationResult.Invalid).reason)
        }

        if (tsCheck.syncOffset == 0) {
            // Fast path: zero extra copy — rename validated file straight to .prep!
            val len = readyToValidate.length()
            if (len <= 0L) {
                if (readyToValidate != srcFile) runCatching { readyToValidate.delete() }
                return SegmentWriteResult.Failed("0 bytes in validated TS segment")
            }
            if (!readyToValidate.renameTo(destPrepFile)) {
                runCatching {
                    readyToValidate.copyTo(destPrepFile, overwrite = true)
                    if (readyToValidate != srcFile) readyToValidate.delete()
                }.onFailure {
                    if (readyToValidate != srcFile) runCatching { readyToValidate.delete() }
                    return SegmentWriteResult.Failed("Failed to stage segment: ${it.message}")
                }
            }
            return SegmentWriteResult.Written(len)
        }

        // Disguised leading bytes: strip syncOffset bytes into staging file then atomic rename
        val alignedTmp = File(tmpDir, "${destPrepFile.name}.align")
        var written = 0L
        try {
            FileInputStream(readyToValidate).use { fis ->
                var rem = tsCheck.syncOffset.toLong()
                while (rem > 0L) {
                    val s = fis.skip(rem)
                    if (s <= 0L) break
                    rem -= s
                }
                BufferedOutputStream(FileOutputStream(alignedTmp), 64 * 1024).use { aOut ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = fis.read(buf)
                        if (n <= 0) break
                        aOut.write(buf, 0, n)
                        written += n
                    }
                }
            }
        } finally {
            if (readyToValidate != srcFile) runCatching { readyToValidate.delete() }
        }
        if (written <= 0L) {
            runCatching { alignedTmp.delete() }
            return SegmentWriteResult.Failed("0 bytes written after TS sync alignment")
        }
        if (!alignedTmp.renameTo(destPrepFile)) {
            runCatching {
                alignedTmp.copyTo(destPrepFile, overwrite = true)
                alignedTmp.delete()
            }.onFailure {
                runCatching { alignedTmp.delete() }
                return SegmentWriteResult.Failed("Failed to commit aligned segment: ${it.message}")
            }
        }
        return SegmentWriteResult.Written(written)
    }

    private fun appendPreparedTsSegment(
        prepFile: File,
        out: BufferedOutputStream
    ): SegmentWriteResult {
        if (!prepFile.exists() || prepFile.length() <= 0L) {
            return SegmentWriteResult.Failed("Empty or missing prepared segment file")
        }
        var written = 0L
        FileInputStream(prepFile).use { fis ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                written += n
            }
        }
        return if (written > 0L) {
            SegmentWriteResult.Written(written)
        } else {
            SegmentWriteResult.Failed("0 bytes appended from prepared TS segment")
        }
    }

    private suspend fun decryptIfNeeded(
        cleanKey: String,
        dir: File,
        tmpDir: File,
        keySuffix: String,
        enc: TrackEncryptionState,
        mediaSequence: Long,
        srcFile: File,
        headers: Map<String, String>
    ): Result<File> {
        return when (enc) {
            TrackEncryptionState.ConfirmedPlaintext, TrackEncryptionState.Unknown -> Result.success(srcFile)
            is TrackEncryptionState.Unsupported -> Result.failure(IllegalStateException("Unsupported encryption: ${enc.method}"))
            is TrackEncryptionState.MissingKey -> Result.failure(IllegalStateException("Missing AES-128 key: ${enc.reason}"))
            is TrackEncryptionState.ConfirmedAes128 -> {
                val keyBytes = resolveExactKey16(cleanKey, dir, keySuffix, enc.keyUri, headers)
                    .getOrElse { return Result.failure(IllegalStateException("Required AES-128 key unavailable: ${it.message}")) }
                val ivBytes = if (enc.explicitIvHex.isNotBlank()) {
                    Aes128StreamDecryptor.parseExplicitIvHex(enc.explicitIvHex)
                        .getOrElse { return Result.failure(IllegalArgumentException("Malformed explicit IV: ${it.message}")) }
                } else {
                    Aes128StreamDecryptor.buildSequenceIv(mediaSequence)
                }
                val decFile = File(tmpDir, "${srcFile.name}.dec")
                val decRes = Aes128StreamDecryptor.decryptFile(srcFile, decFile, keyBytes, ivBytes)
                decRes.fold(
                    onSuccess = { Result.success(decFile) },
                    onFailure = {
                        runCatching { decFile.delete() }
                        Result.failure(it)
                    }
                )
            }
        }
    }

    private suspend fun resolveExactKey16(
        cleanKey: String,
        dir: File,
        keySuffix: String,
        keyUri: String,
        headers: Map<String, String>
    ): Result<ByteArray> {
        if (keyUri == "__CACHED__") {
            val cached = memAesKeysByTrack["$cleanKey|$keySuffix"]
                ?: File(dir, "key_$keySuffix.bin").takeIf { it.exists() && it.length() == 16L }?.readBytes()
            return if (cached != null && cached.size == 16) Result.success(cached)
            else Result.failure(IllegalStateException("Cached 16-byte key missing"))
        }
        val uriCacheKey = "$cleanKey|$keyUri"
        memAesKeysByUri[uriCacheKey]?.let { if (it.size == 16) return Result.success(it) }
        val keyDiskFile = File(File(dir, "keys").apply { mkdirs() }, "k_${hashKey(keyUri).take(16)}.bin")
        if (keyDiskFile.exists() && keyDiskFile.length() == 16L) {
            val bytes = keyDiskFile.readBytes()
            memAesKeysByUri[uriCacheKey] = bytes
            return Result.success(bytes)
        }
        val fetched = LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
            url = keyUri,
            headers = headers,
            allowLocalTest = allowLocalTestUrls,
            maxRetries = 2,
            proxyEnabled = localProxyFallbackEnabled || forceLocalProxyDebug,
            proxy = localProxyFallback,
            forceProxy = forceLocalProxyDebug,
            onFallbackAttempt = { reason -> logger.log("DL", "Loopback proxy fallback attempted ($reason) for AES-128 key ${keyUri.take(75)}") },
            onFallbackUsed = { logger.log("DL", "Loopback proxy fallback recovered AES-128 key for ${keyUri.take(75)}") },
            onFallbackFailed = { err -> logger.log("DL", "Loopback proxy fallback failed ($err) for AES-128 key ${keyUri.take(75)}", isError = true) }
        )
        fetched.onSuccess { bytes ->
            memAesKeysByUri[uriCacheKey] = bytes
            runCatching { keyDiskFile.writeBytes(bytes) }
        }
        return fetched
    }

    private fun maybeFinalizeEpisode(
        cleanKey: String,
        dir: File,
        finishedTrackPrefix: String,
        tracker: ExpectedTrackTracker,
        originatingGen: Long = 0L
    ) {
        val allExpectedDone = synchronized(tracker) {
            tracker.completedTracks.containsAll(tracker.expectedTracks)
        }
        if (allExpectedDone && !isAnyTrackRunning(cleanKey, excludePrefix = finishedTrackPrefix)) {
            scope.launch {
                delay(150L)
                if (!isGenerationCurrent(cleanKey, originatingGen)) return@launch
                if (!isAnyTrackRunning(cleanKey)) {
                    onEpisodeReadyForMkvPack?.invoke(cleanKey, dir, originatingGen)
                }
            }
        } else {
            // Keep progress clamped <= 99% while sibling track (e.g., audio) is still expected/running
            emitCommittedProgress(cleanKey, tracker, computeEpisodeDirBytes(dir), force = true, originatingGen = originatingGen)
        }
    }

    private fun emitCommittedProgress(
        episodeKey: String,
        tracker: ExpectedTrackTracker,
        currentBytes: Long,
        force: Boolean,
        originatingGen: Long = 0L
    ) {
        val nowMs = System.currentTimeMillis()
        val lastMs = lastProgressEmitMs[episodeKey] ?: 0L
        if (!force && (nowMs - lastMs) < 250L) return
        lastProgressEmitMs[episodeKey] = nowMs

        val rawRatio: Float
        val doneSegs: Int
        val totSegs: Int
        val aggBytes: Long
        val allExpectedComplete: Boolean
        val estTotalBytes: Long
        synchronized(tracker) {
            val totalDur = tracker.expectedTracks.sumOf { t ->
                tracker.totalDurationSec[t] ?: (tracker.totalDurationSec["video"] ?: 0.0)
            }
            val doneDur = tracker.expectedTracks.sumOf { t ->
                maxOf(tracker.committedDurationSec[t] ?: 0.0, tracker.finishedDurationSec[t] ?: 0.0)
            }
            totSegs = tracker.totalSegments.values.sum().coerceAtLeast(1)
            doneSegs = tracker.expectedTracks.sumOf { t ->
                maxOf(tracker.committedSegments[t] ?: 0, tracker.finishedSegments[t] ?: 0)
            }.coerceIn(0, totSegs)
            aggBytes = maxOf(currentBytes, tracker.liveBytesByTrack.values.sumOf { it.get() }, tracker.liveBytesDownloaded.get(), tracker.committedBytes.values.sum())
            allExpectedComplete = tracker.completedTracks.containsAll(tracker.expectedTracks)
            rawRatio = if (totalDur > 0.0) {
                (doneDur / totalDur).toFloat().coerceIn(0f, 1f)
            } else {
                (doneSegs.toFloat() / totSegs.toFloat()).coerceIn(0f, 1f)
            }

            // Per-track duration-weighted bitrate total estimate for live HLS progress + ETA
            var projectedSum = 0L
            var hasProjectedTrack = false
            for (t in tracker.expectedTracks) {
                val tFinSegs = maxOf(tracker.committedSegments[t] ?: 0, tracker.finishedSegments[t] ?: 0)
                val tFinBytes = maxOf(tracker.committedBytes[t] ?: 0L, tracker.finishedBytes[t] ?: 0L)
                val tFinDur = maxOf(tracker.committedDurationSec[t] ?: 0.0, tracker.finishedDurationSec[t] ?: 0.0)
                val tTotDur = tracker.totalDurationSec[t] ?: 0.0
                if (tFinSegs >= 2 && tFinDur > 1.0 && tTotDur > 0.0 && tFinBytes > 0L) {
                    projectedSum += ((tFinBytes.toDouble() / tFinDur) * tTotDur).toLong()
                    hasProjectedTrack = true
                } else {
                    projectedSum += tFinBytes
                }
            }
            estTotalBytes = when {
                allExpectedComplete && aggBytes > 0L -> aggBytes
                hasProjectedTrack -> maxOf(projectedSum, aggBytes)
                else -> 0L
            }
        }

        // Hard invariant: NEVER report 100% while any expected track is incomplete or unregistered,
        // and NEVER let the progress bar jump backwards when a second track registers mid-download!
        val ceiling = (videoStageCeilingProvider?.invoke(episodeKey) ?: 0.92f).coerceIn(0.70f, 0.96f)
        val rawClamped = if (allExpectedComplete) rawRatio else rawRatio.coerceAtMost(0.99f)
        val candidateRatio = (rawClamped * ceiling).coerceIn(0f, ceiling)
        val clampedRatio = synchronized(tracker) {
            val nextProg = maxOf(tracker.maxEmittedProgress, candidateRatio).coerceIn(0f, ceiling)
            tracker.maxEmittedProgress = nextProg
            nextProg
        }
        val liveSpeed = tracker.speedMeter.currentSpeedBps()
        val computedEtaSecs = if (estTotalBytes > aggBytes && liveSpeed > 4_096L) {
            (estTotalBytes - aggBytes) / liveSpeed
        } else {
            -1L
        }

        val emitted = generationTracker.withCurrentGeneration(episodeKey, originatingGen) {
            val meta = episodesByKey[episodeKey]
            if (meta != null) {
                episodesByKey[episodeKey] = meta.copy(
                    downloadedSegments = doneSegs.coerceAtMost(maxOf(meta.totalSegments, totSegs)),
                    totalBytes = maxOf(meta.totalBytes, aggBytes),
                    isDownloading = true
                )
            }
            publishProgressState(
                DownloadProgressState(
                    episodeKey = episodeKey,
                    slug = meta?.slug.orEmpty(),
                    title = meta?.title.orEmpty(),
                    ep = meta?.ep.orEmpty().ifBlank { "1" },
                    lang = meta?.lang.orEmpty().ifBlank { "sub" },
                    server = meta?.server.orEmpty().ifBlank { "HD-1" },
                    watchUrl = meta?.watchUrl.orEmpty(),
                    posterUrl = meta?.posterUrl.orEmpty(),
                    status = DownloadStatus.DOWNLOADING,
                    progress = clampedRatio,
                    stageLabel = "Downloading video…",
                    fetchedSegments = doneSegs,
                    totalSegments = totSegs,
                    downloadedBytes = aggBytes,
                    totalBytes = estTotalBytes,
                    speedBytesPerSec = liveSpeed,
                    etaSeconds = computedEtaSecs,
                    updatedAtMs = nowMs
                )
            )
            true
        } ?: return
        if (!emitted) return
        if (force) publishEpisodesSnapshot()
        onEpisodeProgressChanged?.invoke(episodeKey, clampedRatio)
    }

    private fun emitTrackFailure(episodeKey: String, manifest: NormalizedTrackManifest, reason: String, originatingGen: Long) {
        val clean = episodeKey.trim()
        var jobsToCancel: List<Job> = emptyList()
        val failedGen = generationTracker.withCurrentGeneration(clean, originatingGen) { effectiveGen ->
            jobsToCancel = detachJobsForGenerationLocked(clean, effectiveGen)
            val m = episodesByKey[clean]
            if (m != null && m.isDownloading) {
                val updated = m.copy(isDownloading = false)
                episodesByKey[clean] = updated
                saveEpisodeMetaLocked(clean, updated)
            }
            val prev = _progressMap.value[clean]
            publishProgressState(
                (prev ?: DownloadProgressState(
                    episodeKey = clean,
                    slug = m?.slug.orEmpty(),
                    title = m?.title.orEmpty(),
                    ep = m?.ep.orEmpty().ifBlank { "1" },
                    lang = m?.lang.orEmpty().ifBlank { "sub" },
                    server = m?.server.orEmpty().ifBlank { "HD-1" },
                    watchUrl = m?.watchUrl.orEmpty().ifBlank { manifest.watchUrl },
                    posterUrl = m?.posterUrl.orEmpty()
                )).copy(
                    status = DownloadStatus.FAILED,
                    speedBytesPerSec = 0L,
                    etaSeconds = -1L,
                    errorMessage = reason,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            effectiveGen
        } ?: return
        jobsToCancel.forEach { it.cancel() }
        publishEpisodesSnapshot()
        onEpisodeStatusChanged?.invoke(clean, DownloadStatus.FAILED, reason, failedGen)
    }

    private fun persistContiguousCheckpoint(
        episodeKey: String,
        trackPrefix: String,
        lastCommittedIdx: Int,
        committedBytes: Long,
        fingerprint: String,
        totalSegs: Int,
        isAudioTrack: Boolean,
        isComplete: Boolean,
        originatingGen: Long = 0L,
        allowPausedCommit: Boolean = false
    ) {
        val commitLocked: () -> Unit = {
            val prev = episodesByKey[episodeKey]
            val dirExists = !allowPausedCommit || existingEpisodeDirFor(episodeKey).exists()
            if (prev != null && dirExists) {
                val stillRunning = if (allowPausedCommit) false else (!isComplete || isAnyTrackRunning(episodeKey, excludePrefix = trackPrefix))
                val writtenCount = (lastCommittedIdx + 1).coerceAtLeast(0)
                val next = if (!isAudioTrack) {
                    val safeTotal = maxOf(prev.totalSegments, totalSegs)
                    val safeDownloaded = if (allowPausedCommit) {
                        maxOf(prev.downloadedSegments, writtenCount).coerceAtMost(safeTotal)
                    } else {
                        writtenCount.coerceAtMost(safeTotal)
                    }
                    prev.copy(
                        totalSegments = safeTotal,
                        downloadedSegments = safeDownloaded,
                        totalBytes = maxOf(prev.totalBytes, committedBytes),
                        isDownloading = stillRunning,
                        savedAt = System.currentTimeMillis()
                    )
                } else {
                    prev.copy(
                        totalBytes = maxOf(prev.totalBytes, committedBytes),
                        isDownloading = stillRunning,
                        savedAt = System.currentTimeMillis()
                    )
                }
                episodesByKey[episodeKey] = next
                saveEpisodeMetaLocked(
                    episodeKey,
                    next,
                    extraUpdater = { obj ->
                        val prevWritten = obj.optInt("lastWritten_${trackPrefix}_idx", -1)
                        val prevBytes = obj.optLong("committedBytes_${trackPrefix}", 0L)
                        if (!allowPausedCommit || lastCommittedIdx >= prevWritten) {
                            obj.put("lastWritten_${trackPrefix}_idx", lastCommittedIdx)
                            obj.put("committedBytes_${trackPrefix}", maxOf(prevBytes, committedBytes))
                            obj.put("manifestFingerprint_${trackPrefix}", fingerprint)
                            obj.put("${trackPrefix}Complete", isComplete)
                            obj.put("total_${trackPrefix}_segs", totalSegs)
                        }
                    }
                )
            }
        }
        if (allowPausedCommit) {
            generationTracker.withEpisodeLock(episodeKey) { commitLocked() }
        } else {
            generationTracker.withCurrentGeneration(episodeKey, originatingGen) { commitLocked() }
        }
    }

    private fun persistManifestAtomically(dir: File, trackPrefix: String, manifest: NormalizedTrackManifest) {
        runCatching {
            val dest = File(dir, "track_${trackPrefix}.json")
            val tmp = File(dir, "track_${trackPrefix}.json.tmp")
            tmp.writeText(manifest.toJson().toString(), Charsets.UTF_8)
            if (!tmp.renameTo(dest)) {
                dest.writeText(manifest.toJson().toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun writeByteRangeIndex(dir: File, finalFile: File, byteRanges: List<Triple<Long, Long, Double>>) {
        runCatching {
            val maxD = (byteRanges.maxOfOrNull { it.third }?.let { ceil(it).toInt() } ?: 10).coerceAtLeast(10)
            val plBody = buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:4")
                appendLine("#EXT-X-TARGETDURATION:$maxD")
                appendLine("#EXT-X-MEDIA-SEQUENCE:0")
                appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
                byteRanges.forEach { (off, len, dur) ->
                    appendLine("#EXTINF:${String.format(Locale.US, "%.3f", dur)},")
                    appendLine("#EXT-X-BYTERANGE:${len}@${off}")
                    appendLine(finalFile.toURI().toString())
                }
                appendLine("#EXT-X-ENDLIST")
            }
            File(dir, "video_index.m3u8").writeText(plBody, Charsets.UTF_8)
        }
    }

    /**
     * 1-Tap Export: copies `episode.mkv` (or `video.mp4` / `video.ts` fallback) into public `Movies/ReAnimeX/`.
     */
    fun exportEpisodeMkvToStorage(context: Context, episodeKey: String): Result<String> {
        return runCatching {
            val clean = episodeKey.trim()
            val dir = existingEpisodeDirFor(clean)
            val mkvFile = File(dir, "episode.mkv").takeIf { it.exists() && it.length() > 64 * 1024L }
            val mp4File = File(dir, "episode.mp4").takeIf { it.exists() && it.length() > 64 * 1024L }
                ?: File(dir, "video.mp4").takeIf { it.exists() && it.length() > 64 * 1024L }
            val tsFile = File(dir, "video.ts").takeIf { it.exists() && it.length() > 64 * 1024L }
            val srcFile = mkvFile ?: mp4File ?: tsFile ?: error("Episode file not found on disk yet")
            val (ext, mime) = when (srcFile) {
                mkvFile -> "mkv" to "video/x-matroska"
                mp4File -> "mp4" to "video/mp4"
                else -> "ts" to "video/mp2t"
            }

            val meta = episodesByKey[clean]
            val safeTitle = (meta?.title?.ifBlank { meta.slug } ?: clean.substringBefore(":"))
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(64)
                .ifBlank { "ReAnimeX_Episode" }
            val epLabel = meta?.ep?.ifBlank { "1" } ?: "1"
            val langLabel = meta?.lang?.uppercase()?.ifBlank { "SUB" } ?: "SUB"
            val displayName = "$safeTitle - Ep $epLabel [$langLabel].$ext"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, mime)
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ReAnimeX")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("MediaStore could not create output entry")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(srcFile).use { inp -> inp.copyTo(out, 256 * 1024) }
                    } ?: error("Failed to open MediaStore output stream")
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (e: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                "Movies/ReAnimeX/$displayName"
            } else {
                @Suppress("DEPRECATION")
                val outDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "ReAnimeX")
                outDir.mkdirs()
                val outFile = File(outDir, displayName)
                FileInputStream(srcFile).use { inp ->
                    FileOutputStream(outFile).use { out -> inp.copyTo(out, 256 * 1024) }
                }
                "Movies/ReAnimeX/$displayName"
            }
        }
    }

    /**
     * Exports all playable downloaded episodes of a series [slug] into `Movies/ReAnimeX/<SafeSeriesName>/`.
     * Returns Pair(exportedCount, targetFolderLabel).
     */
    fun exportSeriesToStorage(
        context: Context,
        slug: String,
        onProgress: ((done: Int, total: Int, currentTitle: String) -> Unit)? = null
    ): Result<Pair<Int, String>> {
        return runCatching {
            val cleanSlug = slug.trim()
            val matching = episodesByKey.values
                .filter {
                    (it.slug.equals(cleanSlug, ignoreCase = true) ||
                        it.episodeKey.substringBefore(":").equals(cleanSlug, ignoreCase = true)) &&
                        isEpisodePlayable(it.episodeKey)
                }
                .sortedWith(
                    compareBy<EpisodeDownloadMeta>(
                        { it.ep.toDoubleOrNull() ?: Double.MAX_VALUE },
                        { it.ep },
                        { it.lang }
                    )
                )
            if (matching.isEmpty()) error("No completed episodes found for this series")
            val seriesName = (matching.firstOrNull()?.title?.ifBlank { matching.first().slug } ?: cleanSlug)
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(64)
                .ifBlank { "ReAnimeX_Series" }
            val folderLabel = "Movies/ReAnimeX/$seriesName"
            var exported = 0
            matching.forEachIndexed { idx, epMeta ->
                onProgress?.invoke(idx, matching.size, "Ep ${epMeta.ep}")
                val dir = existingEpisodeDirFor(epMeta.episodeKey.trim())
                val mkvFile = File(dir, "episode.mkv").takeIf { it.exists() && it.length() > 64 * 1024L }
                val mp4File = File(dir, "episode.mp4").takeIf { it.exists() && it.length() > 64 * 1024L }
                    ?: File(dir, "video.mp4").takeIf { it.exists() && it.length() > 64 * 1024L }
                val tsFile = File(dir, "video.ts").takeIf { it.exists() && it.length() > 64 * 1024L }
                val srcFile = mkvFile ?: mp4File ?: tsFile ?: return@forEachIndexed
                val (ext, mime) = when (srcFile) {
                    mkvFile -> "mkv" to "video/x-matroska"
                    mp4File -> "mp4" to "video/mp4"
                    else -> "ts" to "video/mp2t"
                }
                val epLabel = epMeta.ep.ifBlank { "${idx + 1}" }
                val langLabel = epMeta.lang.uppercase().ifBlank { "SUB" }
                val displayName = "$seriesName - Ep $epLabel [$langLabel].$ext"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                        put(MediaStore.Video.Media.MIME_TYPE, mime)
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ReAnimeX/$seriesName")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("MediaStore could not create output entry for $displayName")
                    try {
                        resolver.openOutputStream(uri)?.use { out ->
                            FileInputStream(srcFile).use { inp -> inp.copyTo(out, 256 * 1024) }
                        } ?: error("Failed to open MediaStore output stream")
                        values.clear()
                        values.put(MediaStore.Video.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                    } catch (e: Throwable) {
                        runCatching { resolver.delete(uri, null, null) }
                        throw e
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val outDir = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "ReAnimeX"), seriesName)
                    outDir.mkdirs()
                    val outFile = File(outDir, displayName)
                    FileInputStream(srcFile).use { inp ->
                        FileOutputStream(outFile).use { out -> inp.copyTo(out, 256 * 1024) }
                    }
                }
                exported++
                onProgress?.invoke(exported, matching.size, "Ep ${epMeta.ep}")
            }
            if (exported == 0) error("No playable files exported")
            exported to folderLabel
        }
    }

    private fun isAnyTrackRunning(episodeKey: String, excludePrefix: String? = null): Boolean {
        val vRunning = excludePrefix != "video" && activeTrackJobs["$episodeKey|video"]?.job?.isActive == true
        val aRunning = excludePrefix != "audio" && activeTrackJobs["$episodeKey|audio"]?.job?.isActive == true
        val dRunning = excludePrefix != "direct" && activeTrackJobs["$episodeKey|direct"]?.job?.isActive == true
        return vRunning || aRunning || dRunning
    }

    private fun markNotDownloading(episodeKey: String, originatingGen: Long = 0L) {
        generationTracker.withCurrentGeneration(episodeKey, originatingGen) {
            episodesByKey[episodeKey]?.let {
                val updated = it.copy(isDownloading = false)
                episodesByKey[episodeKey] = updated
                saveEpisodeMetaLocked(episodeKey, updated)
            }
        }
    }

    private fun refreshDownloadingFlag(episodeKey: String) {
        val running = isAnyTrackRunning(episodeKey)
        synchronized(lockFor(episodeKey)) {
            episodesByKey[episodeKey]?.let {
                if (it.isDownloading != running) {
                    val updated = it.copy(isDownloading = running)
                    episodesByKey[episodeKey] = updated
                    saveEpisodeMetaLocked(episodeKey, updated)
                }
            }
        }
    }

    fun cancelDownload(episodeKey: String) {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return
        episodeNetworkSemaphores.remove(clean)
        val dir = existingEpisodeDirFor(clean)
        var jobsToCancel: List<Job> = emptyList()
        var deleteIncompleteDir = false
        // Invalidate the active generation FIRST under the episode lock before cancelling jobs or cleaning files
        generationTracker.withEpisodeLock(clean) {
            val cancelledGen = generationTracker.cancelIfMatching(clean, expectedGeneration = null)
            jobsToCancel = detachStaleJobsLocked(clean, keepGeneration = null)
            if (cancelledGen != null) {
                trackTrackerStore.removeForGeneration(clean, cancelledGen)
            }
            if (!hasCompletedMkvOrMp4(clean)) {
                episodesByKey.remove(clean)
                deleteIncompleteDir = true
                runCatching { File(dir, "meta.json").delete() }
            } else {
                episodesByKey[clean]?.let {
                    val updated = it.copy(
                        isDownloading = false,
                        totalBytes = computeEpisodeDirBytes(dir)
                    )
                    episodesByKey[clean] = updated
                    saveEpisodeMetaLocked(clean, updated)
                }
            }
        }
        jobsToCancel.forEach { it.cancel() }
        if (deleteIncompleteDir) {
            runCatching { dir.deleteRecursively() }
        } else {
            runCatching { File(dir, "tmp_v").deleteRecursively() }
            runCatching { File(dir, "tmp_a").deleteRecursively() }
            runCatching { File(dir, "episode.download.part").delete() }
            runCatching {
                dir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("episode_gen_") && f.name.endsWith(".download.part")) f.delete()
                }
            }
        }
        removeProgressState(clean)
        publishEpisodesSnapshot()
        onEpisodeProgressChanged?.invoke(clean, 0f)
    }

    fun deleteEpisode(episodeKey: String) {
        val clean = episodeKey.trim()
        cancelDownload(clean)
        episodesByKey.remove(clean)
        memAesKeysByTrack.remove("$clean|v")
        memAesKeysByTrack.remove("$clean|a")
        memAesKeysByUri.keys.removeIf { it.startsWith("$clean|") }
        val h = hashKey(clean)
        allOfflineRoots().forEach { root ->
            val dir = File(root, h)
            metaJsonCache.remove(dir.absolutePath)
            runCatching { dir.deleteRecursively() }
        }
        publishEpisodesSnapshot()
        logger.log("DL", "Deleted offline episode folder: $clean")
    }

    fun deleteAll() {
        generationTracker.cancelAll()
        val allJobs = activeTrackJobs.values.map { it.job }
        activeTrackJobs.clear()
        allJobs.forEach { it.cancel() }
        episodesByKey.clear()
        metaJsonCache.clear()
        episodeNetworkSemaphores.clear()
        trackTrackerStore.clearAll()
        memAesKeysByTrack.clear()
        memAesKeysByUri.clear()
        _progressMap.value = emptyMap()
        allOfflineRoots().forEach { root -> root.listFiles()?.forEach { runCatching { it.deleteRecursively() } } }
        publishEpisodesSnapshot()
        logger.log("DL", "Deleted all offline episodes")
    }

    fun getEpisodes(refreshDiskStats: Boolean = true): List<EpisodeDownloadMeta> {
        val progMap = _progressMap.value
        return episodesByKey.values.map { meta ->
            val running = isAnyTrackRunning(meta.episodeKey)
            if (refreshDiskStats && (running || meta.totalBytes <= 65_536L || meta.audioTrackCount <= 0)) {
                val dir = existingEpisodeDirFor(meta.episodeKey)
                val bytes = computeEpisodeDirBytes(dir)
                val tracks = countDownloadedAudioTracks(dir)
                meta.copy(
                    totalBytes = if (dir.exists()) bytes else meta.totalBytes,
                    isDownloading = running,
                    pinned = true,
                    audioTrackCount = tracks
                )
            } else {
                val liveBytes = progMap[meta.episodeKey]?.downloadedBytes ?: 0L
                meta.copy(
                    totalBytes = maxOf(meta.totalBytes, liveBytes),
                    isDownloading = running,
                    pinned = true
                )
            }
        }.sortedByDescending { it.savedAt }
    }

    private fun countDownloadedAudioTracks(dir: File): Int {
        if (!dir.exists() || !dir.isDirectory) return 1
        var count = 0
        runCatching {
            val files = dir.listFiles().orEmpty()
            val tsAudioCount = files.count { f ->
                f.isFile && f.length() > 16 * 1024L &&
                    (f.name == "audio.ts" ||
                        ((f.name.startsWith("audio_") || f.name.startsWith("extra_audio")) && f.name.endsWith(".ts")))
            }
            if (tsAudioCount > count) count = tsAudioCount
            val meta = readMetaJson(dir)
            if (meta != null) {
                val explicit = meta.optInt("audioTrackCount", 0)
                if (explicit > count) count = explicit
                val extraArr = meta.optJSONArray("extraAudioTracks")
                if (extraArr != null && extraArr.length() + 1 > count) count = extraArr.length() + 1
                val audioArr = meta.optJSONArray("audioTracks")
                if (audioArr != null && audioArr.length() > count) count = audioArr.length()
            }
            val invFile = File(dir, "audio_inventory.json")
            if (invFile.exists()) {
                val inv = JSONObject(invFile.readText(Charsets.UTF_8))
                val exp = inv.optInt("expectedAudioCount", 0)
                if (exp >= 2 && (File(dir, "episode.mkv").exists() || tsAudioCount >= 2)) {
                    if (exp > count) count = exp
                }
            }
        }
        return count.coerceAtLeast(1)
    }

    fun getTotalBytes(): Long {
        return allOfflineRoots().sumOf { root ->
            root.listFiles()?.sumOf { dir ->
                if (dir.isDirectory) computeEpisodeDirBytes(dir) else dir.length()
            } ?: 0L
        }
    }

    fun getEpisodeCount(): Int = episodesByKey.size

    fun shutdown() {
        activeTrackJobs.values.forEach { it.job.cancel() }
        activeTrackJobs.clear()
        scope.coroutineContext[Job]?.cancel()
    }

    private fun computeMediaBytesOnly(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.endsWith(".mkv") || f.name.endsWith(".ts") || f.name.endsWith(".mp4") || f.name.endsWith(".part"))) {
                sum += f.length()
            }
        }
        return sum
    }

    private fun computeEpisodeDirBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.endsWith(".mkv") || f.name.endsWith(".ts") || f.name.endsWith(".mp4") || f.name.endsWith(".part"))) {
                sum += f.length()
            } else if (f.isDirectory && (f.name == "fmp4_maps" || f.name.startsWith("fmp4_") || f.name == "tmp_v" || f.name == "tmp_a")) {
                f.listFiles()?.forEach { sub -> if (sub.isFile) sum += sub.length() }
            }
        }
        return sum
    }

    private val metaJsonCache = ConcurrentHashMap<String, JSONObject>()

    private fun readMetaJson(dir: File): JSONObject? {
        val f = File(dir, "meta.json")
        if (!f.exists() || f.length() <= 0L) {
            metaJsonCache.remove(dir.absolutePath)
            return null
        }
        val cached = metaJsonCache[dir.absolutePath]
        if (cached != null) return JSONObject(cached.toString())
        return runCatching {
            val parsed = JSONObject(f.readText(Charsets.UTF_8))
            metaJsonCache[dir.absolutePath] = JSONObject(parsed.toString())
            parsed
        }.getOrNull()
    }

    private fun saveEpisodeMetaLocked(
        episodeKey: String,
        meta: EpisodeDownloadMeta,
        extraUpdater: ((JSONObject) -> Unit)? = null
    ) {
        runCatching {
            val dir = episodeDirFor(episodeKey)
            val obj = metaJsonCache[dir.absolutePath]?.let { JSONObject(it.toString()) } ?: readMetaJson(dir) ?: JSONObject()
            obj.put("episodeKey", meta.episodeKey)
            obj.put("slug", meta.slug)
            obj.put("title", meta.title)
            obj.put("ep", meta.ep)
            obj.put("lang", meta.lang)
            obj.put("server", meta.server)
            obj.put("watchUrl", meta.watchUrl)
            obj.put("posterUrl", meta.posterUrl)
            obj.put("totalSegments", meta.totalSegments)
            obj.put("downloadedSegments", meta.downloadedSegments)
            obj.put("totalBytes", meta.totalBytes)
            obj.put("audioTrackCount", meta.audioTrackCount.coerceAtLeast(1))
            obj.put("savedAt", meta.savedAt)
            extraUpdater?.invoke(obj)
            val serialized = obj.toString()
            metaJsonCache[dir.absolutePath] = JSONObject(serialized)
            val tmp = File(dir, "meta.json.tmp")
            val dest = File(dir, "meta.json")
            tmp.writeText(serialized, Charsets.UTF_8)
            if (!tmp.renameTo(dest)) {
                dest.writeText(serialized, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun loadAllFromDisk() {
        allOfflineRoots().forEach { root ->
            root.listFiles()?.forEach { dir ->
                if (!dir.isDirectory) return@forEach
                val obj = readMetaJson(dir) ?: return@forEach
                val ek = obj.optString("episodeKey").trim()
                if (ek.isBlank() || episodesByKey.containsKey(ek)) return@forEach
                val bytes = computeEpisodeDirBytes(dir)
                val totalSegs = obj.optInt("totalSegments", 0)
                val dlSegs = obj.optInt("downloadedSegments", 0)
                val trackCount = countDownloadedAudioTracks(dir)
                episodesByKey[ek] = EpisodeDownloadMeta(
                    episodeKey = ek,
                    slug = obj.optString("slug", ek.substringBefore(":")),
                    title = obj.optString("title", ek.substringBefore(":")),
                    ep = obj.optString("ep", "1"),
                    lang = obj.optString("lang", "sub"),
                    server = obj.optString("server", "HD-1"),
                    watchUrl = obj.optString("watchUrl", ""),
                    posterUrl = obj.optString("posterUrl", ""),
                    totalSegments = totalSegs,
                    downloadedSegments = dlSegs,
                    totalBytes = maxOf(bytes, obj.optLong("totalBytes", 0L)),
                    pinned = true,
                    isDownloading = false,
                    savedAt = obj.optLong("savedAt", System.currentTimeMillis()),
                    audioTrackCount = trackCount
                )
            }
        }
    }

    private fun hashKey(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    companion object {
        private const val WORKER_POOL_SIZE = 36
        private const val MIN_AHEAD_CHUNKS = 48
        private const val MAX_SEGMENT_BYTES = 0L // Unlimited per-segment; guarded dynamically by free disk space
    }

    private data class ParallelDirectResult(
        val totalBytes: Long,
        val contentType: String,
        val contentDisposition: String,
        val headBytes: ByteArray,
        val headLen: Int
    )

    private suspend fun tryParallelDirectRangeDownload(
        clean: String,
        url: String,
        directHeaders: Map<String, String>,
        partFile: File,
        meta: EpisodeDownloadMeta?,
        effectiveGen: Long
    ): ParallelDirectResult? {
        var totalSize = -1L
        var cType = ""
        var cDisp = ""
        val probeOk = runCatching {
            MediaHttpClient.openDirectStream(
                url = url,
                headers = directHeaders,
                resumeFrom = 0L,
                rangeStart = 0L,
                rangeEnd = 0L,
                allowLocalTest = allowLocalTestUrls
            ) { resp, _ ->
                if (resp.code != 206) return@openDirectStream false
                cType = resp.header("Content-Type")?.lowercase().orEmpty()
                cDisp = resp.header("Content-Disposition")?.lowercase().orEmpty()
                if (cType.contains("text/html") || cType.contains("application/json") || cType.contains("dash+xml")) {
                    return@openDirectStream false
                }
                val parsed = MediaHttpClient.parseAndValidateResumeContentRange(resp.header("Content-Range"), 0L)
                val tot = parsed?.total ?: -1L
                if (tot <= 10L * 1024L * 1024L) return@openDirectStream false
                totalSize = tot
                true
            }
        }.getOrDefault(false)
        if (!probeOk || totalSize <= 0L) return null

        val chunkWorkers = DownloadSpeedTier.fromWorkerCount(configuredWorkerCount).videoWorkers.coerceIn(2, 4)
        val chunkSize = (totalSize + chunkWorkers - 1L) / chunkWorkers
        val speedMeter = EpisodeSpeedMeter()
        val downloaded = AtomicLong(0L)
        val lastEmitMs = AtomicLong(0L)
        val headBytes = ByteArray(16)
        val headLen = AtomicInteger(0)
        val abort = AtomicInteger(0)

        return try {
            FileChannel.open(partFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { ch ->
                val jobs = (0 until chunkWorkers).mapNotNull { chunkIdx ->
                    val start = chunkIdx.toLong() * chunkSize
                    if (start >= totalSize) return@mapNotNull null
                    val end = minOf(totalSize - 1L, start + chunkSize - 1L)
                    val expectedLen = end - start + 1L
                    scope.async(Dispatchers.IO) {
                        var chunkDone = false
                        var chunkAttempt = 0
                        while (chunkAttempt < 3 && !chunkDone && abort.get() == 0 && isGenerationCurrent(clean, effectiveGen)) {
                            chunkAttempt++
                            try {
                                MediaHttpClient.openDirectStream(
                                    url = url,
                                    headers = directHeaders,
                                    resumeFrom = 0L,
                                    rangeStart = start,
                                    rangeEnd = end,
                                    allowLocalTest = allowLocalTestUrls
                                ) { resp, _ ->
                                    if (resp.code != 206) throw java.io.IOException("Expected 206 for range $start-$end, got ${resp.code}")
                                    val body = resp.body ?: throw java.io.IOException("Empty body")
                                    val buf = ByteArray(64 * 1024)
                                    var pos = start
                                    var writtenChunk = 0L
                                    body.byteStream().use { inp ->
                                        while (currentCoroutineContext().isActive && abort.get() == 0) {
                                            val n = inp.read(buf)
                                            if (n <= 0) break
                                            if (start == 0L && headLen.get() < headBytes.size) {
                                                val take = minOf(n, headBytes.size - headLen.get())
                                                System.arraycopy(buf, 0, headBytes, headLen.get(), take)
                                                headLen.addAndGet(take)
                                            }
                                            var bufOff = 0
                                            while (bufOff < n) {
                                                val w = ch.write(ByteBuffer.wrap(buf, bufOff, n - bufOff), pos + bufOff)
                                                bufOff += w
                                            }
                                            pos += n
                                            writtenChunk += n
                                            val totalNow = downloaded.addAndGet(n.toLong())
                                            speedMeter.recordBytes(n.toLong())
                                            val now = System.currentTimeMillis()
                                            val prevEmit = lastEmitMs.get()
                                            if (now - prevEmit >= 350L && lastEmitMs.compareAndSet(prevEmit, now)) {
                                                val speed = speedMeter.currentSpeedBps()
                                                val frac = (totalNow.toFloat() / totalSize.toFloat()).coerceIn(0.01f, 0.99f)
                                                val eta = if (totalSize > totalNow && speed > 0L) (totalSize - totalNow) / speed else -1L
                                                generationTracker.withCurrentGeneration(clean, effectiveGen) {
                                                    publishProgressState(
                                                        DownloadProgressState(
                                                            episodeKey = clean,
                                                            slug = meta?.slug.orEmpty(),
                                                            title = meta?.title.orEmpty(),
                                                            ep = meta?.ep ?: "1",
                                                            lang = meta?.lang ?: "sub",
                                                            server = meta?.server ?: "EXT",
                                                            watchUrl = meta?.watchUrl.orEmpty(),
                                                            posterUrl = meta?.posterUrl.orEmpty(),
                                                            status = DownloadStatus.DOWNLOADING,
                                                            progress = frac,
                                                            fetchedSegments = (frac * 100f).toInt().coerceIn(1, 99),
                                                            totalSegments = 100,
                                                            downloadedBytes = totalNow,
                                                            totalBytes = totalSize,
                                                            speedBytesPerSec = speed,
                                                            etaSeconds = eta,
                                                            updatedAtMs = now
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (writtenChunk != expectedLen) {
                                        throw java.io.IOException("Short range chunk $writtenChunk/$expectedLen")
                                    }
                                    chunkDone = true
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                                if (chunkAttempt >= 3) {
                                    abort.set(1)
                                    throw java.io.IOException("Parallel range chunk $chunkIdx failed")
                                }
                                delay(500L * chunkAttempt)
                            }
                        }
                        if (!chunkDone) error("Chunk $chunkIdx incomplete")
                    }
                }
                jobs.awaitAll()
            }
            if (abort.get() != 0 || partFile.length() != totalSize) {
                runCatching { partFile.delete() }
                null
            } else {
                logger.log("DL", "Parallel Range ($chunkWorkers workers) completed direct stream: ${totalSize / (1024 * 1024)} MB")
                ParallelDirectResult(totalSize, cType, cDisp, headBytes, headLen.get())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            runCatching { partFile.delete() }
            null
        }
    }

    fun enqueueDirectFileDownload(
        episodeKey: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        expectedGeneration: Long = 0L
    ) {
        val clean = episodeKey.trim()
        if (clean.isBlank() || url.isBlank()) return
        val jobKey = "$clean|direct"
        val epDir = File(offlineRootDir, hashKey(clean)).apply { mkdirs() }
        val effectiveGen = expectedGeneration
        if (effectiveGen > 0L) {
            if (!setEpisodeGeneration(clean, effectiveGen)) {
                logger.log("OFFLINE", "Rejected stale direct download generation $effectiveGen for $clean")
                return
            }
        } else if (!isGenerationCurrent(clean, 0L)) {
            logger.log("OFFLINE", "Rejected unowned direct download for $clean with existing generation history")
            return
        }
        val partFile = File(epDir, "episode_gen_${effectiveGen}_${System.nanoTime()}.download.part")

        fun isStaleGeneration(): Boolean = !isGenerationCurrent(clean, effectiveGen)

        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            var meta: EpisodeDownloadMeta? = null
            val started = generationTracker.withCurrentGeneration(clean, effectiveGen) {
                val adoptedBytes = AtomicEpisodeFileCommitter.adoptPausedPartAtomically(
                    tracker = generationTracker,
                    episodeKey = clean,
                    originatingGen = effectiveGen,
                    episodeDir = epDir,
                    targetPartFile = partFile
                )
                val existing = episodesByKey[clean]
                if (existing != null) {
                    val updated = existing.copy(isDownloading = true)
                    episodesByKey[clean] = updated
                    meta = updated
                }
                publishProgressState(
                    DownloadProgressState(
                        episodeKey = clean,
                        slug = meta?.slug.orEmpty(),
                        title = meta?.title.orEmpty(),
                        ep = meta?.ep ?: "1",
                        lang = meta?.lang ?: "sub",
                        server = meta?.server ?: "EXT",
                        watchUrl = meta?.watchUrl.orEmpty(),
                        posterUrl = meta?.posterUrl.orEmpty(),
                        status = DownloadStatus.DOWNLOADING,
                        progress = if (adoptedBytes > 0L) 0.02f else 0.01f,
                        fetchedSegments = 0,
                        totalSegments = 100,
                        downloadedBytes = adoptedBytes,
                        totalBytes = 0L
                    )
                )
                true
            } ?: false
            if (!started) {
                runCatching { partFile.delete() }
                return@launch
            }
            publishEpisodesSnapshot()
            onEpisodeStatusChanged?.invoke(clean, DownloadStatus.DOWNLOADING, null, effectiveGen)
            try {
                var totalRead = if (partFile.exists() && partFile.length() > 0L) partFile.length() else 0L
                var contentLen = -1L
                var detectedExt = ""
                var lastCType = ""
                var lastCDisp = ""
                val headBytes = ByteArray(16)
                var headLen = 0
                if (totalRead > 0L) {
                    runCatching {
                        partFile.inputStream().use { inp ->
                            headLen = inp.read(headBytes).coerceAtLeast(0)
                        }
                    }
                }

                val maxAttempts = 4
                var attempt = 0
                var completedTransfer = false
                var lastIoErr: Throwable? = null

                val directHeaders = buildMap {
                    put("User-Agent", headers["User-Agent"] ?: "Mozilla/5.0")
                    headers.forEach { (k, v) ->
                        if (!k.equals("User-Agent", ignoreCase = true) && !k.equals("Range", ignoreCase = true)) {
                            put(k, v)
                        }
                    }
                }
                // Use a single clean streaming connection (with Range resume) for direct download hosters.
                // Multi-connection Range bursts (1 probe + 4 workers) immediately trigger HTTP 429 rate-limits on direct MKV hosters.
                while (attempt < maxAttempts && !completedTransfer) {
                    currentCoroutineContext().ensureActive()
                    attempt++
                    val resumeFrom = if (partFile.exists() && partFile.length() > 0L) partFile.length() else 0L
                    totalRead = resumeFrom
                    var resetAndRetry = false
                    try {
                        MediaHttpClient.openDirectStream(
                            url = url,
                            headers = directHeaders,
                            resumeFrom = resumeFrom,
                            allowLocalTest = allowLocalTestUrls
                        ) { resp, _ ->
                            val code = resp.code
                            currentCoroutineContext().ensureActive()
                            if (code == 416 && resumeFrom > 0L) {
                                partFile.delete()
                                totalRead = 0L
                                headLen = 0
                                resetAndRetry = true
                                return@openDirectStream
                            }
                            if (code !in 200..299) {
                                if (code == 429 || code in 500..599) {
                                    throw java.io.IOException("Direct stream transient HTTP $code")
                                }
                                error("Direct stream HTTP $code")
                            }
                            val cType = resp.header("Content-Type")?.lowercase().orEmpty()
                            val cDisp = resp.header("Content-Disposition")?.lowercase().orEmpty()
                            lastCType = cType
                            lastCDisp = cDisp
                            if (cType.contains("text/html") || cType.contains("application/json") || cType.contains("dash+xml")) {
                                error("Direct stream returned non-video Content-Type: $cType")
                            }

                            val body = resp.body ?: throw java.io.IOException("Direct stream returned empty body")
                            val rawLen = body.contentLength()
                            val isPartial = (code == 206 && resumeFrom > 0L)
                            if (isPartial) {
                                val cRange = resp.header("Content-Range")
                                val parsedRange = MediaHttpClient.parseAndValidateResumeContentRange(cRange, resumeFrom)
                                if (parsedRange == null) {
                                    partFile.delete()
                                    totalRead = 0L
                                    headLen = 0
                                    throw java.io.IOException("Mismatched HTTP 206 Content-Range '$cRange' for resumeFrom=$resumeFrom")
                                }
                                contentLen = when {
                                    parsedRange.total != null -> parsedRange.total
                                    rawLen > 0L -> resumeFrom + rawLen
                                    else -> parsedRange.end + 1L
                                }
                            } else {
                                totalRead = 0L
                                headLen = 0
                                contentLen = rawLen
                            }

                            val buf = ByteArray(64 * 1024)
                            var lastEmitMs = 0L
                            val directSpeedMeter = EpisodeSpeedMeter()
                            body.byteStream().use { inp ->
                                BufferedOutputStream(FileOutputStream(partFile, isPartial), 64 * 1024).use { out ->
                                    while (currentCoroutineContext().isActive) {
                                        val n = inp.read(buf)
                                        if (n <= 0) break
                                        if (headLen < headBytes.size) {
                                            val take = minOf(n, headBytes.size - headLen)
                                            System.arraycopy(buf, 0, headBytes, headLen, take)
                                            headLen += take
                                        }
                                        out.write(buf, 0, n)
                                        totalRead += n
                                        directSpeedMeter.recordBytes(n.toLong())
                                        val now = System.currentTimeMillis()
                                        if (now - lastEmitMs >= 350L) {
                                            lastEmitMs = now
                                            val speed = directSpeedMeter.currentSpeedBps()
                                            val frac = if (contentLen > 0L) (totalRead.toFloat() / contentLen.toFloat()).coerceIn(0.01f, 0.99f) else 0.5f
                                            val eta = if (contentLen > totalRead && speed > 0L) (contentLen - totalRead) / speed else -1L
                                            val stillActive = generationTracker.withCurrentGeneration(clean, effectiveGen) {
                                                publishProgressState(
                                                    DownloadProgressState(
                                                        episodeKey = clean,
                                                        slug = meta?.slug.orEmpty(),
                                                        title = meta?.title.orEmpty(),
                                                        ep = meta?.ep ?: "1",
                                                        lang = meta?.lang ?: "sub",
                                                        server = meta?.server ?: "EXT",
                                                        watchUrl = meta?.watchUrl.orEmpty(),
                                                        posterUrl = meta?.posterUrl.orEmpty(),
                                                        status = DownloadStatus.DOWNLOADING,
                                                        progress = frac,
                                                        fetchedSegments = (frac * 100f).toInt().coerceIn(1, 99),
                                                        totalSegments = 100,
                                                        downloadedBytes = totalRead,
                                                        totalBytes = contentLen.coerceAtLeast(0L),
                                                        speedBytesPerSec = speed,
                                                        etaSeconds = eta,
                                                        updatedAtMs = now
                                                    )
                                                )
                                                true
                                            } ?: false
                                            if (!stillActive) throw CancellationException("Superseded by newer generation")
                                        }
                                    }
                                    out.flush()
                                }
                            }
                            currentCoroutineContext().ensureActive()
                            if (contentLen > 0L && totalRead < contentLen) {
                                throw java.io.IOException("Direct stream truncated ($totalRead / $contentLen bytes)")
                            }
                            completedTransfer = true
                        }
                        if (resetAndRetry) continue
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (ioe: java.io.IOException) {
                        currentCoroutineContext().ensureActive()
                        lastIoErr = ioe
                        if (attempt < maxAttempts) {
                            val is429 = ioe.message?.contains("429") == true
                            val backoffMs = if (is429) {
                                (2500L shl (attempt - 1)).coerceAtMost(10_000L)
                            } else {
                                (1200L shl (attempt - 1)).coerceAtMost(5000L)
                            }
                            logger.log("OFFLINE", "Direct download retry $attempt/${maxAttempts - 1} for $clean at $totalRead bytes: ${ioe.message}")
                            delay(backoffMs)
                        } else {
                            throw ioe
                        }
                    }
                }
                if (!completedTransfer) {
                    throw (lastIoErr ?: IllegalStateException("Direct download incomplete"))
                }
                currentCoroutineContext().ensureActive()

                val headAscii = String(headBytes, 0, headLen, Charsets.ISO_8859_1).trimStart()
                if (headAscii.startsWith("<!DOCTYPE", true) || headAscii.startsWith("<html", true) || headAscii.startsWith("{")) {
                    partFile.delete()
                    error("Direct stream returned HTML/JSON error page instead of video")
                }
                val isEbmlMkv = headLen >= 4 &&
                    (headBytes[0].toInt() and 0xFF) == 0x1A &&
                    (headBytes[1].toInt() and 0xFF) == 0x45 &&
                    (headBytes[2].toInt() and 0xFF) == 0xDF &&
                    (headBytes[3].toInt() and 0xFF) == 0xA3
                val isIsoMp4 = headLen >= 8 &&
                    headBytes[4].toInt() == 'f'.code &&
                    headBytes[5].toInt() == 't'.code &&
                    headBytes[6].toInt() == 'y'.code &&
                    headBytes[7].toInt() == 'p'.code
                detectedExt = when {
                    isEbmlMkv || lastCType.contains("matroska") || lastCDisp.contains(".mkv") -> "mkv"
                    isIsoMp4 || lastCType.contains("video/mp4") || lastCDisp.contains(".mp4") -> "mp4"
                    url.substringBefore('?').endsWith(".mkv", true) -> "mkv"
                    url.substringBefore('?').endsWith(".mp4", true) -> "mp4"
                    else -> ""
                }
                if (detectedExt.isBlank()) {
                    partFile.delete()
                    error("Direct stream has unrecognized container signature (Content-Type='$lastCType')")
                }
                if (totalRead < 64 * 1024L) {
                    partFile.delete()
                    error("Direct stream too small ($totalRead bytes)")
                }
                val finalFile = File(epDir, "episode.$detectedExt")
                val altExt = if (detectedExt == "mkv") "mp4" else "mkv"
                var finalSize = 0L
                val committedGen = AtomicEpisodeFileCommitter.commitAtomically(
                    tracker = generationTracker,
                    episodeKey = clean,
                    originatingGen = effectiveGen,
                    tempFile = partFile,
                    finalFile = finalFile
                ) {
                    runCatching { File(epDir, "episode.$altExt").takeIf { it.exists() }?.delete() }
                    runCatching { File(epDir, "episode.download.part").delete() }
                    finalSize = finalFile.length()
                    val latestMeta = episodesByKey[clean] ?: meta
                    if (latestMeta != null) {
                        val updated = latestMeta.copy(
                            downloadedSegments = 100,
                            totalSegments = 100,
                            totalBytes = finalSize,
                            isDownloading = false,
                            savedAt = System.currentTimeMillis()
                        )
                        episodesByKey[clean] = updated
                        saveEpisodeMetaLocked(clean, updated)
                    }
                    publishProgressState(
                        DownloadProgressState(
                            episodeKey = clean,
                            slug = latestMeta?.slug.orEmpty(),
                            title = latestMeta?.title.orEmpty(),
                            ep = latestMeta?.ep ?: "1",
                            lang = latestMeta?.lang ?: "sub",
                            server = latestMeta?.server ?: "EXT",
                            watchUrl = latestMeta?.watchUrl.orEmpty(),
                            posterUrl = latestMeta?.posterUrl.orEmpty(),
                            status = DownloadStatus.COMPLETED,
                            progress = 1f,
                            fetchedSegments = 100,
                            totalSegments = 100,
                            downloadedBytes = finalSize,
                            totalBytes = finalSize,
                            speedBytesPerSec = 0L,
                            etaSeconds = 0L,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    )
                }
                if (committedGen == null) {
                    if (isStaleGeneration()) {
                        logger.log("OFFLINE", "Skipped stale direct download commit for $clean (gen=$effectiveGen)")
                        return@launch
                    }
                    error("Atomic move failed while finalizing direct stream for $clean")
                }
                publishEpisodesSnapshot()
                logger.log("OFFLINE", "Direct extension download complete: $clean ($finalSize bytes)")
                onEpisodeProgressChanged?.invoke(clean, 1f)
                onEpisodeStatusChanged?.invoke(clean, DownloadStatus.COMPLETED, null, committedGen)
            } catch (ce: CancellationException) {
                // Preserve partFile on pause so resumed generation can adopt it via HTTP Range;
                // cancelDownload() / deleteEpisode() explicitly remove partial files on user cancel.
                throw ce
            } catch (err: Throwable) {
                if (!currentCoroutineContext().isActive) {
                    throw CancellationException("Cancelled")
                }
                val errMsg = err.message ?: "Direct download failed"
                logger.log("OFFLINE", "Direct extension download failed ($clean): $errMsg", isError = true)
                val curPartBytes = if (partFile.exists()) partFile.length() else 0L
                val failedGen = generationTracker.withCurrentGeneration(clean, effectiveGen) { curGen ->
                    episodesByKey[clean]?.let {
                        val updated = it.copy(isDownloading = false)
                        episodesByKey[clean] = updated
                        saveEpisodeMetaLocked(clean, updated)
                    }
                    publishProgressState(
                        DownloadProgressState(
                            episodeKey = clean,
                            slug = meta?.slug.orEmpty(),
                            title = meta?.title.orEmpty(),
                            ep = meta?.ep ?: "1",
                            lang = meta?.lang ?: "sub",
                            server = meta?.server ?: "EXT",
                            watchUrl = meta?.watchUrl.orEmpty(),
                            posterUrl = meta?.posterUrl.orEmpty(),
                            status = DownloadStatus.FAILED,
                            progress = 0f,
                            downloadedBytes = curPartBytes,
                            errorMessage = errMsg,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    )
                    curGen
                }
                if (failedGen != null) {
                    publishEpisodesSnapshot()
                    onEpisodeStatusChanged?.invoke(clean, DownloadStatus.FAILED, errMsg, failedGen)
                } else {
                    runCatching { partFile.delete() }
                }
            } finally {
                coroutineContext[Job]?.let { j ->
                    activeTrackJobs.remove(jobKey, ActiveTrackJob(j, effectiveGen))
                }
            }
        }
        val newEntry = ActiveTrackJob(job, effectiveGen)
        var supersededJob: Job? = null
        while (true) {
            if (!isGenerationCurrent(clean, effectiveGen)) {
                job.cancel()
                return
            }
            val prev = activeTrackJobs.putIfAbsent(jobKey, newEntry)
            if (prev == null) break
            if (prev.generation == effectiveGen && prev.job.isActive) {
                job.cancel()
                return
            }
            if (activeTrackJobs.replace(jobKey, prev, newEntry)) {
                if (prev.generation != effectiveGen) supersededJob = prev.job
                break
            }
        }
        supersededJob?.cancel()
        job.start()
    }

}
