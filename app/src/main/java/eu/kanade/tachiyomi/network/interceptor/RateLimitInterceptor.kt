package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

class RateLimitInterceptor(
    private val permits: Int,
    period: Long,
    unit: TimeUnit,
) : Interceptor {
    private val periodMs = unit.toMillis(period).coerceAtLeast(1L)
    private val timestamps = ArrayDeque<Long>()

    override fun intercept(chain: Interceptor.Chain): Response {
        synchronized(timestamps) {
            val now = System.currentTimeMillis()
            while (timestamps.isNotEmpty() && now - timestamps.first() >= periodMs) {
                timestamps.removeFirst()
            }
            if (timestamps.size >= permits) {
                val waitMs = periodMs - (now - timestamps.first())
                if (waitMs > 0L) {
                    runCatching { Thread.sleep(waitMs) }
                }
                timestamps.removeFirst()
            }
            timestamps.addLast(System.currentTimeMillis())
        }
        return chain.proceed(chain.request())
    }
}

fun OkHttpClient.Builder.rateLimit(
    permits: Int,
    period: Long = 1,
    unit: TimeUnit = TimeUnit.SECONDS,
): OkHttpClient.Builder = addInterceptor(RateLimitInterceptor(permits, period, unit))
