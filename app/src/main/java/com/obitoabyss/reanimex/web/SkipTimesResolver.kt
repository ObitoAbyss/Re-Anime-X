package com.obitoabyss.reanimex.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class ResolvedSkipTimes(
    val introStart: Double = -1.0,
    val introEnd: Double = -1.0,
    val outroStart: Double = -1.0,
    val outroEnd: Double = -1.0
) {
    val hasIntro: Boolean get() = introStart >= 0.0 && introEnd > introStart
    val hasOutro: Boolean get() = outroStart >= 0.0 && outroEnd > outroStart
    val hasAny: Boolean get() = hasIntro || hasOutro
}

/**
 * Layered open community skip-times resolver:
 * 1) Resolves MyAnimeList ID from title via AniList GraphQL (fast, high rate limit) with Jikan v4 fallback.
 * 2) Queries AniSkip v2 (op/ed/mixed-op/mixed-ed) and merges any missing Outro/Intro from IntroDB.
 */
object SkipTimesResolver {
    private const val NEGATIVE_TTL_MS = 30L * 60L * 1000L
    private val RE_WATCH_PREFIX = Regex("""^watch\s+""", RegexOption.IGNORE_CASE)
    private val RE_EP_SUFFIX = Regex("""\s+episode\s+\d+.*$""", RegexOption.IGNORE_CASE)
    private val RE_SITE_SUFFIX = Regex("""\s*[-|·]\s*re:?anime.*$""", RegexOption.IGNORE_CASE)
    private val RE_TAG_SUFFIX = Regex("""\s*\((?:sub|dub|uncensored)\)\s*$""", RegexOption.IGNORE_CASE)
    private val malIdCache = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val episodeSkipCache = ConcurrentHashMap<String, Pair<ResolvedSkipTimes, Long>>()

    suspend fun resolve(title: String, epNumStr: String, fastTimeout: Boolean = false): ResolvedSkipTimes = withContext(Dispatchers.IO) {
        val cleanTitle = cleanAnimeTitle(title)
        val epNum = epNumStr.trim().removePrefix("ep").toDoubleOrNull()?.toInt() ?: return@withContext ResolvedSkipTimes()
        if (cleanTitle.isBlank() || epNum <= 0) return@withContext ResolvedSkipTimes()

        val now = System.currentTimeMillis()
        val epCacheKey = "${cleanTitle.lowercase()}|$epNum"
        episodeSkipCache[epCacheKey]?.let { (cached, expiresAt) ->
            if (expiresAt == Long.MAX_VALUE || now < expiresAt) return@withContext cached
        }

        val malId = resolveMalId(cleanTitle, fastTimeout)
        var introS = -1.0
        var introE = -1.0
        var outroS = -1.0
        var outroE = -1.0

        // Provider 1: AniSkip v2 (MAL ID)
        if (malId > 0) {
            val aniSkip = fetchAniSkip(malId, epNum, fastTimeout)
            if (aniSkip.hasIntro) {
                introS = aniSkip.introStart
                introE = aniSkip.introEnd
            }
            if (aniSkip.hasOutro) {
                outroS = aniSkip.outroStart
                outroE = aniSkip.outroEnd
            }
        }

        // Provider 2: IntroDB merge fallback (fills missing Intro or Outro)
        if (introS < 0.0 || outroS < 0.0) {
            val introDb = fetchIntroDb(cleanTitle, epNum, fastTimeout)
            if (introS < 0.0 && introDb.hasIntro) {
                introS = introDb.introStart
                introE = introDb.introEnd
            }
            if (outroS < 0.0 && introDb.hasOutro) {
                outroS = introDb.outroStart
                outroE = introDb.outroEnd
            }
        }

        val merged = ResolvedSkipTimes(introS, introE, outroS, outroE)
        if (episodeSkipCache.size > 400) episodeSkipCache.clear()
        val ttl = if (merged.hasAny) Long.MAX_VALUE else (now + NEGATIVE_TTL_MS)
        episodeSkipCache[epCacheKey] = merged to ttl
        merged
    }

    private fun cleanAnimeTitle(raw: String): String {
        return raw.trim()
            .replace(RE_WATCH_PREFIX, "")
            .replace(RE_EP_SUFFIX, "")
            .replace(RE_SITE_SUFFIX, "")
            .replace(RE_TAG_SUFFIX, "")
            .trim()
    }

    private fun resolveMalId(cleanTitle: String, fastTimeout: Boolean = false): Int {
        val now = System.currentTimeMillis()
        val key = cleanTitle.lowercase()
        malIdCache[key]?.let { (id, expiresAt) ->
            if (expiresAt == Long.MAX_VALUE || now < expiresAt) return id
        }

        // Try AniList GraphQL first (returns idMal cleanly)
        val alId = runCatching {
            val queryJson = JSONObject().apply {
                put("query", "query (\$search: String) { Media(search: \$search, type: ANIME) { idMal } }")
                put("variables", JSONObject().apply { put("search", cleanTitle) })
            }.toString()
            val conn = (URL("https://graphql.anilist.co").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = if (fastTimeout) 2_000 else 7_000
                readTimeout = if (fastTimeout) 2_000 else 8_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "ReAnimeX-SkipResolver")
            }
            try {
                conn.outputStream.use { it.write(queryJson.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) return@runCatching -1
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                JSONObject(body).optJSONObject("data")?.optJSONObject("Media")?.optInt("idMal", -1) ?: -1
            } finally {
                conn.disconnect()
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(-1)

        if (alId > 0) {
            malIdCache[key] = alId to Long.MAX_VALUE
            return alId
        }

        // Fallback: Jikan v4 search
        val jikanId = runCatching {
            val enc = URLEncoder.encode(cleanTitle, "UTF-8")
            val body = httpGet("https://api.jikan.moe/v4/anime?q=$enc&limit=1", fastTimeout) ?: return@runCatching -1
            val data = JSONObject(body).optJSONArray("data") ?: return@runCatching -1
            data.optJSONObject(0)?.optInt("mal_id", -1) ?: -1
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(-1)

        if (jikanId > 0) {
            malIdCache[key] = jikanId to Long.MAX_VALUE
        } else {
            malIdCache[key] = -1 to (now + NEGATIVE_TTL_MS)
        }
        return jikanId
    }

    private fun fetchAniSkip(malId: Int, epNum: Int, fastTimeout: Boolean = false): ResolvedSkipTimes {
        return runCatching {
            val url = "https://api.aniskip.com/v2/skip-times/$malId/$epNum?types[]=op&types[]=ed&types[]=mixed-op&types[]=mixed-ed&episodeLength=0"
            val body = httpGet(url, fastTimeout) ?: return@runCatching ResolvedSkipTimes()
            val root = JSONObject(body)
            if (!root.optBoolean("found", false)) return@runCatching ResolvedSkipTimes()
            val results = root.optJSONArray("results") ?: return@runCatching ResolvedSkipTimes()
            var iS = -1.0; var iE = -1.0; var oS = -1.0; var oE = -1.0
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val type = item.optString("skipType", "").lowercase()
                val iv = item.optJSONObject("interval") ?: continue
                val s = iv.optDouble("startTime", -1.0)
                val e = iv.optDouble("endTime", -1.0)
                if (s < 0.0 || e <= s) continue
                if ((type == "op" || type == "mixed-op") && iS < 0.0) {
                    iS = s; iE = e
                } else if ((type == "ed" || type == "mixed-ed") && oS < 0.0) {
                    oS = s; oE = e
                }
            }
            ResolvedSkipTimes(iS, iE, oS, oE)
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(ResolvedSkipTimes())
    }

    private fun fetchIntroDb(cleanTitle: String, epNum: Int, fastTimeout: Boolean = false): ResolvedSkipTimes {
        return runCatching {
            val enc = URLEncoder.encode(cleanTitle, "UTF-8")
            val body = httpGet("https://api.introdb.app/segments?title=$enc&episode=$epNum", fastTimeout) ?: return@runCatching ResolvedSkipTimes()
            val arr = if (body.trim().startsWith("[")) JSONArray(body) else JSONObject(body).optJSONArray("segments") ?: return@runCatching ResolvedSkipTimes()
            var iS = -1.0; var iE = -1.0; var oS = -1.0; var oE = -1.0
            for (i in 0 until arr.length()) {
                val seg = arr.optJSONObject(i) ?: continue
                val type = seg.optString("type", seg.optString("segment_type", "")).lowercase()
                val s = seg.optDouble("start", seg.optDouble("start_sec", -1.0))
                val e = seg.optDouble("end", seg.optDouble("end_sec", -1.0))
                if (s < 0.0 || e <= s) continue
                if ((type.contains("intro") || type == "op") && iS < 0.0) {
                    iS = s; iE = e
                } else if ((type.contains("outro") || type == "ed" || type.contains("credit")) && oS < 0.0) {
                    oS = s; oE = e
                }
            }
            ResolvedSkipTimes(iS, iE, oS, oE)
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(ResolvedSkipTimes())
    }

    private fun httpGet(url: String, fastTimeout: Boolean = false): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = if (fastTimeout) 2_000 else 6_000
            readTimeout = if (fastTimeout) 2_000 else 8_000
            setRequestProperty("User-Agent", "ReAnimeX-SkipResolver")
        }
        return try {
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
