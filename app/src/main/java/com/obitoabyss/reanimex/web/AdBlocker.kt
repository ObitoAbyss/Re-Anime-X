package com.obitoabyss.reanimex.web

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import com.obitoabyss.reanimex.data.SitePrefs
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors

class AdBlocker(context: Context) {
    @Volatile
    private var blockedHosts: Set<String> = emptySet()
    @Volatile
    private var cachedRawActiveDomain: String = ""
    @Volatile
    private var cachedNormalizedActiveDomain: String = ""

    init {
        val appCtx = context.applicationContext
        LOADER_EXECUTOR.execute {
            val loaded = HashSet<String>(2048)
            runCatching {
                appCtx.assets.open("adblock/hosts.txt").bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val line = raw.trim().lowercase()
                        if (line.isEmpty() || line.startsWith("#")) return@forEach
                        val parts = WHITESPACE_REGEX.split(line)
                        val host = if (parts.size >= 2) parts[1] else parts[0]
                        if (host.isNotBlank() && host != "localhost" && host != "0.0.0.0" && host != "127.0.0.1") {
                            loaded.add(host)
                        }
                    }
                }
            }
            blockedHosts = loaded
        }
    }

    fun isBlocked(
        uri: Uri,
        activeDomain: String,
        isMainFrame: Boolean,
        acceptHeader: String?
    ): Boolean {
        val hosts = blockedHosts
        if (hosts.isEmpty()) return false
        val host = uri.host?.lowercase() ?: return false
        val normalizedActive = if (activeDomain == cachedRawActiveDomain && cachedNormalizedActiveDomain.isNotEmpty()) {
            cachedNormalizedActiveDomain
        } else {
            val extracted = SitePrefs.extractHost(activeDomain)
            cachedRawActiveDomain = activeDomain
            cachedNormalizedActiveDomain = extracted
            extracted
        }

        if (host == normalizedActive || host.endsWith(".$normalizedActive")) return false
        if (ALWAYS_ALLOWED_EXACT.contains(host)) return false
        if (ALWAYS_ALLOWED_SUFFIXES.any { host == it || host.endsWith(".$it") }) return false

        // #12: Only exempt video/audio streams by Accept header; image/* is no longer blanket-exempted
        // so ad banners & tracking pixels on blockedHosts get blocked while allowlisted media CDNs stay intact.
        if (!isMainFrame && acceptHeader != null) {
            val acc = acceptHeader.lowercase()
            if (acc.startsWith("video/") || acc.startsWith("audio/")) {
                return false
            }
        }

        var current = host
        while (current.contains(".")) {
            if (hosts.contains(current)) return true
            current = current.substringAfter(".")
        }

        // Strict third-party ad-script / popunder / VAST URL-path rules (never applied to main frame or allowlisted hosts)
        if (!isMainFrame) {
            val fullPath = (uri.encodedPath ?: "").lowercase()
            if (fullPath.isNotEmpty() && BLOCKED_PATH_TOKENS.any { fullPath.contains(it) }) {
                return true
            }
        }
        return false
    }

    fun emptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            mapOf(
                "Cache-Control" to "no-store",
                "Access-Control-Allow-Origin" to "*"
            ),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val LOADER_EXECUTOR = Executors.newSingleThreadExecutor { r ->
            Thread(r, "ReAnimeX-AdBlockInit").apply { isDaemon = true }
        }

        private val ALWAYS_ALLOWED_EXACT = setOf(
            "challenges.cloudflare.com",
            "fonts.googleapis.com",
            "fonts.gstatic.com",
            "graphql.anilist.co",
            "api.openai.com",
            "generativelanguage.googleapis.com",
            "api.groq.com",
            "openrouter.ai",
            "api.mistral.ai",
            "cdn.jsdelivr.net",
            "cdnjs.cloudflare.com",
            "s4.anilist.co",
            "img.anili.st",
            "cdn.myanimelist.net",
            "image.tmdb.org",
            "wsrv.nl"
        )

        private val BLOCKED_PATH_TOKENS = listOf(
            "/popunder",
            "/popads",
            "/popcash",
            "/vast.xml",
            "/ima3.js",
            "/pagead/",
            "/adsbygoogle",
            "/gpt/pubads",
            "/prebid",
            "/adserver/",
            "/exoclick",
            "/adsterra",
            "/propellerads",
            "/monetag",
            "/hilltopads",
            "/clickadu",
            "/admaven",
            "/banner-ad",
            "/inpagepush"
        )

        private val ALWAYS_ALLOWED_SUFFIXES = setOf(
            "reanime.cz",
            "reanime.to",
            "reanime.wtf",
            "cloudflare.com",
            "anilist.co",
            "flixcloud.cc",
            "kitsu.app",
            "tmdb.org"
        )
    }
}
