package com.obitoabyss.reanimex.data

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class DebugLogEntry(
    val timestamp: String,
    val tag: String,
    val message: String,
    val isError: Boolean = false,
    val level: String = if (isError) "ERR" else "INF",
    val thread: String = "",
    val repeatCount: Int = 1,
    val seqId: Long = 0L
)

class DebugLogger(context: Context? = null) {
    private val appContext: Context? = context?.applicationContext
    private val entriesLock = Any()
    private val entries = ArrayDeque<DebugLogEntry>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val logDir: File? = appContext?.let { File(it.filesDir, "logs").apply { mkdirs() } }
    private val logFile: File? = logDir?.let { File(it, LOG_FILE_NAME) }
    private val prevLogFile: File? = logDir?.let { File(it, PREV_LOG_FILE_NAME) }
    private val crashFile: File? = logDir?.let { File(it, CRASH_FILE_NAME) }
    private val legacyLogFile: File? = appContext?.let { File(it.filesDir, LOG_FILE_NAME) }
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ReAnimeX-LogIO").apply { isDaemon = true }
    }

    @Volatile var fullDebugMode: Boolean = false
    @Volatile var diagnosticHeaderProvider: (() -> String)? = null

    val hlsHits = AtomicInteger(0)
    val hlsPlaylists = AtomicInteger(0)
    val hlsPrefetched = AtomicInteger(0)
    private val seqCounter = AtomicLong(0L)
    private val pendingDiskLines = ArrayDeque<String>()
    @Volatile private var flushScheduled = false
    private var currentFileBytes: Long = -1L

    init {
        ioExecutor.execute { loadPersistedLogs() }
    }

    fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                val report = buildString {
                    appendLine("=== Re:anime X Uncaught Crash ($ts) ===")
                    appendLine("Thread: ${thread.name}")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
                    appendLine(redactSecrets(sw.toString()).take(6000))
                }
                crashFile?.writeText(report)
            }
            prev?.uncaughtException(thread, throwable)
        }
    }

    fun verbose(tag: String, message: String) {
        if (!fullDebugMode) return
        logInternal("VRB", tag, message, isError = false)
    }

    fun warn(tag: String, message: String) {
        logInternal("WRN", tag, message, isError = false)
    }

    fun log(tag: String, message: String, isError: Boolean = false) {
        logInternal(if (isError) "ERR" else "INF", tag, message, isError = isError)
    }

    private fun logInternal(level: String, tag: String, message: String, isError: Boolean) {
        // Suppress known harmless third-party web noise unless Full Debug Mode is enabled
        if (!fullDebugMode && tag == "JS" && isHarmlessWebNoise(message)) {
            return
        }
        val ts = synchronized(timeFmt) { timeFmt.format(Date()) }
        val maxLen = if (fullDebugMode) MAX_MSG_LEN_FULL else MAX_MSG_LEN_NORMAL
        val cleanMsg = redactSecrets(message.replace('\r', ' ').replace('\n', ' ')).take(maxLen)
        val threadName = if (fullDebugMode) Thread.currentThread().name.take(24) else ""

        var entryToWrite: DebugLogEntry? = null
        synchronized(entriesLock) {
            // Coalesce consecutive identical messages atomically to prevent ring-buffer flooding
            val last = entries.lastOrNull()
            if (last != null && last.tag == tag && last.level == level && last.message == cleanMsg) {
                entries.removeLast()
                entries.addLast(last.copy(timestamp = ts, repeatCount = last.repeatCount + 1))
                return
            }

            val entry = DebugLogEntry(
                timestamp = ts,
                tag = tag,
                message = cleanMsg,
                isError = isError,
                level = level,
                thread = threadName,
                repeatCount = 1,
                seqId = seqCounter.incrementAndGet()
            )
            entries.addLast(entry)
            val cap = if (fullDebugMode) MAX_ENTRIES_FULL else MAX_ENTRIES_NORMAL
            while (entries.size > cap) {
                entries.removeFirst()
            }
            entryToWrite = entry
        }
        entryToWrite?.let { item -> enqueueDiskWrite(item) }
    }

    fun getEntries(): List<DebugLogEntry> = synchronized(entriesLock) { entries.toList() }

    fun exportText(): String {
        val snapshot = getEntries()
        val sb = StringBuilder()
        sb.appendLine(
            "=== Re:anime X Debug Log (FullDebug=${fullDebugMode}, Entries=${snapshot.size}, " +
                "HLS Playlists=${hlsPlaylists.get()}, Prefetched=${hlsPrefetched.get()}, CacheHits=${hlsHits.get()}) ==="
        )
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        runCatching { diagnosticHeaderProvider?.invoke() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { headerInfo ->
                sb.appendLine(redactSecrets(headerInfo.trim()))
            }

        runCatching {
            val cf = crashFile
            if (cf != null && cf.exists() && cf.length() > 0L) {
                sb.appendLine()
                sb.appendLine(cf.readText().trim())
            }
        }

        sb.appendLine("--- Log Timeline ---")
        if (snapshot.isEmpty()) {
            sb.append("(No logs recorded yet)")
        } else {
            snapshot.forEach { e ->
                val thr = if (e.thread.isNotBlank()) " [${e.thread}]" else ""
                val rep = if (e.repeatCount > 1) " (×${e.repeatCount})" else ""
                sb.appendLine("[${e.timestamp}] [${e.level}/${e.tag}]$thr ${e.message}$rep")
            }
        }
        return sb.toString().trimEnd()
    }

    fun writeExportBundleFile(): File? {
        val baseDir = appContext?.cacheDir ?: return null
        return runCatching {
            val logsDir = File(baseDir, "logs").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val out = File(logsDir, "ReAnimeX_DebugLog_$stamp.txt")
            out.writeText(exportText(), Charsets.UTF_8)
            // Keep only the newest 5 exported log files
            logsDir.listFiles { f -> f.isFile && f.name.startsWith("ReAnimeX_DebugLog_") && f.name.endsWith(".txt") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(5)
                ?.forEach { runCatching { it.delete() } }
            out
        }.getOrNull()
    }

    fun clear() {
        synchronized(entriesLock) { entries.clear() }
        hlsHits.set(0)
        hlsPlaylists.set(0)
        hlsPrefetched.set(0)
        ioExecutor.execute {
            synchronized(pendingDiskLines) { pendingDiskLines.clear() }
            currentFileBytes = 0L
            runCatching { logFile?.writeText("") }
            runCatching { prevLogFile?.delete() }
            runCatching { crashFile?.delete() }
            runCatching { legacyLogFile?.delete() }
        }
    }

    private fun loadPersistedLogs() {
        val f = logFile?.takeIf { it.exists() } ?: legacyLogFile?.takeIf { it.exists() } ?: return
        runCatching {
            val loaded = mutableListOf<DebugLogEntry>()
            val cap = if (fullDebugMode) MAX_ENTRIES_FULL else MAX_ENTRIES_NORMAL
            val tail = ArrayDeque<String>(cap)
            f.bufferedReader(Charsets.UTF_8).useLines { seq ->
                seq.forEach { ln ->
                    if (tail.size >= cap) tail.removeFirst()
                    tail.addLast(ln)
                }
            }
            for (line in tail) {
                val parts = line.split("\t", limit = 5)
                if (parts.size == 5) {
                    val lvl = parts[1].ifBlank { "INF" }
                    loaded.add(
                        DebugLogEntry(
                            timestamp = parts[0],
                            level = lvl,
                            isError = lvl == "ERR",
                            tag = parts[2],
                            thread = parts[3],
                            message = parts[4],
                            seqId = seqCounter.incrementAndGet()
                        )
                    )
                } else if (parts.size == 4) {
                    val isErr = parts[1] == "1"
                    loaded.add(
                        DebugLogEntry(
                            timestamp = parts[0],
                            level = if (isErr) "ERR" else "INF",
                            isError = isErr,
                            tag = parts[2],
                            message = parts[3],
                            seqId = seqCounter.incrementAndGet()
                        )
                    )
                }
            }
            if (loaded.isNotEmpty()) {
                synchronized(entriesLock) {
                    val merged = ArrayDeque<DebugLogEntry>(loaded.size + entries.size)
                    loaded.forEach { merged.addLast(it) }
                    entries.forEach { merged.addLast(it) }
                    while (merged.size > cap) {
                        merged.removeFirst()
                    }
                    entries.clear()
                    merged.forEach { entries.addLast(it) }
                }
            }
        }
    }

    private fun enqueueDiskWrite(e: DebugLogEntry) {
        val line = "${e.timestamp}\t${e.level}\t${e.tag}\t${e.thread}\t${e.message}\n"
        val shouldSchedule = synchronized(pendingDiskLines) {
            pendingDiskLines.addLast(line)
            if (pendingDiskLines.size > 4000) pendingDiskLines.removeFirst()
            if (!flushScheduled) {
                flushScheduled = true
                true
            } else false
        }
        if (shouldSchedule) {
            ioExecutor.execute { flushPendingToDisk() }
        }
    }

    private fun flushPendingToDisk() {
        val f = logFile ?: run {
            synchronized(pendingDiskLines) { flushScheduled = false; pendingDiskLines.clear() }
            return
        }
        val batch = StringBuilder()
        synchronized(pendingDiskLines) {
            while (pendingDiskLines.isNotEmpty()) {
                batch.append(pendingDiskLines.removeFirst())
            }
            flushScheduled = false
        }
        if (batch.isEmpty()) return
        runCatching {
            val payload = batch.toString()
            val bytes = payload.toByteArray(Charsets.UTF_8)
            f.appendBytes(bytes)
            if (currentFileBytes < 0L) currentFileBytes = f.length() else currentFileBytes += bytes.size
            if (currentFileBytes > MAX_FILE_BYTES) {
                prevLogFile?.let { prev ->
                    runCatching { prev.delete() }
                    runCatching { f.renameTo(prev) }
                }
                val cap = if (fullDebugMode) MAX_ENTRIES_FULL else MAX_ENTRIES_NORMAL
                val snapshot = synchronized(entriesLock) { entries.takeLast(cap) }
                val trimmed = snapshot.joinToString("\n") { item ->
                    "${item.timestamp}\t${item.level}\t${item.tag}\t${item.thread}\t${item.message}"
                } + "\n"
                val trimmedBytes = trimmed.toByteArray(Charsets.UTF_8)
                f.writeBytes(trimmedBytes)
                currentFileBytes = trimmedBytes.size.toLong()
            }
        }
    }

    companion object {
        private const val MAX_ENTRIES_NORMAL = 600
        private const val MAX_ENTRIES_FULL = 2000
        private const val MAX_MSG_LEN_NORMAL = 500
        private const val MAX_MSG_LEN_FULL = 1200
        private const val MAX_FILE_BYTES = 1024 * 1024L // 1 MB rotating log
        private const val LOG_FILE_NAME = "reanimex_debug.log"
        private const val PREV_LOG_FILE_NAME = "reanimex_debug.prev.log"
        private const val CRASH_FILE_NAME = "last_crash.log"

        private val SECRET_PARAM_RE = Regex("""([?&](?:token|sig|signature|auth|key|access_token|session)=)[^&\s]+""", RegexOption.IGNORE_CASE)
        private val AUTH_HEADER_RE = Regex("""(Authorization:\s*)([^\r\n,;]+)""", RegexOption.IGNORE_CASE)
        private val COOKIE_HEADER_RE = Regex("""((?:Set-)?Cookie:\s*)([^\r\n]+)""", RegexOption.IGNORE_CASE)
        private val DISCORD_TOKEN_RE = Regex("""\b[MN][A-Za-z\d_-]{23,28}\.[A-Za-z\d_-]{6}\.[A-Za-z\d_-]{27,40}\b""")

        fun redactSecrets(input: String): String {
            var out = SECRET_PARAM_RE.replace(input, "$1***")
            out = AUTH_HEADER_RE.replace(out, "$1[REDACTED]")
            out = COOKIE_HEADER_RE.replace(out, "$1[REDACTED_COOKIE]")
            out = DISCORD_TOKEN_RE.replace(out, "[REDACTED_TOKEN]")
            return out
        }

        private fun isHarmlessWebNoise(msg: String): Boolean {
            return msg.contains("cloudflareinsights.com/beacon.min.js", ignoreCase = true) ||
                msg.contains("Permissions policy violation: accelerometer", ignoreCase = true)
        }
    }
}
