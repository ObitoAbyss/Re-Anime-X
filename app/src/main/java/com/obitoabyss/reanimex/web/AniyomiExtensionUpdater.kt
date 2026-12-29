package com.obitoabyss.reanimex.web

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class RemoteAniyomiExtension(
    val name: String,
    val pkg: String,
    val apk: String,
    val lang: String,
    val code: Long,
    val version: String,
    val apkUrl: String,
    val iconUrl: String
)

object AniyomiExtensionUpdater {
    const val YUZONO_REPO_INDEX_URL = "https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json"
    const val YUZONO_REPO_GITHUB_URL = "https://github.com/yuzono/anime-extensions"

    fun findReAnimeExtension(list: List<RemoteAniyomiExtension>): RemoteAniyomiExtension? {
        return list.firstOrNull {
            it.pkg.contains("reanime", ignoreCase = true) ||
                it.name.contains("reanime", ignoreCase = true) ||
                it.name.contains("re:anime", ignoreCase = true)
        }
    }

    /**
     * Downloads and installs an Aniyomi extension APK directly into the app's private sandbox
     * (`filesDir/extensions/<safePkg>_v<code>.apk`) using versioned filenames and read-only
     * permissions required by Android 14+ (API 34/35) dynamic code loading security policy.
     */
    suspend fun installExtensionToSandbox(
        context: Context,
        remote: RemoteAniyomiExtension,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(remote.apkUrl.startsWith("https://")) { "Extension APK URL must start with https://" }
            val dir = AniyomiExtensionManager.sandboxExtensionsDir(context)
            val safePkg = remote.pkg.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val versionedName = "${safePkg}_v${remote.code}.apk"
            val dest = File(dir, versionedName)
            val tmp = File(dir, "$versionedName.part")
            if (tmp.exists()) {
                runCatching { tmp.setWritable(true); tmp.delete() }
            }
            val conn = (URL(remote.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "ReAnimeX-ExtensionUpdater")
            }
            try {
                if (conn.responseCode !in 200..299) error("Download HTTP ${conn.responseCode}")
                val maxApkBytes = 50L * 1024L * 1024L
                val total = conn.contentLengthLong.coerceAtLeast(1L)
                if (conn.contentLengthLong > maxApkBytes) error("Extension APK exceeds 50 MB limit")
                var readTotal = 0L
                val buf = ByteArray(32 * 1024)
                conn.inputStream.use { inp ->
                    FileOutputStream(tmp).use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = inp.read(buf)
                            if (n <= 0) break
                            readTotal += n
                            if (readTotal > maxApkBytes) error("Extension APK exceeds 50 MB limit")
                            out.write(buf, 0, n)
                            onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            // Verify ZIP/APK header magic (PK) before committing
            val magicOk = tmp.length() > 1024L && tmp.inputStream().use { ins ->
                val h = ByteArray(4)
                ins.read(h) == 4 && h[0] == 0x50.toByte() && h[1] == 0x4B.toByte() && h[2] == 0x03.toByte() && h[3] == 0x04.toByte()
            }
            if (!magicOk) {
                runCatching { tmp.delete() }
                error("Downloaded file is not a valid APK archive")
            }
            val integrity = ExtensionIntegrity.verifyApk(context, tmp, remote.pkg, remote.code)
            if (integrity.isFailure) {
                runCatching { tmp.delete() }
                integrity.getOrThrow()
            }
            if (dest.exists()) {
                runCatching { dest.setWritable(true); dest.delete() }
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                runCatching { tmp.delete() }
            }
            // Required by Android 14+ (API 34/35) for DexClassLoader / PathClassLoader
            dest.setReadOnly()
            // Best-effort cache of extension icon for offline display (HTTPS only + size cap)
            if (remote.iconUrl.startsWith("https://", ignoreCase = true)) {
                runCatching {
                    val iconFile = File(dir, "${safePkg}_icon.png")
                    val iconTmp = File(dir, "${safePkg}_icon.png.tmp")
                    val iconConn = (URL(remote.iconUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8_000
                        readTimeout = 10_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "ReAnimeX-ExtensionUpdater")
                    }
                    try {
                        val maxIconBytes = 2L * 1024L * 1024L
                        if (iconConn.responseCode in 200..299 && iconConn.contentLengthLong <= maxIconBytes) {
                            var iconBytes = 0L
                            val ibuf = ByteArray(8 * 1024)
                            iconConn.inputStream.use { inp ->
                                iconTmp.outputStream().use { out ->
                                    while (true) {
                                        val n = inp.read(ibuf)
                                        if (n <= 0) break
                                        iconBytes += n
                                        if (iconBytes > maxIconBytes) error("Icon exceeds 2 MB limit")
                                        out.write(ibuf, 0, n)
                                    }
                                }
                            }
                            if (!iconTmp.renameTo(iconFile)) {
                                iconTmp.copyTo(iconFile, overwrite = true)
                                runCatching { iconTmp.delete() }
                            }
                        }
                    } finally {
                        iconConn.disconnect()
                        runCatching { if (iconTmp.exists()) iconTmp.delete() }
                    }
                }
            }
            // Best-effort cleanup of older sandboxed versions for the same package
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("${safePkg}_v") && f.name != versionedName) {
                    runCatching { f.setWritable(true); f.delete() }
                }
            }
            dest
        }
    }

    suspend fun fetchRepoIndex(repoIndexUrl: String): Result<List<RemoteAniyomiExtension>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = repoIndexUrl.trim()
            require(cleanUrl.startsWith("https://")) { "Repo URL must start with https://" }
            val base = cleanUrl.substringBeforeLast("/")
            val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "ReAnimeX-ExtensionUpdater")
            }
            val body = try {
                val maxJsonBytes = 2L * 1024L * 1024L
                if (conn.responseCode !in 200..299) error("Repo HTTP ${conn.responseCode}")
                if (conn.contentLengthLong > maxJsonBytes) error("Repo index exceeds 2 MB limit")
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var readTotal = 0L
                conn.inputStream.use { inp ->
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        readTotal += n
                        if (readTotal > maxJsonBytes) error("Repo index exceeds 2 MB limit")
                        out.write(buf, 0, n)
                    }
                }
                out.toString(Charsets.UTF_8.name())
            } finally {
                conn.disconnect()
            }
            val arr = JSONArray(body)
            val list = ArrayList<RemoteAniyomiExtension>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pkg = o.optString("pkg").trim()
                val apk = o.optString("apk").trim()
                if (pkg.isBlank() || apk.isBlank()) continue
                if (pkg.contains("..") || pkg.contains('/') || pkg.contains('\\') ||
                    apk.contains("..") || apk.contains('/') || apk.contains('\\')
                ) continue
                val name = o.optString("name", pkg).removePrefix("Aniyomi: ").trim()
                list.add(
                    RemoteAniyomiExtension(
                        name = name,
                        pkg = pkg,
                        apk = apk,
                        lang = o.optString("lang", "all"),
                        code = o.optLong("code", 0L),
                        version = o.optString("version", "0.0"),
                        apkUrl = "$base/apk/$apk",
                        iconUrl = "$base/icon/$pkg.png"
                    )
                )
            }
            list
        }
    }

    suspend fun downloadExtensionApk(
        context: Context,
        remote: RemoteAniyomiExtension,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(remote.apkUrl.startsWith("https://")) { "Extension APK URL must start with https://" }
            val dir = File(context.cacheDir, "extensions").apply { mkdirs() }
            val safeName = remote.apk.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val dest = File(dir, safeName)
            val tmp = File(dir, "$safeName.part")
            val conn = (URL(remote.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "ReAnimeX-ExtensionUpdater")
            }
            try {
                if (conn.responseCode !in 200..299) error("Download HTTP ${conn.responseCode}")
                val maxApkBytes = 50L * 1024L * 1024L
                val total = conn.contentLengthLong.coerceAtLeast(1L)
                if (conn.contentLengthLong > maxApkBytes) error("Extension APK exceeds 50 MB limit")
                var readTotal = 0L
                val buf = ByteArray(32 * 1024)
                conn.inputStream.use { inp ->
                    FileOutputStream(tmp).use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = inp.read(buf)
                            if (n <= 0) break
                            readTotal += n
                            if (readTotal > maxApkBytes) error("Extension APK exceeds 50 MB limit")
                            out.write(buf, 0, n)
                            onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            val integrity = ExtensionIntegrity.verifyApk(context, tmp, remote.pkg, remote.code)
            if (integrity.isFailure) {
                runCatching { tmp.delete() }
                integrity.getOrThrow()
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            dest
        }
    }

    fun launchInstallPrompt(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
