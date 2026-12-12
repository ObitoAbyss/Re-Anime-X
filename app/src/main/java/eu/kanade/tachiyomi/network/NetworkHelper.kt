package eu.kanade.tachiyomi.network

import android.content.Context
import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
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

open class NetworkHelper(
    val context: Context,
    val verboseLogging: Boolean = false
) {
    val cookieJar = AndroidCookieJar()

    open val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(2, TimeUnit.MINUTES)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Deprecated("Use client")
    open val cloudflareClient: OkHttpClient
        get() = client

    open fun defaultUserAgentProvider(): String =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
}
