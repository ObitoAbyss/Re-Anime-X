package eu.kanade.tachiyomi.network.interceptor

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

class SpecificHostRateLimitInterceptor(
    private val host: String,
    permits: Int,
    period: Long,
    unit: TimeUnit,
) : Interceptor {
    private val delegate = RateLimitInterceptor(permits, period, unit)

    override fun intercept(chain: Interceptor.Chain): Response {
        return if (chain.request().url.host.equals(host, ignoreCase = true)) {
            delegate.intercept(chain)
        } else {
            chain.proceed(chain.request())
        }
    }
}

fun OkHttpClient.Builder.rateLimitHost(
    url: HttpUrl,
    permits: Int,
    period: Long = 1,
    unit: TimeUnit = TimeUnit.SECONDS,
): OkHttpClient.Builder = addInterceptor(SpecificHostRateLimitInterceptor(url.host, permits, period, unit))

fun OkHttpClient.Builder.rateLimitHost(
    url: String,
    permits: Int,
    period: Long = 1,
    unit: TimeUnit = TimeUnit.SECONDS,
): OkHttpClient.Builder = rateLimitHost(url.toHttpUrl(), permits, period, unit)
