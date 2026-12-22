package eu.kanade.tachiyomi.network

import android.content.Context
import android.webkit.CookieManager
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class AndroidCookieJar : CookieJar {
    private val manager: CookieManager? = runCatching { CookieManager.getInstance() }.getOrNull()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val m = manager ?: return
        val urlStr = url.toString()
        cookies.forEach { runCatching { m.setCookie(urlStr, it.toString()) } }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val m = manager ?: return emptyList()
        val raw = runCatching { m.getCookie(url.toString()) }.getOrNull() ?: return emptyList()
        return raw.split(";").mapNotNull { Cookie.parse(url, it.trim()) }
    }
}

private class CachingDns(
    private val ttlMs: Long = 60_000L,
    private val staleFallbackMs: Long = 300_000L
) : Dns {
    private data class Entry(val addresses: List<InetAddress>, val cachedAtMs: Long)
    private val cache = ConcurrentHashMap<String, Entry>()

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val cached = cache[hostname]
        if (cached != null && (now - cached.cachedAtMs) < ttlMs) {
            return cached.addresses
        }
        return try {
            val fresh = Dns.SYSTEM.lookup(hostname)
            if (fresh.isNotEmpty()) {
                cache[hostname] = Entry(fresh, now)
            }
            fresh
        } catch (e: UnknownHostException) {
            if (cached != null && (now - cached.cachedAtMs) < staleFallbackMs) {
                cached.addresses
            } else {
                throw e
            }
        }
    }
}

open class NetworkHelper(
    val context: Context,
    val verboseLogging: Boolean = false
) {
    val cookieJar = AndroidCookieJar()

    open val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .dns(CachingDns())
        .dispatcher(Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 32
        })
        .connectionPool(ConnectionPool(32, 5, TimeUnit.MINUTES))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Deprecated("Use client")
    open val cloudflareClient: OkHttpClient
        get() = client

    open fun defaultUserAgentProvider(): String =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
}
