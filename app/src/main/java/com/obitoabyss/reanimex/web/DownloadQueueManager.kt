package com.obitoabyss.reanimex.web

import android.content.Context
import com.obitoabyss.reanimex.data.DebugLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class DownloadStatus {
    NOT_DOWNLOADED,
    QUEUED,
    DOWNLOADING,
    PAUSED,
    PACKING_MKV,
    COMPLETED,
    FAILED
}

data class DownloadProgressState(
    val episodeKey: String,
    val slug: String = "",
    val title: String = "",
    val ep: String = "1",
    val lang: String = "sub",
    val server: String = "HD-1",
    val watchUrl: String = "",
    val posterUrl: String = "",
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val fetchedSegments: Int = 0,
    val totalSegments: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val errorMessage: String? = null,
    val stageLabel: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class QueuedDownloadItem(
    val episodeKey: String,
    val slug: String,
    val title: String,
    val ep: String,
    val lang: String,
    val server: String,
    val watchUrl: String,
    val posterUrl: String = "",
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val enqueuedAtMs: Long = System.currentTimeMillis(),
    val errorMessage: String? = null,
    val seasonHint: String? = null,
    val downloadAllAudioOverride: Boolean? = null,
    val defaultAudioLangOverride: String? = null,
    val qualityOverride: String? = null,
    val downloadMethodOverride: String? = null,
    val downloadSubsModeOverride: String? = null
)

/**
 * Persistent, reactive Download Queue Manager (Aniyomi-inspired).
 * Stores queued/paused/failed episodes in `download_queue.json` so the queue survives app kills
 * and exposes live StateFlows for the Downloads UI and DownloadForegroundService.
 */
class DownloadQueueManager(
    context: Context,
    private val logger: DebugLogger
) {
    private val queueFile = File(context.filesDir, "download_queue.json")
    private val lock = Any()
    private val items = mutableListOf<QueuedDownloadItem>()

    private val _queueState = MutableStateFlow<List<QueuedDownloadItem>>(emptyList())
    val queueState: StateFlow<List<QueuedDownloadItem>> = _queueState.asStateFlow()

    private val _isQueuePaused = MutableStateFlow(false)
    val isQueuePaused: StateFlow<Boolean> = _isQueuePaused.asStateFlow()

    @Volatile
    var maxConcurrentDownloads: Int = 1

    init {
        loadFromDisk()
    }

    fun enqueue(item: QueuedDownloadItem): Boolean {
        val cleanKey = item.episodeKey.trim()
        if (cleanKey.isBlank()) return false
        synchronized(lock) {
            val idx = items.indexOfFirst { it.episodeKey == cleanKey }
            if (idx >= 0) {
                val existing = items[idx]
                if (existing.status == DownloadStatus.DOWNLOADING || existing.status == DownloadStatus.PACKING_MKV) {
                    return false
                }
                items[idx] = existing.copy(
                    title = item.title.ifBlank { existing.title },
                    watchUrl = item.watchUrl.ifBlank { existing.watchUrl },
                    posterUrl = item.posterUrl.ifBlank { existing.posterUrl },
                    status = DownloadStatus.QUEUED,
                    errorMessage = null,
                    seasonHint = item.seasonHint ?: existing.seasonHint,
                    downloadAllAudioOverride = item.downloadAllAudioOverride ?: existing.downloadAllAudioOverride,
                    defaultAudioLangOverride = item.defaultAudioLangOverride ?: existing.defaultAudioLangOverride,
                    qualityOverride = item.qualityOverride ?: existing.qualityOverride,
                    downloadMethodOverride = item.downloadMethodOverride ?: existing.downloadMethodOverride,
                    downloadSubsModeOverride = item.downloadSubsModeOverride ?: existing.downloadSubsModeOverride
                )
            } else {
                items.add(item.copy(episodeKey = cleanKey, status = DownloadStatus.QUEUED))
            }
            publishAndSaveLocked()
            return true
        }
    }

    fun enqueueAll(newItems: List<QueuedDownloadItem>) {
        if (newItems.isEmpty()) return
        synchronized(lock) {
            newItems.forEach { item ->
                val cleanKey = item.episodeKey.trim()
                if (cleanKey.isBlank()) return@forEach
                val idx = items.indexOfFirst { it.episodeKey == cleanKey }
                if (idx >= 0) {
                    val existing = items[idx]
                    if (existing.status != DownloadStatus.DOWNLOADING && existing.status != DownloadStatus.PACKING_MKV) {
                        items[idx] = existing.copy(
                            status = DownloadStatus.QUEUED,
                            errorMessage = null,
                            seasonHint = item.seasonHint ?: existing.seasonHint,
                            downloadAllAudioOverride = item.downloadAllAudioOverride ?: existing.downloadAllAudioOverride,
                            defaultAudioLangOverride = item.defaultAudioLangOverride ?: existing.defaultAudioLangOverride,
                            qualityOverride = item.qualityOverride ?: existing.qualityOverride,
                            downloadMethodOverride = item.downloadMethodOverride ?: existing.downloadMethodOverride,
                            downloadSubsModeOverride = item.downloadSubsModeOverride ?: existing.downloadSubsModeOverride
                        )
                    }
                } else {
                    items.add(item.copy(episodeKey = cleanKey, status = DownloadStatus.QUEUED))
                }
            }
            publishAndSaveLocked()
        }
    }

    fun nextPendingItem(): QueuedDownloadItem? {
        synchronized(lock) {
            if (_isQueuePaused.value) return null
            val activeCount = items.count {
                it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PACKING_MKV
            }
            if (activeCount >= maxConcurrentDownloads.coerceAtLeast(1)) return null
            return items.firstOrNull { it.status == DownloadStatus.QUEUED }
        }
    }

    fun markStatus(episodeKey: String, status: DownloadStatus, errorMessage: String? = null) {
        val cleanKey = episodeKey.trim()
        synchronized(lock) {
            val idx = items.indexOfFirst { it.episodeKey == cleanKey }
            if (idx < 0) return
            if (status == DownloadStatus.COMPLETED) {
                items.removeAt(idx)
            } else {
                items[idx] = items[idx].copy(
                    status = status,
                    errorMessage = if (status == DownloadStatus.FAILED) errorMessage else null
                )
            }
            publishAndSaveLocked()
        }
    }

    fun pauseEpisode(episodeKey: String) {
        markStatus(episodeKey, DownloadStatus.PAUSED)
    }

    fun resumeEpisode(episodeKey: String) {
        synchronized(lock) {
            _isQueuePaused.value = false
            val idx = items.indexOfFirst { it.episodeKey == episodeKey.trim() }
            if (idx >= 0) {
                val cur = items[idx].status
                if (cur != DownloadStatus.DOWNLOADING && cur != DownloadStatus.PACKING_MKV) {
                    items[idx] = items[idx].copy(status = DownloadStatus.QUEUED, errorMessage = null)
                    publishAndSaveLocked()
                }
            }
        }
    }

    fun pauseAll() {
        synchronized(lock) {
            _isQueuePaused.value = true
            for (i in items.indices) {
                val st = items[i].status
                if (st == DownloadStatus.DOWNLOADING || st == DownloadStatus.QUEUED || st == DownloadStatus.PACKING_MKV) {
                    items[i] = items[i].copy(status = DownloadStatus.PAUSED)
                }
            }
            publishAndSaveLocked()
        }
    }

    fun resumeAll() {
        synchronized(lock) {
            _isQueuePaused.value = false
            for (i in items.indices) {
                if (items[i].status == DownloadStatus.PAUSED) {
                    items[i] = items[i].copy(status = DownloadStatus.QUEUED)
                }
            }
            publishAndSaveLocked()
        }
    }

    fun cancelEpisode(episodeKey: String) {
        val cleanKey = episodeKey.trim()
        synchronized(lock) {
            val removed = items.removeAll { it.episodeKey == cleanKey }
            if (removed) publishAndSaveLocked()
        }
    }

    fun moveToTop(episodeKey: String) {
        val cleanKey = episodeKey.trim()
        synchronized(lock) {
            val idx = items.indexOfFirst { it.episodeKey == cleanKey }
            if (idx <= 0) return
            val item = items.removeAt(idx)
            val firstNonActive = items.indexOfFirst {
                it.status != DownloadStatus.DOWNLOADING && it.status != DownloadStatus.PACKING_MKV
            }.let { if (it < 0) items.size else it }
            items.add(firstNonActive, item)
            publishAndSaveLocked()
        }
    }

    fun reorder(fromIndex: Int, toIndex: Int) {
        synchronized(lock) {
            if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return
            val firstNonActive = items.indexOfFirst {
                it.status != DownloadStatus.DOWNLOADING && it.status != DownloadStatus.PACKING_MKV
            }.let { if (it < 0) items.size else it }
            if (fromIndex < firstNonActive) return
            val clampedTo = toIndex.coerceAtLeast(firstNonActive).coerceAtMost(items.lastIndex)
            if (fromIndex == clampedTo) return
            val item = items.removeAt(fromIndex)
            items.add(clampedTo, item)
            publishAndSaveLocked()
        }
    }

    /**
     * Commits a drag-reordered key sequence in one atomic pass (zero mid-drag disk writes).
     * Active DOWNLOADING/PACKING_MKV episodes remain pinned at the top, and any newly enqueued
     * items added mid-drag are preserved cleanly at the end.
     */
    fun reorderByKeys(orderedKeys: List<String>) {
        if (orderedKeys.isEmpty()) return
        synchronized(lock) {
            val active = items.filter {
                it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PACKING_MKV
            }
            val restByKey = LinkedHashMap<String, QueuedDownloadItem>()
            items.forEach { q ->
                if (q.status != DownloadStatus.DOWNLOADING && q.status != DownloadStatus.PACKING_MKV) {
                    restByKey[q.episodeKey] = q
                }
            }
            val reorderedRest = ArrayList<QueuedDownloadItem>(restByKey.size)
            for (k in orderedKeys) {
                restByKey.remove(k)?.let { reorderedRest.add(it) }
            }
            restByKey.values.forEach { reorderedRest.add(it) }
            val next = active + reorderedRest
            if (next.map { it.episodeKey } == items.map { it.episodeKey }) return
            items.clear()
            items.addAll(next)
            publishAndSaveLocked()
        }
    }

    fun retryFailed(episodeKey: String? = null) {
        synchronized(lock) {
            var changed = false
            for (i in items.indices) {
                val it = items[i]
                if (it.status == DownloadStatus.FAILED && (episodeKey == null || it.episodeKey == episodeKey.trim())) {
                    items[i] = it.copy(status = DownloadStatus.QUEUED, errorMessage = null)
                    changed = true
                }
            }
            if (changed) {
                _isQueuePaused.value = false
                publishAndSaveLocked()
            }
        }
    }

    fun clearQueue() {
        synchronized(lock) {
            items.clear()
            _isQueuePaused.value = false
            publishAndSaveLocked()
        }
    }

    fun hasActiveOrQueued(): Boolean {
        synchronized(lock) {
            return items.any {
                it.status == DownloadStatus.QUEUED ||
                    it.status == DownloadStatus.DOWNLOADING ||
                    it.status == DownloadStatus.PACKING_MKV
            }
        }
    }

    fun getItem(episodeKey: String): QueuedDownloadItem? {
        synchronized(lock) {
            return items.firstOrNull { it.episodeKey == episodeKey.trim() }
        }
    }

    private fun publishAndSaveLocked() {
        val snapshot = items.toList()
        _queueState.value = snapshot
        runCatching {
            val root = JSONObject()
            root.put("paused", _isQueuePaused.value)
            val arr = JSONArray()
            snapshot.forEach { q ->
                arr.put(
                    JSONObject().apply {
                        put("episodeKey", q.episodeKey)
                        put("slug", q.slug)
                        put("title", q.title)
                        put("ep", q.ep)
                        put("lang", q.lang)
                        put("server", q.server)
                        put("watchUrl", q.watchUrl)
                        put("posterUrl", q.posterUrl)
                        put("status", q.status.name)
                        put("enqueuedAtMs", q.enqueuedAtMs)
                        if (!q.errorMessage.isNullOrBlank()) put("errorMessage", q.errorMessage)
                        if (!q.seasonHint.isNullOrBlank()) put("seasonHint", q.seasonHint)
                        q.downloadAllAudioOverride?.let { put("downloadAllAudioOverride", it) }
                        if (!q.defaultAudioLangOverride.isNullOrBlank()) put("defaultAudioLangOverride", q.defaultAudioLangOverride)
                        if (!q.qualityOverride.isNullOrBlank()) put("qualityOverride", q.qualityOverride)
                        if (!q.downloadMethodOverride.isNullOrBlank()) put("downloadMethodOverride", q.downloadMethodOverride)
                        if (!q.downloadSubsModeOverride.isNullOrBlank()) put("downloadSubsModeOverride", q.downloadSubsModeOverride)
                    }
                )
            }
            root.put("items", arr)
            val tmp = File(queueFile.parentFile, "${queueFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(queueFile)) {
                queueFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            logger.log("DL", "Failed to save download_queue.json: ${it.message}", isError = true)
        }
    }

    private fun loadFromDisk() {
        if (!queueFile.exists() || queueFile.length() <= 0L) return
        synchronized(lock) {
            runCatching {
                val root = JSONObject(queueFile.readText(Charsets.UTF_8))
                _isQueuePaused.value = root.optBoolean("paused", false)
                val arr = root.optJSONArray("items") ?: JSONArray()
                items.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val ek = o.optString("episodeKey").trim()
                    if (ek.isBlank()) continue
                    val rawStatus = runCatching {
                        DownloadStatus.valueOf(o.optString("status", DownloadStatus.QUEUED.name))
                    }.getOrDefault(DownloadStatus.QUEUED)
                    // Any item that was mid-download before an app kill resumes cleanly as PAUSED or QUEUED
                    val restoredStatus = when (rawStatus) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.PACKING_MKV ->
                            if (_isQueuePaused.value) DownloadStatus.PAUSED else DownloadStatus.QUEUED
                        DownloadStatus.COMPLETED -> continue
                        else -> rawStatus
                    }
                    items.add(
                        QueuedDownloadItem(
                            episodeKey = ek,
                            slug = o.optString("slug", ek.substringBefore(":")),
                            title = o.optString("title", ek.substringBefore(":")),
                            ep = o.optString("ep", "1"),
                            lang = o.optString("lang", "sub"),
                            server = o.optString("server", "HD-1"),
                            watchUrl = o.optString("watchUrl", ""),
                            posterUrl = o.optString("posterUrl", ""),
                            status = restoredStatus,
                            enqueuedAtMs = o.optLong("enqueuedAtMs", System.currentTimeMillis()),
                            errorMessage = o.optString("errorMessage").takeIf { it.isNotBlank() },
                            seasonHint = o.optString("seasonHint").takeIf { it.isNotBlank() },
                            downloadAllAudioOverride = if (o.has("downloadAllAudioOverride")) o.optBoolean("downloadAllAudioOverride") else null,
                            defaultAudioLangOverride = o.optString("defaultAudioLangOverride").takeIf { it.isNotBlank() },
                            qualityOverride = o.optString("qualityOverride").takeIf { it.isNotBlank() },
                            downloadMethodOverride = o.optString("downloadMethodOverride").takeIf { it.isNotBlank() },
                            downloadSubsModeOverride = o.optString("downloadSubsModeOverride").takeIf { it.isNotBlank() }
                        )
                    )
                }
                _queueState.value = items.toList()
            }.onFailure {
                logger.log("DL", "Failed to load download_queue.json: ${it.message}", isError = true)
            }
        }
    }
}
