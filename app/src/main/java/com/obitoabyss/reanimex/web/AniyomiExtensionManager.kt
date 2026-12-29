package com.obitoabyss.reanimex.web

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.obitoabyss.reanimex.data.DebugLogger
import dalvik.system.PathClassLoader
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.AnimeSourceFactory
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.HttpServer
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.TimeStamp
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.NetworkHelper
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class InstalledAniyomiExtension(
    val pkgName: String,
    val name: String,
    val versionName: String,
    val versionCode: Long,
    val classNames: List<String>,
    val apkPath: String,
    val nativeLibDir: String?,
    val libVersion: Int = 14,
    val isSandboxed: Boolean = false,
    val iconPath: String? = null
)

enum class ExtensionStreamType {
    DIRECT_FILE,
    HLS,
    UNKNOWN
}

data class ExtensionResolvedEpisode(
    val videoUrl: String,
    val quality: String,
    val streamType: ExtensionStreamType = ExtensionStreamType.UNKNOWN,
    val headers: Map<String, String>,
    val subtitleTracks: List<Pair<String, String>>, // (url, label)
    val audioTracks: List<Pair<String, String>>,    // (url, label)
    val alternateAudioVideoUrl: String? = null,
    val alternateAudioLabel: String? = null,
    val timestamps: List<TimeStamp> = emptyList(),
    val resolution: Int? = null,
    val bitrate: Int? = null,
    val mpvArgs: List<Pair<String, String>> = emptyList(),
    val ffmpegStreamArgs: List<Pair<String, String>> = emptyList(),
    val ffmpegVideoArgs: List<Pair<String, String>> = emptyList(),
    val availableQualityOptions: List<ExtensionResolvedEpisode> = emptyList(),
    val qualityFallbackReason: String? = null
)

private class ChildFirstPathClassLoader(
    dexPath: String,
    librarySearchPath: String?,
    parent: ClassLoader
) : PathClassLoader(dexPath, librarySearchPath, parent) {
    private val parentFirstPrefixes = listOf(
        "java.", "javax.", "kotlin.", "kotlinx.", "android.", "androidx.",
        "dalvik.", "org.json.", "org.xml.", "org.w3c.",
        "eu.kanade.tachiyomi.animesource.", "eu.kanade.tachiyomi.network.", "eu.kanade.tachiyomi.util.",
        "eu.kanade.tachiyomi.AppInfo",
        "uy.kohesive.injekt.", "fi.iki.elonen.", "okhttp3.", "okio.", "org.jsoup.", "rx."
    )

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        findLoadedClass(name)?.let { return it }
        if (parentFirstPrefixes.any { name.startsWith(it) }) {
            return super.loadClass(name, resolve)
        }
        return try {
            findClass(name).also { if (resolve) resolveClass(it) }
        } catch (_: ClassNotFoundException) {
            super.loadClass(name, resolve)
        }
    }
}

class AniyomiExtensionManager(
    context: Context,
    private val logger: DebugLogger
) {
    private val appContext = context.applicationContext
    // Detached IO scope so true wall-clock timeouts unblock even when an extension uses synchronous blocking OkHttp .execute()
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class HosterProbeResult(
        val hoster: Hoster,
        val videos: List<Video>,
        val error: String? = null,
        val timedOut: Boolean = false
    )

    private suspend fun probeHosterVideosWithWallTimeout(
        source: AnimeCatalogueSource,
        hoster: Hoster,
        timeoutMs: Long = 15_000L
    ): HosterProbeResult {
        val pre = hoster.videoList?.takeIf { it.isNotEmpty() }
        if (pre != null) return HosterProbeResult(hoster, pre)

        val resultSignal = CompletableDeferred<HosterProbeResult>()
        val workerJob = probeScope.launch {
            try {
                val list = source.getVideoList(hoster)
                resultSignal.complete(HosterProbeResult(hoster, list))
            } catch (err: Throwable) {
                if (err is kotlinx.coroutines.CancellationException) {
                    resultSignal.cancel(err)
                } else {
                    resultSignal.complete(
                        HosterProbeResult(
                            hoster = hoster,
                            videos = emptyList(),
                            error = "[Stage: getVideoList(${hoster.hosterName})] ${err::class.java.simpleName}: ${err.message}"
                        )
                    )
                }
            }
        }

        return try {
            val res = withTimeoutOrNull(timeoutMs) { resultSignal.await() }
            if (res != null) {
                res
            } else {
                workerJob.cancel()
                HosterProbeResult(
                    hoster = hoster,
                    videos = emptyList(),
                    error = "[Stage: getVideoList(${hoster.hosterName})] Timed out after ${timeoutMs / 1000L}s",
                    timedOut = true
                )
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            workerJob.cancel()
            throw ce
        }
    }
    private val loadedSourcesByKey = ConcurrentHashMap<String, List<AnimeSource>>()
    private val runningHttpServers = ConcurrentHashMap<Long, HttpServer>()
    private val httpServerLock = Any()
    private data class TimedExtCacheEntry<T>(val value: T, val cachedAtMs: Long)

    private val animeCacheBySlug = ConcurrentHashMap<String, TimedExtCacheEntry<SAnime>>()
    private val episodeCacheBySlug = ConcurrentHashMap<String, TimedExtCacheEntry<List<Pair<SAnime?, SEpisode>>>>()

    @Volatile private var injektInitialized = false
    private val injektInitLock = Any()
    private val loadSourcesLock = Any()
    private data class VerifiedExtCacheEntry(val lastModified: Long, val length: Long, val ext: InstalledAniyomiExtension)
    private val verifiedExtCache = ConcurrentHashMap<String, VerifiedExtCacheEntry>()

    init {
        ensureInjektInitialized()
    }

    private fun ensureInjektInitialized() {
        if (injektInitialized) return
        synchronized(injektInitLock) {
            if (injektInitialized) return
            runCatching {
                val app = appContext as? Application
                if (app != null) {
                    Injekt.addSingleton<Application>(app)
                    Injekt.addSingleton<Context>(app)
                } else {
                    Injekt.addSingleton<Context>(appContext)
                }
                Injekt.addSingleton(NetworkHelper(appContext))
                Injekt.addSingleton(Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                    explicitNulls = false
                })
                injektInitialized = true
            }.onFailure { err ->
                logger.log("EXT", "Injekt init failed: ${err::class.java.simpleName}: ${err.message}", isError = true)
            }
        }
    }

    private fun parsePackageInfoToExtension(
        pm: PackageManager,
        pkgInfo: android.content.pm.PackageInfo,
        apkPathOverride: String?,
        isSandboxed: Boolean
    ): InstalledAniyomiExtension? {
        val appInfo = pkgInfo.applicationInfo ?: return null
        if (apkPathOverride != null) {
            appInfo.sourceDir = apkPathOverride
            appInfo.publicSourceDir = apkPathOverride
        }
        val meta = appInfo.metaData ?: return null
        val rawClasses = meta.getString(META_EXT_CLASS)?.trim().orEmpty()
        if (rawClasses.isBlank()) return null
        val hasFeature = pkgInfo.reqFeatures?.any { it.name == EXTENSION_FEATURE } == true
        if (!hasFeature && !isSandboxed) return null
        val classNames = rawClasses.split(";").mapNotNull { part ->
            val clean = part.trim()
            if (clean.isBlank()) null
            else if (clean.startsWith(".")) pkgInfo.packageName + clean else clean
        }
        if (classNames.isEmpty()) return null
        val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
            .getOrDefault(pkgInfo.packageName)
            .removePrefix("Aniyomi: ")
            .trim()
            .ifBlank { pkgInfo.packageName }
        val vName = pkgInfo.versionName ?: "0.0"
        val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        val metaLib = meta.getInt(META_EXT_LIB, 0).takeIf { it > 0 }
            ?: vName.substringBefore(".").toIntOrNull()
            ?: 14
        val resolvedApkPath = apkPathOverride ?: appInfo.sourceDir ?: return null
        val safePkg = pkgInfo.packageName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val iconFile = File(sandboxExtensionsDir(appContext), "${safePkg}_icon.png")
        return InstalledAniyomiExtension(
            pkgName = pkgInfo.packageName,
            name = label,
            versionName = vName,
            versionCode = vCode,
            classNames = classNames,
            apkPath = resolvedApkPath,
            nativeLibDir = if (isSandboxed) null else appInfo.nativeLibraryDir,
            libVersion = metaLib,
            isSandboxed = isSandboxed,
            iconPath = iconFile.takeIf { it.exists() && it.length() > 64L }?.absolutePath
        )
    }

    fun scanSandboxedExtensions(): List<InstalledAniyomiExtension> {
        val pm = appContext.packageManager
        val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
        val dir = sandboxExtensionsDir(appContext)
        val apkFiles = dir.listFiles { f -> f.isFile && f.name.endsWith(".apk", ignoreCase = true) && f.length() > 1024L }
            .orEmpty()
        val bestByPkg = LinkedHashMap<String, InstalledAniyomiExtension>()
        for (apkFile in apkFiles) {
            val pathKey = apkFile.absolutePath
            val lm = apkFile.lastModified()
            val len = apkFile.length()
            val cached = verifiedExtCache[pathKey]
            val ext = if (cached != null && cached.lastModified == lm && cached.length == len) {
                cached.ext
            } else {
                val pkgInfo = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
                    }
                }.getOrNull() ?: continue
                val parsed = parsePackageInfoToExtension(pm, pkgInfo, apkFile.absolutePath, isSandboxed = true) ?: continue
                val integrity = ExtensionIntegrity.verifyApk(appContext, apkFile, parsed.pkgName, parsed.versionCode)
                if (integrity.isFailure) {
                    verifiedExtCache.remove(pathKey)
                    logger.log("EXT", "Rejected untrusted sandboxed extension ${parsed.pkgName} v${parsed.versionCode}: ${integrity.exceptionOrNull()?.message}", isError = true)
                    continue
                }
                verifiedExtCache[pathKey] = VerifiedExtCacheEntry(lm, len, parsed)
                parsed
            }
            val existing = bestByPkg[ext.pkgName]
            if (existing == null || ext.versionCode > existing.versionCode) {
                bestByPkg[ext.pkgName] = ext
            }
        }
        return bestByPkg.values.sortedBy { it.name.lowercase() }
    }

    fun scanInstalledExtensions(): List<InstalledAniyomiExtension> {
        // Strictly sandbox-only: never auto-detect system-installed Aniyomi APKs
        return scanSandboxedExtensions()
    }

    fun uninstallSandboxedExtension(pkgName: String): Boolean {
        val cleanPkg = pkgName.trim()
        if (cleanPkg.isBlank()) return false
        clearCaches()
        val pm = appContext.packageManager
        val flags = PackageManager.GET_META_DATA
        val dir = sandboxExtensionsDir(appContext)
        val safePrefix = cleanPkg.replace(Regex("[^A-Za-z0-9._-]"), "_") + "_"
        var deletedAny = false
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val matchesName = file.name.startsWith(safePrefix)
            val matchesPkg = if (!matchesName && file.name.endsWith(".apk", ignoreCase = true)) {
                runCatching {
                    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageArchiveInfo(file.absolutePath, flags)
                    }
                    info?.packageName == cleanPkg
                }.getOrDefault(false)
            } else false
            if (matchesName || matchesPkg) {
                runCatching {
                    file.setWritable(true)
                    if (file.delete()) deletedAny = true
                }
            }
        }
        if (deletedAny) {
            logger.log("EXT", "Uninstalled sandboxed extension: $cleanPkg")
        }
        return deletedAny
    }

    fun loadSources(ext: InstalledAniyomiExtension): List<AnimeSource> = synchronized(loadSourcesLock) {
        val cacheKey = "${ext.pkgName}:${ext.versionCode}"
        loadedSourcesByKey[cacheKey]?.let { return@synchronized it }
        ensureInjektInitialized()
        val sources = ArrayList<AnimeSource>()
        runCatching {
            val apkFile = File(ext.apkPath)
            if (!apkFile.exists() || apkFile.length() < 1024L) {
                error("Extension APK missing: ${ext.apkPath}")
            }
            // Lock read-only BEFORE cryptographic verification and class loading to avoid TOCTOU races.
            if (ext.isSandboxed && apkFile.canWrite() && !apkFile.setReadOnly()) {
                logger.log("EXT", "Warning: could not mark sandboxed APK read-only: ${apkFile.name}", isError = true)
            }
            ExtensionIntegrity.verifyApk(appContext, apkFile, ext.pkgName, ext.versionCode).getOrThrow()
            val loader = ChildFirstPathClassLoader(ext.apkPath, ext.nativeLibDir, appContext.classLoader)
            for (clsName in ext.classNames) {
                val clazz = Class.forName(clsName, false, loader)
                val isValidEntry = AnimeSource::class.java.isAssignableFrom(clazz) ||
                    AnimeSourceFactory::class.java.isAssignableFrom(clazz)
                if (!isValidEntry) {
                    error("Extension class $clsName does not implement AnimeSource or AnimeSourceFactory")
                }
                val instance = clazz.getDeclaredConstructor().newInstance()
                when (instance) {
                    is AnimeSource -> sources.add(instance)
                    is AnimeSourceFactory -> sources.addAll(instance.createSources())
                }
            }
            if (sources.isNotEmpty()) {
                loadedSourcesByKey[cacheKey] = sources
                logger.log("EXT", "Loaded Aniyomi extension ${ext.name} v${ext.versionName} (lib ${ext.libVersion}, ${sources.size} source(s))")
            }
        }.onFailure { err ->
            logger.log("EXT", "Failed to load extension ${ext.pkgName}: ${err::class.java.simpleName}: ${err.message}", isError = true)
        }
        return@synchronized sources
    }

    fun clearCaches() {
        stopAllHttpServers()
        loadedSourcesByKey.clear()
        verifiedExtCache.clear()
        animeCacheBySlug.clear()
        episodeCacheBySlug.clear()
    }

    fun shutdown() {
        stopAllHttpServers()
        probeScope.cancel()
        loadedSourcesByKey.clear()
        verifiedExtCache.clear()
    }

    private fun stopAllHttpServers() = synchronized(httpServerLock) {
        runningHttpServers.values.forEach { srv ->
            runCatching { MediaUrlValidator.unregisterExtensionLoopbackPort(srv.listeningPort) }
            runCatching { srv.stop() }
        }
        runningHttpServers.clear()
        MediaUrlValidator.clearExtensionLoopbackPorts()
    }

    private fun rewriteProxyUrlOrThrow(source: AnimeSource, rawUrl: String): String {
        if (!rawUrl.startsWith(HttpServer.PLACEHOLDER_URL)) return rawUrl
        val server = synchronized(httpServerLock) {
            runningHttpServers[source.id]?.takeIf { it.isAlive && it.listeningPort > 0 } ?: run {
                val created = runCatching { source.createHttpServer() }.getOrElse { err ->
                    throw IllegalStateException("createHttpServer() failed for ${source.name}: ${err::class.java.simpleName}: ${err.message}", err)
                } ?: throw IllegalStateException("Extension ${source.name} returned placeholder URL (${HttpServer.PLACEHOLDER_URL}) but createHttpServer() returned null")
                runCatching {
                    if (!created.isAlive) created.start(25_000, true)
                }.getOrElse { err ->
                    runCatching { created.stop() }
                    throw IllegalStateException("Extension HttpServer failed to start for ${source.name}: ${err::class.java.simpleName}: ${err.message}", err)
                }
                if (!created.isAlive || created.listeningPort <= 0) {
                    runCatching { created.stop() }
                    throw IllegalStateException("Extension HttpServer did not bind a valid loopback port for ${source.name}")
                }
                runningHttpServers[source.id] = created
                MediaUrlValidator.registerExtensionLoopbackPort(created.listeningPort)
                logger.log("EXT", "Started extension HttpServer for ${source.name} on 127.0.0.1:${created.listeningPort}")
                created
            }
        }
        return rawUrl.replaceFirst(HttpServer.PLACEHOLDER_URL, "http://127.0.0.1:${server.listeningPort}")
    }

    private suspend fun resolveSingleVideoStrict(source: AnimeSource, video: Video): Result<Video> {
        if (video.initialized && video.videoUrl.startsWith("http")) return Result.success(video)
        return runCatching {
            val resolved = try {
                source.resolveVideo(video)
            } catch (_: UnsupportedOperationException) {
                null
            }
            if (resolved != null && resolved.videoUrl.startsWith("http")) {
                return@runCatching resolved
            }
            if (video.videoUrl.startsWith("http")) {
                return@runCatching video
            }
            if (source is AnimeHttpSource) {
                val fallbackUrl = runCatching { source.getVideoUrl(video) }.getOrNull()
                if (!fallbackUrl.isNullOrBlank() && fallbackUrl.startsWith("http")) {
                    return@runCatching video.copy(videoUrl = fallbackUrl, initialized = true)
                }
            }
            error("resolveVideo('${video.videoTitle}') returned no valid HTTP URL")
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private fun normalizeTitle(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun scoreAnimeCandidate(candidate: SAnime, cleanSlug: String, targetTitle: String): Int =
        AniyomiMatcherRules.scoreAnimeCandidate(candidate.url, candidate.title, cleanSlug, targetTitle)

    private fun extractEpisodeNumberFromTitle(epName: String): String? =
        AniyomiMatcherRules.extractEpisodeNumberFromTitle(epName)

    private fun extractHeightFromTitle(title: String): Int =
        AniyomiMatcherRules.extractHeightFromTitle(title)

    private fun buildResolvedEpisode(
        source: AnimeSource,
        extName: String,
        chosenVideo: Video,
        streamType: ExtensionStreamType = ExtensionStreamType.UNKNOWN,
        altAudioUrl: String? = null,
        altAudioLabel: String? = null
    ): ExtensionResolvedEpisode {
        val resolvedUrl = chosenVideo.videoUrl.takeIf { it.startsWith("http") }
            ?.let { rewriteProxyUrlOrThrow(source, it) }
            ?: error("Selected video '${chosenVideo.videoTitle}' has no valid HTTP URL")

        val hdrMap = LinkedHashMap<String, String>()
        chosenVideo.headers?.let { h ->
            for (i in 0 until h.size) hdrMap[h.name(i)] = h.value(i)
        }
        val subs = chosenVideo.subtitleTracks
            .filter { it.url.startsWith("http") }
            .sortedWith(compareBy {
                val l = it.lang.lowercase()
                if (l.contains("english") || l == "eng" || l.startsWith("en")) 0 else 1
            })
            .map { rewriteProxyUrlOrThrow(source, it.url) to it.lang }
        val audios = chosenVideo.audioTracks
            .filter { it.url.startsWith("http") }
            .map { rewriteProxyUrlOrThrow(source, it.url) to it.lang }
        val safeAlt = altAudioUrl?.let { rewriteProxyUrlOrThrow(source, it) }

        logger.log(
            "EXT",
            "Resolved '${chosenVideo.videoTitle}' via $extName (${audios.size} audio, ${subs.size} sub, ${chosenVideo.timestamps.size} timestamps)"
        )

        return ExtensionResolvedEpisode(
            videoUrl = resolvedUrl,
            quality = chosenVideo.videoTitle,
            streamType = streamType,
            headers = hdrMap,
            subtitleTracks = subs,
            audioTracks = audios,
            alternateAudioVideoUrl = safeAlt,
            alternateAudioLabel = altAudioLabel,
            timestamps = chosenVideo.timestamps,
            resolution = chosenVideo.resolution,
            bitrate = chosenVideo.bitrate,
            mpvArgs = chosenVideo.mpvArgs,
            ffmpegStreamArgs = chosenVideo.ffmpegStreamArgs,
            ffmpegVideoArgs = chosenVideo.ffmpegVideoArgs
        )
    }

    suspend fun resolveEpisodeStream(
        preferredPkg: String,
        slug: String,
        title: String,
        epNumStr: String,
        lang: String,
        preferredServer: String,
        preferredQuality: String = "auto",
        wantAllAudio: Boolean = false,
        skipDirectHosters: Boolean = false,
        seasonHint: String? = null
    ): Result<ExtensionResolvedEpisode> = withContext(Dispatchers.IO) {
        runCatching {
            val installed = scanInstalledExtensions()
            if (installed.isEmpty()) error("No Aniyomi extension APK installed")
            val cleanPreferredPkg = preferredPkg.trim()
            val chosenExt = if (cleanPreferredPkg.isNotBlank()) {
                installed.firstOrNull { it.pkgName == cleanPreferredPkg }
                    ?: error("Selected extension '$cleanPreferredPkg' is not installed")
            } else {
                installed.firstOrNull { it.name.contains("reanime", ignoreCase = true) || it.pkgName.contains("reanime", ignoreCase = true) }
                    ?: installed.first()
            }
            if (chosenExt.libVersion !in 12..16) {
                error("Extension ${chosenExt.name} targets unsupported extensions-lib v${chosenExt.libVersion} (verified supported: 12–16)")
            }
            val sources = loadSources(chosenExt)
            val source = sources.firstOrNull { it is AnimeCatalogueSource } as? AnimeCatalogueSource
                ?: error("Extension ${chosenExt.name} did not expose a searchable AnimeCatalogueSource")

            val cleanSlug = slug.trim()
            val cacheKey = "${chosenExt.pkgName}:${chosenExt.versionCode}|${source.id}|$cleanSlug"
            val nowMs = System.currentTimeMillis()
            val ttlMs = 15L * 60L * 1000L
            val anime = animeCacheBySlug[cacheKey]?.takeIf { nowMs - it.cachedAtMs < ttlMs }?.value ?: run {
                val query = title.trim().ifBlank { cleanSlug.replace("-", " ") }
                val page = source.getSearchAnime(1, query, AnimeFilterList())
                if (page.animes.isEmpty()) error("[Stage: search] Anime '$query' not found in ${chosenExt.name}")
                // Deduplicate identical normalized URLs before scoring so duplicate search rows don't cause false ties
                val uniqueByUrl = LinkedHashMap<String, SAnime>()
                page.animes.forEach { cand ->
                    val normUrl = cand.url.trim().trim('/').lowercase()
                    uniqueByUrl.putIfAbsent(normUrl.ifBlank { cand.title.lowercase() }, cand)
                }
                val scored = uniqueByUrl.values
                    .map { it to scoreAnimeCandidate(it, cleanSlug, query) }
                    .sortedByDescending { it.second }
                val (best, bestScore) = scored.first()
                val second = scored.getOrNull(1)
                val isUniqueExactSlug = bestScore == 100 && (second == null || second.second < 100)
                val isTieOrNearTie = !isUniqueExactSlug && second != null && (bestScore - second.second) <= 5
                if (bestScore < 50 || isTieOrNearTie) {
                    val sample = scored.take(3).joinToString { "'${it.first.title}'(${it.second})" }
                    error("[Stage: search] Ambiguous anime match for '$query' in ${chosenExt.name} (candidates: $sample)")
                }
                // Refresh details safely before reading fetch_type, always preserving original url/title if blank
                val refreshed = runCatching { source.getAnimeDetails(best) }.getOrNull()
                    ?.let { det -> AniyomiMatcherRules.mergeAnimeDetails(best, det) } ?: best
                if (animeCacheBySlug.size >= 64) animeCacheBySlug.entries.minByOrNull { it.value.cachedAtMs }?.let { animeCacheBySlug.remove(it.key) }
                animeCacheBySlug[cacheKey] = TimedExtCacheEntry(refreshed, nowMs)
                refreshed
            }

            val episodes = episodeCacheBySlug[cacheKey]?.takeIf { nowMs - it.cachedAtMs < ttlMs }?.value ?: run {
                val list: List<Pair<SAnime?, SEpisode>> = if (anime.fetch_type == FetchType.Seasons) {
                    val seasons = source.getSeasonList(anime)
                    seasons.flatMap { season ->
                        runCatching { source.getEpisodeList(season) }
                            .getOrDefault(emptyList())
                            .map { ep -> season to ep }
                    }
                } else {
                    source.getEpisodeList(anime).map { ep -> null to ep }
                }
                if (list.isEmpty()) error("[Stage: episodes] ${chosenExt.name} returned 0 episodes for '${anime.title}'")
                if (episodeCacheBySlug.size >= 64) episodeCacheBySlug.entries.minByOrNull { it.value.cachedAtMs }?.let { episodeCacheBySlug.remove(it.key) }
                episodeCacheBySlug[cacheKey] = TimedExtCacheEntry(list, nowMs)
                list
            }

            logger.log("EXT", "Matched anime '${anime.title}' (url=${anime.url}, fetch=${anime.fetch_type}, episodes=${episodes.size})")
            val cleanEp = epNumStr.trim().removePrefix("ep").removePrefix("EP").trim()
            val targetEpFloat = cleanEp.toFloatOrNull()

            fun isExactUrlEpMatch(epUrl: String): Boolean {
                val tail = epUrl.trim().trimEnd('/').substringAfterLast('/')
                return tail.equals("ep-$cleanEp", ignoreCase = true) ||
                    tail.equals(cleanEp, ignoreCase = true)
            }

            fun resolveSeasonAmbiguity(matches: List<Pair<SAnime?, SEpisode>>): SEpisode {
                val narrowed = AniyomiMatcherRules.filterUniqueSeason(matches, seasonHint) ?: run {
                    val names = matches.mapNotNull { it.first?.title }.distinct().take(3).joinToString()
                    error("[Stage: episodes] Ambiguous season for Episode $epNumStr in '${anime.title}' (seasons: $names)")
                }
                return narrowed.map { it.second }.sortedWith(
                    compareBy(
                        { if (isExactUrlEpMatch(it.url)) 0 else 1 },
                        { if (it.name.contains("[Recap]", ignoreCase = true)) 1 else 0 }
                    )
                ).first()
            }

            // Tier 1: strict numeric episode_number match
            val numericMatches = if (targetEpFloat != null) {
                episodes.filter { (_, ep) -> ep.episode_number > 0f && kotlin.math.abs(ep.episode_number - targetEpFloat) < 0.01f }
            } else emptyList()

            val epObj = when {
                numericMatches.isNotEmpty() -> resolveSeasonAmbiguity(numericMatches)
                else -> {
                    // Tier 2: exact episode URL suffix (/ep-<N> or /<N>)
                    val urlMatches = episodes.filter { (_, ep) -> isExactUrlEpMatch(ep.url) }
                    if (urlMatches.isNotEmpty()) {
                        resolveSeasonAmbiguity(urlMatches)
                    } else {
                        // Tier 3: structured episode-marker parser (never matches Season/Part/Cour/Year)
                        val titleMatches = episodes.filter { (_, ep) ->
                            val parsed = extractEpisodeNumberFromTitle(ep.name)
                            if (parsed == null) false
                            else if (targetEpFloat != null) {
                                val pf = parsed.toFloatOrNull()
                                pf != null && kotlin.math.abs(pf - targetEpFloat) < 0.01f
                            } else parsed.equals(cleanEp, ignoreCase = true)
                        }
                        if (titleMatches.isNotEmpty()) resolveSeasonAmbiguity(titleMatches)
                        else error("[Stage: episodes] Episode $epNumStr not found in ${chosenExt.name} for '${anime.title}'")
                    }
                }
            }
            logger.log("EXT", "Matched episode #${epObj.episode_number} '${epObj.name}' (url=${epObj.url})")

            val wantDub = lang.equals("dub", ignoreCase = true)
            val qTag = preferredQuality.lowercase().removeSuffix("p").takeIf { it.all { c -> c.isDigit() } && it.isNotBlank() }
            var lastStageError: String? = null

            val hosters: List<Hoster> = try {
                val rawHosters = source.getHosterList(epObj)
                if (source is AnimeHttpSource) with(source) { rawHosters.sortHosters() } else rawHosters
            } catch (_: UnsupportedOperationException) {
                emptyList()
            } catch (err: Throwable) {
                lastStageError = "[Stage: getHosterList] ${err::class.java.simpleName}: ${err.message}"
                logger.log("EXT", lastStageError!!, isError = true)
                emptyList()
            }

            val hlsTaggedVideos = mutableListOf<Pair<String, Video>>()
            val requestedHeight = qTag?.toIntOrNull()
            var deferredDirectCandidate: Pair<String, Video>? = null
            if (hosters.isNotEmpty()) {
                logger.log("EXT", "Extension returned ${hosters.size} hoster(s): ${hosters.joinToString { it.hosterName }}")

                // Prefer direct Download hosters first (preserving lang & server), with HLS hosters as automatic fallback
                val orderedHosters = hosters.sortedWith(compareBy(
                    { h ->
                        val hn = h.hosterName.lowercase()
                        val langMatch = if (wantDub) hn.contains("dub") else !hn.contains("dub")
                        if (langMatch) 0 else 1
                    },
                    { h ->
                        if (h.hosterName.contains("Download", ignoreCase = true)) 0 else 1
                    },
                    { h ->
                        if (preferredServer.isNotBlank() && h.hosterName.contains(preferredServer, ignoreCase = true)) 0 else 1
                    }
                ))

                val anyLangMatch = hosters.any { h ->
                    val hn = h.hosterName.lowercase()
                    if (wantDub) hn.contains("dub") else !hn.contains("dub")
                }
                if (wantDub && !anyLangMatch) {
                    logger.log("EXT", "No Dub hoster available for Ep $epNumStr; falling back to Sub")
                }
                val heightFn: (Video) -> Int? = { v ->
                    v.resolution?.takeIf { it > 0 }
                        ?: AniyomiMatcherRules.extractResolutionHeight(v.videoTitle)
                        ?: extractHeightFromTitle(v.videoTitle).takeIf { it > 0 }
                }
                val isHardSubFn: (Hoster) -> Boolean = { h ->
                    val hn = h.hosterName.lowercase()
                    hn.contains("hard sub") || hn.contains("hardsub") || hn.contains("h-sub")
                }
                val isLangMatchFn: (Hoster) -> Boolean = { h ->
                    if (isHardSubFn(h)) false
                    else if (wantDub) h.hosterName.contains("dub", ignoreCase = true)
                    else !h.hosterName.contains("dub", ignoreCase = true)
                }
                val isDirectFn: (Hoster) -> Boolean = { h ->
                    h.hosterName.contains("Download", ignoreCase = true)
                }
                val hasDesiredQualityIn: (List<Pair<String, Video>>) -> Boolean = { pool ->
                    requestedHeight == null || pool.any { (_, v) ->
                        val vh = heightFn(v)
                        vh == null || vh == requestedHeight
                    }
                }

                val preferHlsFirst = requestedHeight != null && requestedHeight < 1080
                val matchingDirectHosters = orderedHosters.filter { isLangMatchFn(it) && isDirectFn(it) }
                val matchingHlsHosters = orderedHosters.filter { isLangMatchFn(it) && !isDirectFn(it) }
                val fallbackSoftHosters = orderedHosters.filter { !isLangMatchFn(it) && !isHardSubFn(it) }
                val hardSubHosters = orderedHosters.filter { isHardSubFn(it) }

                suspend fun tryDirectHosters(directList: List<Hoster>, allowHigherThanRequested: Boolean, fallbackReasonText: String? = null): ExtensionResolvedEpisode? {
                    if (skipDirectHosters) return null
                    for (h in directList) {
                        currentCoroutineContext().ensureActive()
                        val probe = probeHosterVideosWithWallTimeout(source, h, 15_000L)
                        if (probe.error != null) {
                            lastStageError = probe.error
                            logger.log("EXT", probe.error, isError = true)
                        }
                        val hv = probe.videos
                        if (hv.isEmpty()) continue
                        val candidateDdl = AniyomiMatcherRules.selectBestQualityCandidate(
                            candidates = hv.sortedByDescending { it.preferred },
                            preferredQuality = preferredQuality,
                            heightExtractor = heightFn
                        )
                        if (candidateDdl == null) {
                            logger.log("EXT", "Skipping direct hoster '${h.hosterName}' (no usable video candidate); falling back to HLS")
                            continue
                        }
                        val ddlHeight = heightFn(candidateDdl)
                        if (!allowHigherThanRequested && requestedHeight != null && requestedHeight < 1080 && (ddlHeight == null || ddlHeight > requestedHeight)) {
                            if (deferredDirectCandidate == null) deferredDirectCandidate = h.hosterName to candidateDdl
                            logger.log("EXT", "Deferring direct hoster '${h.hosterName}' (${ddlHeight?.let { "${it}p" } ?: "unlabeled"}) to honor preferred quality ${preferredQuality} via HLS")
                            continue
                        }
                        val resolvedDdl = resolveSingleVideoStrict(source, candidateDdl)
                        if (resolvedDdl.isSuccess) {
                            val v = resolvedDdl.getOrThrow()
                            logger.log("EXT", "Selected direct download hoster '${h.hosterName}' -> ${v.videoTitle}")
                            val built = buildResolvedEpisode(source, chosenExt.name, v, streamType = ExtensionStreamType.DIRECT_FILE)
                            return if (fallbackReasonText != null && requestedHeight != null && (ddlHeight == null || ddlHeight != requestedHeight)) {
                                built.copy(
                                    availableQualityOptions = listOf(built),
                                    qualityFallbackReason = fallbackReasonText
                                )
                            } else {
                                built
                            }
                        } else {
                            val err = resolvedDdl.exceptionOrNull()
                            lastStageError = "[Stage: resolveVideo(${h.hosterName})] ${err?.javaClass?.simpleName}: ${err?.message}"
                            logger.log("EXT", "$lastStageError — falling back to HLS", isError = true)
                        }
                    }
                    return null
                }

                // Phase 1: For 1080p/Best, try matching-language Direct hosters first (instant 1-2s MKV start).
                // For <1080p (e.g. 480p/720p), skip Direct up front and go straight to matching-language HLS.
                if (!preferHlsFirst) {
                    tryDirectHosters(matchingDirectHosters, allowHigherThanRequested = false)?.let { return@runCatching it }
                }

                // Phase 2: Probe matching-language HLS hosters sequentially with a true 15s wall-clock timeout
                // (Extensions like Re:ANIME are not thread-safe for concurrent getVideoList calls.)
                var matchingHlsTimedOut = false
                for (h in matchingHlsHosters) {
                    currentCoroutineContext().ensureActive()
                    val probe = probeHosterVideosWithWallTimeout(source, h, 15_000L)
                    if (probe.timedOut) matchingHlsTimedOut = true
                    if (probe.error != null) {
                        lastStageError = probe.error
                        logger.log("EXT", probe.error, isError = true)
                    }
                    if (probe.videos.isNotEmpty()) {
                        probe.videos.forEach { hlsTaggedVideos.add(h.hosterName to it) }
                        if (hasDesiredQualityIn(hlsTaggedVideos)) break
                    }
                }

                // Phase 2b: If user requested <1080p (e.g. 480p/720p) and all matching-language HLS hosters timed out,
                // hand off directly to Built-in downloader instead of falsely claiming the quality is unavailable.
                if (hlsTaggedVideos.isEmpty() && preferHlsFirst && matchingHlsTimedOut) {
                    error("[Stage: ext_hls_timeout] Extension HLS hosters timed out for $preferredQuality")
                }

                // If matching-language HLS returned empty without timing out (genuinely no HLS), try matching-language Direct fallback
                if (hlsTaggedVideos.isEmpty() && preferHlsFirst && matchingDirectHosters.isNotEmpty()) {
                    logger.log("EXT", "Matching-language HLS unavailable for $preferredQuality; checking matching-language Direct fallback")
                    tryDirectHosters(
                        matchingDirectHosters,
                        allowHigherThanRequested = true,
                        fallbackReasonText = "$preferredQuality isn't available via HLS — Direct download is available instead."
                    )?.let { return@runCatching it }
                }

                // Phase 3: Only if BOTH matching-language HLS and matching-language Direct failed, probe opposite-language soft hosters,
                // then Hard Sub strictly as a last resort.
                if (hlsTaggedVideos.isEmpty()) {
                    for (h in (fallbackSoftHosters + hardSubHosters)) {
                        currentCoroutineContext().ensureActive()
                        val isDirectHoster = isDirectFn(h)
                        if (isDirectHoster && skipDirectHosters) continue
                        val probe = probeHosterVideosWithWallTimeout(source, h, 15_000L)
                        if (probe.error != null) {
                            lastStageError = probe.error
                            logger.log("EXT", probe.error, isError = true)
                        }
                        val hv = probe.videos
                        if (hv.isEmpty()) continue

                        if (isDirectHoster) {
                            val candidateDdl = AniyomiMatcherRules.selectBestQualityCandidate(
                                candidates = hv.sortedByDescending { it.preferred },
                                preferredQuality = preferredQuality,
                                heightExtractor = heightFn
                            )
                            if (candidateDdl == null) {
                                logger.log("EXT", "Skipping direct hoster '${h.hosterName}' (no usable video candidate); falling back to HLS")
                                continue
                            }
                            val ddlHeight = heightFn(candidateDdl)
                            if (requestedHeight != null && requestedHeight < 1080 && (ddlHeight == null || ddlHeight > requestedHeight)) {
                                if (deferredDirectCandidate == null) deferredDirectCandidate = h.hosterName to candidateDdl
                                logger.log("EXT", "Deferring direct hoster '${h.hosterName}' (${ddlHeight?.let { "${it}p" } ?: "unlabeled"}) to honor preferred quality ${preferredQuality} via HLS")
                                continue
                            }
                            val resolvedDdl = resolveSingleVideoStrict(source, candidateDdl)
                            if (resolvedDdl.isSuccess) {
                                val v = resolvedDdl.getOrThrow()
                                logger.log("EXT", "Selected direct download hoster '${h.hosterName}' -> ${v.videoTitle}")
                                return@runCatching buildResolvedEpisode(source, chosenExt.name, v, streamType = ExtensionStreamType.DIRECT_FILE)
                            } else {
                                val err = resolvedDdl.exceptionOrNull()
                                lastStageError = "[Stage: resolveVideo(${h.hosterName})] ${err?.javaClass?.simpleName}: ${err?.message}"
                                logger.log("EXT", "$lastStageError — falling back to HLS", isError = true)
                                continue
                            }
                        } else {
                            hv.forEach { hlsTaggedVideos.add(h.hosterName to it) }
                            // Break immediately after the first working fallback HLS hoster
                            break
                        }
                    }
                }
            }

            if (hlsTaggedVideos.isEmpty()) {
                try {
                    source.getVideoList(epObj).forEach { hlsTaggedVideos.add("" to it) }
                } catch (_: UnsupportedOperationException) {
                    // Expected on pure lib 16 extensions
                } catch (err: Throwable) {
                    if (lastStageError == null) {
                        lastStageError = "[Stage: legacy getVideoList] ${err::class.java.simpleName}: ${err.message}"
                    }
                    logger.log("EXT", "[Stage: legacy getVideoList] ${err::class.java.simpleName}: ${err.message}", isError = true)
                }
            }

            if (hlsTaggedVideos.isEmpty() && deferredDirectCandidate != null) {
                val (hName, ddlCand) = deferredDirectCandidate!!
                val resolvedDdl = withTimeoutOrNull(15_000L) { resolveSingleVideoStrict(source, ddlCand) }
                    ?: Result.failure(java.util.concurrent.TimeoutException("Timed out resolving deferred direct hoster '$hName'"))
                if (resolvedDdl.isSuccess) {
                    val v = resolvedDdl.getOrThrow()
                    logger.log("EXT", "No HLS hosters available; using deferred direct hoster '$hName' -> ${v.videoTitle}")
                    return@runCatching buildResolvedEpisode(source, chosenExt.name, v, streamType = ExtensionStreamType.DIRECT_FILE)
                }
            }

            if (hlsTaggedVideos.isEmpty()) {
                val detail = lastStageError ?: "[Stage: videoList] returned 0 streams"
                error("Extension ${chosenExt.name} failed for Ep $epNumStr: $detail")
            }

            val exactLangPool = hlsTaggedVideos.filter { (hn, v) ->
                val label = "$hn ${v.videoTitle}".lowercase()
                if (wantDub) label.contains("dub") else !label.contains("dub")
            }
            val matchedRequestedLang = exactLangPool.isNotEmpty()
            val langPool = if (matchedRequestedLang) exactLangPool else hlsTaggedVideos
            val serverOrderedPool = langPool.sortedWith(
                compareByDescending<Pair<String, Video>> { (hn, v) ->
                    preferredServer.isNotBlank() && (hn.contains(preferredServer, ignoreCase = true) || v.videoTitle.contains(preferredServer, ignoreCase = true))
                }.thenByDescending { it.second.preferred }
            ).map { it.second }
            val pickedRaw = AniyomiMatcherRules.selectBestQualityCandidate(
                candidates = serverOrderedPool,
                preferredQuality = preferredQuality,
                heightExtractor = { v -> v.resolution?.takeIf { it > 0 } ?: AniyomiMatcherRules.extractResolutionHeight(v.videoTitle) ?: extractHeightFromTitle(v.videoTitle).takeIf { it > 0 } }
            ) ?: serverOrderedPool.first()

            val orderedCandidates = buildList {
                add(pickedRaw)
                serverOrderedPool.forEach { if (it !== pickedRaw) add(it) }
            }
            logger.log("EXT", "HLS candidates (${serverOrderedPool.size}, want=$preferredQuality): ${serverOrderedPool.take(6).joinToString { it.videoTitle }}")
            var chosenVideo: Video? = null
            var lastResolveErr: Throwable? = null
            for (cand in orderedCandidates) {
                currentCoroutineContext().ensureActive()
                val res = withTimeoutOrNull(15_000L) { resolveSingleVideoStrict(source, cand) }
                    ?: Result.failure(IllegalStateException("resolveVideo timed out after 15s"))
                if (res.isSuccess) {
                    chosenVideo = res.getOrThrow()
                    break
                } else {
                    lastResolveErr = res.exceptionOrNull()
                    logger.log("EXT", "[Stage: resolveVideo(${cand.videoTitle})] ${lastResolveErr?.javaClass?.simpleName}: ${lastResolveErr?.message}", isError = true)
                }
            }
            if (chosenVideo == null) {
                error("[Stage: resolveVideo(${pickedRaw.videoTitle})] ${lastResolveErr?.javaClass?.simpleName}: ${lastResolveErr?.message ?: "No usable stream resolved"}")
            }

            var altAudioUrl: String? = null
            var altAudioLabel: String? = null
            if (wantAllAudio && matchedRequestedLang && chosenVideo.audioTracks.size < 2) {
                var altPool = hlsTaggedVideos.filter { (hn, v) ->
                    val label = "$hn ${v.videoTitle}".lowercase()
                    if (wantDub) !label.contains("dub") else label.contains("dub")
                }.map { it.second }
                // Lazy single-hoster probe for opposite-language audio only when chosenVideo didn't embed >=2 tracks
                if (altPool.isEmpty() && hosters.isNotEmpty()) {
                    val altHosters = hosters.filter { h ->
                        val hn = h.hosterName.lowercase()
                        val isDirectHoster = hn.contains("direct") || hn.contains("download") || hn.contains("mkv") || hn.contains("mp4") || hn.contains("kwik") || hn.contains("pahe")
                        !isDirectHoster && if (wantDub) !hn.contains("dub") else hn.contains("dub")
                    }.sortedWith(
                        compareByDescending<eu.kanade.tachiyomi.animesource.model.Hoster> {
                            preferredServer.isNotBlank() && it.hosterName.contains(preferredServer, ignoreCase = true)
                        }
                    )
                    val probeHoster = altHosters.firstOrNull()
                    if (probeHoster != null) {
                        val extraVids = runCatching { probeHosterVideosWithWallTimeout(source, probeHoster, 15_000L).videos }.getOrNull().orEmpty()
                        if (extraVids.isNotEmpty()) {
                            altPool = extraVids
                            logger.log("EXT", "Lazy-probed alternate-language hoster '${probeHoster.hosterName}' (${extraVids.size} video(s))")
                        }
                    }
                }
                if (altPool.isNotEmpty()) {
                    val altRaw = altPool.minByOrNull { v ->
                        v.resolution ?: Regex("(\\d{3,4})p", RegexOption.IGNORE_CASE).find(v.videoTitle)
                            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 9999
                    } ?: altPool.first()
                    val altResolved = withTimeoutOrNull(15_000L) { resolveSingleVideoStrict(source, altRaw) }?.getOrNull()
                    val candidateUrl = altResolved?.videoUrl?.takeIf { it.startsWith("http") }
                    if (!candidateUrl.isNullOrBlank() && candidateUrl != chosenVideo.videoUrl) {
                        altAudioUrl = candidateUrl
                        altAudioLabel = if (wantDub) "Japanese" else "English"
                        logger.log("EXT", "Found alternate-language sibling stream for multi-audio ($altAudioLabel): ${altResolved.videoTitle}")
                    }
                }
            }

            val chosenUrl = chosenVideo.videoUrl.trim()
            val isExplicitHlsEvidence = chosenUrl.contains(".m3u8", ignoreCase = true) ||
                chosenUrl.contains("m3u8", ignoreCase = true) ||
                chosenUrl.startsWith(HttpServer.PLACEHOLDER_URL) ||
                runCatching { MediaUrlValidator.isLocalExtensionProxy(java.net.URI(chosenUrl)) }.getOrDefault(false)
            val inferredType = if (isExplicitHlsEvidence) ExtensionStreamType.HLS else ExtensionStreamType.UNKNOWN
            val primaryBuilt = buildResolvedEpisode(source, chosenExt.name, chosenVideo, inferredType, altAudioUrl, altAudioLabel)
            val chosenHeight = chosenVideo.resolution?.takeIf { it > 0 }
                ?: AniyomiMatcherRules.extractResolutionHeight(chosenVideo.videoTitle)
                ?: extractHeightFromTitle(chosenVideo.videoTitle).takeIf { it > 0 }
            if (requestedHeight != null && chosenHeight != null && chosenHeight != requestedHeight) {
                val optionsByKey = linkedMapOf<String, ExtensionResolvedEpisode>()
                val primaryKey = "${chosenHeight}p:${primaryBuilt.streamType.name}"
                optionsByKey[primaryKey] = primaryBuilt
                for (cand in serverOrderedPool) {
                    if (optionsByKey.size >= 4) break
                    val ch = cand.resolution?.takeIf { it > 0 }
                        ?: AniyomiMatcherRules.extractResolutionHeight(cand.videoTitle)
                        ?: extractHeightFromTitle(cand.videoTitle).takeIf { it > 0 }
                    val key = "${ch?.let { "${it}p" } ?: cand.videoTitle.trim()}:${inferredType.name}"
                    if (optionsByKey.containsKey(key)) continue
                    val altRes = withTimeoutOrNull(5_000L) { resolveSingleVideoStrict(source, cand) }?.getOrNull() ?: continue
                    optionsByKey[key] = buildResolvedEpisode(source, chosenExt.name, altRes, inferredType, altAudioUrl, altAudioLabel)
                }
                primaryBuilt.copy(
                    availableQualityOptions = optionsByKey.values.toList(),
                    qualityFallbackReason = "$preferredQuality isn't available for this episode."
                )
            } else {
                primaryBuilt
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    companion object {
        const val EXTENSION_FEATURE = "tachiyomi.animeextension"
        const val META_EXT_CLASS = "tachiyomi.animeextension.class"
        const val META_EXT_LIB = "aniyomix.extensionLib"

        fun sandboxExtensionsDir(context: Context): File =
            File(context.applicationContext.filesDir, "extensions").apply { mkdirs() }
    }
}
