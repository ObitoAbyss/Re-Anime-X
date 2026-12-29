package com.obitoabyss.reanimex

import android.Manifest
import android.app.ActivityManager
import android.app.PendingIntent
import com.obitoabyss.reanimex.ui.theme.DangerRed
import androidx.core.app.NotificationCompat
import android.app.NotificationManager
import android.app.NotificationChannel
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.util.Rational
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import java.net.URLEncoder
import com.obitoabyss.reanimex.web.AniyomiExtensionManager
import com.obitoabyss.reanimex.web.ExtensionResolvedEpisode
import kotlinx.coroutines.CompletableDeferred
import com.obitoabyss.reanimex.web.AniyomiExtensionUpdater
import com.obitoabyss.reanimex.web.BatchDownloadItem
import com.obitoabyss.reanimex.web.InstalledAniyomiExtension
import com.obitoabyss.reanimex.ui.DiscordLoginWebViewDialog
import com.obitoabyss.reanimex.ui.DiscordRpcSettingsSheet
import com.obitoabyss.reanimex.web.DiscordRpcManager
import com.obitoabyss.reanimex.web.RemoteAniyomiExtension
import com.obitoabyss.reanimex.web.RpcPlaybackState
import com.obitoabyss.reanimex.web.RpcSource
import com.obitoabyss.reanimex.ui.AsyncRemoteImage
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.IosShare
import com.obitoabyss.reanimex.ui.ReAnimePillBar
import com.obitoabyss.reanimex.ui.LocalBlurUiEnabled
import com.obitoabyss.reanimex.ui.blockUnderlyingTouchAndScroll
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.obitoabyss.reanimex.ui.LocalSheetBackdropBitmap
import com.obitoabyss.reanimex.ui.captureRegionBlurredBackdrop
import com.obitoabyss.reanimex.ui.captureViewRegionBlurredBackdrop
import com.obitoabyss.reanimex.ui.captureWindowBlurredBackdrop
import com.obitoabyss.reanimex.ui.ReConfirmDialog
import com.obitoabyss.reanimex.ui.ReGlassDialog
import com.obitoabyss.reanimex.ui.QualityUnavailableSheet
import com.obitoabyss.reanimex.ui.captureRegionBlurredBackdrop
import com.obitoabyss.reanimex.ui.ReDivider
import com.obitoabyss.reanimex.ui.ActiveMpvPipBridge
import com.obitoabyss.reanimex.ui.ReAnimeMpvPlayerBox
import com.obitoabyss.reanimex.ui.OfflinePlayerScreen
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.Download
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.asImageBitmap
import com.obitoabyss.reanimex.data.OfflineChromeBitmaps
import com.obitoabyss.reanimex.data.OfflineChromeCache
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Person
import androidx.compose.animation.AnimatedVisibility
import android.net.NetworkCapabilities
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.os.Build
import android.widget.Toast
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import android.widget.FrameLayout
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.obitoabyss.reanimex.ui.theme.TextPrimary
import com.obitoabyss.reanimex.ui.theme.TextMuted
import com.obitoabyss.reanimex.ui.theme.ObsidianSurface
import com.obitoabyss.reanimex.ui.theme.ObsidianCard
import com.obitoabyss.reanimex.ui.theme.ObsidianBorder
import com.obitoabyss.reanimex.ui.theme.CyanAccent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import com.obitoabyss.reanimex.data.AppReleaseInfo
import com.obitoabyss.reanimex.data.AppUpdater
import com.obitoabyss.reanimex.data.DebugLogger
import com.obitoabyss.reanimex.data.SitePrefs
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.obitoabyss.reanimex.service.DownloadForegroundService
import com.obitoabyss.reanimex.web.DownloadProgressState
import com.obitoabyss.reanimex.web.DownloadQueueManager
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.isActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import com.obitoabyss.reanimex.web.OwnershipClaimResult
import com.obitoabyss.reanimex.web.OwnershipLease
import com.obitoabyss.reanimex.web.AniyomiMatcherRules
import com.obitoabyss.reanimex.web.DownloadOwnershipRegistry
import com.obitoabyss.reanimex.web.DownloadOwner
import com.obitoabyss.reanimex.web.DownloadStatus
import com.obitoabyss.reanimex.web.QueuedDownloadItem
import com.obitoabyss.reanimex.ui.SettingsSheet
import com.obitoabyss.reanimex.ui.settings.SettingsActions
import com.obitoabyss.reanimex.ui.settings.SettingsUiState
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.ObsidianBg
import com.obitoabyss.reanimex.ui.theme.ReAnimeXTheme
import com.obitoabyss.reanimex.web.AdBlocker
import com.obitoabyss.reanimex.web.EpisodeDownloadMeta
import com.obitoabyss.reanimex.web.CaptureBarrierSession
import com.obitoabyss.reanimex.web.HarvestTerminalState
import com.obitoabyss.reanimex.web.HlsPrefetchEngine
import com.obitoabyss.reanimex.web.OfflineAnimeMeta
import com.obitoabyss.reanimex.web.OfflineEpisodeDetails
import com.obitoabyss.reanimex.web.OfflinePlaybackMedia
import com.obitoabyss.reanimex.web.ReAnimeWebController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.obitoabyss.reanimex.web.ExtensionStreamType


private data class ActiveOfflineSession(
    val episode: EpisodeDownloadMeta,
    val playlistFile: java.io.File?,
    val playbackMedia: OfflinePlaybackMedia?,
    val subtitleFile: java.io.File?,
    val animeMeta: OfflineAnimeMeta,
    val episodeDetails: OfflineEpisodeDetails,
    val siblings: List<EpisodeDownloadMeta>
)

private data class ActiveInlineOfflineSession(
    val episode: EpisodeDownloadMeta,
    val playbackMedia: OfflinePlaybackMedia?,
    val subtitleFile: java.io.File?,
    val episodeDetails: OfflineEpisodeDetails,
    val leftPx: Float,
    val docTopPx: Float,
    val widthPx: Float,
    val heightPx: Float,
    val navBarPx: Float
)

class MainActivity : FragmentActivity() {
    private lateinit var sitePrefs: SitePrefs
    private lateinit var adBlocker: AdBlocker
    private lateinit var debugLogger: DebugLogger
    private lateinit var hlsPrefetchEngine: HlsPrefetchEngine
    private lateinit var downloadQueueManager: DownloadQueueManager
    private lateinit var aniyomiExtensionManager: AniyomiExtensionManager
    private val extensionScanInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private lateinit var discordRpcManager: DiscordRpcManager
    private val downloadOwnershipRegistry = DownloadOwnershipRegistry()
    private val extensionResolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeResolverJobs = ConcurrentHashMap<String, Job>()

    private fun isAnyExtensionResolving(): Boolean = activeResolverJobs.values.any { it.isActive }

    private fun cancelResolverAndReleaseOwner(episodeKey: String) {
        val clean = episodeKey.trim()
        activeResolverJobs.remove(clean)?.cancel()
        downloadOwnershipRegistry.forceRelease(clean)
    }

    private fun cancelAllResolversAndReleaseOwners() {
        activeResolverJobs.values.forEach { it.cancel() }
        activeResolverJobs.clear()
        downloadOwnershipRegistry.releaseAll()
    }
    private val installedExtensionsState = mutableStateOf<List<InstalledAniyomiExtension>>(emptyList())

    private var webViewContainer: FrameLayout? = null
    @Volatile private var modalOverlayBlockingWebView: Boolean = false
    private var webView: WebView? = null
    private var activeController: ReAnimeWebController? = null
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var fullscreenContainer: FrameLayout? = null
    @Volatile private var lastVisitedUrl: String? = null
    private var renderCrashCount = 0
    private var renderCrashWindowStart = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

    // True Activity PiP state (with soft .ass / libass subtitles + CC & Play/Pause RemoteActions)
    private val isInPipModeState = mutableStateOf(false)
    private val isFullscreenState = mutableStateOf(false)
    private val activeUrlState = mutableStateOf("")
    private val canGoBackState = mutableStateOf(false)
    private val loadProgressStateHolder = mutableIntStateOf(0)
    private var pipPlaying: Boolean = true
    private var pipSubsVisible: Boolean = true
    private var pipSourceRect: android.graphics.Rect? = null
    private var pipMuted: Boolean = false
    private var activeSettings: com.obitoabyss.reanimex.data.AppSettings = com.obitoabyss.reanimex.data.AppSettings()
    private var onSettingsAutoUpdated: ((com.obitoabyss.reanimex.data.AppSettings) -> Unit)? = null
    private val crossWebViewTimeline = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var globalRecordingActive: Boolean = false
    private var bgDownloadWebView: WebView? = null
    private var bgDownloadController: ReAnimeWebController? = null
    private var bgDownloadTimeoutRunnable: Runnable? = null
    private var bgDownloadOverallCeilingRunnable: Runnable? = null
    private var bgDownloadFinishRunnable: Runnable? = null
    private var activeCaptureBarrier: CaptureBarrierSession? = null
    @Volatile private var bgDownloadGeneration: Long = 0L
    private val bgDownloadQueue = ArrayDeque<BatchDownloadItem>()
    private var onOfflineDetectedCallback: (() -> Unit)? = null
    private var onOpenDownloadsTabCallback: (() -> Unit)? = null
    private var onDismissDownloadsTabCallback: (() -> Unit)? = null
    private var onOpenOfflinePlayerByKeyCallback: ((String) -> Unit)? = null
    private var onDownloadQualitySyncedCallback: ((String) -> Unit)? = null
    private val chromeHeaderBottomDpState = mutableFloatStateOf(65f)
    private val chromeBottomNavHeightDpState = mutableFloatStateOf(68f)
    private val offlineChromeBitmapsState = mutableStateOf(OfflineChromeBitmaps())
    private var onOpenSettingsCallback: (() -> Unit)? = null
    private var onSaveFabPosCallback: ((Boolean, Float) -> Unit)? = null
    private var onToggleRecCallback: (() -> Unit)? = null
    private var onOpenDevToolsExportCallback: (() -> Unit)? = null
    private var onSaveRecPosCallback: ((Float, Float) -> Unit)? = null
    private var onHideFloatingSnapshotCallback: (() -> Unit)? = null
    private var onSwipeHudStyleChangedCallback: ((String) -> Unit)? = null
    private var onNavigateOnlinePathCallback: ((String) -> Unit)? = null
    private var onRequestFabConfigCallback: (() -> Unit)? = null
    private var onOpenInlineOfflineCallback: ((String, String, String, String, String, Float, Float, Float, Float, Float) -> Unit)? = null
    private var onUpdateInlineRectCallback: ((Float, Float, Float, Float, Float) -> Unit)? = null
    private var onClearInlineOfflineCallback: (() -> Unit)? = null
    private var onWebOverlayActiveCallback: ((Boolean) -> Unit)? = null
    private var bootInitialSettings: com.obitoabyss.reanimex.data.AppSettings? = null
    private val pendingOpenDownloadsState = mutableStateOf(false)
    private val pendingOpenUpdateState = mutableStateOf(false)

    private fun handleDeepLinkIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("reanimex_open_downloads", false)) {
            intent.removeExtra("reanimex_open_downloads")
            pendingOpenDownloadsState.value = true
        }
        if (intent.getBooleanExtra("reanimex_open_update", false)) {
            intent.removeExtra("reanimex_open_update")
            pendingOpenUpdateState.value = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private object UiLayer {
        const val WEB_CONTENT = 0f
        const val INLINE_PLAYER = 10f
        const val SUB_SCREENS = 20f
        const val FLOATING_CHROME = 30f
        const val SHEETS = 40f
        const val DIALOGS = 50f
        const val SPLASH = 60f
    }
    private val activeWebViewScrollYHolder = mutableIntStateOf(0)
    private val activeWebViewStretchYHolder = mutableStateOf(1f)
    private val isAppLockedState = mutableStateOf(false)
    private val isRecentsCoverVisibleState = mutableStateOf(false)
    private var recentsPrivacyCoverView: View? = null
    private var appBackgroundedAtMs: Long = 0L
    private val queueDeferReasonState = mutableStateOf<String?>(null)
    private var wifiNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var deferredByWifi: Boolean = false
    private val isNetworkOnlineState = mutableStateOf(true)
    private var offlineDebounceRunnable: Runnable? = null
    private var onNetworkStateChangedCallback: ((Boolean) -> Unit)? = null

    private fun registerWifiQueueCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        if (wifiNetworkCallback != null) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            private fun handleNetworkValidated(network: Network) {
                val caps = cm.getNetworkCapabilities(network) ?: return
                val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (hasInternet) {
                    offlineDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
                    offlineDebounceRunnable = null
                    if (!isNetworkOnlineState.value) {
                        isNetworkOnlineState.value = true
                        if (::debugLogger.isInitialized) debugLogger.log("NET", "Network restored (online)")
                        activeController?.pushOnlineStatus(true)
                        onNetworkStateChangedCallback?.invoke(true)
                    }
                    if (::discordRpcManager.isInitialized) {
                        discordRpcManager.onNetworkAvailable()
                    }
                }
            }

            override fun onAvailable(network: Network) {
                mainHandler.post {
                    handleNetworkValidated(network)
                    if (activeSettings.downloadWifiOnly && isOnWifiNetwork()) {
                        if (deferredByWifi || queueDeferReasonState.value?.contains("Wi-Fi") == true) {
                            deferredByWifi = false
                            queueDeferReasonState.value = null
                            if (downloadQueueManager.isQueuePaused.value) {
                                downloadQueueManager.resumeAll()
                            }
                            debugLogger.log("HLS", "Wi-Fi restored — auto-resuming download queue")
                            drainPersistentDownloadQueue()
                        }
                    }
                }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                ) {
                    mainHandler.post {
                        handleNetworkValidated(network)
                    }
                }
            }

            override fun onLost(network: Network) {
                mainHandler.postDelayed({
                    if (activeSettings.downloadWifiOnly && !isOnWifiNetwork()) {
                        if (downloadQueueManager.hasActiveOrQueued()) {
                            deferredByWifi = true
                            queueDeferReasonState.value = "Paused · Waiting for Wi-Fi"
                            downloadQueueManager.queueState.value.forEach { q ->
                                hlsPrefetchEngine.pauseEpisodeDownload(q.episodeKey)
                            }
                            stopBackgroundEpisodeDownload(drainNext = false)
                            debugLogger.log("HLS", "Wi-Fi lost — paused active downloads (Wi-Fi Only)")
                        }
                    }
                }, 400L)
                // Debounced non-destructive offline popup trigger (1.6s avoids brief signal-blip flashes)
                offlineDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
                val checkOffline = Runnable {
                    if (!isDeviceOnline()) {
                        if (isNetworkOnlineState.value) {
                            isNetworkOnlineState.value = false
                            if (::debugLogger.isInitialized) debugLogger.log("NET", "Network lost (offline)")
                            activeController?.pushOnlineStatus(false)
                            onNetworkStateChangedCallback?.invoke(false)
                        }
                    }
                }
                offlineDebounceRunnable = checkOffline
                mainHandler.postDelayed(checkOffline, 1600L)
            }
        }
        wifiNetworkCallback = cb
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build()
            cm.registerNetworkCallback(req, cb)
        }
    }

    private fun isOnWifiNetwork(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun applyFlagSecure(hide: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            setRecentsScreenshotEnabled(!hide)
            setTaskDescription(
                ActivityManager.TaskDescription.Builder()
                    .setBackgroundColor(android.graphics.Color.BLACK)
                    .build()
            )
        } else {
            if (hide) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    private fun setRecentsPrivacyCoverVisible(visible: Boolean) {
        isRecentsCoverVisibleState.value = visible
        val decor = window?.decorView as? ViewGroup ?: return
        if (visible) {
            val cover = recentsPrivacyCoverView ?: View(this).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                isClickable = true
                isFocusable = true
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }.also {
                recentsPrivacyCoverView = it
                decor.addView(it)
            }
            if (cover.parent == null) {
                decor.addView(cover)
            }
            cover.visibility = View.VISIBLE
            cover.bringToFront()
        } else {
            recentsPrivacyCoverView?.visibility = View.GONE
        }
    }

    private fun triggerBiometricUnlock() {
        val bm = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) return
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                isAppLockedState.value = false
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Re:anime X")
            .setSubtitle("Authenticate to continue")
            .setAllowedAuthenticators(authenticators)
            .build()
        runCatching { prompt.authenticate(info) }
    }

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_SEEK_BACK -> {
                    if (!ActiveMpvPipBridge.dispatch("SEEK_BACK")) {
                        activeController?.dispatchPipCommand("REANIMEX_PIP_SEEK_BACK", false)
                    }
                }
                ACTION_PIP_TOGGLE_PLAY -> {
                    pipPlaying = !pipPlaying
                    updatePipParamsSafely()
                    if (!ActiveMpvPipBridge.dispatch("TOGGLE_PLAY")) {
                        activeController?.dispatchPipCommand("REANIMEX_PIP_TOGGLE_PLAY", false)
                    }
                }
                ACTION_PIP_SEEK_FWD -> {
                    if (!ActiveMpvPipBridge.dispatch("SEEK_FWD")) {
                        activeController?.dispatchPipCommand("REANIMEX_PIP_SEEK_FWD", false)
                    }
                }
                ACTION_PIP_TOGGLE_SUBS -> {
                    pipSubsVisible = !pipSubsVisible
                    updatePipParamsSafely()
                    if (!ActiveMpvPipBridge.dispatch("TOGGLE_SUBS")) {
                        activeController?.dispatchPipCommand("REANIMEX_PIP_TOGGLE_SUBS", false)
                    }
                }
                ACTION_PIP_TOGGLE_MUTE -> {
                    pipMuted = !pipMuted
                    if (!ActiveMpvPipBridge.dispatch("TOGGLE_MUTE")) {
                        activeController?.dispatchPipCommand("REANIMEX_PIP_TOGGLE_MUTE", false)
                    }
                    updatePipParamsSafely()
                }
                ACTION_PIP_SKIP85 -> {
                    if (!ActiveMpvPipBridge.dispatch("SKIP_85")) {
                        activeController?.dispatchPipCommand("REANIMEX_PIP_SKIP_85", false)
                    }
                }
            }
        }
    }

    private fun notifyUpdateAvailable(update: AppReleaseInfo) {
        if (sitePrefs.getLastNotifiedUpdateTag() == update.tagName) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val chId = "reanimex_updates"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(chId, "App Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Notifies when a new Re:anime X release is available"
                }
                nm.createNotificationChannel(ch)
            }
            val openIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("reanimex_open_update", true)
            }
            val pi = PendingIntent.getActivity(
                this, 204, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(this, chId)
                .setSmallIcon(R.drawable.ic_stat_reanimex)
                .setContentTitle("Re:anime X ${update.tagName} Available")
                .setContentText("Tap to view changelog & install update")
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            nm.notify(2040, notif)
            sitePrefs.markUpdateNotified(update.tagName)
        }
    }

    private fun isDeviceOnline(): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun isNetworkValidated(): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    private fun stopBackgroundEpisodeDownload(drainNext: Boolean = false, expectedGeneration: Long = 0L) {
        if (expectedGeneration > 0L && bgDownloadGeneration != expectedGeneration) return
        bgDownloadTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        bgDownloadTimeoutRunnable = null
        bgDownloadOverallCeilingRunnable?.let { mainHandler.removeCallbacks(it) }
        bgDownloadOverallCeilingRunnable = null
        bgDownloadFinishRunnable?.let { mainHandler.removeCallbacks(it) }
        bgDownloadFinishRunnable = null
        activeCaptureBarrier = null
        bgDownloadGeneration = 0L
        hlsPrefetchEngine.onPlaylistQueued = null
        hlsPrefetchEngine.onCaptureBarrierEvent = null
        val oldCtrl = bgDownloadController
        bgDownloadController = null
        runCatching { oldCtrl?.dispose() }
        val old = bgDownloadWebView
        bgDownloadWebView = null
        if (old != null) {
            runCatching {
                (old.parent as? ViewGroup)?.removeView(old)
                old.stopLoading()
                old.loadUrl("about:blank")
                old.destroy()
            }
        }
        pushDownloadsJsonAsync(force = true)
        if (drainNext) {
            mainHandler.postDelayed({ drainPersistentDownloadQueue() }, 400L)
        }
    }

    @Volatile
    private var lastDownloadsPushMs: Long = 0L

    private fun pushDownloadsJsonAsync(force: Boolean = true) {
        if (!force) {
            val curUrl = activeUrlState.value
            val needsLiveBadges = curUrl.contains("/watch/", ignoreCase = true) ||
                curUrl.contains("/anime/", ignoreCase = true) ||
                curUrl.contains("/watchlist", ignoreCase = true) ||
                curUrl.contains(ReAnimeWebController.OFFLINE_LOCAL_HOST, ignoreCase = true)
            if (!needsLiveBadges) return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastDownloadsPushMs < 1500L) return
        lastDownloadsPushMs = now
        lifecycleScope.launch(Dispatchers.IO) {
            val json = runCatching { hlsPrefetchEngine.exportDownloadsJson(refreshDiskStats = force) }.getOrNull() ?: return@launch
            withContext(Dispatchers.Main) {
                activeController?.pushDownloadsJson(json)
            }
        }
    }

    private fun drainPersistentDownloadQueue() {
        if (!hlsPrefetchEngine.offlineEngine.isReady()) {
            lifecycleScope.launch {
                hlsPrefetchEngine.offlineEngine.awaitReady()
                mainHandler.post { drainPersistentDownloadQueue() }
            }
            return
        }
        if (bgDownloadWebView != null || isAnyExtensionResolving()) return
        if (activeSettings.downloadWifiOnly && !isOnWifiNetwork()) {
            deferredByWifi = true
            queueDeferReasonState.value = "Paused · Waiting for Wi-Fi"
            debugLogger.log("HLS", "Download queue deferred: Wi-Fi Only is enabled")
            return
        }
        if (!hlsPrefetchEngine.hasEnoughDiskSpace(200L)) {
            queueDeferReasonState.value = "Paused · Low storage (< 200 MB free)"
            debugLogger.log("HLS", "Download queue paused: Low disk space (< 200 MB free)", isError = true)
            return
        }
        deferredByWifi = false
        queueDeferReasonState.value = null
        val next = downloadQueueManager.nextPendingItem() ?: return
        if (hlsPrefetchEngine.offlineEngine.isEpisodePlayable(next.episodeKey)) {
            downloadQueueManager.markStatus(next.episodeKey, DownloadStatus.COMPLETED)
            pushDownloadsJsonAsync(force = true)
            mainHandler.postDelayed({ drainPersistentDownloadQueue() }, 150L)
            return
        }
        if (next.downloadAllAudioOverride != null || !next.defaultAudioLangOverride.isNullOrBlank()) {
            hlsPrefetchEngine.setEpisodeAudioOverrides(next.episodeKey, next.downloadAllAudioOverride, next.defaultAudioLangOverride)
        }
        // Honor each episode's own locked lang, quality, method, and subs snapshot from enqueue time
        // so changing settings for Ep 2 never corrupts Ep 1 when paused or restarted.
        val effectiveLang = next.lang.ifBlank {
            when (activeSettings.downloadLangPref) {
                SitePrefs.DL_LANG_SUB -> "sub"
                SitePrefs.DL_LANG_DUB -> "dub"
                else -> "sub"
            }
        }
        val effectiveQuality = next.qualityOverride?.takeIf { it.isNotBlank() } ?: activeSettings.downloadQuality
        val effectiveMethod = next.downloadMethodOverride?.takeIf { it.isNotBlank() } ?: activeSettings.downloadMethod
        val effectiveSubs = next.downloadSubsModeOverride?.takeIf { it.isNotBlank() } ?: activeSettings.downloadSubsMode
        hlsPrefetchEngine.downloadSubsMode = effectiveSubs
        downloadQueueManager.markStatus(next.episodeKey, DownloadStatus.DOWNLOADING)
        if (effectiveMethod == SitePrefs.DOWNLOAD_METHOD_EXTENSION && installedExtensionsState.value.isNotEmpty()) {
            startExtensionEpisodeDownload(
                next.episodeKey, next.slug, next.title, next.ep,
                effectiveLang, next.server, next.watchUrl, next.posterUrl,
                seasonHint = next.seasonHint,
                preferredQualityOverride = effectiveQuality,
                subsModeOverride = effectiveSubs
            )
            return
        }
        startBackgroundEpisodeDownload(
            next.episodeKey, next.slug, next.title, next.ep,
            effectiveLang, next.server, next.watchUrl, next.posterUrl,
            forcedQuality = effectiveQuality
        )
    }

    private data class PendingQualityFallbackPrompt(
        val episodeKey: String,
        val title: String,
        val ep: String,
        val requestedQuality: String,
        val reason: String,
        val options: List<ExtensionResolvedEpisode>,
        val decision: CompletableDeferred<ExtensionResolvedEpisode?>
    )

    private val pendingQualityPromptState = mutableStateOf<PendingQualityFallbackPrompt?>(null)
    @Volatile private var autoAcceptFallbackUntilMs: Long = 0L

    private fun startExtensionEpisodeDownload(
        episodeKey: String,
        slug: String,
        title: String,
        ep: String,
        lang: String,
        server: String,
        watchUrl: String,
        posterUrl: String,
        existingLease: OwnershipLease? = null,
        skipDirectHosters: Boolean = false,
        seasonHint: String? = null,
        preferredQualityOverride: String? = null,
        subsModeOverride: String? = null
    ) {
        val cleanKey = episodeKey.trim()
        // Exclusive atomic claim BEFORE registering/pinning so competing pipelines cannot silently overwrite ownership
        val lease = existingLease ?: when (val claimRes = downloadOwnershipRegistry.tryClaim(cleanKey, DownloadOwner.EXTENSION_DIRECT)) {
            is OwnershipClaimResult.Acquired -> claimRes.lease
            is OwnershipClaimResult.Conflict -> {
                debugLogger.log("EXT", "Skipped duplicate extension claim for $cleanKey (already owned by ${claimRes.existing.owner} gen=${claimRes.existing.generation})")
                return
            }
        }
        if (!hlsPrefetchEngine.offlineEngine.setEpisodeGeneration(cleanKey, lease.generation)) {
            downloadOwnershipRegistry.releaseIfGeneration(cleanKey, lease.generation)
            return
        }
        hlsPrefetchEngine.registerEpisodeDownload(
            episodeKey = cleanKey,
            slug = slug,
            title = title,
            ep = ep,
            lang = lang,
            server = server,
            watchUrl = watchUrl,
            posterUrl = posterUrl,
            pin = true
        )
        val stageTag = if (skipDirectHosters) "EXT_HLS" else "EXT_DIRECT"
        debugLogger.log("EXT", "Resolving via Aniyomi extension ($stageTag): $title Ep $ep ($lang)")
        activeResolverJobs.remove(cleanKey)?.cancel()
        val resolverJob = extensionResolverScope.launch {
            val resolvedRes = aniyomiExtensionManager.resolveEpisodeStream(
                preferredPkg = activeSettings.preferredExtensionPkg,
                slug = slug,
                title = title,
                epNumStr = ep,
                lang = lang,
                preferredServer = server,
                preferredQuality = preferredQualityOverride?.takeIf { it.isNotBlank() } ?: activeSettings.downloadQuality,
                wantAllAudio = hlsPrefetchEngine.effectiveDownloadAllAudio(cleanKey),
                skipDirectHosters = skipDirectHosters,
                seasonHint = seasonHint
            )
            // Pre-enqueue cancellation & ownership guard: abort cleanly if paused/cancelled/replaced during resolution
            val stillValid = coroutineContext.isActive &&
                downloadOwnershipRegistry.isLeaseActive(cleanKey, lease.generation) &&
                downloadQueueManager.getItem(cleanKey)?.status == DownloadStatus.DOWNLOADING
            if (!stillValid) {
                debugLogger.log("EXT", "Discarded resolved stream for $cleanKey (cancelled/paused during resolution)")
                return@launch
            }
            var activeLease = lease
            val requestedQualLabel = preferredQualityOverride?.takeIf { it.isNotBlank() } ?: activeSettings.downloadQuality
            var userCancelledQualityPrompt = false
            val enqueuedRes = resolvedRes.fold(
                onSuccess = { resolved ->
                    // Re-check ownership right before enqueueing
                    if (!coroutineContext.isActive || !downloadOwnershipRegistry.isLeaseActive(cleanKey, activeLease.generation)) {
                        return@launch
                    }
                    val chosenStream = if (
                        !resolved.qualityFallbackReason.isNullOrBlank() &&
                        resolved.availableQualityOptions.isNotEmpty() &&
                        System.currentTimeMillis() >= autoAcceptFallbackUntilMs
                    ) {
                        val decision = CompletableDeferred<ExtensionResolvedEpisode?>()
                        val prompt = PendingQualityFallbackPrompt(
                            episodeKey = cleanKey,
                            title = title,
                            ep = ep,
                            requestedQuality = requestedQualLabel,
                            reason = resolved.qualityFallbackReason,
                            options = resolved.availableQualityOptions,
                            decision = decision
                        )
                        debugLogger.log("EXT", "Opening quality picker for $cleanKey (want=$requestedQualLabel, options=${resolved.availableQualityOptions.size})")
                        mainHandler.post { pendingQualityPromptState.value = prompt }
                        try {
                            decision.await()
                        } finally {
                            mainHandler.post {
                                if (pendingQualityPromptState.value?.episodeKey == cleanKey) {
                                    pendingQualityPromptState.value = null
                                }
                            }
                        }
                    } else {
                        resolved
                    }
                    if (chosenStream == null) {
                        userCancelledQualityPrompt = true
                        return@fold Result.success(Unit)
                    }
                    if (!coroutineContext.isActive || !downloadOwnershipRegistry.isLeaseActive(cleanKey, activeLease.generation)) {
                        return@launch
                    }
                    hlsPrefetchEngine.enqueueExtensionStream(
                        episodeKey = cleanKey,
                        resolved = chosenStream,
                        title = title,
                        ep = ep,
                        preferredQuality = chosenStream.resolution?.let { "${it}p" } ?: requestedQualLabel,
                        subsMode = subsModeOverride?.takeIf { it.isNotBlank() } ?: activeSettings.downloadSubsMode,
                        generation = activeLease.generation,
                        onHlsResolved = {
                            val promoted = downloadOwnershipRegistry.transition(
                                cleanKey,
                                activeLease.generation,
                                DownloadOwner.EXTENSION_DIRECT,
                                DownloadOwner.EXTENSION_HLS
                            )
                            if (promoted != null) {
                                activeLease = promoted
                                hlsPrefetchEngine.offlineEngine.setEpisodeGeneration(cleanKey, promoted.generation)
                                promoted.generation
                            } else {
                                activeLease.generation
                            }
                        }
                    )
                },
                onFailure = { Result.failure(it) }
            )
            val finalLease = activeLease
            mainHandler.post {
                if (!downloadOwnershipRegistry.isLeaseActive(cleanKey, finalLease.generation)) return@post
                if (userCancelledQualityPrompt) {
                    downloadOwnershipRegistry.releaseIfGeneration(cleanKey, finalLease.generation)
                    downloadQueueManager.cancelEpisode(cleanKey)
                    hlsPrefetchEngine.offlineEngine.deletePartialDirectFile(cleanKey)
                    pushDownloadsJsonAsync(force = true)
                    mainHandler.postDelayed({ drainPersistentDownloadQueue() }, 250L)
                    return@post
                }
                if (downloadQueueManager.getItem(cleanKey)?.status != DownloadStatus.DOWNLOADING) return@post
                if (enqueuedRes.isSuccess) {
                    pushDownloadsJsonAsync(force = true)
                    mainHandler.postDelayed({ drainPersistentDownloadQueue() }, 350L)
                } else {
                    val reason = enqueuedRes.exceptionOrNull()?.message ?: "Extension resolution failed"
                    debugLogger.log("EXT", "Extension enqueue/resolve failed for $cleanKey (${finalLease.owner}): $reason", isError = true)
                    handleExtensionStageFailure(cleanKey, finalLease, reason)
                }
            }
        }
        activeResolverJobs[cleanKey] = resolverJob
        resolverJob.invokeOnCompletion { activeResolverJobs.remove(cleanKey, resolverJob) }
    }

    private fun handleExtensionStageFailure(episodeKey: String, lease: OwnershipLease, reason: String) {
        val cleanKey = episodeKey.trim()
        val qItem = downloadQueueManager.getItem(cleanKey)
        if (qItem == null || qItem.status != DownloadStatus.DOWNLOADING) {
            downloadOwnershipRegistry.releaseIfGeneration(cleanKey, lease.generation)
            return
        }
        val effectiveLang = when (activeSettings.downloadLangPref) {
            SitePrefs.DL_LANG_SUB -> "sub"
            SitePrefs.DL_LANG_DUB -> "dub"
            else -> qItem.lang
        }
        when (lease.owner) {
            DownloadOwner.EXTENSION_DIRECT -> {
                val skipHlsRetry = reason.contains("[Stage: search]", ignoreCase = true) ||
                    reason.contains("[Stage: ext_hls_timeout]", ignoreCase = true) ||
                    reason.contains("UnknownHostException", ignoreCase = true) ||
                    reason.contains("Unable to resolve host", ignoreCase = true)
                if (skipHlsRetry) {
                    val nextLease = downloadOwnershipRegistry.transition(
                        cleanKey, lease.generation, DownloadOwner.EXTENSION_DIRECT, DownloadOwner.BUILTIN, "Direct: $reason"
                    ) ?: return
                    debugLogger.log("EXT", "Extension search failed for Ep ${qItem.ep} ($reason) — falling back straight to Built-in downloader", isError = true)
                    hlsPrefetchEngine.offlineEngine.deletePartialDirectFile(cleanKey)
                    startBackgroundEpisodeDownload(
                        cleanKey, qItem.slug, qItem.title, qItem.ep,
                        effectiveLang, qItem.server, qItem.watchUrl, qItem.posterUrl,
                        existingLease = nextLease,
                        forcedQuality = qItem.qualityOverride ?: activeSettings.downloadQuality
                    )
                    return
                }
                val nextLease = downloadOwnershipRegistry.transition(
                    cleanKey, lease.generation, DownloadOwner.EXTENSION_DIRECT, DownloadOwner.EXTENSION_HLS, "Direct: $reason"
                ) ?: return
                debugLogger.log("EXT", "Direct transfer/resolve failed for Ep ${qItem.ep} ($reason) — switching to Extension HLS fallback", isError = true)
                hlsPrefetchEngine.offlineEngine.deletePartialDirectFile(cleanKey)
                startExtensionEpisodeDownload(
                    episodeKey = cleanKey,
                    slug = qItem.slug,
                    title = qItem.title,
                    ep = qItem.ep,
                    lang = effectiveLang,
                    server = qItem.server,
                    watchUrl = qItem.watchUrl,
                    posterUrl = qItem.posterUrl,
                    existingLease = nextLease,
                    skipDirectHosters = true,
                    preferredQualityOverride = qItem.qualityOverride,
                    seasonHint = qItem.seasonHint
                )
            }
            DownloadOwner.EXTENSION_HLS -> {
                val nextLease = downloadOwnershipRegistry.transition(
                    cleanKey, lease.generation, DownloadOwner.EXTENSION_HLS, DownloadOwner.BUILTIN, "HLS: $reason"
                ) ?: return
                debugLogger.log("EXT", "Extension HLS failed for Ep ${qItem.ep} ($reason) — falling back to Built-in downloader", isError = true)
                hlsPrefetchEngine.offlineEngine.deletePartialHlsTemp(cleanKey)
                Toast.makeText(
                    this@MainActivity,
                    "Extension failed ($reason) — falling back to Built-in",
                    Toast.LENGTH_LONG
                ).show()
                startBackgroundEpisodeDownload(
                    cleanKey, qItem.slug, qItem.title, qItem.ep,
                    effectiveLang, qItem.server, qItem.watchUrl, qItem.posterUrl,
                    existingLease = nextLease,
                    forcedQuality = qItem.qualityOverride ?: activeSettings.downloadQuality
                )
            }
            else -> {
                downloadOwnershipRegistry.releaseIfGeneration(cleanKey, lease.generation)
                val combined = (lease.stageErrors + "Built-in: $reason").joinToString(" | ")
                downloadQueueManager.markStatus(cleanKey, DownloadStatus.FAILED, combined)
                DownloadForegroundService.postCompletionSummary(applicationContext, qItem.title.ifBlank { qItem.slug }, qItem.ep, failed = true, errorMsg = combined)
                if (downloadQueueManager.hasActiveOrQueued()) {
                    drainPersistentDownloadQueue()
                } else {
                    DownloadForegroundService.stop(applicationContext)
                }
            }
        }
    }

    private fun enqueueBatchDownloads(items: List<BatchDownloadItem>) {
        if (items.isEmpty()) return
        val queued = items.map { item ->
            hlsPrefetchEngine.registerEpisodeDownload(
                episodeKey = item.episodeKey,
                slug = item.slug,
                title = item.title,
                ep = item.ep,
                lang = item.lang,
                server = item.server,
                watchUrl = item.watchUrl,
                posterUrl = item.posterUrl,
                pin = true
            )
            QueuedDownloadItem(
                episodeKey = item.episodeKey,
                slug = item.slug,
                title = item.title,
                ep = item.ep,
                lang = item.lang,
                server = item.server,
                watchUrl = item.watchUrl,
                posterUrl = item.posterUrl,
                seasonHint = item.seasonHint,
                downloadAllAudioOverride = item.downloadAllAudioOverride,
                defaultAudioLangOverride = item.defaultAudioLangOverride,
                qualityOverride = item.qualityOverride?.takeIf { it.isNotBlank() } ?: activeSettings.downloadQuality,
                downloadMethodOverride = activeSettings.downloadMethod,
                downloadSubsModeOverride = activeSettings.downloadSubsMode
            )
        }
        downloadQueueManager.enqueueAll(queued)
        pushDownloadsJsonAsync(force = true)
        drainPersistentDownloadQueue()
    }

    private fun startBackgroundEpisodeDownload(
        episodeKey: String,
        slug: String,
        title: String,
        ep: String,
        lang: String,
        server: String,
        watchUrl: String,
        posterUrl: String,
        existingLease: OwnershipLease? = null,
        forcedQuality: String? = null
    ) {
        // Validate container BEFORE acquiring ownership so we never leak an active lease on early return
        val container = webViewContainer
        if (container == null) {
            val released = existingLease?.let { downloadOwnershipRegistry.releaseIfGeneration(episodeKey, it.generation) }
            val errDetail = ((released?.stageErrors ?: existingLease?.stageErrors ?: emptyList()) + "Built-in: Background container unavailable").joinToString(" | ")
            downloadQueueManager.markStatus(episodeKey, DownloadStatus.FAILED, errDetail)
            DownloadForegroundService.postCompletionSummary(applicationContext, title.ifBlank { slug }, ep, failed = true, errorMsg = errDetail)
            if (downloadQueueManager.hasActiveOrQueued()) {
                drainPersistentDownloadQueue()
            } else {
                DownloadForegroundService.stop(applicationContext)
            }
            return
        }

        val activeLease = existingLease ?: when (val claimRes = downloadOwnershipRegistry.tryClaim(episodeKey, DownloadOwner.BUILTIN)) {
            is OwnershipClaimResult.Acquired -> claimRes.lease
            is OwnershipClaimResult.Conflict -> {
                debugLogger.log("DL", "Skipped duplicate Built-in claim for $episodeKey (already owned by ${claimRes.existing.owner} gen=${claimRes.existing.generation})")
                return
            }
        }
        val myGen = activeLease.generation
        if (!hlsPrefetchEngine.offlineEngine.setEpisodeGeneration(episodeKey, myGen)) {
            downloadOwnershipRegistry.releaseIfGeneration(episodeKey, myGen)
            return
        }
        hlsPrefetchEngine.registerEpisodeDownload(
            episodeKey = episodeKey,
            slug = slug,
            title = title,
            ep = ep,
            lang = lang,
            server = server,
            watchUrl = watchUrl,
            posterUrl = posterUrl,
            pin = true
        )
        debugLogger.log("HLS", "Background download queued: $title Ep $ep")
        stopBackgroundEpisodeDownload()
        bgDownloadGeneration = myGen

        val bgWv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(320, 180)
            translationX = -3000f
            alpha = 0.01f
            visibility = View.VISIBLE
        }
        val lockedQuality = forcedQuality?.takeIf { it.isNotBlank() } ?: activeSettings.downloadQuality
        val bgSettings = activeSettings.copy(
            hlsPrefetchEnabled = true,
            hlsPreloadMode = SitePrefs.PRELOAD_FULL,
            downloadQuality = lockedQuality
        )
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) {
            runCatching { WebViewCompat.setAudioMuted(bgWv, true) }
        }
        var qualityPickerOpen = false
        var rearmWatchdogAfterPicker: (() -> Unit)? = null

        fun dispatchBuiltInLevelSelection(levelIdx: Int) {
            mainHandler.post {
                val targetWv = bgDownloadWebView
                if (targetWv != null && bgDownloadGeneration == myGen) {
                    val js = "(function(){try{var m={type:'REANIMEX_BG_SELECT_LEVEL',levelIdx:$levelIdx};window.postMessage(m,'*');var fs=document.querySelectorAll('iframe');for(var i=0;i<fs.length;i++){try{fs[i].contentWindow&&fs[i].contentWindow.postMessage(m,'*');}catch(_){}}}catch(_){}})();"
                    runCatching { targetWv.evaluateJavascript(js, null) }
                }
            }
        }

        val bgCtrl = ReAnimeWebController(
            context = this,
            adBlocker = adBlocker,
            hlsPrefetchEngine = hlsPrefetchEngine,
            debugLogger = debugLogger,
            onProgressChanged = {},
            onUrlChanged = {},
            onEnterFullscreen = { _, _ -> },
            onExitFullscreen = {},
            onRendererCrashed = {
                if (!downloadOwnershipRegistry.isLeaseActive(episodeKey, myGen)) return@ReAnimeWebController
                val lease = downloadOwnershipRegistry.releaseIfGeneration(episodeKey, myGen)
                val errDetail = ((lease?.stageErrors ?: emptyList()) + "Built-in: Background renderer crashed").joinToString(" | ")
                downloadQueueManager.markStatus(episodeKey, DownloadStatus.FAILED, errDetail)
                stopBackgroundEpisodeDownload(drainNext = true, expectedGeneration = myGen)
            },
            isBackgroundDownloadOnly = true,
            forcedEpisodeKey = episodeKey,
            forcedGeneration = myGen,
            forcedQuality = lockedQuality,
            onBuiltInQualityUnavailable = { _, reqQ, levelsJson ->
                if (bgDownloadGeneration != myGen || !downloadOwnershipRegistry.isLeaseActive(episodeKey, myGen)) {
                    return@ReAnimeWebController
                }
                val parsedOptions = runCatching {
                    val arr = org.json.JSONArray(levelsJson)
                    val byHeight = LinkedHashMap<Int, ExtensionResolvedEpisode>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val lvlIdx = o.optInt("idx", -1)
                        val h = o.optInt("h", 0)
                        val w = o.optInt("w", 0)
                        val bw = o.optInt("bitrate", 0)
                        if (lvlIdx < 0 || h <= 0) continue
                        val existing = byHeight[h]
                        if (existing == null || bw > (existing.bitrate ?: 0)) {
                            val label = buildString {
                                append("${h}p")
                                if (w > 0) append(" (${w}x${h})")
                                if (bw > 0) append(" - ${String.format(java.util.Locale.US, "%.2f Mbps", bw / 1_000_000.0)}")
                            }
                            byHeight[h] = ExtensionResolvedEpisode(
                                videoUrl = "builtin_level:$lvlIdx",
                                quality = label,
                                streamType = ExtensionStreamType.HLS,
                                headers = emptyMap(),
                                subtitleTracks = emptyList(),
                                audioTracks = emptyList(),
                                resolution = h,
                                bitrate = bw.takeIf { it > 0 }
                            )
                        }
                    }
                    byHeight.values.sortedByDescending { it.resolution ?: 0 }
                }.getOrDefault(emptyList())

                if (parsedOptions.isEmpty()) return@ReAnimeWebController
                val reqLabel = reqQ.ifBlank { lockedQuality }
                val targetH = reqLabel.lowercase(java.util.Locale.US).removeSuffix("p").toIntOrNull()

                if (System.currentTimeMillis() < autoAcceptFallbackUntilMs) {
                    val autoPick = if (targetH != null) {
                        parsedOptions.filter { (it.resolution ?: 0) <= targetH }.maxByOrNull { it.resolution ?: 0 }
                            ?: parsedOptions.minByOrNull { it.resolution ?: Int.MAX_VALUE }
                    } else {
                        parsedOptions.firstOrNull()
                    }
                    val pickedIdx = autoPick?.videoUrl?.removePrefix("builtin_level:")?.toIntOrNull()
                    if (pickedIdx != null) {
                        debugLogger.log("HLS", "Auto-selected Built-in quality ${autoPick.quality} for $episodeKey (batch fallback active)")
                        dispatchBuiltInLevelSelection(pickedIdx)
                    }
                    return@ReAnimeWebController
                }

                qualityPickerOpen = true
                extensionResolverScope.launch {
                    val decision = CompletableDeferred<ExtensionResolvedEpisode?>()
                    val prompt = PendingQualityFallbackPrompt(
                        episodeKey = episodeKey,
                        title = title,
                        ep = ep,
                        requestedQuality = reqLabel,
                        reason = "$reqLabel isn't available for this episode.",
                        options = parsedOptions,
                        decision = decision
                    )
                    debugLogger.log("HLS", "Opening Built-in quality picker for $episodeKey (want=$reqLabel, options=${parsedOptions.size})")
                    mainHandler.post { pendingQualityPromptState.value = prompt }
                    val chosen = try {
                        decision.await()
                    } finally {
                        qualityPickerOpen = false
                        mainHandler.post {
                            if (pendingQualityPromptState.value?.episodeKey == episodeKey) {
                                pendingQualityPromptState.value = null
                            }
                        }
                    }
                    if (!downloadOwnershipRegistry.isLeaseActive(episodeKey, myGen) || bgDownloadGeneration != myGen) {
                        return@launch
                    }
                    val pickedIdx = chosen?.videoUrl?.removePrefix("builtin_level:")?.toIntOrNull()
                    if (pickedIdx != null) {
                        debugLogger.log("HLS", "User selected Built-in quality ${chosen.quality} for $episodeKey")
                        mainHandler.post { rearmWatchdogAfterPicker?.invoke() }
                        dispatchBuiltInLevelSelection(pickedIdx)
                    } else {
                        debugLogger.log("HLS", "User cancelled Built-in quality picker for $episodeKey")
                        downloadOwnershipRegistry.releaseIfGeneration(episodeKey, myGen)
                        downloadQueueManager.cancelEpisode(episodeKey)
                        hlsPrefetchEngine.offlineEngine.cancelDownload(episodeKey)
                        mainHandler.post { stopBackgroundEpisodeDownload(drainNext = true, expectedGeneration = myGen) }
                    }
                }
            }
        )
        bgCtrl.configure(bgWv, bgSettings)
        container.addView(bgWv)
        bgDownloadController = bgCtrl
        bgDownloadWebView = bgWv

        val barrier = CaptureBarrierSession(
            episodeKey = episodeKey,
            generation = myGen,
            downloadAllAudio = hlsPrefetchEngine.effectiveDownloadAllAudio(episodeKey)
        )
        activeCaptureBarrier = barrier
        val startedAtMs = android.os.SystemClock.elapsedRealtime()
        var lastCeilingMs = 0L

        fun handleCaptureTimeout(reason: String) {
            if (qualityPickerOpen) return
            if (bgDownloadGeneration != myGen || activeCaptureBarrier !== barrier || !downloadOwnershipRegistry.isLeaseActive(episodeKey, myGen)) return
            barrier.markTimedOut()
            val errSummary = if (!barrier.videoQueued) {
                "Built-in: Timed out waiting for video stream ($reason)"
            } else {
                hlsPrefetchEngine.markAudioHarvestComplete(
                    episodeKey = episodeKey,
                    generation = myGen,
                    hlsInstanceId = barrier.activeHlsInstanceId,
                    allCaptured = false,
                    failedReasons = mapOf("_timeout" to reason)
                )
                "Built-in: Multi-audio capture incomplete ($reason; invFinalized=${barrier.inventoryFinalized}, state=${barrier.inventoryState})"
            }
            debugLogger.log("HLS", "Capture barrier timeout [$episodeKey | gen=$myGen]: $errSummary")
            val lease = downloadOwnershipRegistry.releaseIfGeneration(episodeKey, myGen)
            val errDetail = ((lease?.stageErrors ?: emptyList()) + errSummary).joinToString(" | ")
            downloadQueueManager.markStatus(episodeKey, DownloadStatus.FAILED, errDetail)
            hlsPrefetchEngine.offlineEngine.cancelDownload(episodeKey)
            stopBackgroundEpisodeDownload(drainNext = true, expectedGeneration = myGen)
        }

        fun resetInactivityWatchdog() {
            bgDownloadTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            val waitMs = if (!barrier.videoQueued) {
                maxOf(25_000L, barrier.computeInactivityWatchdogMs())
            } else {
                barrier.computeInactivityWatchdogMs()
            }
            val r = Runnable { handleCaptureTimeout("inactivity_${waitMs}ms") }
            bgDownloadTimeoutRunnable = r
            mainHandler.postDelayed(r, waitMs)
        }
        rearmWatchdogAfterPicker = { resetInactivityWatchdog() }

        fun updateOverallCeilingWatchdog() {
            val targetCeilingMs = barrier.computeOverallCeilingMs()
            if (targetCeilingMs == lastCeilingMs && bgDownloadOverallCeilingRunnable != null) return
            lastCeilingMs = targetCeilingMs
            bgDownloadOverallCeilingRunnable?.let { mainHandler.removeCallbacks(it) }
            val elapsed = (android.os.SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(0L)
            val remaining = (targetCeilingMs - elapsed).coerceAtLeast(1_000L)
            val r = Runnable { handleCaptureTimeout("overall_ceiling_${targetCeilingMs}ms") }
            bgDownloadOverallCeilingRunnable = r
            mainHandler.postDelayed(r, remaining)
        }

        hlsPrefetchEngine.onCaptureBarrierEvent = { evKey, evType, hlsInstanceId, detail, stageTimeoutMs ->
            mainHandler.post {
                if (evKey != episodeKey ||
                    bgDownloadGeneration != myGen ||
                    activeCaptureBarrier !== barrier ||
                    !downloadOwnershipRegistry.isLeaseActive(episodeKey, myGen)
                ) {
                    return@post
                }
                barrier.onStageTimeoutReported(stageTimeoutMs)
                var accepted = false
                when (evType) {
                    "VIDEO_QUEUED" -> {
                        val evGen = detail.toLongOrNull() ?: 0L
                        if (evGen == 0L || evGen == myGen) {
                            barrier.onVideoQueued()
                            accepted = true
                        }
                    }
                    "PRIMARY_AUDIO_QUEUED" -> {
                        val evGen = detail.toLongOrNull() ?: 0L
                        if (evGen == 0L || evGen == myGen) {
                            barrier.onPrimaryAudioQueued()
                            accepted = true
                        }
                    }
                    "INVENTORY" -> {
                        val inv = hlsPrefetchEngine.loadAudioInventory(episodeKey)
                        if (inv != null && barrier.onInventoryPersisted(inv)) {
                            accepted = true
                            updateOverallCeilingWatchdog()
                        }
                    }
                    "MANIFEST" -> {
                        if (barrier.onRenditionManifestPersisted(hlsInstanceId, detail)) {
                            accepted = true
                        }
                    }
                    "HARVEST_COMPLETE" -> {
                        val term = runCatching { HarvestTerminalState.valueOf(detail) }
                            .getOrDefault(HarvestTerminalState.COMPLETED_WITH_FAILURES)
                        if (barrier.onHarvestCompletePersisted(hlsInstanceId, term)) {
                            accepted = true
                        }
                    }
                    "PROGRESS" -> {
                        if (barrier.bindOrValidateInstance(hlsInstanceId)) {
                            accepted = true
                        }
                    }
                }
                if (!accepted) return@post
                resetInactivityWatchdog()
                if (barrier.isReadyForTeardown()) {
                    debugLogger.log(
                        "HLS",
                        "Capture barrier satisfied [$episodeKey | gen=$myGen | hls=${barrier.activeHlsInstanceId}]: inv=${barrier.inventoryState}, expected=${barrier.expectedAudioCount}, harvest=${barrier.harvestTerminalState}"
                    )
                    stopBackgroundEpisodeDownload(drainNext = true, expectedGeneration = myGen)
                }
            }
        }

        resetInactivityWatchdog()
        updateOverallCeilingWatchdog()
        bgWv.loadUrl(watchUrl)
    }

    private fun buildPipParams(): PictureInPictureParams {
        val backPending = PendingIntent.getBroadcast(
            this, 100, Intent(ACTION_PIP_SEEK_BACK).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val playPending = PendingIntent.getBroadcast(
            this, 101, Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val fwdPending = PendingIntent.getBroadcast(
            this, 102, Intent(ACTION_PIP_SEEK_FWD).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val ccPending = PendingIntent.getBroadcast(
            this, 103, Intent(ACTION_PIP_TOGGLE_SUBS).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val backAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_pip_back10),
            "Back 10s", "Rewind 10 seconds", backPending
        )
        val playAction = RemoteAction(
            Icon.createWithResource(this, if (pipPlaying) R.drawable.ic_pip_pause else R.drawable.ic_pip_play),
            if (pipPlaying) "Pause" else "Play", "Play or Pause", playPending
        )
        val fwdAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_pip_fwd10),
            "Forward 10s", "Forward 10 seconds", fwdPending
        )
        val ccAction = RemoteAction(
            Icon.createWithResource(this, if (pipSubsVisible) R.drawable.ic_pip_cc_on else R.drawable.ic_pip_cc_off),
            if (pipSubsVisible) "Hide Subtitles" else "Show Subtitles", "Toggle Subtitles", ccPending
        )
        val mutePending = PendingIntent.getBroadcast(
            this, 104, Intent(ACTION_PIP_TOGGLE_MUTE).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val muteAction = RemoteAction(
            Icon.createWithResource(this, if (pipMuted) R.drawable.ic_pip_mute_on else R.drawable.ic_pip_mute_off),
            if (pipMuted) "Unmute" else "Mute",
            if (pipMuted) "Unmute audio" else "Mute audio",
            mutePending
        )
        val skipPending = PendingIntent.getBroadcast(
            this, 105, Intent(ACTION_PIP_SKIP85).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val skipAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_pip_skip85),
            "Skip +85s", "Skip OP/ED 85s", skipPending
        )
        val actionList = activeSettings.pipButtons.mapNotNull { id ->
            when (id) {
                SitePrefs.PIP_BTN_CC -> ccAction
                SitePrefs.PIP_BTN_PLAY -> playAction
                SitePrefs.PIP_BTN_FWD10 -> fwdAction
                SitePrefs.PIP_BTN_BACK10 -> backAction
                SitePrefs.PIP_BTN_MUTE -> muteAction
                SitePrefs.PIP_BTN_SKIP85 -> skipAction
                else -> null
            }
        }
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(actionList)
        pipSourceRect?.takeIf { it.width() > 20 && it.height() > 20 }?.let { rect ->
            builder.setSourceRectHint(rect)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val liveUrl = activeUrlState.value.ifBlank { webView?.url.orEmpty() }
            val canAutoPip = activeSettings.autoPipEnabled &&
                pipPlaying &&
                !isAppLockedState.value &&
                (liveUrl.contains("/watch/") || ActiveMpvPipBridge.onTogglePlay != null)
            builder.setAutoEnterEnabled(isFullscreenState.value || canAutoPip)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipParamsSafely() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            runCatching { setPictureInPictureParams(buildPipParams()) }
        }
    }

    private fun rearmAutoPipSafely() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            runCatching {
                setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAutoEnterEnabled(false)
                        .build()
                )
            }
        }
        updatePipParamsSafely()
    }

    private fun enterTruePip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        if (isInPictureInPictureMode) return
        runCatching {
            activeController?.dispatchPipCommand("REANIMEX_PIP_MODE", true)
            enterPictureInPictureMode(buildPipParams())
        }.onFailure { err ->
            debugLogger.log("APP", "enterPictureInPictureMode failed: ${err.message}", isError = true)
        }
    }

    private fun createConfiguredWebView(url: String, settings: com.obitoabyss.reanimex.data.AppSettings): Pair<WebView, ReAnimeWebController> {
        val wv = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val ctrl = ReAnimeWebController(
            context = this,
            adBlocker = adBlocker,
            hlsPrefetchEngine = hlsPrefetchEngine,
            debugLogger = debugLogger,
            onProgressChanged = { p ->
                if (webView === wv) loadProgressStateHolder.intValue = p
            },
            onUrlChanged = { u ->
                if (webView === wv) {
                    if (lastVisitedUrl != null && lastVisitedUrl != u) {
                        onClearInlineOfflineCallback?.invoke()
                        hlsPrefetchEngine.onForegroundNavigationUrlChanged(u)
                    }
                    lastVisitedUrl = u
                    activeUrlState.value = u
                    if (!u.contains("/watch/") && ActiveMpvPipBridge.onTogglePlay == null) {
                        pipPlaying = false
                        updatePipParamsSafely()
                    }
                }
            },
            onEnterFullscreen = { view, callback ->
                enterFullscreenVideo(view, callback)
                isFullscreenState.value = true
                updatePipParamsSafely()
            },
            onExitFullscreen = {
                exitFullscreenVideo()
                isFullscreenState.value = false
                updatePipParamsSafely()
            },
            onCanGoBackChanged = { canBack ->
                if (webView === wv) canGoBackState.value = canBack
            },
            onRendererCrashed = {
                val now = System.currentTimeMillis()
                if (now - renderCrashWindowStart > 60_000L) {
                    renderCrashWindowStart = now
                    renderCrashCount = 0
                }
                renderCrashCount++
                if (renderCrashCount <= 3) {
                    mainHandler.post {
                        val target = lastVisitedUrl?.takeIf { it.startsWith("https://") }
                            ?: SitePrefs.baseUrlFor(activeSettings.activeDomain)
                        loadFreshWebView(target, activeSettings)
                    }
                }
            },
            onRequestPip = { enterTruePip() },
            onPipStateChanged = { playing, subsVisible, muted ->
                pipPlaying = playing
                pipSubsVisible = subsVisible
                pipMuted = muted
                updatePipParamsSafely()
            },
            onToggleAutoPip = { enabled ->
                val updated = sitePrefs.setAutoPipEnabled(enabled)
                activeSettings = updated
                updatePipParamsSafely()
            },
            onVideoBoundsChanged = { rect ->
                pipSourceRect = rect
                updatePipParamsSafely()
            },
            onActiveUserProfileDetected = { uname, avUrl ->
                val updated = sitePrefs.updateAccountDetectedProfile(activeSettings.activeAccountId, uname, avUrl)
                activeSettings = updated
                onSettingsAutoUpdated?.invoke(updated)
            },
            onQueueBackgroundDownload = { ek, slug, title, ep, lang, server, watchUrl, posterUrl ->
                enqueueBatchDownloads(
                    listOf(
                        BatchDownloadItem(
                            episodeKey = ek,
                            slug = slug,
                            title = title,
                            ep = ep,
                            lang = lang,
                            server = server,
                            watchUrl = watchUrl,
                            posterUrl = posterUrl
                        )
                    )
                )
            },
            onDevToolsTimelineEvent = { evJson ->
                if (globalRecordingActive) {
                    synchronized(crossWebViewTimeline) {
                        crossWebViewTimeline.add(evJson)
                        while (crossWebViewTimeline.size > 300) crossWebViewTimeline.removeAt(0)
                    }
                }
            },
            onRequestDownloadsJson = {
                pushDownloadsJsonAsync(force = true)
            },
            onQueueBatchDownload = { items ->
                enqueueBatchDownloads(items)
            },
            onOfflineErrorDetected = {
                if (!isDeviceOnline()) {
                    onOfflineDetectedCallback?.invoke()
                }
            },
            onOpenNativeDownloadsTab = {
                onOpenDownloadsTabCallback?.invoke()
            },
            onDismissNativeDownloadsTab = {
                onDismissDownloadsTabCallback?.invoke()
            },
            onChromeMetricsChanged = { hBottom, bHeight ->
                chromeHeaderBottomDpState.floatValue = hBottom
                chromeBottomNavHeightDpState.floatValue = bHeight
            },
            onOfflineChromeAssetsDetected = { avUrl, frUrl, lgUrl ->
                lifecycleScope.launch {
                    if (avUrl.isBlank()) {
                        OfflineChromeCache.clearAvatar(applicationContext)
                    }
                    val changed = OfflineChromeCache.syncFromUrls(
                        context = applicationContext,
                        avatarUrl = avUrl,
                        frameUrl = frUrl,
                        logoUrl = lgUrl,
                        referer = activeUrlState.value.takeIf { it.startsWith("https://") }
                    )
                    if (changed || avUrl.isBlank() || offlineChromeBitmapsState.value.avatar == null) {
                        offlineChromeBitmapsState.value = OfflineChromeCache.loadCachedBitmaps(applicationContext)
                    }
                }
            },
            onDownloadQualityChanged = { q ->
                val updated = sitePrefs.updateDownloadOptions(quality = q)
                activeSettings = updated
                hlsPrefetchEngine.preferredQuality = updated.downloadQuality
                onDownloadQualitySyncedCallback?.invoke(updated.downloadQuality)
            },
            onOpenOfflinePlayer = { ek ->
                onOpenOfflinePlayerByKeyCallback?.invoke(ek)
            },
            onExportEpisodeDownload = { ek ->
                lifecycleScope.launch(Dispatchers.IO) {
                    hlsPrefetchEngine.exportEpisodeMkvToStorage(ek)
                }
            },
            onExportSeriesDownload = { sl, ti ->
                lifecycleScope.launch(Dispatchers.IO) {
                    hlsPrefetchEngine.exportSeriesToStorage(sl)
                }
            },
            onDeleteEpisodeDownload = { ek ->
                hlsPrefetchEngine.deleteEpisodeCache(ek)
                pushDownloadsJsonAsync(force = true)
            },
            onDeleteSeriesDownload = { ti ->
                hlsPrefetchEngine.getEpisodeDownloads()
                    .filter { it.title.ifBlank { it.slug }.equals(ti, ignoreCase = true) }
                    .forEach { ep -> hlsPrefetchEngine.deleteEpisodeCache(ep.episodeKey) }
                pushDownloadsJsonAsync(force = true)
            },
            onToggleDownloadQueuePause = {
                if (downloadQueueManager.isQueuePaused.value) {
                    downloadQueueManager.resumeAll()
                    drainPersistentDownloadQueue()
                } else {
                    downloadQueueManager.pauseAll()
                    downloadQueueManager.queueState.value.forEach { q ->
                        hlsPrefetchEngine.pauseEpisodeDownload(q.episodeKey)
                    }
                    stopBackgroundEpisodeDownload(drainNext = false)
                }
                pushDownloadsJsonAsync(force = true)
            },
            onOpenSettings = {
                onOpenSettingsCallback?.invoke()
            },
            onSaveFabPos = { dr, yr ->
                onSaveFabPosCallback?.invoke(dr, yr)
            },
            onToggleDevToolsRec = {
                onToggleRecCallback?.invoke()
            },
            onOpenDevToolsExport = {
                onOpenDevToolsExportCallback?.invoke()
            },
            onSaveRecPos = { xr, yr ->
                onSaveRecPosCallback?.invoke(xr, yr)
            },
            onHideFloatingSnapshot = {
                onHideFloatingSnapshotCallback?.invoke()
            },
            onSwipeHudStyleChanged = { style ->
                onSwipeHudStyleChangedCallback?.invoke(style)
            },
            onNavigateOnlinePath = { path ->
                onNavigateOnlinePathCallback?.invoke(path)
            },
            onRequestFabConfig = {
                onRequestFabConfigCallback?.invoke()
            },
            onOpenInlineOfflinePlayer = { ek, slug, ep, lang, server, leftPx, docTopPx, widthPx, heightPx, navBarPx ->
                activeWebViewScrollYHolder.intValue = wv.scrollY
                onOpenInlineOfflineCallback?.invoke(ek, slug, ep, lang, server, leftPx, docTopPx, widthPx, heightPx, navBarPx)
            },
            onUpdateInlinePlayerRect = { leftPx, docTopPx, widthPx, heightPx, navBarPx ->
                activeWebViewScrollYHolder.intValue = wv.scrollY
                onUpdateInlineRectCallback?.invoke(leftPx, docTopPx, widthPx, heightPx, navBarPx)
            },
            onCloseInlineOfflinePlayer = {
                onClearInlineOfflineCallback?.invoke()
            },
            onWebViewScrollYChanged = { sy ->
                if (webView === wv) activeWebViewScrollYHolder.intValue = sy
            },
            onWebOverlayActiveChanged = { active ->
                if (webView === wv) onWebOverlayActiveCallback?.invoke(active)
            },
            onRpcPlaybackReported = { state ->
                if (webView === wv) {
                    if (state == null) {
                        discordRpcManager.clearSource(RpcSource.ONLINE_WEBVIEW)
                        discordRpcManager.setBrowsingPage(true)
                    } else {
                        discordRpcManager.reportPlayback(state)
                    }
                }
            }
        )
        var pullStartY = -1f
        wv.setOnTouchListener { view, ev ->
            if (webView === wv) {
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        pullStartY = if (view.scrollY <= 0) ev.rawY else -1f
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (view.scrollY <= 0) {
                            if (pullStartY < 0f) pullStartY = ev.rawY
                            val delta = (ev.rawY - pullStartY).coerceAtLeast(0f)
                            if (delta > 6f) {
                                val stretch = 1f + (delta / (delta + 950f)) * 0.14f
                                activeWebViewStretchYHolder.value = stretch.coerceIn(1f, 1.14f)
                            } else if (activeWebViewStretchYHolder.value != 1f) {
                                activeWebViewStretchYHolder.value = 1f
                            }
                        } else if (activeWebViewStretchYHolder.value != 1f) {
                            pullStartY = -1f
                            activeWebViewStretchYHolder.value = 1f
                        }
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        pullStartY = -1f
                        if (activeWebViewStretchYHolder.value != 1f) {
                            activeWebViewStretchYHolder.value = 1f
                        }
                    }
                }
            }
            false
        }
        ctrl.configure(wv, settings)
        wv.loadUrl(url)
        return wv to ctrl
    }

    private fun destroyCurrentWebView() {
        runCatching { activeController?.dispose() }
        runCatching {
            webView?.let { wv ->
                wv.onPause()
                wv.stopLoading()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
        }
        webView = null
        activeController = null
    }

    private fun loadFreshWebView(url: String, settings: com.obitoabyss.reanimex.data.AppSettings) {
        val container = webViewContainer ?: return
        activeSettings = settings
        destroyCurrentWebView()
        container.removeAllViews()
        val (wv, ctrl) = createConfiguredWebView(url, settings)
        container.addView(wv)
        webView = wv
        activeController = ctrl
        lastVisitedUrl = url
        canGoBackState.value = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sitePrefs = SitePrefs(applicationContext)
        val initialSettings = sitePrefs.load()
        bootInitialSettings = initialSettings

        adBlocker = AdBlocker(applicationContext)
        debugLogger = DebugLogger(applicationContext)
        debugLogger.installCrashHandler()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val exits = am?.getHistoricalProcessExitReasons(packageName, 0, 2).orEmpty()
                val prev = exits.firstOrNull()
                if (prev != null && prev.reason != android.app.ApplicationExitInfo.REASON_EXIT_SELF &&
                    prev.reason != android.app.ApplicationExitInfo.REASON_USER_REQUESTED &&
                    prev.reason != android.app.ApplicationExitInfo.REASON_USER_STOPPED
                ) {
                    val reasonLabel = when (prev.reason) {
                        android.app.ApplicationExitInfo.REASON_CRASH -> "CRASH"
                        android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
                        android.app.ApplicationExitInfo.REASON_ANR -> "ANR"
                        android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                        android.app.ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
                        android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
                        else -> "REASON_${prev.reason}"
                    }
                    val desc = prev.description?.take(180).orEmpty()
                    debugLogger.log(
                        "CRASH",
                        "Previous process exit: $reasonLabel (status=${prev.status}, pss=${prev.pss / 1024}MB${if (desc.isNotBlank()) ", $desc" else ""})",
                        isError = true
                    )
                }
            }
        }
        hlsPrefetchEngine = HlsPrefetchEngine(applicationContext, debugLogger, downloadOwnershipRegistry)
        downloadQueueManager = DownloadQueueManager(applicationContext, debugLogger)
        aniyomiExtensionManager = AniyomiExtensionManager(applicationContext, debugLogger)
        hlsPrefetchEngine.preferredQuality = initialSettings.downloadQuality
        installedExtensionsState.value = aniyomiExtensionManager.scanInstalledExtensions()
        lifecycleScope.launch {
            offlineChromeBitmapsState.value = OfflineChromeCache.loadCachedBitmaps(applicationContext)
        }
        val bootSettings = initialSettings
        discordRpcManager = DiscordRpcManager(debugLogger, isNetworkValidated = { isNetworkValidated() })
        discordRpcManager.updateConfig(bootSettings.discordRpc)
        hlsPrefetchEngine.setDownloadWorkerCount(bootSettings.downloadWorkerCount)
        hlsPrefetchEngine.downloadSubsMode = bootSettings.downloadSubsMode
        hlsPrefetchEngine.downloadAllAudio = bootSettings.downloadAllAudio
        hlsPrefetchEngine.setLocalProxyFallbackEnabled(bootSettings.localProxyFallbackEnabled)
        hlsPrefetchEngine.setForceLocalProxyDebug(bootSettings.forceLocalProxyDebug)
        debugLogger.fullDebugMode = bootSettings.fullDebugModeEnabled
        isNetworkOnlineState.value = isDeviceOnline()
        debugLogger.diagnosticHeaderProvider = {
            val s = activeSettings
            val dlCount = runCatching { hlsPrefetchEngine.getEpisodeDownloads().size }.getOrDefault(0)
            val dlMb = runCatching { hlsPrefetchEngine.getEpisodeDownloads().sumOf { it.totalBytes } / (1024L * 1024L) }.getOrDefault(0L)
            "App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) | Net: ${if (isDeviceOnline()) (if (isOnWifiNetwork()) "Wi-Fi" else "Cellular") else "Offline"}\n" +
                "Config: Method=${s.downloadMethod}, Quality=${s.downloadQuality}, AllAudio=${s.downloadAllAudio}, Subs=${s.downloadSubsMode}, Workers=${s.downloadWorkerCount}, ProxyFallback=${s.localProxyFallbackEnabled}, ForceProxy=${s.forceLocalProxyDebug}, Domain=${s.activeDomain}\n" +
                "Storage: $dlCount ep(s) (${dlMb} MB) | Root=${hlsPrefetchEngine.offlineEngine.offlineRootDir.absolutePath} | DiscordRPC=${s.discordRpc.enabled} (Badge=${s.discordRpc.showSmallAppBadge})"
        }
        hlsPrefetchEngine.downloadCacheExtras = bootSettings.downloadCacheExtras
        registerWifiQueueCallback()
        hlsPrefetchEngine.cleanupOrphanedParts()
        applyFlagSecure(bootSettings.appLockRecentsMode == SitePrefs.RECENTS_BLACK)
        if (bootSettings.appLockEnabled) {
            isAppLockedState.value = true
            val shouldPromptBio = bootSettings.appLockAuthType == SitePrefs.APPLOCK_AUTH_BIOMETRIC ||
                bootSettings.appLockBiometricEnabled ||
                bootSettings.appLockPin.isBlank()
            if (shouldPromptBio) {
                mainHandler.postDelayed({ if (isAppLockedState.value) triggerBiometricUnlock() }, 220L)
            }
        }
        // Auto-resume interrupted DOWNLOADING episodes from prior session after offline index loads
        lifecycleScope.launch {
            hlsPrefetchEngine.offlineEngine.awaitReady()
            kotlinx.coroutines.delay(600L)
            mainHandler.post {
                if (!bootSettings.downloadWifiOnly || isOnWifiNetwork()) {
                    drainPersistentDownloadQueue()
                }
            }
        }

        DownloadForegroundService.onPauseToggleRequested = {
            mainHandler.post {
                if (downloadQueueManager.isQueuePaused.value) {
                    downloadQueueManager.resumeAll()
                    drainPersistentDownloadQueue()
                } else {
                    downloadQueueManager.pauseAll()
                    cancelAllResolversAndReleaseOwners()
                    downloadQueueManager.queueState.value.forEach { q ->
                        hlsPrefetchEngine.pauseEpisodeDownload(q.episodeKey)
                    }
                    stopBackgroundEpisodeDownload(drainNext = false)
                }
            }
        }
        DownloadForegroundService.onTimeoutPauseRequested = {
            mainHandler.post {
                if (!downloadQueueManager.isQueuePaused.value) {
                    downloadQueueManager.pauseAll()
                    cancelAllResolversAndReleaseOwners()
                    downloadQueueManager.queueState.value.forEach { q ->
                        hlsPrefetchEngine.pauseEpisodeDownload(q.episodeKey)
                    }
                    stopBackgroundEpisodeDownload(drainNext = false)
                }
            }
        }
        DownloadForegroundService.onCancelAllRequested = {
            mainHandler.post {
                cancelAllResolversAndReleaseOwners()
                downloadQueueManager.queueState.value.forEach { q ->
                    hlsPrefetchEngine.cancelEpisodeDownload(q.episodeKey)
                }
                downloadQueueManager.clearQueue()
                stopBackgroundEpisodeDownload(drainNext = false)
                DownloadForegroundService.stop(applicationContext)
            }
        }

        hlsPrefetchEngine.setOnEpisodeStatusChanged { epKey, status, errMsg, callbackGen ->
            // Intercept async transfer FAILED BEFORE marking queue terminally failed, notifying, or draining next episode
            val activeLease = downloadOwnershipRegistry.currentLease(epKey)
            // Reject stale callbacks whose originating generation doesn't match the active lease.
            // For PAUSED, allow notification updates when the lease was already released by user pause,
            // but still reject a stale generation when a newer lease is active.
            val authorized = if (status == DownloadStatus.PAUSED) {
                AniyomiMatcherRules.isPausedCallbackAuthorized(activeLease, callbackGen)
            } else {
                AniyomiMatcherRules.isCallbackAuthorized(activeLease, callbackGen)
            }
            if (!authorized) {
                return@setOnEpisodeStatusChanged
            }
            var effectiveErrMsg = errMsg
            if (status == DownloadStatus.FAILED) {
                val qNow = downloadQueueManager.getItem(epKey)
                if (activeLease != null &&
                    (activeLease.owner == DownloadOwner.EXTENSION_DIRECT || activeLease.owner == DownloadOwner.EXTENSION_HLS) &&
                    qNow != null && qNow.status == DownloadStatus.DOWNLOADING
                ) {
                    mainHandler.post {
                        handleExtensionStageFailure(epKey, activeLease, errMsg ?: "Transfer failed")
                    }
                    return@setOnEpisodeStatusChanged
                }
                val released = if (activeLease != null) downloadOwnershipRegistry.releaseIfGeneration(epKey, activeLease.generation) else null
                if (released != null && released.stageErrors.isNotEmpty()) {
                    effectiveErrMsg = (released.stageErrors + "Built-in: ${errMsg ?: "Download failed"}").joinToString(" | ")
                }
            } else if (status == DownloadStatus.COMPLETED) {
                if (activeLease != null) {
                    downloadOwnershipRegistry.releaseIfGeneration(epKey, activeLease.generation)
                }
            }

            downloadQueueManager.markStatus(epKey, status, effectiveErrMsg)
            val qItem = downloadQueueManager.getItem(epKey)
            val epMeta = hlsPrefetchEngine.getEpisodeDownloads().firstOrNull { it.episodeKey == epKey }
            val title = epMeta?.title?.ifBlank { epMeta.slug } ?: qItem?.title ?: epKey.substringBefore(":")
            val epNum = epMeta?.ep ?: qItem?.ep ?: "1"
            val remaining = downloadQueueManager.queueState.value.size
            when (status) {
                DownloadStatus.COMPLETED -> {
                    DownloadForegroundService.postCompletionSummary(applicationContext, title, epNum, failed = false)
                    mainHandler.post {
                        pushDownloadsJsonAsync(force = true)
                        if (downloadQueueManager.hasActiveOrQueued()) {
                            drainPersistentDownloadQueue()
                        } else {
                            DownloadForegroundService.stop(applicationContext)
                        }
                    }
                }
                DownloadStatus.FAILED -> {
                    DownloadForegroundService.postCompletionSummary(applicationContext, title, epNum, failed = true, errorMsg = effectiveErrMsg)
                    mainHandler.post {
                        if (downloadQueueManager.hasActiveOrQueued()) {
                            drainPersistentDownloadQueue()
                        } else {
                            DownloadForegroundService.stop(applicationContext)
                        }
                    }
                }
                DownloadStatus.PAUSED -> {
                    val prog = ((hlsPrefetchEngine.downloadProgressFlow.value[epKey]?.progress ?: 0f) * 100).toInt()
                    DownloadForegroundService.updateProgress(
                        applicationContext, title, epNum, prog, 0L, remaining, DownloadStatus.PAUSED, force = true
                    )
                }
                DownloadStatus.PACKING_MKV -> {
                    DownloadForegroundService.updateProgress(
                        applicationContext, title, epNum, 99, 0L, remaining, DownloadStatus.PACKING_MKV, force = true
                    )
                }
                else -> {}
            }
        }

        debugLogger.log("APP", "Re:anime X started")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !sitePrefs.hasAskedNotifPermission()) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                sitePrefs.markAskedNotifPermission()
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        activeSettings = initialSettings
        val pipFilter = IntentFilter().apply {
            addAction(ACTION_PIP_SEEK_BACK)
            addAction(ACTION_PIP_TOGGLE_PLAY)
            addAction(ACTION_PIP_SEEK_FWD)
            addAction(ACTION_PIP_TOGGLE_SUBS)
            addAction(ACTION_PIP_TOGGLE_MUTE)
            addAction(ACTION_PIP_SKIP85)
        }
        hlsPrefetchEngine.onEpisodeProgressChanged = { epKey, ratio ->
            val cleanEp = epKey.trim()
            val matchesActive = cleanEp.equals(hlsPrefetchEngine.activeEpisodeKey.trim(), ignoreCase = true) ||
                cleanEp.equals(hlsPrefetchEngine.activeBufferEpisodeKey.trim(), ignoreCase = true)
            if (cleanEp.isNotBlank() && matchesActive) {
                activeController?.dispatchCacheProgress(ratio)
            }
        }
        ContextCompat.registerReceiver(this, pipActionReceiver, pipFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        handleDeepLinkIntent(intent)

        setContent {
            ReAnimeXTheme {
                ReAnimeXApp()
            }
        }
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryOptimizationSettings() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            val req = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { startActivity(req) }.onFailure {
                runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
        } else {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
    }

    @Composable
    private fun ReAnimeXApp() {
        val scope = rememberCoroutineScope()
        var settings by remember { mutableStateOf(bootInitialSettings ?: sitePrefs.load()) }
        var hlsCacheBytes by remember { mutableLongStateOf(0L) }
        var hlsPinnedCount by remember { mutableIntStateOf(0) }
        var episodeDownloads by remember { mutableStateOf<List<EpisodeDownloadMeta>>(emptyList()) }
        // Collect episode list updates without forcing root recomposition on every segment tick
        LaunchedEffect(Unit) {
            hlsPrefetchEngine.offlineEpisodesFlow.collect { list ->
                if (list.isNotEmpty() || episodeDownloads.isNotEmpty()) {
                    episodeDownloads = list
                }
            }
        }

        // Push live throttled progress to Foreground Notification & WebView Episode Pills off the root UI tree
        LaunchedEffect(Unit) {
            hlsPrefetchEngine.downloadProgressFlow.collect { progressMap ->
                val active = progressMap.values.firstOrNull {
                    it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PACKING_MKV
                }
                if (active != null) {
                    val pct = (active.progress * 100).toInt().coerceIn(0, 100)
                    val remaining = maxOf(1, downloadQueueManager.queueState.value.size)
                    DownloadForegroundService.updateProgress(
                        context = applicationContext,
                        title = active.title.ifBlank { active.slug },
                        ep = active.ep,
                        pct = pct,
                        speedBps = active.speedBytesPerSec,
                        remainingCount = remaining,
                        status = active.status,
                        force = false
                    )
                    pushDownloadsJsonAsync(force = false)
                }
            }
        }
        var debugEntries by remember { mutableStateOf(debugLogger.getEntries()) }
        var hlsHits by remember { mutableIntStateOf(0) }
        var hlsPrefetched by remember { mutableIntStateOf(0) }
        var showSettings by remember { mutableStateOf(false) }
        var webOverlayActive by remember { mutableStateOf(false) }
        SideEffect {
            onWebOverlayActiveCallback = { active -> webOverlayActive = active }
        }
        var showDevToolsDialog by remember { mutableStateOf(false) }
        var showCurrentChangelog by remember { mutableStateOf(false) }
        var showSplash by remember { mutableStateOf(true) }
        var showOfflinePopup by remember { mutableStateOf(!isDeviceOnline()) }
        var activeOfflinePlay by remember { mutableStateOf<ActiveOfflineSession?>(null) }
        var activeInlineOffline by remember { mutableStateOf<ActiveInlineOfflineSession?>(null) }
        var isOfflineLandscape by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            onNetworkStateChangedCallback = { online ->
                if (online) {
                    // Auto-dismiss offline popup immediately when internet returns; WebView stays intact!
                    showOfflinePopup = false
                } else {
                    scope.launch { episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() } }
                    val onOfflinePage = activeUrlState.value.startsWith(ReAnimeWebController.OFFLINE_DOWNLOADS_URL)
                    if (!onOfflinePage && activeOfflinePlay == null) {
                        showOfflinePopup = true
                    }
                }
            }
            onOfflineDetectedCallback = {
                scope.launch { episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() } }
                val onOfflinePage = activeUrlState.value.startsWith(ReAnimeWebController.OFFLINE_DOWNLOADS_URL)
                if (!onOfflinePage && activeOfflinePlay == null) {
                    showOfflinePopup = true
                }
            }
            onClearInlineOfflineCallback = {
                if (activeInlineOffline != null) {
                    activeInlineOffline = null
                    isOfflineLandscape = false
                }
            }
            onUpdateInlineRectCallback = { leftPx, docTopPx, widthPx, heightPx, navBarPx ->
                activeInlineOffline?.let { cur ->
                    activeInlineOffline = cur.copy(leftPx = leftPx, docTopPx = docTopPx, widthPx = widthPx, heightPx = heightPx, navBarPx = navBarPx)
                }
            }
            onOpenInlineOfflineCallback = { ek, slug, ep, lang, server, leftPx, docTopPx, widthPx, heightPx, navBarPx ->
                scope.launch {
                    val session = withContext(Dispatchers.IO) {
                        val matched = (if (ek.isNotBlank()) hlsPrefetchEngine.getEpisodeDownloads().firstOrNull { it.episodeKey == ek } else null)
                            ?: hlsPrefetchEngine.findDownloadedEpisodeForWatch(slug, ep, lang)
                            ?: return@withContext null
                        val media = hlsPrefetchEngine.getOfflinePlaybackMedia(matched.episodeKey)
                            ?: return@withContext null
                        if (!media.isPlayable) return@withContext null
                        val subFile = hlsPrefetchEngine.getOfflineSubtitleFile(matched.episodeKey)
                        val epDet = hlsPrefetchEngine.loadOfflineEpisodeDetails(matched.episodeKey)
                        val resolvedEp = matched.copy(
                            lang = lang.ifBlank { matched.lang },
                            server = server.ifBlank { matched.server }
                        )
                        ActiveInlineOfflineSession(resolvedEp, media, subFile, epDet, leftPx, docTopPx, widthPx, heightPx, navBarPx)
                    }
                    if (session != null) {
                        activeInlineOffline = session
                    } else {
                        activeController?.restoreOnlinePlayer()
                    }
                }
            }
            
        onOpenDownloadsTabCallback = {
                scope.launch { episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() } }
                webView?.loadUrl(ReAnimeWebController.OFFLINE_DOWNLOADS_URL)
                pushDownloadsJsonAsync(force = true)
            }
            onDownloadQualitySyncedCallback = { _ ->
                settings = sitePrefs.load()
                activeSettings = settings
            }
            onOpenOfflinePlayerByKeyCallback = { epKey ->
                val allEps = hlsPrefetchEngine.getEpisodeDownloads()
                episodeDownloads = allEps
                val chosen = allEps.firstOrNull { it.episodeKey == epKey }
                if (chosen != null) {
                    scope.launch {
                        val session = withContext(Dispatchers.IO) {
                            val media = hlsPrefetchEngine.getOfflinePlaybackMedia(chosen.episodeKey)
                            val subFile = hlsPrefetchEngine.getOfflineSubtitleFile(chosen.episodeKey)
                            val aMeta = hlsPrefetchEngine.loadOfflineAnimeMeta(chosen.slug, chosen)
                            val epDet = hlsPrefetchEngine.loadOfflineEpisodeDetails(chosen.episodeKey)
                            val sibs = hlsPrefetchEngine.getDownloadedEpisodesForSlug(chosen.slug)
                            ActiveOfflineSession(chosen, media?.legacyPlaylistFile, media, subFile, aMeta, epDet, sibs)
                        }
                        activeOfflinePlay = session
                    }
                }
            }
            delay(950L)
            showSplash = false
        }
        onDismissDownloadsTabCallback = {
            if (webView?.url?.startsWith(ReAnimeWebController.OFFLINE_DOWNLOADS_URL) == true && webView?.canGoBack() == true) {
                webView?.goBack()
            }
        }
        var currentChangelogText by remember { mutableStateOf("") }
        var isRecordingDevTools by remember { mutableStateOf(false) }
        var recSeconds by remember { mutableIntStateOf(0) }
        var devToolsSelectedCats by remember {
            mutableStateOf(setOf("timeline", "dom", "css", "network", "console", "storage", "perf", "player", "applogs"))
        }
        LaunchedEffect(Unit) {
            onSettingsAutoUpdated = { updated -> settings = updated }
        }
        LaunchedEffect(isRecordingDevTools) {
            if (isRecordingDevTools) {
                recSeconds = 0
                while (isRecordingDevTools) {
                    delay(1000L)
                    recSeconds += 1
                }
            }
        }
        val loadProgressState = loadProgressStateHolder
        var availableUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
        var isCheckingUpdate by remember { mutableStateOf(false) }
        var isDownloadingUpdate by remember { mutableStateOf(false) }
        var updateDownloadProgress by remember { mutableStateOf(0f) }
        val multiProfileSupported = remember { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
        var statusMessage by remember { mutableStateOf<String?>(null) }
        var isBusy by remember { mutableStateOf(false) }
        val installedExtensions by installedExtensionsState
        var remoteExtensions by remember { mutableStateOf<List<RemoteAniyomiExtension>>(emptyList()) }
        var extensionStatusText by remember { mutableStateOf<String?>(null) }
        var isCheckingExtensions by remember { mutableStateOf(false) }
        var installingExtensionPkg by remember { mutableStateOf<String?>(null) }
        var installingExtensionProgress by remember { mutableStateOf(0f) }
        var showDiscordRpcSettings by remember { mutableStateOf(false) }
        var showDiscordLoginDialog by remember { mutableStateOf(false) }
        val isFullscreenVideo by isFullscreenState
        val isInPipMode by isInPipModeState
        val canGoBack by canGoBackState

        activeSettings = settings

        LaunchedEffect(Unit) {
            sitePrefs.markUpdateChecked()
            val res = withContext(Dispatchers.IO) {
                AppUpdater.checkLatestRelease(
                    settings.githubUpdateToken,
                    includePreReleases = BuildConfig.IS_NIGHTLY || settings.updateChannel == SitePrefs.UPDATE_CHANNEL_BETA
                )
            }
            res.onSuccess { rel ->
                if (rel.isNewer) {
                    availableUpdate = rel
                    notifyUpdateAvailable(rel)
                }
            }
        }
        val pendingOpenDownloads by pendingOpenDownloadsState
        val pendingOpenUpdate by pendingOpenUpdateState
        LaunchedEffect(pendingOpenDownloads) {
            if (pendingOpenDownloads) {
                pendingOpenDownloadsState.value = false
                if (onOpenDownloadsTabCallback != null) {
                    onOpenDownloadsTabCallback?.invoke()
                } else {
                    webView?.loadUrl(ReAnimeWebController.OFFLINE_DOWNLOADS_URL)
                }
            }
        }
        LaunchedEffect(pendingOpenUpdate) {
            if (pendingOpenUpdate) {
                pendingOpenUpdateState.value = false
                if (availableUpdate == null && !isCheckingUpdate) {
                    isCheckingUpdate = true
                    val res = withContext(Dispatchers.IO) {
                        AppUpdater.checkLatestRelease(
                            settings.githubUpdateToken,
                            includePreReleases = BuildConfig.IS_NIGHTLY || settings.updateChannel == SitePrefs.UPDATE_CHANNEL_BETA
                        )
                    }
                    isCheckingUpdate = false
                    res.onSuccess { rel ->
                        if (rel.isNewer) availableUpdate = rel else showSettings = true
                    }.onFailure { showSettings = true }
                }
            }
        }

        BackHandler(enabled = activeOfflinePlay != null || isFullscreenVideo || showSettings || canGoBack) {
            when {
                showSettings -> showSettings = false
                activeOfflinePlay != null -> {
                    activeOfflinePlay = null
                }
                isFullscreenVideo -> {
                    exitFullscreenVideo()
                    isFullscreenState.value = false
                    updatePipParamsSafely()
                }
                webView?.canGoBack() == true -> webView?.goBack()
            }
        }

        val pushFrostedFabsToWebView: () -> Unit = {
            val mm = recSeconds / 60
            val ss = recSeconds % 60
            val recLabel = if (isRecordingDevTools) String.format("● %d:%02d", mm, ss) else "REC"
            val payload = org.json.JSONObject().apply {
                put("showSettings", false)
                put("dockedRight", settings.fabDockedRight)
                put("yRatio", settings.fabVerticalRatio.toDouble())
                put("showRec", !isInPipMode && settings.devToolsEnabled && settings.floatingSnapshotEnabled)
                put("recActive", isRecordingDevTools)
                put("recText", recLabel)
                put("recX", settings.recFabXRatio.toDouble())
                put("recY", settings.recFabYRatio.toDouble())
            }.toString()
            webView?.evaluateJavascript("window.__reanimexUpdateFabs && window.__reanimexUpdateFabs($payload);", null)
        }
        val openSettingsSheetWithBlur: () -> Unit = {
            statusMessage = null
            debugEntries = debugLogger.getEntries()
            hlsHits = debugLogger.hlsHits.get()
            hlsPrefetched = debugLogger.hlsPrefetched.get()
            hlsPinnedCount = hlsPrefetchEngine.getPinnedEpisodeCount()
            scope.launch {
                val loadedEps = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() }
                val loadedBytes = withContext(Dispatchers.IO) { hlsPrefetchEngine.getCacheSizeBytes() }
                episodeDownloads = loadedEps
                hlsCacheBytes = loadedBytes
            }
            showSettings = true
        }
        onOpenSettingsCallback = { openSettingsSheetWithBlur() }
        onSaveFabPosCallback = { dr, yr ->
            settings = sitePrefs.saveFabPosition(dr, yr)
            activeSettings = settings
        }
        onToggleRecCallback = {
            if (!isRecordingDevTools) {
                synchronized(crossWebViewTimeline) { crossWebViewTimeline.clear() }
                globalRecordingActive = true
                isRecordingDevTools = true
                activeController?.setRecordingActive(true)
                activeController?.startDevToolsRecording()
            } else {
                globalRecordingActive = false
                isRecordingDevTools = false
                activeController?.setRecordingActive(false)
                activeController?.stopDevToolsRecording { showDevToolsDialog = true }
            }
            pushFrostedFabsToWebView()
        }
        onOpenDevToolsExportCallback = {
            if (!isRecordingDevTools) showDevToolsDialog = true
        }
        onSaveRecPosCallback = { xr, yr ->
            settings = sitePrefs.saveRecFabPosition(xr, yr)
            activeSettings = settings
        }
        onNavigateOnlinePathCallback = { path ->
            val base = SitePrefs.originUrlFor(settings.activeDomain).trimEnd('/')
            val cleanPath = if (path.startsWith("/")) path else "/$path"
            webView?.loadUrl(base + cleanPath)
        }
        onSwipeHudStyleChangedCallback = { style ->
            val updated = sitePrefs.setSwipeHudStyle(style)
            settings = updated
            activeController?.pushSwipeHudStyle(updated.swipeHudStyle)
        }
        onHideFloatingSnapshotCallback = {
            if (isRecordingDevTools) {
                globalRecordingActive = false
                isRecordingDevTools = false
                activeController?.setRecordingActive(false)
                activeController?.stopDevToolsRecording {}
            }
            settings = sitePrefs.updateFlags(floatingSnapshotEnabled = false)
            activeSettings = settings
            pushFrostedFabsToWebView()
        }
        onRequestFabConfigCallback = { pushFrostedFabsToWebView() }
        LaunchedEffect(
            isInPipMode,
            settings.showFloatingSettingsButton,
            settings.fabDockedRight,
            settings.fabVerticalRatio,
            settings.devToolsEnabled,
            settings.floatingSnapshotEnabled,
            isRecordingDevTools,
            recSeconds,
            settings.recFabXRatio,
            settings.recFabYRatio
        ) {
            pushFrostedFabsToWebView()
        }


        val blurUiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val blurUiActive = settings.blurUiEnabled && blurUiSupported
        var sheetBackdropBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .then(if (isFullscreenVideo || isInPipMode) Modifier else Modifier.statusBarsPadding().navigationBarsPadding())
        ) {
            val density = LocalDensity.current
            val containerWidthPx = with(density) { maxWidth.toPx() }
            val containerHeightPx = with(density) { maxHeight.toPx() }
            val anyBlurOverlayOpen = showSettings || showDiscordRpcSettings ||
                (showOfflinePopup && !activeUrlState.value.startsWith(ReAnimeWebController.OFFLINE_DOWNLOADS_URL))

            // Ensure webViewContainer stays 100% sharp (blur is drawn strictly clipped inside each sheet)
            LaunchedEffect(webViewContainer) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    webViewContainer?.setRenderEffect(null)
                }
            }
            LaunchedEffect(blurUiActive, anyBlurOverlayOpen) {
                if (!blurUiActive || !anyBlurOverlayOpen) {
                    sheetBackdropBitmap = null
                } else if (sheetBackdropBitmap == null) {
                    captureWindowBlurredBackdrop(this@MainActivity) { captured ->
                        if (captured != null) sheetBackdropBitmap = captured
                    }
                }
            }

            SideEffect {
                modalOverlayBlockingWebView = showSettings ||
                    showDiscordRpcSettings ||
                    showDiscordLoginDialog ||
                    showDevToolsDialog ||
                    showCurrentChangelog ||
                    showOfflinePopup ||
                    isAppLockedState.value ||
                    activeOfflinePlay != null
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    object : FrameLayout(ctx) {
                        override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean {
                            if (modalOverlayBlockingWebView) return false
                            return super.dispatchTouchEvent(ev)
                        }
                    }.apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        webViewContainer = this
                        val target = lastVisitedUrl?.takeIf { it.startsWith("https://") }
                            ?: SitePrefs.baseUrlFor(settings.activeDomain)
                        loadFreshWebView(target, settings)
                    }
                }
            )

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        visibility = View.GONE
                        fullscreenContainer = this
                    }
                }
            )

            if (!isFullscreenVideo && !isInPipMode) {
                TopLoadProgressBar(
                    progressState = loadProgressState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .align(Alignment.TopCenter)
                )
            }



            if (false && !isInPipMode && settings.devToolsEnabled && settings.floatingSnapshotEnabled && containerWidthPx > 0f && containerHeightPx > 0f) {
                val snapW = if (isRecordingDevTools) 76.dp else 62.dp
                val snapH = 32.dp
                val snapWPx = with(density) { snapW.toPx() }
                val snapHPx = with(density) { snapH.toPx() }
                val sMinY = with(density) { 48.dp.toPx() }
                val sMaxY = (containerHeightPx - snapHPx - with(density) { 96.dp.toPx() }).coerceAtLeast(sMinY)
                val sMaxX = (containerWidthPx - snapWPx - with(density) { 8.dp.toPx() }).coerceAtLeast(0f)
                val snapX = remember { Animatable((containerWidthPx * settings.recFabXRatio).coerceIn(0f, sMaxX)) }
                val snapY = remember { Animatable((containerHeightPx * settings.recFabYRatio).coerceIn(sMinY, sMaxY)) }

                Surface(
                    color = Color(0x9E0A0A0A),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isRecordingDevTools) DangerRed.copy(alpha = 0.85f)
                        else Color(0x2EFFFFFF)
                    ),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(width = snapW, height = snapH)
                        .graphicsLayer {
                            translationX = snapX.value.coerceIn(0f, sMaxX)
                            translationY = snapY.value.coerceIn(sMinY, sMaxY)
                        }
                        .pointerInput(isRecordingDevTools) {
                            detectTapGestures(
                                onTap = {
                                    if (!isRecordingDevTools) {
                                        synchronized(crossWebViewTimeline) { crossWebViewTimeline.clear() }
                                        globalRecordingActive = true
                                        isRecordingDevTools = true
                                        activeController?.setRecordingActive(true)
                                        activeController?.startDevToolsRecording()
                                    } else {
                                        globalRecordingActive = false
                                        isRecordingDevTools = false
                                        activeController?.setRecordingActive(false)
                                        activeController?.stopDevToolsRecording {
                                            showDevToolsDialog = true
                                        }
                                    }
                                },
                                onLongPress = {
                                    if (!isRecordingDevTools) {
                                        showDevToolsDialog = true
                                    }
                                }
                            )
                        }
                        .pointerInput(sMaxX, sMinY, sMaxY) {
                            detectDragGestures(
                                onDragEnd = {
                                    val xr = (snapX.value / containerWidthPx).coerceIn(0f, 0.92f)
                                    val yr = (snapY.value / containerHeightPx).coerceIn(0.06f, 0.88f)
                                    settings = sitePrefs.saveRecFabPosition(xr, yr)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    scope.launch {
                                        snapX.snapTo((snapX.value + dragAmount.x).coerceIn(0f, sMaxX))
                                        snapY.snapTo((snapY.value + dragAmount.y).coerceIn(sMinY, sMaxY))
                                    }
                                }
                            )
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0x28FFFFFF), Color(0x06FFFFFF))
                                    )
                                )
                        )
                        val mm = recSeconds / 60
                        val ss = recSeconds % 60
                        Text(
                            text = if (isRecordingDevTools) String.format("● %d:%02d", mm, ss) else "REC",
                            color = if (isRecordingDevTools) DangerRed else LimeAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.4.sp
                        )
                    }
                }
            }
        }

        if (showCurrentChangelog) {
            ReleaseNotesFullScreenSheet(
                title = "What's New",
                versionBadge = "v${BuildConfig.VERSION_NAME} · Installed",
                markdown = currentChangelogText,
                primaryButtonLabel = "Close",
                isUpdateSheet = false,
                isDownloading = false,
                downloadProgress = 0f,
                downloadingLabel = null,
                onPrimaryAction = { showCurrentChangelog = false },
                onDismiss = { showCurrentChangelog = false }
            )
        }

        if (showDevToolsDialog) {
            val allCats = listOf(
                "timeline" to "Timeline",
                "dom" to "DOM & Toasts",
                "css" to "CSS & Theme",
                "network" to "Network & API",
                "console" to "Console & JS",
                "storage" to "Storage",
                "perf" to "Perf",
                "player" to "Player Iframe",
                "applogs" to "App Logs"
            )
            ReGlassDialog(onDismissRequest = { showDevToolsDialog = false }) {
                Text(
                    text = "DevTools Snapshot Exporter",
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                    color = CyanAccent
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Select categories to copy (tap REC pill to start/stop recording, long-press for instant export):",
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(
                            "ALL" to allCats.map { it.first }.toSet(),
                            "CSS ONLY" to setOf("css"),
                            "API ONLY" to setOf("network"),
                            "DOM+CSS" to setOf("dom", "css")
                        ).forEach { (lbl, preset) ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ObsidianCard)
                                    .border(1.dp, ObsidianBorder, RoundedCornerShape(6.dp))
                                    .clickable { devToolsSelectedCats = preset }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lbl, color = LimeAccent, fontSize = 9.5.sp, fontWeight = FontWeight.Black, maxLines = 1)
                            }
                        }
                    }
                    allCats.chunked(2).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            rowItems.forEach { (key, label) ->
                                val selected = devToolsSelectedCats.contains(key)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(if (selected) LimeAccent.copy(alpha = 0.18f) else ObsidianBg)
                                        .border(
                                            1.dp,
                                            if (selected) LimeAccent else ObsidianBorder,
                                            RoundedCornerShape(7.dp)
                                        )
                                        .clickable {
                                            devToolsSelectedCats = if (selected) devToolsSelectedCats - key else devToolsSelectedCats + key
                                        }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) LimeAccent else TextMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showDevToolsDialog = false }) {
                        Text("Close", color = TextMuted)
                    }
                    Button(
                        enabled = devToolsSelectedCats.isNotEmpty(),
                        onClick = {
                            val chosen = devToolsSelectedCats
                            showDevToolsDialog = false
                            val tlDump = synchronized(crossWebViewTimeline) { crossWebViewTimeline.joinToString("\n") }
                            activeController?.captureDevToolsSnapshot(
                                categories = chosen,
                                appLogsText = debugLogger.exportText(),
                                crossWebViewTimeline = tlDump
                            ) { snapshot ->
                                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Re:anime X DevTools Snapshot", snapshot))
                                statusMessage = "Copied DevTools snapshot (${chosen.joinToString(", ").uppercase()})."
                            }
                        },
                        shape = RoundedCornerShape(7.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = LimeAccent, contentColor = Color(0xFF080A04))
                    ) {
                        Text("COPY SELECTED", fontWeight = FontWeight.Black, fontSize = 11.5.sp)
                    }
                }
            }
        }


        // ── Native Media3 ExoPlayer Offline Player (1:1 Re:ANIME Watch & Info UI) ──
        // ── Online Watch Page "0 Data" Embedded Slot (0ms native WebView scroll lock + navbar clipping!) ──
        activeInlineOffline?.takeIf { activeOfflinePlay == null }?.let { inlineSess ->
            val density = LocalDensity.current
            val isFull = isOfflineLandscape || isInPipMode
            val clipTopPx = if (isFull) 0f else inlineSess.navBarPx.coerceAtLeast(0f)
            val isOccludedByWebOverlay = !isFull && webOverlayActive
            val clipTopDp = with(density) { clipTopPx.toDp() }
            val boxMod = if (isFull) {
                Modifier.fillMaxSize()
            } else {
                val wDp = with(density) { inlineSess.widthPx.coerceAtLeast(160f).toDp() }
                val hDp = with(density) { inlineSess.heightPx.coerceAtLeast(90f).toDp() }
                Modifier
                    .offset {
                        val liveTopPx = inlineSess.docTopPx - activeWebViewScrollYHolder.intValue.toFloat()
                        IntOffset(
                            kotlin.math.round(inlineSess.leftPx).toInt(),
                            kotlin.math.round(liveTopPx - clipTopPx).toInt()
                        )
                    }
                    .size(width = wDp, height = hDp)
                    .graphicsLayer {
                        val liveTopPx = inlineSess.docTopPx - activeWebViewScrollYHolder.intValue.toFloat()
                        val isScrolledOffTop = (liveTopPx + inlineSess.heightPx) <= clipTopPx
                        alpha = if (isScrolledOffTop || isOccludedByWebOverlay) 0f else 1f
                        scaleY = activeWebViewStretchYHolder.value
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    }
            }
            CompositionLocalProvider(LocalBlurUiEnabled provides blurUiActive) {
            Box(
                modifier = (if (isFull) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(top = clipTopDp)
                        .clipToBounds()
                }).zIndex(UiLayer.INLINE_PLAYER)
            ) {
                ReAnimeMpvPlayerBox(
                    episode = inlineSess.episode,
                    playbackMedia = inlineSess.playbackMedia,
                    subtitleFile = inlineSess.subtitleFile,
                    episodeDetails = inlineSess.episodeDetails,
                    offlinePlayerLayoutJson = settings.offlinePlayerLayoutJson,
                    onSaveOfflinePlayerLayout = { jsonStr ->
                        settings = sitePrefs.setOfflinePlayerLayoutJson(jsonStr)
                    },
                    autoDeleteWatched = settings.downloadAutoDeleteWatched,
                    onAutoDeleteWatched = { watchedKey ->
                        hlsPrefetchEngine.deleteEpisodeCache(watchedKey)
                        scope.launch { episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() } }
                        pushDownloadsJsonAsync(force = true)
                        statusMessage = "Auto-deleted watched episode."
                    },
                    autoPipEnabled = settings.autoPipEnabled,
                    onToggleAutoPip = { enabled ->
                        val updated = sitePrefs.setAutoPipEnabled(enabled)
                        settings = updated
                        activeSettings = updated
                        updatePipParamsSafely()
                        webView?.evaluateJavascript("window.__reanimexSyncAutoPip && window.__reanimexSyncAutoPip($enabled)", null)
                    },
                    onVideoBoundsChanged = { rect ->
                        pipSourceRect = rect
                        updatePipParamsSafely()
                    },
                    onSaveResumePos = { epKey, posMs ->
                        hlsPrefetchEngine.saveEpisodeResumePosition(epKey, posMs)
                    },
                    onSyncWatchProgress = { curSec, durSec ->
                        activeController?.syncWatchProgress(
                            slug = inlineSess.episode.slug,
                            ep = inlineSess.episode.ep,
                            currentTimeSec = curSec,
                            durationSec = durSec,
                            server = inlineSess.episode.server,
                            lang = inlineSess.episode.lang
                        )
                    },
                    onLandscapeChanged = { land -> isOfflineLandscape = land },
                    defaultOfflineAudio = settings.defaultOfflineAudio,
                    defaultOfflineSubs = settings.defaultOfflineSubs,
                    swipeHudStyle = settings.swipeHudStyle,
                    onSetSwipeHudStyle = { st ->
                        settings = sitePrefs.setSwipeHudStyle(st); activeController?.pushSwipeHudStyle(settings.swipeHudStyle)
                        activeSettings = settings
                    },
                    onRpcPlaybackUpdate = { playingNow, posSec, durSec ->
                        discordRpcManager.reportPlayback(
                            RpcPlaybackState(
                                source = RpcSource.EMBEDDED_MPV_SLOT,
                                title = inlineSess.episode.title,
                                slug = inlineSess.episode.slug,
                                episode = inlineSess.episode.ep,
                                lang = inlineSess.episode.lang,
                                posterUrl = inlineSess.episode.posterUrl,
                                watchUrl = inlineSess.episode.watchUrl,
                                isPlaying = playingNow,
                                positionSec = posSec,
                                durationSec = durSec
                            )
                        )
                    },
                    onRpcClosed = { discordRpcManager.clearSource(RpcSource.EMBEDDED_MPV_SLOT) },
                    isInPipMode = isInPipMode,
                    onRequestPip = { enterTruePip() },
                    onPipStateChanged = { playing, subsVisible, muted ->
                        pipPlaying = playing
                        pipSubsVisible = subsVisible
                        pipMuted = muted
                        updatePipParamsSafely()
                    },
                    modifier = boxMod
                )
            }
            }
        }

        activeOfflinePlay?.let { session ->
            CompositionLocalProvider(LocalBlurUiEnabled provides (settings.blurUiEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)) {
            OfflinePlayerScreen(
                episode = session.episode,
                playlistFile = session.playlistFile,
                playbackMedia = session.playbackMedia,
                subtitleFile = session.subtitleFile,
                animeMeta = session.animeMeta,
                episodeDetails = session.episodeDetails,
                downloadedSiblings = session.siblings,
                offlinePlayerLayoutJson = settings.offlinePlayerLayoutJson,
                onSaveOfflinePlayerLayout = { jsonStr ->
                    settings = sitePrefs.setOfflinePlayerLayoutJson(jsonStr)
                },
                onSaveResumePos = { epKey, posMs ->
                    hlsPrefetchEngine.saveEpisodeResumePosition(epKey, posMs)
                },
                autoDeleteWatched = settings.downloadAutoDeleteWatched,
                onAutoDeleteWatched = { watchedKey ->
                    hlsPrefetchEngine.deleteEpisodeCache(watchedKey)
                    scope.launch { episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() } }
                    pushDownloadsJsonAsync(force = true)
                    statusMessage = "Auto-deleted watched episode."
                },
                autoPipEnabled = settings.autoPipEnabled,
                onToggleAutoPip = { enabled ->
                    val updated = sitePrefs.setAutoPipEnabled(enabled)
                    settings = updated
                    activeSettings = updated
                    updatePipParamsSafely()
                    webView?.evaluateJavascript("window.__reanimexSyncAutoPip && window.__reanimexSyncAutoPip($enabled)", null)
                },
                defaultOfflineAudio = settings.defaultOfflineAudio,
                defaultOfflineSubs = settings.defaultOfflineSubs,
                swipeHudStyle = settings.swipeHudStyle,
                onSetSwipeHudStyle = { st ->
                    settings = sitePrefs.setSwipeHudStyle(st); activeController?.pushSwipeHudStyle(settings.swipeHudStyle)
                    activeSettings = settings
                },
                autoPlay = settings.offlineAutoPlay,
                onToggleAutoPlay = { enabled ->
                    val updated = sitePrefs.updateOfflinePlaybackPrefs(autoPlay = enabled)
                    settings = updated
                    activeSettings = updated
                },
                autoNext = settings.offlineAutoNext,
                onToggleAutoNext = { enabled ->
                    val updated = sitePrefs.updateOfflinePlaybackPrefs(autoNext = enabled)
                    settings = updated
                    activeSettings = updated
                },
                autoSkipIntroOutro = settings.offlineAutoSkipIntroOutro,
                onToggleAutoSkipIntroOutro = { enabled ->
                    val updated = sitePrefs.updateOfflinePlaybackPrefs(autoSkipIntroOutro = enabled)
                    settings = updated
                    activeSettings = updated
                },
                onVideoBoundsChanged = { rect ->
                    pipSourceRect = rect
                    updatePipParamsSafely()
                },
                onLandscapeChanged = { land -> isOfflineLandscape = land },
                onRpcPlaybackUpdate = { playingNow, posSec, durSec ->
                    discordRpcManager.reportPlayback(
                        RpcPlaybackState(
                            source = RpcSource.OFFLINE_FULL_PLAYER,
                            title = session.episode.title,
                            slug = session.episode.slug,
                            episode = session.episode.ep,
                            lang = session.episode.lang,
                            posterUrl = session.episode.posterUrl,
                            watchUrl = session.episode.watchUrl,
                            isPlaying = playingNow,
                            positionSec = posSec,
                            durationSec = durSec
                        )
                    )
                },
                onRpcClosed = { discordRpcManager.clearSource(RpcSource.OFFLINE_FULL_PLAYER) },
                onSwitchEpisode = { targetEp ->
                    scope.launch {
                        val nextSession = withContext(Dispatchers.IO) {
                            val media = hlsPrefetchEngine.getOfflinePlaybackMedia(targetEp.episodeKey)
                            val subFile = hlsPrefetchEngine.getOfflineSubtitleFile(targetEp.episodeKey)
                            val aMeta = hlsPrefetchEngine.loadOfflineAnimeMeta(targetEp.slug, targetEp)
                            val epDet = hlsPrefetchEngine.loadOfflineEpisodeDetails(targetEp.episodeKey)
                            val sibs = hlsPrefetchEngine.getDownloadedEpisodesForSlug(targetEp.slug)
                            ActiveOfflineSession(targetEp, media?.legacyPlaylistFile, media, subFile, aMeta, epDet, sibs)
                        }
                        activeOfflinePlay = nextSession
                    }
                },
                onClose = {
                    isOfflineLandscape = false
                    activeOfflinePlay = null
                    if (!activeUrlState.value.contains("/watch/")) {
                        pipPlaying = false
                    }
                    updatePipParamsSafely()
                },
                isInPipMode = isInPipMode,
                onRequestPip = { enterTruePip() },
                onPipStateChanged = { playing, subsVisible, muted ->
                    pipPlaying = playing
                    pipSubsVisible = subsVisible
                    pipMuted = muted
                    updatePipParamsSafely()
                }
            )
            }
        }

        // ── Unified Native Draggable Floating Settings Pill (Online + Offline, UiLayer.FLOATING_CHROME) ──
        if (!isFullscreenVideo && !isOfflineLandscape && !showSettings && !isInPipMode && !showSplash && !isAppLockedState.value && !isRecentsCoverVisibleState.value && settings.showFloatingSettingsButton) {
            var containerWidthPx by remember { mutableFloatStateOf(0f) }
            var containerHeightPx by remember { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(UiLayer.FLOATING_CHROME)
                    .onSizeChanged { size ->
                        containerWidthPx = size.width.toFloat()
                        containerHeightPx = size.height.toFloat()
                    }
            ) {
                val density = LocalDensity.current
        if (containerWidthPx > 0f && containerHeightPx > 0f) {
            val tabWidthDp = 26.dp
            val tabHeightDp = 54.dp
            val tabWidthPx = with(density) { tabWidthDp.toPx() }
            val tabHeightPx = with(density) { tabHeightDp.toPx() }
            val minY = with(density) { 48.dp.toPx() }
            val maxY = (containerHeightPx - tabHeightPx - with(density) { 110.dp.toPx() }).coerceAtLeast(minY)
            val rightEdgeX = (containerWidthPx - tabWidthPx).coerceAtLeast(0f)

            var isDockedRight by remember { mutableStateOf(settings.fabDockedRight) }
            var isDragging by remember { mutableStateOf(false) }

            val animX = remember {
                Animatable(if (settings.fabDockedRight) rightEdgeX else 0f)
            }
            val fixedYRatio = settings.fabVerticalRatio
            val animY = remember {
                Animatable((containerHeightPx * fixedYRatio).coerceIn(minY, maxY))
            }

            LaunchedEffect(containerWidthPx, containerHeightPx, settings.fabDockedRight, fixedYRatio) {
                if (!isDragging) {
                    isDockedRight = settings.fabDockedRight
                    animY.snapTo((containerHeightPx * fixedYRatio).coerceIn(minY, maxY))
                }
            }

            val openSettingsAction: () -> Unit = {
                statusMessage = null
                debugEntries = debugLogger.getEntries()
                hlsHits = debugLogger.hlsHits.get()
                hlsPrefetched = debugLogger.hlsPrefetched.get()
                hlsPinnedCount = hlsPrefetchEngine.getPinnedEpisodeCount()
                scope.launch {
                    episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() }
                    hlsCacheBytes = withContext(Dispatchers.IO) {
                        hlsPrefetchEngine.getCacheSizeBytes()
                    }
                }
                if (blurUiActive) {
                    captureWindowBlurredBackdrop(this@MainActivity) { captured ->
                        sheetBackdropBitmap = captured
                        showSettings = true
                    }
                } else {
                    showSettings = true
                }
            }

            // Translucent floating Dialog with Android 12+ SurfaceFlinger live hardware blur (16dp <-> 48dp, 120 FPS native drag)
            val collapsedWidthPx = with(density) { 16.dp.toPx() }.toInt().coerceAtLeast(1)
            val collapsedHeightPx = with(density) { 54.dp.toPx() }.toInt().coerceAtLeast(1)
            val expandedSizePx = with(density) { 48.dp.toPx() }.toInt().coerceAtLeast(1)
            val cornerPx = with(density) { 12.dp.toPx() }
            val edgeHidePx = kotlin.math.ceil(cornerPx).toInt()
            val borderPx = with(density) { 1.dp.toPx() }.toInt().coerceAtLeast(1)
            val blurRadiusPx = with(density) { 18.dp.toPx() }.toInt().coerceIn(24, 64)
            val touchSlop = remember { android.view.ViewConfiguration.get(this@MainActivity).scaledTouchSlop }

            DisposableEffect(containerWidthPx, containerHeightPx, blurUiActive) {
                val dialog = android.app.Dialog(this@MainActivity, android.R.style.Theme_Translucent_NoTitleBar)
                dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
                dialog.setCancelable(false)

                val bgDrawable = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    setColor(if (blurUiActive) 0x520C1017 else 0xF0080A10.toInt())
                    setStroke(borderPx, 0x48FFFFFF)
                }

                var curDockedRight = settings.fabDockedRight
                var curExpanded = false
                var curDragging = false
                var curW = collapsedWidthPx
                var curH = collapsedHeightPx
                var curX = if (curDockedRight) (containerWidthPx - curW).coerceAtLeast(0f) else 0f
                var curY = (containerHeightPx * fixedYRatio).coerceIn(minY, maxY)
                var snapAnimator: android.animation.ValueAnimator? = null
                val collapseHandler = android.os.Handler(android.os.Looper.getMainLooper())
                var collapseRunnable: Runnable? = null

                fun applyShape() {
                    bgDrawable.cornerRadius = cornerPx
                    bgDrawable.setStroke(borderPx, if (curDragging) 0xFFA3E635.toInt() else 0x48FFFFFF)
                }

                val pillContentView = object : View(this@MainActivity) {
                    private val strokePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        style = android.graphics.Paint.Style.STROKE
                        strokeCap = android.graphics.Paint.Cap.ROUND
                    }
                    private val fillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        style = android.graphics.Paint.Style.FILL
                    }
                    override fun onDraw(canvas: android.graphics.Canvas) {
                        super.onDraw(canvas)
                        val d = resources.displayMetrics.density
                        val visLeft = if (!curDragging && !curDockedRight) edgeHidePx.toFloat() else 0f
                        val visW = if (curDragging) width.toFloat() else (width - edgeHidePx).toFloat().coerceAtLeast(1f)
                        if (curExpanded || curDragging) {
                            val tint = if (curDragging) 0xFFA3E635.toInt() else 0xFFFFFFFF.toInt()
                            strokePaint.color = tint
                            fillPaint.color = tint
                            val iconSz = 18f * d
                            val ox = visLeft + (visW - iconSz) / 2f
                            val oy = (height - iconSz) / 2f
                            val strokeW = 1.65f * d
                            strokePaint.strokeWidth = strokeW
                            val knobR = 2.1f * d
                            val rows = floatArrayOf(0.22f, 0.50f, 0.78f)
                            val knobs = floatArrayOf(0.32f, 0.68f, 0.42f)
                            for (i in 0..2) {
                                val ry = oy + iconSz * rows[i]
                                val kx = ox + iconSz * knobs[i]
                                canvas.drawLine(ox + strokeW, ry, ox + iconSz - strokeW, ry, strokePaint)
                                canvas.drawCircle(kx, ry, knobR, fillPaint)
                            }
                        } else {
                            fillPaint.color = 0xD8FFFFFF.toInt()
                            val barW = 3f * d
                            val barH = 22f * d
                            val left = visLeft + (visW - barW) / 2f
                            val top = (height - barH) / 2f
                            canvas.drawRoundRect(left, top, left + barW, top + barH, barW / 2f, barW / 2f, fillPaint)
                        }
                    }
                }

                val rootView = object : FrameLayout(this@MainActivity) {
                    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                        super.onLayout(changed, left, top, right, bottom)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val w = right - left
                            val h = bottom - top
                            if (w > 0 && h > 0) {
                                systemGestureExclusionRects = listOf(android.graphics.Rect(0, 0, w, h))
                            }
                        }
                    }
                }.apply {
                    contentDescription = "Re:anime X Settings"
                    addView(
                        pillContentView,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }

                fun applyWindowBounds(nx: Float, ny: Float, nw: Int, nh: Int) {
                    curX = nx
                    curY = ny
                    curW = nw
                    curH = nh
                    val w = dialog.window ?: return
                    val hide = if (curDragging) 0 else edgeHidePx
                    val lp = w.attributes
                    lp.x = (nx - if (!curDragging && !curDockedRight) hide else 0).toInt()
                    lp.y = ny.toInt()
                    lp.width = nw + hide
                    lp.height = nh
                    runCatching { w.attributes = lp }
                }

                fun setExpandedState(expanded: Boolean) {
                    collapseRunnable?.let { collapseHandler.removeCallbacks(it) }
                    snapAnimator?.cancel()
                    curExpanded = expanded
                    applyShape()
                    val fromX = curX
                    val fromY = curY
                    val fromW = curW
                    val fromH = curH
                    val nw = if (expanded) expandedSizePx else collapsedWidthPx
                    val nh = if (expanded) expandedSizePx else collapsedHeightPx
                    val targetX = if (curDockedRight) (containerWidthPx - nw).coerceAtLeast(0f) else 0f
                    val targetY = (fromY + (fromH - nh) / 2f).coerceIn(minY, maxY)
                    pillContentView.alpha = 0.25f
                    pillContentView.scaleX = 0.85f
                    pillContentView.scaleY = 0.85f
                    pillContentView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260L).start()
                    snapAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 260L
                        interpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
                        addUpdateListener { va ->
                            val f = va.animatedValue as Float
                            applyWindowBounds(
                                fromX + (targetX - fromX) * f,
                                fromY + (targetY - fromY) * f,
                                (fromW + (nw - fromW) * f).toInt().coerceAtLeast(1),
                                (fromH + (nh - fromH) * f).toInt().coerceAtLeast(1)
                            )
                            pillContentView.invalidate()
                        }
                        start()
                    }
                    if (expanded) {
                        val r = Runnable {
                            if (curExpanded && !curDragging) setExpandedState(false)
                        }
                        collapseRunnable = r
                        collapseHandler.postDelayed(r, 3_000L)
                    }
                }

                applyShape()
                dialog.setContentView(rootView)
                val win = dialog.window
                if (win != null) {
                    win.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
                    win.setBackgroundDrawable(bgDrawable)
                    win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    win.addFlags(
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    )
                    if (blurUiActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        runCatching { win.setBackgroundBlurRadius(blurRadiusPx) }
                    }
                    val lp = win.attributes
                    lp.gravity = android.view.Gravity.TOP or android.view.Gravity.START
                    lp.width = curW + edgeHidePx
                    lp.height = curH
                    lp.x = (curX - if (!curDockedRight) edgeHidePx else 0).toInt()
                    lp.y = curY.toInt()
                    win.attributes = lp
                }

                var downRawX = 0f
                var downRawY = 0f
                var startWinX = 0f
                var startWinY = 0f

                rootView.setOnTouchListener { _, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            snapAnimator?.cancel()
                            collapseRunnable?.let { collapseHandler.removeCallbacks(it) }
                            downRawX = ev.rawX
                            downRawY = ev.rawY
                            startWinX = curX
                            startWinY = curY
                            curDragging = false
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = ev.rawX - downRawX
                            val dy = ev.rawY - downRawY
                            if (!curDragging && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) {
                                curDragging = true
                                applyShape()
                                if (curW != expandedSizePx || curH != expandedSizePx) {
                                    val centeredX = (startWinX - (expandedSizePx - curW) / 2f).coerceIn(0f, (containerWidthPx - expandedSizePx).coerceAtLeast(0f))
                                    startWinX = centeredX
                                    applyWindowBounds(centeredX, startWinY, expandedSizePx, expandedSizePx)
                                }
                                pillContentView.invalidate()
                            }
                            if (curDragging) {
                                val maxDragX = (containerWidthPx - expandedSizePx).coerceAtLeast(0f)
                                val nx = (startWinX + dx).coerceIn(0f, maxDragX)
                                val ny = (startWinY + dy).coerceIn(minY, maxY)
                                applyWindowBounds(nx, ny, expandedSizePx, expandedSizePx)
                            }
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            if (!curDragging && ev.actionMasked == MotionEvent.ACTION_UP) {
                                if (!curExpanded) {
                                    setExpandedState(true)
                                } else {
                                    setExpandedState(false)
                                    openSettingsAction()
                                }
                            } else {
                                curDragging = false
                                val centerX = curX + (curW / 2f)
                                val snapRight = centerX >= (containerWidthPx / 2f)
                                curDockedRight = snapRight
                                curExpanded = false
                                applyShape()
                                val finalW = collapsedWidthPx
                                val finalH = collapsedHeightPx
                                val targetX = if (snapRight) (containerWidthPx - finalW).coerceAtLeast(0f) else 0f
                                val targetY = curY.coerceIn(minY, maxY)
                                val yRatio = (targetY / containerHeightPx).coerceIn(0.08f, 0.82f)
                                val fromX = curX
                                applyWindowBounds(fromX, targetY, finalW, finalH)
                                snapAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                                    duration = 200L
                                    interpolator = android.view.animation.DecelerateInterpolator()
                                    addUpdateListener { va ->
                                        val f = va.animatedValue as Float
                                        applyWindowBounds(fromX + (targetX - fromX) * f, targetY, finalW, finalH)
                                    }
                                    addListener(object : android.animation.AnimatorListenerAdapter() {
                                        override fun onAnimationEnd(animation: android.animation.Animator) {
                                            settings = sitePrefs.saveFabPosition(snapRight, yRatio)
                                        }
                                    })
                                    start()
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }

                runCatching { dialog.show() }
                onDispose {
                    collapseRunnable?.let { collapseHandler.removeCallbacks(it) }
                    runCatching { snapAnimator?.cancel() }
                    runCatching { if (dialog.isShowing) dialog.dismiss() }
                }
            }
        }
            }
        }

        val isAppLocked by isAppLockedState
        if (isAppLocked) {
            var pinAttempt by remember { mutableStateOf("") }
            var pinError by remember { mutableStateOf(false) }
            val hasSecret = settings.appLockPin.isNotBlank() && settings.appLockAuthType != SitePrefs.APPLOCK_AUTH_BIOMETRIC
            val isDigitsMode = settings.appLockAuthType == SitePrefs.APPLOCK_AUTH_DIGITS
            val showBioButton = settings.appLockAuthType == SitePrefs.APPLOCK_AUTH_BIOMETRIC || settings.appLockBiometricEnabled || !hasSecret
            val tryUnlockSecret: () -> Unit = {
                if (pinAttempt == settings.appLockPin) {
                    isAppLockedState.value = false
                    pinAttempt = ""
                    pinError = false
                } else {
                    pinError = true
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(UiLayer.SPLASH + 5f)
                    .blockUnderlyingTouchAndScroll()
                    .background(Color.Black)
                    .imePadding()
                    .clickable(enabled = true, onClick = {}),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = "Re:anime X",
                        modifier = Modifier.size(84.dp).clip(CircleShape)
                    )
                    Text("Re:anime X Locked", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = when {
                            hasSecret && isDigitsMode -> "Enter your PIN to continue"
                            hasSecret -> "Enter your password to continue"
                            else -> "Authenticate to continue watching"
                        },
                        color = Color(0xFF9CA3AF),
                        fontSize = 12.sp
                    )
                    if (hasSecret) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF0E1015))
                                .border(1.dp, if (pinError) DangerRed else Color(0xFF262A34), RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (pinAttempt.isEmpty()) {
                                Text(
                                    text = if (isDigitsMode) "Enter digits PIN" else "Enter password",
                                    color = Color(0xFF6B7280),
                                    fontSize = 14.sp
                                )
                            }
                            androidx.compose.foundation.text.BasicTextField(
                                value = pinAttempt,
                                onValueChange = { v ->
                                    val filtered = if (isDigitsMode) v.filter { it.isDigit() }.take(8) else v.take(32)
                                    pinAttempt = filtered
                                    pinError = false
                                    if (isDigitsMode && filtered == settings.appLockPin) {
                                        isAppLockedState.value = false
                                        pinAttempt = ""
                                    } else if (isDigitsMode && filtered.length >= settings.appLockPin.length) {
                                        pinError = true
                                    }
                                },
                                singleLine = true,
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFFC6FF00)),
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = if (isDigitsMode) KeyboardType.NumberPassword else KeyboardType.Password,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(onDone = { tryUnlockSecret() }),
                                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 16.sp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (pinError) {
                            Text(if (isDigitsMode) "Incorrect PIN" else "Incorrect password", color = DangerRed, fontSize = 11.sp)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFC6FF00))
                                .clickable { tryUnlockSecret() }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Unlock", color = Color(0xFF0A0C10), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (showBioButton) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.75f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (hasSecret) Color(0xFF12151C) else Color(0xFFC6FF00))
                                .border(1.dp, if (hasSecret) Color(0xFF2B313D) else Color.Transparent, RoundedCornerShape(10.dp))
                                .clickable { triggerBiometricUnlock() }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Unlock with Biometrics",
                                color = if (hasSecret) Color.White else Color(0xFF0A0C10),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        if (showDiscordRpcSettings && !showDiscordLoginDialog && !isAppLocked && !isRecentsCoverVisibleState.value && availableUpdate == null && !showCurrentChangelog) {
            CompositionLocalProvider(
                LocalBlurUiEnabled provides blurUiActive,
                LocalSheetBackdropBitmap provides sheetBackdropBitmap
            ) {
            Box(modifier = Modifier.fillMaxSize().zIndex(UiLayer.SHEETS + 1f)) {
                val discordRpcState by discordRpcManager.connectionState.collectAsState()
                val discordRpcStatusText by discordRpcManager.statusDetail.collectAsState()
                val activeRpcPlayback by discordRpcManager.activePlayback.collectAsState()
                DiscordRpcSettingsSheet(
                    config = settings.discordRpc,
                    connectionState = discordRpcState,
                    statusDetail = discordRpcStatusText,
                    activePlayback = activeRpcPlayback,
                    onUpdateConfig = { nextRpc ->
                        val updated = sitePrefs.updateDiscordRpc(nextRpc)
                        settings = updated
                        activeSettings = updated
                        discordRpcManager.updateConfig(updated.discordRpc)
                    },
                    onOpenDiscordLogin = { showDiscordLoginDialog = true },
                    onDisconnect = {
                        val cleared = settings.discordRpc.copy(token = "", enabled = false)
                        val updated = sitePrefs.updateDiscordRpc(cleared)
                        settings = updated
                        activeSettings = updated
                        discordRpcManager.updateConfig(updated.discordRpc)
                        statusMessage = "Disconnected Discord Rich Presence."
                    },
                    onSearchAnime = { query ->
                        val wvJson = activeController?.fetchSiteSearchJson(query)
                        if (!wvJson.isNullOrBlank()) {
                            runCatching { DiscordRpcManager.parseSearchResultsJson(wvJson) }
                        } else {
                            val baseUrl = SitePrefs.originUrlFor(settings.activeDomain).trimEnd('/')
                            val ua = runCatching { webView?.settings?.userAgentString.orEmpty() }.getOrDefault("")
                            discordRpcManager.searchSiteAnime(baseUrl, query, ua)
                        }
                    },
                    onBack = { showDiscordRpcSettings = false }
                )
            }
            }
        }

        if (showDiscordLoginDialog) {
            Box(modifier = Modifier.fillMaxSize().zIndex(UiLayer.DIALOGS)) {
                DiscordLoginWebViewDialog(
                    onTokenCaptured = { tok ->
                        showDiscordLoginDialog = false
                        val next = settings.discordRpc.copy(token = tok.trim(), enabled = true)
                        val updated = sitePrefs.updateDiscordRpc(next)
                        settings = updated
                        activeSettings = updated
                        discordRpcManager.updateConfig(updated.discordRpc)
                        statusMessage = "Connected Discord Rich Presence!"
                    },
                    onDismiss = { showDiscordLoginDialog = false }
                )
            }
        }

        // ── No Internet Popup -> Leads straight to Offline Downloads ───────────
        if (showSettings && !showDiscordRpcSettings && !showDiscordLoginDialog && !isAppLocked && !isRecentsCoverVisibleState.value && availableUpdate == null && !showCurrentChangelog) {
            CompositionLocalProvider(
                LocalBlurUiEnabled provides blurUiActive,
                LocalSheetBackdropBitmap provides sheetBackdropBitmap
            ) {
            Box(modifier = Modifier.fillMaxSize().zIndex(UiLayer.SHEETS)) {
            val sheetDownloadQueue by downloadQueueManager.queueState.collectAsState()
            val sheetQueuePaused by downloadQueueManager.isQueuePaused.collectAsState()
            val discordRpcState by discordRpcManager.connectionState.collectAsState()
            val discordRpcStatusText by discordRpcManager.statusDetail.collectAsState()
            SettingsSheet(
                state = SettingsUiState(
                    settings = settings,
                    hlsCacheBytes = hlsCacheBytes,
                    hlsPinnedCount = hlsPinnedCount,
                    episodeDownloads = episodeDownloads,
                    downloadProgressFlow = hlsPrefetchEngine.downloadProgressFlow,
                    downloadQueue = sheetDownloadQueue,
                    isQueuePaused = sheetQueuePaused,
                    hlsHits = hlsHits,
                    hlsPrefetched = hlsPrefetched,
                    debugEntries = debugEntries,
                    statusMessage = statusMessage,
                    isBusy = isBusy,
                    installedExtensions = installedExtensions,
                    remoteExtensions = remoteExtensions,
                    extensionStatusText = extensionStatusText,
                    isCheckingExtensions = isCheckingExtensions,
                    installingExtensionPkg = installingExtensionPkg,
                    installingExtensionProgress = installingExtensionProgress,
                    discordRpcState = discordRpcState,
                    discordRpcStatusText = discordRpcStatusText,
                    queueDeferReason = queueDeferReasonState.value,
                    multiProfileSupported = multiProfileSupported,
                    isCheckingUpdate = isCheckingUpdate
                ),
                actions = SettingsActions(
                    onDismiss = { showSettings = false },
                    onSelectDomain = { raw ->
                        val updated = sitePrefs.saveDomain(raw)
                        if (updated != null) {
                            settings = updated
                            loadFreshWebView(SitePrefs.baseUrlFor(updated.activeDomain), updated)
                            statusMessage = "Switched site to ${SitePrefs.baseUrlFor(updated.activeDomain)}"
                        } else {
                            statusMessage = "Enter a valid domain like reanime.cz/home or reanime.wtf/home"
                        }
                    },
                    onRemoveCustomDomain = { domain ->
                        val updated = sitePrefs.removeCustomDomain(domain)
                        settings = updated
                        loadFreshWebView(SitePrefs.baseUrlFor(updated.activeDomain), updated)
                    },
                    onUpdateFlags = { adBlock, hlsPrefetch, _, devTools, floatingSnap ->
                        val updated = sitePrefs.updateFlags(
                            adBlockEnabled = adBlock,
                            hlsPrefetchEnabled = hlsPrefetch,
                            devToolsEnabled = devTools,
                            floatingSnapshotEnabled = floatingSnap
                        )
                        settings = updated
                        val needsReload = adBlock != null || hlsPrefetch != null
                        activeController?.updateSettings(updated, reloadPage = needsReload)
                        if (needsReload) {
                            statusMessage = "Saved & reloading page..."
                        }
                    },
                    onUpdateHlsSettings = { mode, secs, unit, limitMb, retentionDays ->
                        val updated = sitePrefs.updateHlsSettings(
                            preloadMode = mode,
                            manualSeconds = secs,
                            manualUnit = unit,
                            cacheLimitMb = limitMb,
                            retentionDays = retentionDays
                        )
                        settings = updated
                        activeController?.updateSettings(updated, reloadPage = false)
                        statusMessage = "Updated FastStream cache & preload settings."
                    },
                    onOpenBatterySettings = {
                        openBatteryOptimizationSettings()
                    },
                    onClearHlsCache = {
                        scope.launch {
                            withContext(Dispatchers.IO) { hlsPrefetchEngine.clearCache(includePinned = false) }
                            hlsCacheBytes = withContext(Dispatchers.IO) { hlsPrefetchEngine.getCacheSizeBytes() }
                            hlsPinnedCount = hlsPrefetchEngine.getPinnedEpisodeCount()
                            episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() }
                            statusMessage = if (hlsPinnedCount > 0) {
                                "Cleared unpinned cache ($hlsPinnedCount pinned kept)."
                            } else {
                                "Cleared HLS prefetch cache."
                            }
                        }
                    },
                    onPlayOfflineEpisode = { epItem ->
                        scope.launch {
                            val session = withContext(Dispatchers.IO) {
                                val media = hlsPrefetchEngine.getOfflinePlaybackMedia(epItem.episodeKey)
                                val subFile = hlsPrefetchEngine.getOfflineSubtitleFile(epItem.episodeKey)
                                val aMeta = hlsPrefetchEngine.loadOfflineAnimeMeta(epItem.slug, epItem)
                                val epDet = hlsPrefetchEngine.loadOfflineEpisodeDetails(epItem.episodeKey)
                                val sibs = hlsPrefetchEngine.getDownloadedEpisodesForSlug(epItem.slug)
                                ActiveOfflineSession(epItem, media?.legacyPlaylistFile, media, subFile, aMeta, epDet, sibs)
                            }
                            showSettings = false
                            activeOfflinePlay = session
                        }
                    },
                    onReorderQueue = { fromIdx, toIdx ->
                        downloadQueueManager.reorder(fromIdx, toIdx)
                    },
                    onReorderQueueKeys = { keys ->
                        downloadQueueManager.reorderByKeys(keys)
                    },
                    onWatchDownload = { watchUrl ->
                        if (watchUrl.startsWith("https://")) {
                            showSettings = false
                            webView?.loadUrl(watchUrl)
                        }
                    },
                    onCancelDownload = { epKey ->
                        val cancelledLeaseGen = downloadOwnershipRegistry.currentLease(epKey)?.generation
                        cancelResolverAndReleaseOwner(epKey)
                        downloadQueueManager.cancelEpisode(epKey)
                        hlsPrefetchEngine.cancelEpisodeDownload(epKey)
                        if (cancelledLeaseGen != null && cancelledLeaseGen > 0L) {
                            stopBackgroundEpisodeDownload(drainNext = false, expectedGeneration = cancelledLeaseGen)
                        } else if (bgDownloadWebView != null && bgDownloadGeneration == 0L) {
                            stopBackgroundEpisodeDownload(drainNext = false)
                        }
                        scope.launch { episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() } }
                        if (!downloadQueueManager.hasActiveOrQueued()) {
                            DownloadForegroundService.stop(applicationContext)
                        } else {
                            drainPersistentDownloadQueue()
                        }
                        statusMessage = "Cancelled episode download."
                    },
                    onPauseResumeQueue = {
                        if (downloadQueueManager.isQueuePaused.value) {
                            downloadQueueManager.resumeAll()
                            drainPersistentDownloadQueue()
                            statusMessage = "Resumed download queue."
                        } else {
                            downloadQueueManager.pauseAll()
                            cancelAllResolversAndReleaseOwners()
                            downloadQueueManager.queueState.value.forEach { q ->
                                hlsPrefetchEngine.pauseEpisodeDownload(q.episodeKey)
                            }
                            stopBackgroundEpisodeDownload(drainNext = false)
                            statusMessage = "Paused download queue."
                        }
                    },
                    onPauseEpisode = { epKey ->
                        val pausedLeaseGen = downloadOwnershipRegistry.currentLease(epKey)?.generation
                        cancelResolverAndReleaseOwner(epKey)
                        downloadQueueManager.pauseEpisode(epKey)
                        hlsPrefetchEngine.pauseEpisodeDownload(epKey, expectedGeneration = pausedLeaseGen)
                        if (pausedLeaseGen != null && pausedLeaseGen > 0L) {
                            stopBackgroundEpisodeDownload(drainNext = false, expectedGeneration = pausedLeaseGen)
                        } else if (bgDownloadWebView != null && bgDownloadGeneration == 0L) {
                            stopBackgroundEpisodeDownload(drainNext = false)
                        }
                        if (!downloadQueueManager.isQueuePaused.value) {
                            drainPersistentDownloadQueue()
                        }
                        statusMessage = "Paused episode download."
                    },
                    onResumeEpisode = { epKey ->
                        downloadQueueManager.resumeEpisode(epKey)
                        drainPersistentDownloadQueue()
                        statusMessage = "Resumed episode download."
                    },
                    onMoveQueueTop = { epKey ->
                        downloadQueueManager.moveToTop(epKey)
                        statusMessage = "Moved episode to top of queue."
                    },
                    onRetryEpisode = { epKey ->
                        hlsPrefetchEngine.prepareSmartRetry(epKey)
                        downloadQueueManager.retryFailed(epKey)
                        drainPersistentDownloadQueue()
                        statusMessage = "Smart-retrying episode download…"
                    },
                    onRetryAllFailed = {
                        downloadQueueManager.queueState.value
                            .filter { it.status == DownloadStatus.FAILED }
                            .forEach { hlsPrefetchEngine.prepareSmartRetry(it.episodeKey) }
                        downloadQueueManager.retryFailed(null)
                        drainPersistentDownloadQueue()
                        statusMessage = "Smart-retrying failed downloads…"
                    },
                    onClearQueue = {
                        cancelAllResolversAndReleaseOwners()
                        downloadQueueManager.queueState.value.forEach { q ->
                            hlsPrefetchEngine.cancelEpisodeDownload(q.episodeKey)
                        }
                        downloadQueueManager.clearQueue()
                        stopBackgroundEpisodeDownload(drainNext = false)
                        DownloadForegroundService.stop(applicationContext)
                        statusMessage = "Cleared download queue."
                    },
                    onExportDownload = { epKey ->
                        scope.launch {
                            statusMessage = "Exporting MKV to Movies/ReAnimeX…"
                            val res = withContext(Dispatchers.IO) {
                                hlsPrefetchEngine.exportEpisodeMkvToStorage(epKey)
                            }
                            statusMessage = res.fold(
                                onSuccess = { path -> "Exported to $path" },
                                onFailure = { err -> "Export failed: ${err.message}" }
                            )
                        }
                    },
                    onDeleteDownload = { epKey ->
                        cancelResolverAndReleaseOwner(epKey)
                        scope.launch {
                            withContext(Dispatchers.IO) { hlsPrefetchEngine.deleteEpisodeCache(epKey) }
                            hlsCacheBytes = withContext(Dispatchers.IO) { hlsPrefetchEngine.getCacheSizeBytes() }
                            hlsPinnedCount = hlsPrefetchEngine.getPinnedEpisodeCount()
                            episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() }
                            statusMessage = "Deleted downloaded episode."
                        }
                    },
                    onClearAllDownloads = {
                        cancelAllResolversAndReleaseOwners()
                        scope.launch {
                            withContext(Dispatchers.IO) { hlsPrefetchEngine.clearCache(includePinned = true) }
                            hlsCacheBytes = 0L
                            hlsPinnedCount = 0
                            episodeDownloads = emptyList()
                            statusMessage = "Cleared all downloads & cache."
                        }
                    },
                    onCopyDebugLogs = {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Re:anime X Logs", debugLogger.exportText()))
                        statusMessage = "Debug logs copied to clipboard."
                    },
                    onExportDebugLogFile = {
                        val f = debugLogger.writeExportBundleFile()
                        if (f != null) {
                            runCatching {
                                val uri = androidx.core.content.FileProvider.getUriForFile(
                                    this@MainActivity,
                                    "${packageName}.fileprovider",
                                    f
                                )
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "Re:anime X Debug Log")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                startActivity(Intent.createChooser(shareIntent, "Share Re:anime X Debug Log"))
                                statusMessage = "Exported ${f.name}"
                            }.onFailure {
                                statusMessage = "Log export failed: ${it.message}"
                            }
                        } else {
                            statusMessage = "Could not create debug log file."
                        }
                    },
                    onToggleFullDebugMode = { enabled ->
                        val updated = sitePrefs.updateFullDebugMode(enabled)
                        activeSettings = updated
                        settings = updated
                        debugLogger.fullDebugMode = enabled
                        debugLogger.log("APP", "Full Debug Mode ${if (enabled) "ENABLED" else "DISABLED"}")
                    },
                    onUpdatePipRightAction = { action ->
                        val updated = sitePrefs.updatePipRightAction(action)
                        settings = updated
                        activeSettings = updated
                        updatePipParamsSafely()
                    },
                    onUpdatePipButtons = { nextButtons ->
                        val updated = sitePrefs.savePipButtons(nextButtons)
                        settings = updated
                        activeSettings = updated
                        updatePipParamsSafely()
                    },
                    onToggleAutoPip = { enabled ->
                        val updated = sitePrefs.setAutoPipEnabled(enabled)
                        settings = updated
                        activeSettings = updated
                        updatePipParamsSafely()
                    },
                    onOpenDevToolsExporter = {
                        showSettings = false
                        showDevToolsDialog = true
                    },
                    onUpdateDownloadMethod = { method ->
                        val updated = sitePrefs.updateDownloadMethod(method)
                        settings = updated
                        activeSettings = updated
                        val jsSafeMethod = if (method == SitePrefs.DOWNLOAD_METHOD_EXTENSION) "extension" else "builtin"
                        webView?.evaluateJavascript("try{localStorage.setItem('reanimex_dl_method','$jsSafeMethod');}catch(_){}", null)
                        statusMessage = if (method == SitePrefs.DOWNLOAD_METHOD_EXTENSION) {
                            "Download method set to Download Helper."
                        } else {
                            "Download method set to Built-in (Default)."
                        }
                    },
                    onSaveExtensionRepoUrl = { repoUrl ->
                        val updated = sitePrefs.updateExtensionConfig(repoUrl = repoUrl)
                        settings = updated
                        activeSettings = updated
                    },
                    onSelectPreferredExtension = { pkg ->
                        val updated = sitePrefs.updateExtensionConfig(preferredPkg = pkg)
                        settings = updated
                        activeSettings = updated
                        statusMessage = "Selected preferred extension."
                    },
                    onRefreshInstalledExtensions = {
                        aniyomiExtensionManager.clearCaches()
                        val scanned = aniyomiExtensionManager.scanInstalledExtensions()
                        installedExtensionsState.value = scanned
                        extensionStatusText = "Found ${scanned.size} installed Aniyomi extension(s)."
                    },
                    onCheckExtensionUpdates = { repoUrl ->
                        scope.launch {
                            isCheckingExtensions = true
                            extensionStatusText = "Checking for Re:ANIME Download Helper..."
                            val res = AniyomiExtensionUpdater.fetchRepoIndex(repoUrl)
                            isCheckingExtensions = false
                            res.onSuccess { list ->
                                val reAnime = AniyomiExtensionUpdater.findReAnimeExtension(list)
                                remoteExtensions = listOfNotNull(reAnime)
                                val scanned = aniyomiExtensionManager.scanInstalledExtensions()
                                installedExtensionsState.value = scanned
                                val inst = scanned.firstOrNull {
                                    it.pkgName.contains("reanime", ignoreCase = true) ||
                                        it.name.contains("reanime", ignoreCase = true)
                                }
                                extensionStatusText = when {
                                    reAnime == null -> "Re:ANIME helper not found in Yuzono index."
                                    inst == null -> "Re:ANIME v${reAnime.version} ready to install."
                                    reAnime.code > inst.versionCode -> "Update available: v${inst.versionName} → v${reAnime.version}."
                                    else -> "Re:ANIME v${inst.versionName} is up to date."
                                }
                            }.onFailure { err ->
                                extensionStatusText = "Update check failed: ${err.message}"
                            }
                        }
                    },
                    onInstallExtension = { remote ->
                        scope.launch {
                            installingExtensionPkg = remote.pkg
                            installingExtensionProgress = 0.05f
                            extensionStatusText = "Installing ${remote.name} v${remote.version} into app sandbox..."
                            val dlRes = AniyomiExtensionUpdater.installExtensionToSandbox(
                                context = applicationContext,
                                remote = remote,
                                onProgress = { p -> installingExtensionProgress = p }
                            )
                            installingExtensionPkg = null
                            installingExtensionProgress = 0f
                            dlRes.onSuccess {
                                aniyomiExtensionManager.clearCaches()
                                val scanned = aniyomiExtensionManager.scanInstalledExtensions()
                                installedExtensionsState.value = scanned
                                val updated = sitePrefs.updateExtensionConfig(preferredPkg = remote.pkg)
                                settings = updated
                                activeSettings = updated
                                extensionStatusText = "Installed ${remote.name} v${remote.version} in sandbox."
                                statusMessage = "Download Helper ready (${remote.name} v${remote.version})."
                            }.onFailure { err ->
                                extensionStatusText = "Sandbox install failed: ${err.message}"
                            }
                        }
                    },
                    onUninstallExtension = { pkgName ->
                        val removed = aniyomiExtensionManager.uninstallSandboxedExtension(pkgName)
                        val scanned = aniyomiExtensionManager.scanInstalledExtensions()
                        installedExtensionsState.value = scanned
                        extensionStatusText = if (removed) {
                            "Removed Download Helper from sandbox."
                        } else {
                            "Could not remove extension."
                        }
                        if (scanned.isEmpty() && activeSettings.downloadMethod == SitePrefs.DOWNLOAD_METHOD_EXTENSION) {
                            val updated = sitePrefs.updateDownloadMethod(SitePrefs.DOWNLOAD_METHOD_BUILTIN)
                            settings = updated
                            activeSettings = updated
                            statusMessage = "Download Helper removed. Switched back to Built-in."
                        }
                    },
                    onOpenDiscordRpcSettings = { showDiscordRpcSettings = true },
                    onToggleLocalProxyFallback = { enabled ->
                        val updated = sitePrefs.updateLocalProxyFallback(enabled)
                        activeSettings = updated
                        settings = updated
                        hlsPrefetchEngine.setLocalProxyFallbackEnabled(updated.localProxyFallbackEnabled)
                    },
                    onToggleForceLocalProxyDebug = { enabled ->
                        val updated = sitePrefs.updateForceLocalProxyDebug(enabled)
                        activeSettings = updated
                        settings = updated
                        hlsPrefetchEngine.setForceLocalProxyDebug(updated.forceLocalProxyDebug)
                    },
                    onToggleBlurUi = { enabled ->
                        val updated = sitePrefs.updateFlags(blurUiEnabled = enabled)
                        settings = updated
                        activeSettings = updated
                        activeController?.pushBlurUiEnabled(enabled)
                        statusMessage = if (enabled) "Blur UI enabled." else "Blur UI disabled (95% black UI)."
                    },
                    onUpdateOfflineDefaults = { defAudio, defSubs ->
                        val updated = sitePrefs.updateOfflinePlaybackPrefs(defaultOfflineAudio = defAudio, defaultOfflineSubs = defSubs)
                        settings = updated
                        activeSettings = updated
                        statusMessage = "Updated offline player defaults."
                    },
                    onUpdateDownloadOptions = { quality, langPref, subsMode, wifiOnly, workerCount, allAudio, autoDelete, cacheExtras ->
                        val updated = sitePrefs.updateDownloadOptions(
                            quality = quality,
                            langPref = langPref,
                            subsMode = subsMode,
                            wifiOnly = wifiOnly,
                            workerCount = workerCount,
                            allAudio = allAudio,
                            autoDeleteWatched = autoDelete,
                            cacheExtras = cacheExtras
                        )
                        settings = updated
                        activeSettings = updated
                        hlsPrefetchEngine.setDownloadWorkerCount(updated.downloadWorkerCount)
                        hlsPrefetchEngine.downloadSubsMode = updated.downloadSubsMode
                        hlsPrefetchEngine.downloadAllAudio = updated.downloadAllAudio
                        hlsPrefetchEngine.downloadCacheExtras = updated.downloadCacheExtras
                        if (quality != null) {
                            hlsPrefetchEngine.preferredQuality = updated.downloadQuality
                            activeController?.updateSettings(updated)
                            val safeQ = updated.downloadQuality.replace("'", "")
                            webView?.evaluateJavascript(
                                "try{localStorage.setItem('reanimex_dl_quality','$safeQ');if(window.__REANIMEX_CONFIG__)window.__REANIMEX_CONFIG__.downloadQuality='$safeQ';}catch(e){}",
                                null
                            )
                        }
                        if (wifiOnly != null) {
                            if (wifiOnly && !isOnWifiNetwork() && downloadQueueManager.hasActiveOrQueued()) {
                                deferredByWifi = true
                                queueDeferReasonState.value = "Paused · Waiting for Wi-Fi"
                                downloadQueueManager.queueState.value.forEach { q ->
                                    hlsPrefetchEngine.pauseEpisodeDownload(q.episodeKey)
                                }
                                stopBackgroundEpisodeDownload(drainNext = false)
                            } else if (!wifiOnly) {
                                deferredByWifi = false
                                queueDeferReasonState.value = null
                                drainPersistentDownloadQueue()
                            }
                        }
                        statusMessage = "Updated download options."
                    },
                    onUpdateAppLock = { enabled, timeoutMin, hideRecents, pin, recentsMode, authType, biometricEnabled ->
                        val updated = sitePrefs.updateAppLock(
                            enabled = enabled,
                            timeoutMin = timeoutMin,
                            hideRecents = hideRecents,
                            pin = pin,
                            recentsMode = recentsMode,
                            authType = authType,
                            biometricEnabled = biometricEnabled
                        )
                        settings = updated
                        activeSettings = updated
                        applyFlagSecure(updated.appLockRecentsMode == SitePrefs.RECENTS_BLACK)
                        statusMessage = when {
                            enabled == true -> "App Lock enabled."
                            enabled == false -> "App Lock disabled."
                            recentsMode != null -> "Recents privacy: ${recentsMode.replaceFirstChar { it.uppercase() }}"
                            else -> "Saved App Lock settings."
                        }
                    },
                    onShowCurrentChangelog = {
                        currentChangelogText = runCatching {
                            assets.open("RELEASE_NOTES.md").bufferedReader().use { it.readText() }
                        }.getOrDefault("## Re:anime X v${BuildConfig.VERSION_NAME}\n- Release notes bundled in APK.")
                        showCurrentChangelog = true
                    },
                    onClearDebugLogs = {
                        debugLogger.clear()
                        debugEntries = emptyList()
                        hlsHits = 0
                        hlsPrefetched = 0
                        statusMessage = "Debug logs cleared."
                    },
                    onRefreshDebugLogs = {
                        debugEntries = debugLogger.getEntries()
                        hlsHits = debugLogger.hlsHits.get()
                        hlsPrefetched = debugLogger.hlsPrefetched.get()
                    },
                    onReloadPage = {
                        webView?.reload()
                        showSettings = false
                    },
                    onSelectAccount = { accId ->
                        if (accId != settings.activeAccountId) {
                            val updated = sitePrefs.selectAccount(accId)
                            settings = updated
                            loadFreshWebView(SitePrefs.baseUrlFor(updated.activeDomain), updated)
                            val name = updated.accounts.find { it.id == accId }?.name ?: accId
                            statusMessage = "Switched to account: $name"
                            showSettings = false
                        }
                    },
                    onAddAccount = { name ->
                        val updated = sitePrefs.addAccount(name)
                        if (updated != null) {
                            settings = updated
                            loadFreshWebView(SitePrefs.baseUrlFor(updated.activeDomain), updated)
                            statusMessage = "Created & switched to account: ${name.trim()}"
                            showSettings = false
                        } else {
                            statusMessage = "Enter a valid account name."
                        }
                    },
                    onRenameAccount = { accId, newName ->
                        val updated = sitePrefs.renameAccount(accId, newName)
                        if (updated != null) {
                            settings = updated
                            activeSettings = updated
                            statusMessage = "Renamed account to ${newName.trim()}."
                        } else {
                            statusMessage = "Enter a valid account name."
                        }
                    },
                    onDeleteAccount = { accId ->
                        val wasActive = settings.activeAccountId == accId
                        val updated = sitePrefs.deleteAccount(accId)
                        settings = updated
                        if (wasActive) {
                            loadFreshWebView(SitePrefs.baseUrlFor(updated.activeDomain), updated)
                        }
                        if (multiProfileSupported) {
                            runCatching { ProfileStore.getInstance().deleteProfile(accId) }
                        }
                        statusMessage = "Deleted account profile."
                    },
                    onUpdateChannel = { channel ->
                        val updated = sitePrefs.updateUpdateChannel(channel)
                        settings = updated
                        activeSettings = updated
                        statusMessage = if (updated.updateChannel == SitePrefs.UPDATE_CHANNEL_BETA) {
                            "Update channel set to Beta. Tap Check to look for beta builds."
                        } else {
                            "Update channel set to Stable."
                        }
                    },
                    onSaveGithubToken = { token ->
                        settings = sitePrefs.saveGithubToken(token)
                        statusMessage = if (settings.githubUpdateToken.isNotBlank()) "Saved GitHub update token locally." else "Cleared GitHub update token."
                    },
                    onCheckUpdates = {
                        if (!isCheckingUpdate) {
                            isCheckingUpdate = true
                            statusMessage = "Checking GitHub Releases..."
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    AppUpdater.checkLatestRelease(
                                        settings.githubUpdateToken,
                                        includePreReleases = BuildConfig.IS_NIGHTLY || settings.updateChannel == SitePrefs.UPDATE_CHANNEL_BETA
                                    )
                                }
                                isCheckingUpdate = false
                                sitePrefs.markUpdateChecked()
                                res.onSuccess { rel ->
                                    if (rel.isNewer) {
                                        availableUpdate = rel
                                        statusMessage = "Update ${rel.tagName} available!"
                                    } else {
                                        statusMessage = "You're up to date (v${BuildConfig.VERSION_NAME})."
                                    }
                                }.onFailure { err ->
                                    statusMessage = err.message ?: "Update check failed."
                                }
                            }
                        }
                    },
                    onGoHome = {
                        loadFreshWebView(SitePrefs.baseUrlFor(settings.activeDomain), settings)
                        showSettings = false
                    }
                )
            )
            }
            }
        }


        if (showOfflinePopup && !activeUrlState.value.startsWith(ReAnimeWebController.OFFLINE_DOWNLOADS_URL)) {
            CompositionLocalProvider(
                LocalBlurUiEnabled provides blurUiActive,
                LocalSheetBackdropBitmap provides sheetBackdropBitmap
            ) {
            ReConfirmDialog(
                title = "You're Offline",
                message = "No internet connection detected. This popup will dismiss automatically when internet returns, or you can open your Downloads now.",
                confirmText = "Open Downloads",
                cancelText = "Stay Here",
                destructive = false,
                icon = Icons.Outlined.WifiOff,
                onConfirm = {
                    scope.launch { episodeDownloads = withContext(Dispatchers.IO) { hlsPrefetchEngine.getEpisodeDownloads() } }
                    showOfflinePopup = false
                    webView?.loadUrl(ReAnimeWebController.OFFLINE_DOWNLOADS_URL)
                    pushDownloadsJsonAsync(force = true)
                },
                onDismiss = { showOfflinePopup = false }
            )
            }
        }

        val activeQualityPrompt = pendingQualityPromptState.value
        if (activeQualityPrompt != null) {
            val hasMoreQueued = downloadQueueManager.queueState.value.count { it.status == DownloadStatus.QUEUED } > 0
            val navBarBottomDp = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
            CompositionLocalProvider(
                LocalBlurUiEnabled provides blurUiActive,
                LocalSheetBackdropBitmap provides sheetBackdropBitmap
            ) {
                QualityUnavailableSheet(
                    episodeKey = activeQualityPrompt.episodeKey,
                    title = activeQualityPrompt.title,
                    ep = activeQualityPrompt.ep,
                    requestedQuality = activeQualityPrompt.requestedQuality,
                    options = activeQualityPrompt.options,
                    hasMoreQueued = hasMoreQueued,
                    bottomInsetDp = navBarBottomDp,
                    onSelect = { opt, applyToBatch ->
                        if (applyToBatch) {
                            autoAcceptFallbackUntilMs = System.currentTimeMillis() + 10 * 60_000L
                        }
                        activeQualityPrompt.decision.complete(opt)
                        pendingQualityPromptState.value = null
                    },
                    onDismiss = {
                        activeQualityPrompt.decision.complete(null)
                        pendingQualityPromptState.value = null
                    }
                )
            }
        }

        // ── Animated Re:anime X Splash Screen ──────────────────────────────────
        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(animationSpec = tween(260))
        ) {
            val scaleAnim = remember { Animatable(0.78f) }
            LaunchedEffect(Unit) {
                scaleAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBg),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .graphicsLayer {
                                scaleX = scaleAnim.value
                                scaleY = scaleAnim.value
                            }
                            .clip(CircleShape)
                            .background(ObsidianSurface)
                            .border(1.5.dp, LimeAccent.copy(alpha = 0.6f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = "Re:anime X",
                            modifier = Modifier.size(84.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Re:anime X",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                }
            }
        }

        val upd = availableUpdate
        if (upd != null) {
            ReleaseNotesFullScreenSheet(
                title = if (upd.isPreRelease) "Beta Update Available" else "Update Available",
                versionBadge = "v${BuildConfig.VERSION_NAME} → ${upd.tagName}",
                markdown = upd.releaseNotes,
                primaryButtonLabel = if (isDownloadingUpdate) "Downloading..." else "Download & Install",
                isUpdateSheet = true,
                isDownloading = isDownloadingUpdate,
                downloadProgress = updateDownloadProgress,
                downloadingLabel = "Downloading ${upd.apkName}... ${(updateDownloadProgress * 100).toInt()}%",
                onPrimaryAction = {
                    if (!isDownloadingUpdate) {
                        isDownloadingUpdate = true
                        updateDownloadProgress = 0f
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                AppUpdater.downloadApk(applicationContext, upd, settings.githubUpdateToken) { p ->
                                    mainHandler.post { updateDownloadProgress = p }
                                }
                            }
                            isDownloadingUpdate = false
                            res.onSuccess { file ->
                                val launched = AppUpdater.launchApkInstaller(this@MainActivity, file)
                                if (!launched) {
                                    statusMessage = "Allow 'Install unknown apps' for Re:anime X, then tap Download & Install again."
                                } else {
                                    availableUpdate = null
                                }
                            }.onFailure { err ->
                                statusMessage = "Download failed: ${err.message}"
                            }
                        }
                    }
                },
                onDismiss = { if (!isDownloadingUpdate) availableUpdate = null }
            )
        }
    }

    @Composable
    private fun ReleaseNotesFullScreenSheet(
        title: String,
        versionBadge: String,
        markdown: String,
        primaryButtonLabel: String,
        isUpdateSheet: Boolean,
        isDownloading: Boolean,
        downloadProgress: Float,
        downloadingLabel: String?,
        onPrimaryAction: () -> Unit,
        onDismiss: () -> Unit
    ) {
        BackHandler(enabled = !isDownloading) { onDismiss() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1200f)
                .background(Color(0xFF07080B))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color(0xFF0E1015))
                                .border(1.dp, LimeAccent.copy(alpha = 0.35f), RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                contentDescription = "Re:anime X",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = title,
                                color = TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(LimeAccent.copy(alpha = 0.14f))
                                        .border(1.dp, LimeAccent.copy(alpha = 0.32f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = versionBadge,
                                        color = LimeAccent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        if (!isDownloading) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianCard)
                                    .border(1.dp, ObsidianBorder, CircleShape)
                                    .clickable(onClick = onDismiss),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Close",
                                    tint = TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    ReDivider()

                    // Spacious scrollable changelog body
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MarkdownReleaseNotes(markdown)
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Sticky bottom action bar
                    ReDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0A0B0F))
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isDownloading) {
                            LinearProgressIndicator(
                                progress = { downloadProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = LimeAccent,
                                trackColor = Color(0xFF1E222E)
                            )
                            downloadingLabel?.let {
                                Text(
                                    text = it,
                                    fontSize = 12.sp,
                                    color = TextMuted
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isUpdateSheet && !isDownloading) {
                                TextButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.weight(0.42f).height(46.dp)
                                ) {
                                    Text("Later", color = TextMuted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                }
                            }
                            Button(
                                enabled = !isDownloading,
                                onClick = onPrimaryAction,
                                modifier = Modifier
                                    .weight(if (isUpdateSheet && !isDownloading) 0.58f else 1f)
                                    .height(46.dp),
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LimeAccent,
                                    contentColor = Color(0xFF080A04)
                                )
                            ) {
                                Icon(
                                    imageVector = if (isUpdateSheet) Icons.Outlined.SystemUpdate else Icons.Outlined.NewReleases,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = primaryButtonLabel,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
        }
    }

    @Composable
    private fun MarkdownReleaseNotes(markdown: String) {
        val lines = markdown.replace("\r\n", "\n").lines()
        var firstHeadingSeen = false
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEach
            when {
                line.startsWith("## ") -> {
                    if (firstHeadingSeen) {
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    firstHeadingSeen = true
                    Text(
                        text = line.removePrefix("## ").trim(),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        color = TextPrimary,
                        letterSpacing = 0.2.sp
                    )
                }
                line.startsWith("### ") -> {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(15.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(LimeAccent)
                        )
                        Text(
                            text = line.removePrefix("### ").trim(),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = LimeAccent
                        )
                    }
                }
                line.startsWith("- ") || line.startsWith("* ") -> {
                    val body = line.drop(2).trim()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            color = LimeAccent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = parseInlineMarkdown(body),
                            fontSize = 13.5.sp,
                            lineHeight = 21.sp,
                            color = Color(0xFFDCE0E8),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                else -> {
                    Text(
                        text = parseInlineMarkdown(line),
                        fontSize = 13.5.sp,
                        lineHeight = 21.sp,
                        color = Color(0xFFDCE0E8)
                    )
                }
            }
        }
    }

    private fun parseInlineMarkdown(input: String) = buildAnnotatedString {
        var i = 0
        while (i < input.length) {
            if (input.startsWith("**", i)) {
                val end = input.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color(0xFFF3F4F6))) {
                        append(input.substring(i + 2, end))
                    }
                    i = end + 2
                    continue
                }
            }
            if (input[i] == '`') {
                val end = input.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF38BDF8),
                            background = Color(0xFF171A24),
                            fontSize = 11.sp
                        )
                    ) {
                        append(" ${input.substring(i + 1, end)} ")
                    }
                    i = end + 1
                    continue
                }
            }
            append(input[i])
            i++
        }
    }

    @Composable
    private fun TopLoadProgressBar(
        progressState: androidx.compose.runtime.State<Int>,
        modifier: Modifier = Modifier
    ) {
        val p = progressState.value
        if (p in 1..99) {
            LinearProgressIndicator(
                progress = { p / 100f },
                modifier = modifier,
                color = LimeAccent,
                trackColor = ObsidianBg
            )
        }
    }

    private fun enterFullscreenVideo(view: View, callback: WebChromeClient.CustomViewCallback) {
        val container = fullscreenContainer
        if (fullscreenView != null || container == null) {
            callback.onCustomViewHidden()
            return
        }
        fullscreenView = view
        fullscreenCallback = callback
        container.apply {
            removeAllViews()
            addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            visibility = View.VISIBLE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun exitFullscreenVideo() {
        fullscreenContainer?.apply {
            removeAllViews()
            visibility = View.GONE
        }
        fullscreenCallback?.onCustomViewHidden()
        fullscreenView = null
        fullscreenCallback = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        runCatching {
            val lp = window.attributes
            if (lp != null && lp.screenBrightness >= 0f) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
    }

    private fun resolveDisplayName(uri: android.net.Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun detachAndDestroyAllWebViews() {
        destroyCurrentWebView()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val liveUrl = activeUrlState.value.ifBlank { webView?.url.orEmpty() }
        val canAutoPip = activeSettings.autoPipEnabled &&
            pipPlaying &&
            !isAppLockedState.value &&
            (liveUrl.contains("/watch/") || ActiveMpvPipBridge.onTogglePlay != null)
        if ((isFullscreenState.value || canAutoPip) && !isInPipModeState.value) {
            enterTruePip()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState.value = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            webView?.onResume()
            webView?.resumeTimers()
        }
        activeController?.dispatchPipCommand("REANIMEX_PIP_MODE", isInPictureInPictureMode)
        if (isInPictureInPictureMode) {
            mainHandler.postDelayed({
                if (isInPipModeState.value) {
                    webView?.onResume()
                    webView?.resumeTimers()
                    activeController?.dispatchPipCommand("REANIMEX_PIP_MODE", true)
                }
            }, 140L)
        } else {
            updatePipParamsSafely()
            mainHandler.postDelayed({
                if (!isInPictureInPictureMode && !isInPipModeState.value && !isDestroyed) {
                    rearmAutoPipSafely()
                }
            }, 350L)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            appBackgroundedAtMs = System.currentTimeMillis()
            if (::discordRpcManager.isInitialized) {
                discordRpcManager.onAppBackgrounded(keepAliveForPip = isInPipModeState.value)
            }
            if (!isInPictureInPictureMode && !isInPipModeState.value) {
                webView?.onPause()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        val liveUrl = activeUrlState.value.ifBlank { webView?.url.orEmpty() }
        val pipArmed = isFullscreenState.value || (
            activeSettings.autoPipEnabled &&
            pipPlaying &&
            !isAppLockedState.value &&
            (liveUrl.contains("/watch/") || ActiveMpvPipBridge.onTogglePlay != null)
        )
        if (!isInPictureInPictureMode && !isInPipModeState.value && !pipArmed) {
            if (activeSettings.appLockRecentsMode == SitePrefs.RECENTS_BLACK) {
                setRecentsPrivacyCoverVisible(true)
            }
            webView?.onPause()
        }
    }

    override fun onResume() {
        super.onResume()
        setRecentsPrivacyCoverVisible(false)
        val wv = webView
        if (wv != null) {
            wv.onResume()
            wv.resumeTimers()
            wv.requestFocus()
            val jsSafeMethod = if (activeSettings.downloadMethod == SitePrefs.DOWNLOAD_METHOD_EXTENSION) "extension" else "builtin"
            val clearPipJs = if (!isInPipModeState.value) {
                "document.documentElement.classList.remove('reanimex-page-pip');" +
                "document.body&&document.body.classList.remove('reanimex-page-pip');" +
                "document.querySelectorAll('.reanimex-pip-ancestor').forEach(function(e){e.classList.remove('reanimex-pip-ancestor');});" +
                "document.querySelectorAll('.reanimex-pip-target').forEach(function(e){e.classList.remove('reanimex-pip-target');});"
            } else ""
            wv.evaluateJavascript(
                "try{localStorage.setItem('reanimex_dl_method','$jsSafeMethod');$clearPipJs}catch(_){}",
                null
            )
            if (!isInPipModeState.value) {
                activeController?.dispatchPipCommand("REANIMEX_PIP_MODE", false)
                rearmAutoPipSafely()
            }
        }
        if (::aniyomiExtensionManager.isInitialized && extensionScanInFlight.compareAndSet(false, true)) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val scanned = runCatching { aniyomiExtensionManager.scanInstalledExtensions() }.getOrNull()
                    if (scanned != null) {
                        mainHandler.post { installedExtensionsState.value = scanned }
                    }
                } finally {
                    extensionScanInFlight.set(false)
                }
            }
        }
        if (::discordRpcManager.isInitialized) {
            discordRpcManager.onAppForegrounded()
        }
        if (activeSettings.appLockEnabled && appBackgroundedAtMs > 0L && !isInPipModeState.value) {
            val elapsedMs = System.currentTimeMillis() - appBackgroundedAtMs
            val thresholdMs = activeSettings.appLockTimeoutMin * 60_000L
            if (elapsedMs >= thresholdMs) {
                isAppLockedState.value = true
                val shouldPromptBio = activeSettings.appLockAuthType == SitePrefs.APPLOCK_AUTH_BIOMETRIC ||
                    activeSettings.appLockBiometricEnabled ||
                    activeSettings.appLockPin.isBlank()
                if (shouldPromptBio) {
                    mainHandler.postDelayed({ if (isAppLockedState.value) triggerBiometricUnlock() }, 200L)
                }
            }
            appBackgroundedAtMs = 0L
        }
    }

    override fun onDestroy() {
        runCatching {
            wifiNetworkCallback?.let { cb ->
                (getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.unregisterNetworkCallback(cb)
            }
            wifiNetworkCallback = null
        }
        runCatching { unregisterReceiver(pipActionReceiver) }
        stopBackgroundEpisodeDownload()
        mainHandler.removeCallbacksAndMessages(null)
        if (!isChangingConfigurations) {
            hlsPrefetchEngine.shutdown()
            cancelAllResolversAndReleaseOwners()
            extensionResolverScope.cancel()
            if (::aniyomiExtensionManager.isInitialized) aniyomiExtensionManager.shutdown()
            if (::discordRpcManager.isInitialized) discordRpcManager.shutdown()
        }
        detachAndDestroyAllWebViews()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_PIP_SEEK_BACK = "com.obitoabyss.reanimex.PIP_SEEK_BACK"
        private const val ACTION_PIP_TOGGLE_PLAY = "com.obitoabyss.reanimex.PIP_TOGGLE_PLAY"
        private const val ACTION_PIP_SEEK_FWD = "com.obitoabyss.reanimex.PIP_SEEK_FWD"
        private const val ACTION_PIP_TOGGLE_SUBS = "com.obitoabyss.reanimex.PIP_TOGGLE_SUBS"
        private const val ACTION_PIP_TOGGLE_MUTE = "com.obitoabyss.reanimex.PIP_TOGGLE_MUTE"
        private const val ACTION_PIP_SKIP85 = "com.obitoabyss.reanimex.PIP_SKIP_85"
    }
}
