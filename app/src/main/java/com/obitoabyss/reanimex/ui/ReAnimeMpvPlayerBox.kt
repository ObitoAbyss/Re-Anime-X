package com.obitoabyss.reanimex.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.foundation.Image
import androidx.compose.runtime.key
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.zIndex
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import android.provider.Settings
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Audiotrack
import org.json.JSONArray
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.obitoabyss.reanimex.ui.theme.LimeAccent
import com.obitoabyss.reanimex.ui.theme.TextMuted
import com.obitoabyss.reanimex.ui.theme.TextPrimary
import com.obitoabyss.reanimex.web.EpisodeDownloadMeta
import com.obitoabyss.reanimex.web.MpvLoadSessionTracker
import com.obitoabyss.reanimex.web.OfflineEpisodeDetails
import com.obitoabyss.reanimex.web.OfflinePlaybackMedia
import com.obitoabyss.reanimex.web.OfflineSubtitleTrack
import dev.jdtech.mpv.MPVLib
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

private const val MPV_FMT_FLAG = 3
private const val MPV_FMT_INT64 = 4
private const val MPV_FMT_DOUBLE = 5
private const val MPV_EVT_START_FILE = 6
private const val MPV_EVT_FILE_LOADED = 8

/**
 * Dedicated single-thread executor for all native `MPVLib` calls so Android's Main UI thread
 * NEVER blocks or deadlocks on rapid button taps, drags, or seeks.
 */
private val mpvCommandExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "ReAnimeX-MPV").apply { isDaemon = true }
}

private val mpvInstanceSeq = java.util.concurrent.atomic.AtomicLong(0L)
private val activeMpvInstanceGen = java.util.concurrent.atomic.AtomicLong(0L)

private val mpvMainHandler = Handler(Looper.getMainLooper())

private fun runMpvAsync(block: () -> Unit) {
    mpvCommandExecutor.execute { runCatching(block) }
}

/**
 * Shared singleton command bridge so Android Picture-in-Picture broadcast actions
 * can control the active `ReAnimeMpvPlayerBox` instance cleanly.
 */
data class MkvEmbeddedTrack(
    val id: Int,
    val label: String,
    val lang: String = "",
    val isSelected: Boolean = false
)

object ActiveMpvPipBridge {
    @Volatile var onTogglePlay: (() -> Unit)? = null
    @Volatile var onSeekDeltaSec: ((Double) -> Unit)? = null
    @Volatile var onToggleSubs: (() -> Unit)? = null
    @Volatile var onToggleMute: (() -> Unit)? = null

    fun dispatch(action: String): Boolean {
        return when (action) {
            "TOGGLE_PLAY" -> { onTogglePlay?.invoke(); onTogglePlay != null }
            "SEEK_BACK" -> { onSeekDeltaSec?.invoke(-10.0); onSeekDeltaSec != null }
            "SEEK_FWD" -> { onSeekDeltaSec?.invoke(10.0); onSeekDeltaSec != null }
            "SKIP_85" -> { onSeekDeltaSec?.invoke(85.0); onSeekDeltaSec != null }
            "TOGGLE_SUBS" -> { onToggleSubs?.invoke(); onToggleSubs != null }
            "TOGGLE_MUTE" -> { onToggleMute?.invoke(); onToggleMute != null }
            else -> false
        }
    }
}

/**
 * Prepares a lightweight fontconfig config with a writable cache dir so `libass` maps any `.ass`
 * font name (Arial, Trebuchet MS, Open Sans, etc.) cleanly onto Android's system Roboto/Noto fonts
 * without scanning `/system/fonts` on every launch or dropping glyphs under `sub-font-provider=none`.
 */
private fun prepareMpvFontsConfig(context: Context): File {
    val dir = File(context.filesDir, "mpv_fonts").apply { mkdirs() }
    val cacheDir = File(dir, "fc_cache").apply { mkdirs() }
    val versionMarker = File(dir, ".fonts_v4140_static")

    // Purge any stale Android 12+ Variable Font (-VF.ttf) copies from earlier builds that break libass
    if (!versionMarker.exists()) {
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.endsWith(".ttf", ignoreCase = true) || f.name.endsWith(".ttc", ignoreCase = true) || f.name.endsWith(".otf", ignoreCase = true))) {
                    f.delete()
                }
            }
            cacheDir.listFiles()?.forEach { it.delete() }
        }
    }

    // 1. Copy verified static Roboto-Regular (never -VF.ttf!)
    val destRoboto = File(dir, "Roboto-Regular.ttf")
    if (!destRoboto.exists() || destRoboto.length() < 10_000L) {
        val src = listOf(
            "/system/fonts/Roboto-Regular.ttf",
            "/system/fonts/RobotoStatic-Regular.ttf",
            "/system/fonts/DroidSans.ttf"
        ).map(::File).firstOrNull { it.exists() && it.isFile && !it.name.contains("-VF", ignoreCase = true) && it.length() > 10_000L }
        if (src != null) runCatching { src.copyTo(destRoboto, overwrite = true) }
    }

    val destRobotoBold = File(dir, "Roboto-Bold.ttf")
    if (!destRobotoBold.exists() || destRobotoBold.length() < 10_000L) {
        val srcB = listOf("/system/fonts/Roboto-Bold.ttf", "/system/fonts/RobotoStatic-Bold.ttf")
            .map(::File).firstOrNull { it.exists() && it.isFile && !it.name.contains("-VF", ignoreCase = true) && it.length() > 10_000L }
        if (srcB != null) runCatching { srcB.copyTo(destRobotoBold, overwrite = true) }
    }

    // 2. Extract bundled static DejaVuSans + DejaVuSans-Bold (full Latin + Arabic + Hebrew + Cyrillic + Greek glyph coverage)
    for (assetFont in listOf("DejaVuSans.ttf", "DejaVuSans-Bold.ttf")) {
        val destF = File(dir, assetFont)
        if (!destF.exists() || destF.length() < 100_000L) {
            runCatching {
                context.assets.open("fonts/$assetFont").use { inp ->
                    destF.outputStream().use { out -> inp.copyTo(out) }
                }
            }
        }
    }

    // 3. Optional static CJK fallback if present (non-VF, <= 24 MB)
    val destCjk = File(dir, "DroidSansFallback.ttf")
    if (!destCjk.exists()) {
        val cjkSrc = File("/system/fonts/DroidSansFallback.ttf")
        if (cjkSrc.exists() && cjkSrc.isFile && cjkSrc.length() in 100_000L..(24L * 1024L * 1024L)) {
            runCatching { cjkSrc.copyTo(destCjk, overwrite = true) }
        }
    }

    val hasRobotoBold = destRobotoBold.exists() && destRobotoBold.length() >= 10_000L
    val primaryFamily = if (hasRobotoBold) "Roboto" else "DejaVu Sans"
    val secondaryFamily = if (hasRobotoBold) "DejaVu Sans" else "Roboto"
    val conf = File(dir, "fonts.conf")
    val xml = """<?xml version="1.0"?>
<!DOCTYPE fontconfig SYSTEM "fonts.dtd">
<fontconfig>
  <dir>${dir.absolutePath}</dir>
  <cachedir>${cacheDir.absolutePath}</cachedir>
  <alias>
    <family>sans-serif</family>
    <prefer>
      <family>$primaryFamily</family>
      <family>$secondaryFamily</family>
      <family>Droid Sans Fallback</family>
    </prefer>
  </alias>
  <match target="pattern">
    <edit name="family" mode="append_last"><string>$primaryFamily</string></edit>
    <edit name="family" mode="append_last"><string>$secondaryFamily</string></edit>
    <edit name="family" mode="append_last"><string>Droid Sans Fallback</string></edit>
  </match>
</fontconfig>
"""
    val shouldWriteConf = !conf.exists() || !versionMarker.exists() || runCatching { conf.readText(Charsets.UTF_8) != xml }.getOrDefault(true)
    if (shouldWriteConf) {
        runCatching { conf.writeText(xml, Charsets.UTF_8) }
    }
    runCatching { Os.setenv("FONTCONFIG_FILE", conf.absolutePath, true) }
    runCatching { if (!versionMarker.exists()) versionMarker.writeText("ok") }
    return dir
}

/**
 * Unified `libmpv` + `libass` Player Box used by BOTH:
 * 1. Full Offline Watch Page (`OfflinePlayerScreen`)
 * 2. Online Watch Page "0 Data" Embedded Slot (`MainActivity`)
 */
@Composable
fun ReAnimeMpvPlayerBox(
    episode: EpisodeDownloadMeta,
    playbackMedia: OfflinePlaybackMedia?,
    subtitleFile: File? = null,
    episodeDetails: OfflineEpisodeDetails,
    offlinePlayerLayoutJson: String = "",
    onSaveOfflinePlayerLayout: (String) -> Unit = {},
    onSaveResumePos: (String, Long) -> Unit = { _, _ -> },
    onSyncWatchProgress: ((Double, Double) -> Unit)? = null,
    autoDeleteWatched: Boolean = false,
    onAutoDeleteWatched: ((String) -> Unit)? = null,
    onLandscapeChanged: (Boolean) -> Unit = {},
    isInPipMode: Boolean = false,
    onRequestPip: () -> Unit = {},
    onPipStateChanged: ((Boolean, Boolean, Boolean) -> Unit)? = null,
    autoPipEnabled: Boolean = false,
    onToggleAutoPip: (Boolean) -> Unit = {},
    onVideoBoundsChanged: ((android.graphics.Rect) -> Unit)? = null,
    onRpcPlaybackUpdate: ((Boolean, Double, Double) -> Unit)? = null,
    onRpcClosed: (() -> Unit)? = null,
    autoPlay: Boolean = true,
    autoNext: Boolean = true,
    autoSkipIntroOutro: Boolean = false,
    defaultOfflineAudio: String = com.obitoabyss.reanimex.data.SitePrefs.OFFLINE_AUDIO_FILE,
    defaultOfflineSubs: String = com.obitoabyss.reanimex.data.SitePrefs.OFFLINE_SUBS_AUTO,
    swipeHudStyle: String = com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_VERTICAL,
    onSetSwipeHudStyle: (String) -> Unit = {},
    onEpisodeCompleted: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val uiScope = rememberCoroutineScope()

    var isPlaying by remember { mutableStateOf(autoPlay) }
    var isMuted by remember { mutableStateOf(false) }
    var currentPosSec by remember { mutableDoubleStateOf(0.0) }
    val livePosSecRef = remember { java.util.concurrent.atomic.AtomicReference(0.0) }
    var durationSec by remember { mutableDoubleStateOf(0.0) }
    var showHud by remember { mutableStateOf(true) }
    val latestShowHud by rememberUpdatedState(showHud)
    val latestDefaultOfflineAudio by rememberUpdatedState(defaultOfflineAudio)
    val latestDefaultOfflineSubs by rememberUpdatedState(defaultOfflineSubs)
    val defaultPrefsAppliedPathRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
    var inIntroLive by remember(episode.episodeKey) { mutableStateOf(false) }
    var inOutroLive by remember(episode.episodeKey) { mutableStateOf(false) }

    LaunchedEffect(showHud) {
        if (showHud) currentPosSec = livePosSecRef.get()
    }
    var isLocked by remember { mutableStateOf(false) }
    var playerTopWindowPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(episode.episodeKey, isPlaying, durationSec > 0.0) {
        onRpcPlaybackUpdate?.invoke(isPlaying, livePosSecRef.get(), durationSec)
    }
    var showUnlockPill by remember { mutableStateOf(false) }
    var isLandscape by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showControlsDialog by remember { mutableStateOf(false) }
    var showSubDialog by remember { mutableStateOf(false) }

    var controlLayout by remember(offlinePlayerLayoutJson, autoPipEnabled) {
        mutableStateOf(
            parseOfflineControls(offlinePlayerLayoutJson).map {
                if (it.id == "autoPip") it.copy(enabled = autoPipEnabled) else it
            }
        )
    }
    val updateLayout: (List<OfflineControlItem>) -> Unit = { next ->
        controlLayout = next
        onSaveOfflinePlayerLayout(serializeOfflineControls(next))
    }

    val availableSubs = remember(episodeDetails.subtitles, subtitleFile) {
        if (episodeDetails.subtitles.isNotEmpty()) episodeDetails.subtitles
        else if (subtitleFile != null && subtitleFile.exists() && subtitleFile.length() > 12L) {
            listOf(OfflineSubtitleTrack("English", subtitleFile))
        } else emptyList()
    }
    // Stable state holders (NOT keyed on episodeKey) so DisposableEffect(Unit)'s MPV observer never writes to orphaned state!
    var mkvAudioTracks by remember { mutableStateOf<List<MkvEmbeddedTrack>>(emptyList()) }
    var selectedMkvAudioId by remember { mutableIntStateOf(-1) }
    var mkvSubTracks by remember { mutableStateOf<List<MkvEmbeddedTrack>>(emptyList()) }
    var selectedMkvSubId by remember { mutableIntStateOf(-1) }
    var autoDeleteTriggered by remember { mutableStateOf(false) }
    var eofTriggered by remember { mutableStateOf(false) }
    val loadSessionTracker = remember { MpvLoadSessionTracker() }

    var selectedSubIdx by remember(episode.episodeKey, availableSubs.size) {
        mutableIntStateOf(pickDefaultSubIndex(availableSubs))
    }

    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    var speedIndex by remember { mutableIntStateOf(2) } // 1.0x
    val subSizes = listOf(0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
    var subSizeIndex by remember { mutableIntStateOf(1) } // 100%
    var settingsPage by remember { mutableStateOf("main") } // main | speed | subs | subsize
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var overlayBadgeText by remember { mutableStateOf<String?>(null) }
    var badgeToken by remember { mutableIntStateOf(0) }
    var isHoldingSpeed by remember { mutableStateOf(false) }
    var swipeHudMode by remember { mutableStateOf<String?>(null) } // "brightness" | "volume"
    var swipeHudPct by remember { mutableIntStateOf(0) }
    var swipeHudToken by remember { mutableIntStateOf(0) }
    var brightnessOverridden by remember { mutableStateOf(false) }
    var mpvReady by remember { mutableStateOf(false) }
    var surfaceAttached by remember { mutableStateOf(false) }
    var lastSyncedPosSec by remember { mutableFloatStateOf(-1f) }
    var errorMsg by remember(playbackMedia) {
        mutableStateOf<String?>(if (playbackMedia == null || !playbackMedia.isPlayable) "No downloaded media found for this episode yet." else null)
    }

    // Live state snapshots for stable pointerInput(Unit) — never cancels mid-tap or reads stale values!
    val latestIsLocked by rememberUpdatedState(isLocked)
    val latestIsMuted by rememberUpdatedState(isMuted)
    val latestIsLandscape by rememberUpdatedState(isLandscape)
    val latestIsInPipMode by rememberUpdatedState(isInPipMode)
    val latestAnyModalOpen by rememberUpdatedState(showSettingsDialog || showControlsDialog || showSubDialog)
    val latestControlLayout by rememberUpdatedState(controlLayout)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestSpeedIndex by rememberUpdatedState(speedIndex)
    val latestMpvReady by rememberUpdatedState(mpvReady)
    val latestEpisodeKey by rememberUpdatedState(episode.episodeKey)
    val latestPlaybackMedia by rememberUpdatedState(playbackMedia)
    val latestEpisodeDetails by rememberUpdatedState(episodeDetails)
    val latestAvailableSubs by rememberUpdatedState(availableSubs)
    val latestSelectedSubIdx by rememberUpdatedState(selectedSubIdx)
    val latestAutoDeleteWatched by rememberUpdatedState(autoDeleteWatched)
    val latestOnAutoDeleteWatched by rememberUpdatedState(onAutoDeleteWatched)
    val latestOnSaveResumePos by rememberUpdatedState(onSaveResumePos)
    val latestOnSyncWatchProgress by rememberUpdatedState(onSyncWatchProgress)
    val latestOnPipStateChanged by rememberUpdatedState(onPipStateChanged)
    val latestOnRpcPlaybackUpdate by rememberUpdatedState(onRpcPlaybackUpdate)
    val latestOnRpcClosed by rememberUpdatedState(onRpcClosed)
    val latestAutoPlay by rememberUpdatedState(autoPlay)
    val latestAutoNext by rememberUpdatedState(autoNext)
    val latestOnEpisodeCompleted by rememberUpdatedState(onEpisodeCompleted)
    val latestMkvSubTracks by rememberUpdatedState(mkvSubTracks)
    val latestSelectedMkvSubId by rememberUpdatedState(selectedMkvSubId)
    val myMpvGen = remember { mpvInstanceSeq.incrementAndGet() }
    val isSubActiveNow: () -> Boolean = {
        if (latestPlaybackMedia?.isMkv == true && latestMkvSubTracks.isNotEmpty()) {
            latestSelectedMkvSubId > 0
        } else {
            latestSelectedSubIdx >= 0
        }
    }

    val showCompactBadge: (String, Boolean) -> Unit = { text, persist ->
        overlayBadgeText = text
        if (!persist) badgeToken++
    }

    LaunchedEffect(swipeHudToken) {
        if (swipeHudToken > 0) {
            delay(850L)
            swipeHudMode = null
        }
    }

    DisposableEffect(isLandscape) {
        onDispose {
            if (brightnessOverridden) {
                runCatching {
                    val act = context as? Activity
                    val lp = act?.window?.attributes
                    if (lp != null) {
                        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                        act.window.attributes = lp
                    }
                }
                brightnessOverridden = false
            }
        }
    }

    LaunchedEffect(badgeToken, isHoldingSpeed) {
        if (overlayBadgeText != null && !isHoldingSpeed) {
            delay(850L)
            if (!isHoldingSpeed) overlayBadgeText = null
        }
    }

    val applyOrientation: (Boolean) -> Unit = { landscape ->
        isLandscape = landscape
        onLandscapeChanged(landscape)
        showSettingsDialog = false
        showControlsDialog = false
        showSubDialog = false
        activity?.requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        activity?.window?.let { win ->
            val ctrl = WindowCompat.getInsetsController(win, win.decorView)
            if (landscape) {
                ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                ctrl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler(enabled = showSettingsDialog || showControlsDialog || showSubDialog || isLandscape) {
        when {
            showSubDialog -> showSubDialog = false
            showSettingsDialog -> showSettingsDialog = false
            showControlsDialog -> showControlsDialog = false
            isLandscape -> applyOrientation(false)
        }
    }

    // Keep screen awake while playing
    DisposableEffect(isPlaying) {
        if (isPlaying) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Audio Focus handling (auto-pause on calls / other media apps)
    DisposableEffect(context) {
        val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                if (latestMpvReady) runMpvAsync { MPVLib.setPropertyBoolean("pause", true) }
            }
        }
        val focusReq = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
        } else null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusReq != null) {
                audioMgr?.requestAudioFocus(focusReq)
            } else {
                @Suppress("DEPRECATION")
                audioMgr?.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        }
        onDispose {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusReq != null) {
                    audioMgr?.abandonAudioFocusRequest(focusReq)
                } else {
                    @Suppress("DEPRECATION")
                    audioMgr?.abandonAudioFocus(focusListener)
                }
            }
        }
    }

    // Initialize libmpv lifecycle safely on background executor (zero main-thread lock!)
    DisposableEffect(Unit) {
        var alive = true

        fun currentMpvEntryId(): Int {
            val pos = runCatching { MPVLib.getPropertyInt("playlist-playing-pos") }.getOrNull() ?: -1
            if (pos < 0) return -1
            return runCatching { MPVLib.getPropertyInt("playlist/$pos/id") }.getOrNull() ?: -1
        }

        fun refreshTracksIfCurrent() {
            if (!alive) return
            val entryId = currentMpvEntryId()
            val curPath = runCatching { MPVLib.getPropertyString("path") }.getOrNull().orEmpty()
            if (!loadSessionTracker.isEventCurrent(entryId, curPath)) return
            runCatching {
                val rawTracks = MPVLib.getPropertyString("track-list").orEmpty()
                if (rawTracks.startsWith("[")) {
                    val arr = JSONArray(rawTracks)
                    val audios = mutableListOf<MkvEmbeddedTrack>()
                    val subs = mutableListOf<MkvEmbeddedTrack>()
                    var selA = -1
                    var selS = -1
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i) ?: continue
                        val type = t.optString("type", "")
                        val id = t.optInt("id", -1)
                        if (id <= 0) continue
                        val title = t.optString("title", "").trim()
                        val lang = t.optString("lang", "").trim()
                        val selected = t.optBoolean("selected", false)
                        val lbl = when {
                            title.isNotBlank() -> title
                            lang.equals("jpn", true) || lang.equals("ja", true) -> "Japanese"
                            lang.equals("eng", true) || lang.equals("en", true) -> "English"
                            lang.isNotBlank() -> lang.uppercase(Locale.US)
                            type == "audio" -> "Audio $id"
                            else -> "Subtitle $id"
                        }
                        if (type == "audio") {
                            audios.add(MkvEmbeddedTrack(id, lbl, lang, selected))
                            if (selected) selA = id
                        } else if (type == "sub") {
                            subs.add(MkvEmbeddedTrack(id, lbl, lang, selected))
                            if (selected) selS = id
                        }
                    }
                    var finalSelA = if (selA > 0) selA else audios.firstOrNull()?.id ?: -1
                    var finalSelS = selS
                    val isMkvNow = latestPlaybackMedia?.isMkv == true
                    if (isMkvNow && curPath.isNotBlank() && defaultPrefsAppliedPathRef.get() != curPath && (audios.isNotEmpty() || subs.isNotEmpty())) {
                        defaultPrefsAppliedPathRef.set(curPath)
                        val audioPref = latestDefaultOfflineAudio
                        if (audios.size >= 2 && audioPref != com.obitoabyss.reanimex.data.SitePrefs.OFFLINE_AUDIO_FILE) {
                            val wantDub = audioPref == com.obitoabyss.reanimex.data.SitePrefs.OFFLINE_AUDIO_DUB
                            val matchedAudio = audios.firstOrNull { a ->
                                val sig = "${a.lang} ${a.label}".lowercase(Locale.US)
                                if (wantDub) sig.contains("eng") || sig.contains("dub") || a.lang.equals("en", true)
                                else sig.contains("jpn") || sig.contains("jap") || sig.contains("sub") || sig.contains("native") || a.lang.equals("ja", true)
                            }
                            if (matchedAudio != null && matchedAudio.id != finalSelA) {
                                finalSelA = matchedAudio.id
                                runCatching { MPVLib.setPropertyString("aid", matchedAudio.id.toString()) }
                            }
                        }
                        val activeAudio = audios.firstOrNull { it.id == finalSelA }
                        val activeAudioSig = "${activeAudio?.lang.orEmpty()} ${activeAudio?.label.orEmpty()}".lowercase(Locale.US)
                        val isActiveAudioEnglish = activeAudioSig.contains("eng") || activeAudioSig.contains("dub") || activeAudio?.lang.equals("en", true)
                        val isSignsTrack: (MkvEmbeddedTrack) -> Boolean = { s ->
                            val lb = s.label.lowercase(Locale.US)
                            lb.contains("sign") || lb.contains("song") || lb.contains("forced")
                        }
                        val isEngSub: (MkvEmbeddedTrack) -> Boolean = { s ->
                            val sig = "${s.lang} ${s.label}".lowercase(Locale.US)
                            sig.contains("eng") || s.lang.equals("en", true)
                        }
                        val targetSubId: Int = when (latestDefaultOfflineSubs) {
                            com.obitoabyss.reanimex.data.SitePrefs.OFFLINE_SUBS_OFF -> -1
                            com.obitoabyss.reanimex.data.SitePrefs.OFFLINE_SUBS_EN -> {
                                subs.firstOrNull { isEngSub(it) && !isSignsTrack(it) }?.id
                                    ?: subs.firstOrNull { isEngSub(it) }?.id
                                    ?: subs.firstOrNull()?.id ?: -1
                            }
                            else -> {
                                if (isActiveAudioEnglish) {
                                    subs.firstOrNull { isSignsTrack(it) }?.id ?: -1
                                } else {
                                    subs.firstOrNull { isEngSub(it) && !isSignsTrack(it) }?.id
                                        ?: subs.firstOrNull { isEngSub(it) }?.id
                                        ?: subs.firstOrNull()?.id ?: -1
                                }
                            }
                        }
                        finalSelS = targetSubId
                        runCatching { MPVLib.setPropertyString("sid", if (targetSubId > 0) targetSubId.toString() else "no") }
                    }
                    mpvMainHandler.post {
                        if (!alive) return@post
                        if (!loadSessionTracker.isEventCurrent(entryId, curPath)) return@post
                        mkvAudioTracks = audios
                        selectedMkvAudioId = finalSelA
                        mkvSubTracks = subs
                        selectedMkvSubId = finalSelS
                        latestOnPipStateChanged?.invoke(isPlaying, if (isMkvNow) finalSelS > 0 else latestSelectedSubIdx >= 0, latestIsMuted)
                    }
                }
            }
        }

        val observer = object : MPVLib.EventObserver {
            override fun eventProperty(property: String) {}
            override fun eventProperty(property: String, value: Long) {
                if (!alive) return
                if (property == "track-list/count" && value > 0L) {
                    runMpvAsync { refreshTracksIfCurrent() }
                }
            }
            override fun eventProperty(property: String, value: String) {}
            override fun eventProperty(property: String, value: Boolean) {
                if (!alive) return
                if (property == "pause") {
                    val playingNow = !value
                    mpvMainHandler.post {
                        if (!alive) return@post
                        isPlaying = playingNow
                        latestOnPipStateChanged?.invoke(playingNow, isSubActiveNow(), latestIsMuted)
                        val posNow = livePosSecRef.get()
                        latestOnRpcPlaybackUpdate?.invoke(playingNow, posNow, durationSec)
                        if (!playingNow && posNow > 3.0 && durationSec > 10.0) {
                            latestOnSyncWatchProgress?.invoke(posNow, durationSec)
                        }
                    }
                } else if (property == "eof-reached" && value) {
                    mpvMainHandler.post {
                        if (!alive) return@post
                        if (latestAutoNext && !eofTriggered && durationSec > 10.0) {
                            eofTriggered = true
                            latestOnEpisodeCompleted?.invoke()
                        }
                    }
                }
            }
            override fun eventProperty(property: String, value: Double) {
                if (!alive) return
                when (property) {
                    "time-pos" -> {
                        if (value >= 0.0) livePosSecRef.set(value)
                        val needAutoDel = latestAutoDeleteWatched && !autoDeleteTriggered && durationSec > 60.0 && value >= 0.0 && (value / durationSec) >= 0.90
                        if (latestShowHud || needAutoDel) {
                            mpvMainHandler.post {
                                if (!alive) return@post
                                if (value >= 0.0 && latestShowHud) currentPosSec = value
                                if (needAutoDel && !autoDeleteTriggered) {
                                    autoDeleteTriggered = true
                                    latestOnAutoDeleteWatched?.invoke(latestEpisodeKey)
                                }
                            }
                        }
                    }
                    "duration" -> if (value > 0.0) {
                        mpvMainHandler.post {
                            if (alive) durationSec = value
                        }
                    }
                }
            }
            override fun event(eventId: Int) {
                if (!alive) return
                if (eventId == MPV_EVT_START_FILE) {
                    runMpvAsync {
                        if (!alive) return@runMpvAsync
                        val entryId = currentMpvEntryId()
                        val curPath = runCatching { MPVLib.getPropertyString("path") }.getOrNull().orEmpty()
                        loadSessionTracker.onStartFile(entryId, curPath)
                    }
                } else if (eventId == MPV_EVT_FILE_LOADED) {
                    runMpvAsync {
                        if (!alive) return@runMpvAsync
                        val entryId = currentMpvEntryId()
                        val curPath = runCatching { MPVLib.getPropertyString("path") }.getOrNull().orEmpty()
                        if (!loadSessionTracker.isEventCurrent(entryId, curPath)) return@runMpvAsync
                        val mediaNow = latestPlaybackMedia
                        val detailsNow = latestEpisodeDetails
                        val subsNow = latestAvailableSubs
                        val subIdxNow = latestSelectedSubIdx
                        val resumeMs = detailsNow.resumePositionMs
                        if (resumeMs > 4000L) {
                            MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.2f", resumeMs / 1000.0), "absolute"))
                        }
                        // Ensure subtitle tracks are loaded (either embedded in MKV or external files)
                        if (mediaNow != null && !mediaNow.isMkv) {
                            val audioFile = mediaNow.audioFile
                            if (audioFile != null && audioFile.exists() && audioFile.length() > 0L) {
                                MPVLib.command(arrayOf("audio-add", audioFile.absolutePath, "select"))
                            }
                            subsNow.forEachIndexed { idx, track ->
                                if (track.file.exists() && track.file.length() > 12L) {
                                    val mode = if (idx == subIdxNow) "select" else "auto"
                                    MPVLib.command(arrayOf("sub-add", track.file.absolutePath, mode, track.label))
                                }
                            }
                        } else if (subsNow.isNotEmpty() && subIdxNow >= 0) {
                            MPVLib.setPropertyString("sid", (subIdxNow + 1).toString())
                        }
                        refreshTracksIfCurrent()
                    }
                }
            }
        }

        activeMpvInstanceGen.set(myMpvGen)
        runMpvAsync {
            if (activeMpvInstanceGen.get() != myMpvGen) return@runMpvAsync
            val fontDir = prepareMpvFontsConfig(context)
            runCatching {
                MPVLib.create(context.applicationContext)
                MPVLib.setOptionString("vo", "gpu")
                MPVLib.setOptionString("gpu-context", "android")
                MPVLib.setOptionString("opengl-es", "yes")
                MPVLib.setOptionString("hwdec", "mediacodec-copy")
                MPVLib.setOptionString("hwdec-codecs", "h264,hevc,vp8,vp9,av1")
                MPVLib.setOptionString("ao", "audiotrack,opensles")
                MPVLib.setOptionString("keep-open", "yes")
                MPVLib.setOptionString("save-position-on-quit", "no")
                MPVLib.setOptionString("hr-seek", "no")
                // Writable fontconfig cache + Roboto fallback -> full libass .ass rendering with 0 ANR
                MPVLib.setOptionString("sub-font-provider", "auto")
                MPVLib.setOptionString("sub-fonts-dir", fontDir.absolutePath)
                MPVLib.setOptionString("sub-font", if (File(fontDir, "Roboto-Bold.ttf").exists()) "Roboto" else "DejaVu Sans")
                MPVLib.setOptionString("sub-ass-override", "no")
                MPVLib.setOptionString("embeddedfonts", "yes")
                MPVLib.setOptionString("sub-visibility", "yes")
                MPVLib.setOptionString("sid", "auto")
                MPVLib.init()
                MPVLib.observeProperty("time-pos", MPV_FMT_DOUBLE)
                MPVLib.observeProperty("duration", MPV_FMT_DOUBLE)
                MPVLib.observeProperty("pause", MPV_FMT_FLAG)
                MPVLib.observeProperty("eof-reached", MPV_FMT_FLAG)
                MPVLib.observeProperty("track-list/count", MPV_FMT_INT64)
                MPVLib.addObserver(observer)
                mpvMainHandler.post { if (alive) mpvReady = true }
            }.onFailure { err ->
                mpvMainHandler.post { if (alive) errorMsg = "mpv init failed: ${err.message}" }
            }
        }

        onDispose {
            latestOnRpcClosed?.invoke()
            alive = false
            loadSessionTracker.invalidateAll()
            val posSec = livePosSecRef.get()
            val posMs = (posSec * 1000.0).toLong()
            if (posMs > 3000L) {
                latestOnSaveResumePos(latestEpisodeKey, posMs)
                if (durationSec > 10.0) latestOnSyncWatchProgress?.invoke(posSec, durationSec)
            }
            ActiveMpvPipBridge.onTogglePlay = null
            ActiveMpvPipBridge.onSeekDeltaSec = null
            ActiveMpvPipBridge.onToggleSubs = null
            ActiveMpvPipBridge.onToggleMute = null
            mpvReady = false
            runMpvAsync {
                if (activeMpvInstanceGen.get() != myMpvGen) return@runMpvAsync
                MPVLib.removeObserver(observer)
                MPVLib.command(arrayOf("stop"))
                MPVLib.setPropertyString("vo", "null")
                MPVLib.setOptionString("force-window", "no")
                MPVLib.detachSurface()
                MPVLib.destroy()
            }
            onLandscapeChanged(false)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                WindowCompat.getInsetsController(win, win.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Wire PiP commands to active libmpv instance
    LaunchedEffect(mpvReady, selectedSubIdx, availableSubs.size, selectedMkvSubId, mkvSubTracks.size) {
        if (!mpvReady) return@LaunchedEffect
        ActiveMpvPipBridge.onToggleMute = {
            val nextMute = !latestIsMuted
            isMuted = nextMute
            latestOnPipStateChanged?.invoke(latestIsPlaying, isSubActiveNow(), nextMute)
            runMpvAsync { MPVLib.setPropertyBoolean("mute", nextMute) }
        }
        ActiveMpvPipBridge.onTogglePlay = {
            val nextPause = latestIsPlaying
            isPlaying = !nextPause
            latestOnPipStateChanged?.invoke(!nextPause, isSubActiveNow(), latestIsMuted)
            runMpvAsync { MPVLib.setPropertyBoolean("pause", nextPause) }
        }
        ActiveMpvPipBridge.onSeekDeltaSec = { delta ->
            runMpvAsync { MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.1f", delta), "relative")) }
        }
        ActiveMpvPipBridge.onToggleSubs = {
            if (latestPlaybackMedia?.isMkv == true && latestMkvSubTracks.isNotEmpty()) {
                val nextId = if (latestSelectedMkvSubId > 0) -1 else (latestMkvSubTracks.firstOrNull()?.id ?: 1)
                selectedMkvSubId = nextId
                runMpvAsync { MPVLib.setPropertyString("sid", if (nextId > 0) nextId.toString() else "no") }
                latestOnPipStateChanged?.invoke(latestIsPlaying, nextId > 0, latestIsMuted)
            } else {
                val nextIdx = if (selectedSubIdx >= 0) -1 else pickDefaultSubIndex(availableSubs)
                selectedSubIdx = nextIdx
                latestOnPipStateChanged?.invoke(latestIsPlaying, nextIdx >= 0, latestIsMuted)
            }
        }
    }

    // Load file whenever media changes & surface is attached
    LaunchedEffect(mpvReady, surfaceAttached, episode.episodeKey, playbackMedia?.primaryPlayableFile?.absolutePath) {
        if (!mpvReady || !surfaceAttached) return@LaunchedEffect
        val targetFile = playbackMedia?.primaryPlayableFile ?: return@LaunchedEffect
        if (!targetFile.exists()) return@LaunchedEffect
        errorMsg = null
        mkvAudioTracks = emptyList()
        selectedMkvAudioId = -1
        mkvSubTracks = emptyList()
        selectedMkvSubId = -1
        autoDeleteTriggered = false
        eofTriggered = false
        val startPaused = !latestAutoPlay
        isPlaying = !startPaused
        val spd = speeds[speedIndex].toDouble()
        val mutedNow = isMuted
        val subScaleNow = subSizes[subSizeIndex]
        val absPath = targetFile.absolutePath
        runMpvAsync {
            loadSessionTracker.issueLoad(absPath)
            MPVLib.command(arrayOf("loadfile", absPath, "replace"))
            MPVLib.setPropertyBoolean("pause", startPaused)
            MPVLib.setPropertyDouble("speed", spd)
            MPVLib.setPropertyBoolean("mute", mutedNow)
            MPVLib.setPropertyDouble("sub-scale", subScaleNow)
        }
    }

    // Apply subtitle scale cleanly whenever Subtitle Size changes
    LaunchedEffect(mpvReady, subSizeIndex) {
        if (!mpvReady) return@LaunchedEffect
        val scale = subSizes[subSizeIndex]
        runMpvAsync { MPVLib.setPropertyDouble("sub-scale", scale) }
    }

    // Lift subtitles cleanly above the seekbar/timestamp whenever HUD is visible
    LaunchedEffect(mpvReady, showHud, isLocked, isLandscape, isInPipMode) {
        if (!mpvReady) return@LaunchedEffect
        val marginY = when {
            isInPipMode -> 10
            showHud && !isLocked -> if (isLandscape) 62 else 56
            else -> if (isLandscape) 22 else 28
        }
        runMpvAsync { MPVLib.setPropertyInt("sub-margin-y", marginY) }
    }

    // Switch external subtitle track cleanly on user selection (MKV files use selectedMkvSubId)
    LaunchedEffect(mpvReady, selectedSubIdx) {
        if (!mpvReady || playbackMedia?.isMkv == true) return@LaunchedEffect
        val sidVal = if (selectedSubIdx < 0) "no" else (selectedSubIdx + 1).toString()
        runMpvAsync { MPVLib.setPropertyString("sid", sidVal) }
        onPipStateChanged?.invoke(isPlaying, selectedSubIdx >= 0, isMuted)
    }

    var resolvedIntroStart by remember(episode.episodeKey, episodeDetails.introStartSec) { mutableStateOf(episodeDetails.introStartSec) }
    var resolvedIntroEnd by remember(episode.episodeKey, episodeDetails.introEndSec) { mutableStateOf(episodeDetails.introEndSec) }
    var resolvedOutroStart by remember(episode.episodeKey, episodeDetails.outroStartSec) { mutableStateOf(episodeDetails.outroStartSec) }
    var resolvedOutroEnd by remember(episode.episodeKey, episodeDetails.outroEndSec) { mutableStateOf(episodeDetails.outroEndSec) }

    // Resume checkpoint + 15s /api/v1/watch/progress XP sync loop
    LaunchedEffect(mpvReady, episode.episodeKey) {
        if (!mpvReady) return@LaunchedEffect
        var tick = 0
        while (true) {
            delay(500L)
            tick++
            val liveSec = livePosSecRef.get()
            val nextInIntro = resolvedIntroStart != null && resolvedIntroEnd != null &&
                liveSec >= resolvedIntroStart!! && liveSec < resolvedIntroEnd!!
            if (nextInIntro != inIntroLive) inIntroLive = nextInIntro
            val nextInOutro = resolvedOutroStart != null && resolvedOutroEnd != null &&
                liveSec >= resolvedOutroStart!! && liveSec < resolvedOutroEnd!!
            if (nextInOutro != inOutroLive) inOutroLive = nextInOutro
            val posMs = (liveSec * 1000.0).toLong()
            if (tick % 12 == 0 && posMs > 3000L) {
                onSaveResumePos(episode.episodeKey, posMs)
            }
            if (onSyncWatchProgress != null && tick % 30 == 0 && isPlaying && durationSec > 10.0) {
                if (kotlin.math.abs(liveSec.toFloat() - lastSyncedPosSec) >= 2f) {
                    lastSyncedPosSec = liveSec.toFloat()
                    onSyncWatchProgress.invoke(liveSec, durationSec)
                }
            }
        }
    }

    // Auto-hide HUD after 3.6s while playing
    LaunchedEffect(showHud, isPlaying, showSettingsDialog, showControlsDialog, showSubDialog) {
        if (showHud && isPlaying && !showSettingsDialog && !showControlsDialog && !showSubDialog) {
            delay(3600L)
            showHud = false
        }
    }

    // Auto-hide unlock pill after 2.4s
    LaunchedEffect(showUnlockPill) {
        if (showUnlockPill) {
            delay(2400L)
            showUnlockPill = false
        }
    }

    // Intro/Outro skip markers are strictly sourced from Re:ANIME-native metadata (no external AniSkip calls)

    val inIntro = inIntroLive
    val inOutro = inOutroLive

    var autoSkippedIntro by remember(episode.episodeKey) { mutableStateOf(false) }
    var autoSkippedOutro by remember(episode.episodeKey) { mutableStateOf(false) }
    LaunchedEffect(autoSkipIntroOutro, inIntro, inOutro, episode.episodeKey) {
        if (!autoSkipIntroOutro) return@LaunchedEffect
        if (inIntro && !autoSkippedIntro && resolvedIntroEnd != null) {
            autoSkippedIntro = true
            val target = resolvedIntroEnd!!
            livePosSecRef.set(target)
            currentPosSec = target
            runMpvAsync { MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.2f", target), "absolute")) }
            showCompactBadge("Skipped Intro", false)
        } else if (inOutro && !autoSkippedOutro && resolvedOutroEnd != null) {
            autoSkippedOutro = true
            val target = resolvedOutroEnd!!
            livePosSecRef.set(target)
            currentPosSec = target
            runMpvAsync { MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.2f", target), "absolute")) }
            showCompactBadge("Skipped Outro", false)
        }
    }

    val playerShape = if (isLandscape || isInPipMode) RoundedCornerShape(0.dp) else RoundedCornerShape(12.dp)
    val boxMod = if (isLandscape || isInPipMode) {
        Modifier.fillMaxSize().background(Color.Black)
    } else {
        modifier.onGloballyPositioned { coords -> playerTopWindowPx = coords.positionInWindow().y }.clip(playerShape).background(Color.Black)
    }


    Box(
        modifier = boxMod.onGloballyPositioned { coords ->
            if (!isInPipMode && onVideoBoundsChanged != null) {
                val b = coords.boundsInWindow()
                if (b.width > 10f && b.height > 10f) {
                    onVideoBoundsChanged(
                        android.graphics.Rect(
                            b.left.toInt(),
                            b.top.toInt(),
                            b.right.toInt(),
                            b.bottom.toInt()
                        )
                    )
                }
            }
        }
    ) {
      val blurUiActive = LocalBlurUiEnabled.current
      val videoHazeState = remember { HazeState() }
      Box(modifier = Modifier.fillMaxSize()) {
        // 1. Native libmpv TextureView (real-time GPU Haze source — zero getBitmap() lag)
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .then(if (blurUiActive) Modifier.hazeSource(state = videoHazeState) else Modifier),
            factory = { ctx ->
                TextureView(ctx).apply {
                    isOpaque = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    var attachedSurface: Surface? = null
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            val surf = Surface(st)
                            attachedSurface = surf
                            runMpvAsync {
                                MPVLib.attachSurface(surf)
                                MPVLib.setOptionString("force-window", "yes")
                                MPVLib.setPropertyString("vo", "gpu")
                                MPVLib.setPropertyString("android-surface-size", "${width}x${height}")
                                mpvMainHandler.post { surfaceAttached = true }
                            }
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            runMpvAsync { MPVLib.setPropertyString("android-surface-size", "${width}x${height}") }
                        }
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            surfaceAttached = false
                            val oldSurf = attachedSurface
                            attachedSurface = null
                            runMpvAsync {
                                if (activeMpvInstanceGen.get() == myMpvGen) {
                                    MPVLib.setPropertyString("vo", "null")
                                    MPVLib.setOptionString("force-window", "no")
                                    MPVLib.detachSurface()
                                }
                                runCatching { oldSurf?.release() }
                                runCatching { st.release() }
                            }
                            return false
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            }
        )

        // 2. Unified Single Gesture Engine (1:1 with reanimex_player.js — zero Hold-Slide vs. Tap conflict!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    var lastTapTimeMs = 0L
                    var lastTapZone: String? = null
                    var singleTapJob: Job? = null
                    val holdDelayMs = 260L
                    val doubleTapMs = 230L
                    val slideStepPx = 28.dp.toPx()
                    val moveSlopPx = 16.dp.toPx()
                    val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    val maxVol = (audioMgr?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val startX = down.position.x
                        val startY = down.position.y
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)

                        val locked = latestIsLocked
                        val silentOn = latestControlLayout.any { it.id == "silentTapPause" && it.enabled }
                        val holdOn = latestControlLayout.any { it.id == "hold2x" && it.enabled }
                        val doubleTapOn = latestControlLayout.any { it.id == "doubleTapSeek" && it.enabled }
                        val swipeOn = latestControlLayout.any { it.id == "swipeGestures" && it.enabled }
                        val inFullscreen = latestIsLandscape && !latestIsInPipMode && !latestAnyModalOpen
                        val topSafePx = 36.dp.toPx()
                        val bottomSafePx = 42.dp.toPx()
                        val canStartSwipe = inFullscreen && swipeOn && !locked && startY > topSafePx && startY < (h - bottomSafePx)
                        val hudVisible = latestShowHud
                        val playing = latestIsPlaying

                        // Bottom Reveal Zone (~28% of player height, capped at 58dp — matches isInBottomControlZone)
                        val bottomRevealThresholdY = h - kotlin.math.min(58.dp.toPx(), h * 0.28f)
                        val inBottomRevealZone = startY >= bottomRevealThresholdY

                        // When Silent Tap Pause is ON and HUD is hidden: 1st tap in Bottom Reveal Zone
                        // ONLY reveals the HUD and swallows the touch so hidden controls/seekbar never misfire!
                        if (!locked && silentOn && inBottomRevealZone && !hudVisible) {
                            showHud = true
                            down.consume()
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                ch.consume()
                                if (!ch.pressed) break
                            }
                            return@awaitEachGesture
                        }

                        var pointerMoved = false
                        var lastSentSpeed = -1f
                        var swipeMode: String? = null
                        var swipeAnchorY = startY
                        var swipeBaseNorm = 0.5f
                        var holdJob: Job? = if (!locked && holdOn && playing && !inBottomRevealZone) {
                            uiScope.launch {
                                delay(holdDelayMs)
                                if (!pointerMoved && swipeMode == null && latestIsPlaying && !latestIsLocked) {
                                    isHoldingSpeed = true
                                    showHud = false
                                    lastSentSpeed = 2.0f
                                    runMpvAsync { MPVLib.setPropertyDouble("speed", 2.0) }
                                    showCompactBadge("2.0x", true)
                                }
                            }
                        } else null

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                holdJob?.cancel()
                                holdJob = null
                                if (swipeMode != null) {
                                    change.consume()
                                    swipeHudToken++
                                    return@awaitEachGesture
                                }
                                if (isHoldingSpeed) {
                                    change.consume()
                                    isHoldingSpeed = false
                                    val baseSpd = speeds[latestSpeedIndex].toDouble()
                                    runMpvAsync { MPVLib.setPropertyDouble("speed", baseSpd) }
                                    overlayBadgeText = null
                                    return@awaitEachGesture
                                }
                                break
                            }
                            if (isHoldingSpeed) {
                                change.consume()
                                val dx = change.position.x - startX
                                val steps = kotlin.math.round(dx / slideStepPx)
                                val nextRate = (2.0f + steps * 0.25f).coerceIn(0.5f, 4.0f)
                                if (nextRate != lastSentSpeed) {
                                    lastSentSpeed = nextRate
                                    runMpvAsync { MPVLib.setPropertyDouble("speed", nextRate.toDouble()) }
                                    val label = String.format(Locale.US, "%.2f", nextRate).replace(".00", ".0")
                                    showCompactBadge("${label}x", true)
                                }
                            } else if (swipeMode != null) {
                                change.consume()
                                val dy = swipeAnchorY - change.position.y
                                val sweepPx = (h * 0.58f).coerceAtLeast(140f)
                                val nextNorm = (swipeBaseNorm + dy / sweepPx).coerceIn(0f, 1f)
                                val pct = kotlin.math.round(nextNorm * 100f).toInt().coerceIn(0, 100)
                                swipeHudMode = swipeMode
                                swipeHudPct = pct
                                if (swipeMode == "brightness") {
                                    runCatching {
                                        val act = context as? Activity
                                        val lp = act?.window?.attributes
                                        if (lp != null) {
                                            lp.screenBrightness = nextNorm.coerceIn(0.01f, 1.0f)
                                            act.window.attributes = lp
                                            brightnessOverridden = true
                                        }
                                    }
                                } else {
                                    runCatching {
                                        val targetVol = kotlin.math.round(nextNorm * maxVol).toInt().coerceIn(0, maxVol)
                                        audioMgr?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    }
                                }
                            } else {
                                val absDx = kotlin.math.abs(change.position.x - startX)
                                val absDy = kotlin.math.abs(change.position.y - startY)
                                if (canStartSwipe && absDy > moveSlopPx && absDy > absDx * 1.25f) {
                                    pointerMoved = true
                                    holdJob?.cancel()
                                    holdJob = null
                                    swipeMode = if (startX < w * 0.5f) "brightness" else "volume"
                                    swipeAnchorY = change.position.y
                                    swipeBaseNorm = if (swipeMode == "brightness") {
                                        val curWin = (context as? Activity)?.window?.attributes?.screenBrightness ?: -1f
                                        if (curWin >= 0f) curWin.coerceIn(0.01f, 1f)
                                        else runCatching {
                                            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
                                        }.getOrDefault(0.5f).coerceIn(0.01f, 1f)
                                    } else {
                                        ((audioMgr?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVol / 2)).toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
                                    }
                                    swipeHudMode = swipeMode
                                    swipeHudPct = kotlin.math.round(swipeBaseNorm * 100f).toInt().coerceIn(0, 100)
                                    change.consume()
                                } else if (absDx > moveSlopPx || absDy > moveSlopPx) {
                                    pointerMoved = true
                                    holdJob?.cancel()
                                    holdJob = null
                                }
                            }
                        }

                        if (pointerMoved) return@awaitEachGesture

                        // Screen Lock tap -> toggle Unlock pill only
                        if (locked) {
                            showUnlockPill = !showUnlockPill
                            return@awaitEachGesture
                        }

                        val relX = startX / w
                        val hZone = when {
                            relX < 0.33f -> "left"
                            relX > 0.67f -> "right"
                            else -> "center"
                        }
                        val now = System.currentTimeMillis()

                        // Double-Tap Seek (left/right 33% ONLY when enabled!)
                        if (doubleTapOn && hZone != "center") {
                            if (lastTapZone == hZone && (now - lastTapTimeMs) <= doubleTapMs) {
                                singleTapJob?.cancel()
                                singleTapJob = null
                                lastTapTimeMs = 0L
                                lastTapZone = null
                                showHud = false
                                val delta = if (hZone == "right") 10 else -10
                                runMpvAsync { MPVLib.command(arrayOf("seek", delta.toString(), "relative")) }
                                showCompactBadge(if (delta > 0) "+10s" else "-10s", false)
                                return@awaitEachGesture
                            }
                            lastTapTimeMs = now
                            lastTapZone = hZone
                            singleTapJob?.cancel()
                            singleTapJob = uiScope.launch {
                                delay(doubleTapMs)
                                singleTapJob = null
                                if (silentOn) {
                                    val nextPause = latestIsPlaying
                                    isPlaying = !nextPause
                                    showHud = false
                                    runMpvAsync { MPVLib.setPropertyBoolean("pause", nextPause) }
                                } else {
                                    showHud = !latestShowHud
                                }
                            }
                            return@awaitEachGesture
                        }

                        // Instant Single Tap (0ms delay when Double-Tap Seek is OFF or in center zone!)
                        if (silentOn) {
                            val nextPause = latestIsPlaying
                            isPlaying = !nextPause
                            showHud = false
                            runMpvAsync { MPVLib.setPropertyBoolean("pause", nextPause) }
                        } else {
                            showHud = !latestShowHud
                        }
                    }
                }
        )

        // 3. Compact Top-Center Toast Badge (top = 12.dp, never hits center Play/Pause!)
        overlayBadgeText?.let { badge ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (showHud && !isLocked) 52.dp else 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xCC0B0E14))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(badge, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // 3b. Fullscreen Swipe HUD (Vertical side bars with notch clearance OR Horizontal top-center pill)
        val activeSwipe = swipeHudMode
        if (activeSwipe != null && isLandscape && !isInPipMode) {
            val isVol = activeSwipe == "volume"
            val isHorizontalHud = swipeHudStyle == com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_HORIZONTAL
            val accentColor = if (isVol) LimeAccent else Color(0xFFFACC15)
            val pctFraction = (swipeHudPct / 100f).coerceIn(0f, 1f)
            val swipeIcon = when {
                isVol && swipeHudPct == 0 -> Icons.Outlined.VolumeOff
                isVol -> Icons.Outlined.VolumeUp
                else -> Icons.Outlined.Brightness6
            }
            val swipeHazeStyle = remember {
                HazeStyle(
                    backgroundColor = Color(0x88080A0E),
                    tint = HazeTint(Color(0x66080A0E)),
                    blurRadius = 18.dp
                )
            }
            val swipeBgMod = if (blurUiActive) {
                Modifier.hazeEffect(
                    state = videoHazeState,
                    style = swipeHazeStyle
                )
            } else {
                Modifier.background(Color(0xCC000000))
            }

            if (isHorizontalHud) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .displayCutoutPadding()
                        .padding(top = 18.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .then(swipeBgMod)
                        .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = swipeIcon,
                            contentDescription = if (isVol) "Volume" else "Brightness",
                            tint = accentColor,
                            modifier = Modifier.size(17.dp)
                        )
                        Box(
                            modifier = Modifier
                                .width(116.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x2EFFFFFF)),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(pctFraction)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(accentColor)
                            )
                        }
                        Text(
                            text = "$swipeHudPct%",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                val barAlign = if (isVol) Alignment.CenterStart else Alignment.CenterEnd
                val barPad = if (isVol) Modifier.padding(start = 32.dp) else Modifier.padding(end = 32.dp)
                Box(
                    modifier = Modifier
                        .align(barAlign)
                        .displayCutoutPadding()
                        .then(barPad)
                        .clip(RoundedCornerShape(18.dp))
                        .then(swipeBgMod)
                        .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(18.dp))
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "$swipeHudPct%",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .width(7.dp)
                                .height(112.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x2EFFFFFF)),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(pctFraction)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(accentColor)
                            )
                        }
                        Icon(
                            imageVector = swipeIcon,
                            contentDescription = if (isVol) "Volume" else "Brightness",
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // 4. Screen Lock Unlock Pill (top-left, auto-hides in 2.4s)
        if (isLocked && showUnlockPill && !isInPipMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0xAA1E2530), Color(0xCC0D1016))))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .clickable {
                        isLocked = false
                        showUnlockPill = false
                        showHud = true
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Outlined.LockOpen, contentDescription = "Unlock", tint = Color.White, modifier = Modifier.size(15.dp))
                    Text("Unlock", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 5. Skip Intro / Skip Outro Pill (bottom-left dark glass pill — 1:1 with online ArtPlayer!)
        if ((inIntro || inOutro) && !isLocked && !isInPipMode) {
            val skipPillHaze = remember {
                HazeStyle(
                    backgroundColor = Color(0xAD06080C),
                    tint = HazeTint(Color(0xA606080C)),
                    blurRadius = 16.dp
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)
                    .padding(start = 12.dp, bottom = if (showHud) (if (isLandscape) 92.dp else 64.dp) else 14.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .then(
                        if (blurUiActive) Modifier.hazeEffect(state = videoHazeState, style = skipPillHaze)
                        else Modifier.background(Color(0xDE0B0D12))
                    )
                    .clickable {
                        val targetSec = if (inIntro) resolvedIntroEnd else resolvedOutroEnd
                        if (targetSec != null) {
                            runMpvAsync { MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.2f", targetSec), "absolute")) }
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    if (inIntro) "Skip Intro" else "Skip Outro",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 6. Error overlay
        errorMsg?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD9000000))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(err, color = Color(0xFFFCA5A5), fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }

        // Helper for triggering any custom control item
        val triggerControlItem: (OfflineControlItem) -> Unit = { item ->
            when (item.id) {
                "screenLock" -> {
                    showSettingsDialog = false
                    isLocked = true
                    showHud = false
                    showUnlockPill = true
                }
                else -> {
                    val nextEnabled = !item.enabled
                    val next = controlLayout.map { if (it.id == item.id) it.copy(enabled = nextEnabled) else it }
                    updateLayout(next)
                    if (item.id == "autoPip") onToggleAutoPip(nextEnabled)
                    showCompactBadge("${item.label} ${if (nextEnabled) "ON" else "OFF"}", false)
                }
            }
        }

        // 7. 1:1 Online ArtPlayer HUD Overlay (Portrait Soft Circles + Landscape Bare Top Icons & Dual Bottom Frosted Pills!)
        androidx.compose.animation.AnimatedVisibility(
            visible = showHud && !isLocked && !isInPipMode && errorMsg == null && !showSettingsDialog && !showControlsDialog,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize().then(if (isLandscape) Modifier.displayCutoutPadding() else Modifier)) {
                val topBarItems = controlLayout.filter { it.place == "topbar" }

                // Top-Right Bar: Portrait = soft smoked-glass circles + ⚙️; Landscape = bare floating icons, NO ⚙️!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopEnd)
                        .background(Brush.verticalGradient(listOf(Color(0x88000000), Color.Transparent)))
                        .padding(horizontal = if (isLandscape) 16.dp else 10.dp, vertical = if (isLandscape) 10.dp else 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 14.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerTopActionButton(
                            icon = RePlayerIcons.Pencil,
                            contentDescription = "Edit Player Controls",
                            bare = isLandscape,
                            hazeState = if (blurUiActive) videoHazeState else null,
                            onClick = {
                                showSettingsDialog = false
                                showControlsDialog = true
                            }
                        )
                        topBarItems.forEach { item ->
                            val isToggleable = item.id != "screenLock"
                            PlayerTopActionButton(
                                icon = controlIconFor(item.id),
                                contentDescription = item.label,
                                bare = isLandscape,
                                enabledVisual = !isToggleable || item.enabled,
                                hazeState = if (blurUiActive) videoHazeState else null,
                                onClick = { triggerControlItem(item) }
                            )
                        }
                        if (!isLandscape) {
                            PlayerTopActionButton(
                                icon = Icons.Outlined.Settings,
                                contentDescription = "Player Settings",
                                bare = false,
                                hazeState = if (blurUiActive) videoHazeState else null,
                                onClick = {
                                    settingsPage = "main"
                                    showSettingsDialog = true
                                }
                            )
                        }
                    }
                }

                // Center Smoked-Glass Play / Pause button
                val hudPillHazeStyle = remember {
                    HazeStyle(
                        backgroundColor = Color(0xAD06080C),
                        tint = HazeTint(Color(0xA306080C)),
                        blurRadius = 18.dp
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(if (isLandscape) 54.dp else 50.dp)
                        .clip(CircleShape)
                        .then(
                            if (blurUiActive) Modifier.hazeEffect(state = videoHazeState, style = hudPillHazeStyle)
                            else Modifier.background(Color(0xDE0B0D12))
                        )
                        .clickable {
                            val nextPause = isPlaying
                            isPlaying = !nextPause
                            runMpvAsync { MPVLib.setPropertyBoolean("pause", nextPause) }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(if (isLandscape) 30.dp else 28.dp)
                    )
                }

                // Bottom Seekbar (with yellow Intro/Outro + cyan thumb dot!) + Portrait Row OR Landscape Dual Frosted Pills
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                        .padding(horizontal = if (isLandscape) 14.dp else 10.dp, vertical = if (isLandscape) 10.dp else 6.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 2.dp)
                ) {
                    val progress = if (durationSec > 0.0) (currentPosSec / durationSec).toFloat().coerceIn(0f, 1f) else 0f
                    val density = LocalDensity.current
                    val thumbSizeDp = 11.dp
                    val thumbHalfPx = with(density) { (thumbSizeDp / 2).toPx() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                            .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                            .pointerInput(durationSec) {
                                detectTapGestures { offset ->
                                    if (durationSec > 0.0) {
                                        val frac = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                                        val target = frac * durationSec
                                        currentPosSec = target
                                        runMpvAsync { MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.2f", target), "absolute")) }
                                    }
                                }
                            }
                            .pointerInput(durationSec) {
                                var lastDragSeekMs = 0L
                                var pendingDragTarget = -1.0
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        if (pendingDragTarget >= 0.0) {
                                            val finalT = pendingDragTarget
                                            pendingDragTarget = -1.0
                                            runMpvAsync { MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.2f", finalT), "absolute")) }
                                        }
                                    },
                                    onDragCancel = { pendingDragTarget = -1.0 }
                                ) { change, _ ->
                                    if (durationSec > 0.0) {
                                        val frac = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                                        val target = frac * durationSec
                                        livePosSecRef.set(target)
                                        currentPosSec = target
                                        pendingDragTarget = target
                                        val nowMs = System.currentTimeMillis()
                                        if (nowMs - lastDragSeekMs >= 120L) {
                                            lastDragSeekMs = nowMs
                                            runMpvAsync { MPVLib.command(arrayOf("seek", String.format(Locale.US, "%.2f", target), "absolute")) }
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0x55FFFFFF))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFF38BDF8))
                        )
                        // Draw yellow Intro/Outro segments ABOVE played progress (1:1 with native ArtPlayer)
                        if (durationSec > 1.0) {
                            val introS = resolvedIntroStart
                            val introE = resolvedIntroEnd
                            if (introS != null && introE != null && introE > introS) {
                                val startFrac = (introS / durationSec).toFloat().coerceIn(0f, 1f)
                                val widthFrac = ((introE - introS) / durationSec).toFloat().coerceIn(0f, 1f - startFrac)
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    if (startFrac > 0f) Spacer(Modifier.weight(startFrac))
                                    if (widthFrac > 0f) {
                                        Box(Modifier.weight(widthFrac).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFFACC15)))
                                    }
                                    val rem = (1f - startFrac - widthFrac).coerceAtLeast(0f)
                                    if (rem > 0f) Spacer(Modifier.weight(rem))
                                }
                            }
                            val outroS = resolvedOutroStart
                            val outroE = resolvedOutroEnd
                            if (outroS != null && outroE != null && outroE > outroS) {
                                val startFrac = (outroS / durationSec).toFloat().coerceIn(0f, 1f)
                                val widthFrac = ((outroE - outroS) / durationSec).toFloat().coerceIn(0f, 1f - startFrac)
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    if (startFrac > 0f) Spacer(Modifier.weight(startFrac))
                                    if (widthFrac > 0f) {
                                        Box(Modifier.weight(widthFrac).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFFACC15)))
                                    }
                                    val rem = (1f - startFrac - widthFrac).coerceAtLeast(0f)
                                    if (rem > 0f) Spacer(Modifier.weight(rem))
                                }
                            }
                        }
                        // Cyan Circular Thumb Dot (1:1 with ArtPlayer!)
                        val thumbOffsetX = ((progress * trackWidthPx) - thumbHalfPx)
                            .coerceIn(0f, (trackWidthPx - thumbHalfPx * 2f).coerceAtLeast(0f))
                            .toInt()
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(thumbOffsetX, 0) }
                                .size(thumbSizeDp)
                                .clip(CircleShape)
                                .background(Color(0xFF38BDF8))
                        )
                    }

                    if (isLandscape) {
                        // 1:1 Landscape Dual Frosted Pills
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Bottom-Left Frosted Pill: [ ▶/⏸  🔊/🔇  09:13 / 23:39 ]
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .then(
                                        if (blurUiActive) Modifier.hazeEffect(state = videoHazeState, style = hudPillHazeStyle)
                                        else Modifier.background(Color(0xDE0B0D12))
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                Icon(
                                    if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable {
                                            val nextPause = isPlaying
                                            isPlaying = !nextPause
                                            runMpvAsync { MPVLib.setPropertyBoolean("pause", nextPause) }
                                        }
                                )
                                Icon(
                                    if (isMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                                    contentDescription = "Mute",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clickable {
                                            isMuted = !isMuted
                                            val mutedNow = isMuted
                                            onPipStateChanged?.invoke(isPlaying, selectedSubIdx >= 0, mutedNow)
                                            runMpvAsync { MPVLib.setPropertyBoolean("mute", mutedNow) }
                                        }
                                )
                                    Text(
                                        "${formatMpvSec(currentPosSec)} / ${formatMpvSec(durationSec)}",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            // Bottom-Right Frosted Pill: [ ↺10  ↻10  +85s  ↓  ⚙️  ⧉ PiP  ⛶ ]
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .then(
                                        if (blurUiActive) Modifier.hazeEffect(state = videoHazeState, style = hudPillHazeStyle)
                                        else Modifier.background(Color(0xDE0B0D12))
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                Icon(
                                    Icons.Outlined.Replay10,
                                    contentDescription = "Back 10s",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable {
                                            runMpvAsync { MPVLib.command(arrayOf("seek", "-10", "relative")) }
                                            showCompactBadge("-10s", false)
                                        }
                                )
                                Icon(
                                    Icons.Outlined.Forward10,
                                    contentDescription = "Forward 10s",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable {
                                            runMpvAsync { MPVLib.command(arrayOf("seek", "10", "relative")) }
                                            showCompactBadge("+10s", false)
                                        }
                                )
                                Skip85CircleButton(
                                    sizeDp = 21.dp,
                                    onClick = {
                                        runMpvAsync { MPVLib.command(arrayOf("seek", "85", "relative")) }
                                        showCompactBadge("+85s", false)
                                    }
                                )
                                Icon(
                                    Icons.Outlined.DownloadDone,
                                    contentDescription = "Offline MKV",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clickable {
                                            showCompactBadge(if (playbackMedia?.isMkv == true) "Saved Offline (MKV)" else "Saved Offline", false)
                                        }
                                )
                                Icon(
                                    Icons.Outlined.Settings,
                                    contentDescription = "Player Settings",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clickable {
                                            settingsPage = "main"
                                            showSettingsDialog = true
                                        }
                                )
                                Icon(
                                    Icons.Outlined.PictureInPictureAlt,
                                    contentDescription = "Picture-in-Picture",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clickable { onRequestPip() }
                                )
                                Icon(
                                    Icons.Outlined.FullscreenExit,
                                    contentDescription = "Exit Fullscreen",
                                        tint = Color.White,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clickable { applyOrientation(false) }
                                    )
                                }
                            }
                        }
                    } else {
                        // Portrait Bottom Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                                Icon(
                                    if (isPlaying) Icons.Outlined.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clickable {
                                            val nextPause = isPlaying
                                            isPlaying = !nextPause
                                            runMpvAsync { MPVLib.setPropertyBoolean("pause", nextPause) }
                                        }
                                )
                                Icon(
                                    if (isMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                                    contentDescription = "Mute",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clickable {
                                            isMuted = !isMuted
                                            val mutedNow = isMuted
                                            onPipStateChanged?.invoke(isPlaying, selectedSubIdx >= 0, mutedNow)
                                            runMpvAsync { MPVLib.setPropertyBoolean("mute", mutedNow) }
                                        }
                                )
                                Text(
                                    "${formatMpvSec(currentPosSec)} / ${formatMpvSec(durationSec)}",
                                    color = Color.White,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(
                                    Icons.Outlined.Replay10,
                                    contentDescription = "Back 10s",
                                    tint = Color.White.copy(alpha = 0.92f),
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clickable {
                                            runMpvAsync { MPVLib.command(arrayOf("seek", "-10", "relative")) }
                                            showCompactBadge("-10s", false)
                                        }
                                )
                                Icon(
                                    Icons.Outlined.Forward10,
                                    contentDescription = "Forward 10s",
                                    tint = Color.White.copy(alpha = 0.92f),
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clickable {
                                            runMpvAsync { MPVLib.command(arrayOf("seek", "10", "relative")) }
                                            showCompactBadge("+10s", false)
                                        }
                                )
                                Icon(
                                    Icons.Outlined.PictureInPictureAlt,
                                    contentDescription = "Picture-in-Picture",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(19.dp)
                                        .clickable { onRequestPip() }
                                )
                                Icon(
                                    Icons.Outlined.Fullscreen,
                                    contentDescription = "Fullscreen",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(21.dp)
                                        .clickable { applyOrientation(true) }
                                )
                            }
                        }
                    }
                }
            }
        }
        // ── Clipped Right-Side Player Settings Panel (100% inside player area, list mode) ──
        if (showSettingsDialog) {
            val panelHazeStyle = remember {
                HazeStyle(
                    backgroundColor = Color(0xB305070B),
                    tint = HazeTint(Color(0xA605070B)),
                    blurRadius = 20.dp
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Color(0x00000000),
                            0.35f to Color(0x38000000),
                            1.0f to Color(0x73000000)
                        )
                    )
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        showSettingsDialog = false
                        settingsPage = "main"
                    },
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(if (isLandscape) 0.52f else 0.80f)
                        .widthIn(min = 256.dp, max = 368.dp)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    // Extended left feathered frosted glass backdrop (fade finishes completely left of icons)
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        0.00f to Color.Transparent,
                                        0.03f to Color(0x18000000),
                                        0.07f to Color(0x66000000),
                                        0.11f to Color(0xBD000000),
                                        0.14f to Color(0xF0000000),
                                        0.16f to Color.Black,
                                        1.00f to Color.Black
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            }
                            .then(
                                if (blurUiActive) {
                                    Modifier.hazeEffect(state = videoHazeState, style = panelHazeStyle)
                                } else {
                                    Modifier.background(Color(0xD905070B))
                                }
                            )
                    )
                    val compactSettings = !isLandscape
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(
                                start = if (compactSettings) 44.dp else 54.dp,
                                end = if (compactSettings) 4.dp else 8.dp,
                                top = if (compactSettings) 4.dp else 6.dp,
                                bottom = if (compactSettings) 4.dp else 6.dp
                            )
                    ) {
                    when (settingsPage) {
                        "main" -> {
                            val speedLabel = if (speeds[speedIndex] == 1f) "Normal" else "${speeds[speedIndex]}x"
                            val useMkvSubs = playbackMedia?.isMkv == true && mkvSubTracks.isNotEmpty()
                            val subLabel = if (useMkvSubs) {
                                when {
                                    selectedMkvSubId <= 0 -> "Off"
                                    mkvSubTracks.size > 1 -> mkvSubTracks.firstOrNull { it.id == selectedMkvSubId }?.label ?: "${mkvSubTracks.size} tracks"
                                    else -> mkvSubTracks.first().label
                                }
                            } else {
                                when {
                                    availableSubs.isEmpty() -> "None"
                                    selectedSubIdx < 0 -> "Off"
                                    availableSubs.size > 1 -> "${availableSubs.size} tracks"
                                    else -> availableSubs[selectedSubIdx].label
                                }
                            }
                            val sizePct = "${(subSizes[subSizeIndex] * 100).toInt()}%"

                            ArtSettingsMenuRow(
                                icon = Icons.Outlined.PlayCircleOutline,
                                label = "Playback Speed",
                                value = speedLabel,
                                showChevron = true,
                                compact = compactSettings,
                                onClick = { settingsPage = "speed" }
                            )
                            if (mkvAudioTracks.isNotEmpty()) {
                                val curAudioLabel = mkvAudioTracks.firstOrNull { it.id == selectedMkvAudioId }?.label ?: mkvAudioTracks.first().label
                                ArtSettingsMenuRow(
                                    icon = Icons.Outlined.Audiotrack,
                                    label = "Audio Track",
                                    value = curAudioLabel,
                                    showChevron = mkvAudioTracks.size >= 2,
                                    compact = compactSettings,
                                    onClick = { if (mkvAudioTracks.size >= 2) settingsPage = "audio" }
                                )
                            }
                            ArtSettingsMenuRow(
                                icon = Icons.Outlined.ClosedCaption,
                                label = "Subtitles",
                                value = subLabel,
                                showChevron = true,
                                compact = compactSettings,
                                onClick = { settingsPage = "subs" }
                            )
                            ArtSettingsMenuRow(
                                icon = Icons.Outlined.FormatSize,
                                label = "Subtitle Size",
                                value = sizePct,
                                showChevron = true,
                                compact = compactSettings,
                                onClick = { settingsPage = "subsize" }
                            )

                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.10f),
                                modifier = Modifier.padding(vertical = if (compactSettings) 2.dp else 4.dp, horizontal = 12.dp)
                            )

                            // Always-visible dedicated Swipe Gestures row (Option B):
                            // Tap text/chevron -> choose Vertical vs Horizontal bar; tap slide switch -> 1-tap On/Off
                            val swipeItem = controlLayout.firstOrNull { it.id == "swipeGestures" }
                            val swipeEnabled = swipeItem?.enabled ?: true
                            val toggleSwipeFn = {
                                val nextEnabled = !swipeEnabled
                                updateLayout(controlLayout.map {
                                    if (it.id == "swipeGestures") it.copy(enabled = nextEnabled) else it
                                })
                                showCompactBadge("Swipe Gestures ${if (nextEnabled) "ON" else "OFF"}", false)
                            }
                            ArtSettingsMenuRow(
                                icon = controlIconFor("swipeGestures"),
                                label = "Swipe Gestures",
                                value = "",
                                showChevron = false,
                                compact = compactSettings,
                                onClick = { settingsPage = "swipe" },
                                trailingContent = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        PlayerSettingsSlideSwitch(
                                            checked = swipeEnabled,
                                            onToggle = toggleSwipeFn
                                        )
                                        Icon(
                                            Icons.Outlined.ChevronRight,
                                            contentDescription = null,
                                            tint = TextMuted,
                                            modifier = Modifier.size(if (compactSettings) 14.dp else 16.dp)
                                        )
                                    }
                                }
                            )

                            val menuControls = controlLayout.filter { it.place != "topbar" && it.id != "swipeGestures" }
                            menuControls.forEach { item ->
                                if (item.id == "screenLock") {
                                    ArtSettingsMenuRow(
                                        icon = controlIconFor(item.id),
                                        label = item.label,
                                        value = "Tap",
                                        showChevron = false,
                                        compact = compactSettings,
                                        onClick = {
                                            showSettingsDialog = false
                                            isLocked = true
                                            showHud = false
                                            showUnlockPill = true
                                        }
                                    )
                                } else {
                                    val toggleItemFn = {
                                        val nextEnabled = !item.enabled
                                        updateLayout(controlLayout.map { if (it.id == item.id) it.copy(enabled = nextEnabled) else it })
                                        if (item.id == "autoPip") onToggleAutoPip(nextEnabled)
                                        showCompactBadge("${item.label} ${if (nextEnabled) "ON" else "OFF"}", false)
                                    }
                                    ArtSettingsMenuRow(
                                        icon = controlIconFor(item.id),
                                        label = item.label,
                                        value = "",
                                        showChevron = false,
                                        compact = compactSettings,
                                        onClick = toggleItemFn,
                                        trailingContent = {
                                            PlayerSettingsSlideSwitch(
                                                checked = item.enabled,
                                                onToggle = toggleItemFn
                                            )
                                        }
                                    )
                                }
                            }

                            // +85s Skip and Picture-in-Picture are now directly on the player overlay bar
                        }

                        "speed" -> {
                            ArtSettingsSubHeader("Playback Speed") { settingsPage = "main" }
                            speeds.forEachIndexed { idx, spd ->
                                val lbl = if (spd == 1f) "Normal" else "${spd}x"
                                ArtSettingsOptionRow(
                                    label = lbl,
                                    selected = idx == speedIndex,
                                    onClick = {
                                        speedIndex = idx
                                        runMpvAsync { MPVLib.setPropertyDouble("speed", spd.toDouble()) }
                                        settingsPage = "main"
                                    }
                                )
                            }
                        }

                        "audio" -> {
                            ArtSettingsSubHeader("Audio Track") { settingsPage = "main" }
                            mkvAudioTracks.forEach { track ->
                                ArtSettingsOptionRow(
                                    label = track.label,
                                    selected = track.id == selectedMkvAudioId,
                                    onClick = {
                                        selectedMkvAudioId = track.id
                                        runMpvAsync { MPVLib.setPropertyString("aid", track.id.toString()) }
                                        settingsPage = "main"
                                        showCompactBadge("Audio: ${track.label}", false)
                                    }
                                )
                            }
                        }
                        "subs" -> {
                            ArtSettingsSubHeader("Subtitles") { settingsPage = "main" }
                            if (playbackMedia?.isMkv == true && mkvSubTracks.isNotEmpty()) {
                                ArtSettingsOptionRow(
                                    label = "Off",
                                    selected = selectedMkvSubId <= 0,
                                    onClick = {
                                        selectedMkvSubId = -1
                                        runMpvAsync { MPVLib.setPropertyString("sid", "no") }
                                        settingsPage = "main"
                                    }
                                )
                                mkvSubTracks.forEach { track ->
                                    ArtSettingsOptionRow(
                                        label = track.label,
                                        selected = track.id == selectedMkvSubId,
                                        onClick = {
                                            selectedMkvSubId = track.id
                                            runMpvAsync { MPVLib.setPropertyString("sid", track.id.toString()) }
                                            settingsPage = "main"
                                        }
                                    )
                                }
                            } else {
                                ArtSettingsOptionRow(
                                    label = "Off",
                                    selected = selectedSubIdx < 0,
                                    onClick = {
                                        selectedSubIdx = -1
                                        settingsPage = "main"
                                    }
                                )
                                availableSubs.forEachIndexed { idx, track ->
                                    val extTag = track.file.extension.uppercase()
                                    ArtSettingsOptionRow(
                                        label = "${track.label} ($extTag)",
                                        selected = selectedSubIdx == idx,
                                        onClick = {
                                            selectedSubIdx = idx
                                            settingsPage = "main"
                                        }
                                    )
                                }
                            }
                        }

                        "swipe" -> {
                            ArtSettingsSubHeader("Swipe Gestures") { settingsPage = "main" }
                            ArtSettingsOptionRow(
                                label = "Vertical Bar (Left / Right)",
                                selected = swipeHudStyle != com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_HORIZONTAL,
                                onClick = {
                                    onSetSwipeHudStyle(com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_VERTICAL)
                                    showCompactBadge("Swipe Bar: Vertical", false)
                                    settingsPage = "main"
                                }
                            )
                            ArtSettingsOptionRow(
                                label = "Horizontal Bar (Top Center)",
                                selected = swipeHudStyle == com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_HORIZONTAL,
                                onClick = {
                                    onSetSwipeHudStyle(com.obitoabyss.reanimex.data.SitePrefs.SWIPE_HUD_HORIZONTAL)
                                    showCompactBadge("Swipe Bar: Horizontal", false)
                                    settingsPage = "main"
                                }
                            )
                        }
                        "subsize" -> {
                            ArtSettingsSubHeader("Subtitle Size") { settingsPage = "main" }
                            subSizes.forEachIndexed { idx, scale ->
                                ArtSettingsOptionRow(
                                    label = "${(scale * 100).toInt()}%",
                                    selected = idx == subSizeIndex,
                                    onClick = {
                                        subSizeIndex = idx
                                        settingsPage = "main"
                                    }
                                )
                            }
                        }
                    }
                }
                }
            }
        }

        // ── Clipped Right-Side Player Controls Panel (Pencil, 100% inside player area, exact existing drag handles) ──
        if (showControlsDialog) {
            val panelHazeStyle = remember {
                HazeStyle(
                    backgroundColor = Color(0xB305070B),
                    tint = HazeTint(Color(0xA605070B)),
                    blurRadius = 20.dp
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Color(0x00000000),
                            0.30f to Color(0x38000000),
                            1.0f to Color(0x73000000)
                        )
                    )
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) { showControlsDialog = false },
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(if (isLandscape) 0.52f else 0.84f)
                        .widthIn(min = 264.dp, max = 368.dp)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    // Extended left feathered frosted glass backdrop (matches Settings panel in portrait & landscape)
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        0.00f to Color.Transparent,
                                        0.03f to Color(0x18000000),
                                        0.07f to Color(0x66000000),
                                        0.11f to Color(0xBD000000),
                                        0.14f to Color(0xF0000000),
                                        0.16f to Color.Black,
                                        1.00f to Color.Black
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            }
                            .then(
                                if (blurUiActive) {
                                    Modifier.hazeEffect(state = videoHazeState, style = panelHazeStyle)
                                } else {
                                    Modifier.background(Color(0xD905070B))
                                }
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(
                                start = if (isLandscape) 54.dp else 44.dp,
                                end = if (isLandscape) 14.dp else 12.dp,
                                top = 12.dp,
                                bottom = 12.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Player Controls", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x2E84CC16))
                                    .border(1.dp, LimeAccent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                    .clickable { showControlsDialog = false }
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text("Done", color = LimeAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // Parent-owned smooth GPU-accelerated drag-to-reorder slots (zero JSON writes mid-drag!)
                        val initialSlots = remember(showControlsDialog) {
                            buildList {
                                controlLayout.filter { it.place == "topbar" }.forEach { add(it.id) }
                                add("__DIVIDER__")
                                controlLayout.filter { it.place != "topbar" }.forEach { add(it.id) }
                            }
                        }
                        var workingSlots by remember(showControlsDialog) { mutableStateOf(initialSlots) }
                        var draggingId by remember(showControlsDialog) { mutableStateOf<String?>(null) }
                        var dragOffsetY by remember(showControlsDialog) { mutableFloatStateOf(0f) }
                        val rowPitchPx = with(LocalDensity.current) { 52.dp.toPx() }
                        val latestLayout by rememberUpdatedState(controlLayout)

                        val commitSlotsToLayout: (List<String>) -> Unit = { slots ->
                            val divIdx = slots.indexOf("__DIVIDER__")
                            val byId = latestLayout.associateBy { it.id }
                            val rebuilt = mutableListOf<OfflineControlItem>()
                            slots.forEachIndexed { idx, id ->
                                if (id != "__DIVIDER__") {
                                    byId[id]?.let { orig ->
                                        rebuilt.add(orig.copy(place = if (idx < divIdx) "topbar" else "menu"))
                                    }
                                }
                            }
                            updateLayout(rebuilt)
                        }

                        workingSlots.forEach { slotId ->
                            key(slotId) {
                                if (slotId == "__DIVIDER__") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        HorizontalDivider(modifier = Modifier.weight(1f), color = Color.White.copy(alpha = 0.14f))
                                        Text(
                                            "Above: Player · Below: Settings",
                                            color = TextMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        HorizontalDivider(modifier = Modifier.weight(1f), color = Color.White.copy(alpha = 0.14f))
                                    }
                                } else {
                                    val item = controlLayout.firstOrNull { it.id == slotId }
                                    if (item != null) {
                                        val isDragging = draggingId == slotId
                                        PlayerControlEditorRow(
                                            item = item,
                                            isDragging = isDragging,
                                            dragOffsetY = if (isDragging) dragOffsetY else 0f,
                                            onToggle = {
                                                val nextOn = !item.enabled
                                                updateLayout(controlLayout.map { if (it.id == item.id) it.copy(enabled = nextOn) else it })
                                                if (item.id == "autoPip") onToggleAutoPip(nextOn)
                                            },
                                            onDragStart = {
                                                draggingId = slotId
                                                dragOffsetY = 0f
                                            },
                                            onDragDelta = { dy ->
                                                dragOffsetY += dy
                                                val curIdx = workingSlots.indexOf(slotId)
                                                if (curIdx >= 0) {
                                                    if (dragOffsetY > rowPitchPx * 0.55f && curIdx < workingSlots.lastIndex) {
                                                        val swapped = workingSlots.toMutableList()
                                                        swapped.removeAt(curIdx)
                                                        swapped.add(curIdx + 1, slotId)
                                                        workingSlots = swapped
                                                        dragOffsetY -= rowPitchPx
                                                    } else if (dragOffsetY < -rowPitchPx * 0.55f && curIdx > 0) {
                                                        val swapped = workingSlots.toMutableList()
                                                        swapped.removeAt(curIdx)
                                                        swapped.add(curIdx - 1, slotId)
                                                        workingSlots = swapped
                                                        dragOffsetY += rowPitchPx
                                                    }
                                                }
                                            },
                                            onDragEnd = {
                                                draggingId = null
                                                dragOffsetY = 0f
                                                commitSlotsToLayout(workingSlots)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
      } // End hudHazeState source container (Video + HUD + Clipped Panels)
    }
}

private fun pickDefaultSubIndex(subs: List<OfflineSubtitleTrack>): Int {
    if (subs.isEmpty()) return -1
    val engAss = subs.indexOfFirst {
        it.label.contains("english", ignoreCase = true) && it.file.extension.equals("ass", ignoreCase = true)
    }
    if (engAss >= 0) return engAss
    val engAny = subs.indexOfFirst { it.label.contains("english", ignoreCase = true) }
    if (engAny >= 0) return engAny
    return 0
}

private fun controlIconFor(id: String): ImageVector = when (id) {
    "screenLock" -> RePlayerIcons.ScreenLock
    "silentTapPause" -> RePlayerIcons.SilentTapPause
    "hold2x" -> RePlayerIcons.Hold2x
    "doubleTapSeek" -> RePlayerIcons.DoubleTapSeek
    "swipeGestures" -> RePlayerIcons.SwipeGestures
    "autoPip" -> RePlayerIcons.AutoPip
    else -> Icons.Outlined.Settings
}

@Composable
private fun PlayerTopActionButton(
    icon: ImageVector,
    contentDescription: String,
    bare: Boolean,
    enabledVisual: Boolean = true,
    hazeState: HazeState? = null,
    onClick: () -> Unit
) {
    if (bare) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier
                .size(22.dp)
                .alpha(if (enabledVisual) 1f else 0.40f)
                .clickable(onClick = onClick)
        )
    } else {
        val btnHazeStyle = remember {
            HazeStyle(
                backgroundColor = Color(0xA606080C),
                tint = HazeTint(Color(0x9906080C)),
                blurRadius = 16.dp
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .then(
                    if (hazeState != null) {
                        Modifier.hazeEffect(state = hazeState, style = btnHazeStyle)
                    } else {
                        Modifier.background(Color(0xAD06080C))
                    }
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier
                    .size(18.dp)
                    .alpha(if (enabledVisual) 1f else 0.42f)
            )
        }
    }
}

@Composable
private fun PlayerSettingsSlideSwitch(
    checked: Boolean,
    onToggle: () -> Unit
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 14.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "playerSettingSwitchThumb"
    )
    Box(
        modifier = Modifier
            .width(32.dp)
            .height(18.dp)
            .clip(CircleShape)
            .background(if (checked) LimeAccent else Color.White.copy(alpha = 0.20f))
            .clickable(onClick = onToggle)
            .padding(2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(14.dp)
                .clip(CircleShape)
                .background(if (checked) Color(0xFF060804) else Color.White.copy(alpha = 0.90f))
        )
    }
}

@Composable
private fun ArtSettingsMenuRow(
    icon: ImageVector,
    label: String,
    value: String,
    valueAccent: Boolean = false,
    showChevron: Boolean = true,
    compact: Boolean = false,
    labelTrailingChevron: Boolean = false,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(
                horizontal = if (compact) 11.dp else 14.dp,
                vertical = if (compact) 7.dp else 11.dp
            ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f, fill = true),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 12.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(if (compact) 16.dp else 18.dp)
            )
            Text(
                text = label,
                color = Color.White,
                fontSize = if (compact) 12.sp else 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (labelTrailingChevron) {
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        if (trailingContent != null) {
            trailingContent()
        } else {
            Row(
                modifier = Modifier.widthIn(max = if (compact) 116.dp else 142.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)
            ) {
                if (value.isNotEmpty()) {
                    Text(
                        text = value,
                        color = if (valueAccent) LimeAccent else TextMuted,
                        fontSize = if (compact) 11.sp else 12.sp,
                        fontWeight = if (valueAccent) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (showChevron) {
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtSettingsSubHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onBack)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(Icons.Outlined.ChevronLeft, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(18.dp))
        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
}

@Composable
private fun ArtSettingsOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = if (selected) LimeAccent else Color.White,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
        if (selected) {
            Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = LimeAccent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun PlayerControlEditorRow(
    item: OfflineControlItem,
    isDragging: Boolean,
    dragOffsetY: Float,
    onToggle: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (item.enabled) 14.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "ctrlSwitchThumb"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 3f else 0f)
            .graphicsLayer {
                translationY = dragOffsetY
                scaleX = if (isDragging) 1.02f else 1f
                scaleY = if (isDragging) 1.02f else 1f
                shadowElevation = if (isDragging) 14f else 0f
            }
            .clip(RoundedCornerShape(8.dp))
            .background(if (isDragging) Color(0x80080B10) else Color(0x4706080C))
            .border(
                1.dp,
                if (isDragging) LimeAccent.copy(alpha = 0.60f) else Color.White.copy(alpha = 0.11f),
                RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                controlIconFor(item.id),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.90f),
                modifier = Modifier.size(15.dp)
            )
            Text(
                item.label,
                color = TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.id != "screenLock") {
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(18.dp)
                        .clip(CircleShape)
                        .background(if (item.enabled) LimeAccent else Color.White.copy(alpha = 0.18f))
                        .clickable(onClick = onToggle)
                        .padding(2.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(
                        modifier = Modifier
                            .offset(x = thumbOffset)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(if (item.enabled) Color(0xFF060804) else Color.White.copy(alpha = 0.88f))
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .height(24.dp)
                    .pointerInput(item.id) {
                        detectDragGestures(
                            onDragStart = { onDragStart() },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragEnd() }
                        ) { change, dragAmount ->
                            change.consume()
                            onDragDelta(dragAmount.y)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.DragHandle,
                    contentDescription = "Drag to reorder",
                    tint = if (isDragging) LimeAccent else TextMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private fun formatMpvSec(sec: Double): String {
    val total = sec.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}


@Composable
private fun Skip85CircleButton(
    sizeDp: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "+85s",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            maxLines = 1,
            softWrap = false
        )
    }
}
