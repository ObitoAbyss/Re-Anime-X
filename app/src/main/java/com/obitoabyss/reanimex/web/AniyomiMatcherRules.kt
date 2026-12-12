package com.obitoabyss.reanimex.web

import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.SAnime

/**
 * Pure, deterministic matching & metadata-merge rules used by AniyomiExtensionManager
 * and AnimeSource, and directly exercised by JVM unit tests.
 */
object AniyomiMatcherRules {

    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")
    private val STANDALONE_EP_REGEX = Regex("""^#?(\d+(?:\.\d+)?)$""")
    private val SEASON_EP_REGEX = Regex("""(?i)\bS\d+\s*E(\d+(?:\.\d+)?)\b""")
    private val EXPLICIT_EP_REGEX = Regex("""(?i)\b(?:episode|ep\.?)\s*#?(\d+(?:\.\d+)?)(?!\d)""")
    private val HEIGHT_REGEX = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)

    fun normalizeTitle(s: String): String =
        s.lowercase().replace(NON_ALNUM_REGEX, " ").trim()

    fun scoreAnimeCandidate(candidateUrl: String, candidateTitle: String, cleanSlug: String, targetTitle: String): Int {
        val candUrlClean = candidateUrl.trim().trim('/')
        // 1. Exact URL / slug match (highest confidence)
        if (cleanSlug.isNotBlank()) {
            if (candUrlClean.equals(cleanSlug, ignoreCase = true) || candUrlClean.endsWith("/$cleanSlug", ignoreCase = true)) {
                return 100
            }
        }
        val normTarget = normalizeTitle(targetTitle)
        val normCand = normalizeTitle(candidateTitle)
        // 2. Exact normalized title match (always beats partial slug containment)
        if (normTarget.isNotBlank() && normCand == normTarget) return 95
        // 3. Whole-segment slug match (delimited by / or -, never arbitrary substring)
        if (cleanSlug.length >= 4) {
            val segRegex = Regex("""(?i)(?:^|/|-)${Regex.escape(cleanSlug)}(?:/|-|$)""")
            if (segRegex.containsMatchIn(candUrlClean)) return 88
        }
        if (normTarget.isBlank() || normCand.isBlank()) return 0
        if (normCand.startsWith(normTarget) || normTarget.startsWith(normCand)) {
            val ratio = minOf(normCand.length, normTarget.length).toDouble() / maxOf(normCand.length, normTarget.length).toDouble()
            if (ratio >= 0.72) return 80
        }
        val targetTokens = normTarget.split(" ").filter { it.length >= 2 }.toSet()
        val candTokens = normCand.split(" ").filter { it.length >= 2 }.toSet()
        if (targetTokens.isEmpty() || candTokens.isEmpty()) return 0
        val inter = targetTokens.intersect(candTokens).size
        val union = targetTokens.union(candTokens).size
        val jaccard = inter.toDouble() / union.toDouble()
        return (jaccard * 75.0).toInt()
    }

    /**
     * Extracts an episode number only from explicit episode markers or standalone numeric titles.
     * Never matches Season, Part, Cour, Vol, or 4-digit year numbers.
     */
    fun extractEpisodeNumberFromTitle(epName: String): String? {
        val trimmed = epName.trim()
        if (trimmed.isBlank()) return null
        STANDALONE_EP_REGEX.matchEntire(trimmed)?.let { return it.groupValues[1] }
        SEASON_EP_REGEX.find(trimmed)?.let { return it.groupValues[1] }
        EXPLICIT_EP_REGEX.find(trimmed)?.let { return it.groupValues[1] }
        return null
    }

    fun extractHeightFromTitle(title: String): Int =
        HEIGHT_REGEX.find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /**
     * Merges refreshed anime details onto the base search SAnime without losing valid metadata
     * when a partial detail response omits fields like url, title, fetch_type, or season_number.
     */
    fun mergeAnimeDetails(base: SAnime, refreshed: SAnime): SAnime {
        if (refreshed.url.isBlank()) refreshed.url = base.url
        if (refreshed.title.isBlank()) refreshed.title = base.title
        if (refreshed.artist.isNullOrBlank() && !base.artist.isNullOrBlank()) refreshed.artist = base.artist
        if (refreshed.author.isNullOrBlank() && !base.author.isNullOrBlank()) refreshed.author = base.author
        if (refreshed.description.isNullOrBlank() && !base.description.isNullOrBlank()) refreshed.description = base.description
        if (refreshed.genre.isNullOrBlank() && !base.genre.isNullOrBlank()) refreshed.genre = base.genre
        if (refreshed.status == SAnime.UNKNOWN && base.status != SAnime.UNKNOWN) refreshed.status = base.status
        if (refreshed.thumbnail_url.isNullOrBlank() && !base.thumbnail_url.isNullOrBlank()) refreshed.thumbnail_url = base.thumbnail_url
        if (refreshed.background_url.isNullOrBlank() && !base.background_url.isNullOrBlank()) refreshed.background_url = base.background_url
        if (refreshed.season_number < 0.0 && base.season_number >= 0.0) refreshed.season_number = base.season_number
        if (refreshed.fetch_type == FetchType.Episodes && base.fetch_type == FetchType.Seasons) {
            refreshed.fetch_type = base.fetch_type
        }
        return refreshed
    }

    /**
     * Filters multi-season episode candidates using an explicit seasonHint.
     * Requires an unambiguous (single-season) match; returns null on 0 or >1 matching seasons.
     */
    private val SEASON_NUM_REGEX = Regex("""(?i)(?:^|\b)(?:season|s)\s*0*(\d+(?:\.\d+)?)(?!\d)\b""")

    private fun extractSeasonNumber(raw: String): Double? {
        val t = raw.trim()
        t.toDoubleOrNull()?.let { return it }
        return SEASON_NUM_REGEX.find(t)?.groupValues?.get(1)?.toDoubleOrNull()
    }

    /**
     * Filters season-scoped episode candidates using an explicit seasonHint.
     * - When seasonHint is provided (non-blank), ALWAYS validates against it — even if only 1 season exists
     *   (e.g., requesting "Season 3" when only "Season 2" exists returns null).
     * - Uses numeric season_number and word-boundary matching (never substring .contains) so
     *   "Season 1" never matches "Season 10".
     * - Requires an unambiguous single-season match; returns null on 0 or >1 matching seasons.
     */
    fun <T> filterUniqueSeason(
        matches: List<Pair<SAnime?, T>>,
        seasonHint: String?
    ): List<Pair<SAnime?, T>>? {
        fun seasonKey(s: SAnime?): String? =
            s?.url?.trim()?.lowercase()?.ifBlank { s.title.trim().lowercase() }?.takeIf { it.isNotBlank() }

        val hint = seasonHint?.trim()?.takeIf { it.isNotBlank() }
        val distinctSeasons = matches.mapNotNull { seasonKey(it.first) }.distinct()
        if (hint == null) {
            return if (distinctSeasons.size <= 1) matches else null
        }

        val hintNum = extractSeasonNumber(hint)
        val normHint = normalizeTitle(hint)
        val hintWordRegex = if (normHint.isNotBlank()) {
            Regex("""(?i)(?:^|\b)${Regex.escape(normHint)}(?!\d)(?:\b|$)""")
        } else null

        val matched = matches.filter { (season, _) ->
            if (season == null) return@filter false
            val urlExact = season.url.trim().equals(hint, ignoreCase = true)
            val titleNorm = normalizeTitle(season.title)
            val titleExact = normHint.isNotBlank() && titleNorm == normHint
            val numMatch = if (hintNum != null) {
                val sNum = if (season.season_number >= 0.0) season.season_number else extractSeasonNumber(season.title)
                sNum != null && kotlin.math.abs(sNum - hintNum) < 0.01
            } else false
            val wordMatch = hintNum == null && hintWordRegex != null && hintWordRegex.containsMatchIn(titleNorm)
            urlExact || titleExact || numMatch || wordMatch
        }
        val matchedSeasons = matched.mapNotNull { seasonKey(it.first) }.distinct()
        return if (matchedSeasons.size == 1) matched else null
    }

    /**
     * Classifies stream type from explicit metadata, URL hints, or probe content.
     * Never silently promotes an inconclusive/failed probe to DIRECT_FILE.
     */
    fun classifyStreamType(
        explicitType: ExtensionStreamType,
        url: String,
        probedContentType: String? = null,
        probedHeadAscii: String? = null
    ): ExtensionStreamType {
        val urlPathLower = url.substringBefore('?').lowercase()
        if (urlPathLower.endsWith(".mpd") || url.contains(".mpd?", ignoreCase = true)) {
            throw IllegalStateException("DASH (.mpd) streams are not supported yet")
        }
        if (explicitType == ExtensionStreamType.DIRECT_FILE || explicitType == ExtensionStreamType.HLS) {
            return explicitType
        }
        val isLocalProxyHls = (url.startsWith("http://127.0.0.1:", ignoreCase = true) ||
            url.startsWith("http://localhost:", ignoreCase = true)) &&
            url.contains("/_kp/", ignoreCase = true)
        if (url.contains(".m3u8", ignoreCase = true) || url.contains("m3u8", ignoreCase = true) || isLocalProxyHls) {
            return ExtensionStreamType.HLS
        }
        if (urlPathLower.endsWith(".mkv") || urlPathLower.endsWith(".mp4")) {
            return ExtensionStreamType.DIRECT_FILE
        }
        val cType = probedContentType?.lowercase().orEmpty()
        val head = probedHeadAscii?.trimStart().orEmpty()
        if (cType.contains("dash+xml") || head.contains("<MPD", ignoreCase = true)) {
            throw IllegalStateException("DASH (MPD) streams are not supported yet")
        }
        if (cType.contains("mpegurl") || cType.contains("m3u8") || head.startsWith("#EXTM3U")) {
            return ExtensionStreamType.HLS
        }
        if (cType.contains("matroska") || cType.contains("video/mp4") || cType.contains("application/octet-stream")) {
            return ExtensionStreamType.DIRECT_FILE
        }
        return ExtensionStreamType.UNKNOWN
    }

    /**
     * Validates whether an asynchronous status callback from [callbackGeneration] is still
     * authorized to mutate state for the currently active [activeLease].
     * - Generation-owned callbacks (callbackGeneration > 0) require an active lease with the exact same generation.
     * - Untagged callbacks (callbackGeneration == 0) are rejected whenever a generation-owned lease is active.
     */
    fun isCallbackAuthorized(activeLease: OwnershipLease?, callbackGeneration: Long): Boolean {
        return if (callbackGeneration > 0L) {
            activeLease != null && activeLease.generation == callbackGeneration
        } else {
            activeLease == null
        }
    }

    /**
     * Strict authorization for PAUSED status callbacks:
     * - When no lease is active (already released by explicit user pause), allow notification updates.
     * - When a newer positive-generation lease is active, reject both untagged (0L) and stale callbacks.
     */
    fun isPausedCallbackAuthorized(activeLease: OwnershipLease?, callbackGeneration: Long): Boolean {
        return activeLease == null || (callbackGeneration > 0L && activeLease.generation == callbackGeneration)
    }

    /**
     * Resolves the originating generation for a track/playlist job:
     * - Background-only WebViews MUST supply a positive generation (0L is rejected -> returns null).
     * - Explicit positive generation is used verbatim.
     * - Foreground non-background callers passing 0L capture the currently active generation once (or 0L if none).
     */
    fun resolveOriginatingGeneration(
        explicitGeneration: Long,
        currentActiveGeneration: Long,
        fromBackground: Boolean
    ): Long? {
        if (fromBackground && explicitGeneration <= 0L) return null
        if (explicitGeneration > 0L) return explicitGeneration
        return if (currentActiveGeneration > 0L) currentActiveGeneration else 0L
    }

    private val RES_HEIGHT_REGEX = Regex("(?<!\\d)(2160|1440|1080|720|540|480|360|240|144)p?(?!\\d)", RegexOption.IGNORE_CASE)

    fun extractResolutionHeight(label: String?): Int? {
        if (label.isNullOrBlank()) return null
        val m = RES_HEIGHT_REGEX.find(label) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    /**
     * Deterministic closest-resolution ranker:
     * - `"auto"` (or blank/unparseable target): selects highest available resolution (falling back to first candidate).
     * - Explicit target height (e.g. `"360p"`, `"480p"`, `"720p"`, `"1080p"`):
     *   1. Exact height match (`h == targetH`)
     *   2. Closest resolution `<= targetH` (highest height not exceeding `targetH`)
     *   3. Lowest resolution `> targetH` (e.g. `360p` on `[1080, 720, 480]` picks `480p`, never `1080p`)
     *   4. First candidate if no candidate declares a parseable height.
     */
    fun <T> selectBestQualityCandidate(
        candidates: List<T>,
        preferredQuality: String,
        heightExtractor: (T) -> Int?
    ): T? {
        if (candidates.isEmpty()) return null
        val targetH = preferredQuality.trim().lowercase().removeSuffix("p").toIntOrNull()
        val withHeights = candidates.mapNotNull { c ->
            val h = heightExtractor(c)?.takeIf { it > 0 }
            if (h != null) c to h else null
        }
        if (withHeights.isEmpty()) return candidates.first()
        if (targetH == null || targetH <= 0) {
            return withHeights.maxByOrNull { it.second }?.first ?: candidates.first()
        }
        withHeights.firstOrNull { it.second == targetH }?.let { return it.first }
        val atOrBelow = withHeights.filter { it.second <= targetH }
        if (atOrBelow.isNotEmpty()) {
            return atOrBelow.maxByOrNull { it.second }?.first
        }
        return withHeights.minByOrNull { it.second }?.first
    }
}
