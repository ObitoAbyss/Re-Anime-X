package com.obitoabyss.reanimex.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class OfflineChromeBitmaps(
    val avatar: Bitmap? = null,
    val avatarFrame: Bitmap? = null,
    val logo: Bitmap? = null
)

/**
 * Disk cache for offline header chrome assets (user avatar, optional avatar frame overlay,
 * and Re:ANIME logo). Refreshes automatically whenever the live URL (including `?t=<ts>`
 * cache-busters) changes or after [REFRESH_INTERVAL_MS] (6 hours) while online.
 */
object OfflineChromeCache {
    private const val DIR_NAME = "offline_chrome"
    private const val MANIFEST_NAME = "manifest.json"
    private const val AVATAR_FILE = "avatar.img"
    private const val FRAME_FILE = "avatar_frame.img"
    private const val LOGO_FILE = "logo.img"
    private const val REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours

    private fun cacheDir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }

    private fun downloadAtomically(url: String, dest: File, referer: String?): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
                val ck = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                if (!ck.isNullOrBlank()) setRequestProperty("Cookie", ck)
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching false
                conn.inputStream.use { inp ->
                    tmp.outputStream().use { out -> inp.copyTo(out) }
                }
            } finally {
                conn.disconnect()
            }
            if (!tmp.exists() || tmp.length() < 64L) {
                runCatching { tmp.delete() }
                return@runCatching false
            }
            // Verify the downloaded bytes decode as a valid image before replacing cache
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.absolutePath, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) {
                runCatching { tmp.delete() }
                return@runCatching false
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                runCatching { tmp.delete() }
            }
            true
        }.getOrDefault(false)
    }

    suspend fun syncFromUrls(
        context: Context,
        avatarUrl: String,
        frameUrl: String,
        logoUrl: String,
        referer: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val dir = cacheDir(context)
        val manifestFile = File(dir, MANIFEST_NAME)
        val prev = runCatching {
            if (manifestFile.exists()) JSONObject(manifestFile.readText(Charsets.UTF_8)) else JSONObject()
        }.getOrDefault(JSONObject())

        val now = System.currentTimeMillis()
        val prevAvatarUrl = prev.optString("avatarUrl", "")
        val prevAvatarAt = prev.optLong("avatarUpdatedAt", 0L)
        val prevFrameUrl = prev.optString("frameUrl", "")
        val prevFrameAt = prev.optLong("frameUpdatedAt", 0L)
        val prevLogoUrl = prev.optString("logoUrl", "")
        val prevLogoAt = prev.optLong("logoUpdatedAt", 0L)

        val avatarFile = File(dir, AVATAR_FILE)
        val frameFile = File(dir, FRAME_FILE)
        val logoFile = File(dir, LOGO_FILE)

        var updated = false
        val cleanAvatar = avatarUrl.trim()
        val cleanFrame = frameUrl.trim()
        val cleanLogo = logoUrl.trim()

        if (cleanAvatar.startsWith("http", ignoreCase = true)) {
            val stale = !avatarFile.exists() || avatarFile.length() < 64L ||
                cleanAvatar != prevAvatarUrl || (now - prevAvatarAt) > REFRESH_INTERVAL_MS
            if (stale && downloadAtomically(cleanAvatar, avatarFile, referer)) {
                prev.put("avatarUrl", cleanAvatar)
                prev.put("avatarUpdatedAt", now)
                updated = true
            }
        }

        if (cleanFrame.startsWith("http", ignoreCase = true)) {
            val stale = !frameFile.exists() || frameFile.length() < 64L ||
                cleanFrame != prevFrameUrl || (now - prevFrameAt) > REFRESH_INTERVAL_MS
            if (stale && downloadAtomically(cleanFrame, frameFile, referer)) {
                prev.put("frameUrl", cleanFrame)
                prev.put("frameUpdatedAt", now)
                updated = true
            }
        } else if (cleanAvatar.startsWith("http", ignoreCase = true) && prevFrameUrl.isNotBlank()) {
            // User removed their avatar frame while online -> clear cached frame
            runCatching { frameFile.delete() }
            prev.put("frameUrl", "")
            prev.put("frameUpdatedAt", now)
            updated = true
        }

        if (cleanLogo.startsWith("http", ignoreCase = true)) {
            val stale = !logoFile.exists() || logoFile.length() < 64L ||
                cleanLogo != prevLogoUrl || (now - prevLogoAt) > (24L * 60L * 60L * 1000L)
            if (stale && downloadAtomically(cleanLogo, logoFile, referer)) {
                prev.put("logoUrl", cleanLogo)
                prev.put("logoUpdatedAt", now)
                updated = true
            }
        }

        if (updated) {
            runCatching { manifestFile.writeText(prev.toString(), Charsets.UTF_8) }
        }
        updated
    }

    suspend fun clearAvatar(context: Context): Unit = withContext(Dispatchers.IO) {
        val dir = cacheDir(context)
        runCatching { File(dir, AVATAR_FILE).delete() }
        runCatching { File(dir, FRAME_FILE).delete() }
        val manifestFile = File(dir, MANIFEST_NAME)
        runCatching {
            val prev = if (manifestFile.exists()) JSONObject(manifestFile.readText(Charsets.UTF_8)) else JSONObject()
            prev.put("avatarUrl", "")
            prev.put("avatarUpdatedAt", 0L)
            prev.put("frameUrl", "")
            prev.put("frameUpdatedAt", 0L)
            manifestFile.writeText(prev.toString(), Charsets.UTF_8)
        }
    }

    private val bitmapCache = LruCache<String, Bitmap>(12)

    suspend fun loadCachedBitmaps(context: Context): OfflineChromeBitmaps = withContext(Dispatchers.IO) {
        val dir = cacheDir(context)
        fun decode(name: String): Bitmap? {
            val f = File(dir, name)
            if (!f.exists() || f.length() < 64L) return null
            val cacheKey = "${f.absolutePath}:${f.lastModified()}:${f.length()}"
            bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return it }
            val bmp = runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            if (bmp != null) bitmapCache.put(cacheKey, bmp)
            return bmp
        }
        OfflineChromeBitmaps(
            avatar = decode(AVATAR_FILE),
            avatarFrame = decode(FRAME_FILE),
            logo = decode(LOGO_FILE)
        )
    }
}
