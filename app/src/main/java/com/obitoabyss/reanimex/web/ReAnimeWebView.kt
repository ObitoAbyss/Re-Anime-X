package com.obitoabyss.reanimex.web

import android.annotation.SuppressLint
import android.content.Context
import android.view.WindowManager
import android.provider.Settings
import android.media.AudioManager
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.browser.customtabs.CustomTabsIntent
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.Profile
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewClientCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.obitoabyss.reanimex.data.AppSettings
import com.obitoabyss.reanimex.data.DebugLogger
import com.obitoabyss.reanimex.data.SitePrefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.FileInputStream
import java.io.SequenceInputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class BatchDownloadItem(
    val episodeKey: String,
    val slug: String,
    val title: String,
    val ep: String,
    val lang: String,
    val server: String,
    val watchUrl: String,
    val posterUrl: String,
    val seasonHint: String? = null,
    val downloadAllAudioOverride: Boolean? = null,
    val defaultAudioLangOverride: String? = null,
    val qualityOverride: String? = null
)

class ReAnimeWebController(
    private val context: Context,
    private val adBlocker: AdBlocker,
    private val hlsPrefetchEngine: HlsPrefetchEngine,
    private val debugLogger: DebugLogger,
    private val onProgressChanged: (Int) -> Unit,
    private val onUrlChanged: (String) -> Unit,
    private val onEnterFullscreen: (View, WebChromeClient.CustomViewCallback) -> Unit,
    private val onExitFullscreen: () -> Unit,
    private val onCanGoBackChanged: (Boolean) -> Unit = {},
    private val onRendererCrashed: () -> Unit = {},
    private val onRequestPip: () -> Unit = {},
    private val onPipStateChanged: (Boolean, Boolean, Boolean) -> Unit = { _, _, _ -> },
    private val onActiveUserProfileDetected: (String, String) -> Unit = { _, _ -> },
    private val onQueueBackgroundDownload: (String, String, String, String, String, String, String, String) -> Unit = { _, _, _, _, _, _, _, _ -> },
    private val onDevToolsTimelineEvent: (String) -> Unit = {},
    private val onRequestDownloadsJson: () -> Unit = {},
    private val onQueueBatchDownload: (List<BatchDownloadItem>) -> Unit = {},
    private val onOfflineErrorDetected: () -> Unit = {},
    private val onOpenNativeDownloadsTab: () -> Unit = {},
    private val onDismissNativeDownloadsTab: () -> Unit = {},
    private val onChromeMetricsChanged: (Float, Float) -> Unit = { _, _ -> },
    private val onOfflineChromeAssetsDetected: (String, String, String) -> Unit = { _, _, _ -> },
    private val onDownloadQualityChanged: (String) -> Unit = {},
    private val onOpenOfflinePlayer: (String) -> Unit = {},
    private val onExportEpisodeDownload: (String) -> Unit = {},
    private val onExportSeriesDownload: (String, String) -> Unit = { _, _ -> },
    private val onDeleteEpisodeDownload: (String) -> Unit = {},
    private val onDeleteSeriesDownload: (String) -> Unit = {},
    private val onToggleDownloadQueuePause: () -> Unit = {},
    private val onOpenSettings: () -> Unit = {},
    private val onSaveFabPos: (Boolean, Float) -> Unit = { _, _ -> },
    private val onToggleDevToolsRec: () -> Unit = {},
    private val onOpenDevToolsExport: () -> Unit = {},
    private val onSaveRecPos: (Float, Float) -> Unit = { _, _ -> },
    private val onHideFloatingSnapshot: () -> Unit = {},
    private val onSwipeHudStyleChanged: (String) -> Unit = {},
    private val onNavigateOnlinePath: (String) -> Unit = {},
    private val onRequestFabConfig: () -> Unit = {},
    private val onOpenInlineOfflinePlayer: (String, String, String, String, String, Float, Float, Float, Float, Float) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    private val onUpdateInlinePlayerRect: (Float, Float, Float, Float, Float) -> Unit = { _, _, _, _, _ -> },
    private val onCloseInlineOfflinePlayer: () -> Unit = {},
    private val onWebViewScrollYChanged: (Int) -> Unit = {},
    private val onWebOverlayActiveChanged: (Boolean) -> Unit = {},
    private val onRpcPlaybackReported: (RpcPlaybackState?) -> Unit = {},
    private val onToggleAutoPip: (Boolean) -> Unit = {},
    private val onVideoBoundsChanged: (android.graphics.Rect) -> Unit = {},
    private val isBackgroundDownloadOnly: Boolean = false,
    private val forcedEpisodeKey: String? = null,
    private val forcedGeneration: Long = 0L,
    private val forcedQuality: String? = null,
    private val onBuiltInQualityUnavailable: (episodeKey: String, requestedQuality: String, levelsJson: String) -> Unit = { _, _, _ -> }
) {
    private fun resolveEpisodeKey(rawKey: String): String =
        forcedEpisodeKey?.trim()?.takeIf { it.isNotBlank() } ?: rawKey
    @Volatile
    var currentSettings: AppSettings = AppSettings()
        private set

    @Volatile
    private var lastIframeSnapshot: String = ""

    private var playerScriptHandler: ScriptHandler? = null
    private var downloadsUiScriptHandler: ScriptHandler? = null
    private var webViewRef: WebView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingRpcSearches = ConcurrentHashMap<String, CompletableDeferred<String>>()

    private val rawPlayerJs: String by lazy {
        runCatching {
            context.assets.open("scripts/reanimex_player.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    private val rawDownloadsUiJs: String by lazy {
        runCatching {
            context.assets.open("offline/downloads_ui.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    inner class DebugJsBridge {
        @JavascriptInterface
        fun log(tag: String, message: String) {
            debugLogger.log(tag.ifBlank { "JS" }, message, isError = false)
        }

        @JavascriptInterface
        fun error(tag: String, message: String) {
            debugLogger.log(tag.ifBlank { "JS" }, message, isError = true)
        }
    }

    /**
     * Read-only synchronous getters exposed to the WebView.
     * All state-mutating operations (HLS prefetch, PiP, downloads, RPC)
     * are strictly routed through the origin-scoped, main-frame-only `ReAnimeXBridge`
     * WebMessageListener so cross-origin iframes cannot mutate native app state.
     */
    inner class NativeAppBridge {
        @JavascriptInterface
        fun isEpisodePinned(episodeKey: String): Boolean {
            return hlsPrefetchEngine.isEpisodePinned(episodeKey)
        }

        @JavascriptInterface
        fun getDeviceLevelsJson(): String {
            return runCatching {
                val act = context as? Activity
                val curWin = act?.window?.attributes?.screenBrightness ?: -1f
                val bri = if (curWin >= 0f) {
                    curWin.coerceIn(0.01f, 1f)
                } else {
                    runCatching {
                        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
                    }.getOrDefault(0.5f).coerceIn(0.01f, 1f)
                }
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val maxV = (am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
                val curV = (am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxV / 2)).coerceIn(0, maxV)
                val vol = curV.toFloat() / maxV.toFloat()
                JSONObject().apply {
                    put("brightness", bri.toDouble())
                    put("volume", vol.toDouble())
                }.toString()
            }.getOrDefault("{\"brightness\":0.5,\"volume\":0.5}")
        }

        @JavascriptInterface
        fun getWatchlistStatusesJson(): String {
            return runCatching {
                val sp = context.getSharedPreferences("reanimex_watchlist_cache", Context.MODE_PRIVATE)
                sp.getString("status_map_json", "{}").orEmpty().ifBlank { "{}" }
            }.getOrDefault("{}")
        }

        @JavascriptInterface
        fun onRpcSearchResult(reqId: String, payloadJson: String) {
            pendingRpcSearches.remove(reqId)?.complete(payloadJson)
        }
    }

    suspend fun fetchSiteSearchJson(query: String): String? {
        val wv = webViewRef ?: return null
        val trimmed = query.trim()
        if (trimmed.isBlank()) return null
        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<String>()
        pendingRpcSearches[reqId] = deferred
        val encodedQ = URLEncoder.encode(trimmed, "UTF-8")
        val js = """
            (function(){
              try {
                if (!location || !/^https?:$/i.test(location.protocol)) {
                  window.ReAnimeXNative && window.ReAnimeXNative.onRpcSearchResult(${JSONObject.quote(reqId)}, "__ERR__:not_http");
                  return;
                }
                fetch('/api/v1/search?limit=8&typeahead=1&q=' + ${JSONObject.quote(encodedQ)}, {
                  method: 'GET',
                  credentials: 'include',
                  headers: { 'Accept': 'application/json' }
                }).then(function(r){
                  if (!r.ok) {
                    window.ReAnimeXNative && window.ReAnimeXNative.onRpcSearchResult(${JSONObject.quote(reqId)}, "__ERR__:HTTP_" + r.status);
                    return;
                  }
                  return r.text().then(function(t){
                    window.ReAnimeXNative && window.ReAnimeXNative.onRpcSearchResult(${JSONObject.quote(reqId)}, t || "");
                  });
                }).catch(function(e){
                  window.ReAnimeXNative && window.ReAnimeXNative.onRpcSearchResult(${JSONObject.quote(reqId)}, "__ERR__:" + (e && e.message ? e.message : "fetch_failed"));
                });
              } catch (e) {
                window.ReAnimeXNative && window.ReAnimeXNative.onRpcSearchResult(${JSONObject.quote(reqId)}, "__ERR__:" + (e && e.message ? e.message : "js_error"));
              }
            })();
        """.trimIndent()
        mainHandler.post {
            runCatching { wv.evaluateJavascript(js, null) }
                .onFailure { pendingRpcSearches.remove(reqId)?.complete("__ERR__:eval_failed") }
        }
        val raw = withTimeoutOrNull(8000L) { deferred.await() }
        pendingRpcSearches.remove(reqId)
        if (raw.isNullOrBlank() || raw.startsWith("__ERR__:")) {
            debugLogger.warn("RPC", "WebView site search returned ${raw ?: "timeout"} for '$trimmed'")
            return null
        }
        return raw
    }

    fun dispatchPipCommand(cmd: String, active: Boolean = false) {
        val wv = webViewRef ?: return
        mainHandler.post {
            wv.evaluateJavascript("window.__reanimexDispatchPip && window.__reanimexDispatchPip(${JSONObject.quote(cmd)}, $active)", null)
        }
    }

    fun dispatchCacheProgress(ratio: Float) {
        val wv = webViewRef ?: return
        val safe = ratio.coerceIn(0f, 1f)
        mainHandler.post {
            wv.evaluateJavascript("window.__reanimexCacheProgress && window.__reanimexCacheProgress($safe)", null)
        }
    }

    /**
     * Captures a compact mobile UI / DOM snapshot of both the active main page and any embedded
     * player iframe (flixcloud.cc), including viewport size and exact bounding rects/styles.
     */
    /**
     * Full Browser-DevTools-grade snapshot supporting selective category export:
     * dom, css, network, console, storage, perf, player, applogs (or "all").
     */
    fun pushDownloadsJson(json: String) {
        val wv = webViewRef ?: return
        val quoted = JSONObject.quote(json)
        val wlRaw = runCatching {
            context.getSharedPreferences("reanimex_watchlist_cache", Context.MODE_PRIVATE)
                .getString("status_map_json", "{}").orEmpty().ifBlank { "{}" }
        }.getOrDefault("{}")
        val wlQuoted = JSONObject.quote(wlRaw)
        val js = "try{window.__REANIMEX_WATCHLIST_STATUSES__=JSON.parse($wlQuoted);var __s=JSON.parse($quoted);window.__REANIMEX_LAST_DOWNLOADS_SNAPSHOT__=__s;if(typeof window.__reanimexSetDownloadsJson==='function')window.__reanimexSetDownloadsJson($quoted);if(typeof window.__REANIMEX_APPLY_DOWNLOADS__==='function')window.__REANIMEX_APPLY_DOWNLOADS__(__s);}catch(_){}"
        mainHandler.post { wv.evaluateJavascript(js, null) }
    }

    fun pushBlurUiEnabled(enabled: Boolean) {
        val wv = webViewRef ?: return
        val flag = if (enabled) "true" else "false"
        val js = "try{window.__REANIMEX_BLUR_UI__=$flag;var r=document.documentElement;if(r){r.classList.toggle('rx-blur-on',$flag);r.classList.toggle('rx-blur-off',!$flag);}if(typeof window.__REANIMEX_SYNC_BLUR_UI__==='function')window.__REANIMEX_SYNC_BLUR_UI__($flag);}catch(_){}"
        mainHandler.post { wv.evaluateJavascript(js, null) }
    }

    fun pushOnlineStatus(online: Boolean) {
        val wv = webViewRef ?: return
        val flag = if (online) "true" else "false"
        val js = "try{window.__REANIMEX_IS_ONLINE__=$flag;if(typeof window.__REANIMEX_SYNC_ONLINE_STATE__==='function')window.__REANIMEX_SYNC_ONLINE_STATE__($flag);}catch(_){}"
        mainHandler.post { wv.evaluateJavascript(js, null) }
    }

    fun pushSwipeHudStyle(style: String) {
        val wv = webViewRef ?: return
        val normalized = if (style == com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_HORIZONTAL) {
            com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_HORIZONTAL
        } else {
            com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_VERTICAL
        }
        val quoted = JSONObject.quote(normalized)
        val js = "try{window.__REANIMEX_SWIPE_HUD_STYLE__=$quoted;localStorage.setItem('reanimex_swipe_hud_style',$quoted);if(typeof window.__REANIMEX_SYNC_SWIPE_HUD_STYLE__==='function')window.__REANIMEX_SYNC_SWIPE_HUD_STYLE__($quoted);}catch(_){}"
        mainHandler.post { wv.evaluateJavascript(js, null) }
    }

    fun restoreOnlinePlayer() {
        val wv = webViewRef ?: return
        val js = "try{if(typeof window.__reanimexRestoreOnlinePlayer==='function')window.__reanimexRestoreOnlinePlayer();}catch(_){}"
        mainHandler.post { wv.evaluateJavascript(js, null) }
    }

    fun syncWatchProgress(
        slug: String,
        ep: String,
        currentTimeSec: Double,
        durationSec: Double,
        server: String,
        lang: String
    ) {
        val wv = webViewRef ?: return
        val cur = String.format(java.util.Locale.US, "%.3f", currentTimeSec.coerceAtLeast(0.0))
        val dur = String.format(java.util.Locale.US, "%.3f", durationSec.coerceAtLeast(1.0))
        val js = "try{if(typeof window.__reanimexSyncWatchProgress==='function')window.__reanimexSyncWatchProgress(" +
            "${JSONObject.quote(slug)},${JSONObject.quote(ep)},$cur,$dur,${JSONObject.quote(server)},${JSONObject.quote(lang)});}catch(_){}"
        mainHandler.post { wv.evaluateJavascript(js, null) }
    }

    fun setRecordingActive(active: Boolean) {
        val wv = webViewRef ?: return
        val js = "try{window.__reanimexRecordingActive=${if (active) "true" else "false"};}catch(_){}"
        mainHandler.post { wv.evaluateJavascript(js, null) }
    }

    fun startDevToolsRecording() {
        val wv = webViewRef ?: return
        mainHandler.post {
            wv.evaluateJavascript("(function(){try{return window.__reanimexDevTools&&window.__reanimexDevTools.startRecording();}catch(_){return false;}})();", null)
        }
    }

    fun stopDevToolsRecording(onStopped: () -> Unit = {}) {
        val wv = webViewRef
        if (wv == null) { onStopped(); return }
        mainHandler.post {
            wv.evaluateJavascript("(function(){try{return window.__reanimexDevTools&&window.__reanimexDevTools.stopRecording();}catch(_){return 0;}})();") {
                onStopped()
            }
        }
    }

    fun captureDevToolsSnapshot(
        categories: Set<String>,
        appLogsText: String = "",
        crossWebViewTimeline: String = "",
        onResult: (String) -> Unit
    ) {
        val wv = webViewRef
        if (wv == null) {
            onResult("{\"error\":\"WebView not initialized\"}")
            return
        }
        val wantAll = categories.isEmpty() || categories.contains("all")
        val wantPlayer = wantAll || categories.contains("player")
        val wantAppLogs = wantAll || categories.contains("applogs")
        val jsCats = categories.filter { it in setOf("dom", "css", "network", "console", "storage", "perf", "timeline") }
        val catsArg = if (wantAll) "all" else jsCats.joinToString(",")
        lastIframeSnapshot = ""

        val jsCall = """
            (function(){
              try {
                if (${if (wantPlayer) "true" else "false"}) {
                  document.querySelectorAll('iframe').forEach(function(f){
                    try { f.contentWindow.postMessage({ type: 'REANIMEX_SNAPSHOT_REQ' }, '*'); } catch(_){}
                  });
                }
                if (typeof window.__reanimexCaptureDevTools === 'function') {
                  return window.__reanimexCaptureDevTools(${JSONObject.quote(catsArg)});
                }
                return JSON.stringify({ url: location.href, note: 'DevTools collector initializing' });
              } catch(e) { return JSON.stringify({ error: String(e) }); }
            })();
        """.trimIndent()

        mainHandler.post {
            wv.evaluateJavascript(jsCall) { rawMain ->
                val delayMs = if (wantPlayer) 420L else 60L
                mainHandler.postDelayed({
                    val mainClean = runCatching { JSONObject("{\"v\":$rawMain}").optString("v") }
                        .getOrDefault(rawMain ?: "{}")
                    val prettyMain = runCatching { JSONObject(mainClean).toString(2) }.getOrDefault(mainClean)
                    val combined = buildString {
                        appendLine("=== Re:anime X DevTools Snapshot ===")
                        appendLine("Categories: ${if (wantAll) "ALL" else categories.joinToString(", ").uppercase()}")
                        if (wantAll || jsCats.isNotEmpty()) {
                            appendLine()
                            appendLine("-- MAIN PAGE (DOM / CSS / NETWORK / CONSOLE / STORAGE / PERF) --")
                            appendLine(prettyMain)
                        }
                        if (wantPlayer && lastIframeSnapshot.isNotBlank()) {
                            appendLine()
                            appendLine("-- PLAYER IFRAME --")
                            appendLine(lastIframeSnapshot)
                        }
                        if ((wantAll || categories.contains("timeline")) && crossWebViewTimeline.isNotBlank()) {
                            appendLine()
                            appendLine("-- RECORDED TIMELINE (CROSS-WEBVIEW) --")
                            appendLine(crossWebViewTimeline)
                        }
                        if (wantAppLogs && appLogsText.isNotBlank()) {
                            appendLine()
                            appendLine("-- APP RUNTIME LOGS --")
                            appendLine(appLogsText)
                        }
                    }
                    onResult(combined)
                }, delayMs)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(webView: WebView, settings: AppSettings) {
        this.webViewRef = webView
        this.currentSettings = settings
        hlsPrefetchEngine.updatePolicy(settings.hlsCacheLimitMb, settings.hlsCacheRetentionDays)

        // Apply isolated Chromium Multi-Profile BEFORE loading any URL
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            val targetProfile = settings.activeAccountId.ifBlank { Profile.DEFAULT_PROFILE_NAME }
            if (targetProfile != Profile.DEFAULT_PROFILE_NAME) {
                runCatching { WebViewCompat.setProfile(webView, targetProfile) }
                    .onFailure { debugLogger.log("APP", "setProfile($targetProfile) failed: ${it.message}", isError = true) }
            }
        }

        webView.setBackgroundColor(Color.parseColor("#08090D"))
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            onWebViewScrollYChanged(scrollY)
        }

        webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(DebugJsBridge(), "ReAnimeXLog")
        webView.addJavascriptInterface(NativeAppBridge(), "ReAnimeXNative")
        webView.webViewClient = createWebViewClient()
        webView.webChromeClient = createWebChromeClient()

        installDocumentStartScripts(webView, settings)
        debugLogger.log("APP", "WebView configured for ${SitePrefs.baseUrlFor(settings.activeDomain)}")
    }

    fun updateSettings(settings: AppSettings, reloadPage: Boolean = false, navigateToActiveDomain: Boolean = false) {
        val oldSettings = currentSettings
        currentSettings = settings
        hlsPrefetchEngine.updatePolicy(settings.hlsCacheLimitMb, settings.hlsCacheRetentionDays)
        val wv = webViewRef ?: return

        val needsReinstall = oldSettings.hlsPrefetchEnabled != settings.hlsPrefetchEnabled ||
            oldSettings.hlsPreloadMode != settings.hlsPreloadMode ||
            oldSettings.hlsManualSeconds != settings.hlsManualSeconds ||
            SitePrefs.extractHost(oldSettings.activeDomain) != SitePrefs.extractHost(settings.activeDomain)

        if (needsReinstall) {
            installDocumentStartScripts(wv, settings)
            if (oldSettings.activeDomain != settings.activeDomain) {
                debugLogger.log("APP", "Site target changed: ${oldSettings.activeDomain} -> ${settings.activeDomain}")
            }
        }
        if (navigateToActiveDomain) {
            wv.loadUrl(SitePrefs.baseUrlFor(settings.activeDomain))
        } else if (reloadPage) {
            wv.reload()
        }
    }

    private fun buildPlayerInjectionJs(settings: AppSettings): String {
        val cfg = JSONObject().apply {
            put("bufferBoost", settings.hlsPrefetchEnabled)
            put("preloadMode", settings.hlsPreloadMode)
            put("manualSeconds", settings.hlsManualSeconds)
            put("activeDomain", SitePrefs.extractHost(settings.activeDomain))
            put("isBackgroundDownloadOnly", isBackgroundDownloadOnly)
            put("downloadQuality", forcedQuality?.takeIf { it.isNotBlank() } ?: settings.downloadQuality)
        }
        return "window.__REANIMEX_CONFIG__=${cfg};\n$rawPlayerJs"
    }

    private fun installDocumentStartScripts(webView: WebView, settings: AppSettings) {
        runCatching { playerScriptHandler?.remove() }
        playerScriptHandler = null
        runCatching { downloadsUiScriptHandler?.remove() }
        downloadsUiScriptHandler = null

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val host = SitePrefs.extractHost(settings.activeDomain)
            val siteOrigins = buildSet {
                if (host.isNotBlank()) {
                    add("https://$host")
                    add("https://www.$host")
                }
                add("https://reanime.cz")
                add("https://reanime.to")
                add("https://reanime.wtf")
            }
            val bridgeOrigins = siteOrigins + "https://$OFFLINE_LOCAL_HOST"

            if (rawPlayerJs.isNotBlank()) {
                playerScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    buildPlayerInjectionJs(settings),
                    setOf("*")
                )
            }
            if (!isBackgroundDownloadOnly && rawDownloadsUiJs.isNotBlank()) {
                downloadsUiScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    rawDownloadsUiJs,
                    bridgeOrigins
                )
            }

            // #3: Origin-scoped WebMessageListener for mutating player/cache bridge calls + async JavaScriptReplyProxy ACKs
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                runCatching { WebViewCompat.removeWebMessageListener(webView, "ReAnimeXBridge") }
                runCatching {
                    WebViewCompat.addWebMessageListener(webView, "ReAnimeXBridge", bridgeOrigins) { _, message, _, isMainFrame, replyProxy ->
                        if (!isMainFrame) return@addWebMessageListener
                        val raw = message.data ?: return@addWebMessageListener
                        handleOriginScopedMessage(raw, replyProxy)
                    }
                }
            }
        }
    }

    private val disposed = java.util.concurrent.atomic.AtomicBoolean(false)
    private val bridgeAckExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ReAnimeX-BridgeIO").apply { isDaemon = true }
    }
    private val processedBridgeAcks: MutableMap<String, String> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 256
        }
    )

    private fun claimOrReplyCachedAck(reqId: String, replyProxy: JavaScriptReplyProxy?): Boolean {
        if (reqId.isBlank()) return true
        val existing = synchronized(processedBridgeAcks) {
            val prev = processedBridgeAcks[reqId]
            if (prev != null) {
                prev
            } else {
                processedBridgeAcks[reqId] = "IN_FLIGHT"
                null
            }
        }
        if (existing != null) {
            if (existing != "IN_FLIGHT" && replyProxy != null) {
                mainHandler.post { runCatching { replyProxy.postMessage(existing) } }
            }
            return false
        }
        return true
    }

    fun isDisposed(): Boolean = disposed.get()

    fun dispose() {
        if (disposed.compareAndSet(false, true)) {
            val wv = webViewRef
            webViewRef = null
            runCatching { playerScriptHandler?.remove() }
            playerScriptHandler = null
            runCatching { downloadsUiScriptHandler?.remove() }
            downloadsUiScriptHandler = null
            if (wv != null && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                runCatching { WebViewCompat.removeWebMessageListener(wv, "ReAnimeXBridge") }
            }
            mainHandler.removeCallbacksAndMessages(null)
            pendingRpcSearches.values.forEach { it.cancel() }
            pendingRpcSearches.clear()
            runCatching { bridgeAckExecutor.shutdown() }
            processedBridgeAcks.clear()
        }
    }

    private fun executeBridgeIo(task: () -> Unit) {
        if (disposed.get()) return
        runCatching {
            bridgeAckExecutor.execute {
                if (disposed.get()) return@execute
                task()
            }
        }
    }

    private fun postBridgeAck(replyProxy: JavaScriptReplyProxy?, requestId: String, hlsInstanceId: String, ok: Boolean, error: String? = null) {
        if (disposed.get() || replyProxy == null || requestId.isBlank()) return
        val ackJson = JSONObject().apply {
            put("type", "REANIMEX_BRIDGE_ACK")
            put("requestId", requestId)
            put("hlsInstanceId", hlsInstanceId)
            put("ok", ok)
            if (!error.isNullOrBlank()) put("error", error)
        }.toString()
        processedBridgeAcks[requestId] = ackJson
        mainHandler.post {
            runCatching { replyProxy.postMessage(ackJson) }
        }
    }

    private fun handleOriginScopedMessage(rawJson: String, replyProxy: JavaScriptReplyProxy? = null) {
        runCatching {
            val obj = JSONObject(rawJson)
            when (obj.optString("action")) {
                "reportRpcPlayback" -> {
                    if (!isBackgroundDownloadOnly) {
                        val payloadObj = obj.optJSONObject("payload") ?: obj
                        if (payloadObj.optBoolean("browsing", false)) {
                            mainHandler.post { onRpcPlaybackReported(null) }
                        } else {
                            val title = payloadObj.optString("title", "").trim()
                            if (title.isNotBlank()) {
                                val genresArr = payloadObj.optJSONArray("genres")
                                val genres = mutableListOf<String>()
                                if (genresArr != null) {
                                    for (i in 0 until genresArr.length()) {
                                        val g = genresArr.optString(i).trim()
                                        if (g.isNotBlank()) genres.add(g)
                                    }
                                }
                                val state = RpcPlaybackState(
                                    source = RpcSource.ONLINE_WEBVIEW,
                                    title = title,
                                    slug = payloadObj.optString("slug", "").trim(),
                                    episode = payloadObj.optString("ep", "").trim(),
                                    lang = payloadObj.optString("lang", "sub").trim(),
                                    posterUrl = payloadObj.optString("posterUrl", "").trim(),
                                    watchUrl = payloadObj.optString("watchUrl", "").trim(),
                                    isPlaying = payloadObj.optBoolean("isPlaying", true),
                                    positionSec = payloadObj.optDouble("positionSec", 0.0).coerceAtLeast(0.0),
                                    durationSec = payloadObj.optDouble("durationSec", 0.0).coerceAtLeast(0.0),
                                    isNsfw = payloadObj.optBoolean("isNsfw", false),
                                    genres = genres
                                )
                                mainHandler.post { onRpcPlaybackReported(state) }
                            }
                        }
                    }
                }
                "setActiveEpisodeKey" -> {
                    if (!isBackgroundDownloadOnly) {
                        hlsPrefetchEngine.activeEpisodeKey = obj.optString("episodeKey", "").trim()
                    }
                }
                "setEpisodePinned" -> {
                    hlsPrefetchEngine.setEpisodePinned(
                        obj.optString("episodeKey", ""),
                        obj.optBoolean("pinned", false)
                    )
                }
                "reportUiSnapshot" -> {
                    lastIframeSnapshot = obj.optString("snapshot", "")
                }
                "requestPip" -> {
                    mainHandler.post { onRequestPip() }
                }
                "pipState" -> {
                    val playing = obj.optBoolean("playing", true)
                    val subsVisible = obj.optBoolean("subsVisible", true)
                    val muted = obj.optBoolean("muted", false)
                    mainHandler.post { onPipStateChanged(playing, subsVisible, muted) }
                }
                "setWindowBrightness" -> {
                    val v = obj.optDouble("value", -1.0).toFloat()
                    mainHandler.post {
                        runCatching {
                            val act = context as? Activity
                            val lp = act?.window?.attributes
                            if (lp != null) {
                                lp.screenBrightness = if (v < 0f) {
                                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                } else {
                                    v.coerceIn(0.01f, 1.0f)
                                }
                                act.window.attributes = lp
                            }
                        }
                    }
                }
                "setMediaVolume" -> {
                    val v = obj.optDouble("value", 0.5).toFloat().coerceIn(0f, 1f)
                    mainHandler.post {
                        runCatching {
                            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                            if (am != null) {
                                val maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val target = kotlin.math.round(v * maxV).toInt().coerceIn(0, maxV)
                                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                            }
                        }
                    }
                }
                "saveWatchlistStatuses" -> {
                    val mapObj = obj.optJSONObject("statuses")
                    if (mapObj != null && mapObj.length() > 0) {
                        runCatching {
                            val sp = context.getSharedPreferences("reanimex_watchlist_cache", Context.MODE_PRIVATE)
                            val existing = runCatching {
                                JSONObject(sp.getString("status_map_json", "{}").orEmpty().ifBlank { "{}" })
                            }.getOrElse { JSONObject() }
                            val keys = mapObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val st = mapObj.optString(k).trim()
                                if (k.isNotBlank() && st.isNotBlank()) {
                                    existing.put(k, st)
                                }
                            }
                            sp.edit().putString("status_map_json", existing.toString()).apply()
                        }
                    }
                }
                "setAutoPipEnabled" -> {
                    val enabled = obj.optBoolean("enabled", false)
                    mainHandler.post { onToggleAutoPip(enabled) }
                }
                "videoBounds" -> {
                    val l = obj.optInt("left", 0)
                    val t = obj.optInt("top", 0)
                    val r = obj.optInt("right", 0)
                    val b = obj.optInt("bottom", 0)
                    if (r - l > 20 && b - t > 20) {
                        mainHandler.post { onVideoBoundsChanged(android.graphics.Rect(l, t, r, b)) }
                    }
                }
                "reportActiveUserProfile" -> {
                    val uname = obj.optString("username", "").trim()
                    val av = obj.optString("avatarUrl", "").trim()
                    if (uname.isNotBlank() || av.isNotBlank()) {
                        mainHandler.post { onActiveUserProfileDetected(uname, av) }
                    }
                }
                "queueBackgroundEpisodeDownload" -> {
                    val ek = obj.optString("episodeKey", "").trim()
                    val slug = obj.optString("slug", "").trim()
                    val title = obj.optString("title", "").trim()
                    val ep = obj.optString("ep", "1").trim()
                    val lang = obj.optString("lang", "sub").trim()
                    val server = obj.optString("server", "HD-1").trim()
                    val watchUrl = obj.optString("watchUrl", "").trim()
                    val posterUrl = obj.optString("posterUrl", "").trim()
                    val allAudioOv = if (obj.has("downloadAllAudio")) obj.optBoolean("downloadAllAudio") else null
                    val defLangOv = obj.optString("defaultAudioLang", "").trim().takeIf { it.isNotBlank() }
                    val qualOv = obj.optString("quality", "").trim().takeIf { it.isNotBlank() }
                    if (ek.isNotBlank() && (allAudioOv != null || defLangOv != null)) {
                        hlsPrefetchEngine.setEpisodeAudioOverrides(ek, allAudioOv, defLangOv)
                    }
                    if (watchUrl.startsWith("https://")) {
                        mainHandler.post {
                            onQueueBatchDownload(
                                listOf(
                                    BatchDownloadItem(
                                        episodeKey = ek,
                                        slug = slug,
                                        title = title,
                                        ep = ep,
                                        lang = lang,
                                        server = server,
                                        watchUrl = watchUrl,
                                        posterUrl = posterUrl,
                                        downloadAllAudioOverride = allAudioOv,
                                        defaultAudioLangOverride = defLangOv,
                                        qualityOverride = qualOv
                                    )
                                )
                            )
                        }
                    }
                }
                "recordDevToolsEvent" -> {
                    val ev = obj.optString("event", "").trim()
                    if (ev.isNotBlank()) {
                        onDevToolsTimelineEvent(ev)
                    }
                }
                "requestDownloadsSnapshot" -> {
                    mainHandler.post { onRequestDownloadsJson() }
                }
                "openNativeDownloadsTab" -> {
                    mainHandler.post { onOpenNativeDownloadsTab() }
                }
                "dismissNativeDownloadsTab" -> {
                    mainHandler.post { onDismissNativeDownloadsTab() }
                }
                "reportChromeMetrics" -> {
                    val hBottom = obj.optDouble("headerBottom", 65.0).toFloat().coerceIn(44f, 120f)
                    val bHeight = obj.optDouble("bottomNavHeight", 68.0).toFloat().coerceIn(48f, 120f)
                    mainHandler.post { onChromeMetricsChanged(hBottom, bHeight) }
                }
                "reportOfflineChromeAssets" -> {
                    val av = obj.optString("avatarUrl", "").trim()
                    val fr = obj.optString("frameUrl", "").trim()
                    val lg = obj.optString("logoUrl", "").trim()
                    if (av.isNotBlank() || lg.isNotBlank()) {
                        mainHandler.post { onOfflineChromeAssetsDetected(av, fr, lg) }
                    }
                }
                "openSettings" -> {
                    mainHandler.post { onOpenSettings() }
                }
                "saveFabPos" -> {
                    val dr = obj.optBoolean("dockedRight", true)
                    val yr = obj.optDouble("yRatio", 0.34).toFloat().coerceIn(0.08f, 0.82f)
                    mainHandler.post { onSaveFabPos(dr, yr) }
                }
                "toggleDevToolsRec" -> {
                    mainHandler.post { onToggleDevToolsRec() }
                }
                "openDevToolsExport" -> {
                    mainHandler.post { onOpenDevToolsExport() }
                }
                "saveRecPos" -> {
                    val xr = obj.optDouble("xRatio", 0.78).toFloat().coerceIn(0.01f, 0.88f)
                    val yr = obj.optDouble("yRatio", 0.14).toFloat().coerceIn(0.06f, 0.88f)
                    mainHandler.post { onSaveRecPos(xr, yr) }
                }
                "hideFloatingSnapshot" -> {
                    mainHandler.post { onHideFloatingSnapshot() }
                }
                "setSwipeHudStyle" -> {
                    val style = obj.optString("style", "").trim()
                    if (style.isNotBlank()) {
                        mainHandler.post { onSwipeHudStyleChanged(style) }
                    }
                }
                "navigateOnlinePath" -> {
                    val path = obj.optString("path", "").trim()
                    if (path.startsWith("/")) {
                        mainHandler.post { onNavigateOnlinePath(path) }
                    }
                }
                "requestFabConfig" -> {
                    mainHandler.post { onRequestFabConfig() }
                }
                "openInlineOfflinePlayer" -> {
                    val density = context.resources.displayMetrics.density
                    val ek = obj.optString("episodeKey", "").trim()
                    val slug = obj.optString("slug", "").trim()
                    val ep = obj.optString("ep", "").trim()
                    val lang = obj.optString("lang", "sub").trim()
                    val server = obj.optString("server", "HD-1").trim()
                    val leftPx = obj.optDouble("leftCssPx", 0.0).toFloat() * density
                    val docTopPx = obj.optDouble("docTopCssPx", obj.optDouble("topCssPx", 0.0)).toFloat() * density
                    val widthPx = obj.optDouble("widthCssPx", 0.0).toFloat() * density
                    val heightPx = obj.optDouble("heightCssPx", 0.0).toFloat() * density
                    val navBarPx = obj.optDouble("navBarCssPx", 56.0).toFloat() * density
                    val startPosSec = obj.optDouble("startPosSec", 0.0)
                    if (ek.isNotBlank() && startPosSec > 2.0) {
                        hlsPrefetchEngine.saveEpisodeResumePosition(ek, (startPosSec * 1000.0).toLong())
                    }
                    mainHandler.post {
                        onOpenInlineOfflinePlayer(ek, slug, ep, lang, server, leftPx, docTopPx, widthPx, heightPx, navBarPx)
                    }
                }
                "updateInlinePlayerRect" -> {
                    val density = context.resources.displayMetrics.density
                    val leftPx = obj.optDouble("leftCssPx", 0.0).toFloat() * density
                    val docTopPx = obj.optDouble("docTopCssPx", obj.optDouble("topCssPx", 0.0)).toFloat() * density
                    val widthPx = obj.optDouble("widthCssPx", 0.0).toFloat() * density
                    val heightPx = obj.optDouble("heightCssPx", 0.0).toFloat() * density
                    val navBarPx = obj.optDouble("navBarCssPx", 56.0).toFloat() * density
                    mainHandler.post { onUpdateInlinePlayerRect(leftPx, docTopPx, widthPx, heightPx, navBarPx) }
                }
                "closeInlineOfflinePlayer" -> {
                    mainHandler.post { onCloseInlineOfflinePlayer() }
                }
                "queueBatchEpisodeDownload" -> {
                    val batchAllAudio = if (obj.has("downloadAllAudio")) obj.optBoolean("downloadAllAudio") else null
                    val batchDefLang = obj.optString("defaultAudioLang", "").trim().takeIf { it.isNotBlank() }
                    val batchQuality = obj.optString("quality", "").trim().takeIf { it.isNotBlank() }
                    val arr = obj.optJSONArray("items")
                    if (arr != null && arr.length() > 0) {
                        val list = mutableListOf<BatchDownloadItem>()
                        for (i in 0 until arr.length()) {
                            val it = arr.optJSONObject(i) ?: continue
                            val wUrl = it.optString("watchUrl", "").trim()
                            if (wUrl.startsWith("https://")) {
                                val ek = it.optString("episodeKey", "").trim()
                                val itemAllAudio = if (it.has("downloadAllAudio")) it.optBoolean("downloadAllAudio") else batchAllAudio
                                val itemDefLang = it.optString("defaultAudioLang", "").trim().takeIf { s -> s.isNotBlank() } ?: batchDefLang
                                if (ek.isNotBlank() && (itemAllAudio != null || itemDefLang != null)) {
                                    hlsPrefetchEngine.setEpisodeAudioOverrides(ek, itemAllAudio, itemDefLang)
                                }
                                list.add(
                                    BatchDownloadItem(
                                        episodeKey = ek,
                                        slug = it.optString("slug", "").trim(),
                                        title = it.optString("title", "").trim(),
                                        ep = it.optString("ep", "1").trim(),
                                        lang = it.optString("lang", "sub").trim(),
                                        server = it.optString("server", "HD-1").trim(),
                                        watchUrl = wUrl,
                                        posterUrl = it.optString("posterUrl", "").trim(),
                                        seasonHint = it.optString("seasonHint", "").trim().takeIf { s -> s.isNotBlank() },
                                        downloadAllAudioOverride = itemAllAudio,
                                        defaultAudioLangOverride = itemDefLang,
                                        qualityOverride = it.optString("quality", "").trim().takeIf { s -> s.isNotBlank() } ?: batchQuality
                                    )
                                )
                            }
                        }
                        if (list.isNotEmpty()) {
                            mainHandler.post { onQueueBatchDownload(list) }
                        }
                    }
                }
                "setWebOverlayActive" -> {
                    val active = obj.optBoolean("active", false)
                    mainHandler.post { onWebOverlayActiveChanged(active) }
                }
                "setDownloadQuality" -> {
                    val q = obj.optString("quality", "auto").ifBlank { "auto" }
                    hlsPrefetchEngine.preferredQuality = q
                    mainHandler.post { onDownloadQualityChanged(q) }
                }
                "openOfflinePlayer" -> {
                    val ek = obj.optString("episodeKey", "").trim()
                    if (ek.isNotBlank()) mainHandler.post { onOpenOfflinePlayer(ek) }
                }
                "exportEpisodeDownload" -> {
                    val ek = obj.optString("episodeKey", "").trim()
                    if (ek.isNotBlank()) mainHandler.post { onExportEpisodeDownload(ek) }
                }
                "exportSeriesDownload" -> {
                    val sl = obj.optString("slug", "").trim()
                    val ti = obj.optString("title", "").trim()
                    if (sl.isNotBlank() || ti.isNotBlank()) mainHandler.post { onExportSeriesDownload(sl, ti) }
                }
                "deleteEpisodeDownload" -> {
                    val ek = obj.optString("episodeKey", "").trim()
                    if (ek.isNotBlank()) mainHandler.post { onDeleteEpisodeDownload(ek) }
                }
                "deleteSeriesDownload" -> {
                    val ti = obj.optString("title", "").trim()
                    if (ti.isNotBlank()) mainHandler.post { onDeleteSeriesDownload(ti) }
                }
                "toggleDownloadQueuePause" -> {
                    mainHandler.post { onToggleDownloadQueuePause() }
                }
                "reportAudioInventory" -> {
                    val reqId = obj.optString("requestId", "").trim()
                    val hlsId = obj.optString("hlsInstanceId", "").trim()
                    if (!claimOrReplyCachedAck(reqId, replyProxy)) return@runCatching
                    val epKey = resolveEpisodeKey(obj.optString("episodeKey"))
                    val invFinalized = obj.optBoolean("inventoryFinalized", false)
                    val explicitPresent = obj.optBoolean("explicitArrayPresent", false)
                    val selId = obj.optInt("selectedTrackId", -1)
                    val tracksArr = obj.optJSONArray("tracks")
                    val stageTimeoutMs = obj.optLong("stageTimeoutMs", 10_000L)
                    val ref = obj.optString("referer", "").ifBlank { null }
                    executeBridgeIo {
                        val persisted = runCatching {
                            hlsPrefetchEngine.saveEpisodeAudioInventory(
                                episodeKey = epKey,
                                generation = forcedGeneration,
                                hlsInstanceId = hlsId,
                                inventoryFinalized = invFinalized,
                                tracksArray = tracksArr,
                                explicitArrayPresent = explicitPresent,
                                selectedTrackId = selId,
                                referer = ref,
                                stageTimeoutMs = stageTimeoutMs
                            )
                        }.getOrNull()
                        postBridgeAck(replyProxy, reqId, hlsId, ok = persisted != null, error = if (persisted == null) "persist_inventory_failed" else null)
                    }
                }
                "reportAudioHarvestComplete" -> {
                    val reqId = obj.optString("requestId", "").trim()
                    val hlsId = obj.optString("hlsInstanceId", "").trim()
                    if (!claimOrReplyCachedAck(reqId, replyProxy)) return@runCatching
                    val epKey = resolveEpisodeKey(obj.optString("episodeKey"))
                    val allCaptured = obj.optBoolean("allCaptured", false)
                    val failObj = obj.optJSONObject("failedReasons")
                    val failMap = LinkedHashMap<String, String>()
                    if (failObj != null) {
                        val it = failObj.keys()
                        while (it.hasNext()) {
                            val k = it.next()
                            val v = failObj.optString(k, "").trim()
                            if (k.isNotBlank()) failMap[k] = v.ifBlank { "failed" }
                        }
                    }
                    executeBridgeIo {
                        val ok = runCatching {
                            hlsPrefetchEngine.markAudioHarvestComplete(
                                episodeKey = epKey,
                                generation = forcedGeneration,
                                hlsInstanceId = hlsId,
                                allCaptured = allCaptured,
                                failedReasons = failMap
                            )
                        }.getOrDefault(false)
                        postBridgeAck(replyProxy, reqId, hlsId, ok = ok, error = if (!ok) "mark_harvest_complete_failed" else null)
                    }
                }
                "reportCaptureProgress" -> {
                    val epKey = resolveEpisodeKey(obj.optString("episodeKey"))
                    val hlsId = obj.optString("hlsInstanceId", "").trim()
                    val stageTimeoutMs = obj.optLong("stageTimeoutMs", 10_000L)
                    val detail = obj.optString("detail", "")
                    hlsPrefetchEngine.reportCaptureProgress(epKey, forcedGeneration, hlsId, stageTimeoutMs, detail)
                }
                "saveEpisodeAudioTracks" -> {
                    hlsPrefetchEngine.saveEpisodeAudioTracks(
                        episodeKey = resolveEpisodeKey(obj.optString("episodeKey")),
                        tracksArray = obj.optJSONArray("tracks"),
                        referer = obj.optString("referer").ifBlank { null }
                    )
                }
                "saveExtraAudioManifest" -> {
                    val reqId = obj.optString("requestId", "").trim()
                    val hlsId = obj.optString("hlsInstanceId", "").trim()
                    if (!claimOrReplyCachedAck(reqId, replyProxy)) return@runCatching
                    val epKey = resolveEpisodeKey(obj.optString("episodeKey"))
                    val segsArr = obj.optJSONArray("segments")
                    if (segsArr != null && segsArr.length() > 0) {
                        val rid = obj.optString("renditionId", "").trim()
                        val name = obj.optString("name", "Audio")
                        val lang = obj.optString("lang", "und")
                        val trackUrl = obj.optString("url", "")
                        val codec = obj.optString("audioCodec", "")
                        val isDef = obj.optBoolean("isDefault", false)
                        val isSel = obj.optBoolean("isSelected", false)
                        val keysObj = obj.optJSONObject("keysByUri")
                        val ref = obj.optString("referer", "").ifBlank { null }
                        val stageTimeoutMs = obj.optLong("stageTimeoutMs", 10_000L)
                        executeBridgeIo {
                            val ok = runCatching {
                                hlsPrefetchEngine.saveExtraAudioManifestV2(
                                    episodeKey = epKey,
                                    generation = forcedGeneration,
                                    hlsInstanceId = hlsId,
                                    renditionId = rid,
                                    name = name,
                                    lang = lang,
                                    trackUrl = trackUrl,
                                    audioCodec = codec,
                                    isDefault = isDef,
                                    isSelected = isSel,
                                    segmentsArray = segsArr,
                                    keysObj = keysObj,
                                    referer = ref,
                                    stageTimeoutMs = stageTimeoutMs
                                )
                            }.getOrDefault(false)
                            postBridgeAck(replyProxy, reqId, hlsId, ok = ok, error = if (!ok) "persist_manifest_failed" else null)
                        }
                    } else {
                        val arr = obj.optJSONArray("urls")
                        val urls = if (arr != null) {
                            List(arr.length()) { idx -> arr.optString(idx, "").trim() }.filter { it.startsWith("http") }
                        } else emptyList()
                        if (urls.isNotEmpty()) {
                            hlsPrefetchEngine.saveExtraAudioManifest(
                                episodeKey = epKey,
                                name = obj.optString("name", "Audio"),
                                lang = obj.optString("lang", "und"),
                                trackUrl = obj.optString("url", ""),
                                isDefault = obj.optBoolean("isDefault", false),
                                segmentUrls = urls,
                                keyUrl = obj.optString("keyUrl", "").ifBlank { null },
                                keyIvHex = obj.optString("keyIvHex", "").ifBlank { null },
                                keyB64 = obj.optString("keyB64", "").ifBlank { null },
                                mediaSequence = obj.optLong("mediaSequence", 0L),
                                referer = obj.optString("referer", "").ifBlank { null }
                            )
                            postBridgeAck(replyProxy, reqId, hlsId, ok = true)
                        } else {
                            postBridgeAck(replyProxy, reqId, hlsId, ok = false, error = "empty_segments")
                        }
                    }
                }
                "saveEpisodeStreamExtras" -> {
                    val extrasEpKey = resolveEpisodeKey(obj.optString("episodeKey"))
                    val extrasReferer = obj.optString("referer").ifBlank { null }
                    hlsPrefetchEngine.saveEpisodeStreamExtras(
                        episodeKey = extrasEpKey,
                        tracksArray = obj.optJSONArray("tracks"),
                        introStart = obj.optDouble("introStart", -1.0),
                        introEnd = obj.optDouble("introEnd", -1.0),
                        outroStart = obj.optDouble("outroStart", -1.0),
                        outroEnd = obj.optDouble("outroEnd", -1.0),
                        referer = extrasReferer
                    )
                    val fontsArr = obj.optJSONArray("fonts")
                    if (fontsArr != null && fontsArr.length() > 0) {
                        val fontList = mutableListOf<String>()
                        for (i in 0 until fontsArr.length()) {
                            val u = fontsArr.optString(i, "").trim()
                            if (u.startsWith("http", ignoreCase = true)) fontList.add(u)
                        }
                        if (fontList.isNotEmpty()) {
                            hlsPrefetchEngine.cacheCustomSubtitleFonts(fontList, extrasReferer, extrasEpKey)
                        }
                    }
                }
                "saveEpisodeSubtitleUrl" -> {
                    hlsPrefetchEngine.cacheSubtitleUrlForEpisode(
                        episodeKey = resolveEpisodeKey(obj.optString("episodeKey")),
                        subtitleUrl = obj.optString("url"),
                        referer = obj.optString("referer").ifBlank { null }
                    )
                }
                "saveOfflineMetadata" -> {
                    hlsPrefetchEngine.saveOfflineMetadata(
                        slug = obj.optString("slug"),
                        episodeKey = obj.optString("episodeKey"),
                        ep = obj.optString("ep"),
                        animeJson = obj.optString("animeJson"),
                        commentsJson = obj.optString("commentsJson")
                    )
                }
                "registerEpisodeDownload" -> {
                    val regEk = obj.optString("episodeKey", "").trim()
                    val allAudOv = if (obj.has("downloadAllAudio")) obj.optBoolean("downloadAllAudio") else null
                    val defLangOv = obj.optString("defaultAudioLang", "").trim().takeIf { it.isNotBlank() }
                    if (regEk.isNotBlank() && (allAudOv != null || defLangOv != null)) {
                        hlsPrefetchEngine.setEpisodeAudioOverrides(regEk, allAudOv, defLangOv)
                    }
                    hlsPrefetchEngine.registerEpisodeDownload(
                        episodeKey = regEk,
                        slug = obj.optString("slug", ""),
                        title = obj.optString("title", ""),
                        ep = obj.optString("ep", "1"),
                        lang = obj.optString("lang", "sub"),
                        server = obj.optString("server", "HD-1"),
                        watchUrl = obj.optString("watchUrl", ""),
                        posterUrl = obj.optString("posterUrl", ""),
                        pin = true
                    )
                }
                "saveHlsKey" -> {
                    hlsPrefetchEngine.saveRawAesKey(
                        episodeKey = resolveEpisodeKey(obj.optString("episodeKey", "")),
                        isAudioTrack = obj.optBoolean("isAudioTrack", false),
                        keyB64 = obj.optString("keyB64", ""),
                        keyIvHex = obj.optString("keyIvHex", "")
                    )
                }
                "cancelBuffer" -> {
                    hlsPrefetchEngine.cancelAllEngine1Prefetches()
                }
                "builtInQualityUnavailable" -> {
                    if (!isBackgroundDownloadOnly) return@runCatching
                    val epKeyStr = resolveEpisodeKey(obj.optString("episodeKey", ""))
                    val reqQ = obj.optString("requestedQuality", "")
                    val levelsJson = obj.optJSONArray("levels")?.toString() ?: "[]"
                    onBuiltInQualityUnavailable(epKeyStr, reqQ, levelsJson)
                }
                "prefetchHls" -> {
                    val forceFull = obj.optBoolean("forceFull", false)
                    val userExplicitBuffer = obj.optBoolean("userExplicitBuffer", false)
                    if (!forceFull && !isBackgroundDownloadOnly && !userExplicitBuffer) return@runCatching
                    val arr = obj.optJSONArray("urls") ?: return@runCatching
                    val list = ArrayList<String>(arr.length())
                    for (i in 0 until arr.length()) {
                        val u = arr.optString(i)
                        if (u.startsWith("http://") || u.startsWith("https://")) list.add(u)
                    }
                    val dArr = obj.optJSONArray("durations")
                    val durs = if (dArr != null && dArr.length() == list.size) {
                        List(dArr.length()) { idx -> dArr.optDouble(idx, 5.0) }
                    } else null
                    if (list.isNotEmpty()) {
                        val epKeyStr = resolveEpisodeKey(obj.optString("episodeKey", ""))
                        val isAudio = obj.optBoolean("isAudioTrack", false)
                        val keyUrlStr = obj.optString("keyUrl", "")
                        val keyIvStr = obj.optString("keyIvHex", "")
                        val medSeq = obj.optLong("mediaSequence", 0L)
                        val hasDisc = obj.optBoolean("hasDiscontinuity", false)
                        val expectsSepAudio: Boolean? = if (obj.has("expectsSeparateAudio")) obj.optBoolean("expectsSeparateAudio") else null

                        val segMetaArr = obj.optJSONArray("segmentsMeta")
                        val normManifest: NormalizedTrackManifest? = if (segMetaArr != null && segMetaArr.length() > 0 && epKeyStr.isNotBlank() && (forceFull || isBackgroundDownloadOnly)) {
                            val normSegs = ArrayList<NormalizedSegment>(segMetaArr.length())
                            var prevCc: Int? = null
                            var anyFmp4 = false
                            for (si in 0 until segMetaArr.length()) {
                                val so = segMetaArr.optJSONObject(si) ?: continue
                                val su = so.optString("url", "")
                                if (!su.startsWith("http://") && !su.startsWith("https://")) continue
                                val sDur = so.optDouble("dur", 5.0).takeIf { it > 0.0 } ?: 5.0
                                val sSn = so.optLong("sn", medSeq + si.toLong())
                                val sCc = so.optInt("cc", 0)
                                val isDisc = prevCc != null && sCc != prevCc
                                prevCc = sCc
                                val sBr = if (!so.isNull("brStart") && !so.isNull("brLen")) {
                                    val st = so.optLong("brStart", -1L)
                                    val ln = so.optLong("brLen", -1L)
                                    if (st >= 0L && ln > 0L) ByteRangeSpec(st, ln) else null
                                } else null
                                val sMethod = so.optString("method", "").uppercase()
                                val sKeyUri = so.optString("keyUri", "").trim()
                                val sIvHex = so.optString("ivHex", "").trim()
                                val sKeyFmt = so.optString("keyFormat", "identity").ifBlank { "identity" }
                                val sEnc: TrackEncryptionState = when {
                                    sMethod == "NONE" -> TrackEncryptionState.ConfirmedPlaintext
                                    sMethod == "AES-128" && !sKeyFmt.equals("identity", ignoreCase = true) ->
                                        TrackEncryptionState.Unsupported(sMethod, sKeyFmt)
                                    sMethod == "AES-128" && sKeyUri.isNotBlank() ->
                                        TrackEncryptionState.ConfirmedAes128(sKeyUri, sIvHex, "identity")
                                    sMethod == "AES-128" ->
                                        TrackEncryptionState.MissingKey("", "AES-128 segment missing key URI")
                                    sMethod.isNotBlank() ->
                                        TrackEncryptionState.Unsupported(sMethod, sKeyFmt)
                                    sKeyUri.isNotBlank() && sKeyFmt.equals("identity", ignoreCase = true) ->
                                        TrackEncryptionState.ConfirmedAes128(sKeyUri, sIvHex, "identity")
                                    sKeyUri.isNotBlank() ->
                                        TrackEncryptionState.Unsupported(sMethod.ifBlank { "DRM" }, sKeyFmt)
                                    keyUrlStr.isNotBlank() ->
                                        TrackEncryptionState.ConfirmedAes128(keyUrlStr, keyIvStr, "identity")
                                    else -> TrackEncryptionState.Unknown
                                }
                                val sInitUri = so.optString("initUri", "").trim()
                                val sInitMap = if (sInitUri.startsWith("http://") || sInitUri.startsWith("https://")) {
                                    anyFmp4 = true
                                    val iBr = if (!so.isNull("initBrStart") && !so.isNull("initBrLen")) {
                                        val st = so.optLong("initBrStart", -1L)
                                        val ln = so.optLong("initBrLen", -1L)
                                        if (st >= 0L && ln > 0L) ByteRangeSpec(st, ln) else null
                                    } else null
                                    InitMapSpec(uri = sInitUri, byteRange = iBr, encryption = sEnc)
                                } else null
                                if (su.substringBefore("?").lowercase().let { it.endsWith(".m4s") || it.endsWith(".mp4") }) {
                                    anyFmp4 = true
                                }
                                normSegs.add(
                                    NormalizedSegment(
                                        index = normSegs.size,
                                        url = su,
                                        durationSec = sDur,
                                        mediaSequence = sSn,
                                        discontinuitySeq = sCc,
                                        isDiscontinuity = isDisc,
                                        byteRange = sBr,
                                        encryption = sEnc,
                                        initMap = sInitMap,
                                        isGap = so.optBoolean("gap", false)
                                    )
                                )
                            }
                            if (normSegs.isNotEmpty()) {
                                NormalizedTrackManifest(
                                    episodeKey = epKeyStr,
                                    isAudioTrack = isAudio,
                                    segments = normSegs,
                                    mediaSequenceStart = medSeq,
                                    hasDiscontinuity = hasDisc,
                                    isFmp4 = anyFmp4,
                                    watchUrl = obj.optString("referer", ""),
                                    expectsSeparateAudio = expectsSepAudio
                                )
                            } else null
                        } else null

                        if (isBackgroundDownloadOnly && forcedGeneration <= 0L) return@runCatching
                        hlsPrefetchEngine.prefetchExactUrls(
                            urls = list,
                            referer = obj.optString("referer", ""),
                            episodeKey = epKeyStr,
                            preloadMode = currentSettings.hlsPreloadMode,
                            manualSeconds = currentSettings.hlsManualSeconds,
                            durations = durs,
                            startIndex = obj.optInt("startIndex", 0),
                            forceFull = forceFull,
                            isAudioTrack = isAudio,
                            keyUrl = keyUrlStr,
                            keyIvHex = keyIvStr,
                            fromBackground = isBackgroundDownloadOnly,
                            mediaSequence = medSeq,
                            hasDiscontinuity = hasDisc,
                            normalizedManifest = normManifest,
                            originatingGeneration = forcedGeneration,
                            userExplicitBuffer = userExplicitBuffer
                        )
                    }
                }
            }
        }
    }

    private fun createWebViewClient() = object : WebViewClientCompat() {
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest
        ): WebResourceResponse? {
            val uri = request.url ?: return null
            val host = uri.host?.lowercase() ?: return null
            val path = uri.path ?: ""
            val settings = currentSettings

            if (host == OFFLINE_LOCAL_HOST) {
                return serveOfflineLocalAsset(uri, path)
            }

            if (settings.adBlockEnabled) {
                val accept = request.requestHeaders["Accept"] ?: request.requestHeaders["accept"]
                if (adBlocker.isBlocked(uri, settings.activeDomain, request.isForMainFrame, accept)) {
                    return adBlocker.emptyBlockedResponse()
                }
            }

            // Passively capture custom ASS subtitle fonts (.ttf/.otf/.woff/.woff2) loaded by player iframes / JASSUB Web Workers
            val lowerPath = path.lowercase()
            if ((lowerPath.endsWith(".ttf") || lowerPath.endsWith(".otf") ||
                    lowerPath.endsWith(".woff") || lowerPath.endsWith(".woff2")) &&
                !lowerPath.contains("inter-") && !lowerPath.contains("roboto")
            ) {
                val fontUrl = uri.toString()
                val fontRef = request.requestHeaders?.get("Referer") ?: request.requestHeaders?.get("referer")
                val targetEpKey = if (isBackgroundDownloadOnly && !forcedEpisodeKey.isNullOrBlank()) {
                    forcedEpisodeKey
                } else {
                    resolveEpisodeKey(hlsPrefetchEngine.activeEpisodeKey)
                }
                hlsPrefetchEngine.cacheCustomSubtitleFonts(listOf(fontUrl), fontRef, targetEpKey)
            }

            if (!request.isForMainFrame) {
                val prefetched = hlsPrefetchEngine.interceptIfApplicable(request, forcedEpisodeKey = forcedEpisodeKey, originatingGeneration = forcedGeneration, fromBackground = isBackgroundDownloadOnly)
                if (prefetched != null) return prefetched
            }

            // In background-download-only WebViews, block video/audio/image/font decoding after .m3u8 capture
            // so zero audio leaks and zero frames are decoded in the background.
            if (isBackgroundDownloadOnly && !request.isForMainFrame) {
                val lp = lowerPath
                if (lp.endsWith(".ts") || lp.endsWith(".m4s") || lp.endsWith(".mp4") || lp.endsWith(".webm") ||
                    lp.endsWith(".m4v") || lp.endsWith(".m4a") || lp.endsWith(".cmfv") || lp.endsWith(".cmfa") ||
                    lp.endsWith(".aac") || lp.endsWith(".mp3") || lp.endsWith(".ogg") ||
                    lp.endsWith(".jpg") || lp.endsWith(".jpeg") || lp.endsWith(".png") || lp.endsWith(".webp") ||
                    lp.endsWith(".ttf") || lp.endsWith(".otf") || lp.endsWith(".woff") || lp.endsWith(".woff2")) {
                    return WebResourceResponse(
                        "application/octet-stream",
                        null,
                        200,
                        "OK",
                        mapOf("Access-Control-Allow-Origin" to "*"),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
            }

            return super.shouldInterceptRequest(view, request)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url ?: return false
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") {
                if (!request.isForMainFrame || !request.hasGesture()) return true
                if (scheme == "javascript" || scheme == "file" || scheme == "content" || scheme == "intent") return true
                return runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                }.getOrDefault(true)
            }

            val host = uri.host?.lowercase() ?: return false
            val settings = currentSettings

            if (!request.isForMainFrame) return false
            if (isInternalHost(host, settings.activeDomain) ||
                host == "cloudflare.com" ||
                host.endsWith(".cloudflare.com")
            ) {
                return false
            }

            if (!request.hasGesture()) {
                return true
            }

            if (settings.adBlockEnabled && adBlocker.isBlocked(uri, settings.activeDomain, isMainFrame = true, acceptHeader = null)) {
                return true
            }

            runCatching {
                CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
            }.onFailure {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            url?.let(onUrlChanged)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            url?.let(onUrlChanged)
            onCanGoBackChanged(view.canGoBack())
        }

        override fun onPageFinished(view: WebView, url: String?) {
            super.onPageFinished(view, url)
            url?.let(onUrlChanged)
            onCanGoBackChanged(view.canGoBack())
            pushBlurUiEnabled(currentSettings.blurUiEnabled)
                    pushSwipeHudStyle(currentSettings.swipeHudStyle)
            val allAudFlag = if (currentSettings.downloadAllAudio) "true" else "false"
            view.evaluateJavascript("try{window.__rxDownloadAllAudio=$allAudFlag;}catch(_){}", null)
            if (url != null && (url.contains("/watch/") || url.contains("/anime/") || url.contains("/watchlist") || url.contains(OFFLINE_LOCAL_HOST))) {
                onRequestDownloadsJson()
            }
            if (!isBackgroundDownloadOnly && url != null && url.startsWith("https://")) {
                val rpcJs = """
                    (function(){
                      if (window.__reanimexRpcWatcherInstalled) return;
                      window.__reanimexRpcWatcherInstalled = true;
                      var rpcMetaCache = null;
                      var rpcLastBrowsingHref = '';
                      function emitRpc() {
                        try {
                          if (!window.ReAnimeXBridge || !window.ReAnimeXBridge.postMessage) return;
                          var path = location.pathname || '';
                          var m = path.match(/\/watch\/([^\/?#]+)/i);
                          if (!m) {
                            rpcMetaCache = null;
                            if (rpcLastBrowsingHref !== location.href) {
                              rpcLastBrowsingHref = location.href;
                              window.ReAnimeXBridge.postMessage(JSON.stringify({ action: 'reportRpcPlayback', browsing: true }));
                            }
                            return;
                          }
                          rpcLastBrowsingHref = '';
                          var href = location.href;
                          var slug = decodeURIComponent(m[1] || '');
                          var qs = new URLSearchParams(location.search || '');
                          var ep = qs.get('ep') || (path.match(/ep(?:isode)?[-_]?(\d+(?:\.\d+)?)/i) || [])[1] || '1';
                          var lang = /\bdub\b/i.test(qs.get('lang') || '') ? 'dub' : 'sub';
                          if (!rpcMetaCache || rpcMetaCache.href !== href || (!rpcMetaCache.posterUrl && rpcMetaCache.tries < 3)) {
                            function pickGoodTitle() {
                              var bad = /^(en\s*jp|jp\s*en|en|jp|sub|dub|home|watch|re:?anime)$/i;
                              var cands = [];
                              var h1 = document.querySelector('main h1, article h1, .anime-detail h1, h1');
                              if (h1 && h1.textContent) cands.push(h1.textContent);
                              var bc = document.querySelector('nav a[href*="/anime/"], a[href*="/anime/"]');
                              if (bc && bc.textContent) cands.push(bc.textContent);
                              if (document.title) cands.push(document.title);
                              for (var i = 0; i < cands.length; i++) {
                                var t = String(cands[i] || '').replace(/^watch\s+/i, '').replace(/\s+episode\s+\d+.*$/i, '').replace(/\s*[-|·]\s*re:?anime.*$/i, '').replace(/\s+/g, ' ').trim();
                                if (t && t.length >= 2 && !bad.test(t)) return t;
                              }
                              return slug.replace(/-[a-z0-9]{5,7}$/i, '').replace(/-/g, ' ').replace(/\b\w/g, function(c){ return c.toUpperCase(); }).trim();
                            }
                            var posterEl = document.querySelector('img[src*="poster"], img[src*="cover"], .film-poster img, [class*="poster"] img');
                            var posterUrl = posterEl ? (posterEl.currentSrc || posterEl.src || '') : '';
                            var mainEl = document.querySelector('main, article, .anime-detail') || document.body;
                            var pageText = (mainEl ? (mainEl.textContent || '') : '').slice(0, 3500);
                            var isNsfw = /\b(18\+|R\+|Rx|Hentai|Erotica|Adult Only|NSFW)\b/i.test(pageText);
                            var genres = [];
                            document.querySelectorAll('a[href*="/genre/"], .genre, .badge, [class*="tag"]').forEach(function(el){
                              var t = (el.textContent || '').trim();
                              if (t && t.length <= 24 && genres.length < 12) genres.push(t);
                            });
                            var prevTries = (rpcMetaCache && rpcMetaCache.href === href) ? (rpcMetaCache.tries || 0) : 0;
                            rpcMetaCache = { href: href, title: pickGoodTitle(), posterUrl: posterUrl, isNsfw: isNsfw, genres: genres, tries: prevTries + 1 };
                          }
                          var vid = document.querySelector('video');
                          var ifrState = window.__reanimexIframeRpcState || null;
                          var isPlaying = vid ? (!vid.paused && !vid.ended) : (ifrState ? !!ifrState.isPlaying : true);
                          var pos = (vid && isFinite(vid.currentTime)) ? vid.currentTime : (ifrState && isFinite(ifrState.positionSec) ? ifrState.positionSec : 0);
                          var dur = (vid && isFinite(vid.duration) && vid.duration > 0) ? vid.duration : (ifrState && isFinite(ifrState.durationSec) ? ifrState.durationSec : 0);
                          window.ReAnimeXBridge.postMessage(JSON.stringify({ action: 'reportRpcPlayback',
                            browsing: false,
                            title: rpcMetaCache.title,
                            slug: slug,
                            ep: String(ep),
                            lang: lang,
                            posterUrl: rpcMetaCache.posterUrl,
                            watchUrl: href,
                            isPlaying: isPlaying,
                            positionSec: pos,
                            durationSec: dur,
                            isNsfw: rpcMetaCache.isNsfw,
                            genres: rpcMetaCache.genres
                          }));
                        } catch (_) {}
                      }
                      setTimeout(emitRpc, 1200);
                      if (window.__reanimexRpcInterval) clearInterval(window.__reanimexRpcInterval);
                      window.__reanimexRpcInterval = setInterval(function() {
                        if (!document.hidden) emitRpc();
                      }, 4500);
                      window.addEventListener('message', function(ev) {
                        var d = ev && ev.data;
                        if (d && d.type === 'REANIMEX_RPC_VIDEO_STATE') {
                          window.__reanimexIframeRpcState = {
                            isPlaying: !!d.isPlaying,
                            positionSec: Number(d.positionSec) || 0,
                            durationSec: Number(d.durationSec) || 0
                          };
                          emitRpc();
                        }
                      });
                      document.addEventListener('play', emitRpc, true);
                      document.addEventListener('pause', emitRpc, true);
                      document.addEventListener('seeked', emitRpc, true);
                    })();
                """.trimIndent()
                view.evaluateJavascript(rpcJs, null)
            }
            COOKIE_FLUSH_EXECUTOR.execute { runCatching { CookieManager.getInstance().flush() } }
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: androidx.webkit.WebResourceErrorCompat
        ) {
            super.onReceivedError(view, request, error)
            if (request.isForMainFrame) {
                val u = request.url?.toString().orEmpty()
                if (u.startsWith("https://") && !u.startsWith("https://offline.reanimex.local")) {
                    mainHandler.post { onOfflineErrorDetected() }
                }
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            debugLogger.log("APP", "WebView renderer gone (didCrash=${detail.didCrash()}); recovering", isError = true)
            pendingRpcSearches.values.forEach { it.cancel() }
            pendingRpcSearches.clear()
            runCatching { playerScriptHandler?.remove() }
            playerScriptHandler = null
            runCatching { downloadsUiScriptHandler?.remove() }
            downloadsUiScriptHandler = null
            webViewRef = null
            onRendererCrashed()
            return true
        }
    }

    private fun createWebChromeClient() = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            onProgressChanged(newProgress)
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            if (consoleMessage != null) {
                val lvl = consoleMessage.messageLevel()
                val isErr = lvl == ConsoleMessage.MessageLevel.ERROR
                val msg = consoleMessage.message() ?: ""
                if (isErr || msg.contains("Re:ANIME", ignoreCase = true) || msg.contains("ReAnimeX", ignoreCase = true)) {
                    val src = consoleMessage.sourceId()?.substringAfterLast("/") ?: "page"
                    debugLogger.log("JS", "$msg ($src:${consoleMessage.lineNumber()})", isError = isErr)
                }
            }
            return super.onConsoleMessage(consoleMessage)
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view != null && callback != null) {
                onEnterFullscreen(view, callback)
            }
        }

        override fun onHideCustomView() {
            onExitFullscreen()
        }
    }

    private fun serveOfflineLocalAsset(uri: Uri, path: String): WebResourceResponse {
        val cors = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store")
        fun notFound(): WebResourceResponse = WebResourceResponse(
            "text/plain", "UTF-8", 404, "Not Found", cors, ByteArrayInputStream(ByteArray(0))
        )
        return when (path.trimEnd('/')) {
            "", "/downloads" -> {
                val hasCachedAvatar = runCatching {
                    val f = java.io.File(java.io.File(context.filesDir, "offline_chrome"), "avatar.img")
                    f.exists() && f.length() > 64L
                }.getOrDefault(false)
                val html = runCatching { context.assets.open("offline/downloads.html").bufferedReader(Charsets.UTF_8).use { it.readText() } }
                    .getOrElse { "<html><head></head><body style='background:#000;color:#fff'>Offline Downloads</body></html>" }
                val injected = html.replace(
                    "</head>",
                    "<script>window.__REANIMEX_OFFLINE_LOGGED_IN__=$hasCachedAvatar;</script></head>"
                )
                WebResourceResponse("text/html", "UTF-8", 200, "OK", cors, ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8)))
            }
            "/downloads_ui.js" -> {
                val bytes = rawDownloadsUiJs.toByteArray(Charsets.UTF_8)
                WebResourceResponse("application/javascript", "UTF-8", 200, "OK", cors, ByteArrayInputStream(bytes))
            }
            "/cache/avatar", "/cache/frame", "/cache/logo" -> {
                val fname = when (path.trimEnd('/')) {
                    "/cache/avatar" -> "avatar.img"
                    "/cache/frame" -> "avatar_frame.img"
                    else -> "logo.img"
                }
                val f = java.io.File(java.io.File(context.filesDir, "offline_chrome"), fname)
                if (f.exists() && f.length() > 64L) {
                    WebResourceResponse("image/png", null, 200, "OK", cors, java.io.FileInputStream(f))
                } else notFound()
            }
            "/poster" -> {
                val rawUrl = uri.getQueryParameter("url").orEmpty().trim()
                if (rawUrl.isBlank()) return notFound()
                val hash = runCatching {
                    java.security.MessageDigest.getInstance("SHA-256")
                        .digest(rawUrl.toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it) }.take(24)
                }.getOrNull() ?: return notFound()
                val f = java.io.File(java.io.File(context.filesDir, "hls_persistent_cache/posters"), "$hash.img")
                if (f.exists() && f.length() > 64L) {
                    WebResourceResponse("image/jpeg", null, 200, "OK", cors, java.io.FileInputStream(f))
                } else notFound()
            }
            else -> notFound()
        }
    }

    private fun isInternalHost(host: String, activeDomain: String): Boolean {
        val active = SitePrefs.extractHost(activeDomain)
        return host == OFFLINE_LOCAL_HOST ||
            host == active ||
            host.endsWith(".$active") ||
            host == "reanime.cz" ||
            host.endsWith(".reanime.cz") ||
            host == "reanime.to" ||
            host.endsWith(".reanime.to") ||
            host == "reanime.wtf" ||
            host.endsWith(".reanime.wtf")
    }

    companion object {
        private val COOKIE_FLUSH_EXECUTOR = Executors.newSingleThreadExecutor { r ->
            Thread(r, "ReAnimeX-CookieFlush").apply { isDaemon = true }
        }
        const val OFFLINE_LOCAL_HOST = "offline.reanimex.local"
        const val OFFLINE_DOWNLOADS_URL = "https://offline.reanimex.local/downloads"
    }
}
