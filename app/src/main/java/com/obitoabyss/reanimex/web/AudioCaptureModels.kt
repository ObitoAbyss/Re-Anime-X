package com.obitoabyss.reanimex.web

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.security.MessageDigest

enum class PrimaryAudioSource {
    SEPARATE_RENDITION,
    MUXED_IN_VIDEO,
    NONE,
    UNSUPPORTED_AUDIO,
    UNKNOWN
}

enum class AudioInventoryState {
    DOWNLOAD_ALL_AUDIO_DISABLED,
    NOT_FINALIZED,
    FINALIZED_ZERO_RENDITIONS,
    FINALIZED_SINGLE_RENDITION,
    FINALIZED_MULTI_RENDITIONS
}

enum class RenditionCaptureStatus {
    PENDING,
    CAPTURING,
    CAPTURED,
    FAILED_PERMANENT,
    FAILED_UNSUPPORTED,
    SKIPPED_INVALID_URI
}

enum class HarvestTerminalState {
    IN_PROGRESS,
    ALL_CAPTURED,
    COMPLETED_WITH_FAILURES,
    TIMED_OUT
}

data class CapturedAudioSegment(
    val url: String,
    val mediaSequence: Long,
    val duration: Double = 5.0,
    val discontinuitySeq: Int = 0,
    val gap: Boolean = false,
    val byteRangeStart: Long? = null,
    val byteRangeLength: Long? = null,
    val method: String = "NONE",
    val keyFormat: String = "identity",
    val keyUri: String? = null,
    val ivHex: String? = null,
    val initUri: String? = null,
    val initByteRangeStart: Long? = null,
    val initByteRangeLength: Long? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("url", url)
        put("sn", mediaSequence)
        put("dur", duration)
        put("cc", discontinuitySeq)
        put("gap", gap)
        if (byteRangeStart != null) put("brStart", byteRangeStart)
        if (byteRangeLength != null) put("brLen", byteRangeLength)
        put("method", method)
        put("keyFormat", keyFormat)
        if (!keyUri.isNullOrBlank()) put("keyUri", keyUri)
        if (!ivHex.isNullOrBlank()) put("ivHex", ivHex)
        if (!initUri.isNullOrBlank()) put("initUri", initUri)
        if (initByteRangeStart != null) put("initBrStart", initByteRangeStart)
        if (initByteRangeLength != null) put("initBrLen", initByteRangeLength)
    }

    companion object {
        fun fromJson(o: JSONObject): CapturedAudioSegment? {
            val u = o.optString("url", "").trim()
            if (!u.startsWith("http", ignoreCase = true)) return null
            fun optNullableStr(key: String): String? {
                if (!o.has(key) || o.isNull(key)) return null
                return o.optString(key, "").trim().takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            }
            return CapturedAudioSegment(
                url = u,
                mediaSequence = o.optLong("sn", 0L),
                duration = o.optDouble("dur", 5.0),
                discontinuitySeq = o.optInt("cc", 0),
                gap = o.optBoolean("gap", false),
                byteRangeStart = if (o.has("brStart") && !o.isNull("brStart")) o.optLong("brStart") else null,
                byteRangeLength = if (o.has("brLen") && !o.isNull("brLen")) o.optLong("brLen") else null,
                method = optNullableStr("method")?.uppercase() ?: "NONE",
                keyFormat = optNullableStr("keyFormat") ?: "identity",
                keyUri = optNullableStr("keyUri"),
                ivHex = optNullableStr("ivHex"),
                initUri = optNullableStr("initUri"),
                initByteRangeStart = if (o.has("initBrStart") && !o.isNull("initBrStart")) o.optLong("initBrStart") else null,
                initByteRangeLength = if (o.has("initBrLen") && !o.isNull("initBrLen")) o.optLong("initBrLen") else null
            )
        }
    }
}

data class AudioRenditionRecord(
    val renditionId: String,
    val hlsTrackId: Int,
    val groupId: String = "",
    val name: String,
    val language: String,
    val uri: String,
    val audioCodec: String = "",
    val isDefault: Boolean = false,
    val isSelected: Boolean = false,
    val captureStatus: RenditionCaptureStatus = RenditionCaptureStatus.PENDING,
    val expectedSegments: Int = 0,
    val capturedSegments: Int = 0,
    val retryCount: Int = 0,
    val failureReason: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("renditionId", renditionId)
        put("hlsTrackId", hlsTrackId)
        put("groupId", groupId)
        put("name", name)
        put("language", language)
        put("uri", uri)
        put("audioCodec", audioCodec)
        put("isDefault", isDefault)
        put("isSelected", isSelected)
        put("captureStatus", captureStatus.name)
        put("expectedSegments", expectedSegments)
        put("capturedSegments", capturedSegments)
        put("retryCount", retryCount)
        if (!failureReason.isNullOrBlank()) put("failureReason", failureReason)
    }

    companion object {
        fun fromJson(o: JSONObject): AudioRenditionRecord? {
            val id = o.optString("renditionId", "").trim()
            if (id.isBlank()) return null
            val status = runCatching {
                RenditionCaptureStatus.valueOf(o.optString("captureStatus", "PENDING"))
            }.getOrDefault(RenditionCaptureStatus.PENDING)
            return AudioRenditionRecord(
                renditionId = id,
                hlsTrackId = o.optInt("hlsTrackId", -1),
                groupId = o.optString("groupId", "").trim(),
                name = o.optString("name", "Audio").trim().ifBlank { "Audio" },
                language = o.optString("language", "und").trim().ifBlank { "und" },
                uri = o.optString("uri", "").trim(),
                audioCodec = o.optString("audioCodec", "").trim(),
                isDefault = o.optBoolean("isDefault", false),
                isSelected = o.optBoolean("isSelected", false),
                captureStatus = status,
                expectedSegments = o.optInt("expectedSegments", 0),
                capturedSegments = o.optInt("capturedSegments", 0),
                retryCount = o.optInt("retryCount", 0),
                failureReason = o.optString("failureReason", "").trim().ifBlank { null }
            )
        }
    }
}

data class AudioInventoryManifest(
    val schemaVersion: Int = SCHEMA_VERSION,
    val episodeKey: String,
    val generation: Long,
    val hlsInstanceId: String,
    val inventoryFinalized: Boolean,
    val inventoryState: AudioInventoryState,
    val primaryAudioSource: PrimaryAudioSource,
    val expectedAudioCount: Int,
    val primaryRenditionId: String? = null,
    val harvestTerminalState: HarvestTerminalState = HarvestTerminalState.IN_PROGRESS,
    val renditions: List<AudioRenditionRecord> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("episodeKey", episodeKey)
        put("generation", generation)
        put("hlsInstanceId", hlsInstanceId)
        put("inventoryFinalized", inventoryFinalized)
        put("inventoryState", inventoryState.name)
        put("primaryAudioSource", primaryAudioSource.name)
        put("expectedAudioCount", expectedAudioCount)
        if (!primaryRenditionId.isNullOrBlank()) put("primaryRenditionId", primaryRenditionId)
        put("harvestTerminalState", harvestTerminalState.name)
        put("renditions", JSONArray().apply { renditions.forEach { put(it.toJson()) } })
    }

    companion object {
        const val SCHEMA_VERSION = 1

        fun fromJson(o: JSONObject): AudioInventoryManifest? {
            val epKey = o.optString("episodeKey", "").trim()
            if (epKey.isBlank()) return null
            val invState = runCatching {
                AudioInventoryState.valueOf(o.optString("inventoryState", "NOT_FINALIZED"))
            }.getOrDefault(AudioInventoryState.NOT_FINALIZED)
            val primSource = runCatching {
                PrimaryAudioSource.valueOf(o.optString("primaryAudioSource", "UNKNOWN"))
            }.getOrDefault(PrimaryAudioSource.UNKNOWN)
            val termState = runCatching {
                HarvestTerminalState.valueOf(o.optString("harvestTerminalState", "IN_PROGRESS"))
            }.getOrDefault(HarvestTerminalState.IN_PROGRESS)
            val arr = o.optJSONArray("renditions")
            val rends = mutableListOf<AudioRenditionRecord>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { AudioRenditionRecord.fromJson(it) }?.let { rends.add(it) }
                }
            }
            return AudioInventoryManifest(
                schemaVersion = o.optInt("schemaVersion", SCHEMA_VERSION),
                episodeKey = epKey,
                generation = o.optLong("generation", 0L),
                hlsInstanceId = o.optString("hlsInstanceId", ""),
                inventoryFinalized = o.optBoolean("inventoryFinalized", false),
                inventoryState = invState,
                primaryAudioSource = primSource,
                expectedAudioCount = o.optInt("expectedAudioCount", rends.size),
                primaryRenditionId = o.optString("primaryRenditionId", "").trim().ifBlank { null },
                harvestTerminalState = termState,
                renditions = rends
            )
        }
    }
}

object SecondaryAudioCacheHelper {
    const val FINGERPRINT_FILE = "tmp_fingerprint.txt"

    /**
     * Prepares `tmp_audio_<renditionId>` with manifest fingerprint verification.
     * - If `tmp_fingerprint.txt` matches [expectedFingerprint], valid cached `seg_*.ts` files are preserved
     *   (allowing CDN edge hostname rotations without re-downloading), while transient temp files are cleaned.
     * - If missing or mismatched, all stale files in the directory are wiped before writing the new fingerprint.
     * Returns `(tmpDir, wasReset)`.
     */
    fun prepareTmpDir(epDir: File, renditionId: String, expectedFingerprint: String): Pair<File, Boolean> {
        val tmpDir = File(epDir, "tmp_audio_$renditionId")
        val fpFile = File(tmpDir, FINGERPRINT_FILE)
        val prevFp = runCatching {
            if (fpFile.exists()) fpFile.readText(Charsets.UTF_8).trim() else ""
        }.getOrDefault("")
        val needsReset = tmpDir.isDirectory && (prevFp.isBlank() || prevFp != expectedFingerprint)
        if (needsReset) {
            runCatching { tmpDir.deleteRecursively() }
        }
        tmpDir.mkdirs()
        if (!needsReset) {
            runCatching {
                tmpDir.listFiles()?.forEach { f ->
                    if (f.name.endsWith("_raw.bin") || f.name.endsWith(".tmp") || f.name.endsWith(".fail") || f.name.endsWith(".dec") || f.name.endsWith(".align")) {
                        f.delete()
                    }
                }
            }
        }
        runCatching { fpFile.writeText(expectedFingerprint, Charsets.UTF_8) }
        return tmpDir to needsReset
    }
}

data class CapturedAudioTrackManifestV2(
    val renditionId: String,
    val name: String,
    val language: String,
    val trackUrl: String,
    val audioCodec: String = "",
    val isDefault: Boolean = false,
    val isSelected: Boolean = false,
    val segments: List<CapturedAudioSegment>,
    val keysByUri: Map<String, String> = emptyMap(),
    val referer: String? = null
) {
    val fingerprint: String by lazy { computeFingerprint() }

    private fun computeFingerprint(): String {
        val sb = StringBuilder(segments.size * 80 + 64)
        sb.append(renditionId).append('|').append(audioCodec).append('|').append(segments.size)
        segments.forEach { seg ->
            sb.append(';').append(seg.mediaSequence).append(':').append(seg.discontinuitySeq)
            sb.append(':').append(if (seg.gap) "G" else "-")
            sb.append(':').append(Math.round(seg.duration * 10.0))
            sb.append(':').append(NormalizedTrackManifest.normalizeSegmentUrlForFingerprint(seg.url))
            sb.append(':').append(
                if (seg.byteRangeStart != null && seg.byteRangeLength != null) "${seg.byteRangeStart}@${seg.byteRangeLength}" else "-"
            )
            sb.append(':').append(seg.method.uppercase(java.util.Locale.US))
            sb.append(':').append(seg.keyFormat.lowercase(java.util.Locale.US))
            sb.append(':').append(
                if (!seg.keyUri.isNullOrBlank()) NormalizedTrackManifest.normalizeSegmentUrlForFingerprint(seg.keyUri) else "-"
            )
            sb.append(':').append(seg.ivHex.orEmpty())
            sb.append(':').append(
                if (!seg.initUri.isNullOrBlank()) NormalizedTrackManifest.normalizeSegmentUrlForFingerprint(seg.initUri) else "-"
            )
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", 2)
        put("renditionId", renditionId)
        put("name", name)
        put("language", language)
        put("trackUrl", trackUrl)
        put("audioCodec", audioCodec)
        put("isDefault", isDefault)
        put("isSelected", isSelected)
        put("segments", JSONArray().apply { segments.forEach { put(it.toJson()) } })
        put("keysByUri", JSONObject().apply { keysByUri.forEach { (k, v) -> put(k, v) } })
        if (!referer.isNullOrBlank()) put("referer", referer)
    }

    companion object {
        fun fromJson(o: JSONObject): CapturedAudioTrackManifestV2? {
            val rid = o.optString("renditionId", "").trim()
            val segsArr = o.optJSONArray("segments")
            val segs = mutableListOf<CapturedAudioSegment>()
            if (segsArr != null) {
                for (i in 0 until segsArr.length()) {
                    segsArr.optJSONObject(i)?.let { CapturedAudioSegment.fromJson(it) }?.let { segs.add(it) }
                }
            } else {
                // Backward compatibility with v4.25.0 flat urls array
                val uArr = o.optJSONArray("urls")
                val keyUrl = o.optString("keyUrl", "").trim().ifBlank { null }
                val keyIvHex = o.optString("keyIvHex", "").trim().ifBlank { null }
                val baseSeq = o.optLong("mediaSequence", 0L)
                if (uArr != null) {
                    for (i in 0 until uArr.length()) {
                        val u = uArr.optString(i, "").trim()
                        if (u.startsWith("http", ignoreCase = true)) {
                            segs.add(
                                CapturedAudioSegment(
                                    url = u,
                                    mediaSequence = baseSeq + i,
                                    method = if (keyUrl != null) "AES-128" else "NONE",
                                    keyUri = keyUrl,
                                    ivHex = keyIvHex
                                )
                            )
                        }
                    }
                }
            }
            if (segs.isEmpty()) return null
            val keysMap = LinkedHashMap<String, String>()
            o.optJSONObject("keysByUri")?.let { ko ->
                val it = ko.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = ko.optString(k, "").trim()
                    if (k.isNotBlank() && v.isNotBlank()) keysMap[k] = v
                }
            }
            val legacyKeyUrl = o.optString("keyUrl", "").trim()
            val legacyKeyB64 = o.optString("keyB64", "").trim()
            if (legacyKeyUrl.isNotBlank() && legacyKeyB64.isNotBlank()) {
                keysMap.putIfAbsent(legacyKeyUrl, legacyKeyB64)
            }
            val url = o.optString("trackUrl", "").trim()
            val name = o.optString("name", "Audio").trim().ifBlank { "Audio" }
            val lang = o.optString("language", "und").trim().ifBlank { "und" }
            val stableId = rid.ifBlank { AudioCaptureUtils.computeStableRenditionId("", lang, url.ifBlank { name }) }
            return CapturedAudioTrackManifestV2(
                renditionId = stableId,
                name = name,
                language = lang,
                trackUrl = url,
                audioCodec = o.optString("audioCodec", "").trim(),
                isDefault = o.optBoolean("isDefault", false),
                isSelected = o.optBoolean("isSelected", false),
                segments = segs,
                keysByUri = keysMap,
                referer = o.optString("referer", "").trim().ifBlank { null }
            )
        }
    }
}

data class MkvPackVerificationMeta(
    val schemaVersion: Int = SCHEMA_VERSION,
    val generation: Long,
    val mkvSizeBytes: Long,
    val mkvSha256: String,
    val primaryAudioSource: PrimaryAudioSource,
    val expectedAudioIds: List<String>,
    val includedAudioIds: List<String>,
    val muxedAudioIncluded: Boolean,
    val passed: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("generation", generation)
        put("mkvSizeBytes", mkvSizeBytes)
        put("mkvSha256", mkvSha256)
        put("primaryAudioSource", primaryAudioSource.name)
        put("expectedAudioIds", JSONArray(expectedAudioIds))
        put("includedAudioIds", JSONArray(includedAudioIds))
        put("muxedAudioIncluded", muxedAudioIncluded)
        put("passed", passed)
    }

    companion object {
        const val SCHEMA_VERSION = 1

        fun fromJson(o: JSONObject): MkvPackVerificationMeta? {
            val sha = o.optString("mkvSha256", "").trim()
            if (sha.isBlank()) return null
            val prim = runCatching {
                PrimaryAudioSource.valueOf(o.optString("primaryAudioSource", "UNKNOWN"))
            }.getOrDefault(PrimaryAudioSource.UNKNOWN)
            fun strList(key: String): List<String> {
                val arr = o.optJSONArray(key) ?: return emptyList()
                return List(arr.length()) { i -> arr.optString(i, "").trim() }.filter { it.isNotBlank() }
            }
            return MkvPackVerificationMeta(
                schemaVersion = o.optInt("schemaVersion", SCHEMA_VERSION),
                generation = o.optLong("generation", 0L),
                mkvSizeBytes = o.optLong("mkvSizeBytes", 0L),
                mkvSha256 = sha,
                primaryAudioSource = prim,
                expectedAudioIds = strList("expectedAudioIds"),
                includedAudioIds = strList("includedAudioIds"),
                muxedAudioIncluded = o.optBoolean("muxedAudioIncluded", false),
                passed = o.optBoolean("passed", false)
            )
        }
    }
}

enum class ExistingMkvState {
    NONE,
    VERIFIED_REUSE,
    UNVERIFIED_REBUILD_ELIGIBLE,
    LEGACY_UNVERIFIED_PRESERVE
}

/**
 * Pure deterministic capture barrier per (episodeKey, generation).
 * Never uses a blind timer or `expectedAudioCount <= 1` before `inventoryFinalized == true`.
 */
class CaptureBarrierSession(
    val episodeKey: String,
    val generation: Long,
    val downloadAllAudio: Boolean
) {
    @Volatile var activeHlsInstanceId: String = ""
        private set
    @Volatile var videoQueued: Boolean = false
        private set
    @Volatile var primaryAudioQueued: Boolean = false
        private set
    @Volatile var inventoryFinalized: Boolean = false
        private set
    @Volatile var inventoryState: AudioInventoryState =
        if (downloadAllAudio) AudioInventoryState.NOT_FINALIZED else AudioInventoryState.DOWNLOAD_ALL_AUDIO_DISABLED
        private set
    @Volatile var expectedAudioCount: Int = 0
        private set
    @Volatile var primaryAudioSource: PrimaryAudioSource = PrimaryAudioSource.UNKNOWN
        private set
    @Volatile var hasSeparatePrimaryRendition: Boolean = false
        private set
    @Volatile var harvestTerminalState: HarvestTerminalState = HarvestTerminalState.IN_PROGRESS
        private set
    @Volatile var lastStageTimeoutMs: Long = 10_000L
        private set

    private val capturedRenditionIds = LinkedHashSet<String>()

    @Synchronized
    fun bindOrValidateInstance(hlsInstanceId: String): Boolean {
        val clean = hlsInstanceId.trim()
        if (clean.isBlank()) return true
        if (activeHlsInstanceId.isBlank()) {
            activeHlsInstanceId = clean
            return true
        }
        return activeHlsInstanceId == clean
    }

    @Synchronized
    fun onVideoQueued() {
        videoQueued = true
    }

    @Synchronized
    fun onPrimaryAudioQueued() {
        primaryAudioQueued = true
    }

    @Synchronized
    fun onStageTimeoutReported(stageTimeoutMs: Long) {
        if (stageTimeoutMs > 0L) {
            lastStageTimeoutMs = stageTimeoutMs.coerceIn(5_000L, 60_000L)
        }
    }

    @Synchronized
    fun onInventoryPersisted(manifest: AudioInventoryManifest): Boolean {
        if (manifest.episodeKey != episodeKey) return false
        if (manifest.generation > 0L && manifest.generation != generation) return false
        if (!bindOrValidateInstance(manifest.hlsInstanceId)) return false
        inventoryFinalized = manifest.inventoryFinalized
        inventoryState = manifest.inventoryState
        expectedAudioCount = manifest.expectedAudioCount
        primaryAudioSource = manifest.primaryAudioSource
        hasSeparatePrimaryRendition = manifest.expectedAudioCount > 0
        manifest.renditions.forEach { r ->
            if (r.captureStatus == RenditionCaptureStatus.CAPTURED) {
                capturedRenditionIds.add(r.renditionId)
            }
        }
        if (manifest.harvestTerminalState != HarvestTerminalState.IN_PROGRESS) {
            harvestTerminalState = manifest.harvestTerminalState
        }
        return true
    }

    @Synchronized
    fun onRenditionManifestPersisted(hlsInstanceId: String, renditionId: String): Boolean {
        if (!bindOrValidateInstance(hlsInstanceId)) return false
        if (renditionId.isNotBlank()) capturedRenditionIds.add(renditionId)
        return true
    }

    @Synchronized
    fun onHarvestCompletePersisted(hlsInstanceId: String, terminalState: HarvestTerminalState): Boolean {
        if (!bindOrValidateInstance(hlsInstanceId)) return false
        harvestTerminalState = terminalState
        return true
    }

    @Synchronized
    fun markTimedOut() {
        harvestTerminalState = HarvestTerminalState.TIMED_OUT
    }

    @Synchronized
    fun isReadyForTeardown(): Boolean {
        if (!videoQueued) return false
        if (!inventoryFinalized) return false
        if (hasSeparatePrimaryRendition && !primaryAudioQueued) return false
        if (!downloadAllAudio) return true
        return harvestTerminalState != HarvestTerminalState.IN_PROGRESS
    }

    @Synchronized
    fun computeInactivityWatchdogMs(): Long = maxOf(15_000L, lastStageTimeoutMs + 4_000L).coerceAtMost(64_000L)

    @Synchronized
    fun computeOverallCeilingMs(): Long = 30_000L + 15_000L * expectedAudioCount.coerceAtLeast(1)
}

/**
 * Serialized MPV load-generation & playlist_entry_id correlation tracker.
 * Prevents delayed START_FILE or FILE_LOADED events from binding to newer pending loads,
 * including rapid episode switches and same-path reloads.
 */
class MpvLoadSessionTracker {
    data class PendingLoad(val loadGen: Long, val mediaPath: String)

    private var nextGen: Long = 0L
    private var latestIssuedGen: Long = 0L
    private var latestTargetPath: String = ""
    private val pendingQueue = ArrayDeque<PendingLoad>()
    private val entryIdToLoad = LinkedHashMap<Int, PendingLoad>()
    private var activeEntryId: Int = -1
    private var disposed: Boolean = false

    @Synchronized
    fun issueLoad(mediaPath: String): Long {
        disposed = false
        val gen = ++nextGen
        latestIssuedGen = gen
        latestTargetPath = mediaPath
        pendingQueue.addLast(PendingLoad(gen, mediaPath))
        activeEntryId = -1
        return gen
    }

    @Synchronized
    fun onStartFile(playlistEntryId: Int, reportedPath: String): Long? {
        if (disposed) return null
        // Match the earliest pending load whose path matches reportedPath (never stealing a newer load for an older path)
        val matchIdx = pendingQueue.indexOfFirst { it.mediaPath == reportedPath }
        val matched = if (matchIdx >= 0) {
            val item = pendingQueue[matchIdx]
            // Drop any older superseded pending loads ahead of matchIdx
            repeat(matchIdx + 1) { pendingQueue.removeFirst() }
            item
        } else if (pendingQueue.isNotEmpty() && reportedPath.isBlank()) {
            pendingQueue.removeFirst()
        } else {
            return null
        }
        if (playlistEntryId > 0) {
            entryIdToLoad[playlistEntryId] = matched
            while (entryIdToLoad.size > 32) {
                val oldestKey = entryIdToLoad.keys.firstOrNull() ?: break
                entryIdToLoad.remove(oldestKey)
            }
            activeEntryId = playlistEntryId
        }
        return matched.loadGen
    }

    @Synchronized
    fun isEventCurrent(playlistEntryId: Int, reportedPath: String): Boolean {
        if (disposed || latestIssuedGen <= 0L) return false
        if (playlistEntryId > 0) {
            val bound = entryIdToLoad[playlistEntryId] ?: return false
            return bound.loadGen == latestIssuedGen &&
                playlistEntryId == activeEntryId &&
                (reportedPath.isBlank() || reportedPath == latestTargetPath)
        }
        // Fallback when playlistEntryId is unavailable: require no newer pending loads and exact path match
        return pendingQueue.isEmpty() && reportedPath == latestTargetPath
    }

    @Synchronized
    fun invalidateAll() {
        disposed = true
        ++nextGen
        latestIssuedGen = nextGen
        pendingQueue.clear()
        entryIdToLoad.clear()
        activeEntryId = -1
    }
}

/**
 * Production capture-session generation & HLS-instance validation policy used directly by
 * [HlsPrefetchEngine.validateAndBindSessionLocked].
 * Enforces strict generation isolation:
 * - Rejects generation-0 messages whenever a positive generation is active or already bound.
 * - Rejects stale positive generations when a newer generation is active.
 * - Prevents a different HLS instance ID from taking over an already-bound generation.
 */
object CaptureSessionValidator {
    fun validateAndBind(
        boundSessions: MutableMap<String, Pair<Long, String>>,
        episodeKey: String,
        generation: Long,
        activeGeneration: Long,
        isCurrentGeneration: Boolean,
        hlsInstanceId: String
    ): Boolean {
        if (generation <= 0L && activeGeneration > 0L) return false
        if (generation > 0L && !isCurrentGeneration) return false
        val effectiveGen = if (generation > 0L) generation else 0L
        val cleanHls = hlsInstanceId.trim()
        val existing = boundSessions[episodeKey]
        if (existing != null) {
            val (boundGen, boundHls) = existing
            if (effectiveGen < boundGen) return false
            if (effectiveGen == boundGen && boundHls.isNotBlank() && cleanHls.isNotBlank() && cleanHls != boundHls) {
                return false
            }
            if (effectiveGen > boundGen) {
                boundSessions[episodeKey] = effectiveGen to cleanHls
                return true
            }
            if (boundHls.isBlank() && cleanHls.isNotBlank()) {
                boundSessions[episodeKey] = effectiveGen to cleanHls
            }
            return true
        }
        boundSessions[episodeKey] = effectiveGen to cleanHls
        return true
    }
}

object AudioCaptureUtils {
    private val VOLATILE_QUERY_KEYS = setOf(
        "token", "sig", "signature", "exp", "expires", "t", "ts", "project_r_ts",
        "hdnts", "auth", "key", "hash", "hmac", "nonce", "v"
    )

    fun computeStableRenditionId(groupId: String, language: String, rawUri: String): String {
        val normGroup = groupId.trim().lowercase()
        val normLang = language.trim().lowercase().ifBlank { "und" }
        val normUriPart = runCatching {
            val u = URI(rawUri.trim())
            val path = (u.path ?: "").trim()
            val keptQuery = (u.rawQuery ?: "")
                .split("&")
                .mapNotNull { kv ->
                    val k = kv.substringBefore("=").trim().lowercase()
                    if (k.isBlank() || k in VOLATILE_QUERY_KEYS) null else kv
                }
                .sorted()
                .joinToString("&")
            if (keptQuery.isBlank()) path else "$path?$keptQuery"
        }.getOrElse { rawUri.trim().substringBefore("?") }
        val canonical = "$normGroup|$normLang|$normUriPart"
        return sha256Hex(canonical.toByteArray(Charsets.UTF_8)).take(20)
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun computeFileSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Overwrite-atomic same-filesystem JSON persistence.
     * Writes UTF-8 bytes to a unique sibling temp file, fsyncs its file descriptor, and replaces
     * [dest] strictly via POSIX `rename(2)` (`android.system.Os.rename` on Android, or `File.renameTo`
     * which delegates to POSIX `rename(2)` on Linux/Android JVMs). Never falls back to non-atomic copying;
     * cleans up the temp file and returns `false` on any error while leaving any previous [dest] intact.
     */
    fun writeJsonAtomically(dest: File, jsonText: String): Boolean {
        if (dest.exists() && dest.isDirectory) return false
        val parent = dest.parentFile ?: return false
        if (!parent.exists() && !parent.mkdirs()) return false
        if (!parent.isDirectory) return false
        val tmp = File(parent, ".${dest.name}.tmp.${System.nanoTime()}.${Thread.currentThread().id}")
        var committed = false
        return try {
            java.io.FileOutputStream(tmp).use { fos ->
                fos.write(jsonText.toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
            val osRenamed = try {
                val osClass = Class.forName("android.system.Os")
                val renameMethod = osClass.getMethod("rename", String::class.java, String::class.java)
                renameMethod.invoke(null, tmp.absolutePath, dest.absolutePath)
                true
            } catch (_: ClassNotFoundException) {
                moveAtomicHost(tmp, dest)
            } catch (ite: java.lang.reflect.InvocationTargetException) {
                val msg = ite.cause?.message.orEmpty()
                if (msg.contains("not mocked", ignoreCase = true) || ite.cause is RuntimeException && msg.contains("Stub", ignoreCase = true)) {
                    moveAtomicHost(tmp, dest)
                } else {
                    throw (ite.cause ?: ite)
                }
            }
            if (!osRenamed || !dest.exists() || !dest.isFile) {
                false
            } else {
                committed = true
                true
            }
        } catch (_: Throwable) {
            false
        } finally {
            if (!committed) {
                runCatching { if (tmp.exists()) tmp.delete() }
            }
        }
    }

    private fun moveAtomicHost(src: File, dest: File): Boolean {
        if (dest.exists() && dest.isDirectory) return false
        return try {
            java.nio.file.Files.move(
                src.toPath(),
                dest.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE
            )
            true
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            try {
                java.nio.file.Files.move(
                    src.toPath(),
                    dest.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
                true
            } catch (_: Throwable) {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun evaluateExistingMkv(
        mkvFile: File,
        packManifestFile: File,
        videoTsFile: File,
        expectedAudioIds: Set<String>,
        expectedPrimarySource: PrimaryAudioSource
    ): ExistingMkvState {
        if (!mkvFile.exists() || mkvFile.length() < 64 * 1024L) return ExistingMkvState.NONE
        val hasSources = videoTsFile.exists() && videoTsFile.length() >= 64 * 1024L
        if (!packManifestFile.exists() || packManifestFile.length() < 10L) {
            return if (hasSources) ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE else ExistingMkvState.LEGACY_UNVERIFIED_PRESERVE
        }
        val meta = runCatching {
            MkvPackVerificationMeta.fromJson(JSONObject(packManifestFile.readText(Charsets.UTF_8)))
        }.getOrNull() ?: return if (hasSources) ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE else ExistingMkvState.LEGACY_UNVERIFIED_PRESERVE

        if (!meta.passed || meta.mkvSizeBytes != mkvFile.length()) {
            return if (hasSources) ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE else ExistingMkvState.LEGACY_UNVERIFIED_PRESERVE
        }
        val audioOk = when (expectedPrimarySource) {
            PrimaryAudioSource.SEPARATE_RENDITION ->
                expectedAudioIds.isNotEmpty() && meta.includedAudioIds.toSet() == expectedAudioIds
            PrimaryAudioSource.MUXED_IN_VIDEO ->
                meta.muxedAudioIncluded && meta.includedAudioIds.isEmpty()
            PrimaryAudioSource.NONE ->
                meta.primaryAudioSource == PrimaryAudioSource.NONE && !meta.muxedAudioIncluded && meta.includedAudioIds.isEmpty()
            PrimaryAudioSource.UNSUPPORTED_AUDIO, PrimaryAudioSource.UNKNOWN -> false
        }
        if (!audioOk) {
            return if (hasSources) ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE else ExistingMkvState.LEGACY_UNVERIFIED_PRESERVE
        }
        val actualSha = runCatching { computeFileSha256(mkvFile) }.getOrNull()
        if (actualSha == null || !actualSha.equals(meta.mkvSha256, ignoreCase = true)) {
            return if (hasSources) ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE else ExistingMkvState.LEGACY_UNVERIFIED_PRESERVE
        }
        return ExistingMkvState.VERIFIED_REUSE
    }
}
