package com.obitoabyss.reanimex.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.obitoabyss.reanimex.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkName: String,
    val assetApiUrl: String,
    val browserDownloadUrl: String,
    val sizeBytes: Long,
    val isNewer: Boolean,
    val expectedSha256: String = "",
    val checksumApiUrl: String = "",
    val checksumBrowserUrl: String = "",
    val isPreRelease: Boolean = false
)

object AppUpdater {
    private fun activeUpdateRepo(): String {
        return if (BuildConfig.IS_NIGHTLY) {
            BuildConfig.NIGHTLY_REPO.trim().ifBlank { "ObitoAbyss/Re-Anime-X-Nightly" }
        } else {
            BuildConfig.STABLE_REPO.trim().ifBlank { BuildConfig.GITHUB_REPO.trim().ifBlank { "ObitoAbyss/Re-Anime-X" } }
        }
    }

    private fun releaseApiUrl(includePreReleases: Boolean): String {
        val suffix = if (includePreReleases) "releases?per_page=10" else "releases/latest"
        if (!BuildConfig.IS_NIGHTLY) {
            val repoId = BuildConfig.GITHUB_REPO_ID.trim()
            if (repoId.isNotEmpty() && repoId.all { it.isDigit() }) {
                return "https://api.github.com/repositories/$repoId/$suffix"
            }
        }
        val repo = activeUpdateRepo()
        return "https://api.github.com/repos/$repo/$suffix"
    }

    private data class ApkAssetCandidate(
        val name: String,
        val apiUrl: String,
        val browserUrl: String,
        val sizeBytes: Long,
        val sha256Digest: String
    )

    private fun extractSha256Digest(rawDigest: String): String {
        val clean = rawDigest.trim().lowercase()
        val hex = if (clean.startsWith("sha256:")) clean.removePrefix("sha256:").trim() else clean
        return if (hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }) hex else ""
    }

    private fun selectBestApkAsset(candidates: List<ApkAssetCandidate>): ApkAssetCandidate? {
        if (candidates.isEmpty()) return null
        val supportedAbis = Build.SUPPORTED_ABIS.map { it.lowercase() }
        for (abi in supportedAbis) {
            val exact = candidates.firstOrNull { c ->
                val lower = c.name.lowercase()
                lower.contains("-$abi.") || lower.contains("_$abi.") || lower.contains(abi)
            }
            if (exact != null) return exact
        }
        val universal = candidates.firstOrNull { it.name.lowercase().contains("universal") }
        return universal ?: candidates.first()
    }

    private fun parseReleaseObject(obj: JSONObject): AppReleaseInfo? {
        if (obj.optBoolean("draft", false)) return null
        val tag = obj.optString("tag_name", "").trim()
        if (tag.isBlank()) return null
        val version = tag.removePrefix("v").removePrefix("V")
        val body = obj.optString("body", "").trim()
        val isPre = obj.optBoolean("prerelease", false) || version.contains('-')
        val assets: JSONArray? = obj.optJSONArray("assets")

        val apkCandidates = mutableListOf<ApkAssetCandidate>()
        var checksumApiUrl = ""
        var checksumBrowserUrl = ""

        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                val apiUrl = a.optString("url", "")
                val browserUrl = a.optString("browser_download_url", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkCandidates.add(
                        ApkAssetCandidate(
                            name = name,
                            apiUrl = apiUrl,
                            browserUrl = browserUrl,
                            sizeBytes = a.optLong("size", 0L),
                            sha256Digest = extractSha256Digest(a.optString("digest", ""))
                        )
                    )
                } else if (name.equals("SHA256SUMS.txt", ignoreCase = true)) {
                    checksumApiUrl = apiUrl
                    checksumBrowserUrl = browserUrl
                }
            }
        }

        val chosen = selectBestApkAsset(apkCandidates)
        if (chosen == null || (chosen.apiUrl.isBlank() && chosen.browserUrl.isBlank())) return null
        return AppReleaseInfo(
            tagName = tag,
            versionName = version,
            releaseNotes = body.ifBlank { "No release notes provided." },
            apkName = chosen.name,
            assetApiUrl = chosen.apiUrl,
            browserDownloadUrl = chosen.browserUrl,
            sizeBytes = chosen.sizeBytes,
            isNewer = isRemoteNewer(version, BuildConfig.VERSION_NAME),
            expectedSha256 = chosen.sha256Digest,
            checksumApiUrl = checksumApiUrl,
            checksumBrowserUrl = checksumBrowserUrl,
            isPreRelease = isPre
        )
    }

    fun checkLatestRelease(token: String?, includePreReleases: Boolean = false): Result<AppReleaseInfo> {
        return runCatching {
            val cleanToken = token?.trim().orEmpty()
            val conn = (URL(releaseApiUrl(includePreReleases)).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "ReAnimeX-Android/${BuildConfig.VERSION_NAME}")
                if (cleanToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $cleanToken")
                }
            }
            try {
                val code = conn.responseCode
                if (code == 404 && cleanToken.isBlank()) {
                    error("No published release found yet (or repo is private).")
                }
                if (code == 401 || code == 403) {
                    error("GitHub token rejected (HTTP $code). Verify Contents: Read-only scope.")
                }
                require(code in 200..299) { "GitHub API returned HTTP $code" }
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (!includePreReleases) {
                    val obj = JSONObject(raw)
                    val tag = obj.optString("tag_name", "").trim()
                    parseReleaseObject(obj)
                        ?: error("Latest release ($tag) has no compatible APK attached yet.")
                } else {
                    val arr = JSONArray(raw)
                    var best: AppReleaseInfo? = null
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val parsed = parseReleaseObject(obj) ?: continue
                        if (best == null || isRemoteNewer(parsed.versionName, best.versionName)) {
                            best = parsed
                        }
                    }
                    best ?: error("No compatible release with an APK found yet.")
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * Opens a GitHub release asset connection, handling GitHub Asset API 302 redirects
     * manually so the Authorization header is never forwarded to S3.
     */
    private fun openAssetConnection(
        apiUrl: String,
        browserUrl: String,
        cleanToken: String,
        readTimeoutMs: Int = 30_000
    ): HttpURLConnection {
        val useAssetApi = cleanToken.isNotBlank() && apiUrl.isNotBlank()
        var downloadUrl = if (useAssetApi) apiUrl else browserUrl
        require(downloadUrl.startsWith("https://")) { "Invalid download URL" }
        var sendAuth = useAssetApi
        for (hop in 0..4) {
            val probe = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "ReAnimeX-Android/${BuildConfig.VERSION_NAME}")
                if (sendAuth) {
                    setRequestProperty("Authorization", "Bearer $cleanToken")
                    setRequestProperty("Accept", "application/octet-stream")
                }
            }
            val code = probe.responseCode
            if (code in 300..399) {
                val loc = probe.getHeaderField("Location").orEmpty()
                probe.disconnect()
                require(loc.startsWith("https://")) { "Invalid redirect location" }
                downloadUrl = loc
                sendAuth = false
                continue
            }
            return probe
        }
        error("Too many redirects while downloading release asset")
    }

    private fun resolveFallbackSha256(release: AppReleaseInfo, cleanToken: String): String {
        if (release.expectedSha256.isNotBlank()) return release.expectedSha256
        if (release.checksumApiUrl.isBlank() && release.checksumBrowserUrl.isBlank()) return ""
        return runCatching {
            val conn = openAssetConnection(
                apiUrl = release.checksumApiUrl,
                browserUrl = release.checksumBrowserUrl,
                cleanToken = cleanToken,
                readTimeoutMs = 10_000
            )
            try {
                if (conn.responseCode !in 200..299) return@runCatching ""
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                for (rawLine in text.lineSequence()) {
                    val line = rawLine.trim()
                    if (line.isBlank()) continue
                    val parts = line.split(Regex("""\s+"""), limit = 2)
                    if (parts.size == 2) {
                        val hash = extractSha256Digest(parts[0])
                        val fileName = parts[1].trim().removePrefix("*").substringAfterLast('/')
                        if (hash.isNotBlank() && fileName.equals(release.apkName, ignoreCase = true)) {
                            return@runCatching hash
                        }
                    }
                }
                ""
            } finally {
                conn.disconnect()
            }
        }.getOrDefault("")
    }

    fun downloadApk(
        context: Context,
        release: AppReleaseInfo,
        token: String?,
        onProgress: (Float) -> Unit
    ): Result<File> {
        return runCatching {
            val cleanToken = token?.trim().orEmpty()
            val expectedSha = resolveFallbackSha256(release, cleanToken)
            val probe = openAssetConnection(
                apiUrl = release.assetApiUrl,
                browserUrl = release.browserDownloadUrl,
                cleanToken = cleanToken,
                readTimeoutMs = 30_000
            )
            try {
                val code = probe.responseCode
                require(code in 200..299) { "APK download failed (HTTP $code)" }
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val target = File(dir, "reanimex-update.apk")
                val tmp = File(dir, "reanimex-update.apk.tmp")
                val expected = probe.contentLengthLong.takeIf { it > 0L } ?: release.sizeBytes
                val md = MessageDigest.getInstance("SHA-256")
                var copied = 0L
                var lastEmitMs = 0L
                var lastEmitPct = -1
                val buf = ByteArray(32 * 1024)
                probe.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            md.update(buf, 0, n)
                            copied += n
                            if (expected > 0L) {
                                val frac = (copied.toFloat() / expected.toFloat()).coerceIn(0f, 1f)
                                val pct = (frac * 100f).toInt()
                                val nowMs = System.currentTimeMillis()
                                if (pct != lastEmitPct || (nowMs - lastEmitMs) >= 100L) {
                                    lastEmitPct = pct
                                    lastEmitMs = nowMs
                                    onProgress(frac)
                                }
                            }
                        }
                    }
                }
                if (expectedSha.isNotBlank()) {
                    val actualSha = md.digest().joinToString("") { "%02x".format(it) }
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        tmp.delete()
                        error("APK checksum verification failed (file may be corrupted). Please retry.")
                    }
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                onProgress(1f)
                target
            } finally {
                probe.disconnect()
            }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            return false
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun parseSemVer(raw: String): Pair<List<Int>, List<String>> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val dashIdx = cleaned.indexOf('-')
        val corePart = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
        val prePart = if (dashIdx >= 0) cleaned.substring(dashIdx + 1) else ""
        val core = corePart.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pre = if (prePart.isBlank()) emptyList() else prePart.split(".").filter { it.isNotBlank() }
        return core to pre
    }

    fun isRemoteNewer(remote: String, local: String): Boolean {
        val (rCore, rPre) = parseSemVer(remote)
        val (lCore, lPre) = parseSemVer(local)
        val maxCore = maxOf(rCore.size, lCore.size)
        for (i in 0 until maxCore) {
            val rv = rCore.getOrElse(i) { 0 }
            val lv = lCore.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        // Same numeric core: Stable (no pre-release) > any pre-release (e.g. 1.1.0 > 1.1.0-beta.2)
        if (rPre.isEmpty() && lPre.isEmpty()) return false
        if (rPre.isEmpty() && lPre.isNotEmpty()) return true
        if (rPre.isNotEmpty() && lPre.isEmpty()) return false
        val maxPre = maxOf(rPre.size, lPre.size)
        for (i in 0 until maxPre) {
            if (i >= rPre.size) return false
            if (i >= lPre.size) return true
            val rp = rPre[i]
            val lp = lPre[i]
            if (rp.equals(lp, ignoreCase = true)) continue
            val rNum = rp.toIntOrNull()
            val lNum = lp.toIntOrNull()
            if (rNum != null && lNum != null) return rNum > lNum
            if (rNum != null) return false
            if (lNum != null) return true
            return rp.lowercase() > lp.lowercase()
        }
        return false
    }
}
