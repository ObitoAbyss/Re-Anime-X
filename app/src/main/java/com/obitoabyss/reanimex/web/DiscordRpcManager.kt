package com.obitoabyss.reanimex.web

import com.obitoabyss.reanimex.data.DebugLogger
import com.obitoabyss.reanimex.data.DiscordRpcConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import android.webkit.CookieManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import java.net.URLEncoder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.random.Random

enum class DiscordRpcConnectionState {
    OFF,
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    AUTH_ERROR,
    ERROR
}

enum class RpcSource(val priority: Int) {
    BROWSING(0),
    ONLINE_WEBVIEW(1),
    EMBEDDED_MPV_SLOT(2),
    OFFLINE_FULL_PLAYER(3)
}

data class RpcPlaybackState(
    val source: RpcSource,
    val title: String,
    val slug: String = "",
    val episode: String = "",
    val lang: String = "sub",
    val posterUrl: String = "",
    val watchUrl: String = "",
    val isPlaying: Boolean = true,
    val positionSec: Double = 0.0,
    val durationSec: Double = 0.0,
    val isNsfw: Boolean = false,
    val genres: List<String> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class DiscordRpcPreviewData(
    val headerLabel: String,
    val topName: String,
    val details: String,
    val state: String,
    val posterUrl: String,
    val showTimestamps: Boolean,
    val progressFraction: Float,
    val elapsedLabel: String,
    val totalLabel: String,
    val buttons: List<Pair<String, String>>,
    val hiddenReason: String? = null
)

data class RpcAnimeSearchResult(
    val animeId: String,
    val title: String,
    val romajiTitle: String = "",
    val posterUrl: String = "",
    val format: String = "",
    val seasonYear: Int = 0,
    val episodes: Int = 0
)

class DiscordRpcManager(
    private val logger: DebugLogger,
    private val isNetworkValidated: () -> Boolean = { true }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()
    private val restClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val _connectionState = MutableStateFlow(DiscordRpcConnectionState.OFF)
    val connectionState: StateFlow<DiscordRpcConnectionState> = _connectionState.asStateFlow()

    private val _statusDetail = MutableStateFlow("Disabled")
    val statusDetail: StateFlow<String> = _statusDetail.asStateFlow()

    private val _activePlayback = MutableStateFlow<RpcPlaybackState?>(null)
    val activePlayback: StateFlow<RpcPlaybackState?> = _activePlayback.asStateFlow()

    private val sourceSlots = ConcurrentHashMap<RpcSource, RpcPlaybackState>()
    private val externalAssetCache = ConcurrentHashMap<String, String>()

    @Volatile private var config: DiscordRpcConfig = DiscordRpcConfig()
    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var heartbeatJob: Job? = null
    @Volatile private var reconnectJob: Job? = null
    @Volatile private var presenceDebounceJob: Job? = null
    @Volatile private var bgGraceJob: Job? = null

    private val isReady = AtomicBoolean(false)
    private val awaitingHeartbeatAck = AtomicBoolean(false)
    private val connectLock = Any()
    private val lastSeq = AtomicLong(-1L)
    private val reconnectAttempts = AtomicInteger(0)
    @Volatile private var sessionId: String? = null
    @Volatile private var resumeGatewayUrl: String? = null
    @Volatile private var awaitingNetworkReconnect: Boolean = false
    private val lastSentPresenceHash = AtomicInteger(0)
    private val lastSentTimeMs = AtomicLong(0L)
    @Volatile private var lastSentPositionSec: Double = -1.0
    @Volatile private var lastSentPosTimestampMs: Long = 0L
    @Volatile private var lastSentIsPlaying: Boolean = false
    @Volatile private var lastSentEpisodeId: String = ""
    @Volatile private var loggedOfflineDns: Boolean = false

    fun updateConfig(newConfig: DiscordRpcConfig) {
        val prev = config
        config = newConfig
        val tokenChanged = prev.token.trim() != newConfig.token.trim()
        val enabledChanged = prev.enabled != newConfig.enabled

        if (!newConfig.enabled || newConfig.token.isBlank()) {
            disconnectInternal(
                nextState = if (!newConfig.enabled) DiscordRpcConnectionState.OFF else DiscordRpcConnectionState.DISCONNECTED,
                reason = if (!newConfig.enabled) "Disabled" else "Connect your Discord account"
            )
            return
        }

        if (tokenChanged || enabledChanged || webSocket == null) {
            if (tokenChanged) clearResumeSession()
            reconnectAttempts.set(0)
            awaitingNetworkReconnect = false
            connectInternal()
        } else {
            schedulePresencePush(force = true)
        }
    }

    fun reportPlayback(state: RpcPlaybackState) {
        sourceSlots[state.source] = state
        refreshEffectivePlayback()
    }

    fun clearSource(source: RpcSource) {
        if (sourceSlots.remove(source) != null) {
            refreshEffectivePlayback()
        }
    }

    fun setBrowsingPage(isOnHomeOrBrowse: Boolean) {
        if (isOnHomeOrBrowse) {
            sourceSlots[RpcSource.BROWSING] = RpcPlaybackState(
                source = RpcSource.BROWSING,
                title = "Browsing Re:anime X",
                isPlaying = false
            )
        } else {
            sourceSlots.remove(RpcSource.BROWSING)
        }
        refreshEffectivePlayback()
    }

    fun onAppBackgrounded(keepAliveForPip: Boolean) {
        if (keepAliveForPip) return
        bgGraceJob?.cancel()
        bgGraceJob = scope.launch {
            delay(30_000L)
            if (isActive && webSocket != null) {
                sendClearPresence()
                delay(300L)
                disconnectInternal(DiscordRpcConnectionState.DISCONNECTED, "Paused in background")
            }
        }
    }

    fun onAppForegrounded() {
        bgGraceJob?.cancel()
        bgGraceJob = null
        if (config.enabled && config.token.isNotBlank() && webSocket == null && _connectionState.value != DiscordRpcConnectionState.AUTH_ERROR) {
            if (!isNetworkValidated()) {
                awaitingNetworkReconnect = true
                _connectionState.value = DiscordRpcConnectionState.DISCONNECTED
                _statusDetail.value = "Waiting for network..."
                return
            }
            reconnectAttempts.set(0)
            loggedOfflineDns = false
            awaitingNetworkReconnect = false
            connectInternal()
        } else if (isReady.get()) {
            schedulePresencePush(force = true)
        }
    }

    fun onNetworkAvailable() {
        if (!config.enabled || config.token.isBlank()) return
        if (_connectionState.value == DiscordRpcConnectionState.AUTH_ERROR) return
        if (webSocket == null || awaitingNetworkReconnect) {
            reconnectAttempts.set(0)
            loggedOfflineDns = false
            awaitingNetworkReconnect = false
            connectInternal()
        }
    }

    private fun clearResumeSession() {
        sessionId = null
        resumeGatewayUrl = null
        lastSeq.set(-1L)
    }

    private fun buildGatewayUrl(baseUrl: String?): String {
        val clean = baseUrl?.trim()?.takeIf { it.startsWith("wss://") } ?: "wss://gateway.discord.gg"
        val noTrailing = clean.trimEnd('/')
        val sep = if (noTrailing.contains("?")) "&" else "/?"
        return if (noTrailing.contains("v=10")) {
            if (noTrailing.contains("compress=")) noTrailing else "$noTrailing&compress=zlib-stream"
        } else {
            "${noTrailing}${sep}v=10&encoding=json&compress=zlib-stream"
        }
    }

    fun shutdown() {
        bgGraceJob?.cancel()
        disconnectInternal(DiscordRpcConnectionState.OFF, "Closed")
        scope.cancel()
    }

    private fun refreshEffectivePlayback() {
        val chosen = sourceSlots.values.maxByOrNull { it.source.priority }
        _activePlayback.value = chosen
        if (config.enabled && config.token.isNotBlank()) {
            val state = _connectionState.value
            val backoffPending = reconnectJob?.isActive == true
            if (webSocket == null && !backoffPending &&
                state != DiscordRpcConnectionState.AUTH_ERROR &&
                state != DiscordRpcConnectionState.CONNECTING &&
                state != DiscordRpcConnectionState.ERROR
            ) {
                connectInternal()
            } else if (isReady.get()) {
                schedulePresencePush(force = false)
            }
        }
    }

    private fun connectInternal() = synchronized(connectLock) {
        val tok = config.token.trim()
        if (!config.enabled || tok.isBlank()) return@synchronized
        if (!isNetworkValidated()) {
            awaitingNetworkReconnect = true
            disconnectSocketOnly(resumable = true)
            _connectionState.value = DiscordRpcConnectionState.DISCONNECTED
            _statusDetail.value = "Waiting for network..."
            return@synchronized
        }
        disconnectSocketOnly(resumable = true)
        reconnectJob?.cancel()
        isReady.set(false)
        awaitingHeartbeatAck.set(false)
        awaitingNetworkReconnect = false
        val canResume = !sessionId.isNullOrBlank() && lastSeq.get() >= 0L
        val targetUrl = buildGatewayUrl(if (canResume) resumeGatewayUrl else null)
        _connectionState.value = DiscordRpcConnectionState.CONNECTING
        _statusDetail.value = if (canResume) "Resuming Discord session..." else "Connecting to Discord Gateway..."

        val req = Request.Builder()
            .url(targetUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .build()

        val inflater = Inflater()
        val zlibBuffer = ByteArrayOutputStream()
        val maxZlibBufferBytes = 4 * 1024 * 1024
        val inflateBuf = ByteArray(16 * 1024)

        webSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (ws !== webSocket) return
                loggedOfflineDns = false
                awaitingNetworkReconnect = false
                logger.log("RPC", if (canResume) "Discord Gateway socket opened (RESUME)" else "Discord Gateway socket opened (zlib-stream)")
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleGatewayMessage(ws, text)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (ws !== webSocket) return
                val raw = bytes.toByteArray()
                if (zlibBuffer.size() + raw.size > maxZlibBufferBytes) {
                    zlibBuffer.reset()
                    runCatching { inflater.end() }
                    runCatching { ws.close(1011, "zlib buffer overflow") }
                    return
                }
                zlibBuffer.write(raw)
                val isFlush = raw.size >= 4 &&
                    raw[raw.size - 4] == 0x00.toByte() &&
                    raw[raw.size - 3] == 0x00.toByte() &&
                    raw[raw.size - 2] == 0xFF.toByte() &&
                    raw[raw.size - 1] == 0xFF.toByte()
                if (!isFlush) return
                val compressed = zlibBuffer.toByteArray()
                zlibBuffer.reset()
                val text = runCatching {
                    inflater.setInput(compressed)
                    val out = ByteArrayOutputStream(compressed.size * 3)
                    while (!inflater.needsInput() && !inflater.finished()) {
                        val n = inflater.inflate(inflateBuf)
                        if (n <= 0) break
                        out.write(inflateBuf, 0, n)
                    }
                    out.toString("UTF-8")
                }.getOrNull()
                if (!text.isNullOrEmpty()) {
                    handleGatewayMessage(ws, text)
                }
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(code, reason)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                runCatching { inflater.end() }
                handleSocketClosed(ws, code, reason)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                runCatching { inflater.end() }
                if (ws !== webSocket) return
                val isDnsOffline = t is java.net.UnknownHostException || (t.message?.contains("Unable to resolve host", ignoreCase = true) == true)
                if (!isDnsOffline || !loggedOfflineDns) {
                    if (isDnsOffline) loggedOfflineDns = true
                    logger.log("RPC", "Gateway failure: ${t.message}", isError = true)
                }
                if (isDnsOffline || !isNetworkValidated()) {
                    awaitingNetworkReconnect = true
                    heartbeatJob?.cancel()
                    isReady.set(false)
                    webSocket = null
                    _connectionState.value = DiscordRpcConnectionState.DISCONNECTED
                    _statusDetail.value = "Waiting for network..."
                    return
                }
                handleSocketClosed(ws, -1, t.message ?: "Connection failed")
            }
        })
    }

    private fun handleGatewayMessage(ws: WebSocket, text: String) {
        if (ws !== webSocket) return
        val payload = runCatching { JSONObject(text) }.getOrNull() ?: return
        val op = payload.optInt("op", -1)
        if (!payload.isNull("s")) {
            val s = payload.optLong("s", -1L)
            if (s >= 0L) lastSeq.set(s)
        }
        when (op) {
            10 -> { // Hello
                val interval = payload.optJSONObject("d")?.optLong("heartbeat_interval", 41250L) ?: 41250L
                startHeartbeatLoop(ws, interval.coerceIn(10_000L, 120_000L))
                val sid = sessionId
                val seq = lastSeq.get()
                if (!sid.isNullOrBlank() && seq >= 0L) {
                    sendResume(ws, sid, seq)
                } else {
                    sendIdentify(ws)
                }
            }
            11 -> { // Heartbeat ACK
                awaitingHeartbeatAck.set(false)
            }
            1 -> { // Immediate Heartbeat request
                sendHeartbeat(ws)
            }
            7 -> { // Reconnect (keep sessionId + resumeGatewayUrl for fast op 6 RESUME)
                logger.log("RPC", "Discord requested reconnect (op 7)")
                scheduleReconnect(delayOverrideMs = 750L)
            }
            9 -> { // Invalid session
                val resumable = payload.optBoolean("d", false)
                logger.log("RPC", "Discord invalidated session (op 9, resumable=$resumable)")
                if (!resumable) clearResumeSession()
                val jitterDelay = Random.nextLong(1_500L, 4_500L)
                scheduleReconnect(delayOverrideMs = jitterDelay)
            }
            0 -> { // Dispatch
                val t = payload.optString("t", "")
                if (t == "READY") {
                    isReady.set(true)
                    awaitingHeartbeatAck.set(false)
                    reconnectAttempts.set(0)
                    lastSentPresenceHash.set(0)
                    val dObj = payload.optJSONObject("d")
                    dObj?.optString("session_id").orEmpty().takeIf { it.isNotBlank() }?.let { sessionId = it }
                    dObj?.optString("resume_gateway_url").orEmpty().takeIf { it.startsWith("wss://") }?.let { resumeGatewayUrl = it }
                    val userObj = dObj?.optJSONObject("user")
                    val username = userObj?.optString("global_name").orEmpty()
                        .ifBlank { userObj?.optString("username").orEmpty() }
                    _connectionState.value = DiscordRpcConnectionState.CONNECTED
                    _statusDetail.value = if (username.isNotBlank()) "Connected as $username" else "Connected"
                    logger.log("RPC", "Discord RPC READY ($username)")
                    schedulePresencePush(force = true)
                } else if (t == "RESUMED") {
                    isReady.set(true)
                    awaitingHeartbeatAck.set(false)
                    reconnectAttempts.set(0)
                    lastSentPresenceHash.set(0)
                    _connectionState.value = DiscordRpcConnectionState.CONNECTED
                    if (_statusDetail.value.startsWith("Resuming") || _statusDetail.value.startsWith("Reconnect")) {
                        _statusDetail.value = "Connected"
                    }
                    logger.log("RPC", "Discord RPC RESUMED (op 6)")
                    schedulePresencePush(force = true)
                }
            }
        }
    }

    private fun startHeartbeatLoop(ws: WebSocket, intervalMs: Long) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            val jitter = (intervalMs * Random.nextDouble(0.25, 0.75)).toLong()
            delay(jitter)
            while (isActive && ws === webSocket) {
                if (isReady.get() && awaitingHeartbeatAck.get()) {
                    logger.log("RPC", "Missed Heartbeat ACK, reconnecting", isError = true)
                    scheduleReconnect()
                    break
                }
                if (isReady.get()) awaitingHeartbeatAck.set(true)
                sendHeartbeat(ws)
                delay(intervalMs)
            }
        }
    }

    private fun sendResume(ws: WebSocket, sid: String, seq: Long) {
        val tok = config.token.trim()
        val resume = JSONObject().apply {
            put("op", 6)
            put("d", JSONObject().apply {
                put("token", tok)
                put("session_id", sid)
                put("seq", seq)
            })
        }
        ws.send(resume.toString())
    }

    private fun sendHeartbeat(ws: WebSocket) {
        val seq = lastSeq.get()
        val obj = JSONObject().apply {
            put("op", 1)
            put("d", if (seq >= 0L) seq else JSONObject.NULL)
        }
        ws.send(obj.toString())
    }

    private fun sendIdentify(ws: WebSocket) {
        val tok = config.token.trim()
        val identify = JSONObject().apply {
            put("op", 2)
            put("d", JSONObject().apply {
                put("token", tok)
                put("capabilities", 65)
                put("properties", JSONObject().apply {
                    put("os", "Android")
                    put("browser", "Discord Android")
                    put("device", "ReAnimeX")
                })
                put("compress", false)
                put("intents", 0)
            })
        }
        ws.send(identify.toString())
    }

    private fun handleSocketClosed(ws: WebSocket, code: Int, reason: String) {
        if (ws !== webSocket) return
        heartbeatJob?.cancel()
        isReady.set(false)
        webSocket = null

        if (!config.enabled || config.token.isBlank()) {
            _connectionState.value = DiscordRpcConnectionState.OFF
            _statusDetail.value = "Disabled"
            return
        }

        if (code in TERMINAL_AUTH_CODES) {
            clearResumeSession()
            _connectionState.value = DiscordRpcConnectionState.AUTH_ERROR
            _statusDetail.value = "Token invalid or expired (code $code). Reconnect in Settings."
            logger.log("RPC", "Terminal Discord auth error ($code): $reason", isError = true)
            return
        }
        if (code == 4007 || code == 4009 || code == 1000) {
            clearResumeSession()
        }

        _connectionState.value = DiscordRpcConnectionState.DISCONNECTED
        _statusDetail.value = "Reconnecting..."
        scheduleReconnect()
    }

    private fun scheduleReconnect(delayOverrideMs: Long? = null) {
        reconnectJob?.cancel()
        disconnectSocketOnly(resumable = true)
        if (!config.enabled || config.token.isBlank()) return
        if (!isNetworkValidated()) {
            awaitingNetworkReconnect = true
            _connectionState.value = DiscordRpcConnectionState.DISCONNECTED
            _statusDetail.value = "Waiting for network..."
            return
        }
        val attempt = reconnectAttempts.incrementAndGet()
        if (attempt > 8) {
            _connectionState.value = DiscordRpcConnectionState.ERROR
            _statusDetail.value = "Disconnected after retries. Toggle RPC to retry."
            return
        }
        val baseMs = 2_000L
        val backoff = delayOverrideMs ?: (baseMs * (1L shl (attempt - 1).coerceAtMost(4))).coerceAtMost(60_000L)
        reconnectJob = scope.launch {
            delay(backoff)
            if (isActive && config.enabled && config.token.isNotBlank()) {
                connectInternal()
            }
        }
    }

    private fun disconnectSocketOnly(resumable: Boolean = false) {
        heartbeatJob?.cancel()
        heartbeatJob = null
        isReady.set(false)
        val old = webSocket
        webSocket = null
        if (resumable) {
            // Non-1000 close preserves the Discord Gateway session server-side for op 6 RESUME
            runCatching { old?.close(4000, "Reconnecting") }
            runCatching { old?.cancel() }
        } else {
            clearResumeSession()
            runCatching { old?.close(1000, "Closing") }
            runCatching { old?.cancel() }
        }
    }

    private fun disconnectInternal(nextState: DiscordRpcConnectionState, reason: String) {
        reconnectJob?.cancel()
        presenceDebounceJob?.cancel()
        awaitingNetworkReconnect = false
        disconnectSocketOnly(resumable = false)
        lastSentPresenceHash.set(0)
        _connectionState.value = nextState
        _statusDetail.value = reason
    }

    private fun schedulePresencePush(force: Boolean) {
        if (!isReady.get() || webSocket == null) return
        val pb = _activePlayback.value
        val now = System.currentTimeMillis()

        // Skip noisy timeupdate ticks when playback state hasn't meaningfully changed
        if (!force && pb != null && pb.source != RpcSource.BROWSING) {
            val epId = "${pb.slug}|${pb.title}|${pb.episode}|${pb.lang}"
            val sameEp = epId == lastSentEpisodeId
            val samePlay = pb.isPlaying == lastSentIsPlaying
            if (sameEp && samePlay) {
                val expectedPos = if (pb.isPlaying && lastSentPosTimestampMs > 0L) {
                    lastSentPositionSec + (now - lastSentPosTimestampMs) / 1000.0
                } else {
                    lastSentPositionSec
                }
                if (abs(pb.positionSec - expectedPos) < 5.0) {
                    return
                }
            }
        }

        presenceDebounceJob?.cancel()
        presenceDebounceJob = scope.launch {
            val sinceLast = System.currentTimeMillis() - lastSentTimeMs.get()
            val waitMs = if (force) {
                (3_500L - sinceLast).coerceAtLeast(150L)
            } else {
                (3_500L - sinceLast).coerceAtLeast(600L)
            }
            delay(waitMs)
            if (!isActive || !isReady.get()) return@launch
            pushPresenceNow()
        }
    }

    private fun sendClearPresence() {
        val ws = webSocket ?: return
        val payload = JSONObject().apply {
            put("op", 3)
            put("d", JSONObject().apply {
                put("since", JSONObject.NULL)
                put("activities", JSONArray())
                put("status", "online")
                put("afk", false)
            })
        }
        ws.send(payload.toString())
        lastSentPresenceHash.set(0)
    }

    private fun pushPresenceNow() {
        val ws = webSocket ?: return
        if (!isReady.get()) return
        val cfg = config
        val pb = _activePlayback.value

        val preview = buildPreview(cfg, pb)
        if (preview.hiddenReason != null) {
            if (lastSentPresenceHash.get() != -1) {
                sendClearPresence()
                lastSentPresenceHash.set(-1)
                lastSentTimeMs.set(System.currentTimeMillis())
            }
            return
        }

        val appId = cfg.applicationId.trim().ifBlank { DiscordRpcConfig.DEFAULT_APP_ID }
        val resolvedLargeImg = if (cfg.showPosterArt && preview.posterUrl.startsWith("http")) {
            resolveExternalAsset(appId, cfg.token.trim(), preview.posterUrl)
        } else null
        val resolvedSmallImg = if (cfg.showSmallAppBadge) {
            resolveAppBadgeAsset(appId, cfg.token.trim())
        } else null

        val now = System.currentTimeMillis()
        val activity = JSONObject().apply {
            put("application_id", appId)
            put("name", preview.topName.take(128))
            put("type", if (cfg.activityType == 0) 0 else 3)
            put("status_display_type", if (cfg.titlePlacement == DiscordRpcConfig.TITLE_ANIME_TOP) 0 else 2)
            put("created_at", now)
            if (preview.details.isNotBlank()) put("details", preview.details.take(128))
            if (preview.state.isNotBlank()) put("state", preview.state.take(128))

            if (preview.showTimestamps && pb != null && pb.source != RpcSource.BROWSING && pb.isPlaying) {
                val startMs = (now - (pb.positionSec.coerceAtLeast(0.0) * 1000.0).toLong()).coerceAtLeast(0L)
                put("timestamps", JSONObject().apply {
                    put("start", startMs)
                    if (pb.durationSec > 10.0) {
                        val endMs = startMs + (pb.durationSec * 1000.0).toLong()
                        if (endMs > now) put("end", endMs)
                    }
                })
            }

            if (!resolvedLargeImg.isNullOrBlank() || !resolvedSmallImg.isNullOrBlank()) {
                put("assets", JSONObject().apply {
                    if (!resolvedLargeImg.isNullOrBlank()) {
                        put("large_image", resolvedLargeImg)
                        put("large_text", (pb?.title?.ifBlank { "Re:anime X" } ?: "Re:anime X").take(128))
                    }
                    if (cfg.showSmallAppBadge && !resolvedSmallImg.isNullOrBlank()) {
                        put("small_image", resolvedSmallImg)
                        put("small_text", "Re:anime X")
                        val badgeUrl = cfg.button1Url.trim().takeIf { it.startsWith("https://") }
                            ?: cfg.button2Url.trim().takeIf { it.startsWith("https://") }
                            ?: "https://github.com/ObitoAbyss/Re-Anime-X"
                        put("small_url", badgeUrl.take(256))
                    }
                })
            }

            if (preview.buttons.isNotEmpty()) {
                val btnLabels = JSONArray()
                val btnUrls = JSONArray()
                preview.buttons.take(2).forEach { (lbl, url) ->
                    btnLabels.put(lbl.take(32))
                    btnUrls.put(url)
                }
                put("buttons", btnLabels)
                put("metadata", JSONObject().apply {
                    put("button_urls", btnUrls)
                })
            }
        }

        val sigHash = (
            preview.topName + "|" + preview.details + "|" + preview.state + "|" +
                cfg.activityType + "|" + cfg.titlePlacement + "|" + cfg.showTimestamps + "|" +
                (pb?.durationSec ?: 0.0).toInt() + "|" +
                (resolvedLargeImg ?: "") + "|" + (resolvedSmallImg ?: "") + "|" + cfg.showSmallAppBadge + "|" +
                preview.buttons.joinToString() + "|" +
                (pb?.isPlaying == true) + "|" + ((pb?.positionSec ?: 0.0).toInt() / 5)
            ).hashCode()

        if (sigHash == lastSentPresenceHash.get()) return

        val payload = JSONObject().apply {
            put("op", 3)
            put("d", JSONObject().apply {
                put("since", 0)
                put("activities", JSONArray().put(activity))
                put("status", "online")
                put("afk", false)
            })
        }

        if (ws.send(payload.toString())) {
            lastSentPresenceHash.set(sigHash)
            lastSentTimeMs.set(now)
            if (pb != null && pb.source != RpcSource.BROWSING) {
                lastSentEpisodeId = "${pb.slug}|${pb.title}|${pb.episode}|${pb.lang}"
                lastSentIsPlaying = pb.isPlaying
                lastSentPositionSec = pb.positionSec
                lastSentPosTimestampMs = now
            }
            logger.log("RPC", "Updated Discord presence: ${preview.topName} / ${preview.details}")
        }
    }

    private val appIconCdnCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun resolveAppBadgeAsset(appId: String, token: String): String? {
        val cachedUrl = appIconCdnCache[appId]
        val iconUrl = if (!cachedUrl.isNullOrBlank()) {
            cachedUrl
        } else {
            val fetched = fetchDiscordApplicationIconUrl(appId)
            if (!fetched.isNullOrBlank()) {
                appIconCdnCache[appId] = fetched
            }
            fetched
        }
        if (iconUrl.isNullOrBlank()) {
            logger.verbose("RPC", "No Application Icon found for appId=$appId; omitting small_image badge")
            return null
        }
        val resolved = resolveExternalAsset(appId, token, iconUrl)
        logger.verbose("RPC", "Resolved app badge small_image for appId=$appId -> ${resolved?.take(48) ?: "null"}")
        return resolved
    }

    private fun fetchDiscordApplicationIconUrl(appId: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url("https://discord.com/api/v9/applications/$appId/rpc")
                .header("Accept", "application/json")
                .get()
                .build()
            restClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    logger.warn("RPC", "GET /applications/$appId/rpc failed: HTTP ${resp.code}")
                    return@use null
                }
                val raw = resp.body?.string().orEmpty()
                val iconHash = JSONObject(raw).optString("icon", "").trim()
                if (iconHash.isNotBlank() && iconHash != "null") {
                    "https://cdn.discordapp.com/app-icons/$appId/$iconHash.png?size=256"
                } else null
            }
        }.onFailure { err ->
            logger.warn("RPC", "Failed to fetch Discord application icon for $appId: ${err.message}")
        }.getOrNull()
    }

    private fun resolveExternalAsset(appId: String, token: String, imageUrl: String): String? {
        externalAssetCache[imageUrl]?.let { return it.ifBlank { null } }
        return runCatching {
            val bodyJson = JSONObject().apply {
                put("urls", JSONArray().put(imageUrl))
            }.toString()
            val req = Request.Builder()
                .url("https://discord.com/api/v9/applications/$appId/external-assets")
                .header("Authorization", token)
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            restClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use null
                }
                val raw = resp.body?.string().orEmpty()
                val arr = JSONArray(raw)
                val path = arr.optJSONObject(0)?.optString("external_asset_path").orEmpty().trim()
                if (path.isNotBlank()) {
                    val formatted = if (path.startsWith("mp:")) path else "mp:$path"
                    if (externalAssetCache.size > 120) externalAssetCache.clear()
                    externalAssetCache[imageUrl] = formatted
                    formatted
                } else null
            }
        }.getOrNull()
    }

    suspend fun searchSiteAnime(
        baseUrl: String,
        query: String,
        userAgent: String = ""
    ): Result<List<RpcAnimeSearchResult>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext Result.success(emptyList())
        runCatching {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val encodedQ = URLEncoder.encode(trimmed, "UTF-8")
            val url = "$cleanBase/api/v1/search?limit=8&typeahead=1&q=$encodedQ"
            val cookie = runCatching { CookieManager.getInstance().getCookie(cleanBase).orEmpty() }.getOrDefault("")
            val ua = userAgent.trim().ifBlank {
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
            }
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Referer", "$cleanBase/home")
                .header("User-Agent", ua)
                .get()
            if (cookie.isNotBlank()) {
                reqBuilder.header("Cookie", cookie)
            }
            restClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                parseSearchResultsJson(raw)
            }
        }.onFailure { err ->
            logger.warn("RPC", "Site anime search failed for '$trimmed': ${err.message}")
        }
    }

    companion object {
        private const val ENTRY_DELIMITER = "::"

        fun parseSearchResultsJson(raw: String): List<RpcAnimeSearchResult> {
            val arr = JSONObject(raw).optJSONArray("results") ?: JSONArray()
            val out = ArrayList<RpcAnimeSearchResult>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val animeId = obj.optString("anime_id", "").trim()
                if (animeId.isBlank()) continue
                val titleObj = obj.optJSONObject("title")
                val english = titleObj?.optString("english", "")?.trim().orEmpty().takeUnless { it == "null" }.orEmpty()
                val romaji = titleObj?.optString("romaji", "")?.trim().orEmpty().takeUnless { it == "null" }.orEmpty()
                val preferred = titleObj?.optString("user_preferred", "")?.trim().orEmpty().takeUnless { it == "null" }.orEmpty()
                val nativeTitle = titleObj?.optString("native", "")?.trim().orEmpty().takeUnless { it == "null" }.orEmpty()
                val displayTitle = english.ifBlank { romaji }.ifBlank { preferred }.ifBlank { nativeTitle }.ifBlank { animeId }
                val coverObj = obj.optJSONObject("cover_image")
                val posterUrl = coverObj?.optString("medium", "")?.trim().orEmpty().takeUnless { it == "null" }.orEmpty()
                    .ifBlank { coverObj?.optString("large", "")?.trim().orEmpty().takeUnless { it == "null" }.orEmpty() }
                    .ifBlank { coverObj?.optString("extra_large", "")?.trim().orEmpty().takeUnless { it == "null" }.orEmpty() }
                val format = obj.optString("format", "").trim().takeUnless { it == "null" }.orEmpty()
                val seasonYear = obj.optInt("season_year", 0)
                val episodes = obj.optInt("episodes", 0)
                out.add(
                    RpcAnimeSearchResult(
                        animeId = animeId,
                        title = displayTitle,
                        romajiTitle = romaji,
                        posterUrl = posterUrl,
                        format = format,
                        seasonYear = seasonYear,
                        episodes = episodes
                    )
                )
            }
            return out
        }
        private val TERMINAL_AUTH_CODES = setOf(4004, 4010, 4011, 4012, 4013, 4014)
        private val NSFW_KEYWORDS = listOf(
            "hentai", "ecchi", "18+", "r+", "rx", "erotica", "nsfw", "adult", "smut", "uncensored"
        )

        fun formatListEntry(title: String, slug: String): String {
            val cleanTitle = title.trim().replace(ENTRY_DELIMITER, " ")
            val cleanSlug = slug.trim()
            return if (cleanSlug.isNotBlank()) "$cleanTitle$ENTRY_DELIMITER$cleanSlug" else cleanTitle
        }

        fun displayTitleForEntry(entry: String): String {
            val idx = entry.lastIndexOf(ENTRY_DELIMITER)
            return if (idx > 0) entry.substring(0, idx).trim().ifBlank { entry.trim() } else entry.trim()
        }

        fun slugForEntry(entry: String): String {
            val idx = entry.lastIndexOf(ENTRY_DELIMITER)
            return if (idx >= 0) entry.substring(idx + ENTRY_DELIMITER.length).trim() else ""
        }

        fun listContainsAnime(list: List<String>, animeId: String, title: String): Boolean {
            val cleanSlug = animeId.trim()
            val normSlug = normalizeSlugKey(cleanSlug)
            val normTitle = normalizeSlugKey(title)
            return list.any { entry ->
                val eSlug = slugForEntry(entry)
                val eTitle = displayTitleForEntry(entry)
                (cleanSlug.isNotBlank() && eSlug.isNotBlank() &&
                    (eSlug.equals(cleanSlug, ignoreCase = true) ||
                        (normSlug.isNotBlank() && normalizeSlugKey(eSlug) == normSlug))) ||
                    (normTitle.isNotBlank() && normalizeSlugKey(eTitle) == normTitle)
            }
        }

        fun normalizeSlugKey(raw: String): String {
            return raw.trim()
                .lowercase()
                .replace(Regex("""-[a-z0-9]{5,7}$"""), "")
                .replace(Regex("""[^a-z0-9]+"""), " ")
                .trim()
        }

        fun matchesListEntry(pb: RpcPlaybackState, entry: String): Boolean {
            val rawEntry = entry.trim()
            if (rawEntry.isBlank()) return false
            val entrySlug = slugForEntry(rawEntry)
            val entryTitle = displayTitleForEntry(rawEntry)

            val pbSlug = pb.slug.trim()
            if (entrySlug.isNotBlank() && pbSlug.isNotBlank()) {
                if (pbSlug.equals(entrySlug, ignoreCase = true)) return true
                val normPbSlug = normalizeSlugKey(pbSlug)
                val normEntrySlug = normalizeSlugKey(entrySlug)
                if (normEntrySlug.isNotBlank() && normPbSlug == normEntrySlug) return true
            }

            val cleanEntry = normalizeSlugKey(entryTitle)
            if (cleanEntry.isBlank()) return false
            val normTitle = normalizeSlugKey(pb.title)
            val normSlug = normalizeSlugKey(pbSlug)
            return normTitle == cleanEntry ||
                normSlug == cleanEntry ||
                (cleanEntry.length >= 4 && (normTitle.contains(cleanEntry) || normSlug.contains(cleanEntry)))
        }

        fun isNsfwContent(pb: RpcPlaybackState): Boolean {
            if (pb.isNsfw) return true
            val combined = (pb.title + " " + pb.genres.joinToString(" ")).lowercase()
            return NSFW_KEYWORDS.any { kw ->
                Regex("""\b${Regex.escape(kw)}\b""").containsMatchIn(combined) ||
                    (kw == "18+" && combined.contains("18+")) ||
                    (kw == "r+" && combined.contains("r+"))
            }
        }

        private fun formatMmSs(sec: Double): String {
            val total = sec.toLong().coerceAtLeast(0L)
            val h = total / 3600L
            val m = (total % 3600L) / 60L
            val s = total % 60L
            return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
        }

        fun buildPreview(cfg: DiscordRpcConfig, pb: RpcPlaybackState?): DiscordRpcPreviewData {
            val verb = if (cfg.activityType == 0) "PLAYING" else "WATCHING"

            // Build custom buttons (both slots support blank URL = auto-link current watch page, including after swapping)
            val buttons = mutableListOf<Pair<String, String>>()
            if (cfg.buttonsEnabled) {
                val fallbackWatchUrl = pb?.watchUrl?.trim().orEmpty()
                if (cfg.button1Enabled) {
                    val b1Lbl = cfg.button1Label.trim()
                    val b1Url = cfg.button1Url.trim().ifBlank { fallbackWatchUrl }
                    if (b1Lbl.isNotBlank() && b1Url.startsWith("https://")) {
                        buttons.add(b1Lbl to b1Url)
                    }
                }
                if (cfg.button2Enabled) {
                    val b2Lbl = cfg.button2Label.trim()
                    val b2Url = cfg.button2Url.trim().ifBlank { fallbackWatchUrl }
                    if (b2Lbl.isNotBlank() && b2Url.startsWith("https://")) {
                        buttons.add(b2Lbl to b2Url)
                    }
                }
            }

            if (pb == null || pb.source == RpcSource.BROWSING) {
                if (!cfg.showBrowsingState) {
                    return DiscordRpcPreviewData(
                        headerLabel = verb,
                        topName = "Re:anime X",
                        details = "Nothing Playing",
                        state = "Idle",
                        posterUrl = "",
                        showTimestamps = false,
                        progressFraction = 0f,
                        elapsedLabel = "",
                        totalLabel = "",
                        buttons = buttons,
                        hiddenReason = "Nothing playing right now (enable 'Show Browsing Status' to share while browsing)"
                    )
                }
                return DiscordRpcPreviewData(
                    headerLabel = verb,
                    topName = "Re:anime X",
                    details = "Browsing Re:anime X",
                    state = "Looking for something to watch",
                    posterUrl = "",
                    showTimestamps = false,
                    progressFraction = 0f,
                    elapsedLabel = "",
                    totalLabel = "",
                    buttons = buttons
                )
            }

            // Per-title Blocklist / Allowlist filter
            if (cfg.listMode == DiscordRpcConfig.LIST_MODE_ALLOWLIST) {
                val allowed = cfg.allowedTitles.any { matchesListEntry(pb, it) }
                if (!allowed) {
                    return DiscordRpcPreviewData(
                        headerLabel = verb,
                        topName = "Re:anime X",
                        details = pb.title,
                        state = "Episode ${pb.episode}",
                        posterUrl = pb.posterUrl,
                        showTimestamps = false,
                        progressFraction = 0f,
                        elapsedLabel = "",
                        totalLabel = "",
                        buttons = buttons,
                        hiddenReason = "Hidden by Allowlist (add '${pb.title}' to share)"
                    )
                }
            } else {
                val excluded = cfg.excludedTitles.any { matchesListEntry(pb, it) }
                if (excluded) {
                    return DiscordRpcPreviewData(
                        headerLabel = verb,
                        topName = "Re:anime X",
                        details = pb.title,
                        state = "Episode ${pb.episode}",
                        posterUrl = pb.posterUrl,
                        showTimestamps = false,
                        progressFraction = 0f,
                        elapsedLabel = "",
                        totalLabel = "",
                        buttons = buttons,
                        hiddenReason = "Hidden by Exclude List ('${pb.title}')"
                    )
                }
            }

            // NSFW protection
            if (cfg.hideNsfw && isNsfwContent(pb)) {
                if (cfg.nsfwAction == DiscordRpcConfig.NSFW_ACTION_HIDE) {
                    return DiscordRpcPreviewData(
                        headerLabel = verb,
                        topName = "Re:anime X",
                        details = "Hidden (NSFW)",
                        state = "",
                        posterUrl = "",
                        showTimestamps = false,
                        progressFraction = 0f,
                        elapsedLabel = "",
                        totalLabel = "",
                        buttons = buttons,
                        hiddenReason = "Hidden automatically (NSFW / 18+ detected)"
                    )
                }
                // Mask mode
                return DiscordRpcPreviewData(
                    headerLabel = verb,
                    topName = "Re:anime X",
                    details = "Watching Anime",
                    state = if (!pb.isPlaying && cfg.showPausedState) "Paused" else "Private Session",
                    posterUrl = "",
                    showTimestamps = false,
                    progressFraction = 0f,
                    elapsedLabel = "",
                    totalLabel = "",
                    buttons = buttons
                )
            }

            val langLabel = if (pb.lang.equals("dub", ignoreCase = true)) "Dub" else "Sub"
            val epPart = if (pb.episode.isNotBlank()) "Episode ${pb.episode} · $langLabel" else langLabel
            val pausedSuffix = if (!pb.isPlaying && cfg.showPausedState) " (Paused)" else ""
            val cleanTitle = pb.title.ifBlank { "Anime" }

            val topName: String
            val details: String
            val state: String
            if (cfg.titlePlacement == DiscordRpcConfig.TITLE_ANIME_TOP) {
                topName = cleanTitle
                details = "$epPart$pausedSuffix"
                state = "on Re:anime X"
            } else {
                topName = "Re:anime X"
                details = cleanTitle
                state = "$epPart$pausedSuffix"
            }

            val showTs = cfg.showTimestamps && pb.isPlaying
            val frac = if (pb.durationSec > 1.0) {
                (pb.positionSec / pb.durationSec).toFloat().coerceIn(0f, 1f)
            } else 0.35f

            return DiscordRpcPreviewData(
                headerLabel = verb,
                topName = topName,
                details = details,
                state = state,
                posterUrl = if (cfg.showPosterArt) pb.posterUrl else "",
                showTimestamps = showTs,
                progressFraction = frac,
                elapsedLabel = formatMmSs(pb.positionSec),
                totalLabel = if (pb.durationSec > 1.0) formatMmSs(pb.durationSec) else "24:00",
                buttons = buttons
            )
        }
    }
}
