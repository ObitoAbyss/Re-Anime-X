package com.obitoabyss.reanimex.web

import android.content.Context
import android.webkit.CookieManager
import eu.kanade.tachiyomi.animesource.model.ChapterType
import android.os.StatFs
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.obitoabyss.reanimex.data.DebugLogger
import com.obitoabyss.reanimex.data.SitePrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URI
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater

data class CachedSegmentMeta(
    val key: String,
    val episodeKey: String,
    val segName: String,
    val sizeBytes: Long,
    val savedAt: Long,
    val pinned: Boolean
)

data class EpisodeDownloadMeta(
    val episodeKey: String,
    val slug: String,
    val title: String,
    val ep: String,
    val lang: String,
    val server: String,
    val watchUrl: String,
    val posterUrl: String = "",
    val totalSegments: Int = 0,
    val downloadedSegments: Int = 0,
    val totalBytes: Long = 0L,
    val pinned: Boolean = true,
    val isDownloading: Boolean = false,
    val savedAt: Long = System.currentTimeMillis(),
    val audioTrackCount: Int = 1
)

data class OfflineEpisodeItem(
    val ep: Int,
    val title: String = "",
    val synopsis: String = "",
    val airDate: String = "",
    val thumbnailUrl: String = "",
    val thumbnailFile: File? = null,
    val isFiller: Boolean = false
)

data class OfflineSubtitleTrack(
    val label: String,
    val file: File
)

data class OfflineCommentItem(
    val author: String,
    val rank: String = "",
    val timeAgo: String = "",
    val body: String,
    val likes: Int = 0
)

data class OfflineAnimeMeta(
    val slug: String,
    val title: String,
    val romaji: String = "",
    val posterUrl: String = "",
    val bannerUrl: String = "",
    val posterFile: File? = null,
    val bannerFile: File? = null,
    val synopsis: String = "",
    val studio: String = "",
    val aired: String = "",
    val status: String = "",
    val type: String = "TV",
    val duration: String = "24 min",
    val season: String = "",
    val totalEpisodes: Int = 0,
    val genres: List<String> = emptyList(),
    val episodes: List<OfflineEpisodeItem> = emptyList()
)

data class OfflineEpisodeDetails(
    val totalCommentCount: Int = 0,
    val introStartSec: Double? = null,
    val introEndSec: Double? = null,
    val outroStartSec: Double? = null,
    val outroEndSec: Double? = null,
    val subtitles: List<OfflineSubtitleTrack> = emptyList(),
    val resumePositionMs: Long = 0L,
    val comments: List<OfflineCommentItem> = emptyList()
)

class HlsPrefetchEngine(
    context: Context,
    private val logger: DebugLogger,
    val ownershipRegistry: DownloadOwnershipRegistry = DownloadOwnershipRegistry()
) {
    private val appContext = context.applicationContext

    // Engine 1: Temporary session-only online buffer in cacheDir (auto-wiped on app start/close & episode switch)
    private val cacheDir = File(context.cacheDir, "faststream_buffer").apply { mkdirs() }
    private val legacyFastStreamDir = File(context.filesDir, "faststream_buffer")
    private val legacyCacheDir = File(context.filesDir, "hls_persistent_cache").apply { mkdirs() }
    private val indexFile = File(cacheDir, "cache_index.json")
    // Engine 2: Dedicated Offline Stream-Append Downloader (offline_episodes/<epHash>/video.ts)
    val offlineEngine = OfflineDownloadEngine(context, logger)
    private val indexLock = Any()
    private val playlistLock = Any()
    @Volatile private var saveIndexJob: Job? = null
    @Volatile private var indexDirty: Boolean = false

    @OptIn(ExperimentalCoroutinesApi::class)
    private val prefetchDispatcher = Dispatchers.IO.limitedParallelism(PARALLEL_WORKERS)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val videoBufferDispatcher = Dispatchers.IO.limitedParallelism(12)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val audioBufferDispatcher = Dispatchers.IO.limitedParallelism(6)
    private val scope = CoroutineScope(SupervisorJob() + prefetchDispatcher)

    private val inFlight = ConcurrentHashMap<String, Deferred<File?>>()
    private val metaByKey = ConcurrentHashMap<String, CachedSegmentMeta>()
    // Token-resilient lookup: "$episodeKey|$segName" -> cache key
    private val keyByEpisodeSeg = ConcurrentHashMap<String, String>()
    private val pinnedEpisodes = ConcurrentHashMap.newKeySet<String>()
    private val episodeMetaByKey = ConcurrentHashMap<String, EpisodeDownloadMeta>()
    private val activeEpisodeJobs = ConcurrentHashMap<String, MutableList<Deferred<File?>>>()
    private val lastProgressEmitMs = ConcurrentHashMap<String, Long>()

    @Volatile var activeEpisodeKey: String = ""
    @Volatile var activeBufferEpisodeKey: String = ""
    @Volatile var preferredQuality: String = "auto"
    @Volatile var downloadSubsMode: String = com.obitoabyss.reanimex.data.SitePrefs.DL_SUBS_ALL
    @Volatile var downloadAllAudio: Boolean = true
    @Volatile var audioWorkerCount: Int = 8
    private val episodeAllAudioOverride = ConcurrentHashMap<String, Boolean>()
    private val episodeDefaultAudioLangOverride = ConcurrentHashMap<String, String>()
    private val totalEpsCacheBySlug = ConcurrentHashMap<String, Int>()
    private val audioFlagsCacheByEpisode = ConcurrentHashMap<String, Triple<Boolean, Boolean, Boolean>>()

    fun setEpisodeAudioOverrides(episodeKey: String, allAudio: Boolean?, defaultLang: String?) {
        val k = episodeKey.trim()
        if (k.isBlank()) return
        if (allAudio != null) episodeAllAudioOverride[k] = allAudio else episodeAllAudioOverride.remove(k)
        if (!defaultLang.isNullOrBlank()) episodeDefaultAudioLangOverride[k] = defaultLang.trim().lowercase(Locale.US)
        else episodeDefaultAudioLangOverride.remove(k)
    }

    fun effectiveDownloadAllAudio(episodeKey: String): Boolean {
        val k = episodeKey.trim()
        return episodeAllAudioOverride[k] ?: downloadAllAudio
    }

    fun effectiveDefaultAudioLang(episodeKey: String): String? {
        return episodeDefaultAudioLangOverride[episodeKey.trim()]
    }

    fun invalidateExportMetaCache(episodeKey: String? = null, slug: String? = null) {
        if (episodeKey != null) audioFlagsCacheByEpisode.remove(episodeKey.trim()) else audioFlagsCacheByEpisode.clear()
        if (slug != null) totalEpsCacheBySlug.remove(slug.trim()) else if (episodeKey == null) totalEpsCacheBySlug.clear()
    }

    fun prepareSmartRetry(episodeKey: String) {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return
        boundHlsSessionByEpisode.remove(cleanKey)
        invalidateExportMetaCache(episodeKey = cleanKey)
        val epDir = offlineEngine.episodeDirFor(cleanKey)
        runCatching {
            epDir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".staged") || f.name == "pack_manifest.json") f.delete()
            }
            val tmpDirsToCheck = mutableListOf(File(epDir, "tmp_v"), File(epDir, "tmp_a"))
            epDir.listFiles()?.forEach { f ->
                if (f.isDirectory && f.name.startsWith("tmp_audio_")) {
                    tmpDirsToCheck.add(f)
                }
            }
            tmpDirsToCheck.forEach { tDir ->
                if (tDir.isDirectory) {
                    val hasFingerprint = File(tDir, SecondaryAudioCacheHelper.FINGERPRINT_FILE).exists()
                    if (!hasFingerprint) {
                        tDir.deleteRecursively()
                    } else {
                        tDir.listFiles()?.forEach { tf ->
                            if (tf.name.endsWith(".fail") || tf.name.endsWith(".tmp") || tf.name.endsWith(".dec") || tf.name.endsWith(".align") || tf.name.endsWith("_raw.bin")) {
                                tf.delete()
                            }
                        }
                    }
                }
            }
        }
        logger.log("HLS", "Smart Retry prepared for $cleanKey (cleared stale session/manifests; valid segments preserved)")
    }

    fun verifyOrResetStreamFingerprint(episodeKey: String, totalSegments: Int, targetDurationSec: Int, keyMethod: String) {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank() || totalSegments <= 0) return
        val epDir = offlineEngine.episodeDirFor(cleanKey)
        val fpFile = File(epDir, "stream_fingerprint.txt")
        val nextFp = "$totalSegments|$targetDurationSec|${keyMethod.uppercase(Locale.US)}"
        val prevFp = runCatching { if (fpFile.exists()) fpFile.readText(Charsets.UTF_8).trim() else "" }.getOrDefault("")
        if (prevFp.isNotBlank() && prevFp != nextFp) {
            logger.log("HLS", "Stream fingerprint changed on retry for $cleanKey ($prevFp -> $nextFp); clearing mismatched segments")
            runCatching {
                epDir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("seg_") || f.name == "video.ts" || f.name == "audio.ts" || f.name.startsWith("audio_extra_") || f.name.startsWith("tmp_audio_")) {
                        if (f.isDirectory) f.deleteRecursively() else f.delete()
                    }
                }
            }
        }
        runCatching { fpFile.writeText(nextFp, Charsets.UTF_8) }
    }

    @Volatile var localProxyFallbackEnabled: Boolean = false
        private set
    @Volatile var forceLocalProxyDebug: Boolean = false
        private set
    val localProxyFallback = LocalHlsLoopbackProxy(
        cookieProvider = { url -> runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull() }
    )
    private val boundHlsSessionByEpisode = ConcurrentHashMap<String, Pair<Long, String>>()

    fun setLocalProxyFallbackEnabled(enabled: Boolean) {
        localProxyFallbackEnabled = enabled
        syncLocalProxyState()
    }

    fun setForceLocalProxyDebug(enabled: Boolean) {
        forceLocalProxyDebug = enabled
        syncLocalProxyState()
    }

    private fun syncLocalProxyState() {
        val active = localProxyFallbackEnabled || forceLocalProxyDebug
        offlineEngine.localProxyFallbackEnabled = localProxyFallbackEnabled
        offlineEngine.forceLocalProxyDebug = forceLocalProxyDebug
        offlineEngine.localProxyFallback = if (active) localProxyFallback else null
        if (!active) {
            runCatching { localProxyFallback.shutdown() }
        }
    }

    fun shutdownLocalProxy() {
        runCatching { localProxyFallback.shutdown() }
    }
    @Volatile var downloadCacheExtras: Boolean = true
    private val playlistsDir = File(legacyCacheDir, "playlists").apply { mkdirs() }
    private val postersDir = File(legacyCacheDir, "posters").apply { mkdirs() }
    private val metadataDir = File(legacyCacheDir, "metadata").apply { mkdirs() }
    @Volatile private var lastSubtitleUrl: String = ""
    @Volatile private var lastSubtitleReferer: String? = null
    @Volatile var onEpisodeProgressChanged: ((String, Float) -> Unit)? = null
    @Volatile var onPlaylistQueued: ((String, Long) -> Unit)? = null
    @Volatile private var maxCacheBytes: Long = 500L * 1024L * 1024L
    @Volatile private var retentionDays: Int = 7

    init {
        offlineEngine.videoStageCeilingProvider = { epKey ->
            if (effectiveDownloadAllAudio(epKey)) 0.78f else 0.92f
        }
        offlineEngine.onEpisodeProgressChanged = { epKey, ratio ->
            onEpisodeProgressChanged?.invoke(epKey, ratio)
        }
        offlineEngine.onTrackQueued = { epKey, originatingGen ->
            onPlaylistQueued?.invoke(epKey, originatingGen)
        }
        offlineEngine.onTrackQueuedTyped = { epKey, originatingGen, isAudioTrack ->
            onCaptureBarrierEvent?.invoke(
                epKey,
                if (isAudioTrack) "PRIMARY_AUDIO_QUEUED" else "VIDEO_QUEUED",
                "",
                originatingGen.toString(),
                10_000L
            )
        }
        offlineEngine.onEpisodeReadyForMkvPack = { epKey, epDir, originatingGen ->
            packEpisodeDirToMkv(epKey, epDir, originatingGen)
        }
        scope.launch {
            clearSessionBufferInternal()
            runCatching { if (legacyFastStreamDir.exists()) legacyFastStreamDir.deleteRecursively() }
            loadIndex()
            sweepExpiredAndTrim()
        }
    }

    fun updatePolicy(limitMb: Int, retentionDays: Int) {
        this.maxCacheBytes = limitMb.coerceIn(100, 8192).toLong() * 1024L * 1024L
        this.retentionDays = retentionDays.coerceIn(0, 90)
        scope.launch { sweepExpiredAndTrim() }
    }

    fun setEpisodePinned(episodeKey: String, pinned: Boolean) {
        val cleanEp = episodeKey.trim()
        if (cleanEp.isBlank()) return
        if (pinned) pinnedEpisodes.add(cleanEp) else pinnedEpisodes.remove(cleanEp)
        synchronized(indexLock) {
            metaByKey.values.filter { it.episodeKey == cleanEp }.forEach { m ->
                metaByKey[m.key] = m.copy(pinned = pinned)
            }
            saveIndexLocked()
        }
        logger.log("HLS", "${if (pinned) "Pinned" else "Unpinned"} episode cache: $cleanEp")
    }

    fun isEpisodePinned(episodeKey: String): Boolean {
        val cleanEp = episodeKey.trim()
        return cleanEp.isNotBlank() && pinnedEpisodes.contains(cleanEp)
    }

    fun getPinnedEpisodeCount(): Int = maxOf(pinnedEpisodes.size, offlineEngine.getEpisodeCount())

    fun registerEpisodeDownload(
        episodeKey: String,
        slug: String,
        title: String,
        ep: String,
        lang: String,
        server: String,
        watchUrl: String,
        posterUrl: String = "",
        pin: Boolean = true
    ) {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return
        if (pin) pinnedEpisodes.add(cleanKey)
        val prev = episodeMetaByKey[cleanKey]
        val epDir = offlineEngine.episodeDirFor(cleanKey)
        val hasExistingMedia = File(epDir, "episode.mkv").exists() || File(epDir, "video.ts").exists()
        if (prev == null && !hasExistingMedia) {
            runCatching { File(metadataDir, "ep_${cacheKey(cleanKey)}_resume.txt").delete() }
        }
        episodeMetaByKey[cleanKey] = EpisodeDownloadMeta(
            episodeKey = cleanKey,
            slug = slug.ifBlank { cleanKey.substringBefore(":") },
            title = title.ifBlank { slug.ifBlank { cleanKey } },
            ep = ep.ifBlank { "1" },
            lang = lang.ifBlank { "sub" },
            server = server.ifBlank { "HD-1" },
            watchUrl = watchUrl,
            posterUrl = posterUrl.ifBlank { prev?.posterUrl.orEmpty() },
            totalSegments = prev?.totalSegments ?: 0,
            downloadedSegments = prev?.downloadedSegments ?: 0,
            totalBytes = prev?.totalBytes ?: 0L,
            pinned = pin || (prev?.pinned == true),
            isDownloading = prev?.isDownloading ?: false,
            savedAt = System.currentTimeMillis()
        )
        if (posterUrl.startsWith("http")) {
            scope.launch { cachePosterPersistently(posterUrl) }
        }
        offlineEngine.registerEpisode(
            episodeKey = cleanKey,
            slug = slug.ifBlank { cleanKey.substringBefore(":") },
            title = title.ifBlank { slug.ifBlank { cleanKey } },
            ep = ep.ifBlank { "1" },
            lang = lang.ifBlank { "sub" },
            server = server.ifBlank { "HD-1" },
            watchUrl = watchUrl,
            posterUrl = posterUrl.ifBlank { prev?.posterUrl.orEmpty() }
        )
        val subSnap = lastSubtitleUrl
        if (subSnap.startsWith("http") && (activeEpisodeKey.isBlank() || activeEpisodeKey.equals(cleanKey, ignoreCase = true))) {
            cacheSubtitleUrlForEpisode(cleanKey, subSnap, lastSubtitleReferer)
        }
        val resolvedSlug = slug.ifBlank { cleanKey.substringBefore(":") }
        val resolvedEp = ep.ifBlank { "1" }
        val resolvedTitle = title.ifBlank { resolvedSlug }
        val originHost = runCatching {
            val u = URI(watchUrl)
            if (!u.host.isNullOrBlank()) "${u.scheme ?: "https"}://${u.host}" else "https://reanime.cz"
        }.getOrDefault("https://reanime.cz")
        if (downloadCacheExtras) {
            scope.launch {
                fetchAndCacheOfflineExtras(cleanKey, resolvedSlug, resolvedEp, resolvedTitle, originHost)
            }
        }
        scheduleIndexSave()
    }

    private fun fetchAndCacheOfflineExtras(
        episodeKey: String,
        slug: String,
        ep: String,
        title: String,
        originHost: String
    ) {
        if (slug.isBlank()) return
        val epNum = ep.toIntOrNull() ?: 1
        // 1. Fetch episode comments directly from Re:ANIME API
        runCatching {
            val cFile = File(metadataDir, "ep_${cacheKey(episodeKey)}_comments.json")
            if (!cFile.exists() || cFile.length() < 40L) {
                val raw = downloadBytes("$originHost/api/v1/anime/comments/$slug/$epNum?page=1&sort=new", null)?.toString(Charsets.UTF_8).orEmpty()
                if (raw.startsWith("{")) {
                    val rootObj = JSONObject(raw)
                    val arr = rootObj.optJSONArray("comments")
                    if (arr != null && arr.length() > 0) {
                        val outArr = JSONArray()
                        for (i in 0 until minOf(arr.length(), 25)) {
                            val c = arr.optJSONObject(i) ?: continue
                            val body = c.optString("content", c.optString("body", c.optString("text", ""))).trim()
                            if (body.isEmpty()) continue
                            outArr.put(JSONObject().apply {
                                put("author", c.optString("author_display_name", "").ifBlank { c.optString("author", "User") })
                                put("rank", c.optString("author_rank", ""))
                                put("timeAgo", c.optString("created_at", c.optString("timeAgo", "")))
                                put("body", body)
                                put("likes", c.optInt("likes", c.optInt("like_count", 0)))
                            })
                        }
                        if (outArr.length() > 0) {
                            val wrapped = JSONObject().apply {
                                put("totalCount", maxOf(rootObj.optInt("total", outArr.length()), outArr.length()))
                                put("comments", outArr)
                            }
                            cFile.writeText(wrapped.toString(), Charsets.UTF_8)
                            logger.log("META", "Cached ${outArr.length()} offline comments for $episodeKey")
                        }
                    }
                }
            }
        }
        // 2. Fetch anime synopsis/genres/MAL ID via AniList + real per-episode thumbnails via Re:ANIME /api/thumbnails
        runCatching {
            val cleanTitle = cleanAnimeTitle(title, slug)
            val queryJson = JSONObject().apply {
                put("query", "query(${'$'}s:String){Media(search:${'$'}s,type:ANIME){idMal title{english romaji} description(asHtml:false) genres episodes duration status season seasonYear coverImage{extraLarge large} bannerImage studios(isMain:true){nodes{name}}}}")
                put("variables", JSONObject().put("s", cleanTitle))
            }.toString()
            val conn = (URL("https://graphql.anilist.co").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            val aniBody = try {
                conn.outputStream.use { it.write(queryJson.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().readText() else ""
            } finally {
                conn.disconnect()
            }
            if (aniBody.startsWith("{")) {
                val media = JSONObject(aniBody).optJSONObject("data")?.optJSONObject("Media")
                if (media != null) {
                    val malId = media.optInt("idMal", 0)
                    val metaObj = JSONObject().apply {
                        put("slug", slug)
                        val tObj = media.optJSONObject("title")
                        val eng = tObj?.optString("english", "").orEmpty().takeIf { it != "null" }.orEmpty()
                        val rom = tObj?.optString("romaji", "").orEmpty().takeIf { it != "null" }.orEmpty()
                        if (eng.isNotBlank()) put("title", eng) else if (rom.isNotBlank()) put("title", rom)
                        if (rom.isNotBlank()) put("romaji", rom)
                        val desc = media.optString("description", "").replace(Regex("<[^>]+>"), "").trim()
                        if (desc.isNotBlank() && desc != "null") put("synopsis", desc)
                        media.optJSONArray("genres")?.let { if (it.length() > 0) put("genres", it) }
                        val eps = media.optInt("episodes", 0)
                        if (eps > 0) put("totalEpisodes", eps)
                        val dur = media.optInt("duration", 0)
                        if (dur > 0) put("duration", "${dur}m")
                        media.optString("status", "").takeIf { it.isNotBlank() && it != "null" }?.let { put("status", it) }
                        val sn = media.optString("season", "").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                        val sy = media.optInt("seasonYear", 0)
                        if (sn.isNotBlank() && sy > 0) put("season", "$sn $sy")
                        val cov = media.optJSONObject("coverImage")
                        val pUrl = cov?.optString("extraLarge", "").orEmpty().ifBlank { cov?.optString("large", "").orEmpty() }
                        if (pUrl.startsWith("http")) put("posterUrl", pUrl)
                        val bUrl = media.optString("bannerImage", "")
                        if (bUrl.startsWith("http")) put("bannerUrl", bUrl)
                        val stNode = media.optJSONObject("studios")?.optJSONArray("nodes")?.optJSONObject(0)
                        stNode?.optString("name", "")?.takeIf { it.isNotBlank() }?.let { put("studio", it) }
                    }
                    if (malId > 0) {
                        runCatching {
                            val tRaw = downloadBytes("$originHost/api/thumbnails/$malId?mal=$malId", null)?.toString(Charsets.UTF_8).orEmpty()
                            if (tRaw.startsWith("{")) {
                                val thumbs = JSONObject(tRaw).optJSONObject("thumbnails")
                                if (thumbs != null) {
                                    val targetFile = File(metadataDir, "anime_${cacheKey(slug).take(24)}_meta.json")
                                    val existingEps = if (targetFile.exists()) {
                                        runCatching { JSONObject(targetFile.readText()).optJSONArray("episodes") }.getOrNull()
                                    } else null
                                    val epMap = linkedMapOf<Int, JSONObject>()
                                    if (existingEps != null) {
                                        for (i in 0 until existingEps.length()) {
                                            val eo = existingEps.optJSONObject(i) ?: continue
                                            val n = eo.optInt("ep", 0)
                                            if (n > 0) epMap[n] = eo
                                        }
                                    }
                                    val thumbForEp = thumbs.optString(epNum.toString(), "")
                                    if (thumbForEp.startsWith("http")) {
                                        val entry = epMap[epNum] ?: JSONObject().put("ep", epNum)
                                        entry.put("thumbnail", thumbForEp)
                                        epMap[epNum] = entry
                                        cachePosterPersistently(thumbForEp)
                                        logger.log("META", "Cached episode $epNum thumbnail for $slug")
                                    }
                                    if (epMap.isNotEmpty()) {
                                        val mergedEps = JSONArray()
                                        epMap.keys.sorted().forEach { k -> mergedEps.put(epMap[k]) }
                                        metaObj.put("episodes", mergedEps)
                                    }
                                }
                            }
                        }
                    }
                    saveOfflineMetadata(slug, episodeKey, ep, metaObj.toString(), "")
                }
            }
        }
    }

    private fun cachePosterPersistently(url: String) {
        runCatching {
            val hash = cacheKey(url).take(24)
            val f = File(postersDir, "$hash.img")
            if (f.exists() && f.length() > 0L) return
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            try {
                if (conn.responseCode in 200..299) {
                    conn.inputStream.use { inp -> f.outputStream().use { out -> inp.copyTo(out) } }
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    fun getCachedPosterFile(url: String): File? {
        if (url.isBlank()) return null
        val hash = cacheKey(url).take(24)
        val f = File(postersDir, "$hash.img")
        return if (f.exists() && f.length() > 0L) f else null
    }

    fun saveOfflineMetadata(
        slug: String,
        episodeKey: String,
        ep: String,
        animeJson: String,
        commentsJson: String
    ) {
        val cleanSlug = slug.trim()
        val cleanEpKey = episodeKey.trim()
        scope.launch {
            if (cleanSlug.isNotBlank() && animeJson.isNotBlank()) {
                runCatching {
                    val incoming = JSONObject(animeJson)
                    val target = File(metadataDir, "anime_${cacheKey(cleanSlug).take(24)}_meta.json")
                    val merged = if (target.exists() && target.length() > 0L) {
                        runCatching { JSONObject(target.readText()) }.getOrDefault(JSONObject())
                    } else {
                        JSONObject()
                    }
                    fun putIfNonEmpty(key: String) {
                        val v = incoming.optString(key).trim()
                        if (v.isNotEmpty()) merged.put(key, v)
                    }
                    putIfNonEmpty("slug")
                    putIfNonEmpty("title")
                    putIfNonEmpty("romaji")
                    putIfNonEmpty("posterUrl")
                    putIfNonEmpty("bannerUrl")
                    putIfNonEmpty("synopsis")
                    putIfNonEmpty("studio")
                    putIfNonEmpty("aired")
                    putIfNonEmpty("status")
                    putIfNonEmpty("type")
                    putIfNonEmpty("duration")
                    putIfNonEmpty("season")
                    val tot = incoming.optInt("totalEpisodes", 0)
                    if (tot > merged.optInt("totalEpisodes", 0)) merged.put("totalEpisodes", tot)
                    val gArr = incoming.optJSONArray("genres")
                    if (gArr != null && gArr.length() > 0) merged.put("genres", gArr)
                    val epArr = incoming.optJSONArray("episodes")
                    val prevEpArr = merged.optJSONArray("episodes")
                    if (epArr != null && epArr.length() >= (prevEpArr?.length() ?: 0) && epArr.length() > 0) {
                        merged.put("episodes", epArr)
                    }
                    merged.put("updatedAt", System.currentTimeMillis())
                    target.writeText(merged.toString())

                    val pUrl = merged.optString("posterUrl")
                    if (pUrl.startsWith("http")) cachePosterPersistently(pUrl)
                    val bUrl = merged.optString("bannerUrl")
                    if (bUrl.startsWith("http")) cachePosterPersistently(bUrl)
                    val epNumInt = ep.toIntOrNull()
                    if (epNumInt != null) {
                        val eArr = merged.optJSONArray("episodes")
                        if (eArr != null) {
                            for (i in 0 until eArr.length()) {
                                val eo = eArr.optJSONObject(i) ?: continue
                                if (eo.optInt("ep", -1) == epNumInt) {
                                    val tUrl = eo.optString("thumbnail", "")
                                    if (tUrl.startsWith("http")) cachePosterPersistently(tUrl)
                                    break
                                }
                            }
                        }
                    }
                }
            }
            if (cleanEpKey.isNotBlank() && commentsJson.isNotBlank()) {
                runCatching {
                    val target = File(metadataDir, "ep_${cacheKey(cleanEpKey)}_comments.json")
                    target.writeText(commentsJson)
                }
            }
        }
    }

    fun loadOfflineAnimeMeta(slug: String, fallback: EpisodeDownloadMeta? = null): OfflineAnimeMeta {
        val cleanSlug = slug.trim().ifBlank { fallback?.slug.orEmpty() }
        val file = if (cleanSlug.isNotBlank()) File(metadataDir, "anime_${cacheKey(cleanSlug).take(24)}_meta.json") else null
        val obj = if (file != null && file.exists() && file.length() > 0L) {
            runCatching { JSONObject(file.readText()) }.getOrNull()
        } else null

        val posterUrl = obj?.optString("posterUrl").orEmpty().ifBlank { fallback?.posterUrl.orEmpty() }
        val bannerUrl = obj?.optString("bannerUrl").orEmpty()
        val genres = mutableListOf<String>()
        obj?.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val g = arr.optString(i).trim()
                if (g.isNotEmpty()) genres.add(g)
            }
        }
        val episodes = mutableListOf<OfflineEpisodeItem>()
        obj?.optJSONArray("episodes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val n = o.optInt("ep", 0)
                if (n > 0) {
                    val thumbUrl = o.optString("thumbnail", "")
                    episodes.add(
                        OfflineEpisodeItem(
                            ep = n,
                            title = o.optString("title", ""),
                            synopsis = o.optString("synopsis", ""),
                            airDate = o.optString("airDate", ""),
                            thumbnailUrl = thumbUrl,
                            thumbnailFile = getCachedPosterFile(thumbUrl),
                            isFiller = o.optBoolean("isFiller", false)
                        )
                    )
                }
            }
        }
        val fallbackTitle = fallback?.title.orEmpty().ifBlank { cleanSlug.replace('-', ' ') }
        return OfflineAnimeMeta(
            slug = cleanSlug,
            title = obj?.optString("title").orEmpty().ifBlank { fallbackTitle },
            romaji = obj?.optString("romaji").orEmpty(),
            posterUrl = posterUrl,
            bannerUrl = bannerUrl,
            posterFile = getCachedPosterFile(posterUrl),
            bannerFile = getCachedPosterFile(bannerUrl),
            synopsis = obj?.optString("synopsis").orEmpty(),
            studio = obj?.optString("studio").orEmpty(),
            aired = obj?.optString("aired").orEmpty(),
            status = obj?.optString("status").orEmpty(),
            type = obj?.optString("type").orEmpty().ifBlank { "TV" },
            duration = obj?.optString("duration").orEmpty().ifBlank { "24 min" },
            season = obj?.optString("season").orEmpty(),
            totalEpisodes = maxOf(obj?.optInt("totalEpisodes", 0) ?: 0, episodes.size),
            genres = genres,
            episodes = episodes
        )
    }

    fun loadOfflineEpisodeDetails(episodeKey: String): OfflineEpisodeDetails {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return OfflineEpisodeDetails()
        val epHash = cacheKey(cleanKey)
        var totalComments = 0
        var introStart: Double? = null
        var introEnd: Double? = null
        var outroStart: Double? = null
        var outroEnd: Double? = null
        val comments = mutableListOf<OfflineCommentItem>()

        val cFile = File(metadataDir, "ep_${epHash}_comments.json")
        if (cFile.exists() && cFile.length() > 0L) {
            runCatching {
                val obj = JSONObject(cFile.readText())
                totalComments = obj.optInt("totalCount", 0)
                val chapters = obj.optJSONObject("chapters")
                if (chapters != null) {
                    if (chapters.has("introStart")) introStart = chapters.optDouble("introStart").takeIf { !it.isNaN() && it >= 0.0 }
                    if (chapters.has("introEnd")) introEnd = chapters.optDouble("introEnd").takeIf { !it.isNaN() && it > 0.0 }
                    if (chapters.has("outroStart")) outroStart = chapters.optDouble("outroStart").takeIf { !it.isNaN() && it >= 0.0 }
                    if (chapters.has("outroEnd")) outroEnd = chapters.optDouble("outroEnd").takeIf { !it.isNaN() && it > 0.0 }
                }
                obj.optJSONArray("comments")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val body = o.optString("body").trim()
                        if (body.isNotEmpty()) {
                            comments.add(
                                OfflineCommentItem(
                                    author = o.optString("author", "User"),
                                    rank = o.optString("rank", ""),
                                    timeAgo = o.optString("timeAgo", ""),
                                    body = body,
                                    likes = o.optInt("likes", 0)
                                )
                            )
                        }
                    }
                }
            }
        }

        val exFile = File(metadataDir, "ep_${epHash}_extras.json")
        if (exFile.exists() && exFile.length() > 0L) {
            runCatching {
                val ex = JSONObject(exFile.readText())
                val iS = ex.optDouble("introStart", -1.0)
                val iE = ex.optDouble("introEnd", -1.0)
                val oS = ex.optDouble("outroStart", -1.0)
                val oE = ex.optDouble("outroEnd", -1.0)
                if (iS >= 0.0) introStart = iS
                if (iE > 0.0) introEnd = iE
                if (oS >= 0.0) outroStart = oS
                if (oE > 0.0) outroEnd = oE
            }
        }

        val subs = mutableListOf<OfflineSubtitleTrack>()
        val manifestFile = File(metadataDir, "ep_${epHash}_subs_manifest.json")
        if (manifestFile.exists() && manifestFile.length() > 0L) {
            runCatching {
                val arr = JSONArray(manifestFile.readText())
                val seenHashes = HashSet<String>()
                val seenLabels = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val fn = o.optString("file").trim()
                    val rawLbl = o.optString("label", "Subtitles").trim().ifBlank { "Subtitles" }
                    val sf = File(metadataDir, fn)
                    if (fn.isBlank() || !sf.exists() || sf.length() <= 12L) continue
                    val cleanedLabel = rawLbl
                        .replace(Regex("""\s*\(Track\s*\d+[^)]*\)""", RegexOption.IGNORE_CASE), "")
                        .replace(Regex("""\s*\(ASS\)\s*\(ASS\)""", RegexOption.IGNORE_CASE), " (ASS)")
                        .replace(Regex("""[+\-]+\s*$"""), "")
                        .replace(Regex("""\s{2,}"""), " ")
                        .trim()
                        .ifBlank { "Subtitles" }
                    val contentHash = runCatching {
                        val md = MessageDigest.getInstance("SHA-256")
                        sf.inputStream().use { inp ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = inp.read(buf)
                                if (n <= 0) break
                                md.update(buf, 0, n)
                            }
                        }
                        md.digest().joinToString("") { "%02x".format(it) }
                    }.getOrDefault(sf.name)
                    if (!seenHashes.add(contentHash)) continue
                    val normLblKey = cleanedLabel.lowercase()
                    val finalLabel = if (seenLabels.add(normLblKey)) {
                        cleanedLabel
                    } else {
                        val suffix = if (sf.name.endsWith(".ass", ignoreCase = true) && !cleanedLabel.contains("(ASS)", ignoreCase = true)) {
                            "$cleanedLabel (ASS)"
                        } else {
                            "$cleanedLabel (${seenLabels.size + 1})"
                        }
                        seenLabels.add(suffix.lowercase())
                        suffix
                    }
                    subs.add(OfflineSubtitleTrack(finalLabel, sf))
                }
            }
        }
        if (subs.isEmpty()) {
            val single = getOfflineSubtitleFile(cleanKey)
            if (single != null) subs.add(OfflineSubtitleTrack("English", single))
        }

        val resumeMs = loadEpisodeResumePosition(cleanKey)
        return OfflineEpisodeDetails(
            totalCommentCount = maxOf(totalComments, comments.size),
            introStartSec = introStart,
            introEndSec = introEnd,
            outroStartSec = outroStart,
            outroEndSec = outroEnd,
            subtitles = subs.sortedWith(compareBy<OfflineSubtitleTrack> {
                val l = it.label.lowercase()
                if (l.contains("english") || l == "eng" || l.startsWith("en ")) 0 else 1
            }),
            resumePositionMs = resumeMs,
            comments = comments
        )
    }

    fun saveEpisodeResumePosition(episodeKey: String, posMs: Long) {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return
        scope.launch {
            runCatching {
                File(metadataDir, "ep_${cacheKey(cleanKey)}_resume.txt").writeText(posMs.coerceAtLeast(0L).toString())
            }
        }
    }

    fun loadEpisodeResumePosition(episodeKey: String): Long {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return 0L
        return runCatching {
            val f = File(metadataDir, "ep_${cacheKey(cleanKey)}_resume.txt")
            if (f.exists()) f.readText().trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L else 0L
        }.getOrDefault(0L)
    }

    fun saveEpisodeAudioTracks(episodeKey: String, tracksArray: JSONArray?, referer: String?) {
        if (tracksArray == null || tracksArray.length() < 2) return
        val cleanKey = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (cleanKey.isBlank()) return
        val renditions = mutableListOf<HlsAudioRendition>()
        for (i in 0 until tracksArray.length()) {
            val o = tracksArray.optJSONObject(i) ?: continue
            val u = o.optString("url", "").trim()
            if (!u.startsWith("http", ignoreCase = true)) continue
            val name = o.optString("name", "").trim().ifBlank { "Audio ${i + 1}" }
            val lang = o.optString("lang", "und").trim().ifBlank { "und" }
            val isDef = o.optBoolean("isDefault", i == 0)
            if (renditions.none { it.uri == u }) {
                renditions.add(HlsAudioRendition(name, lang, u, isDef, referer))
            }
        }
        if (renditions.size >= 2) {
            audioRenditionsByEpisode[cleanKey] = renditions
            persistAudioRenditions(cleanKey, renditions)
            logger.log("HLS", "Captured ${renditions.size} audio tracks via window.Hls for $cleanKey: ${renditions.joinToString { it.name }}")
        }
    }

    private val inFlightFontNames = ConcurrentHashMap.newKeySet<String>()

    fun cacheCustomSubtitleFonts(fontUrls: List<String>, referer: String?, episodeKey: String = activeEpisodeKey) {
        if (fontUrls.isEmpty()) return
        if (downloadSubsMode == SitePrefs.DL_SUBS_NONE) return
        val cleanEpKey = episodeKey.trim()
        scope.launch {
            val globalFontDir = File(appContext.filesDir, "mpv_fonts").apply { mkdirs() }
            val epFontDir = if (cleanEpKey.isNotBlank()) {
                File(offlineEngine.episodeDirFor(cleanEpKey), "fonts").apply { mkdirs() }
            } else null
            for (rawUrl in fontUrls.distinct()) {
                val u = rawUrl.trim()
                if (!u.startsWith("http")) continue
                val cleanName = u.substringBefore("?").substringAfterLast("/").replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                val lowerClean = cleanName.lowercase(Locale.US)
                if (!lowerClean.endsWith(".ttf") && !lowerClean.endsWith(".otf") &&
                    !lowerClean.endsWith(".woff") && !lowerClean.endsWith(".woff2")
                ) continue
                val epDest = epFontDir?.let { File(it, lowerClean) }
                if (epDest != null && epDest.exists() && epDest.length() > 1_024L) continue
                val globalDest = File(globalFontDir, lowerClean)
                val legacyGlobal = if (cleanName != lowerClean) File(globalFontDir, cleanName) else null
                val existingGlobal = when {
                    globalDest.exists() && globalDest.length() > 1_024L -> globalDest
                    legacyGlobal != null && legacyGlobal.exists() && legacyGlobal.length() > 1_024L -> legacyGlobal
                    else -> null
                }
                if (existingGlobal != null) {
                    if (epDest != null) {
                        runCatching {
                            existingGlobal.copyTo(epDest, overwrite = true)
                            if (lowerClean.endsWith(".woff")) unpackWoff1ToSfnt(epDest)
                        }
                    }
                    continue
                }
                if (!inFlightFontNames.add(lowerClean)) continue
                try {
                    runCatching {
                        val conn = (URL(u).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 8_000
                            readTimeout = 15_000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "Mozilla/5.0")
                            if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
                        }
                        try {
                            if (conn.responseCode in 200..299) {
                                val tmpFont = File(globalFontDir, "$lowerClean.tmp")
                                conn.inputStream.use { inp -> tmpFont.outputStream().use { out -> inp.copyTo(out) } }
                                if (tmpFont.length() > 1_024L) {
                                    if (!tmpFont.renameTo(globalDest)) {
                                        tmpFont.copyTo(globalDest, overwrite = true)
                                        tmpFont.delete()
                                    }
                                    logger.log("HLS", "Cached ASS font: ${globalDest.name} (${globalDest.length() / 1024} KB)")
                                    if (epDest != null) {
                                        runCatching { globalDest.copyTo(epDest, overwrite = true) }
                                    }
                                    if (lowerClean.endsWith(".woff")) {
                                        unpackWoff1ToSfnt(globalDest)?.let { unpacked ->
                                            if (epFontDir != null) {
                                                runCatching { unpacked.copyTo(File(epFontDir, unpacked.name), overwrite = true) }
                                            }
                                            logger.log("HLS", "Unpacked WOFF1 font for libass: ${unpacked.name} (${unpacked.length() / 1024} KB)")
                                        }
                                    }
                                } else {
                                    tmpFont.delete()
                                }
                            }
                        } finally {
                            conn.disconnect()
                        }
                    }
                } finally {
                    inFlightFontNames.remove(lowerClean)
                }
            }
        }
    }

    /** Unpacks a WOFF 1.0 (`wOFF`) container into raw SFNT (`.ttf`/`.otf`) so libass renders it natively. */
    private fun unpackWoff1ToSfnt(woffFile: File): File? {
        if (!woffFile.exists() || woffFile.length() < 44L || woffFile.length() > 12L * 1024L * 1024L) return null
        val bytes = runCatching { woffFile.readBytes() }.getOrNull() ?: return null
        if (bytes.size < 44) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        if (bb.int != 0x774F4646) return null // "wOFF"
        val flavor = bb.int
        bb.int // totalLength
        val numTables = bb.short.toInt() and 0xFFFF
        bb.short // reserved
        val totalSfntSize = bb.int.toLong() and 0xFFFFFFFFL
        if (numTables <= 0 || numTables > 128 || totalSfntSize !in 16L..(16L * 1024L * 1024L)) return null
        if (44 + numTables * 20 > bytes.size) return null

        data class WoffEntry(val tag: Int, val offset: Int, val compLen: Int, val origLen: Int, val origChecksum: Int)
        val entries = ArrayList<WoffEntry>(numTables)
        for (i in 0 until numTables) {
            val tag = bb.int
            val off = bb.int
            val cLen = bb.int
            val oLen = bb.int
            val chk = bb.int
            if (off < 44 || cLen <= 0 || oLen <= 0 || oLen > 12 * 1024 * 1024 || off.toLong() + cLen.toLong() > bytes.size) return null
            entries.add(WoffEntry(tag, off, cLen, oLen, chk))
        }

        val sfntHeaderSize = 12 + numTables * 16
        val out = java.io.ByteArrayOutputStream(totalSfntSize.toInt().coerceAtLeast(sfntHeaderSize))
        val hdr = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        val entrySelector = 31 - Integer.numberOfLeadingZeros(numTables)
        val searchRange = (1 shl entrySelector) * 16
        val rangeShift = numTables * 16 - searchRange
        hdr.putInt(flavor)
        hdr.putShort(numTables.toShort())
        hdr.putShort(searchRange.toShort())
        hdr.putShort(entrySelector.toShort())
        hdr.putShort(rangeShift.toShort())
        out.write(hdr.array())

        val tableDataChunks = ArrayList<ByteArray>(numTables)
        var curOffset = sfntHeaderSize
        val dirBuf = ByteBuffer.allocate(numTables * 16).order(ByteOrder.BIG_ENDIAN)
        for (e in entries) {
            val rawTable = if (e.compLen < e.origLen) {
                val inflater = Inflater()
                try {
                    inflater.setInput(bytes, e.offset, e.compLen)
                    val dst = ByteArray(e.origLen)
                    if (inflater.inflate(dst) != e.origLen) return null
                    dst
                } finally {
                    inflater.end()
                }
            } else {
                bytes.copyOfRange(e.offset, e.offset + e.origLen)
            }
            tableDataChunks.add(rawTable)
            dirBuf.putInt(e.tag)
            dirBuf.putInt(e.origChecksum)
            dirBuf.putInt(curOffset)
            dirBuf.putInt(e.origLen)
            curOffset += (e.origLen + 3) and 3.inv()
        }
        out.write(dirBuf.array())
        val pad = ByteArray(3)
        for (chunk in tableDataChunks) {
            out.write(chunk)
            val rem = chunk.size and 3
            if (rem != 0) out.write(pad, 0, 4 - rem)
        }

        val outExt = if (flavor == 0x4F54544F) "otf" else "ttf"
        val outFile = File(woffFile.parentFile, "${woffFile.nameWithoutExtension}.$outExt")
        outFile.writeBytes(out.toByteArray())
        return outFile
    }

    private fun isPgsSupBytes(url: String, rawBytes: ByteArray): Boolean =
        url.substringBefore("?").endsWith(".sup", ignoreCase = true) &&
            rawBytes.size >= 2 &&
            rawBytes[0] == 'P'.code.toByte() &&
            rawBytes[1] == 'G'.code.toByte()

    private fun savePgsSupFiles(cleanKey: String, epHash: String, subSuffix: String, rawBytes: ByteArray): String {
        val fn = "ep_${epHash}_sub_${subSuffix}.sup"
        File(metadataDir, fn).writeBytes(rawBytes)
        runCatching {
            val epSubDir = File(offlineEngine.episodeDirFor(cleanKey), "subs").apply { mkdirs() }
            File(epSubDir, "sub_${subSuffix}.sup").writeBytes(rawBytes)
        }
        return fn
    }

    fun saveEpisodeStreamExtras(
        episodeKey: String,
        tracksArray: JSONArray?,
        introStart: Double,
        introEnd: Double,
        outroStart: Double,
        outroEnd: Double,
        referer: String?
    ) {
        val cleanKey = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (cleanKey.isBlank()) return
        val epHash = cacheKey(cleanKey)
        val subJob = scope.launch {
            val validInIntro = introStart >= 0.0 && introEnd > introStart
            val validInOutro = outroStart >= 0.0 && outroEnd > outroStart
            if (validInIntro || validInOutro) {
                runCatching {
                    val target = File(metadataDir, "ep_${epHash}_extras.json")
                    val existing = if (target.exists()) runCatching { JSONObject(target.readText()) }.getOrNull() else null
                    val oldIntroS = existing?.optDouble("introStart", -1.0) ?: -1.0
                    val oldIntroE = existing?.optDouble("introEnd", -1.0) ?: -1.0
                    val oldOutroS = existing?.optDouble("outroStart", -1.0) ?: -1.0
                    val oldOutroE = existing?.optDouble("outroEnd", -1.0) ?: -1.0
                    val mergedIntroS = if (validInIntro) introStart else oldIntroS
                    val mergedIntroE = if (validInIntro) introEnd else oldIntroE
                    val mergedOutroS = if (validInOutro) outroStart else oldOutroS
                    val mergedOutroE = if (validInOutro) outroEnd else oldOutroE
                    val obj = JSONObject().apply {
                        put("introStart", mergedIntroS)
                        put("introEnd", mergedIntroE)
                        put("outroStart", mergedOutroS)
                        put("outroEnd", mergedOutroE)
                    }
                    val tmp = File(metadataDir, "ep_${epHash}_extras.json.tmp")
                    tmp.writeText(obj.toString())
                    if (!tmp.renameTo(target)) {
                        target.writeText(obj.toString())
                        tmp.delete()
                    }
                }
            }
            if (tracksArray != null && tracksArray.length() > 0) {
                val headers = mutableMapOf<String, String>()
                if (!referer.isNullOrBlank()) headers["Referer"] = referer
                val srtRx = Regex("""\d{2}:\d{2}:\d{2},\d{3}\s*-->\s*\d{2}:\d{2}:\d{2},\d{3}""")
                val trackSpecs = ArrayList<Triple<Int, String, String>>(tracksArray.length())
                for (i in 0 until tracksArray.length()) {
                    val item = tracksArray.optJSONObject(i) ?: continue
                    val u = item.optString("url").trim()
                    val lbl = item.optString("label", "Subtitles ${i + 1}").trim().ifBlank { "Subtitles ${i + 1}" }
                    if (u.startsWith("http")) trackSpecs.add(Triple(i, u, lbl))
                }
                val fetchedPairs = ArrayList<Pair<String, String>>()
                for (batch in trackSpecs.chunked(4)) {
                    val jobs = batch.map { (i, u, lbl) ->
                        async<Pair<String, String>?>(Dispatchers.IO) {
                            try {
                                val rawBytes = downloadBytes(u, headers) ?: return@async null
                                if (rawBytes.size < 16 || rawBytes.size > 24 * 1024 * 1024) return@async null
                                if (isPgsSupBytes(u, rawBytes)) {
                                    return@async Pair(lbl, savePgsSupFiles(cleanKey, epHash, i.toString(), rawBytes))
                                }
                                if (rawBytes.size > 6 * 1024 * 1024) return@async null
                                val text = String(rawBytes, Charsets.UTF_8).replace("\uFEFF", "")
                                if (text.contains("#xywh=", ignoreCase = true)) return@async null
                                val isAss = text.contains("[Events]", ignoreCase = true) || text.contains("Dialogue:", ignoreCase = true)
                                val isVtt = text.trimStart().startsWith("WEBVTT", ignoreCase = true)
                                val isSrt = srtRx.containsMatchIn(text)
                                if (!isAss && !isVtt && !isSrt) return@async null
                                val ext = when {
                                    isAss -> "ass"
                                    isVtt -> "vtt"
                                    else -> "srt"
                                }
                                if (text.length > 20) {
                                    val fn = "ep_${epHash}_sub_$i.$ext"
                                    File(metadataDir, fn).writeText(text, Charsets.UTF_8)
                                    runCatching {
                                        val epSubDir = File(offlineEngine.episodeDirFor(cleanKey), "subs").apply { mkdirs() }
                                        File(epSubDir, "sub_$i.$ext").writeText(text, Charsets.UTF_8)
                                    }
                                    Pair(lbl, fn)
                                } else null
                            } catch (_: Throwable) {
                                null
                            }
                        }
                    }
                    for (job in jobs) {
                        job.await()?.let { fetchedPairs.add(it) }
                    }
                }
                if (fetchedPairs.isNotEmpty()) {
                    synchronized(subManifestLock) {
                        runCatching {
                            val manifestFile = File(metadataDir, "ep_${epHash}_subs_manifest.json")
                            val merged = if (manifestFile.exists() && manifestFile.length() > 2L) {
                                runCatching { JSONArray(manifestFile.readText(Charsets.UTF_8)) }.getOrDefault(JSONArray())
                            } else JSONArray()
                            val existingFiles = HashSet<String>()
                            for (k in 0 until merged.length()) {
                                merged.optJSONObject(k)?.optString("file")?.takeIf { it.isNotBlank() }?.let { existingFiles.add(it) }
                            }
                            fetchedPairs.forEach { (lbl, fn) ->
                                if (existingFiles.add(fn)) {
                                    merged.put(JSONObject().apply {
                                        put("label", lbl)
                                        put("file", fn)
                                    })
                                }
                            }
                            manifestFile.writeText(merged.toString(), Charsets.UTF_8)
                        }
                    }
                }
            }
        }
        pendingSubtitleJobs[cleanKey] = subJob
        subJob.invokeOnCompletion { pendingSubtitleJobs.remove(cleanKey, subJob) }
    }

    fun getDownloadedEpisodesForSlug(slug: String): List<EpisodeDownloadMeta> {
        val cleanSlug = slug.trim()
        if (cleanSlug.isBlank()) return emptyList()
        return getEpisodeDownloads()
            .filter { it.slug.equals(cleanSlug, ignoreCase = true) || it.episodeKey.startsWith("$cleanSlug:") }
            .sortedBy { it.ep.toIntOrNull() ?: Int.MAX_VALUE }
    }

    fun getOfflineSubtitleFile(episodeKey: String): File? {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return null
        val epHash = cacheKey(cleanKey)
        return listOf("ass", "vtt", "srt", "sup")
            .map { ext -> File(metadataDir, "ep_${epHash}_subs.$ext") }
            .firstOrNull { it.exists() && it.length() > 12L }
    }

    private val subManifestLock = Any()
    data class HlsAudioRendition(
        val name: String,
        val language: String,
        val uri: String,
        val isDefault: Boolean,
        val referer: String?
    )

    private val pendingSubtitleJobs = ConcurrentHashMap<String, Job>()
    data class CapturedAudioTrackManifest(
        val name: String,
        val language: String,
        val trackUrl: String,
        val isDefault: Boolean,
        val segmentUrls: List<String>,
        val keyUrl: String?,
        val keyIvHex: String?,
        val keyB64: String?,
        val mediaSequence: Long,
        val referer: String?
    )

    private val audioRenditionsByEpisode = ConcurrentHashMap<String, List<HlsAudioRendition>>()
    private val extraAudioManifestsByEpisode = ConcurrentHashMap<String, MutableList<CapturedAudioTrackManifest>>()
    private val audioInventoryByEpisode = ConcurrentHashMap<String, AudioInventoryManifest>()
    private val extraAudioManifestsV2ByEpisode = ConcurrentHashMap<String, MutableList<CapturedAudioTrackManifestV2>>()

    @Volatile var onCaptureBarrierEvent: ((episodeKey: String, eventType: String, hlsInstanceId: String, detail: String, stageTimeoutMs: Long) -> Unit)? = null

    fun cacheSubtitleUrlForEpisode(episodeKey: String, subtitleUrl: String, referer: String? = null) {
        val cleanUrl = subtitleUrl.trim()
        if (!cleanUrl.startsWith("http")) return
        val lower = cleanUrl.lowercase()
        if (lower.contains("thumb") || lower.contains("sprite") || lower.contains("storyboard") || lower.contains("bif")) return
        lastSubtitleUrl = cleanUrl
        if (!referer.isNullOrBlank()) lastSubtitleReferer = referer
        val cleanKey = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (cleanKey.isBlank()) return
        scope.launch {
            runCatching {
                val epHash = cacheKey(cleanKey)
                val urlHash = cacheKey(cleanUrl.substringBefore("?")).take(10)
                // Skip if this exact subtitle URL was already saved for this episode
                val existingFile = listOf("ass", "vtt", "srt", "sup")
                    .map { ext -> File(metadataDir, "ep_${epHash}_sub_${urlHash}.$ext") }
                    .firstOrNull { it.exists() && it.length() > 20L }
                if (existingFile != null) return@launch

                val headers = mutableMapOf<String, String>()
                if (!referer.isNullOrBlank()) headers["Referer"] = referer
                val rawBytes = downloadBytes(cleanUrl, headers) ?: return@launch
                if (rawBytes.size < 16 || rawBytes.size > 24 * 1024 * 1024) return@launch
                if (isPgsSupBytes(cleanUrl, rawBytes)) {
                    val fn = savePgsSupFiles(cleanKey, epHash, urlHash, rawBytes)
                    synchronized(subManifestLock) {
                        val manifestFile = File(metadataDir, "ep_${epHash}_subs_manifest.json")
                        val arr = if (manifestFile.exists() && manifestFile.length() > 2L) {
                            runCatching { JSONArray(manifestFile.readText(Charsets.UTF_8)) }.getOrDefault(JSONArray())
                        } else JSONArray()
                        var exists = false
                        for (i in 0 until arr.length()) {
                            if (arr.optJSONObject(i)?.optString("file") == fn) { exists = true; break }
                        }
                        if (!exists) {
                            arr.put(JSONObject().apply {
                                put("label", "PGS (SUP)")
                                put("file", fn)
                            })
                            manifestFile.writeText(arr.toString(), Charsets.UTF_8)
                        }
                    }
                    logger.log("HLS", "Cached raw PGS subtitle (.sup, ${rawBytes.size / 1024} KB) for $cleanKey")
                    return@launch
                }
                if (rawBytes.size > 4 * 1024 * 1024) return@launch
                val text = String(rawBytes, Charsets.UTF_8).replace("\uFEFF", "")
                if (text.contains("#xywh=", ignoreCase = true)) return@launch
                val isAss = text.contains("[Events]", ignoreCase = true) || text.contains("Dialogue:", ignoreCase = true)
                val isVtt = text.trimStart().startsWith("WEBVTT", ignoreCase = true)
                val isSrt = Regex("""\d{2}:\d{2}:\d{2},\d{3}\s*-->\s*\d{2}:\d{2}:\d{2},\d{3}""").containsMatchIn(text)
                if (!isAss && !isVtt && !isSrt) return@launch
                val ext = when {
                    isAss -> "ass"
                    isVtt -> "vtt"
                    else -> "srt"
                }
                if (text.length <= 20) return@launch

                val fn = "ep_${epHash}_sub_${urlHash}.$ext"
                File(metadataDir, fn).writeText(text, Charsets.UTF_8)
                runCatching {
                    val epSubDir = File(offlineEngine.episodeDirFor(cleanKey), "subs").apply { mkdirs() }
                    File(epSubDir, "sub_${urlHash}.$ext").writeText(text, Charsets.UTF_8)
                }

                // Infer clean human-readable label (Full vs Signs/Songs vs Language)
                val urlName = cleanUrl.substringBefore("?").substringAfterLast("/").lowercase()
                val label = when {
                    urlName.contains("sign") || urlName.contains("song") || (isAss && text.length < 12000) -> "English (Signs/Songs)"
                    urlName.contains("eng") || urlName.contains("en.") || urlName.contains("_en") -> "English"
                    urlName.contains("spa") || urlName.contains("es.") -> "Spanish"
                    urlName.contains("fre") || urlName.contains("fr.") -> "French"
                    urlName.contains("ger") || urlName.contains("de.") -> "German"
                    urlName.contains("ara") || urlName.contains("ar.") -> "Arabic"
                    urlName.contains("por") || urlName.contains("pt.") -> "Portuguese"
                    else -> if (isAss) "English (ASS)" else "English (${ext.uppercase()})"
                }

                // Merge cleanly into ep_<epHash>_subs_manifest.json without overwriting sibling tracks
                synchronized(subManifestLock) {
                    val manifestFile = File(metadataDir, "ep_${epHash}_subs_manifest.json")
                    val arr = if (manifestFile.exists() && manifestFile.length() > 2L) {
                        runCatching { JSONArray(manifestFile.readText(Charsets.UTF_8)) }.getOrDefault(JSONArray())
                    } else JSONArray()
                    var exists = false
                    for (i in 0 until arr.length()) {
                        if (arr.optJSONObject(i)?.optString("file") == fn) { exists = true; break }
                    }
                    if (!exists) {
                        arr.put(JSONObject().apply {
                            put("label", label)
                            put("file", fn)
                        })
                        manifestFile.writeText(arr.toString(), Charsets.UTF_8)
                    }
                }
                logger.log("HLS", "Cached raw subtitle ($label .$ext, ${text.length} chars) for $cleanKey")
            }
        }
    }

    fun exportDownloadsJson(refreshDiskStats: Boolean = true): String {
        val arr = JSONArray()
        getEpisodeDownloads(refreshDiskStats = refreshDiskStats).forEach { em ->
            val totalAnimeEps = totalEpsCacheBySlug.computeIfAbsent(em.slug) {
                runCatching { loadOfflineAnimeMeta(em.slug, em).episodes.size }.getOrDefault(0)
            }
            val (hasSubTrack, hasDubTrack, isMulti) = audioFlagsCacheByEpisode.computeIfAbsent(em.episodeKey) {
                val langLow = em.lang.lowercase(Locale.US)
                val renditions = runCatching { loadPersistedAudioRenditions(em.episodeKey) }.getOrDefault(emptyList())
                val multi = langLow.contains("multi") || renditions.size >= 2
                val dub = multi || langLow.contains("dub") || renditions.any { r ->
                    val lbl = "${r.name} ${r.language}".lowercase(Locale.US)
                    lbl.contains("eng") || lbl.contains("dub")
                }
                val sub = multi || langLow.contains("sub") || !dub || renditions.any { r ->
                    val lbl = "${r.name} ${r.language}".lowercase(Locale.US)
                    lbl.contains("jpn") || lbl.contains("jap") || lbl.contains("sub")
                }
                Triple(sub, dub, multi)
            }
            arr.put(
                JSONObject().apply {
                    put("episodeKey", em.episodeKey)
                    put("slug", em.slug)
                    put("title", em.title)
                    put("ep", em.ep)
                    put("lang", em.lang)
                    put("server", em.server)
                    put("watchUrl", em.watchUrl)
                    put("posterUrl", em.posterUrl)
                    val liveState = offlineEngine.progressMap.value[em.episodeKey]
                    val liveProg = liveState?.progress
                    val clampedPct = when {
                        liveProg != null -> (liveProg * 100f).toInt().coerceIn(0, 100)
                        em.totalSegments > 0 -> ((em.downloadedSegments * 100L) / em.totalSegments).toInt().coerceIn(0, 100)
                        else -> 0
                    }
                    put("totalSegments", em.totalSegments)
                    put("downloadedSegments", em.downloadedSegments.coerceAtMost(maxOf(em.totalSegments, em.downloadedSegments)))
                    put("progressPct", clampedPct)
                    if (!liveState?.stageLabel.isNullOrBlank()) put("stageLabel", liveState?.stageLabel)
                    put("totalBytes", em.totalBytes)
                    put("isDownloading", em.isDownloading)
                    put("hasSub", hasSubTrack)
                    put("hasDub", hasDubTrack)
                    put("isMultiAudio", isMulti)
                    put("totalAnimeEps", totalAnimeEps)
                }
            )
        }
        return arr.toString()
    }

    fun getEpisodeDownloads(refreshDiskStats: Boolean = true): List<EpisodeDownloadMeta> {
        val engine2 = offlineEngine.getEpisodes(refreshDiskStats = refreshDiskStats)
        val seenKeys = engine2.mapTo(HashSet()) { it.episodeKey }
        val out = ArrayList<EpisodeDownloadMeta>(engine2.size + episodeMetaByKey.size)
        out.addAll(engine2)

        // Include any legacy pre-v4.3.5 cached episodes not yet in Engine 2
        val segsByEp = metaByKey.values.groupBy { it.episodeKey }
        for ((epKey, meta) in episodeMetaByKey) {
            if (seenKeys.contains(epKey)) continue
            val segs = segsByEp[epKey].orEmpty()
            val bytes = segs.sumOf { it.sizeBytes }
            val dlCount = segs.size
            if (dlCount <= 0 && !hasOfflinePlaylist(epKey)) continue
            val total = maxOf(meta.totalSegments, dlCount)
            val activeList = activeEpisodeJobs[epKey]
            val running = activeList != null && activeList.any { it.isActive }
            out.add(
                meta.copy(
                    totalSegments = total,
                    downloadedSegments = dlCount,
                    totalBytes = bytes,
                    pinned = pinnedEpisodes.contains(epKey),
                    isDownloading = running
                )
            )
        }
        return out.sortedByDescending { it.savedAt }
    }

    private fun persistAudioRenditions(episodeKey: String, renditions: List<HlsAudioRendition>): Boolean {
        if (episodeKey.isBlank() || renditions.isEmpty()) return false
        invalidateExportMetaCache(episodeKey = episodeKey)
        return runCatching {
            val epDir = offlineEngine.episodeDirFor(episodeKey.trim())
            val arr = JSONArray()
            for (r in renditions) {
                arr.put(JSONObject().apply {
                    put("name", r.name)
                    put("language", r.language)
                    put("uri", r.uri)
                    put("isDefault", r.isDefault)
                    if (!r.referer.isNullOrBlank()) put("referer", r.referer)
                })
            }
            val ok = AudioCaptureUtils.writeJsonAtomically(File(epDir, "audio_renditions.json"), arr.toString())
            if (!ok) {
                logger.log("HLS", "Failed atomic write of audio_renditions.json for $episodeKey; previous file preserved", isError = true)
            }
            ok
        }.getOrDefault(false)
    }

    private fun loadPersistedAudioRenditions(episodeKey: String): List<HlsAudioRendition> {
        if (episodeKey.isBlank()) return emptyList()
        return runCatching {
            val epDir = offlineEngine.episodeDirFor(episodeKey.trim())
            val f = File(epDir, "audio_renditions.json")
            if (!f.exists() || f.length() < 2L) return@runCatching emptyList()
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            val out = mutableListOf<HlsAudioRendition>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uri = o.optString("uri", "").trim()
                if (!uri.startsWith("http", ignoreCase = true)) continue
                val name = o.optString("name", "").trim().ifBlank { "Audio ${i + 1}" }
                val lang = o.optString("language", "und").trim().ifBlank { "und" }
                val isDef = o.optBoolean("isDefault", i == 0)
                val ref = o.optString("referer", "").trim().ifBlank { null }
                if (out.none { it.uri == uri }) {
                    out.add(HlsAudioRendition(name, lang, uri, isDef, ref))
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    internal fun validateAndBindSessionLocked(cleanKey: String, generation: Long, hlsInstanceId: String): Boolean {
        val activeGen = offlineEngine.getEpisodeGeneration(cleanKey)
        val isCurr = if (generation > 0L) offlineEngine.isGenerationCurrent(cleanKey, generation) else activeGen == 0L
        return CaptureSessionValidator.validateAndBind(
            boundSessions = boundHlsSessionByEpisode,
            episodeKey = cleanKey,
            generation = generation,
            activeGeneration = activeGen,
            isCurrentGeneration = isCurr,
            hlsInstanceId = hlsInstanceId
        )
    }

    fun saveEpisodeAudioInventory(
        episodeKey: String,
        generation: Long,
        hlsInstanceId: String,
        inventoryFinalized: Boolean,
        tracksArray: JSONArray?,
        explicitArrayPresent: Boolean,
        selectedTrackId: Int,
        referer: String?,
        stageTimeoutMs: Long = 10_000L
    ): AudioInventoryManifest? {
        val cleanKey = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (cleanKey.isBlank()) return null
        val persistedManifest = offlineEngine.withEpisodeGenerationLock(cleanKey) {
            if (!validateAndBindSessionLocked(cleanKey, generation, hlsInstanceId)) return@withEpisodeGenerationLock null
            val prevRaw = audioInventoryByEpisode[cleanKey] ?: loadAudioInventory(cleanKey)
            val prev = if (prevRaw != null && generation > 0L && prevRaw.generation != generation) null else prevRaw
            val prevById = prev?.renditions?.associateBy { it.renditionId }.orEmpty()
            val records = mutableListOf<AudioRenditionRecord>()
            val seenIds = HashSet<String>()
            if (tracksArray != null) {
                for (i in 0 until tracksArray.length()) {
                    val o = tracksArray.optJSONObject(i) ?: continue
                    val uri = o.optString("url", "").trim()
                    val name = o.optString("name", "").trim().ifBlank { "Audio ${i + 1}" }
                    val lang = o.optString("lang", "und").trim().ifBlank { "und" }
                    val groupId = o.optString("groupId", "").trim()
                    val codec = o.optString("audioCodec", "").trim()
                    val hlsId = o.optInt("id", i)
                    val isDef = o.optBoolean("isDefault", false)
                    val isSel = o.optBoolean("isSelected", hlsId == selectedTrackId)
                    val validUri = uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true)
                    val rid = o.optString("renditionId", "").trim().ifBlank {
                        AudioCaptureUtils.computeStableRenditionId(groupId, lang, if (validUri) uri else "$name:$hlsId")
                    }
                    if (!seenIds.add(rid)) continue
                    val oldRec = prevById[rid]
                    val status = when {
                        !validUri -> RenditionCaptureStatus.SKIPPED_INVALID_URI
                        oldRec != null && oldRec.captureStatus != RenditionCaptureStatus.PENDING -> oldRec.captureStatus
                        else -> RenditionCaptureStatus.PENDING
                    }
                    records.add(
                        AudioRenditionRecord(
                            renditionId = rid,
                            hlsTrackId = hlsId,
                            groupId = groupId,
                            name = name,
                            language = lang,
                            uri = uri,
                            audioCodec = codec,
                            isDefault = isDef,
                            isSelected = isSel,
                            captureStatus = status,
                            expectedSegments = oldRec?.expectedSegments ?: 0,
                            capturedSegments = oldRec?.capturedSegments ?: 0,
                            retryCount = oldRec?.retryCount ?: 0,
                            failureReason = oldRec?.failureReason
                        )
                    )
                }
            }
            val validRenditions = records.filter { it.captureStatus != RenditionCaptureStatus.SKIPPED_INVALID_URI }
            val finalizedNow = inventoryFinalized && explicitArrayPresent
            val invState = when {
                !finalizedNow -> AudioInventoryState.NOT_FINALIZED
                !downloadAllAudio -> AudioInventoryState.DOWNLOAD_ALL_AUDIO_DISABLED
                validRenditions.isEmpty() -> AudioInventoryState.FINALIZED_ZERO_RENDITIONS
                validRenditions.size == 1 -> AudioInventoryState.FINALIZED_SINGLE_RENDITION
                else -> AudioInventoryState.FINALIZED_MULTI_RENDITIONS
            }
            // Classify PrimaryAudioSource strictly from the underlying inventory (never assuming MUXED_IN_VIDEO
            // from an empty inventory; zero-rendition stays UNKNOWN until video.ts PMT is probed at pack time).
            val primSource = when {
                !finalizedNow -> PrimaryAudioSource.UNKNOWN
                validRenditions.isNotEmpty() -> PrimaryAudioSource.SEPARATE_RENDITION
                else -> PrimaryAudioSource.UNKNOWN
            }
            val primaryRec = validRenditions.firstOrNull { it.isSelected }
                ?: validRenditions.firstOrNull { it.isDefault }
                ?: validRenditions.firstOrNull()
            val manifest = AudioInventoryManifest(
                episodeKey = cleanKey,
                generation = if (generation > 0L) generation else (prev?.generation ?: 0L),
                hlsInstanceId = hlsInstanceId.ifBlank { prev?.hlsInstanceId.orEmpty() },
                inventoryFinalized = finalizedNow,
                inventoryState = invState,
                primaryAudioSource = primSource,
                expectedAudioCount = validRenditions.size,
                primaryRenditionId = primaryRec?.renditionId,
                harvestTerminalState = prev?.harvestTerminalState ?: HarvestTerminalState.IN_PROGRESS,
                renditions = records
            )
            val epDir = offlineEngine.episodeDirFor(cleanKey)
            val written = AudioCaptureUtils.writeJsonAtomically(File(epDir, "audio_inventory.json"), manifest.toJson().toString())
            if (!written) return@withEpisodeGenerationLock null
            audioInventoryByEpisode[cleanKey] = manifest
            if (validRenditions.isNotEmpty()) {
                val legacyRends = validRenditions.map { r ->
                    HlsAudioRendition(r.name, r.language, r.uri, r.isSelected || r.isDefault, referer)
                }
                audioRenditionsByEpisode[cleanKey] = legacyRends
                persistAudioRenditions(cleanKey, legacyRends)
            }
            manifest
        } ?: return null
        logger.log(
            "HLS",
            "Persisted audio inventory [$cleanKey | gen=${persistedManifest.generation} | hls=${persistedManifest.hlsInstanceId}]: state=${persistedManifest.inventoryState}, expected=${persistedManifest.expectedAudioCount}, primary=${persistedManifest.primaryRenditionId ?: "none"}"
        )
        onCaptureBarrierEvent?.invoke(cleanKey, "INVENTORY", persistedManifest.hlsInstanceId, persistedManifest.inventoryState.name, stageTimeoutMs)
        return persistedManifest
    }

    fun loadAudioInventory(episodeKey: String): AudioInventoryManifest? {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return null
        audioInventoryByEpisode[cleanKey]?.let { return it }
        return runCatching {
            val f = File(offlineEngine.episodeDirFor(cleanKey), "audio_inventory.json")
            if (!f.exists() || f.length() < 2L) return@runCatching null
            AudioInventoryManifest.fromJson(JSONObject(f.readText(Charsets.UTF_8)))?.also {
                audioInventoryByEpisode[cleanKey] = it
            }
        }.getOrNull()
    }

    fun saveExtraAudioManifestV2(
        episodeKey: String,
        generation: Long,
        hlsInstanceId: String,
        renditionId: String,
        name: String,
        lang: String,
        trackUrl: String,
        audioCodec: String,
        isDefault: Boolean,
        isSelected: Boolean,
        segmentsArray: JSONArray?,
        keysObj: JSONObject?,
        referer: String?,
        stageTimeoutMs: Long = 10_000L
    ): Boolean {
        val cleanKey = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (cleanKey.isBlank() || segmentsArray == null || segmentsArray.length() == 0) return false
        val segs = mutableListOf<CapturedAudioSegment>()
        for (i in 0 until segmentsArray.length()) {
            segmentsArray.optJSONObject(i)?.let { CapturedAudioSegment.fromJson(it) }?.let { segs.add(it) }
        }
        if (segs.isEmpty()) return false
        val keysMap = LinkedHashMap<String, String>()
        if (keysObj != null) {
            val it = keysObj.keys()
            while (it.hasNext()) {
                val k = it.next()
                val v = keysObj.optString(k, "").trim()
                if (k.isNotBlank() && v.isNotBlank()) keysMap[k] = v
            }
        }
        val stableId = renditionId.trim().ifBlank {
            AudioCaptureUtils.computeStableRenditionId("", lang, trackUrl.ifBlank { name })
        }
        val manifest = CapturedAudioTrackManifestV2(
            renditionId = stableId,
            name = name.trim().ifBlank { "Audio" },
            language = lang.trim().ifBlank { "und" },
            trackUrl = trackUrl.trim(),
            audioCodec = audioCodec.trim(),
            isDefault = isDefault,
            isSelected = isSelected,
            segments = segs,
            keysByUri = keysMap,
            referer = referer?.trim()?.ifBlank { null }
        )
        val persisted = offlineEngine.withEpisodeGenerationLock(cleanKey) {
            if (!validateAndBindSessionLocked(cleanKey, generation, hlsInstanceId)) return@withEpisodeGenerationLock false
            val list = extraAudioManifestsV2ByEpisode.computeIfAbsent(cleanKey) { java.util.Collections.synchronizedList(mutableListOf()) }
            val candidateList = synchronized(list) {
                val copy = ArrayList(list)
                val idx = copy.indexOfFirst { it.renditionId == stableId }
                if (idx >= 0) {
                    val prev = copy[idx]
                    val mergedKeys = LinkedHashMap<String, String>(prev.keysByUri).apply { putAll(manifest.keysByUri) }
                    copy[idx] = manifest.copy(keysByUri = mergedKeys)
                } else {
                    copy.add(manifest)
                }
                copy
            }
            val arr = JSONArray().apply { candidateList.forEach { put(it.toJson()) } }
            val epDir = offlineEngine.episodeDirFor(cleanKey)
            if (!AudioCaptureUtils.writeJsonAtomically(File(epDir, "extra_audio_manifests.json"), arr.toString())) {
                return@withEpisodeGenerationLock false
            }
            synchronized(list) {
                list.clear()
                list.addAll(candidateList)
            }
            val inv = audioInventoryByEpisode[cleanKey] ?: loadAudioInventory(cleanKey)
            if (inv != null) {
                val updatedRends = inv.renditions.map { r ->
                    if (r.renditionId == stableId) {
                        r.copy(
                            captureStatus = RenditionCaptureStatus.CAPTURED,
                            expectedSegments = segs.size,
                            capturedSegments = segs.size,
                            audioCodec = audioCodec.ifBlank { r.audioCodec },
                            failureReason = null
                        )
                    } else r
                }
                val nextInv = inv.copy(renditions = updatedRends)
                if (!AudioCaptureUtils.writeJsonAtomically(File(epDir, "audio_inventory.json"), nextInv.toJson().toString())) {
                    return@withEpisodeGenerationLock false
                }
                audioInventoryByEpisode[cleanKey] = nextInv
            }
            true
        }
        if (!persisted) return false
        logger.log("HLS", "Captured V2 manifest [$cleanKey | gen=$generation | hls=$hlsInstanceId | rid=$stableId | ${manifest.name}/${manifest.language}]: ${segs.size} segs, ${keysMap.size} cached key(s)")
        onCaptureBarrierEvent?.invoke(cleanKey, "MANIFEST", hlsInstanceId, stableId, stageTimeoutMs)
        return true
    }

    fun loadExtraAudioManifestsV2(episodeKey: String): List<CapturedAudioTrackManifestV2> {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return emptyList()
        extraAudioManifestsV2ByEpisode[cleanKey]?.let { mem ->
            synchronized(mem) {
                if (mem.isNotEmpty()) return mem.toList()
            }
        }
        return runCatching {
            val f = File(offlineEngine.episodeDirFor(cleanKey), "extra_audio_manifests.json")
            if (!f.exists() || f.length() < 2L) return@runCatching emptyList()
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            val out = mutableListOf<CapturedAudioTrackManifestV2>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { CapturedAudioTrackManifestV2.fromJson(it) }?.let { out.add(it) }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun markAudioHarvestComplete(
        episodeKey: String,
        generation: Long,
        hlsInstanceId: String,
        allCaptured: Boolean,
        failedReasons: Map<String, String> = emptyMap()
    ): Boolean {
        val cleanKey = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (cleanKey.isBlank()) return false
        val term = if (allCaptured && failedReasons.isEmpty()) {
            HarvestTerminalState.ALL_CAPTURED
        } else {
            HarvestTerminalState.COMPLETED_WITH_FAILURES
        }
        val persisted = offlineEngine.withEpisodeGenerationLock(cleanKey) {
            if (!validateAndBindSessionLocked(cleanKey, generation, hlsInstanceId)) return@withEpisodeGenerationLock false
            val prev = audioInventoryByEpisode[cleanKey] ?: loadAudioInventory(cleanKey)
                ?: return@withEpisodeGenerationLock false
            val updatedRends = prev.renditions.map { r ->
                val fail = failedReasons[r.renditionId]
                if (fail != null) {
                    r.copy(captureStatus = RenditionCaptureStatus.FAILED_PERMANENT, failureReason = fail)
                } else r
            }
            val nextInv = prev.copy(
                harvestTerminalState = term,
                renditions = updatedRends
            )
            val written = AudioCaptureUtils.writeJsonAtomically(
                File(offlineEngine.episodeDirFor(cleanKey), "audio_inventory.json"),
                nextInv.toJson().toString()
            )
            if (!written) return@withEpisodeGenerationLock false
            audioInventoryByEpisode[cleanKey] = nextInv
            true
        }
        if (!persisted) return false
        logger.log("HLS", "Audio harvest complete [$cleanKey | gen=$generation | hls=$hlsInstanceId]: terminal=$term, failed=${failedReasons.size}")
        onCaptureBarrierEvent?.invoke(cleanKey, "HARVEST_COMPLETE", hlsInstanceId, term.name, 10_000L)
        return true
    }

    fun reportCaptureProgress(
        episodeKey: String,
        generation: Long,
        hlsInstanceId: String,
        stageTimeoutMs: Long,
        detail: String
    ) {
        val cleanKey = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (cleanKey.isBlank()) return
        val valid = offlineEngine.withEpisodeGenerationLock(cleanKey) {
            validateAndBindSessionLocked(cleanKey, generation, hlsInstanceId)
        }
        if (!valid) return
        onCaptureBarrierEvent?.invoke(cleanKey, "PROGRESS", hlsInstanceId, detail, stageTimeoutMs)
    }

    /**
     * Strict 100%-valid full-segment MPEG-TS downloader for captured V2 audio manifests:
     * - Rejects fMP4 init segments, byte-range segments, and unsupported encryption explicitly.
     * - Resolves AES-128 keys strictly by exact keyUri (zero unrelated-key fallback).
     * - Retries transient network/5xx errors up to 3x with backoff; fails fast on 401/403/404.
     * - Validates EVERY decrypted segment end-to-end with MpegTsValidator.validateFullSegmentFile,
     *   strips syncOffset prefix before concatenating, and atomically commits .ts.tmp -> destFile.
     */
    internal fun downloadCapturedAudioManifestV2ToTs(
        manifest: CapturedAudioTrackManifestV2,
        destFile: File,
        epDir: File,
        episodeKey: String = "",
        originatingGen: Long = 0L,
        onSegmentProgress: ((Int, Int) -> Unit)? = null
    ): Pair<Boolean, String> {
        val cleanEpKey = episodeKey.trim()
        fun isGenSuperseded(): Boolean =
            originatingGen > 0L && cleanEpKey.isNotBlank() && offlineEngine.getEpisodeGeneration(cleanEpKey) != originatingGen
        if (isGenSuperseded()) return false to "Superseded or cancelled"
        val segs = manifest.segments
        if (segs.isEmpty()) return false to "Manifest has 0 segments"
        for (seg in segs) {
            if (!seg.initUri.isNullOrBlank()) {
                return false to "Unsupported fMP4 audio init segment (${seg.initUri.substringAfterLast('/')})"
            }
            if (seg.byteRangeStart != null || seg.byteRangeLength != null) {
                return false to "Unsupported HLS byte-range audio segment"
            }
            if (seg.method != "NONE" && seg.method != "AES-128") {
                return false to "Unsupported encryption method '${seg.method}'"
            }
            if (seg.method == "AES-128" && seg.keyUri.isNullOrBlank()) {
                return false to "AES-128 segment missing keyUri"
            }
            if (seg.keyFormat.isNotBlank() && !seg.keyFormat.equals("identity", ignoreCase = true)) {
                return false to "Unsupported keyFormat '${seg.keyFormat}'"
            }
        }
        val chromeUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        val originHdr = manifest.referer?.let { ref ->
            runCatching {
                val u = URI(ref)
                if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else null
            }.getOrNull()
        }
        fun headersFor(targetUrl: String): Map<String, String> = buildMap {
            put("User-Agent", chromeUa)
            put("Accept", "*/*")
            if (!manifest.referer.isNullOrBlank()) put("Referer", manifest.referer)
            if (!originHdr.isNullOrBlank()) put("Origin", originHdr)
            val ck = runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
            if (!ck.isNullOrBlank()) put("Cookie", ck)
        }
        val maxAudioSegBytes = 32L * 1024L * 1024L
        val keyCacheByExactUri = ConcurrentHashMap<String, ByteArray>()
        manifest.keysByUri.forEach { (kUri, b64) ->
            runCatching {
                val decoded = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                if (decoded.size == 16) keyCacheByExactUri[kUri] = decoded
            }
        }
        val keyLock = Any()
        fun resolveExactKey(keyUri: String): ByteArray? {
            keyCacheByExactUri[keyUri]?.let { return it }
            synchronized(keyLock) {
                keyCacheByExactUri[keyUri]?.let { return it }
                val keyRes = runCatching {
                    runBlocking {
                        LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                            url = keyUri,
                            headers = headersFor(keyUri),
                            allowLocalTest = offlineEngine.allowLocalTestUrls,
                            maxRetries = 3,
                            proxyEnabled = localProxyFallbackEnabled || forceLocalProxyDebug,
                            proxy = localProxyFallback,
                            forceProxy = forceLocalProxyDebug,
                            onFallbackAttempt = { reason -> logger.log("HLS", "Loopback proxy fallback attempted ($reason) for V2 audio key ${keyUri.take(70)}") },
                            onFallbackUsed = { logger.log("HLS", "Loopback proxy fallback recovered V2 audio key ${keyUri.take(70)}") },
                            onFallbackFailed = { err -> logger.log("HLS", "Loopback proxy fallback failed ($err) for V2 audio key ${keyUri.take(70)}", isError = true) }
                        )
                    }
                }.getOrNull()
                val bytes = keyRes?.getOrNull()
                if (bytes != null && bytes.size == 16) {
                    keyCacheByExactUri[keyUri] = bytes
                    return bytes
                }
            }
            return null
        }

        val (tmpDir, cacheReset) = SecondaryAudioCacheHelper.prepareTmpDir(epDir, manifest.renditionId, manifest.fingerprint)
        if (cacheReset) {
            logger.log("HLS", "Secondary audio fingerprint changed for '${manifest.name}' (${manifest.renditionId}); wiped stale tmp_audio cache")
        }
        val workers = offlineEngine.configuredWorkerCount.coerceIn(4, 20)
        val firstFailure = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val completedSegs = java.util.concurrent.atomic.AtomicInteger(0)
        val segFiles = arrayOfNulls<Pair<File, Int>>(segs.size)
        val dlSem = kotlinx.coroutines.sync.Semaphore(workers)
        runBlocking(Dispatchers.IO) {
            coroutineScope {
                val jobs = segs.mapIndexed { idx, seg ->
                    async {
                        dlSem.acquire()
                        try {
                            if (firstFailure.get() != null || isGenSuperseded() || !isActive) return@async
                            var lastErr = "Segment #$idx download failed"
                            val rawFile = File(tmpDir, "seg_${idx}_raw.bin")
                            val sf = File(tmpDir, "seg_$idx.ts")
                            if (sf.exists() && sf.length() > 188L) {
                                val existingCheck = MpegTsValidator.validateFullSegmentFile(sf)
                                if (existingCheck is MpegTsValidator.FullValidationResult.Valid) {
                                    segFiles[idx] = sf to existingCheck.syncOffset
                                    onSegmentProgress?.invoke(completedSegs.incrementAndGet(), segs.size)
                                    return@async
                                }
                            }
                            var segSucceeded = false
                            for (outerTry in 0 until 2) {
                                if (segSucceeded || firstFailure.get() != null || isGenSuperseded() || !isActive) break
                                if (outerTry > 0) delay(900L * outerTry)
                                try {
                                    val req = MediaHttpClient.HttpRequest(
                                        url = seg.url,
                                        headers = headersFor(seg.url),
                                        isBinaryMedia = true,
                                        allowLocalTest = offlineEngine.allowLocalTestUrls
                                    )
                                    val fetchRes = LocalHlsLoopbackProxy.fetchToFileWithOptionalFallback(
                                        req = req,
                                        dest = rawFile,
                                        maxBytes = maxAudioSegBytes,
                                        maxRetries = 5,
                                        proxyEnabled = localProxyFallbackEnabled || forceLocalProxyDebug,
                                        proxy = localProxyFallback,
                                        forceProxy = forceLocalProxyDebug,
                                        onFallbackAttempt = { reason ->
                                            if (reason != "forced_debug" || idx == 0 || idx % 50 == 0) {
                                                logger.log("HLS", "Loopback proxy fallback attempted ($reason) for V2 audio seg #$idx (${manifest.name})")
                                            }
                                        },
                                        onFallbackUsed = {
                                            if (!forceLocalProxyDebug) {
                                                logger.log("HLS", "Loopback proxy fallback recovered V2 audio seg #$idx for ${manifest.name}")
                                            }
                                        },
                                        onFallbackFailed = { err -> logger.log("HLS", "Loopback proxy fallback failed ($err) for V2 audio seg #$idx", isError = true) }
                                    )
                                    if (fetchRes !is MediaHttpClient.FetchResult.Success || !rawFile.exists() || rawFile.length() == 0L) {
                                        lastErr = "Segment #$idx fetch failed: $fetchRes"
                                        continue
                                    }
                                    if (seg.method == "AES-128") {
                                        val keyBytes = resolveExactKey(seg.keyUri!!)
                                        if (keyBytes == null || keyBytes.size != 16) {
                                            lastErr = "Segment #$idx missing/invalid 16-byte AES-128 key for exact keyUri"
                                            firstFailure.compareAndSet(null, lastErr)
                                            return@async
                                        }
                                        val iv = ByteArray(16)
                                        val ivHex = seg.ivHex?.removePrefix("0x")?.removePrefix("0X").orEmpty()
                                        if (ivHex.length == 32) {
                                            for (b in 0 until 16) iv[b] = ivHex.substring(b * 2, b * 2 + 2).toInt(16).toByte()
                                        } else {
                                            var sVal = seg.mediaSequence
                                            for (b in 15 downTo 8) {
                                                iv[b] = (sVal and 0xFFL).toByte()
                                                sVal = sVal ushr 8
                                            }
                                        }
                                        if (rawFile.length() <= 8L * 1024L * 1024L) {
                                            val plainBytes = Aes128StreamDecryptor.decryptFileToBytes(rawFile, keyBytes, iv).getOrNull()
                                            runCatching { rawFile.delete() }
                                            if (plainBytes == null || plainBytes.isEmpty()) {
                                                lastErr = "Segment #$idx AES-128 decryption failed"
                                                firstFailure.compareAndSet(null, lastErr)
                                                return@async
                                            }
                                            val memCheck = MpegTsValidator.validateBytes(plainBytes, plainBytes.size)
                                            if (memCheck is MpegTsValidator.ValidationResult.Valid) {
                                                val startOff = memCheck.syncOffset
                                                val outLen = plainBytes.size - startOff
                                                if (outLen > 0) {
                                                    val tmpSf = File(tmpDir, "seg_${idx}.ts.tmp")
                                                    val writeOk = runCatching {
                                                        java.io.FileOutputStream(tmpSf).use { fos -> fos.write(plainBytes, startOff, outLen) }
                                                        if (sf.exists()) sf.delete()
                                                        tmpSf.renameTo(sf)
                                                    }.getOrDefault(false)
                                                    if (writeOk) {
                                                        segFiles[idx] = sf to 0
                                                        segSucceeded = true
                                                        onSegmentProgress?.invoke(completedSegs.incrementAndGet(), segs.size)
                                                        continue
                                                    }
                                                    runCatching { tmpSf.delete() }
                                                }
                                            }
                                            lastErr = "Segment #$idx invalid TS (${(memCheck as? MpegTsValidator.ValidationResult.Invalid)?.reason ?: "write failed"})"
                                            runCatching { sf.delete() }
                                            continue
                                        }
                                        val decOk = runCatching {
                                            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                                            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
                                            javax.crypto.CipherInputStream(rawFile.inputStream(), cipher).use { cis ->
                                                sf.outputStream().use { out ->
                                                    val buf = ByteArray(16 * 1024)
                                                    while (true) {
                                                        val n = cis.read(buf)
                                                        if (n <= 0) break
                                                        out.write(buf, 0, n)
                                                    }
                                                }
                                            }
                                            sf.exists() && sf.length() > 0L
                                        }.getOrDefault(false)
                                        runCatching { rawFile.delete() }
                                        if (!decOk) {
                                            lastErr = "Segment #$idx AES-128 decryption failed"
                                            firstFailure.compareAndSet(null, lastErr)
                                            return@async
                                        }
                                    } else {
                                        if (!rawFile.renameTo(sf)) {
                                            rawFile.copyTo(sf, overwrite = true)
                                            runCatching { rawFile.delete() }
                                        }
                                    }
                                    when (val check = MpegTsValidator.validateFullSegmentFile(sf)) {
                                        is MpegTsValidator.FullValidationResult.Valid -> {
                                            segFiles[idx] = sf to check.syncOffset
                                            segSucceeded = true
                                            onSegmentProgress?.invoke(completedSegs.incrementAndGet(), segs.size)
                                        }
                                        is MpegTsValidator.FullValidationResult.Invalid -> {
                                            val headBytes = runCatching {
                                                sf.inputStream().use { inp ->
                                                    val b = ByteArray(16)
                                                    val r = inp.read(b)
                                                    if (r > 0) b.copyOf(r) else ByteArray(0)
                                                }
                                            }.getOrDefault(ByteArray(0))
                                            val hexHead = headBytes.joinToString(" ") { "%02X".format(it) }
                                            lastErr = "Segment #$idx invalid TS (${check.reason}; head=$hexHead)"
                                            runCatching { sf.delete() }
                                        }
                                    }
                                } finally {
                                    runCatching { if (rawFile.exists()) rawFile.delete() }
                                }
                            }
                            if (!segSucceeded) {
                                firstFailure.compareAndSet(null, lastErr)
                            }
                        } finally {
                            dlSem.release()
                        }
                    }
                }
                jobs.awaitAll()
            }
        }

        val failReason = firstFailure.get()
        val missingIdx = segFiles.indexOfFirst { it == null }
        if (failReason != null || missingIdx >= 0) {
            // Preserve valid downloaded audio segments in tmpDir for Smart Retry
            val detail = failReason ?: "Missing segment #$missingIdx"
            logger.log("MKV", "Audio '${manifest.name}' (${manifest.renditionId}) failed: $detail", isError = true)
            return false to detail
        }

        val tmpOut = File(destFile.parentFile, "${destFile.name}.tmp")
        return try {
            tmpOut.outputStream().buffered(64 * 1024).use { out ->
                val copyBuf = ByteArray(32 * 1024)
                for (entry in segFiles) {
                    val (sf, syncOffset) = entry!!
                    FileInputStream(sf).use { fis ->
                        var skipped = 0L
                        while (skipped < syncOffset.toLong()) {
                            val n = fis.skip(syncOffset.toLong() - skipped)
                            if (n <= 0L) {
                                if (fis.read() < 0) break
                                skipped++
                            } else skipped += n
                        }
                        while (true) {
                            val r = fis.read(copyBuf)
                            if (r <= 0) break
                            out.write(copyBuf, 0, r)
                        }
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!tmpOut.renameTo(destFile)) {
                tmpOut.copyTo(destFile, overwrite = true)
                tmpOut.delete()
            }
            logger.log("MKV", "Downloaded & full-TS-verified audio '${manifest.name}' (${manifest.renditionId}, ${segs.size}/${segs.size} segs, ${destFile.length() / (1024 * 1024)} MB)")
            (destFile.length() > 8 * 1024L) to "OK"
        } catch (t: Throwable) {
            runCatching { tmpOut.delete() }
            false to "Assembly I/O error: ${t.message}"
        } finally {
            runCatching { tmpDir.deleteRecursively() }
        }
    }

    fun saveExtraAudioManifest(
        episodeKey: String,
        name: String,
        lang: String,
        trackUrl: String,
        isDefault: Boolean,
        segmentUrls: List<String>,
        keyUrl: String?,
        keyIvHex: String?,
        keyB64: String?,
        mediaSequence: Long,
        referer: String?
    ) {
        val cleanKey = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (cleanKey.isBlank() || segmentUrls.isEmpty()) return
        val manifest = CapturedAudioTrackManifest(
            name = name.trim().ifBlank { "Audio" },
            language = lang.trim().ifBlank { "und" },
            trackUrl = trackUrl.trim(),
            isDefault = isDefault,
            segmentUrls = segmentUrls,
            keyUrl = keyUrl?.trim()?.ifBlank { null },
            keyIvHex = keyIvHex?.trim()?.ifBlank { null },
            keyB64 = keyB64?.trim()?.ifBlank { null },
            mediaSequence = mediaSequence.coerceAtLeast(0L),
            referer = referer?.trim()?.ifBlank { null }
        )
        val list = extraAudioManifestsByEpisode.computeIfAbsent(cleanKey) { java.util.Collections.synchronizedList(mutableListOf()) }
        synchronized(list) {
            val existingIdx = list.indexOfFirst {
                (manifest.trackUrl.isNotBlank() && it.trackUrl == manifest.trackUrl) ||
                    it.name.equals(manifest.name, ignoreCase = true)
            }
            if (existingIdx >= 0) {
                val prev = list[existingIdx]
                list[existingIdx] = manifest.copy(
                    keyB64 = manifest.keyB64 ?: prev.keyB64,
                    keyUrl = manifest.keyUrl ?: prev.keyUrl,
                    keyIvHex = manifest.keyIvHex ?: prev.keyIvHex
                )
            } else {
                list.add(manifest)
            }
            runCatching {
                val epDir = offlineEngine.episodeDirFor(cleanKey)
                val arr = JSONArray()
                for (m in list) {
                    arr.put(JSONObject().apply {
                        put("name", m.name)
                        put("language", m.language)
                        put("trackUrl", m.trackUrl)
                        put("isDefault", m.isDefault)
                        put("urls", JSONArray(m.segmentUrls))
                        if (!m.keyUrl.isNullOrBlank()) put("keyUrl", m.keyUrl)
                        if (!m.keyIvHex.isNullOrBlank()) put("keyIvHex", m.keyIvHex)
                        if (!m.keyB64.isNullOrBlank()) put("keyB64", m.keyB64)
                        put("mediaSequence", m.mediaSequence)
                        if (!m.referer.isNullOrBlank()) put("referer", m.referer)
                    })
                }
                val f = File(epDir, "extra_audio_manifests_v1.json")
                AudioCaptureUtils.writeJsonAtomically(f, arr.toString())
            }
        }
        logger.log("HLS", "Captured full manifest for audio '${manifest.name}' (${manifest.segmentUrls.size} segs) on $cleanKey")
    }

    private fun loadExtraAudioManifests(episodeKey: String): List<CapturedAudioTrackManifest> {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isBlank()) return emptyList()
        extraAudioManifestsByEpisode[cleanKey]?.let { mem ->
            synchronized(mem) {
                if (mem.isNotEmpty()) return mem.toList()
            }
        }
        return runCatching {
            val f = File(offlineEngine.episodeDirFor(cleanKey), "extra_audio_manifests_v1.json")
            if (!f.exists() || f.length() < 2L) return@runCatching emptyList()
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            val out = mutableListOf<CapturedAudioTrackManifest>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uArr = o.optJSONArray("urls") ?: continue
                val segs = List(uArr.length()) { j -> uArr.optString(j, "").trim() }.filter { it.startsWith("http") }
                if (segs.isEmpty()) continue
                out.add(
                    CapturedAudioTrackManifest(
                        name = o.optString("name", "Audio ${i + 1}"),
                        language = o.optString("language", "und"),
                        trackUrl = o.optString("trackUrl", ""),
                        isDefault = o.optBoolean("isDefault", i == 0),
                        segmentUrls = segs,
                        keyUrl = o.optString("keyUrl", "").ifBlank { null },
                        keyIvHex = o.optString("keyIvHex", "").ifBlank { null },
                        keyB64 = o.optString("keyB64", "").ifBlank { null },
                        mediaSequence = o.optLong("mediaSequence", 0L),
                        referer = o.optString("referer", "").ifBlank { null }
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    private data class StreamingAudioSegSpec(
        val url: String,
        val seqNum: Long,
        val method: String,
        val keyUri: String?,
        val ivHex: String?
    )

    private fun downloadAudioSegmentsToTsStreaming(
        trackLabel: String,
        renditionId: String,
        referer: String?,
        segs: List<StreamingAudioSegSpec>,
        destFile: File,
        epDir: File?,
        episodeKey: String = "",
        originatingGen: Long = 0L,
        preloadedKey: ByteArray? = null,
        preloadedKeyUri: String? = null,
        onSegmentProgress: ((Int, Int) -> Unit)? = null
    ): Boolean {
        if (segs.isEmpty()) return false
        val cleanEpKey = episodeKey.trim()
        fun isGenSuperseded(): Boolean =
            originatingGen > 0L && cleanEpKey.isNotBlank() && offlineEngine.getEpisodeGeneration(cleanEpKey) != originatingGen
        if (isGenSuperseded()) return false

        val chromeUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        val originHdr = referer?.let { ref ->
            runCatching {
                val u = URI(ref)
                if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else null
            }.getOrNull()
        }
        fun headersFor(targetUrl: String): Map<String, String> = buildMap {
            put("User-Agent", chromeUa)
            put("Accept", "*/*")
            if (!referer.isNullOrBlank()) put("Referer", referer)
            if (!originHdr.isNullOrBlank()) put("Origin", originHdr)
            val ck = runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
            if (!ck.isNullOrBlank()) put("Cookie", ck)
        }

        val keyCache = ConcurrentHashMap<String, ByteArray>()
        if (preloadedKey != null && preloadedKey.size == 16 && !preloadedKeyUri.isNullOrBlank()) {
            keyCache[preloadedKeyUri] = preloadedKey
        }
        val fp = segs.joinToString("|") { "${it.url}#${it.method}" }.let {
            AudioCaptureUtils.sha256Hex(it.toByteArray(Charsets.UTF_8)).take(16)
        }
        val baseDir = epDir ?: destFile.parentFile ?: File(appContext.cacheDir, "tmp_aud")
        val (tmpDir, _) = SecondaryAudioCacheHelper.prepareTmpDir(baseDir, renditionId.ifBlank { destFile.nameWithoutExtension }, fp)
        val workers = offlineEngine.configuredWorkerCount.coerceIn(4, 20)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(workers)
        val downloadedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val failedFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        val segFiles = arrayOfNulls<Pair<File, Int>>(segs.size)
        try {
            val futures = segs.mapIndexed { idx, seg ->
                pool.submit {
                    if (failedFlag.get() || isGenSuperseded() || Thread.currentThread().isInterrupted) return@submit
                    val sf = File(tmpDir, "seg_$idx.ts")
                    if (sf.exists() && sf.length() > 188L) {
                        val existingCheck = MpegTsValidator.validateFullSegmentFile(sf)
                        if (existingCheck is MpegTsValidator.FullValidationResult.Valid) {
                            segFiles[idx] = sf to existingCheck.syncOffset
                            downloadedCount.incrementAndGet()
                            return@submit
                        }
                    }
                    val rawFile = File(tmpDir, "seg_${idx}_raw.bin")
                    try {
                        val req = MediaHttpClient.HttpRequest(
                            url = seg.url,
                            headers = headersFor(seg.url),
                            isBinaryMedia = true,
                            allowLocalTest = offlineEngine.allowLocalTestUrls
                        )
                        val fetchRes = runBlocking {
                            LocalHlsLoopbackProxy.fetchToFileWithOptionalFallback(
                                req = req,
                                dest = rawFile,
                                maxBytes = 32L * 1024L * 1024L,
                                maxRetries = 5,
                                proxyEnabled = localProxyFallbackEnabled || forceLocalProxyDebug,
                                proxy = localProxyFallback,
                                forceProxy = forceLocalProxyDebug
                            )
                        }
                        if (fetchRes !is MediaHttpClient.FetchResult.Success || !rawFile.exists() || rawFile.length() == 0L) {
                            failedFlag.set(true)
                            return@submit
                        }
                        if (seg.method == "AES-128") {
                            val keyBytes: ByteArray? = when {
                                preloadedKey != null && preloadedKey.size == 16 && (seg.keyUri.isNullOrBlank() || seg.keyUri == preloadedKeyUri) -> preloadedKey
                                !seg.keyUri.isNullOrBlank() -> keyCache.computeIfAbsent(seg.keyUri) { kUrl ->
                                    runBlocking {
                                        LocalHlsLoopbackProxy.fetchExactKey16WithOptionalFallback(
                                            url = kUrl,
                                            headers = headersFor(kUrl),
                                            allowLocalTest = offlineEngine.allowLocalTestUrls,
                                            maxRetries = 3,
                                            proxyEnabled = localProxyFallbackEnabled || forceLocalProxyDebug,
                                            proxy = localProxyFallback,
                                            forceProxy = forceLocalProxyDebug
                                        ).getOrNull()
                                    } ?: ByteArray(0)
                                }
                                else -> null
                            }
                            if (keyBytes == null || keyBytes.size != 16) {
                                failedFlag.set(true)
                                return@submit
                            }
                            val iv = ByteArray(16)
                            val ivHex = seg.ivHex?.removePrefix("0x")?.removePrefix("0X").orEmpty()
                            if (ivHex.length == 32) {
                                for (b in 0 until 16) iv[b] = ivHex.substring(b * 2, b * 2 + 2).toInt(16).toByte()
                            } else {
                                var sVal = seg.seqNum
                                for (b in 15 downTo 8) {
                                    iv[b] = (sVal and 0xFFL).toByte()
                                    sVal = sVal ushr 8
                                }
                            }
                            val decOk = runCatching {
                                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(iv))
                                javax.crypto.CipherInputStream(rawFile.inputStream(), cipher).use { cis ->
                                    sf.outputStream().use { out ->
                                        val buf = ByteArray(16 * 1024)
                                        while (true) {
                                            val n = cis.read(buf)
                                            if (n <= 0) break
                                            out.write(buf, 0, n)
                                        }
                                    }
                                }
                                sf.exists() && sf.length() > 0L
                            }.getOrDefault(false)
                            runCatching { rawFile.delete() }
                            if (!decOk) {
                                failedFlag.set(true)
                                return@submit
                            }
                        } else {
                            if (!rawFile.renameTo(sf)) {
                                rawFile.copyTo(sf, overwrite = true)
                                runCatching { rawFile.delete() }
                            }
                        }
                        when (val check = MpegTsValidator.validateFullSegmentFile(sf)) {
                            is MpegTsValidator.FullValidationResult.Valid -> {
                                segFiles[idx] = sf to check.syncOffset
                                val doneNow = downloadedCount.incrementAndGet()
                                onSegmentProgress?.invoke(doneNow, segs.size)
                            }
                            is MpegTsValidator.FullValidationResult.Invalid -> {
                                runCatching { sf.delete() }
                                failedFlag.set(true)
                            }
                        }
                    } finally {
                        runCatching { if (rawFile.exists()) rawFile.delete() }
                    }
                }
            }
            for (f in futures) {
                while (!f.isDone) {
                    if (isGenSuperseded() || Thread.currentThread().isInterrupted) {
                        failedFlag.set(true)
                        futures.forEach { it.cancel(true) }
                        break
                    }
                    try {
                        f.get(250L, java.util.concurrent.TimeUnit.MILLISECONDS)
                        break
                    } catch (_: java.util.concurrent.TimeoutException) {
                        continue
                    } catch (_: Throwable) {
                        break
                    }
                }
            }
        } finally {
            pool.shutdownNow()
        }
        val okCount = downloadedCount.get()
        if (failedFlag.get() || okCount != segs.size || segFiles.any { it == null }) {
            logger.log("MKV", "Audio '$trackLabel' rejected: incomplete or invalid TS ($okCount/${segs.size} segments succeeded)", isError = true)
            return false
        }
        val tmpOut = File(destFile.parentFile, "${destFile.name}.tmp")
        return try {
            tmpOut.outputStream().buffered(64 * 1024).use { out ->
                val copyBuf = ByteArray(32 * 1024)
                for (entry in segFiles) {
                    val (sf, syncOffset) = entry!!
                    FileInputStream(sf).use { fis ->
                        var skipped = 0L
                        while (skipped < syncOffset.toLong()) {
                            val n = fis.skip(syncOffset.toLong() - skipped)
                            if (n <= 0L) {
                                if (fis.read() < 0) break
                                skipped++
                            } else skipped += n
                        }
                        while (true) {
                            val r = fis.read(copyBuf)
                            if (r <= 0) break
                            out.write(copyBuf, 0, r)
                        }
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!tmpOut.renameTo(destFile)) {
                tmpOut.copyTo(destFile, overwrite = true)
                tmpOut.delete()
            }
            logger.log("MKV", "Downloaded & TS-verified audio '$trackLabel' ($okCount/${segs.size} segs, ${destFile.length() / (1024 * 1024)} MB)")
            destFile.length() > 16 * 1024L
        } catch (_: Throwable) {
            runCatching { tmpOut.delete() }
            false
        } finally {
            runCatching { tmpDir.deleteRecursively() }
        }
    }

    private fun downloadCapturedAudioManifestToTs(
        manifest: CapturedAudioTrackManifest,
        destFile: File,
        epDir: File,
        episodeKey: String = "",
        originatingGen: Long = 0L
    ): Boolean {
        return runCatching {
            val preloadedKey: ByteArray? = manifest.keyB64?.let { b64 ->
                runCatching { android.util.Base64.decode(b64, android.util.Base64.DEFAULT).takeIf { it.size == 16 } }.getOrNull()
            }
            val method = if (!manifest.keyUrl.isNullOrBlank() || preloadedKey != null) "AES-128" else "NONE"
            val specs = manifest.segmentUrls.mapIndexed { idx, segUrl ->
                StreamingAudioSegSpec(segUrl, manifest.mediaSequence + idx, method, manifest.keyUrl, manifest.keyIvHex)
            }
            downloadAudioSegmentsToTsStreaming(
                trackLabel = manifest.name,
                renditionId = AudioCaptureUtils.computeStableRenditionId("", manifest.language, manifest.trackUrl),
                referer = manifest.referer,
                segs = specs,
                destFile = destFile,
                epDir = epDir,
                episodeKey = episodeKey,
                originatingGen = originatingGen,
                preloadedKey = preloadedKey,
                preloadedKeyUri = manifest.keyUrl
            )
        }.getOrDefault(false)
    }

    private fun downloadSecondaryAudioRenditionToTs(
        rend: HlsAudioRendition,
        destFile: File,
        epDir: File? = null,
        episodeKey: String = "",
        originatingGen: Long = 0L,
        onSegmentProgress: ((Int, Int) -> Unit)? = null
    ): Boolean {
        return runCatching {
            val headers = buildMap {
                put("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
                put("Accept", "*/*")
                if (!rend.referer.isNullOrBlank()) put("Referer", rend.referer)
            }
            val plBytes = downloadBytes(rend.uri, headers) ?: run {
                logger.log("MKV", "Secondary audio playlist fetch failed for '${rend.name}'", isError = true)
                return false
            }
            val plText = plBytes.toString(Charsets.UTF_8)
            val baseUri = URI(rend.uri)
            val methodRe = Regex("""METHOD=([^,\s]+)""", RegexOption.IGNORE_CASE)
            val keyFormatRe = Regex("""KEYFORMAT="([^"]+)"""", RegexOption.IGNORE_CASE)
            val uriRe = Regex("""URI="([^"]+)"""")
            val ivRe = Regex("""IV=(0x[0-9a-fA-F]+)""")
            var seq = 0L
            var curKeyUri: String? = null
            var curKeyIv: String? = null
            var curMethod = "NONE"
            val segs = mutableListOf<StreamingAudioSegSpec>()
            for (rawLine in plText.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                when {
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                        seq = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                    }
                    line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                        val parsedMethod = methodRe.find(line)?.groupValues?.getOrNull(1)?.trim()?.uppercase(Locale.US).orEmpty()
                        val parsedKeyFormat = keyFormatRe.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                        when (parsedMethod) {
                            "NONE" -> {
                                curMethod = "NONE"
                                curKeyUri = null
                                curKeyIv = null
                            }
                            "AES-128" -> {
                                if (parsedKeyFormat.isNotBlank() && !parsedKeyFormat.equals("identity", ignoreCase = true)) {
                                    logger.log("MKV", "Secondary audio '${rend.name}' rejected: unsupported KEYFORMAT '$parsedKeyFormat'", isError = true)
                                    return false
                                }
                                val rawK = uriRe.find(line)?.groupValues?.getOrNull(1).orEmpty()
                                val resolvedK = if (rawK.isNotBlank()) runCatching { baseUri.resolve(rawK).toString() }.getOrDefault(rawK) else null
                                if (resolvedK.isNullOrBlank()) {
                                    logger.log("MKV", "Secondary audio '${rend.name}' rejected: AES-128 key tag missing URI", isError = true)
                                    return false
                                }
                                curMethod = "AES-128"
                                curKeyUri = resolvedK
                                curKeyIv = ivRe.find(line)?.groupValues?.getOrNull(1)
                            }
                            else -> {
                                logger.log("MKV", "Secondary audio '${rend.name}' rejected: unsupported encryption METHOD='$parsedMethod'", isError = true)
                                return false
                            }
                        }
                    }
                    !line.startsWith("#") -> {
                        val segUrl = runCatching { baseUri.resolve(line).toString() }.getOrNull() ?: continue
                        segs.add(StreamingAudioSegSpec(segUrl, seq++, curMethod, curKeyUri, curKeyIv))
                    }
                }
            }
            if (segs.isEmpty()) {
                logger.log("MKV", "Secondary audio playlist had 0 segments for '${rend.name}'", isError = true)
                return false
            }
            downloadAudioSegmentsToTsStreaming(
                trackLabel = rend.name,
                renditionId = AudioCaptureUtils.computeStableRenditionId("", rend.language, rend.uri),
                referer = rend.referer,
                segs = segs,
                destFile = destFile,
                epDir = epDir,
                episodeKey = episodeKey,
                originatingGen = originatingGen,
                onSegmentProgress = onSegmentProgress
            )
        }.getOrDefault(false)
    }

    private fun packEpisodeDirToMkv(episodeKey: String, epDir: File, originatingGen: Long = 0L) {
        if (originatingGen > 0L && offlineEngine.getEpisodeGeneration(episodeKey) != originatingGen) return
        val cleanKey = episodeKey.trim()
        val videoTs = File(epDir, "video.ts")
        val mkvOut = File(epDir, "episode.mkv")
        val packManifestFile = File(epDir, "pack_manifest.json")
        val audioTs = File(epDir, "audio.ts").takeIf { it.exists() && it.length() > 8 * 1024L }

        val inventory = loadAudioInventory(cleanKey)
        // Resolve authoritative PrimaryAudioSource:
        // - Separate audio rendition exists -> SEPARATE_RENDITION
        // - Zero separate renditions -> probe actual video.ts PMT (never blindly assume MUXED_IN_VIDEO!)
        val hasSeparateRendition = audioTs != null ||
            (inventory != null && inventory.inventoryFinalized && inventory.expectedAudioCount > 0)
        val expectedPrimarySource: PrimaryAudioSource = if (hasSeparateRendition) {
            PrimaryAudioSource.SEPARATE_RENDITION
        } else if (videoTs.exists() && videoTs.length() >= 64 * 1024L) {
            val vProbe = MkvPacker.probeTsFile(videoTs, wantVideo = true, wantAudio = true)
            when {
                vProbe.audioClassification == MkvPacker.PmtAudioClassification.AAC -> PrimaryAudioSource.MUXED_IN_VIDEO
                vProbe.audioClassification == MkvPacker.PmtAudioClassification.UNSUPPORTED_KNOWN_AUDIO -> PrimaryAudioSource.UNSUPPORTED_AUDIO
                vProbe.pmtParsed && vProbe.audioClassification == MkvPacker.PmtAudioClassification.NONE -> PrimaryAudioSource.NONE
                else -> PrimaryAudioSource.UNKNOWN
            }
        } else {
            runCatching {
                if (packManifestFile.exists()) MkvPackVerificationMeta.fromJson(JSONObject(packManifestFile.readText(Charsets.UTF_8)))?.primaryAudioSource
                else null
            }.getOrNull() ?: PrimaryAudioSource.UNKNOWN
        }
        val validInventoryRends = inventory?.renditions
            ?.filter { it.captureStatus != RenditionCaptureStatus.SKIPPED_INVALID_URI }
            .orEmpty()
        val expectedRenditionIds = if (effectiveDownloadAllAudio(cleanKey) && validInventoryRends.isNotEmpty()) {
            validInventoryRends.map { it.renditionId }.toSet()
        } else if (inventory?.primaryRenditionId != null) {
            setOf(inventory.primaryRenditionId)
        } else emptySet()

        // 3-case existing MKV evaluation (full-file SHA-256 + inventory verification)
        when (AudioCaptureUtils.evaluateExistingMkv(mkvOut, packManifestFile, videoTs, expectedRenditionIds, expectedPrimarySource)) {
            ExistingMkvState.VERIFIED_REUSE -> {
                logger.log("MKV", "Reusing SHA-256 verified episode.mkv for $cleanKey; finishing any pending source cleanup")
                offlineEngine.finalizeVerifiedMkvCommit(cleanKey, originatingGen, mkvOut) {
                    runCatching { videoTs.delete() }
                    runCatching { audioTs?.delete() }
                    runCatching { File(epDir, "video.m3u8").delete() }
                    runCatching { File(epDir, "audio.m3u8").delete() }
                    runCatching { File(epDir, "key.bin").delete() }
                    runCatching { File(epDir, "key_audio.bin").delete() }
                    runCatching { File(epDir, "tmp").deleteRecursively() }
                    runCatching { File(epDir, "fonts").deleteRecursively() }
                    runCatching { File(epDir, "subtitles").deleteRecursively() }
                    epDir.listFiles()?.filter { it.name.startsWith("audio_extra_") && it.name.endsWith(".ts") }?.forEach {
                        runCatching { it.delete() }
                    }
                }
                return
            }
            ExistingMkvState.LEGACY_UNVERIFIED_PRESERVE -> {
                logger.log("MKV", "Preserving legacy unverified episode.mkv for $cleanKey (no source TS files for rebuild)")
                offlineEngine.markCompleted(cleanKey, originatingGen)
                return
            }
            ExistingMkvState.UNVERIFIED_REBUILD_ELIGIBLE -> {
                logger.log("MKV", "Existing episode.mkv failed sidecar/SHA-256 verification for $cleanKey; rebuilding from preserved TS sources")
            }
            ExistingMkvState.NONE -> Unit
        }

        if (!videoTs.exists() || videoTs.length() < 64 * 1024L) {
            offlineEngine.markPackingFailed(cleanKey, "video.ts missing or incomplete", originatingGen)
            return
        }
        if (expectedPrimarySource == PrimaryAudioSource.SEPARATE_RENDITION && audioTs == null) {
            offlineEngine.markPackingFailed(cleanKey, "Required primary audio.ts is missing", originatingGen)
            return
        }

        pendingSubtitleJobs[cleanKey]?.let { subJob ->
            if (subJob.isActive) {
                runCatching { runBlocking { withTimeoutOrNull(6_000L) { subJob.join() } } }
            }
        }
        val details = loadOfflineEpisodeDetails(cleanKey)
        val filteredSubs = when (downloadSubsMode) {
            com.obitoabyss.reanimex.data.SitePrefs.DL_SUBS_NONE -> emptyList()
            com.obitoabyss.reanimex.data.SitePrefs.DL_SUBS_EN -> details.subtitles.filter {
                it.label.contains("eng", ignoreCase = true) || it.file.name.contains("eng", ignoreCase = true)
            }.ifEmpty { details.subtitles.take(1) }
            else -> details.subtitles
        }
        // MkvPacker natively muxes text subtitles (.ass/.vtt/.srt); PGS .sup tracks stay in subs/ + subs_manifest.json for libmpv sidecar loading.
        val subs = filteredSubs
            .filterNot { it.file.extension.equals("sup", ignoreCase = true) }
            .map {
                MkvPacker.SubtitleInput(
                    label = it.label,
                    file = it.file,
                    isAss = it.file.extension.equals("ass", ignoreCase = true)
                )
            }
        var resolvedIntroStart = details.introStartSec ?: -1.0
        var resolvedIntroEnd = details.introEndSec ?: -1.0
        var resolvedOutroStart = details.outroStartSec ?: -1.0
        var resolvedOutroEnd = details.outroEndSec ?: -1.0
        val hasIntro = resolvedIntroStart >= 0.0 && resolvedIntroEnd > resolvedIntroStart
        val hasOutro = resolvedOutroStart >= 0.0 && resolvedOutroEnd > resolvedOutroStart
        if (!hasIntro || !hasOutro) {
            val metaForSkip = episodeMetaByKey[cleanKey]
                ?: getEpisodeDownloads().firstOrNull { it.episodeKey == cleanKey }
            val skipTitle = metaForSkip?.title?.takeIf { it.isNotBlank() } ?: cleanKey.substringBefore(":")
            val skipEp = metaForSkip?.ep?.takeIf { it.isNotBlank() } ?: cleanKey.split(":").getOrNull(1).orEmpty()
            if (skipTitle.isNotBlank() && skipEp.isNotBlank()) {
                val fallbackSkip = runCatching {
                    runBlocking(Dispatchers.IO) {
                        withTimeoutOrNull(4_000L) {
                            SkipTimesResolver.resolve(skipTitle, skipEp, fastTimeout = true)
                        }
                    }
                }.getOrNull()
                if (fallbackSkip != null && fallbackSkip.hasAny) {
                    val fbHasIntro = fallbackSkip.introStart >= 0.0 && fallbackSkip.introEnd > fallbackSkip.introStart
                    val fbHasOutro = fallbackSkip.outroStart >= 0.0 && fallbackSkip.outroEnd > fallbackSkip.outroStart
                    var mergedAny = false
                    if (!hasIntro && fbHasIntro) {
                        resolvedIntroStart = fallbackSkip.introStart
                        resolvedIntroEnd = fallbackSkip.introEnd
                        mergedAny = true
                    }
                    if (!hasOutro && fbHasOutro) {
                        resolvedOutroStart = fallbackSkip.outroStart
                        resolvedOutroEnd = fallbackSkip.outroEnd
                        mergedAny = true
                    }
                    if (mergedAny) {
                        saveEpisodeStreamExtras(
                            episodeKey = cleanKey,
                            tracksArray = null,
                            introStart = resolvedIntroStart,
                            introEnd = resolvedIntroEnd,
                            outroStart = resolvedOutroStart,
                            outroEnd = resolvedOutroEnd,
                            referer = null
                        )
                        logger.log(
                            "MKV",
                            "Resolved fallback skip times (AniSkip/IntroDB) for $cleanKey: intro=${resolvedIntroStart.toInt()}..${resolvedIntroEnd.toInt()}s, outro=${resolvedOutroStart.toInt()}..${resolvedOutroEnd.toInt()}s"
                        )
                    }
                }
            }
        }
        val chapters = buildPartitionedChapters(
            introStartSec = resolvedIntroStart,
            introEndSec = resolvedIntroEnd,
            outroStartSec = resolvedOutroStart,
            outroEndSec = resolvedOutroEnd
        )

        val epLangHint = episodeMetaByKey[cleanKey]?.lang?.lowercase().orEmpty()
        val extraAudioInputs = mutableListOf<MkvPacker.AudioTrackInput>()
        val tempExtraAudioFiles = mutableListOf<File>()
        val missingOrFailedTracks = mutableListOf<String>()

        val primaryRendId: String
        val primaryAudioLabel: String
        val primaryAudioLang: String
        val expectedTrackCount: Int

        if (inventory != null && inventory.inventoryFinalized && validInventoryRends.isNotEmpty()) {
            val primaryRec = validInventoryRends.firstOrNull { it.renditionId == inventory.primaryRenditionId }
                ?: validInventoryRends.firstOrNull { it.isSelected }
                ?: validInventoryRends.firstOrNull { it.isDefault }
                ?: validInventoryRends.first()
            primaryRendId = primaryRec.renditionId
            primaryAudioLabel = primaryRec.name
            primaryAudioLang = when {
                primaryRec.language.startsWith("en", true) || primaryRec.name.contains("eng", true) -> "eng"
                primaryRec.language.startsWith("ja", true) || primaryRec.name.contains("jap", true) || primaryRec.name.contains("nat", true) -> "jpn"
                primaryRec.language.length >= 2 -> primaryRec.language.take(3).lowercase()
                else -> "und"
            }
            val wantAllAudioNow = effectiveDownloadAllAudio(cleanKey)
            val secondaryRecs = if (wantAllAudioNow) {
                validInventoryRends.filter { it.renditionId != primaryRendId }
            } else emptyList()
            expectedTrackCount = 1 + secondaryRecs.size
            val v2ManifestsById = loadExtraAudioManifestsV2(cleanKey).associateBy { it.renditionId }
            val secCount = secondaryRecs.size.coerceAtLeast(1)
            secondaryRecs.forEachIndexed { idx, rec ->
                val baseAudioFrac = 0.78f + (0.15f * idx.toFloat() / secCount.toFloat())
                val spanAudioFrac = 0.15f / secCount.toFloat()
                val trackStageLabel = "Fetching ${rec.name} audio (${idx + 1}/${secondaryRecs.size})…"
                offlineEngine.updateStageProgress(cleanKey, baseAudioFrac, trackStageLabel, DownloadStatus.DOWNLOADING, originatingGen)
                val outFile = File(epDir, "audio_extra_${idx + 1}.ts")
                val v2 = v2ManifestsById[rec.renditionId]
                val lastEmitMs = java.util.concurrent.atomic.AtomicLong(0L)
                val emitSmoothAudioProgress: (Int, Int) -> Unit = { done, tot ->
                    val now = System.currentTimeMillis()
                    val prev = lastEmitMs.get()
                    if (done == tot || (now - prev >= 150L && lastEmitMs.compareAndSet(prev, now))) {
                        val p = baseAudioFrac + spanAudioFrac * (done.toFloat() / tot.coerceAtLeast(1).toFloat())
                        offlineEngine.updateStageProgress(cleanKey, p, trackStageLabel, DownloadStatus.DOWNLOADING, originatingGen)
                    }
                }
                val (ok, reason) = if (v2 != null) {
                    downloadCapturedAudioManifestV2ToTs(v2, outFile, epDir, cleanKey, originatingGen, emitSmoothAudioProgress)
                } else {
                    val persistedRends = audioRenditionsByEpisode[cleanKey].orEmpty()
                        .ifEmpty { loadPersistedAudioRenditions(cleanKey) }
                    val resolvedReferer = persistedRends.firstOrNull { it.uri == rec.uri }?.referer
                        ?: persistedRends.firstOrNull { !it.referer.isNullOrBlank() }?.referer
                        ?: episodeMetaByKey[cleanKey]?.watchUrl?.takeIf { it.startsWith("http", true) }
                    val legacyRend = HlsAudioRendition(rec.name, rec.language, rec.uri, false, resolvedReferer)
                    val okLegacy = downloadSecondaryAudioRenditionToTs(legacyRend, outFile, epDir, cleanKey, originatingGen, emitSmoothAudioProgress)
                    okLegacy to (if (okLegacy) "OK" else (rec.failureReason ?: "Secondary manifest missing and fallback fetch failed"))
                }
                if (ok && outFile.exists() && outFile.length() > 8 * 1024L) {
                    val lc = when {
                        rec.language.startsWith("en", true) || rec.name.contains("eng", true) -> "eng"
                        rec.language.startsWith("ja", true) || rec.name.contains("jap", true) || rec.name.contains("nat", true) -> "jpn"
                        rec.language.length >= 2 -> rec.language.take(3).lowercase()
                        else -> "und"
                    }
                    extraAudioInputs.add(MkvPacker.AudioTrackInput(outFile, rec.name, lc, isDefault = false, trackId = rec.renditionId))
                    tempExtraAudioFiles.add(outFile)
                } else {
                    missingOrFailedTracks.add("${rec.name}(${rec.renditionId}): $reason")
                }
            }
        } else {
            // Fallback for extension HLS or legacy pre-inventory downloads
            val renditions = audioRenditionsByEpisode[cleanKey].orEmpty()
                .ifEmpty { loadPersistedAudioRenditions(cleanKey) }
            val matchedPrimary = if (renditions.isNotEmpty()) {
                renditions.firstOrNull { r ->
                    (epLangHint == "dub" && (r.language.startsWith("en", true) || r.name.contains("eng", true) || r.name.contains("dub", true))) ||
                        (epLangHint == "sub" && (r.language.startsWith("ja", true) || r.name.contains("jap", true) || r.name.contains("nat", true)))
                } ?: renditions.firstOrNull { it.isDefault } ?: renditions.first()
            } else null
            primaryAudioLabel = matchedPrimary?.name ?: if (epLangHint == "dub") "English" else "Japanese"
            primaryAudioLang = if (primaryAudioLabel.contains("eng", true) || primaryAudioLabel.contains("dub", true)) "eng" else "jpn"
            primaryRendId = matchedPrimary?.let { AudioCaptureUtils.computeStableRenditionId("", it.language, it.uri) } ?: "primary"
            if (effectiveDownloadAllAudio(cleanKey) && renditions.size >= 2) {
                val pRend = matchedPrimary ?: renditions.first()
                val seen = HashSet<String>().apply { add(pRend.uri.trim()) }
                val secList = renditions.filter { seen.add(it.uri.trim()) }
                expectedTrackCount = 1 + secList.size
                val v2List = loadExtraAudioManifestsV2(cleanKey)
                val secCount = secList.size.coerceAtLeast(1)
                secList.forEachIndexed { idx, rend ->
                    val baseAudioFrac = 0.78f + (0.15f * idx.toFloat() / secCount.toFloat())
                    val spanAudioFrac = 0.15f / secCount.toFloat()
                    val trackStageLabel = "Fetching ${rend.name} audio (${idx + 1}/${secList.size})…"
                    offlineEngine.updateStageProgress(cleanKey, baseAudioFrac, trackStageLabel, DownloadStatus.DOWNLOADING, originatingGen)
                    val outFile = File(epDir, "audio_extra_${idx + 1}.ts")
                    val rid = AudioCaptureUtils.computeStableRenditionId("", rend.language, rend.uri)
                    val v2 = v2List.firstOrNull { it.renditionId == rid || it.trackUrl == rend.uri }
                    val lastEmitMs = java.util.concurrent.atomic.AtomicLong(0L)
                    val emitSmoothAudioProgress: (Int, Int) -> Unit = { done, tot ->
                        val now = System.currentTimeMillis()
                        val prev = lastEmitMs.get()
                        if (done == tot || (now - prev >= 150L && lastEmitMs.compareAndSet(prev, now))) {
                            val p = baseAudioFrac + spanAudioFrac * (done.toFloat() / tot.coerceAtLeast(1).toFloat())
                            offlineEngine.updateStageProgress(cleanKey, p, trackStageLabel, DownloadStatus.DOWNLOADING, originatingGen)
                        }
                    }
                    val (ok, reason) = if (v2 != null) {
                        downloadCapturedAudioManifestV2ToTs(v2, outFile, epDir, cleanKey, originatingGen, emitSmoothAudioProgress)
                    } else {
                        val okL = downloadSecondaryAudioRenditionToTs(rend, outFile, epDir, cleanKey, originatingGen, emitSmoothAudioProgress)
                        okL to (if (okL) "OK" else "Secondary audio download failed")
                    }
                    if (ok && outFile.exists() && outFile.length() > 8 * 1024L) {
                        val lc = when {
                            rend.language.startsWith("en", true) || rend.name.contains("eng", true) -> "eng"
                            rend.language.startsWith("ja", true) || rend.name.contains("jap", true) || rend.name.contains("nat", true) -> "jpn"
                            rend.language.length >= 2 -> rend.language.take(3).lowercase()
                            else -> "und"
                        }
                        extraAudioInputs.add(MkvPacker.AudioTrackInput(outFile, rend.name, lc, isDefault = false, trackId = rid))
                        tempExtraAudioFiles.add(outFile)
                    } else {
                        missingOrFailedTracks.add("${rend.name}($rid): $reason")
                    }
                }
            } else {
                expectedTrackCount = if (expectedPrimarySource == PrimaryAudioSource.NONE) 0 else 1
            }
        }

        val downloadedAudioCount = (if (audioTs != null || expectedPrimarySource == PrimaryAudioSource.MUXED_IN_VIDEO) 1 else 0) + extraAudioInputs.size
        if (missingOrFailedTracks.isNotEmpty()) {
            val summary = "Expected audio tracks: $expectedTrackCount | Successfully downloaded: $downloadedAudioCount | Included in MKV: 0 | Missing: ${missingOrFailedTracks.size} | Pack verification: FAIL (${missingOrFailedTracks.joinToString("; ")})"
            logger.log("MKV", summary, isError = true)
            offlineEngine.markPackingFailed(cleanKey, "Missing expected audio track(s): ${missingOrFailedTracks.joinToString("; ")}", originatingGen)
            return
        }

        offlineEngine.markPackingMkv(cleanKey, originatingGen)
        val t0 = System.currentTimeMillis()
        val epFontsDir = File(epDir, "fonts")
        val extMpvFontsDir = File(appContext.filesDir, "mpv_fonts")
        val fontAttachments = runCatching {
            val isSupportedFont = { f: File ->
                f.isFile && f.length() in 1_024L..(12L * 1024L * 1024L) && (
                    f.extension.equals("ttf", ignoreCase = true) ||
                        f.extension.equals("otf", ignoreCase = true) ||
                        f.extension.equals("woff", ignoreCase = true) ||
                        f.extension.equals("woff2", ignoreCase = true)
                    )
            }
            val epFonts = epFontsDir.listFiles()?.filter(isSupportedFont).orEmpty()
            val sourceFiles = epFonts.ifEmpty {
                extMpvFontsDir.listFiles()?.filter(isSupportedFont).orEmpty()
            }
            sourceFiles.map { f ->
                val mime = when (f.extension.lowercase(Locale.US)) {
                    "otf" -> "application/vnd.ms-opentype"
                    "woff" -> "font/woff"
                    "woff2" -> "font/woff2"
                    else -> "application/x-truetype-font"
                }
                MkvPacker.AttachmentInput(f.name, mime, f)
            }
        }.getOrDefault(emptyList())

        val preferredDefLang = (effectiveDefaultAudioLang(cleanKey) ?: epLangHint).lowercase(Locale.US)
        val wantDubDef = preferredDefLang.contains("dub") || preferredDefLang.startsWith("en")
        val wantSubDef = preferredDefLang.contains("sub") || preferredDefLang.startsWith("ja") || preferredDefLang.startsWith("jp")
        val primaryMatchesDef = when {
            wantDubDef -> primaryAudioLang.startsWith("en", true) || primaryAudioLabel.contains("eng", true) || primaryAudioLabel.contains("dub", true)
            wantSubDef -> primaryAudioLang.startsWith("jp", true) || primaryAudioLang.startsWith("ja", true) || primaryAudioLabel.contains("jap", true) || primaryAudioLabel.contains("sub", true)
            else -> true
        }
        var extraMatchedIdx = -1
        if (!primaryMatchesDef && extraAudioInputs.isNotEmpty()) {
            extraMatchedIdx = extraAudioInputs.indexOfFirst { tr ->
                when {
                    wantDubDef -> tr.langCode.startsWith("en", true) || tr.label.contains("eng", true) || tr.label.contains("dub", true)
                    wantSubDef -> tr.langCode.startsWith("jp", true) || tr.langCode.startsWith("ja", true) || tr.label.contains("jap", true) || tr.label.contains("sub", true)
                    else -> false
                }
            }
        }
        val primaryIsDefault = (extraMatchedIdx < 0)
        val finalExtraAudioInputs = extraAudioInputs.mapIndexed { idx, tr ->
            tr.copy(isDefault = (idx == extraMatchedIdx))
        }
        val stagedCandidateMkv = File(epDir, "episode_gen_${originatingGen}_${System.nanoTime()}.mkv.staged")
        val res = MkvPacker.packToMkv(
            videoTs = videoTs,
            audioTs = audioTs,
            subtitles = subs,
            chapters = chapters,
            outputMkv = stagedCandidateMkv,
            attachments = fontAttachments,
            primaryAudioLabel = primaryAudioLabel,
            primaryAudioLang = primaryAudioLang,
            extraAudioTracks = finalExtraAudioInputs,
            primaryAudioTrackId = if (audioTs != null) primaryRendId else "",
            primaryAudioIsDefault = primaryIsDefault
        )

        val expectedIdsForVerify = if (audioTs != null) {
            (listOf(primaryRendId) + extraAudioInputs.map { it.trackId }).toSet()
        } else emptySet()
        val includedCount = res.includedAudioTrackIds.size + (if (res.muxedAudioIncluded) 1 else 0)
        val audioVerificationPassed = when (expectedPrimarySource) {
            PrimaryAudioSource.SEPARATE_RENDITION ->
                res.includedAudioTrackIds.toSet() == expectedIdsForVerify && res.rejectedAudioTracks.isEmpty()
            PrimaryAudioSource.MUXED_IN_VIDEO ->
                res.muxedAudioIncluded && res.rejectedAudioTracks.isEmpty()
            PrimaryAudioSource.NONE ->
                res.primaryAudioClassification == MkvPacker.PmtAudioClassification.NONE && res.rejectedAudioTracks.isEmpty()
            PrimaryAudioSource.UNSUPPORTED_AUDIO, PrimaryAudioSource.UNKNOWN -> false
        }

        val missingAfterPack = (expectedTrackCount - includedCount).coerceAtLeast(0)
        if (!res.success || !stagedCandidateMkv.exists() || stagedCandidateMkv.length() < 64 * 1024L || !audioVerificationPassed) {
            runCatching { stagedCandidateMkv.delete() }
            val rejectInfo = res.rejectedAudioTracks.joinToString("; ") { "${it.first}:${it.second}" }.ifBlank { res.reason }
            logger.log(
                "MKV",
                "Expected audio tracks: $expectedTrackCount | Successfully downloaded: $downloadedAudioCount | Included in MKV: $includedCount | Missing: $missingAfterPack | Pack verification: FAIL ($rejectInfo)",
                isError = true
            )
            offlineEngine.markPackingFailed(cleanKey, "MKV verification failed ($rejectInfo)", originatingGen)
            return
        }

        // Compute full-file SHA-256 on the staged candidate BEFORE Phase 1 commit
        val candidateSha256 = runCatching { AudioCaptureUtils.computeFileSha256(stagedCandidateMkv) }.getOrNull()
        val candidateSize = stagedCandidateMkv.length()
        if (candidateSha256.isNullOrBlank()) {
            runCatching { stagedCandidateMkv.delete() }
            offlineEngine.markPackingFailed(cleanKey, "Failed computing full-file SHA-256 for staged MKV", originatingGen)
            return
        }

        // Phase 1: Atomically replace episode.mkv WITHOUT marking COMPLETED and WITHOUT deleting source TS files
        val replaced = offlineEngine.replaceMkvFileAtomically(
            episodeKey = cleanKey,
            originatingGeneration = originatingGen,
            stagedMkvFile = stagedCandidateMkv,
            finalMkvFile = mkvOut
        )
        if (!replaced) {
            runCatching { stagedCandidateMkv.delete() }
            logger.log("MKV", "Skipped committing staged MKV for $cleanKey (stale generation or atomic rename failed); source files preserved")
            return
        }

        // Write verified sidecar pack_manifest.json atomically BEFORE Phase 2 completion & cleanup
        val sidecar = MkvPackVerificationMeta(
            generation = originatingGen,
            mkvSizeBytes = candidateSize,
            mkvSha256 = candidateSha256,
            primaryAudioSource = expectedPrimarySource,
            expectedAudioIds = expectedIdsForVerify.toList(),
            includedAudioIds = res.includedAudioTrackIds,
            muxedAudioIncluded = res.muxedAudioIncluded,
            passed = true
        )
        val sidecarOk = AudioCaptureUtils.writeJsonAtomically(packManifestFile, sidecar.toJson().toString())
        if (!sidecarOk) {
            offlineEngine.markPackingFailed(cleanKey, "Failed persisting pack_manifest.json sidecar; source files preserved", originatingGen)
            return
        }

        // Phase 2: Mark COMPLETED and clean up source TS files ONLY after sidecar persisted cleanly
        val finalized = offlineEngine.finalizeVerifiedMkvCommit(
            episodeKey = cleanKey,
            originatingGeneration = originatingGen,
            finalMkvFile = mkvOut,
            preverifiedSha256 = candidateSha256
        ) {
            invalidateExportMetaCache(episodeKey = cleanKey)
            episodeAllAudioOverride.remove(cleanKey)
            episodeDefaultAudioLangOverride.remove(cleanKey)
            runCatching { videoTs.delete() }
            runCatching { audioTs?.delete() }
            tempExtraAudioFiles.forEach { runCatching { it.delete() } }
            runCatching { File(epDir, "video_index.m3u8").delete() }
            runCatching { File(epDir, "fonts").deleteRecursively() }
            runCatching { File(epDir, "keys").deleteRecursively() }
            runCatching { File(epDir, "subs").deleteRecursively() }
        }
        if (finalized) {
            val dt = System.currentTimeMillis() - t0
            logger.log(
                "MKV",
                "Expected audio tracks: $expectedTrackCount | Successfully downloaded: $downloadedAudioCount | Included in MKV: $includedCount | Missing: 0 | Pack verification: PASS (${mkvOut.length() / (1024 * 1024)} MB, ${res.videoFrames}v/${res.audioFrames}a, ${subs.size} subs, ${chapters.size} ch, ${fontAttachments.size} fonts in ${dt}ms)"
            )
        }
    }

    val downloadProgressFlow: StateFlow<Map<String, DownloadProgressState>>
        get() = offlineEngine.progressMap

    val offlineEpisodesFlow: StateFlow<List<EpisodeDownloadMeta>>
        get() = offlineEngine.episodesFlow

    fun setOnEpisodeStatusChanged(listener: ((String, DownloadStatus, String?, Long) -> Unit)?) {
        offlineEngine.onEpisodeStatusChanged = listener
    }

    fun pauseEpisodeDownload(episodeKey: String, expectedGeneration: Long? = null) {
        offlineEngine.markPaused(episodeKey, expectedGeneration)
    }

    fun exportEpisodeMkvToStorage(episodeKey: String): Result<String> {
        return offlineEngine.exportEpisodeMkvToStorage(appContext, episodeKey)
    }

    fun exportSeriesToStorage(
        slug: String,
        onProgress: ((done: Int, total: Int, currentTitle: String) -> Unit)? = null
    ): Result<Pair<Int, String>> {
        return offlineEngine.exportSeriesToStorage(appContext, slug, onProgress)
    }

    fun getOfflinePlaybackMedia(episodeKey: String): OfflinePlaybackMedia? {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return null
        offlineEngine.getPlaybackMedia(clean)?.let { return it }
        val legacyPl = buildLocalFilePlaylist(clean)
        return if (legacyPl != null && legacyPl.exists() && legacyPl.length() > 20L) {
            OfflinePlaybackMedia(legacyPlaylistFile = legacyPl)
        } else null
    }

    fun findDownloadedEpisodeForWatch(slug: String, ep: String, preferredLang: String = ""): EpisodeDownloadMeta? {
        offlineEngine.findPlayableEpisodeForSlugEp(slug, ep, preferredLang)?.let { return it }
        val cleanSlug = slug.trim()
        val cleanEp = ep.trim()
        if (cleanSlug.isBlank() || cleanEp.isBlank()) return null
        return getEpisodeDownloads().firstOrNull {
            (it.slug.equals(cleanSlug, ignoreCase = true) || it.episodeKey.startsWith("$cleanSlug:")) &&
                it.ep == cleanEp &&
                (it.downloadedSegments > 0 || it.totalBytes > 64 * 1024L)
        }
    }

    fun cancelEpisodeDownload(episodeKey: String) {
        val clean = episodeKey.trim()
        pinnedEpisodes.remove(clean)
        offlineEngine.cancelDownload(clean)
        activeEpisodeJobs.remove(clean)?.forEach { it.cancel() }
        if (!offlineEngine.hasCompletedMkvOrMp4(clean)) {
            episodeMetaByKey.remove(clean)
            episodeMetaByKey.remove(episodeKey)
            invalidateExportMetaCache(episodeKey = clean)
        } else {
            episodeMetaByKey[episodeKey]?.let {
                episodeMetaByKey[episodeKey] = it.copy(isDownloading = false)
            }
        }
        onEpisodeProgressChanged?.invoke(episodeKey, 0f)
    }

    fun saveRawAesKey(episodeKey: String, isAudioTrack: Boolean, keyB64: String, keyIvHex: String) {
        val clean = episodeKey.trim().ifBlank { activeEpisodeKey.trim() }
        if (clean.isBlank() || keyB64.isBlank()) return
        offlineEngine.saveRawAesKey(clean, isAudioTrack, keyB64, keyIvHex)
        scope.launch {
            runCatching {
                val raw = android.util.Base64.decode(keyB64, android.util.Base64.DEFAULT)
                if (raw.size != 16) {
                    logger.log("HLS", "Rejected invalid AES-128 key length (${raw.size} bytes) for $clean", isError = true)
                    return@runCatching
                }
                val keyBytes = raw
                val epHash = cacheKey(clean)
                val suffix = if (isAudioTrack) "_audio" else "_video"
                synchronized(playlistLock) {
                    val keyFile = File(playlistsDir, "${epHash}${suffix}.key")
                    val ivFile = File(playlistsDir, "${epHash}${suffix}.iv")
                    keyFile.writeBytes(keyBytes)
                    if (keyIvHex.isNotBlank()) ivFile.writeText(keyIvHex.trim(), Charsets.UTF_8)
                    val ivPart = if (keyIvHex.isNotBlank()) ",IV=$keyIvHex" else ""
                    val keyTagLine = "#EXT-X-KEY:METHOD=AES-128,URI=\"${keyFile.toURI()}\"$ivPart"
                    val targets = if (isAudioTrack) {
                        listOf(File(playlistsDir, "${epHash}_audio.m3u8"))
                    } else {
                        listOf(File(playlistsDir, "${epHash}_video.m3u8"), File(playlistsDir, "$epHash.m3u8"))
                    }
                    targets.forEach { pl ->
                        if (pl.exists() && pl.length() > 20L) {
                            val content = pl.readText(Charsets.UTF_8)
                            if (!content.contains("#EXT-X-KEY:", ignoreCase = true)) {
                                val updated = content.replace("#EXT-X-MEDIA-SEQUENCE:0", "#EXT-X-MEDIA-SEQUENCE:0\n$keyTagLine")
                                pl.writeText(updated, Charsets.UTF_8)
                            }
                        }
                    }
                }
                logger.log("HLS", "Saved raw 16-byte AES-128 key ($suffix) for $clean")
            }
        }
    }

    fun deleteEpisodeCache(episodeKey: String) {
        invalidateExportMetaCache(episodeKey = episodeKey, slug = episodeKey.substringBefore(":"))
        offlineEngine.deleteEpisode(episodeKey)
        cancelEpisodeDownload(episodeKey)
        val cleanEpKey = episodeKey.trim()
        pinnedEpisodes.remove(episodeKey)
        episodeMetaByKey.remove(episodeKey)
        audioRenditionsByEpisode.remove(cleanEpKey)
        extraAudioManifestsByEpisode.remove(cleanEpKey)
        extraAudioManifestsV2ByEpisode.remove(cleanEpKey)
        audioInventoryByEpisode.remove(cleanEpKey)
        boundHlsSessionByEpisode.remove(cleanEpKey)
        episodeAllAudioOverride.remove(cleanEpKey)
        episodeDefaultAudioLangOverride.remove(cleanEpKey)
        lastProgressEmitMs.remove(cleanEpKey)
        val matching = metaByKey.values.filter { it.episodeKey == episodeKey }.map { it.key }
        for (k in matching) {
            runCatching { File(cacheDir, k).delete() }
            removeMeta(k)
        }
        val epHash = cacheKey(episodeKey.trim())
        val deletedSlug = episodeKey.trim().substringBefore(":")
        listOf(
            "$epHash.m3u8", "${epHash}_video.m3u8", "${epHash}_audio.m3u8",
            "${epHash}_video_local.m3u8", "${epHash}_audio_local.m3u8", "${epHash}_master.m3u8",
            "${epHash}_local.m3u8", "${epHash}_video.key", "${epHash}_audio.key", "${epHash}_video.iv", "${epHash}_audio.iv"
        ).forEach { name ->
            runCatching { File(playlistsDir, name).delete() }
        }
        runCatching { File(metadataDir, "ep_${epHash}_comments.json").delete() }
        runCatching { File(metadataDir, "ep_${epHash}_subs.vtt").delete() }
        runCatching { File(metadataDir, "ep_${epHash}_subs.ass").delete() }
        runCatching { File(metadataDir, "ep_${epHash}_subs.srt").delete() }
        runCatching { File(metadataDir, "ep_${epHash}_subs.sup").delete() }
        runCatching { File(metadataDir, "ep_${epHash}_subs_manifest.json").delete() }
        runCatching { File(metadataDir, "ep_${epHash}_extras.json").delete() }
        runCatching { File(metadataDir, "ep_${epHash}_resume.txt").delete() }
        metadataDir.listFiles { _, name -> name.startsWith("ep_${epHash}_sub_") }?.forEach { runCatching { it.delete() } }
        val hasOtherEpForSlug = episodeMetaByKey.values.any { it.slug.equals(deletedSlug, ignoreCase = true) } ||
            offlineEngine.getEpisodes().any { it.slug.equals(deletedSlug, ignoreCase = true) }
        if (deletedSlug.isNotBlank() && !hasOtherEpForSlug) {
            runCatching { File(metadataDir, "anime_${cacheKey(deletedSlug).take(24)}_meta.json").delete() }
        }
        synchronized(indexLock) { saveIndexLocked() }
        logger.log("HLS", "Deleted cached episode: $episodeKey (${matching.size} segments)")
    }

    fun prefetchExactUrls(
        urls: List<String>,
        referer: String?,
        episodeKey: String? = null,
        preloadMode: String = SitePrefs.PRELOAD_MANUAL,
        manualSeconds: Int = 300,
        durations: List<Double>? = null,
        startIndex: Int = 0,
        forceFull: Boolean = false,
        isAudioTrack: Boolean = false,
        keyUrl: String = "",
        keyIvHex: String = "",
        fromBackground: Boolean = false,
        mediaSequence: Long = 0L,
        hasDiscontinuity: Boolean = false,
        normalizedManifest: NormalizedTrackManifest? = null,
        originatingGeneration: Long = 0L,
        userExplicitBuffer: Boolean = false
    ) {
        if (urls.isEmpty()) return
        val epKey = episodeKey?.trim().orEmpty().ifBlank { if (fromBackground) "" else activeEpisodeKey }
        if (fromBackground && epKey.isBlank()) return
        val resolvedGen = AniyomiMatcherRules.resolveOriginatingGeneration(
            explicitGeneration = originatingGeneration,
            currentActiveGeneration = if (epKey.isNotBlank()) offlineEngine.getEpisodeGeneration(epKey) else 0L,
            fromBackground = fromBackground
        ) ?: return
        if (epKey.isNotBlank() && !fromBackground) {
            if (activeEpisodeKey.isNotBlank() && activeEpisodeKey != epKey) {
                cancelOtherEpisodePrefetches(epKey)
            }
            activeEpisodeKey = epKey
        }

        val headers = LinkedHashMap<String, String>()
        if (!referer.isNullOrBlank()) {
            headers["Referer"] = referer
            runCatching {
                val u = URI(referer)
                if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) {
                    headers["Origin"] = "${u.scheme}://${u.host}"
                }
            }
        }

        val currentOwner = if (epKey.isNotBlank()) ownershipRegistry.currentOwner(epKey) else DownloadOwner.NONE
        val isExternalOwnerActive = currentOwner == DownloadOwner.EXTENSION_DIRECT ||
            currentOwner == DownloadOwner.EXTENSION_HLS ||
            (currentOwner == DownloadOwner.BUILTIN && !fromBackground)
        val alreadyPackedMedia = epKey.isNotBlank() && offlineEngine.hasCompletedMkvOrMp4(epKey)
        val isPinnedEp = epKey.isNotBlank() && (pinnedEpisodes.contains(epKey) || offlineEngine.hasEpisode(epKey))
        // Single-owner arbitration across Extension, Background Built-in, and Foreground Watch-Page:
        // Foreground WebView never starts Engine 2 Stream-Append when Extension or Background Built-in owns
        // this episode or when a completed MKV/MP4 already exists (online playback & Engine 1 buffer continue untouched).
        val allowEngine2 = epKey.isNotBlank() && (
            (fromBackground && (currentOwner == DownloadOwner.BUILTIN || currentOwner == DownloadOwner.NONE)) ||
                (!fromBackground && !isExternalOwnerActive && !alreadyPackedMedia && forceFull)
        )
        if (allowEngine2) {
            val effectiveGen = if (!fromBackground && resolvedGen <= 0L) {
                offlineEngine.ensureForegroundGeneration(epKey) {
                    ownershipRegistry.allocateStandaloneGeneration()
                }
            } else {
                resolvedGen
            }
            if (forceFull) pinnedEpisodes.add(epKey)
            cancelAllEngine1Prefetches()
            logger.hlsPlaylists.incrementAndGet()
            if (normalizedManifest != null) {
                offlineEngine.enqueueNormalizedTrack(
                    manifest = normalizedManifest,
                    headers = headers,
                    originatingGeneration = effectiveGen
                )
            } else {
                offlineEngine.enqueueTrackDownload(
                    episodeKey = epKey,
                    urls = urls,
                    headers = headers,
                    durations = durations ?: emptyList(),
                    isAudioTrack = isAudioTrack,
                    keyUrl = keyUrl,
                    keyIvHex = keyIvHex,
                    mediaSequence = mediaSequence,
                    hasDiscontinuity = hasDiscontinuity,
                    originatingGeneration = effectiveGen
                )
            }
            return
        }

        // On-demand Buffer firewall: Engine 1 NEVER auto-prefetches during normal watching.
        // It only runs when the user explicitly taps the watch-page Buffer button, and yields
        // completely whenever any Engine 2 offline download is active.
        if (!userExplicitBuffer) {
            return
        }
        if (alreadyPackedMedia || currentOwner != DownloadOwner.NONE || offlineEngine.hasAnyActiveDownload() || (epKey.isNotBlank() && offlineEngine.isEpisodeActivelyDownloading(epKey))) {
            return
        }

        // Engine 1: Session-only full-episode on-demand buffer (isolated from Offline Downloads)
        if (!hasEnoughDiskSpace(300L)) {
            logger.log("HLS", "ON_DEMAND_BUFFER skipped: less than 300 MB free device storage", isError = true)
            return
        }
        val prevBufEp = activeBufferEpisodeKey
        if (epKey.isNotBlank() && prevBufEp.isNotBlank() && prevBufEp != epKey) {
            cancelAllEngine1Prefetches()
            clearSessionBufferInternal()
        }
        if (epKey.isNotBlank()) activeBufferEpisodeKey = epKey

        val effectiveStart = startIndex
        val safeStart = effectiveStart.coerceIn(0, (urls.size - 1).coerceAtLeast(0))
        val remaining = urls.subList(safeStart, urls.size)

        logger.hlsPlaylists.incrementAndGet()
        val targetBatch = remaining
        val trackTag = if (isAudioTrack) "AUDIO" else "VIDEO"
        logger.log("HLS", "ON_DEMAND_BUFFER ($trackTag): buffering full remaining ${targetBatch.size}/${urls.size} segments from #$safeStart${if (keyUrl.isNotBlank()) " [AES-128]" else ""}")
        val batchDurs = if (durations != null && durations.size == urls.size) {
            durations.subList(safeStart, (safeStart + targetBatch.size).coerceAtMost(durations.size))
        } else emptyList()
        schedulePrefetch(
            urls = targetBatch,
            headers = headers,
            episodeKey = epKey,
            totalEpisodeSegs = urls.size,
            durations = durations ?: batchDurs,
            isAudioTrack = isAudioTrack,
            keyUrl = keyUrl,
            keyIvHex = keyIvHex,
            fullPlaylistUrls = urls
        )
    }

    fun interceptIfApplicable(
        request: WebResourceRequest,
        forcedEpisodeKey: String? = null,
        originatingGeneration: Long = 0L,
        fromBackground: Boolean = false
    ): WebResourceResponse? {
        val url = request.url?.toString() ?: return null
        val method = request.method?.uppercase() ?: "GET"
        if (method != "GET") return null
        val hasRange = request.requestHeaders?.keys?.any { it.equals("range", ignoreCase = true) } == true
        if (hasRange) return null
        if (fromBackground && originatingGeneration <= 0L) return null
        val effectiveEpKey = forcedEpisodeKey?.trim()?.takeIf { it.isNotBlank() }
            ?: if (fromBackground) "" else activeEpisodeKey.trim()
        val lowerUrl = url.lowercase()
        val path = request.url?.path?.lowercase() ?: ""
        val origin = request.requestHeaders?.entries
            ?.firstOrNull { it.key.equals("origin", ignoreCase = true) }
            ?.value

        if (path.endsWith(".m3u8") || lowerUrl.contains(".m3u8")) {
            // Never hijack live .m3u8 playlists during normal foreground watching (preserves CDN cookies,
            // headers, and redirects so online playback never fails with TypeError: Failed to fetch).
            if (!fromBackground) return null
            return handlePlaylist(url, request.requestHeaders, origin, effectiveEpKey, originatingGeneration, fromBackground)
        }

        // Fast-path skip for static page assets & API calls (avoids SHA-256 + disk stat on 95% of requests!)
        if (path.endsWith(".vtt") || path.endsWith(".ass") || path.endsWith(".srt")) {
            val ref = request.requestHeaders["Referer"] ?: request.requestHeaders["referer"]
            if (effectiveEpKey.isNotBlank()) cacheSubtitleUrlForEpisode(effectiveEpKey, url, ref)
            return null
        }
        val reqHost = request.url?.host?.lowercase() ?: ""
        if (isNonHlsStaticPath(path) || isKnownSiteOrImageHost(reqHost)) return null
        if (metaByKey.isEmpty() && inFlight.isEmpty()) return null

        // 1. Exact URL key hit (check in-memory index BEFORE touching disk!)
        val exactKey = cacheKey(url)
        if (metaByKey.containsKey(exactKey)) {
            val exactFile = File(cacheDir, exactKey)
            if (exactFile.exists() && exactFile.length() > 0L) {
                return serveHit(exactFile, path, origin)
            }
        }

        // 2. Token-resilient episode (incl. lang:server) + parentDir/segment hit (#13)
        val epKey = effectiveEpKey
        val segName = extractSegmentName(path)
        if (epKey.isNotBlank() && segName.isNotBlank()) {
            val mappedKey = keyByEpisodeSeg["$epKey|$segName"]
            if (mappedKey != null) {
                val mappedFile = File(cacheDir, mappedKey)
                if (mappedFile.exists() && mappedFile.length() > 0L) {
                    return serveHit(mappedFile, path, origin)
                }
            }
        }

        // 3. Await in-flight prefetch with tight 350ms cap so WebView's IO thread never stalls
        val pending = inFlight[exactKey]
        if (pending != null) {
            val file = runCatching {
                runBlocking { withTimeoutOrNull(minOf(INFLIGHT_AWAIT_MS, 350L)) { pending.await() } }
            }.getOrNull()
            if (file != null && file.exists() && file.length() > 0L) {
                return serveHit(file, path, origin)
            }
        }

        return null
    }

    private fun serveHit(file: File, path: String, origin: String?): WebResourceResponse {
        file.setLastModified(System.currentTimeMillis())
        val hits = logger.hlsHits.incrementAndGet()
        if (hits <= 5 || hits % 10 == 0) {
            logger.log("HLS", "Cache HIT #$hits (${file.length() / 1024} KB)")
        }
        return buildCachedResponse(file, inferMimeType(path), origin)
    }

    private fun handlePlaylist(
        url: String,
        headers: Map<String, String>?,
        origin: String?,
        effectiveEpKey: String,
        originatingGeneration: Long,
        fromBackground: Boolean = false
    ): WebResourceResponse? {
        val bytes = downloadBytes(url, headers) ?: return null
        val text = bytes.toString(Charsets.UTF_8)

        if (text.contains("#EXT-X-MEDIA:", ignoreCase = true) && text.contains("TYPE=AUDIO", ignoreCase = true)) {
            val baseUri = runCatching { URI(url) }.getOrNull()
            val epKeyNow = effectiveEpKey
            if (baseUri != null && epKeyNow.isNotBlank()) {
                val renditions = mutableListOf<HlsAudioRendition>()
                val uriRe = Regex("URI=\"([^\"]+)\"")
                val nameRe = Regex("NAME=\"([^\"]+)\"")
                val langRe = Regex("LANGUAGE=\"([^\"]+)\"")
                for (rawLine in text.lineSequence()) {
                    val line = rawLine.trim()
                    if (!line.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) continue
                    if (!line.contains("TYPE=AUDIO", ignoreCase = true)) continue
                    val rawUri = uriRe.find(line)?.groupValues?.getOrNull(1).orEmpty()
                    if (rawUri.isBlank()) continue
                    val resolved = runCatching { baseUri.resolve(rawUri).toString() }.getOrDefault(rawUri)
                    val name = nameRe.find(line)?.groupValues?.getOrNull(1).orEmpty().ifBlank { "Audio ${renditions.size + 1}" }
                    val lang = langRe.find(line)?.groupValues?.getOrNull(1).orEmpty().ifBlank { "und" }
                    val isDef = line.contains("DEFAULT=YES", ignoreCase = true)
                    if (renditions.none { it.uri == resolved }) {
                        renditions.add(HlsAudioRendition(name, lang, resolved, isDef, headers?.get("Referer") ?: headers?.get("referer")))
                    }
                }
                if (renditions.size >= 2) {
                    audioRenditionsByEpisode[epKeyNow] = renditions
                    persistAudioRenditions(epKeyNow, renditions)
                    logger.log("HLS", "Detected ${renditions.size} audio tracks in master playlist for $epKeyNow: ${renditions.joinToString { it.name }}")
                }
            }
        }

        // Automatic Engine 1 playlist prefetching is intentionally disabled to save bandwidth.
        // Online buffering only starts when the user explicitly taps the watch-page Buffer button.

        return WebResourceResponse(
            "application/vnd.apple.mpegurl",
            "utf-8",
            200,
            "OK",
            corsHeaders(origin, "no-store"),
            ByteArrayInputStream(bytes)
        )
    }

    /**
     * Builds a local file:// HLS .m3u8 playlist pointing directly to cached segment files on disk
     * so Media3 ExoPlayer plays downloaded episodes 100% offline—even for episodes cached before v4.0.0.
     */
    private fun buildSingleLocalTrackPlaylist(
        savedPl: File,
        outLocal: File,
        fallbackKeyFile: File? = null,
        fallbackIvFile: File? = null
    ): Boolean {
        if (!savedPl.exists() || savedPl.length() <= 20L) return false
        val segEntries = mutableListOf<Pair<File, Double>>()
        var keyLine: String? = null
        synchronized(playlistLock) {
            runCatching {
                var pendingDur = 6.0
                savedPl.readLines().forEach { line ->
                    val t = line.trim()
                    if (t.startsWith("#EXT-X-KEY:", ignoreCase = true)) {
                        keyLine = if (t.contains("https://offline.reanimex.local/", ignoreCase = true) && fallbackKeyFile != null && fallbackKeyFile.exists() && fallbackKeyFile.length() == 16L) {
                            t.replace(Regex("URI=\"[^\"]+\""), "URI=\"${fallbackKeyFile.toURI()}\"")
                        } else if (t.contains("file:", ignoreCase = true)) {
                            t
                        } else {
                            null
                        }
                    } else if (t.startsWith("#EXTINF:", ignoreCase = true)) {
                        pendingDur = t.substringAfter(":").substringBefore(",").trim().toDoubleOrNull()?.coerceIn(0.5, 60.0) ?: 6.0
                    } else if (t.startsWith("https://offline.reanimex.local/seg/")) {
                        val key = t.substringAfterLast("/")
                        val f = resolveCachedSegFile(key)
                        if (f != null) segEntries.add(f to pendingDur)
                        pendingDur = 6.0
                    }
                }
            }
            if (keyLine.isNullOrBlank() && fallbackKeyFile != null && fallbackKeyFile.exists() && fallbackKeyFile.length() == 16L) {
                val ivText = fallbackIvFile?.takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim().orEmpty()
                val ivPart = if (ivText.isNotBlank()) ",IV=$ivText" else ""
                keyLine = "#EXT-X-KEY:METHOD=AES-128,URI=\"${fallbackKeyFile.toURI()}\"$ivPart"
            }
        }
        if (segEntries.isEmpty()) return false
        val targetDur = (segEntries.maxOfOrNull { it.second }?.let { kotlin.math.ceil(it).toInt() } ?: 10).coerceAtLeast(10)
        val body = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-TARGETDURATION:$targetDur")
            appendLine("#EXT-X-MEDIA-SEQUENCE:0")
            appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
            if (!keyLine.isNullOrBlank()) appendLine(keyLine)
            segEntries.forEach { (f, dur) ->
                appendLine("#EXTINF:${String.format(java.util.Locale.US, "%.3f", dur)},")
                appendLine(f.toURI().toString())
            }
            appendLine("#EXT-X-ENDLIST")
        }
        outLocal.writeText(body, Charsets.UTF_8)
        return true
    }

    fun buildLocalFilePlaylist(episodeKey: String): File? {
        val clean = episodeKey.trim()
        if (clean.isBlank()) return null
        val epHash = cacheKey(clean)
        val videoSaved = File(playlistsDir, "${epHash}_video.m3u8").takeIf { it.exists() && it.length() > 20L }
            ?: File(playlistsDir, "$epHash.m3u8")
        val videoLocal = File(playlistsDir, "${epHash}_video_local.m3u8")
        val hasVideo = buildSingleLocalTrackPlaylist(videoSaved, videoLocal, File(playlistsDir, "${epHash}_video.key"), File(playlistsDir, "${epHash}_video.iv"))

        if (!hasVideo) {
            // Fallback: dynamically assemble from all cached segments in metaByKey (supports legacy downloads!)
            val matched = metaByKey.values
                .filter { it.episodeKey == clean }
                .sortedBy { extractSegIndex(it.segName) }
            val segFiles = matched.mapNotNull { resolveCachedSegFile(it.key) }
            if (segFiles.isEmpty()) return null
            val body = buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:3")
                appendLine("#EXT-X-TARGETDURATION:10")
                appendLine("#EXT-X-MEDIA-SEQUENCE:0")
                appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
                val fbKey = File(playlistsDir, "${epHash}_video.key")
                val fbIv = File(playlistsDir, "${epHash}_video.iv")
                if (fbKey.exists() && fbKey.length() == 16L) {
                    val ivText = fbIv.takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim().orEmpty()
                    val ivPart = if (ivText.isNotBlank()) ",IV=$ivText" else ""
                    appendLine("#EXT-X-KEY:METHOD=AES-128,URI=\"${fbKey.toURI()}\"$ivPart")
                }
                segFiles.forEach { f ->
                    appendLine("#EXTINF:6.000,")
                    appendLine(f.toURI().toString())
                }
                appendLine("#EXT-X-ENDLIST")
            }
            videoLocal.writeText(body, Charsets.UTF_8)
        }

        // If a separate dubbed audio playlist was also cached, link both via a local Master Playlist!
        val audioSaved = File(playlistsDir, "${epHash}_audio.m3u8")
        val audioLocal = File(playlistsDir, "${epHash}_audio_local.m3u8")
        if (buildSingleLocalTrackPlaylist(audioSaved, audioLocal, File(playlistsDir, "${epHash}_audio.key"), File(playlistsDir, "${epHash}_audio.iv"))) {
            val masterFile = File(playlistsDir, "${epHash}_master.m3u8")
            val masterBody = buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-VERSION:3")
                appendLine("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"Audio\",DEFAULT=YES,AUTOSELECT=YES,URI=\"${audioLocal.toURI()}\"")
                appendLine("#EXT-X-STREAM-INF:BANDWIDTH=2000000,AUDIO=\"aud\"")
                appendLine(videoLocal.toURI().toString())
            }
            masterFile.writeText(masterBody, Charsets.UTF_8)
            return masterFile
        }
        return videoLocal
    }

    private fun resolveCachedSegFile(segKey: String): File? {
        val safe = segKey.replace(Regex("[^a-zA-Z0-9_-]"), "")
        return File(cacheDir, "$safe.bin").takeIf { it.exists() && it.length() > 0L }
            ?: File(cacheDir, "$safe.ts").takeIf { it.exists() && it.length() > 0L }
            ?: File(cacheDir, safe).takeIf { it.exists() && it.length() > 0L }
            ?: File(legacyCacheDir, "$safe.bin").takeIf { it.exists() && it.length() > 0L }
            ?: File(legacyCacheDir, "$safe.ts").takeIf { it.exists() && it.length() > 0L }
            ?: File(legacyCacheDir, safe).takeIf { it.exists() && it.length() > 0L }
    }

    private fun extractSegIndex(segName: String): Int {
        val m = Regex("(\\d+)").findAll(segName).lastOrNull()
        return m?.value?.toIntOrNull() ?: Int.MAX_VALUE
    }

    fun hasOfflinePlaylist(episodeKey: String): Boolean {
        val k = episodeKey.trim()
        if (k.isBlank()) return false
        val f = File(playlistsDir, "${cacheKey(k)}.m3u8")
        return f.exists() && f.length() > 20L
    }

    private fun saveOfflinePlaylist(
        episodeKey: String,
        segmentUrls: List<String>,
        durations: List<Double> = emptyList(),
        isAudioTrack: Boolean = false,
        keyUrl: String = "",
        keyIvHex: String = "",
        headers: Map<String, String>? = null
    ) {
        if (episodeKey.isBlank() || segmentUrls.isEmpty()) return
        scope.launch {
            runCatching {
                val epHash = cacheKey(episodeKey.trim())
                val suffix = if (isAudioTrack) "_audio" else "_video"
                val keyFile = File(playlistsDir, "${epHash}${suffix}.key")
                val ivFile = File(playlistsDir, "${epHash}${suffix}.iv")
                var downloadedKey: ByteArray? = null
                if (!(keyFile.exists() && keyFile.length() == 16L) && keyUrl.isNotBlank()) {
                    downloadedKey = downloadBytes(keyUrl, headers)
                }
                synchronized(playlistLock) {
                    if (downloadedKey != null && downloadedKey.isNotEmpty() && !(keyFile.exists() && keyFile.length() == 16L)) {
                        keyFile.writeBytes(downloadedKey)
                    }
                    if (keyIvHex.isNotBlank()) ivFile.writeText(keyIvHex.trim(), Charsets.UTF_8)
                    val savedIv = keyIvHex.ifBlank { ivFile.takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim().orEmpty() }
                    val keyTagLine = if (keyFile.exists() && keyFile.length() == 16L) {
                        val ivPart = if (savedIv.isNotBlank()) ",IV=$savedIv" else ""
                        "#EXT-X-KEY:METHOD=AES-128,URI=\"${keyFile.toURI()}\"$ivPart"
                    } else null

                    val out = File(playlistsDir, "${epHash}${suffix}.m3u8")
                    // Never overwrite a fuller saved playlist with a shorter mid-episode slice!
                    val existingText = if (out.exists()) out.readText(Charsets.UTF_8) else ""
                    val existingSegCount = if (existingText.isNotEmpty()) existingText.lineSequence().count { it.startsWith("https://offline.reanimex.local/seg/") } else 0
                    if (existingSegCount > segmentUrls.size && existingText.contains("#EXT-X-KEY:", ignoreCase = true)) {
                        return@synchronized
                    }
                    val maxDur = (durations.maxOrNull()?.let { kotlin.math.ceil(it).toInt() } ?: 10).coerceAtLeast(10)
                    val body = buildString {
                        appendLine("#EXTM3U")
                        appendLine("#EXT-X-VERSION:3")
                        appendLine("#EXT-X-TARGETDURATION:$maxDur")
                        appendLine("#EXT-X-MEDIA-SEQUENCE:0")
                        if (!keyTagLine.isNullOrBlank()) appendLine(keyTagLine)
                        segmentUrls.forEachIndexed { idx, u ->
                            val dur = durations.getOrNull(idx) ?: 6.0
                            appendLine("#EXTINF:${String.format(java.util.Locale.US, "%.3f", dur)},")
                            appendLine("https://offline.reanimex.local/seg/${cacheKey(u)}")
                        }
                        appendLine("#EXT-X-ENDLIST")
                    }
                    out.writeText(body, Charsets.UTF_8)
                    if (!isAudioTrack) {
                        File(playlistsDir, "$epHash.m3u8").writeText(body, Charsets.UTF_8)
                    }
                }
            }
        }
    }

    private fun cancelPrefetchJobsForEpisode(epKey: String) {
        if (epKey.isBlank()) return
        val jobs = activeEpisodeJobs.remove(epKey) ?: return
        var cancelled = 0
        synchronized(jobs) {
            jobs.forEach { job ->
                if (job.isActive) {
                    job.cancel()
                    cancelled++
                }
            }
            jobs.clear()
        }
        if (cancelled > 0) {
            logger.log("HLS", "Cancelled $cancelled Engine 1 prefetch jobs for $epKey")
        }
    }

    fun cancelAllEngine1Prefetches() {
        val allKeys = activeEpisodeJobs.keys.toList()
        allKeys.forEach { cancelPrefetchJobsForEpisode(it) }
    }

    private fun cancelOtherEpisodePrefetches(keepEpKey: String) {
        val otherKeys = activeEpisodeJobs.keys.filter { it != keepEpKey }
        otherKeys.forEach { cancelPrefetchJobsForEpisode(it) }
    }

    /**
     * Immediately cancels stale Engine 1 WebView prefetch jobs when the user navigates
     * to a different watch episode or leaves /watch/ pages (never touches Engine 2 offline downloads).
     */
    fun onForegroundNavigationUrlChanged(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        val watchMatch = Regex("/watch/([^/?#]+)", RegexOption.IGNORE_CASE).find(trimmed)
        if (watchMatch == null) {
            if (activeEpisodeJobs.isNotEmpty()) {
                cancelOtherEpisodePrefetches("")
            }
            activeEpisodeKey = ""
            return
        }
        val slug = runCatching { java.net.URLDecoder.decode(watchMatch.groupValues[1], "UTF-8") }
            .getOrDefault(watchMatch.groupValues[1])
            .trim()
        val epMatch = Regex("[?&]ep=([^&#]+)", RegexOption.IGNORE_CASE).find(trimmed)
        val ep = epMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val keepPrefix = if (ep.isNotEmpty()) "$slug:$ep:" else "$slug:"
        val staleKeys = activeEpisodeJobs.keys.filter { !it.startsWith(keepPrefix, ignoreCase = true) }
        staleKeys.forEach { cancelPrefetchJobsForEpisode(it) }
    }

    private fun schedulePrefetch(
        urls: List<String>,
        headers: Map<String, String>?,
        episodeKey: String,
        totalEpisodeSegs: Int = urls.size,
        durations: List<Double> = emptyList(),
        isAudioTrack: Boolean = false,
        keyUrl: String = "",
        keyIvHex: String = "",
        fullPlaylistUrls: List<String>? = null,
        originatingGeneration: Long = 0L
    ) {
        if (episodeKey.isNotBlank() && urls.isNotEmpty()) {
            val plUrls = if (!fullPlaylistUrls.isNullOrEmpty()) fullPlaylistUrls else urls
            saveOfflinePlaylist(episodeKey, plUrls, durations, isAudioTrack, keyUrl, keyIvHex, headers)
            onPlaylistQueued?.invoke(episodeKey, originatingGeneration)
            onCaptureBarrierEvent?.invoke(
                episodeKey,
                if (isAudioTrack) "PRIMARY_AUDIO_QUEUED" else "VIDEO_QUEUED",
                "",
                originatingGeneration.toString(),
                10_000L
            )
        }
        val safeHeaders = headers?.toMap() ?: emptyMap()
        val epPinned = episodeKey.isNotBlank() && pinnedEpisodes.contains(episodeKey)

        val trackDisp = if (isAudioTrack) audioBufferDispatcher else videoBufferDispatcher
        val fullListForRatio = if (!fullPlaylistUrls.isNullOrEmpty()) fullPlaylistUrls else urls
        val fullTotal = fullListForRatio.size.coerceAtLeast(1)
        val preCachedPrefix = if (!isAudioTrack && fullListForRatio.size > urls.size) {
            val batchSet = urls.toHashSet()
            fullListForRatio.count { seg -> !batchSet.contains(seg) && File(cacheDir, cacheKey(seg)).let { it.exists() && it.length() > 0L } }
        } else 0
        val batchDone = java.util.concurrent.atomic.AtomicInteger(preCachedPrefix)
        val emitBufferTick = {
            if (!isAudioTrack && episodeKey.isNotBlank()) {
                val done = batchDone.incrementAndGet()
                val ratio = (done.toFloat() / fullTotal.toFloat()).coerceIn(0f, 1f)
                val now = System.currentTimeMillis()
                val prev = lastProgressEmitMs[episodeKey] ?: 0L
                if (ratio >= 0.999f || now - prev >= 220L) {
                    lastProgressEmitMs[episodeKey] = now
                    onEpisodeProgressChanged?.invoke(episodeKey, ratio)
                }
            }
        }

        urls.forEach { segUrl ->
            val key = cacheKey(segUrl)
            val target = File(cacheDir, key)
            if (target.exists() && target.length() > 0L) {
                registerMeta(key, episodeKey, extractSegmentName(segUrl), target.length(), epPinned)
                emitBufferTick()
                return@forEach
            }
            if (inFlight.containsKey(key)) return@forEach

            val deferred = scope.async(trackDisp) {
                val tmp = File(cacheDir, "$key.tmp")
                try {
                    val written = downloadToFile(segUrl, safeHeaders, tmp, MAX_SEGMENT_BYTES)
                    if (written <= 0L) {
                        runCatching { tmp.delete() }
                        return@async null
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    registerMeta(key, episodeKey, extractSegmentName(segUrl), written, epPinned)
                    logger.hlsPrefetched.incrementAndGet()
                    emitBufferTick()
                    target
                } catch (_: Throwable) {
                    runCatching { tmp.delete() }
                    null
                } finally {
                    inFlight.remove(key)
                }
            }
            inFlight[key] = deferred
            if (episodeKey.isNotBlank()) {
                activeEpisodeJobs.computeIfAbsent(episodeKey) { java.util.Collections.synchronizedList(mutableListOf()) }.add(deferred)
            }
        }

        scope.launch { sweepExpiredAndTrim() }
    }

    private fun registerMeta(key: String, episodeKey: String, segName: String, sizeBytes: Long, pinned: Boolean) {
        val meta = CachedSegmentMeta(
            key = key,
            episodeKey = episodeKey,
            segName = segName,
            sizeBytes = sizeBytes,
            savedAt = System.currentTimeMillis(),
            pinned = pinned
        )
        metaByKey[key] = meta
        if (episodeKey.isNotBlank() && segName.isNotBlank()) {
            keyByEpisodeSeg["$episodeKey|$segName"] = key
        }
        // Session-only buffer is wiped on app restart/close, so skip cache_index.json disk writes.
    }

    private fun scheduleIndexSave() {
        indexDirty = true
        if (saveIndexJob?.isActive == true) return
        saveIndexJob = scope.launch {
            while (indexDirty) {
                delay(2_000L)
                indexDirty = false
                synchronized(indexLock) { saveIndexLocked() }
            }
        }
    }

    fun shutdown() {
        offlineEngine.shutdown()
        shutdownLocalProxy()
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        saveIndexJob?.cancel()
        clearSessionBufferInternal()
        scope.coroutineContext[Job]?.cancel()
    }

    private fun downloadBytes(urlStr: String, headers: Map<String, String>?): ByteArray? {
        fun readBounded(conn: HttpURLConnection): ByteArray? = conn.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_PLAYLIST_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        var lastCode: Int? = null
        var isIoErr = false
        val direct = try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                headers?.forEach { (k, v) ->
                    val lk = k.lowercase()
                    if (lk == "referer" || lk == "origin" || lk == "user-agent" || lk == "accept" || lk == "cookie") {
                        setRequestProperty(k, v)
                    }
                }
            }
            try {
                val code = conn.responseCode
                lastCode = code
                if (code in 200..299) readBounded(conn) else null
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
            isIoErr = true
            null
        }
        if (direct != null) return direct
        if (!localProxyFallbackEnabled || !LocalHlsLoopbackProxy.isEligibleForFallback(lastCode, isIoErr)) return null
        if (!localProxyFallback.registerMediaUrl(urlStr, headers.orEmpty())) return null
        return runCatching {
            val proxyUrl = localProxyFallback.buildProxyUrl(urlStr)
            val conn = (URL(proxyUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 25_000
                instanceFollowRedirects = false
                localProxyFallback.buildProxyHeaders().forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                if (conn.responseCode in 200..299) readBounded(conn) else null
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private suspend fun downloadToFile(urlStr: String, headers: Map<String, String>?, dest: File, maxBytes: Long): Long {
        val req = MediaHttpClient.HttpRequest(
            url = urlStr,
            headers = headers.orEmpty(),
            isBinaryMedia = true,
            allowLocalTest = offlineEngine.allowLocalTestUrls,
            callTimeoutMs = 20_000L
        )
        val res = LocalHlsLoopbackProxy.fetchToFileWithOptionalFallback(
            req = req,
            dest = dest,
            maxBytes = maxBytes,
            maxRetries = 1,
            proxyEnabled = localProxyFallbackEnabled || forceLocalProxyDebug,
            proxy = localProxyFallback,
            forceProxy = forceLocalProxyDebug,
            onFallbackAttempt = { reason -> logger.log("HLS", "Loopback proxy fallback attempted ($reason) for ${urlStr.take(75)}") },
            onFallbackUsed = { logger.log("HLS", "Loopback proxy fallback recovered downloadToFile for ${urlStr.take(75)}") },
            onFallbackFailed = { err -> logger.log("HLS", "Loopback proxy fallback failed ($err) for ${urlStr.take(75)}", isError = true) }
        )
        return if (res is MediaHttpClient.FetchResult.Success) res.bytesWritten else -1L
    }

    private fun downloadToFileOnce(urlStr: String, headers: Map<String, String>?, dest: File, maxBytes: Long): Long {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                headers?.forEach { (k, v) ->
                    val lk = k.lowercase()
                    if (lk == "referer" || lk == "origin" || lk == "user-agent" || lk == "accept" || lk == "cookie") {
                        setRequestProperty(k, v)
                    }
                }
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching -1L
                val buf = ByteArray(32 * 1024)
                var total = 0L
                conn.inputStream.use { input ->
                    dest.outputStream().use { out ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (maxBytes > 0L && total > maxBytes) return@runCatching -1L
                            if (maxBytes <= 0L && (total and ((2L * 1024L * 1024L) - 1L)) < n && !hasEnoughDiskSpace(200L)) return@runCatching -1L
                            out.write(buf, 0, n)
                        }
                    }
                }
                total
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(-1L)
    }

    private fun corsHeaders(origin: String?, cacheControl: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        if (!origin.isNullOrBlank()) {
            map["Access-Control-Allow-Origin"] = origin
            map["Access-Control-Allow-Credentials"] = "true"
            map["Vary"] = "Origin"
        } else {
            map["Access-Control-Allow-Origin"] = "*"
        }
        map["Cache-Control"] = cacheControl
        map["X-ReAnimeX-Cache"] = "HIT"
        return map
    }

    private fun buildCachedResponse(file: File, mime: String, origin: String?): WebResourceResponse {
        return WebResourceResponse(
            mime,
            null,
            200,
            "OK",
            corsHeaders(origin, "public, max-age=3600"),
            FileInputStream(file)
        )
    }

    private fun inferMimeType(path: String): String = when {
        path.endsWith(".ts") -> "video/mp2t"
        path.endsWith(".m4s") || path.endsWith(".mp4") -> "video/mp4"
        path.endsWith(".aac") -> "audio/aac"
        path.endsWith(".png") -> "image/png"
        path.endsWith(".webp") -> "image/webp"
        else -> "application/octet-stream"
    }

    private fun isKnownSiteOrImageHost(host: String): Boolean {
        if (host.isEmpty()) return false
        return host == "reanime.cz" || host.endsWith(".reanime.cz") ||
            host == "reanime.to" || host.endsWith(".reanime.to") ||
            host == "reanime.wtf" || host.endsWith(".reanime.wtf") ||
            host == "s4.anilist.co" || host == "img.anili.st" ||
            host == "image.tmdb.org" || host == "wsrv.nl" ||
            host == "cdn.myanimelist.net" || host == "media.kitsu.io" ||
            host.endsWith(".anilist.co") || host.endsWith(".tmdb.org")
    }

    private fun isNonHlsStaticPath(path: String): Boolean {
        if (path.startsWith("/api/") || path.startsWith("/_app/")) return true
        return path.endsWith(".css") ||
            path.endsWith(".js") ||
            path.endsWith(".mjs") ||
            path.endsWith(".woff") ||
            path.endsWith(".woff2") ||
            path.endsWith(".ttf") ||
            path.endsWith(".svg") ||
            path.endsWith(".ico") ||
            path.endsWith(".json") ||
            path.endsWith(".html") ||
            path.endsWith(".vtt") ||
            path.endsWith(".ass")
    }

    private fun extractSegmentName(urlOrPath: String): String {
        val clean = urlOrPath.substringBefore("?").substringBefore("#").trimEnd('/')
        val name = clean.substringAfterLast("/").lowercase()
        if (name.length !in 3..80 || !name.contains(".")) return ""
        val withoutName = clean.substringBeforeLast("/", "")
        val parent = withoutName.substringAfterLast("/").lowercase()
        val scopedParent = if (parent.length in 1..40 && !parent.contains(":")) parent else ""
        return if (scopedParent.isNotEmpty()) "$scopedParent/$name" else name
    }

    private val sweepLock = Any()
    private val lastSweepAtMs = java.util.concurrent.atomic.AtomicLong(0L)

    private fun sweepExpiredAndTrim(force: Boolean = false) {
        val nowCheck = System.currentTimeMillis()
        if (!force && nowCheck - lastSweepAtMs.get() < 30_000L) return
        synchronized(sweepLock) {
            val now = System.currentTimeMillis()
            if (!force && now - lastSweepAtMs.get() < 30_000L) return
            lastSweepAtMs.set(now)
            val allFiles = cacheDir.listFiles() ?: return@synchronized
            allFiles.filter { it.isFile && it.name.endsWith(".tmp") && (now - it.lastModified() > 10L * 60L * 1000L) }
                .forEach { runCatching { it.delete() } }

            val files = allFiles.filter { it.isFile && it.name != indexFile.name && !it.name.endsWith(".tmp") }
            val maxAgeMs = if (retentionDays > 0) retentionDays.toLong() * 24L * 60L * 60L * 1000L else Long.MAX_VALUE
            var indexChanged = false

            // 1. Delete expired UNPINNED files
            val keptFiles = ArrayList<File>(files.size)
            if (retentionDays > 0) {
                for (f in files) {
                    val meta = metaByKey[f.name]
                    val isPinned = meta?.pinned == true || (meta != null && pinnedEpisodes.contains(meta.episodeKey))
                    if (!isPinned && now - (meta?.savedAt ?: f.lastModified()) > maxAgeMs && f.delete()) {
                        removeMeta(f.name)
                        indexChanged = true
                    } else {
                        keptFiles.add(f)
                    }
                }
            } else {
                keptFiles.addAll(files)
            }

            // 2. Enforce manual cache size limit (evict oldest UNPINNED files first)
            var total = keptFiles.sumOf { it.length() }
            val targetBytes = (maxCacheBytes * 0.85).toLong()
            if (total > maxCacheBytes) {
                val activeBufEp = activeBufferEpisodeKey
                val unpinned = keptFiles.filter { f ->
                    val m = metaByKey[f.name]
                    val isActiveBuf = activeBufEp.isNotBlank() && m?.episodeKey == activeBufEp
                    !isActiveBuf && !(m?.pinned == true || (m != null && pinnedEpisodes.contains(m.episodeKey)))
                }.sortedBy { it.lastModified() }

                for (f in unpinned) {
                    if (total <= targetBytes) break
                    val len = f.length()
                    if (f.delete()) {
                        total -= len
                        removeMeta(f.name)
                        indexChanged = true
                    }
                }
            }

            if (indexChanged) {
                synchronized(indexLock) { saveIndexLocked() }
            }
        }
    }

    private fun removeMeta(key: String) {
        val old = metaByKey.remove(key)
        if (old != null && old.episodeKey.isNotBlank() && old.segName.isNotBlank()) {
            keyByEpisodeSeg.remove("${old.episodeKey}|${old.segName}", key)
        }
    }

    fun getCacheSizeBytes(): Long {
        return cacheDir.listFiles()
            ?.filter { it.isFile && it.name != indexFile.name && !it.name.endsWith(".tmp") }
            ?.sumOf { it.length() }
            ?: 0L
    }

    private fun clearSessionBufferInternal() {
        runCatching {
            activeBufferEpisodeKey = ""
            metaByKey.clear()
            keyByEpisodeSeg.clear()
            lastProgressEmitMs.clear()
            cacheDir.listFiles()?.forEach { f ->
                runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }
            }
            indexDirty = false
        }
    }

    fun clearCache(includePinned: Boolean = false) {
        invalidateExportMetaCache()
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        val files = cacheDir.listFiles()
            ?.filter { it.isFile && it.name != indexFile.name }
            ?: emptyList()
        for (f in files) {
            val m = metaByKey[f.name]
            val isPinned = m?.pinned == true || (m != null && pinnedEpisodes.contains(m.episodeKey))
            if (includePinned || !isPinned) {
                runCatching { f.delete() }
                removeMeta(f.name)
            }
        }
        if (includePinned) {
            offlineEngine.deleteAll()
            pinnedEpisodes.clear()
            episodeMetaByKey.clear()
            activeEpisodeJobs.values.forEach { list -> list.forEach { it.cancel() } }
            activeEpisodeJobs.clear()
            metadataDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("ep_") && f.name.endsWith("_resume.txt")) {
                    runCatching { f.delete() }
                }
            }
        }
        synchronized(indexLock) { saveIndexLocked() }
        logger.log("HLS", if (includePinned) "Cleared all HLS cache (including pinned)" else "Cleared unpinned HLS cache")
    }

    private fun loadIndex() {
        if (!indexFile.exists()) return
        runCatching {
            val root = JSONObject(indexFile.readText(Charsets.UTF_8))
            val pins = root.optJSONArray("pinnedEpisodes")
            if (pins != null) {
                for (i in 0 until pins.length()) {
                    val ep = pins.optString(i)
                    if (ep.isNotBlank()) pinnedEpisodes.add(ep)
                }
            }
            val items = root.optJSONArray("segments")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val o = items.optJSONObject(i) ?: continue
                    val key = o.optString("key")
                    if (key.isBlank() || !File(cacheDir, key).exists()) continue
                    val ep = o.optString("episodeKey")
                    val seg = o.optString("segName")
                    val meta = CachedSegmentMeta(
                        key = key,
                        episodeKey = ep,
                        segName = seg,
                        sizeBytes = o.optLong("sizeBytes", 0L),
                        savedAt = o.optLong("savedAt", System.currentTimeMillis()),
                        pinned = o.optBoolean("pinned", false)
                    )
                    metaByKey[key] = meta
                    if (ep.isNotBlank() && seg.isNotBlank()) {
                        keyByEpisodeSeg["$ep|$seg"] = key
                    }
                }
            }
            val eps = root.optJSONArray("episodes")
            if (eps != null) {
                for (i in 0 until eps.length()) {
                    val o = eps.optJSONObject(i) ?: continue
                    val ek = o.optString("episodeKey")
                    if (ek.isBlank()) continue
                    episodeMetaByKey[ek] = EpisodeDownloadMeta(
                        episodeKey = ek,
                        slug = o.optString("slug", ek.substringBefore(":")),
                        title = cleanAnimeTitle(o.optString("title", ""), o.optString("slug", "")),
                        ep = o.optString("ep", "1"),
                        lang = o.optString("lang", "sub"),
                        server = o.optString("server", "HD-1"),
                        watchUrl = o.optString("watchUrl", ""),
                        posterUrl = o.optString("posterUrl", ""),
                        totalSegments = o.optInt("totalSegments", 0),
                        downloadedSegments = o.optInt("downloadedSegments", 0),
                        totalBytes = o.optLong("totalBytes", 0L),
                        pinned = o.optBoolean("pinned", true),
                        isDownloading = false,
                        savedAt = o.optLong("savedAt", System.currentTimeMillis())
                    )
                }
            }
        }
    }

    private fun saveIndexLocked() {
        runCatching {
            val root = JSONObject()
            val pins = JSONArray()
            pinnedEpisodes.forEach { pins.put(it) }
            root.put("pinnedEpisodes", pins)

            val arr = JSONArray()
            metaByKey.values.forEach { m ->
                arr.put(
                    JSONObject().apply {
                        put("key", m.key)
                        put("episodeKey", m.episodeKey)
                        put("segName", m.segName)
                        put("sizeBytes", m.sizeBytes)
                        put("savedAt", m.savedAt)
                        put("pinned", m.pinned)
                    }
                )
            }
            root.put("segments", arr)
            val epArr = JSONArray()
            episodeMetaByKey.values.forEach { em ->
                epArr.put(
                    JSONObject().apply {
                        put("episodeKey", em.episodeKey)
                        put("slug", em.slug)
                        put("title", em.title)
                        put("ep", em.ep)
                        put("lang", em.lang)
                        put("server", em.server)
                        put("watchUrl", em.watchUrl)
                        put("posterUrl", em.posterUrl)
                        put("totalSegments", em.totalSegments)
                        put("downloadedSegments", em.downloadedSegments)
                        put("totalBytes", em.totalBytes)
                        put("pinned", em.pinned)
                        put("savedAt", em.savedAt)
                    }
                )
            }
            root.put("episodes", epArr)
            val tmp = File(cacheDir, "cache_index.json.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun cleanAnimeTitle(raw: String, slugFallback: String): String {
        var t = raw.trim()
        t = t.replace(Regex("^watch\\s+", RegexOption.IGNORE_CASE), "")
        t = t.replace(Regex("\\s+episode\\s+\\d+.*$", RegexOption.IGNORE_CASE), "")
        t = t.replace(Regex("\\s*[-|·]\\s*re:?anime.*$", RegexOption.IGNORE_CASE), "")
        t = t.trim()
        if (t.isBlank()) {
            t = slugFallback.replace(Regex("-[a-z0-9]{5,7}$", RegexOption.IGNORE_CASE), "")
                .replace('-', ' ')
                .split(' ')
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
        return t.take(80)
    }

    private fun cacheKey(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    companion object {
        private const val PARALLEL_WORKERS = 16
        private const val INFLIGHT_AWAIT_MS = 250L
        private const val MAX_PLAYLIST_BYTES = 4L * 1024L * 1024L
        private const val MAX_SEGMENT_BYTES = 0L // Unlimited per-segment; guarded dynamically by free disk space
    }

    fun hasEnoughDiskSpace(minMb: Long = 250L): Boolean {
        return runCatching {
            val sf = StatFs(cacheDir.absolutePath)
            val availMb = sf.availableBytes / (1024L * 1024L)
            availMb >= minMb
        }.getOrDefault(true)
    }

    fun setDownloadWorkerCount(workers: Int) {
        val tier = DownloadSpeedTier.fromWorkerCount(workers)
        offlineEngine.configuredWorkerCount = tier.workerValue
        audioWorkerCount = tier.audioWorkers
    }

    fun cleanupOrphanedParts() {
        offlineEngine.cleanupOrphanedParts()
    }

    private fun probeStreamType(url: String, headers: Map<String, String>): ExtensionStreamType {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", headers["User-Agent"] ?: "Mozilla/5.0")
                setRequestProperty("Range", "bytes=0-511")
                headers.forEach { (k, v) ->
                    if (!k.equals("User-Agent", ignoreCase = true) && !k.equals("Range", ignoreCase = true)) {
                        setRequestProperty(k, v)
                    }
                }
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching ExtensionStreamType.UNKNOWN
                val cType = conn.contentType?.lowercase().orEmpty()
                val buf = ByteArray(512)
                val n = conn.inputStream.use { it.read(buf) }.coerceAtLeast(0)
                val isEbmlMkv = n >= 4 &&
                    (buf[0].toInt() and 0xFF) == 0x1A &&
                    (buf[1].toInt() and 0xFF) == 0x45 &&
                    (buf[2].toInt() and 0xFF) == 0xDF &&
                    (buf[3].toInt() and 0xFF) == 0xA3
                val isIsoMp4 = n >= 8 &&
                    buf[4].toInt() == 'f'.code &&
                    buf[5].toInt() == 't'.code &&
                    buf[6].toInt() == 'y'.code &&
                    buf[7].toInt() == 'p'.code
                if (isEbmlMkv || isIsoMp4) return@runCatching ExtensionStreamType.DIRECT_FILE
                val head = String(buf, 0, n, Charsets.ISO_8859_1)
                AniyomiMatcherRules.classifyStreamType(ExtensionStreamType.UNKNOWN, url, cType, head)
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            if (err.message?.contains("DASH", ignoreCase = true) == true) throw err
            ExtensionStreamType.UNKNOWN
        }
    }

    suspend fun enqueueExtensionStream(
        episodeKey: String,
        resolved: ExtensionResolvedEpisode,
        title: String = "",
        ep: String = "",
        preferredQuality: String = SitePrefs.DL_QUALITY_AUTO,
        subsMode: String = SitePrefs.DL_SUBS_ALL,
        generation: Long = 0L,
        onHlsResolved: (() -> Long)? = null
    ): Result<Unit> = runCatching {
        val cleanKey = episodeKey.trim()
        require(cleanKey.isNotBlank()) { "Blank episodeKey" }
        if (generation > 0L && !offlineEngine.setEpisodeGeneration(cleanKey, generation)) {
            error("Rejected stale download generation $generation for $cleanKey")
        }
        require(hasEnoughDiskSpace(200L)) { "Low storage (< 200 MB free)" }
        pinnedEpisodes.add(cleanKey)

        // Prefer extension-provided timestamps first; fall back to AniSkip + IntroDB!
        var extIntroS = -1.0
        var extIntroE = -1.0
        var extOutroS = -1.0
        var extOutroE = -1.0
        for (ts in resolved.timestamps) {
            val n = ts.name.lowercase()
            if (ts.end > ts.start) {
                val isOp = ts.type == ChapterType.Opening || n.contains("intro") || n.contains("opening") || n == "op"
                val isEd = ts.type == ChapterType.Ending || n.contains("outro") || n.contains("ending") || n == "ed" || n.contains("credit")
                if (isOp && extIntroS < 0.0) {
                    extIntroS = ts.start
                    extIntroE = ts.end
                } else if (isEd && extOutroS < 0.0) {
                    extOutroS = ts.start
                    extOutroE = ts.end
                }
            }
        }
        val extHasSkip = (extIntroS >= 0.0 && extIntroE > extIntroS) || (extOutroS >= 0.0 && extOutroE > extOutroS)
        val skips = if (extHasSkip) {
            ResolvedSkipTimes(
                introStart = extIntroS,
                introEnd = extIntroE,
                outroStart = extOutroS,
                outroEnd = extOutroE
            )
        } else ResolvedSkipTimes()

        val filteredSubs = when (subsMode) {
            SitePrefs.DL_SUBS_NONE -> emptyList()
            SitePrefs.DL_SUBS_EN -> resolved.subtitleTracks.filter { (_, lbl) ->
                val l = lbl.lowercase()
                l.contains("english") || l == "eng" || l.startsWith("en")
            }
            else -> resolved.subtitleTracks
        }

        if (filteredSubs.isNotEmpty() || skips.hasAny) {
            val arr = if (filteredSubs.isNotEmpty()) {
                JSONArray().apply {
                    for ((subUrl, subLabel) in filteredSubs) {
                        put(JSONObject().apply {
                            put("file", subUrl)
                            put("url", subUrl)
                            put("label", subLabel.ifBlank { "Subtitles" })
                        })
                    }
                }
            } else null
            saveEpisodeStreamExtras(
                episodeKey = cleanKey,
                tracksArray = arr,
                introStart = skips.introStart,
                introEnd = skips.introEnd,
                outroStart = skips.outroStart,
                outroEnd = skips.outroEnd,
                referer = resolved.headers["Referer"]
            )
        }

        if (resolved.ffmpegStreamArgs.isNotEmpty() || resolved.ffmpegVideoArgs.isNotEmpty()) {
            logger.log(
                "EXT",
                "Extension supplied FFmpeg args (not applied by native MkvPacker): stream=${resolved.ffmpegStreamArgs.size}, video=${resolved.ffmpegVideoArgs.size}"
            )
        }
        val url = resolved.videoUrl.trim()
        val urlPathLower = url.substringBefore('?').lowercase()
        val directHeaders = LinkedHashMap<String, String>(resolved.headers)
        if (directHeaders.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            val ck = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            if (!ck.isNullOrBlank()) directHeaders["Cookie"] = ck
        }

        var effectiveGen = generation
        if (effectiveGen > 0L && !offlineEngine.isGenerationCurrent(cleanKey, effectiveGen)) error("Download generation $effectiveGen superseded for $cleanKey")
        val initialKind = AniyomiMatcherRules.classifyStreamType(resolved.streamType, url)
        val resolvedKind = if (initialKind == ExtensionStreamType.UNKNOWN) {
            probeStreamType(url, directHeaders)
        } else {
            initialKind
        }
        when (resolvedKind) {
            ExtensionStreamType.DIRECT_FILE -> {
                cancelAllEngine1Prefetches()
                offlineEngine.enqueueDirectFileDownload(cleanKey, url, directHeaders, expectedGeneration = effectiveGen)
                onPlaylistQueued?.invoke(cleanKey, effectiveGen)
                return@runCatching
            }
            ExtensionStreamType.UNKNOWN -> {
                error("Unable to classify extension stream type for $url (probe inconclusive)")
            }
            ExtensionStreamType.HLS -> {
                // Transfer ownership to EXTENSION_HLS immediately before fetching playlists
                // and adopt the newly promoted generation so OfflineDownloadEngine stays in lockstep.
                val promotedGen = onHlsResolved?.invoke() ?: effectiveGen
                if (promotedGen > 0L) effectiveGen = promotedGen
            }
        }

        fun headersWithCookies(targetUrl: String): Map<String, String> {
            val out = LinkedHashMap<String, String>(resolved.headers)
            if (out.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                val ck = runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
                if (!ck.isNullOrBlank()) out["Cookie"] = ck
            }
            return out
        }

        suspend fun fetchText(targetUrl: String): String {
            val hdrs = headersWithCookies(targetUrl)
            return MediaHttpClient.fetchText(
                url = targetUrl,
                headers = hdrs,
                allowLocalTest = offlineEngine.allowLocalTestUrls
            ).getOrThrow()
        }

        var mediaUrl = url
        var playlistText = fetchText(mediaUrl)
        var audioUrl: String? = null
        val collectedAudioRenditions = mutableListOf<HlsAudioRendition>()
        val extReferer = resolved.headers["Referer"] ?: resolved.headers["referer"]

        if (playlistText.contains("#EXT-X-STREAM-INF")) {
            val lines = playlistText.replace("\r\n", "\n").split("\n")
            val targetHeight = preferredQuality.lowercase().removeSuffix("p").toIntOrNull()
            val variants = mutableListOf<Triple<Int, Long, String>>() // (height, bw, url)
            val baseUri = URI(mediaUrl)
            val uriRe = Regex("URI=\"([^\"]+)\"")
            val nameRe = Regex("NAME=\"([^\"]+)\"")
            val langRe = Regex("LANGUAGE=\"([^\"]+)\"")
            for (i in lines.indices) {
                val line = lines[i].trim()
                if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO", ignoreCase = true)) {
                    val rawUri = uriRe.find(line)?.groupValues?.getOrNull(1).orEmpty()
                    val absAudio = if (rawUri.isNotBlank()) runCatching { baseUri.resolve(rawUri).toString() }.getOrNull() else null
                    if (!absAudio.isNullOrBlank()) {
                        val rName = nameRe.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { "Audio ${collectedAudioRenditions.size + 1}" }
                        val rLang = langRe.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { "und" }
                        val isDef = line.contains("DEFAULT=YES", ignoreCase = true)
                        if (collectedAudioRenditions.none { it.uri == absAudio }) {
                            collectedAudioRenditions.add(HlsAudioRendition(rName, rLang, absAudio, isDef, extReferer))
                        }
                    }
                } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    val bw = Regex("""BANDWIDTH=(\d+)""").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val h = Regex("""RESOLUTION=\d+x(\d+)""", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val nextLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim()
                    if (!nextLine.isNullOrBlank()) {
                        val abs = runCatching { baseUri.resolve(nextLine).toString() }.getOrDefault(nextLine)
                        variants.add(Triple(h, bw, abs))
                    }
                }
            }
            val bestVariant = if (variants.isEmpty()) null
            else if (targetHeight != null) {
                AniyomiMatcherRules.selectBestQualityCandidate(
                    candidates = variants.sortedByDescending { it.second },
                    preferredQuality = preferredQuality,
                    heightExtractor = { (h, _, _) -> h.takeIf { it > 0 } }
                )?.third
            } else {
                variants.maxByOrNull { (_, bw, _) -> bw }?.third
            }
            if (!bestVariant.isNullOrBlank()) {
                mediaUrl = bestVariant
                playlistText = fetchText(mediaUrl)
            }
        }

        resolved.audioTracks.forEachIndexed { idx, (aUrl, aLabel) ->
            if (aUrl.startsWith("http", ignoreCase = true) && collectedAudioRenditions.none { it.uri == aUrl }) {
                val lc = when {
                    aLabel.contains("eng", true) || aLabel.contains("dub", true) -> "eng"
                    aLabel.contains("jap", true) || aLabel.contains("jpn", true) || aLabel.contains("sub", true) -> "jpn"
                    else -> "und"
                }
                collectedAudioRenditions.add(HlsAudioRendition(aLabel.ifBlank { "Audio ${idx + 1}" }, lc, aUrl, idx == 0, extReferer))
            }
        }
        val epLangHint = episodeMetaByKey[cleanKey]?.lang?.lowercase().orEmpty()
        if (collectedAudioRenditions.isNotEmpty()) {
            val primaryRend = collectedAudioRenditions.firstOrNull { r ->
                (epLangHint == "dub" && (r.language.startsWith("en", true) || r.name.contains("eng", true) || r.name.contains("dub", true))) ||
                    (epLangHint == "sub" && (r.language.startsWith("ja", true) || r.name.contains("jap", true) || r.name.contains("nat", true)))
            } ?: collectedAudioRenditions.firstOrNull { it.isDefault } ?: collectedAudioRenditions.first()
            audioUrl = primaryRend.uri
        }
        if (effectiveDownloadAllAudio(cleanKey) && !resolved.alternateAudioVideoUrl.isNullOrBlank()) {
            runCatching {
                val altUrl = resolved.alternateAudioVideoUrl
                val altLabel = resolved.alternateAudioLabel ?: if (epLangHint == "dub") "Japanese" else "English"
                val altLang = if (altLabel.contains("eng", true)) "eng" else "jpn"
                var resolvedAltMedia = altUrl
                val altText = fetchText(altUrl)
                if (altText.contains("#EXT-X-STREAM-INF")) {
                    val altBase = URI(altUrl)
                    val altLines = altText.replace("\r\n", "\n").split("\n")
                    val altAudioUri = altLines.firstOrNull { it.trim().startsWith("#EXT-X-MEDIA:") && it.contains("TYPE=AUDIO", true) }
                        ?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.getOrNull(1) }
                        ?.let { runCatching { altBase.resolve(it).toString() }.getOrNull() }
                    if (!altAudioUri.isNullOrBlank()) {
                        resolvedAltMedia = altAudioUri
                    } else {
                        val altVars = mutableListOf<Pair<Long, String>>()
                        for (i in altLines.indices) {
                            val ln = altLines[i].trim()
                            if (ln.startsWith("#EXT-X-STREAM-INF:")) {
                                val bw = Regex("""BANDWIDTH=(\d+)""").find(ln)?.groupValues?.get(1)?.toLongOrNull() ?: Long.MAX_VALUE
                                val nxt = altLines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim()
                                if (!nxt.isNullOrBlank()) {
                                    altVars.add(bw to runCatching { altBase.resolve(nxt).toString() }.getOrDefault(nxt))
                                }
                            }
                        }
                        altVars.minByOrNull { it.first }?.second?.let { resolvedAltMedia = it }
                    }
                }
                val finalAltMedia = resolvedAltMedia
                if (!finalAltMedia.isNullOrBlank() && collectedAudioRenditions.none { it.uri == finalAltMedia }) {
                    if (collectedAudioRenditions.isEmpty()) {
                        val primLbl = if (epLangHint == "dub") "English" else "Japanese"
                        val primLang = if (epLangHint == "dub") "eng" else "jpn"
                        collectedAudioRenditions.add(HlsAudioRendition(primLbl, primLang, mediaUrl, true, extReferer))
                    }
                    collectedAudioRenditions.add(HlsAudioRendition(altLabel, altLang, finalAltMedia, false, extReferer))
                }
            }
        }
        // Clear any stale WebView gen=0 audio_inventory.json so Extension downloads pack their own resolved tracks
        audioInventoryByEpisode.remove(cleanKey)
        extraAudioManifestsV2ByEpisode.remove(cleanKey)
        runCatching { File(offlineEngine.episodeDirFor(cleanKey), "audio_inventory.json").delete() }
        runCatching { File(offlineEngine.episodeDirFor(cleanKey), "extra_audio_manifests.json").delete() }
        runCatching { File(offlineEngine.episodeDirFor(cleanKey), "extra_audio_manifests_v1.json").delete() }
        if (collectedAudioRenditions.size >= 2) {
            audioRenditionsByEpisode[cleanKey] = collectedAudioRenditions
            persistAudioRenditions(cleanKey, collectedAudioRenditions)
            logger.log("EXT", "Registered ${collectedAudioRenditions.size} audio tracks for multi-audio MKV ($cleanKey): ${collectedAudioRenditions.joinToString { it.name }}")
        }

        val videoManifest = HlsPlaylistParser.parseMediaPlaylist(
            text = playlistText,
            baseUrl = mediaUrl,
            episodeKey = cleanKey,
            isAudioTrack = false
        ).getOrThrow()

        val audioManifest = if (!audioUrl.isNullOrBlank()) {
            val audioText = fetchText(audioUrl!!)
            HlsPlaylistParser.parseMediaPlaylist(
                text = audioText,
                baseUrl = audioUrl!!,
                episodeKey = cleanKey,
                isAudioTrack = true
            ).getOrThrow()
        } else null

        cancelAllEngine1Prefetches()
        offlineEngine.enqueueNormalizedTrack(videoManifest, headersWithCookies(mediaUrl), effectiveGen)
        if (audioManifest != null) {
            offlineEngine.enqueueNormalizedTrack(audioManifest, headersWithCookies(audioUrl!!), effectiveGen)
        }
        onPlaylistQueued?.invoke(cleanKey, effectiveGen)
        logger.log("EXT", "Enqueued Aniyomi HLS stream for $cleanKey (${videoManifest.segments.size} segments)")
    }.onFailure { if (it is CancellationException) throw it }


    private fun buildPartitionedChapters(
        introStartSec: Double,
        introEndSec: Double,
        outroStartSec: Double,
        outroEndSec: Double
    ): List<MkvPacker.ChapterInput> {
        val hasIntro = introStartSec >= 0.0 && introEndSec > introStartSec
        val hasOutro = outroStartSec >= 0.0 && outroEndSec > outroStartSec
        if (!hasIntro && !hasOutro) return emptyList()

        val introS = if (hasIntro) (introStartSec * 1000.0).toLong() else -1L
        val introE = if (hasIntro) (introEndSec * 1000.0).toLong() else -1L
        val outroS = if (hasOutro) (outroStartSec * 1000.0).toLong() else -1L
        val outroE = if (hasOutro) (outroEndSec * 1000.0).toLong() else -1L

        val out = mutableListOf<MkvPacker.ChapterInput>()
        if (hasIntro) {
            if (introS > 2_000L) {
                out.add(MkvPacker.ChapterInput("Prologue", 0L, introS))
            }
            out.add(MkvPacker.ChapterInput("Intro", introS, introE))
        }
        val epStart = if (hasIntro) introE else 0L
        if (hasOutro) {
            if (outroS > epStart + 2_000L) {
                out.add(MkvPacker.ChapterInput("Episode", epStart, outroS))
            }
            out.add(MkvPacker.ChapterInput("Outro", outroS, outroE))
            out.add(MkvPacker.ChapterInput("Post-Credits", outroE, 0L))
        } else if (hasIntro) {
            out.add(MkvPacker.ChapterInput("Episode", epStart, 0L))
        }
        return out
    }
}
